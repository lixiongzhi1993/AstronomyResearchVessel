"""把"赛璐璐色阶"烘进反照率贴图，并加一层自发光让角色看起来是被"平涂"的。

用法：
    python tools/asset/toonify_avatar.py <输入.glb> <输出.glb> [--bands 3] [--emissive 0.7]

## 为什么只能"烘"，不能"算"

平台没有 toon 材质：`PhysicallyBasedMaterial` 是标准 PBR（明暗连续），`UnlitMaterial`
完全不吃光，`ShaderGraphMaterial` 要自建 `.usda` + 打包，且**逐像素 alpha 拿不到**
（发丝是 `BLEND`，换上去会坏）。所以第一版走"把色阶画进贴图"：

1. 逐三角面算 `N·L`（主光固定在模型空间的左上前方），量化成 [bands] 档；
2. 把每一档的亮度**栅格化进该三角面在贴图里占的纹素**（按 UV 展开）；
3. 反照率乘上这层色阶；
4. 材质加 `emissiveTexture`（同一张贴图）+ `emissiveFactor`，让该角色以自发光为主 ——
   环境光只贡献剩下的一小部分，色阶不会被平滑光照抹掉。

## 代价（写清楚，不要当成免费）

- 色阶是**烘死的**：角色转身时明暗不会重新切档。远看 / 第三人称看自己走过时问题不大，
  近看会察觉"光跟着贴图走"。
- `emissiveTexture` 在本项目引擎里**未验证**（glTF 核心字段，但平台没测过）。若引擎忽略它，
  画面退回普通 PBR —— 只是色阶还在贴图上，不会崩。
- 发丝的 `BLEND` 材质同样被加了自发光，透明边缘可能更亮一点；alpha 模式不变。

## 主光为什么是这个方向

`N·L` 的 L 在**模型空间**取 `(0.5, 0.8, 0.35)`（+X 前、+Y 上、+Z 右）。这个方向对应
"角色站在场景里、主光来自左上前方"，与地表场景的太阳方位大致同侧；换方向只需改
`KEY_LIGHT_DIRECTION`，不用改算法。

## 2026-12-05 教训（第一次跑就把 Shibu 跑坏了，两条根因）

1. **丢 alpha**：早期版本把贴图 `convert("RGB")` 后再存 PNG，`BLEND` / `MASK` 材质的
   透明度整条没了 —— 睫毛、眼线、眉毛变成盖住整张脸的黑色实心块，发片变成白板。
   现在全程 RGBA，alpha 原样写回。
2. **重复明暗**：VRoid 导出的模型所有材质都挂 `KHR_materials_unlit`，明暗**已经**
   由 MToon 烘进贴图。再乘一层 `N·L` 色阶是第二遍上影，脸会发灰、发脏。
   现在**跳过 unlit 材质**：这类模型本身就是赛璐璐，不需要也不应该再烘一次。

⇒ 对这类"已经烘好的二次元模型"，正确的做法是**不动材质**。
`tools/asset/prepare_avatar_base.py` 出"材质原样"的底模，动画另接。
"""

import argparse
import io
import json
import math
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))

from merge_avatar_materials import read_glb  # noqa: E402

# 主光方向（模型空间，指向光源）。见模块注释。
KEY_LIGHT_DIRECTION = np.array([0.5, 0.8, 0.35], dtype=np.float64)

# 三档的相对亮度：亮 / 中 / 暗。
# 0.55 是最暗一档 —— 再暗会让深色校服糊成一片，看不出衣褶；
# 0.78 的中档让"明暗交界线"能读出来，同时不至于把整条裙子压成一块。
BAND_LEVELS = {2: (0.62, 1.0), 3: (0.55, 0.78, 1.0), 4: (0.52, 0.66, 0.84, 1.0)}

# 分档阈值：cos 值切三段。0.35 与 -0.05 让"正对光"占约 40% 面积，接近动画里常见的比例。
BAND_THRESHOLDS = {2: (0.05,), 3: (0.35, -0.05), 4: (0.55, 0.25, -0.05)}

# 缝隙填充轮数：UV 岛之间的空隙若留着 0，双线性采样会把边缘拉黑。
DILATE_PASSES = 6


def read_texture(document, binary, texture_index):
    """取一张贴图的 PIL 图像（GLB 内嵌，PNG/JPG）。

    必须保留 alpha：`BLEND`（睫毛 / 眼线 / 眉毛 / 发尾）与 `MASK`（发片 / 虹膜）
    靠它出形状，丢成 RGB 会变成盖住整张脸的实心块。
    """
    image_index = document["textures"][texture_index]["source"]
    image = document["images"][image_index]
    view = document["bufferViews"][image["bufferView"]]
    start = view.get("byteOffset", 0)
    raw = binary[start:start + view["byteLength"]]
    return Image.open(io.BytesIO(raw)).convert("RGBA"), image_index


def append_png(document, binary, image):
    """把 PIL 图像编码成 PNG 追加到二进制，返回新的 bufferView 下标。"""
    buffer = io.BytesIO()
    image.save(buffer, format="PNG", optimize=True)
    payload = buffer.getvalue()
    while len(binary) % 4:
        binary.append(0)
    index = len(document["bufferViews"])
    document["bufferViews"].append({"buffer": 0, "byteOffset": len(binary), "byteLength": len(payload)})
    binary.extend(payload)
    return index


def band_of(normal, bands):
    """按 N·L 给出该三角面的亮度档。"""
    cosine = float(np.dot(normal, KEY_LIGHT_DIRECTION))
    levels = BAND_LEVELS[bands]
    thresholds = BAND_THRESHOLDS[bands]
    level = 0
    for threshold in thresholds:
        if cosine > threshold:
            level += 1
    # 阈值从高到低排列：命中的越多档越高
    return levels[min(len(levels) - 1, level)]


def rasterize_bands(width, height, triangles, uvs, band_values):
    """把每个三角面的 band 值画进 UV 空间，返回 (band_map, weight_map)。"""
    band_sum = np.zeros((height, width), dtype=np.float64)
    weight = np.zeros((height, width), dtype=np.float64)
    pixels = np.stack(np.meshgrid(np.arange(width), np.arange(height)), axis=-1).astype(np.float64)
    for index in range(len(triangles)):
        # UV 归一化到 [0,1)；导出器可能给到 [0,1] 之外（平铺），取模即可
        uv = np.mod(uvs[index], 1.0)
        uv[:, 0] = uv[:, 0] * (width - 1)
        uv[:, 1] = (1.0 - uv[:, 1]) * (height - 1)
        x0 = max(0, int(math.floor(uv[:, 0].min())) - 1)
        x1 = min(width - 1, int(math.ceil(uv[:, 0].max())) + 1)
        y0 = max(0, int(math.floor(uv[:, 1].min())) - 1)
        y1 = min(height - 1, int(math.ceil(uv[:, 1].max())) + 1)
        if x1 <= x0 or y1 <= y0:
            continue
        det = (uv[1, 1] - uv[2, 1]) * (uv[0, 0] - uv[2, 0]) + (uv[2, 0] - uv[1, 0]) * (uv[0, 1] - uv[2, 1])
        if abs(det) < 1e-12:
            continue
        grid = pixels[y0:y1 + 1, x0:x1 + 1]
        w0 = ((uv[1, 1] - uv[2, 1]) * (grid[..., 0] - uv[2, 0]) + (uv[2, 0] - uv[1, 0]) * (grid[..., 1] - uv[2, 1])) / det
        w1 = ((uv[2, 1] - uv[0, 1]) * (grid[..., 0] - uv[2, 0]) + (uv[0, 0] - uv[2, 0]) * (grid[..., 1] - uv[2, 1])) / det
        w2 = 1.0 - w0 - w1
        inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
        if not inside.any():
            continue
        band_sum[y0:y1 + 1, x0:x1 + 1][inside] += band_values[index]
        weight[y0:y1 + 1, x0:x1 + 1][inside] += 1.0
    return band_sum, weight


def dilate(band_map, weight, passes):
    """把已画到的纹素向四周扩散若干轮，填掉 UV 岛之间的空隙。"""
    filled = weight > 0
    for _ in range(passes):
        if filled.all():
            break
        # 3×3 邻域均值（只在未填充处写入）
        padded_band = np.pad(np.where(filled, band_map, 0.0), 1, mode="edge")
        padded_mask = np.pad(filled, 1, mode="edge")
        neighbors = np.zeros_like(band_map)
        counts = np.zeros_like(band_map)
        for dy in range(3):
            for dx in range(3):
                neighbors += padded_band[dy:dy + band_map.shape[0], dx:dx + band_map.shape[1]]
                counts += padded_mask[dy:dy + band_map.shape[0], dx:dx + band_map.shape[1]]
        grow = (~filled) & (counts > 0)
        band_map[grow] = neighbors[grow] / counts[grow]
        filled = filled | grow
    band_map[~filled] = 1.0
    return band_map


def read_accessor_float(document, binary, accessor_index, components):
    """读 float32 accessor（位置 / UV）。"""
    accessor = document["accessors"][accessor_index]
    view = document["bufferViews"][accessor["bufferView"]]
    element_bytes = components * 4
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride") or element_bytes
    values = np.zeros((accessor["count"], components), dtype=np.float64)
    for index in range(accessor["count"]):
        values[index] = struct.unpack_from("<" + "f" * components, binary, start + index * stride)
    return values


def read_indices(document, binary, accessor_index):
    """读索引 accessor，统一成 int。"""
    accessor = document["accessors"][accessor_index]
    view = document["bufferViews"][accessor["bufferView"]]
    size = {5121: 1, 5123: 2, 5125: 4}[accessor["componentType"]]
    code = {5121: "B", 5123: "H", 5125: "I"}[accessor["componentType"]]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride") or size
    values = np.zeros(accessor["count"], dtype=np.int64)
    for index in range(accessor["count"]):
        values[index] = struct.unpack_from("<" + code, binary, start + index * stride)[0]
    return values


def gather_material_geometry(document, binary, material_index):
    """收集某个材质下所有三角面的 (顶点三元组, UV 三元组)。"""
    triangles = []
    uvs = []
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            if primitive.get("material") != material_index:
                continue
            if "TEXCOORD_0" not in primitive["attributes"]:
                continue
            positions = read_accessor_float(document, binary, primitive["attributes"]["POSITION"], 3)
            uvs_all = read_accessor_float(document, binary, primitive["attributes"]["TEXCOORD_0"], 2)
            indices = read_indices(document, binary, primitive["indices"]).reshape(-1, 3)
            triangles.append(positions[indices])
            uvs.append(uvs_all[indices])
    if not triangles:
        return np.zeros((0, 3, 3)), np.zeros((0, 3, 2))
    return np.concatenate(triangles), np.concatenate(uvs)


def main():
    parser = argparse.ArgumentParser(description="烘赛璐璐色阶 + 自发光")
    parser.add_argument("source")
    parser.add_argument("output")
    parser.add_argument("--bands", type=int, default=3, choices=sorted(BAND_LEVELS))
    parser.add_argument("--emissive", type=float, default=0.7, help="自发光强度（0 = 只烘色阶不加发光）")
    args = parser.parse_args()

    document, raw = read_glb(args.source)
    binary = bytearray(raw)

    global KEY_LIGHT_DIRECTION
    KEY_LIGHT_DIRECTION = KEY_LIGHT_DIRECTION / np.linalg.norm(KEY_LIGHT_DIRECTION)

    painted = 0
    skipped_unlit = []
    for material_index, material in enumerate(document.get("materials", [])):
        texture_index = material.get("pbrMetallicRoughness", {}).get("baseColorTexture", {}).get("index")
        if texture_index is None:
            continue
        if "KHR_materials_unlit" in material.get("extensions", {}):
            # 明暗已经烘在贴图里，再乘一遍色阶就是第二遍上影（脸会发灰）。
            skipped_unlit.append(material.get("name") or f"#{material_index}")
            continue
        image, image_index = read_texture(document, binary, texture_index)
        triangles, uvs = gather_material_geometry(document, binary, material_index)
        if len(triangles) == 0:
            print(f"材质 {material_index}：没有可用的三角面，跳过")
            continue
        # 面法线（模型空间），归一化
        normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
        lengths = np.linalg.norm(normals, axis=1, keepdims=True)
        normals = np.divide(normals, lengths, out=np.zeros_like(normals), where=lengths > 1e-12)
        bands = np.array([band_of(normal, args.bands) for normal in normals])

        width, height = image.size
        band_sum, weight = rasterize_bands(width, height, triangles, uvs, bands)
        band_map = np.divide(band_sum, weight, out=np.ones_like(band_sum), where=weight > 0)
        band_map = dilate(band_map, weight, DILATE_PASSES)

        rgba = np.asarray(image, dtype=np.float64) / 255.0
        baked = np.clip(rgba[:, :, :3] * band_map[:, :, None], 0.0, 1.0)
        output = np.concatenate([baked, rgba[:, :, 3:4]], axis=2) * 255.0 + 0.5
        out_image = Image.fromarray(output.astype(np.uint8), mode="RGBA")
        view_index = append_png(document, binary, out_image)
        document["images"][image_index]["bufferView"] = view_index
        document["images"][image_index]["mimeType"] = "image/png"

        if args.emissive > 0.0:
            material["emissiveTexture"] = {"index": texture_index}
            material["emissiveFactor"] = [args.emissive] * 3
        painted += 1
        covered = float((weight > 0).mean()) * 100.0
        print(f"材质 {material_index}：{len(triangles)} 面 / {width}×{height} / 覆盖 {covered:.1f}% 纹素")

    if skipped_unlit:
        print(f"跳过 {len(skipped_unlit)} 个 unlit 材质（明暗已烘在贴图里）：{', '.join(skipped_unlit)}")
    if painted == 0:
        raise SystemExit(
            "没有可处理的材质：这份模型要么全是不带贴图的材质，要么全是 KHR_materials_unlit"
            "（即已经是赛璐璐观感、明暗烘在贴图里）。这类模型不要跑本脚本，"
            "用 tools/asset/prepare_avatar_base.py 保留原材质即可。"
        )
    # buffer 长度由 write_glb 重写
    from retarget_avatar_clips import write_glb

    write_glb(args.output, document, bytes(binary))
    print(f"写出 {args.output}（{Path(args.output).stat().st_size // 1024} KB，{painted} 个材质）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
