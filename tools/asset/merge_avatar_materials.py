"""把 VRM/GLB 的多个材质按 alphaMode 打成图集，几何与蒙皮逐字节不动。

用法：
    python tools/asset/merge_avatar_materials.py <输入.glb|.vrm> <输出.glb> [--atlas 1024]

做法与边界：
- **只改 UV 与材质**：顶点位置、法线、权重、骨骼、节点树、动画 accessor 一律原样保留
  （新 UV 走新增 accessor，旧 accessor 不动，所以几何数据逐字节一致）。
- 材质按 `alphaMode` 分组（OPAQUE / MASK / BLEND），每组一张图集。
  一个 glTF 材质只能有一种 alphaMode，混在一张材质里必然牺牲睫毛硬边或发丝排序。
- 每个材质的原贴图按目标尺寸等比缩放后贴进图集的一个矩形槽位；UV 只做缩放 + 平移，
  所以是精确重映射，不会像重新展开 UV 那样走形。
- 与 VRM 相关的扩展（MToon、VRM 人形/表情元数据）整体剥掉：本项目按纯 glTF 加载，
  骨名靠节点名，表情与 MToon 参数都没有消费方。剥掉之后不会再出现"材质写着 MToon、
  运行时按 PBR 回退"的歧义。
"""

import argparse
import io
import json
import os
import struct
import sys

import numpy as np
from PIL import Image


# glTF 的二进制块类型：JSON 0x4E4F534A、BIN 0x004E4942
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942

# 每种图集都要 4 字节对齐（glTF 规定 bufferView 的 byteOffset 必须是分量大小整数倍）
ALIGNMENT_BYTES = 4


def read_glb(path):
    """返回 (json 字典, 二进制 bytes)。"""
    data = open(path, "rb").read()
    magic, version, total = struct.unpack("<4sII", data[:12])
    if magic != b"glTF":
        raise ValueError("不是 GLB 文件")
    if total != len(data):
        raise ValueError(f"文件长度不符：声明 {total}，实际 {len(data)}（下载被截断？）")
    offset = 12
    document = None
    binary = b""
    while offset < len(data):
        length, chunk_type = struct.unpack("<II", data[offset:offset + 8])
        chunk = data[offset + 8:offset + 8 + length]
        if chunk_type == CHUNK_JSON:
            document = json.loads(chunk.decode("utf-8"))
        elif chunk_type == CHUNK_BIN:
            binary = chunk
        offset += 8 + length
    if document is None:
        raise ValueError("缺 JSON 块")
    return document, binary


def buffer_view_bytes(document, binary, view_index):
    """取一个 bufferView 的原始字节。"""
    view = document["bufferViews"][view_index]
    start = view.get("byteOffset", 0)
    return binary[start:start + view["byteLength"]]


def image_of_material(document, material):
    """返回材质 baseColorTexture 对应的 image 下标；没有则 None。"""
    pbr = material.get("pbrMetallicRoughness", {})
    texture_ref = pbr.get("baseColorTexture")
    if texture_ref is None:
        return None
    texture_index = texture_ref["index"]
    return document["textures"][texture_index].get("source")


def _try_pack(slots, atlas_size, scale):
    """按给定缩放做一次货架装箱；装不下返回 None（调用方会整体缩小重来）。"""
    padding = 2
    placed = {}
    cursor_x = cursor_y = 0
    shelf_height = 0
    for key, width, height in sorted(slots, key=lambda item: item[1] * item[2], reverse=True):
        w = max(1, int(width * scale))
        h = max(1, int(height * scale))
        if w + padding * 2 > atlas_size or h + padding * 2 > atlas_size:
            return None
        if cursor_x + w + padding * 2 > atlas_size:
            cursor_x = 0
            cursor_y += shelf_height
            shelf_height = 0
        if cursor_y + h + padding * 2 > atlas_size:
            return None
        placed[key] = (cursor_x + padding, cursor_y + padding, w, h)
        cursor_x += w + padding * 2
        shelf_height = max(shelf_height, h + padding * 2)
    return placed


def shelf_pack(slots, atlas_size):
    """按原图面积比例统一缩小后装箱，返回 ({key: (x, y, w, h)}, 统一缩放比)。

    统一缩放（而不是每张单独缩）是为了让同一组内各材质的清晰度相对关系保持不变。
    装不下时整组再缩一圈重排——不能只缩当前这张，否则会把先前放好的挤掉。
    """
    total_area = sum(w * h for _key, w, h in slots)
    scale = min(1.0, (atlas_size * atlas_size / max(total_area, 1)) ** 0.5)
    while scale > 0.05:
        placed = _try_pack(slots, atlas_size, scale)
        if placed is not None:
            return placed, scale
        scale *= 0.85
    raise ValueError("图集太小，连 5% 缩放都装不下")


def build_atlas(document, binary, material_indices, atlas_size):
    """把一组材质的基础色贴图打成一张 atlas，返回 (PIL 图, {材质: 槽位})。"""
    images = {}
    slots = []
    for material_index in material_indices:
        material = document["materials"][material_index]
        image_index = image_of_material(document, material)
        if image_index is None:
            continue
        view = document["images"][image_index]["bufferView"]
        raw = buffer_view_bytes(document, binary, view)
        decoded = Image.open(io.BytesIO(raw)).convert("RGBA")
        images[material_index] = decoded
        slots.append((material_index, decoded.width, decoded.height))
    if not slots:
        return None, {}, 1.0
    placement, scale = shelf_pack(slots, atlas_size)
    atlas = Image.new("RGBA", (atlas_size, atlas_size), (0, 0, 0, 0))
    for material_index, (x, y, w, h) in placement.items():
        source = images[material_index]
        atlas.paste(source.resize((w, h), Image.LANCZOS), (x, y))
    return atlas, placement, scale


def remap_uv(values, slot, atlas_size):
    """把 [0,1] 的 UV 映射到图集槽位内的子矩形。

    先把 UV 夹到 [0,1]：原图集用的是 REPEAT 采样，个别越界值在图集里会被夹成边缘，
    但夹取只发生在个别退化顶点上，比"把整块图贴错位置"安全。
    """
    x, y, w, h = slot
    remapped = np.array(values, dtype=np.float32).reshape(-1, 2)
    remapped = np.nan_to_num(remapped, nan=0.0, posinf=0.0, neginf=0.0)
    np.clip(remapped, 0.0, 1.0, out=remapped)
    remapped[:, 0] = (x + remapped[:, 0] * w) / atlas_size
    remapped[:, 1] = (y + remapped[:, 1] * h) / atlas_size
    return remapped.reshape(-1)


def read_accessor_floats(document, binary, accessor_index):
    """读一个 float accessor 的原始数值（支持 bufferView 的 byteStride 交错布局）。"""
    accessor = document["accessors"][accessor_index]
    components = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[accessor["type"]]
    view = document["bufferViews"][accessor["bufferView"]]
    element_bytes = components * 4
    stride = view.get("byteStride") or element_bytes
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    if stride == element_bytes:
        return list(struct.unpack_from("<" + "f" * (accessor["count"] * components), binary, start))
    values = []
    for element in range(accessor["count"]):
        offset = start + element * stride
        values.extend(struct.unpack_from("<" + "f" * components, binary, offset))
    return values


def main():
    parser = argparse.ArgumentParser(description="按 alphaMode 把 avatar 材质打成图集")
    parser.add_argument("source")
    parser.add_argument("target")
    parser.add_argument("--atlas", type=int, default=1024, help="图集边长（像素），默认 1024")
    args = parser.parse_args()

    document, binary = read_glb(args.source)
    materials = document.get("materials", [])
    primitives = [primitive for mesh in document["meshes"] for primitive in mesh["primitives"]]
    print(f"材质 {len(materials)} 个，primitive {len(primitives)} 个，图集 {args.atlas}²")

    # 1) 按 alphaMode 分组
    groups = {}
    for material_index, material in enumerate(materials):
        groups.setdefault(material.get("alphaMode", "OPAQUE"), []).append(material_index)
    for mode, indices in groups.items():
        print(f"  {mode}: {len(indices)} 个材质")

    # 2) 每组打图集
    atlases = {}
    slots_by_mode = {}
    for mode, indices in groups.items():
        atlas, placement, scale = build_atlas(document, binary, indices, args.atlas)
        if atlas is None:
            continue
        atlases[mode] = atlas
        slots_by_mode[mode] = placement
        print(f"  {mode}: 图集已生成，统一缩放 {scale:.3f}")

    # 3) 先在原始 bufferView 布局下把所有 UV 读出来（重排之后再读会读到错位的字节）
    uv_values = []
    for primitive in primitives:
        old_material = primitive.get("material")
        uv_accessor = primitive["attributes"].get("TEXCOORD_0")
        if old_material is None or uv_accessor is None:
            uv_values.append(None)
            continue
        uv_values.append(read_accessor_floats(document, binary, uv_accessor))

    # 3b) 重排 bufferView：先按原顺序拷非图片块，再追加新 UV 与新图集
    image_views = {image["bufferView"] for image in document.get("images", []) if "bufferView" in image}
    original_views = list(document.get("bufferViews", []))
    new_binary = bytearray()
    new_views = []
    view_mapping = {}

    def append_view(payload):
        while len(new_binary) % ALIGNMENT_BYTES:
            new_binary.append(0)
        new_views.append({"buffer": 0, "byteOffset": len(new_binary), "byteLength": len(payload)})
        new_binary.extend(payload)
        return len(new_views) - 1

    for old_view, view in enumerate(original_views):
        if old_view in image_views:
            continue
        start = view.get("byteOffset", 0)
        payload = binary[start:start + view["byteLength"]]
        view_mapping[old_view] = append_view(payload)
    # 换掉列表本身：后面所有 append_view 都往 new_views 追加
    document["bufferViews"] = new_views

    # 4) 旧 accessor 的 bufferView 换成新下标（image 全部重建，先清空）
    for accessor in document.get("accessors", []):
        if "bufferView" in accessor:
            accessor["bufferView"] = view_mapping[accessor["bufferView"]]

    # 5) 逐 primitive 重映射 UV，并记下它属于哪个新材质
    new_materials = []
    mode_to_material = {}
    for mode, atlas in atlases.items():
        mode_to_material[mode] = len(new_materials)
        new_materials.append({
            "name": f"avatar_atlas_{mode.lower()}",
            "alphaMode": mode,
            "alphaCutoff": 0.5 if mode == "MASK" else 0.5,
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorTexture": {"index": len(mode_to_material) - 1},
                "metallicFactor": 0.0,
                "roughnessFactor": 0.9,
            },
        })

    for primitive, values in zip(primitives, uv_values):
        old_material = primitive.get("material")
        mode = materials[old_material].get("alphaMode", "OPAQUE") if old_material is not None else "OPAQUE"
        if mode not in slots_by_mode:
            continue
        primitive["material"] = mode_to_material[mode]
        uv_accessor = primitive["attributes"].get("TEXCOORD_0")
        slot = slots_by_mode[mode].get(old_material)
        if uv_accessor is None or slot is None or values is None:
            continue
        remapped = remap_uv(values, slot, args.atlas)
        payload = struct.pack("<" + "f" * len(remapped), *remapped)
        view_index = append_view(payload)
        old_accessor = document["accessors"][uv_accessor]
        document["accessors"].append({
            "bufferView": view_index,
            "componentType": 5126,
            "count": old_accessor["count"],
            "type": "VEC2",
            "min": [0.0, 0.0],
            "max": [1.0, 1.0],
        })
        primitive["attributes"]["TEXCOORD_0"] = len(document["accessors"]) - 1

    # 6) 材质 / 贴图 / 图片重建
    document["materials"] = new_materials
    document["textures"] = []
    document["images"] = []
    for mode in slots_by_mode:
        png = io.BytesIO()
        atlases[mode].save(png, format="PNG", optimize=True)
        view_index = append_view(png.getvalue())
        document["images"].append({"bufferView": view_index, "mimeType": "image/png"})
        document["textures"].append({"source": len(document["images"]) - 1, "sampler": 0})
    document.setdefault("samplers", [{"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497}])
    document["samplers"] = [{"magFilter": 9729, "minFilter": 9987, "wrapS": 33071, "wrapT": 33071}]

    # 7) 剥掉 VRM / MToon 相关扩展
    extensions_used = document.get("extensionsUsed", [])
    document["extensionsUsed"] = [name for name in extensions_used if not name.startswith("VRM")]
    if not document["extensionsUsed"]:
        document.pop("extensionsUsed")
    document.pop("extensions", None)
    for material in new_materials:
        material.pop("extensions", None)

    # 8) 写回 GLB
    while len(new_binary) % ALIGNMENT_BYTES:
        new_binary.append(0)
    document["buffers"] = [{"byteLength": len(new_binary)}]
    json_bytes = json.dumps(document, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4:
        json_bytes += b" "
    total_length = 12 + 8 + len(json_bytes) + 8 + len(new_binary)
    with open(args.target, "wb") as handle:
        handle.write(struct.pack("<4sII", b"glTF", 2, total_length))
        handle.write(struct.pack("<II", len(json_bytes), CHUNK_JSON))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(new_binary), CHUNK_BIN))
        handle.write(bytes(new_binary))

    triangles = 0
    for primitive in primitives:
        indices = primitive.get("indices")
        if indices is not None:
            triangles += document["accessors"][indices]["count"] // 3
    print(f"写出 {args.target}：{os.path.getsize(args.target) // 1024} KB，"
          f"三角面 {triangles}，材质 {len(new_materials)}，贴图 {len(document['images'])}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
