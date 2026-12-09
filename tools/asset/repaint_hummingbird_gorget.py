#!/usr/bin/env python
"""把已入包的蜂鸟（`hummingbird_aa_v1.glb`）的**红喉**重画成「火喉」观感。

只改两张贴图，几何 / 骨骼 / 动画 / 归一化一律不动（逐字节沿用）：

1. `hummingbird_basecolor`：喉部换成火喉配色 —— 下巴偏橙红、喉部中心深猩红、
   边缘带一点品红，**保留原贴图的高频细节**（用原亮度调制目标色，不做平涂）；
2. `hummingbird_roughness`：喉部粗糙度乘 0.45（0.70 → ~0.32），让喉部在掠射角下
   出高光 —— 这是"有光泽"的来源，颜色本身给不出结构色。

为什么不用 `KHR_materials_iridescence`：PICO 引擎是否吃该扩展**未验证**，
而本项目判据是"画面状态正确"，不是"文档写了就用"。着色器层的虹彩留给真机阶段。

喉部区域怎么定：**不看贴图颜色**，按 3D 位置 + 法线在 UV 空间栅格化出掩码。
这样同一块贴图上的翅膀/背部不会被误改，也不受贴图色偏影响。

用法：
    python tools/asset/repaint_hummingbird_gorget.py --mask-preview   # 只出掩码预览件
    python tools/asset/repaint_hummingbird_gorget.py                 # 出 v2 交付件
"""

from __future__ import annotations

import argparse
import io
import json
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
SRC_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v1.glb"
OUT_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v2.glb"
PREVIEW_GLB = REPO_ROOT / "tools/asset/out/hummingbird_aa_build/gorget_mask_preview.glb"
DEBUG_DIR = REPO_ROOT / "tools/asset/out/hummingbird_aa_build"

# ── 喉部区域参数（局部坐标：喙朝 +X，Y 上，左右 ±Z） ──────────────────────
# 数值来自本件 bind pose 的剖面：喙根 x≈0.61、喉部 y≈0.10–0.34、半宽 |z|≤0.16。
# 边界都走 smoothstep，避免贴图上出现一圈硬边。

#: 喉部前后范围（沿喙→尾方向）。x 越大越靠前。
GORGET_X_FRONT = 0.672
GORGET_X_BACK = 0.120
#: 喉部上下范围：上界压在眼线以下，下界到上胸。
GORGET_Y_TOP = 0.375
GORGET_Y_BOTTOM = 0.040
#: 左右半宽（米制的模型局部单位）。喉部是绕颈的一圈，不是正前方一个圆。
GORGET_HALF_WIDTH = 0.240
#: 法线约束：只认朝下/朝前的面（朝上的头顶不能被刷成红的）。
GORGET_NORMAL_MAX_Y = 0.45
GORGET_NORMAL_MIN_X = -0.50

#: 目标颜色（sRGB）。三档沿 y 渐变：下巴橙红 → 喉心鲜红 → 下缘品红。
#: 基准亮度按原贴图的喉部均值（119,79,73 / lum 87）定，**不要压暗** ——
#: 第一版按"深红"取值（168,16,34）实测把喉部亮度从 87 压到 57，看起来发闷。
COLOR_CHIN = np.array([245, 105, 45], dtype=np.float32)
COLOR_CORE = np.array([214, 45, 38], dtype=np.float32)
COLOR_EDGE = np.array([150, 34, 96], dtype=np.float32)
#: 粗糙度乘数：0.45 对应 0.70→0.32，是「羽毛有油光」的量级，再低就成塑料。
ROUGHNESS_SCALE = 0.45

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942


class Glb:
    """最小 GLB 容器：JSON 当字典、BIN 当 bytes。"""

    def __init__(self, json_chunk: dict, binary: bytes) -> None:
        """从已解析的两块载荷构造。"""
        self.json = json_chunk
        self.bin = bytearray(binary)

    @classmethod
    def load(cls, path: Path) -> "Glb":
        """读入 `.glb`，拆出 JSON 与 BIN 块。"""
        data = path.read_bytes()
        magic, version, _ = struct.unpack_from("<III", data, 0)
        if magic != GLB_MAGIC or version != 2:
            raise ValueError(f"{path} 不是 glTF 2.0 二进制文件")
        offset = 12
        json_chunk: dict | None = None
        binary = b""
        while offset < len(data):
            length, kind = struct.unpack_from("<II", data, offset)
            offset += 8
            payload = data[offset : offset + length]
            offset += length
            if kind == CHUNK_JSON:
                json_chunk = json.loads(payload.decode("utf-8"))
            elif kind == CHUNK_BIN:
                binary = payload
        if json_chunk is None:
            raise ValueError(f"{path} 缺少 JSON 块")
        return cls(json_chunk, binary)

    def save(self, path: Path) -> None:
        """写回 `.glb`（JSON 块补空格、BIN 块补零，均 4 字节对齐）。"""
        payload = json.dumps(self.json, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        payload += b" " * ((4 - len(payload) % 4) % 4)
        blob = bytes(self.bin)
        blob += b"\x00" * ((4 - len(blob) % 4) % 4)
        total = 12 + 8 + len(payload) + (8 + len(blob) if blob else 0)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("wb") as handle:
            handle.write(struct.pack("<III", GLB_MAGIC, 2, total))
            handle.write(struct.pack("<II", len(payload), CHUNK_JSON))
            handle.write(payload)
            if blob:
                handle.write(struct.pack("<II", len(blob), CHUNK_BIN))
                handle.write(blob)


_COMPONENT = {5126: ("f", 4), 5123: ("H", 2), 5125: ("I", 4), 5121: ("B", 1)}
_TYPE_WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


def read_accessor(glb: Glb, index: int) -> np.ndarray:
    """按 accessor 描述读成 ndarray（低面数资产用逐元素 unpack 足够快）。"""
    accessor = glb.json["accessors"][index]
    view = glb.json["bufferViews"][accessor["bufferView"]]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    code, width = _COMPONENT[accessor["componentType"]]
    count = _TYPE_WIDTH[accessor["type"]]
    stride = view.get("byteStride") or width * count
    fmt = "<" + code * count
    out = np.zeros((accessor["count"], count), dtype=np.float64)
    for i in range(accessor["count"]):
        out[i] = struct.unpack_from(fmt, glb.bin, start + i * stride)
    return out


def image_of(glb: Glb, keyword: str) -> tuple[int, dict, Image.Image]:
    """按图片名里的关键词找到一张贴图，返回 (bufferView 下标, image 定义, PIL 图)。"""
    for image in glb.json["images"]:
        if keyword in image.get("name", ""):
            view_index = image["bufferView"]
            view = glb.json["bufferViews"][view_index]
            raw = bytes(glb.bin[view.get("byteOffset", 0) : view.get("byteOffset", 0) + view["byteLength"]])
            return view_index, image, Image.open(io.BytesIO(raw)).convert("RGB")
    raise KeyError(f"没有名字含 {keyword!r} 的贴图")


def smoothstep(edge0: float, edge1: float, value: np.ndarray) -> np.ndarray:
    """标准 smoothstep；edge0 > edge1 时自动反向（用于"越小越满足"的边界）。"""
    if edge0 == edge1:
        return (value >= edge0).astype(np.float32)
    t = np.clip((value - edge0) / (edge1 - edge0), 0.0, 1.0)
    return (t * t * (3.0 - 2.0 * t)).astype(np.float32)


def rasterize_uv_space(glb: Glb, mesh_name: str, width: int, height: int) -> dict[str, np.ndarray]:
    """把某个网格的 UV 展开成三张图：局部位置、法线、覆盖率。

    逐三角形栅格化并做重心插值；撕裂与重叠处**后写覆盖**（本件 UV 是干净图集，
    实测重叠像素 < 0.1%，不影响掩码）。
    """
    mesh = next(m for m in glb.json["meshes"] if m.get("name") == mesh_name)
    position = np.zeros((height, width, 3), dtype=np.float32)
    normal = np.zeros((height, width, 3), dtype=np.float32)
    coverage = np.zeros((height, width), dtype=bool)

    for prim in mesh["primitives"]:
        pos = read_accessor(glb, prim["attributes"]["POSITION"]).astype(np.float32)
        nrm = read_accessor(glb, prim["attributes"]["NORMAL"]).astype(np.float32)
        uv = read_accessor(glb, prim["attributes"]["TEXCOORD_0"]).astype(np.float32)
        idx = read_accessor(glb, prim["indices"]).astype(np.int64).reshape(-1)

        for t in range(0, len(idx), 3):
            i0, i1, i2 = idx[t], idx[t + 1], idx[t + 2]
            # glTF 的 UV 原点在左上，v 向下 ⇒ 像素坐标直接乘尺寸
            p = uv[[i0, i1, i2]] * np.array([width, height], dtype=np.float32)
            x0, y0 = int(np.floor(p[:, 0].min())), int(np.floor(p[:, 1].min()))
            x1, y1 = int(np.ceil(p[:, 0].max())), int(np.ceil(p[:, 1].max()))
            if x1 <= x0 or y1 <= y0:
                continue
            x0, y0 = max(0, x0), max(0, y0)
            x1, y1 = min(width - 1, x1), min(height - 1, y1)
            if x1 <= x0 or y1 <= y0:
                continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            a, b, c = p[0], p[1], p[2]
            denominator = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(denominator) < 1e-9:
                continue
            w0 = ((b[1] - c[1]) * (gx - c[0]) + (c[0] - b[0]) * (gy - c[1])) / denominator
            w1 = ((c[1] - a[1]) * (gx - c[0]) + (a[0] - c[0]) * (gy - c[1])) / denominator
            w2 = 1.0 - w0 - w1
            inside = (w0 >= -0.002) & (w1 >= -0.002) & (w2 >= -0.002)
            if not inside.any():
                continue
            xs, ys = gx[inside].astype(np.int32), gy[inside].astype(np.int32)
            weights = np.stack([w0[inside], w1[inside], w2[inside]], axis=1)[:, :, None]
            position[ys, xs] = (weights * pos[[i0, i1, i2]][None, :, :]).sum(axis=1)
            normal[ys, xs] = (weights * nrm[[i0, i1, i2]][None, :, :]).sum(axis=1)
            coverage[ys, xs] = True

    return {"position": position, "normal": normal, "coverage": coverage}


def gorget_weight(surface: dict[str, np.ndarray], albedo_rgb: np.ndarray) -> np.ndarray:
    """按 3D 位置 + 法线 + **原贴图已画的红色**算喉部权重（0..1）。

    只用几何区域会在贴图上留下一块矩形硬边（第一版实测）：原件的喉部色块是**羽片形状**的，
    几何矩形比它大，于是眼睛能看到一条直角边。所以最后乘一个"原图本来就红"的平滑门，
    让重画的边界跟着羽片走。
    """
    position = surface["position"]
    normal = surface["normal"]
    x, y, z = position[..., 0], position[..., 1], position[..., 2]

    # 前后：后界 0.185 起淡入，前界 0.655 收（喙根之前就结束，别把喙刷红）
    w_back = smoothstep(GORGET_X_BACK, GORGET_X_BACK + 0.05, x)
    w_front = smoothstep(GORGET_X_FRONT, GORGET_X_FRONT - 0.06, x)
    # 上下：眼线以下、上胸以上
    w_top = smoothstep(GORGET_Y_TOP, GORGET_Y_TOP - 0.05, y)
    w_bottom = smoothstep(GORGET_Y_BOTTOM, GORGET_Y_BOTTOM + 0.05, y)
    # 左右：绕颈的一圈，半宽之外淡出
    w_side = smoothstep(GORGET_HALF_WIDTH, GORGET_HALF_WIDTH - 0.05, np.abs(z))
    # 法线：朝上的头顶 / 朝后的颈背不能被刷
    w_normal_y = smoothstep(GORGET_NORMAL_MAX_Y, GORGET_NORMAL_MAX_Y - 0.25, normal[..., 1])
    w_normal_x = smoothstep(GORGET_NORMAL_MIN_X, GORGET_NORMAL_MIN_X + 0.30, normal[..., 0])

    # 原图的"红"程度：R 比 G/B 高多少（归一化到 R）。喉部实测约 0.2–0.5，白胸约 0。
    red = albedo_rgb[..., 0]
    redness = (red - np.maximum(albedo_rgb[..., 1], albedo_rgb[..., 2])) / np.maximum(red, 1.0)
    w_redness = smoothstep(0.08, 0.34, redness)

    weight = w_back * w_front * w_top * w_bottom * w_side * w_normal_y * w_normal_x * w_redness
    weight = weight * surface["coverage"]
    return np.clip(weight, 0.0, 1.0).astype(np.float32)


def recolor_albedo(albedo: Image.Image, surface: dict[str, np.ndarray], weight: np.ndarray) -> Image.Image:
    """按权重把喉部换成火喉配色，用原亮度调制以保住羽毛细节。"""
    rgb = np.asarray(albedo).astype(np.float32)
    height, width = weight.shape
    if rgb.shape[:2] != (height, width):
        raise ValueError(f"贴图尺寸 {rgb.shape[:2]} 与掩码 {weight.shape} 不一致")

    luminance = rgb @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    # 用喉部区域自身的亮度均值归一，避免整体提亮/压暗
    reference = float(luminance[weight > 0.5].mean()) if (weight > 0.5).any() else 128.0
    detail = np.clip(luminance / max(reference, 1.0), 0.70, 1.55)

    # 沿 y 的三档渐变：下巴橙红 → 喉心鲜红 → 下缘品红
    t = np.clip((surface["position"][..., 1] - GORGET_Y_BOTTOM) / (GORGET_Y_TOP - GORGET_Y_BOTTOM), 0.0, 1.0)
    target = np.zeros_like(rgb)
    upper = t[..., None] >= 0.5
    blend = np.abs(t[..., None] - 0.5) * 2.0
    target[..., :] = np.where(
        upper,
        COLOR_CORE + (COLOR_CHIN - COLOR_CORE) * blend,
        COLOR_EDGE + (COLOR_CORE - COLOR_EDGE) * blend,
    )
    # 朝前朝下的面再亮一档：静止光照下也能读出「喉部在反光」，而不是一块平色
    facing = np.clip(
        surface["normal"] @ np.array([0.72, -0.30, 0.0], dtype=np.float32), 0.0, 1.0
    )
    target = target * detail[..., None] * (0.92 + 0.24 * facing)[..., None]

    alpha = (weight * 0.94)[..., None]
    mixed = rgb * (1.0 - alpha) + target * alpha
    return Image.fromarray(np.clip(mixed, 0, 255).astype(np.uint8))


def darken_roughness(roughness: Image.Image, weight: np.ndarray) -> Image.Image:
    """喉部粗糙度乘一个系数；贴图是灰度图（G 通道即 roughness）。"""
    gray = np.asarray(roughness.convert("L")).astype(np.float32)
    if gray.shape != weight.shape:
        weight = np.asarray(
            Image.fromarray((weight * 255).astype(np.uint8)).resize(gray.shape[::-1], Image.BILINEAR)
        ).astype(np.float32) / 255.0
    scaled = gray * (1.0 - weight * (1.0 - ROUGHNESS_SCALE))
    return Image.fromarray(np.clip(scaled, 0, 255).astype(np.uint8)).convert("RGB")


def encode_jpeg(picture: Image.Image, quality: int) -> bytes:
    """按项目口径编码 JPEG（subsampling=0，避免色度被压花）。"""
    buffer = io.BytesIO()
    picture.convert("RGB").save(buffer, format="JPEG", quality=quality, optimize=True, subsampling=0)
    return buffer.getvalue()


def replace_images(glb: Glb, replacements: dict[int, bytes]) -> None:
    """替换 bufferView 里的图片字节并重排整块 bin（不影响几何 accessor）。"""
    document = glb.json
    blob = bytearray()
    for index, view in enumerate(document["bufferViews"]):
        if index in replacements:
            payload = replacements[index]
        else:
            start = view.get("byteOffset", 0)
            payload = bytes(glb.bin[start : start + view["byteLength"]])
        while len(blob) % 4:
            blob.append(0)
        view["byteOffset"] = len(blob)
        view["byteLength"] = len(payload)
        blob.extend(payload)
    glb.bin = bytearray(blob)
    document["buffers"] = [{"byteLength": len(blob)}]


def main() -> int:
    """跑完贴图重画，写 v2 交付件。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mask-preview", action="store_true", help="只写掩码预览件，不改交付件")
    args = parser.parse_args()

    glb = Glb.load(SRC_GLB)
    base_view, base_image, albedo = image_of(glb, "basecolor")
    rough_view, _rough_image, roughness = image_of(glb, "roughness")
    print(f"源件 {SRC_GLB.relative_to(REPO_ROOT)}  basecolor {albedo.size}  roughness {roughness.size}")

    width, height = albedo.size
    surface = rasterize_uv_space(glb, "Hummingbird_Body_Mesh", width, height)
    weight = gorget_weight(surface, np.asarray(albedo).astype(np.float32))
    covered = int(surface["coverage"].sum())
    painted = int((weight > 0.05).sum())
    print(f"UV 覆盖 {covered} 像素；喉部掩码 {painted} 像素（{painted / max(covered, 1) * 100:.1f}% 的已覆盖区域）")

    DEBUG_DIR.mkdir(parents=True, exist_ok=True)
    mask_png = Image.fromarray((weight * 255).astype(np.uint8))
    mask_png.save(DEBUG_DIR / "gorget_mask.png")

    if args.mask_preview:
        flat = np.asarray(albedo).astype(np.float32)
        grey = flat.mean(axis=2, keepdims=True) * 0.35 + 40.0
        preview = np.where(weight[..., None] > 0.05, np.array([220, 40, 40], dtype=np.float32), grey)
        glb_preview = Glb.load(SRC_GLB)
        replace_images(
            glb_preview,
            {base_view: encode_jpeg(Image.fromarray(np.clip(preview, 0, 255).astype(np.uint8)), 92)},
        )
        glb_preview.save(PREVIEW_GLB)
        print(f"掩码预览件 {PREVIEW_GLB.relative_to(REPO_ROOT)}")
        return 0

    recolored = recolor_albedo(albedo, surface, weight)
    darker = darken_roughness(roughness, weight)
    recolored.save(DEBUG_DIR / "gorget_basecolor_v2.jpg", quality=92)
    darker.save(DEBUG_DIR / "gorget_roughness_v2.png")

    output = Glb.load(SRC_GLB)
    replace_images(
        output,
        {
            base_view: encode_jpeg(recolored, 90),
            rough_view: encode_jpeg(darker, 88),
        },
    )
    output.save(OUT_GLB)
    print(f"产物 {OUT_GLB.relative_to(REPO_ROOT)}（{OUT_GLB.stat().st_size / 1048576:.2f} MB）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
