"""GLB 静态检查：不花额度就能判断一个生成模型是否适合本项目。

检查项直接对应项目约束：
- 三角面数（移动级 SoC 上一体机实时渲染，单模型必须够小）
- 真实尺寸（与真实房间同尺度，舱段部件按米算，不是厘米小摆件）
- 材质/贴图数量（决定 draw call、显存占用）
- 贴图分辨率（一体机显存敏感）
- 是否带动画/骨骼（本项目 3D 资源是静态部件，不用 SkinnedMeshRenderer）
"""

from __future__ import annotations

import json
import struct
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

GLB_MAGIC = b"glTF"
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942


def read_glb(path: Path) -> Tuple[Dict[str, Any], bytes]:
    with open(path, "rb") as fh:
        header = fh.read(12)
        if len(header) < 12:
            raise ValueError("文件过短，不是 GLB")
        magic, version, total_length = struct.unpack("<4sII", header)
        if magic != GLB_MAGIC:
            raise ValueError("不是 GLB 文件（magic 不匹配）")
        doc: Optional[Dict[str, Any]] = None
        bin_data = b""
        while fh.tell() < total_length:
            chunk_header = fh.read(8)
            if len(chunk_header) < 8:
                break
            chunk_length, chunk_type = struct.unpack("<II", chunk_header)
            chunk = fh.read(chunk_length)
            if chunk_type == CHUNK_JSON:
                doc = json.loads(chunk.decode("utf-8"))
            elif chunk_type == CHUNK_BIN:
                bin_data = chunk
        if doc is None:
            raise ValueError("GLB 缺少 JSON chunk")
        return doc, bin_data


def _image_size(doc: Dict[str, Any], bin_data: bytes, image: Dict[str, Any]) -> Optional[Tuple[int, int]]:
    if "bufferView" not in image:
        return None
    view = doc["bufferViews"][image["bufferView"]]
    offset = view.get("byteOffset", 0)
    length = view["byteLength"]
    blob = bin_data[offset : offset + length]

    if blob[:8] == b"\x89PNG\r\n\x1a\n" and len(blob) >= 24:
        width, height = struct.unpack(">II", blob[16:24])
        return int(width), int(height)

    if blob[:2] == b"\xff\xd8":
        i = 2
        while i + 8 < len(blob):
            if blob[i] != 0xFF:
                i += 1
                continue
            marker = blob[i + 1]
            if marker in (0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF):
                height, width = struct.unpack(">HH", blob[i + 5 : i + 9])
                return int(width), int(height)
            segment = struct.unpack(">H", blob[i + 2 : i + 4])[0]
            i += 2 + segment
    return None


def inspect(path: Path) -> Dict[str, Any]:
    doc, bin_data = read_glb(path)

    triangles = 0
    primitives = 0
    bbox_min = [float("inf")] * 3
    bbox_max = [float("-inf")] * 3
    accessors = doc.get("accessors", [])

    for mesh in doc.get("meshes", []):
        for prim in mesh.get("primitives", []):
            primitives += 1
            if prim.get("mode", 4) != 4:
                continue
            attrs = prim.get("attributes", {})
            if "indices" in prim:
                count = accessors[prim["indices"]]["count"]
            elif "POSITION" in attrs:
                count = accessors[attrs["POSITION"]]["count"]
            else:
                continue
            triangles += count // 3
            if "POSITION" in attrs:
                acc = accessors[attrs["POSITION"]]
                if "min" in acc and "max" in acc:
                    for axis in range(3):
                        bbox_min[axis] = min(bbox_min[axis], acc["min"][axis])
                        bbox_max[axis] = max(bbox_max[axis], acc["max"][axis])

    has_bbox = bbox_min[0] != float("inf")
    size = [round(bbox_max[i] - bbox_min[i], 4) for i in range(3)] if has_bbox else None

    images = doc.get("images", [])
    texture_sizes: List[Optional[Tuple[int, int]]] = [_image_size(doc, bin_data, img) for img in images]

    scaled_nodes = [
        node.get("name") or f"node[{i}]"
        for i, node in enumerate(doc.get("nodes", []))
        if "scale" in node and any(abs(s - 1.0) > 1e-4 for s in node["scale"])
    ]

    return {
        "file": str(path),
        "bytes": Path(path).stat().st_size,
        "triangles": triangles,
        "primitives": primitives,
        "meshes": len(doc.get("meshes", [])),
        "materials": len(doc.get("materials", [])),
        "textures": len(doc.get("textures", [])),
        "images": len(images),
        "texture_sizes": [list(s) if s else None for s in texture_sizes],
        "skins": len(doc.get("skins", [])),
        "animations": len(doc.get("animations", [])),
        "nodes": len(doc.get("nodes", [])),
        "bbox_min": [round(v, 4) for v in bbox_min] if has_bbox else None,
        "bbox_max": [round(v, 4) for v in bbox_max] if has_bbox else None,
        "size_m": size,
        "node_scales": scaled_nodes,
        "generator": (doc.get("asset") or {}).get("generator"),
    }


# @probe tool.glb-budget | 面数上限, 真实尺寸, 禁止骨骼
def check(
    info: Dict[str, Any],
    *,
    max_triangles: Optional[int] = None,
    expect_height_m: Optional[float] = None,
    height_tolerance: float = 0.25,
    max_materials: Optional[int] = None,
    max_texture: Optional[int] = None,
    allow_skin: bool = False,
) -> List[str]:
    problems: List[str] = []

    if max_triangles is not None and info["triangles"] > max_triangles:
        problems.append(f"三角面 {info['triangles']} > 上限 {max_triangles}")

    if expect_height_m is not None:
        size = info.get("size_m")
        if not size:
            problems.append("模型没有 POSITION 包围盒，无法校验尺寸")
        else:
            height = size[1]
            low = expect_height_m * (1 - height_tolerance)
            high = expect_height_m * (1 + height_tolerance)
            if not (low <= height <= high):
                problems.append(
                    f"高度 {height:.4f} m 超出预期 {low:.4f}–{high:.4f} m（目标 {expect_height_m} m）"
                )

    if max_materials is not None and info["materials"] > max_materials:
        problems.append(f"材质数 {info['materials']} > 上限 {max_materials}")

    if max_texture is not None:
        for size in info.get("texture_sizes", []):
            if size and max(size) > max_texture:
                problems.append(f"贴图 {size[0]}x{size[1]} 超过上限 {max_texture}")

    if not allow_skin and info.get("skins"):
        problems.append(f"包含 {info['skins']} 个骨骼，2000 单位方案应改用 VAT/程序化动画")

    if info.get("node_scales"):
        problems.append(
            "存在非 1.0 的节点缩放：" + ", ".join(info["node_scales"]) + "（影响实例化与合批）"
        )

    return problems
