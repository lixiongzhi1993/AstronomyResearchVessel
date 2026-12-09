"""把任意 GLB「烘平」成单网格 + 单水晶材质，并写出干净的 glTF 2.0。

## 为什么需要它（而不是像 `crystalize_glb.py` 那样只改材质）

第三方资产常见三件麻烦事，直接改材质解决不了：

1. **量化顶点**：`POSITION` 存 int16、靠 `normalized: true` 与节点 `scale` 还原
   （`KHR_mesh_quantization`）。漏掉归一化规则，顶点会放大 32767 倍。
2. **必需扩展**：`KHR_mesh_quantization` / `EXT_texture_webp` 常写在 `extensionsRequired` 里。
   加载器不认就**拒绝加载整个模型**，而不是降级。
3. **面数与尺度不受控**：AI 生成的写实件动辄 2 万面、尺寸比实物大近 10 倍，
   直接入库会同时破面数预算和"真实米"约定。

所以这里做的是「烘」：顶点按归一化规则还原成 float32 → 乘节点变换 → **按位置焊接**
（焊接后才有共享边，减面才不会裂）→ 可选四边面坍缩减面 → 全部合成单网格单材质 →
不写 `extensionsRequired`。

## 用法

    # 只换水晶材质，保留原面数
    python tools/asset/bake_crystal_asset.py in.glb --out out.glb

    # 减到 6,000 面以内，并缩放到真实高度 0.20 m
    python tools/asset/bake_crystal_asset.py in.glb --out out.glb \
        --target-triangles 6000 --height-m 0.20

    # 剔除子网格 / 保留原原点
    python tools/asset/bake_crystal_asset.py in.glb --out out.glb --drop-mesh 2 --keep-origin
"""

from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path

import numpy as np

# ---- 水晶光学参数：与 build_crystal_instruments.py / crystalize_glb.py 同源 ----
TRANSMISSION_FACTOR = 0.68
IOR = 1.55
ATTENUATION_COLOR = [0.36, 0.72, 1.00]
ATTENUATION_DISTANCE_M = 0.18
THICKNESS_FACTOR_M = 0.15
CLEARCOAT_FACTOR = 1.0
CLEARCOAT_ROUGHNESS = 0.03
IRIDESCENCE_FACTOR = 0.35
CRYSTAL_BASE_COLOR = [0.965, 0.982, 1.000, 1.0]
ROUGHNESS = 0.06

TRANSMISSION_EXTENSION = "KHR_materials_transmission"
VOLUME_EXTENSION = "KHR_materials_volume"
IOR_EXTENSION = "KHR_materials_ior"
CLEARCOAT_EXTENSION = "KHR_materials_clearcoat"
IRIDESCENCE_EXTENSION = "KHR_materials_iridescence"

# 焊接精度（米）：1e-5 m = 0.01 mm。比任何一体机像素尺度都细，不会误并不同顶点；
# 又足以吸收 float32 往返与减面器产生的微小抖动（否则相邻面之间会留缝）。
WELD_TOLERANCE_M = 1e-5

COMPONENT_TYPES = {
    5120: (np.int8, 1),
    5121: (np.uint8, 1),
    5122: (np.int16, 2),
    5123: (np.uint16, 2),
    5125: (np.uint32, 4),
    5126: (np.float32, 4),
}
TYPE_COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


def read_glb(path: Path) -> tuple[dict, bytes]:
    """拆出 GLB 的 JSON 文档与 BIN chunk。"""
    blob = path.read_bytes()
    if blob[:4] != b"glTF":
        raise SystemExit(f"{path} 不是 GLB")
    json_length = struct.unpack_from("<I", blob, 12)[0]
    document = json.loads(blob[20 : 20 + json_length])
    binary_start = 20 + json_length
    binary = b""
    if binary_start + 8 <= len(blob):
        binary_length = struct.unpack_from("<I", blob, binary_start)[0]
        binary = blob[binary_start + 8 : binary_start + 8 + binary_length]
    return document, binary


def read_accessor(document: dict, binary: bytes, index: int) -> np.ndarray:
    """读出一个 accessor 的数组（`normalized` 整数按满量程还原成 float）。"""
    accessor = document["accessors"][index]
    view = document["bufferViews"][accessor["bufferView"]]
    dtype, item_size = COMPONENT_TYPES[accessor["componentType"]]
    components = TYPE_COMPONENTS[accessor["type"]]
    element_size = item_size * components
    stride = view.get("byteStride") or element_size
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    count = accessor["count"]

    if stride == element_size:
        flat = np.frombuffer(binary, dtype=dtype, count=count * components, offset=start)
        values = flat.reshape(count, components).astype(np.float64)
    else:
        values = np.empty((count, components), dtype=np.float64)
        for row in range(count):
            offset = start + row * stride
            values[row] = np.frombuffer(binary, dtype=dtype, count=components, offset=offset)

    # `normalized: true` ⇒ 整数按该类型的满量程映射到 [0,1] 或 [-1,1]。
    # 漏掉这一步是 `KHR_mesh_quantization` 资产最常见的错：顶点被放大 32767 倍。
    if accessor.get("normalized"):
        if dtype == np.int16:
            values /= 32767.0
        elif dtype == np.uint16:
            values /= 65535.0
        elif dtype == np.int8:
            values = np.maximum(values / 127.0, -1.0)
        elif dtype == np.uint8:
            values /= 255.0
    return values


def node_matrix(node: dict) -> np.ndarray:
    """把一个节点的 TRS（或 matrix）折成 4×4 变换矩阵。"""
    if "matrix" in node:
        return np.array(node["matrix"], dtype=np.float64).reshape(4, 4).T  # glTF 是列主序
    translation = np.array(node.get("translation", [0.0, 0.0, 0.0]), dtype=np.float64)
    scale = np.array(node.get("scale", [1.0, 1.0, 1.0]), dtype=np.float64)
    x, y, z, w = node.get("rotation", [0.0, 0.0, 0.0, 1.0])
    rotation = np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
    ])
    matrix = np.eye(4)
    matrix[:3, :3] = rotation * scale
    matrix[:3, 3] = translation
    return matrix


def collect_geometry(document: dict, binary: bytes, drop_meshes: set[int]) -> tuple[np.ndarray, np.ndarray]:
    """遍历节点树，返回世界坐标的 `(顶点, 三角面索引)`。

    顶点**按位置焊接**：同一位置的多个副本合成一个。焊接是减面的前提
    （不共享边的三角面各自独立，坍缩时会在接缝处裂开），也能把
    "三角面汤"（每面 3 个独立顶点）压回可用的规模。
    """
    positions: list[np.ndarray] = []
    faces: list[np.ndarray] = []
    offset = 0

    def visit(index: int, parent: np.ndarray) -> None:
        nonlocal offset
        node = document["nodes"][index]
        world = parent @ node_matrix(node)
        mesh_index = node.get("mesh")
        if mesh_index is not None and mesh_index not in drop_meshes:
            for primitive in document["meshes"][mesh_index]["primitives"]:
                if primitive.get("mode", 4) != 4:
                    continue  # 只处理三角形；线 / 点在我们这里没有意义
                if "KHR_draco_mesh_compression" in primitive.get("extensions", {}):
                    raise SystemExit("不支持 Draco 压缩，请先用其它工具解压")
                local = read_accessor(document, binary, primitive["attributes"]["POSITION"])
                homogeneous = np.hstack([local, np.ones((len(local), 1))])
                world_positions = (world @ homogeneous.T).T[:, :3]

                if "indices" in primitive:
                    indices = read_accessor(document, binary, primitive["indices"]).astype(np.int64).ravel()
                else:
                    indices = np.arange(len(world_positions), dtype=np.int64)
                usable = len(indices) // 3 * 3
                positions.append(world_positions)
                faces.append(indices[:usable].reshape(-1, 3) + offset)
                offset += len(world_positions)
        for child in node.get("children", []):
            visit(child, world)

    scene_index = document.get("scene", 0)
    for root in document["scenes"][scene_index].get("nodes", []):
        visit(root, np.eye(4))
    if not positions:
        raise SystemExit("没有采集到任何三角面")
    return weld(np.vstack(positions), np.vstack(faces))


def weld(vertices: np.ndarray, faces: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """按位置焊接顶点，并丢掉焊接后退化的三角面。"""
    quantum = np.round(vertices / WELD_TOLERANCE_M).astype(np.int64)
    _, first_index, inverse = np.unique(quantum, axis=0, return_index=True, return_inverse=True)
    welded_vertices = vertices[first_index]
    welded_faces = inverse.ravel()[faces]

    # 焊接后某些三角面的两个角会落到同一顶点（薄片折叠处），这些面已经退化成线，必须丢
    keep = (
        (welded_faces[:, 0] != welded_faces[:, 1])
        & (welded_faces[:, 1] != welded_faces[:, 2])
        & (welded_faces[:, 0] != welded_faces[:, 2])
    )
    return welded_vertices, welded_faces[keep]


def decimate(vertices: np.ndarray, faces: np.ndarray, target_triangles: int) -> tuple[np.ndarray, np.ndarray]:
    """四边面坍缩减面到目标面数（`fast_simplification`，无额外依赖）。"""
    import fast_simplification

    current = len(faces)
    if target_triangles >= current:
        print(f"[skip] 已是 {current:,} 面，不超过目标 {target_triangles:,}")
        return vertices, faces
    reduction = 1.0 - target_triangles / current
    new_vertices, new_faces = fast_simplification.simplify(vertices, faces, reduction)
    return np.asarray(new_vertices, dtype=np.float64), np.asarray(new_faces, dtype=np.int64)


def compute_normals(vertices: np.ndarray, faces: np.ndarray) -> np.ndarray:
    """按面积加权把面法线摊到顶点（平滑着色）。

    水晶件要「抛光玻璃」而不是「多面体沙砾」，所以用共享法线；
    棱线的高光由 `clearcoat` 层给，不靠 flat shading。
    """
    normals = np.zeros_like(vertices)
    edge1 = vertices[faces[:, 1]] - vertices[faces[:, 0]]
    edge2 = vertices[faces[:, 2]] - vertices[faces[:, 0]]
    face_normals = np.cross(edge1, edge2)  # 未归一化 ⇒ 模长即面积，天然面积加权
    for corner in range(3):
        np.add.at(normals, faces[:, corner], face_normals)
    lengths = np.linalg.norm(normals, axis=1, keepdims=True)
    lengths[lengths == 0.0] = 1.0
    return normals / lengths


def scale_to_height(vertices: np.ndarray, height_m: float) -> np.ndarray:
    """等比缩放到指定总高（米）。用于把 AI 生成件拉回真实尺度。"""
    current = vertices[:, 1].max() - vertices[:, 1].min()
    if current <= 0.0:
        raise SystemExit("模型高度为 0，无法按高度缩放")
    factor = height_m / current
    print(f"[scale] 高度 {current:.3f} m → {height_m:.3f} m（系数 {factor:.4f}）")
    return vertices * factor


def place_on_ground(vertices: np.ndarray) -> np.ndarray:
    """水平居中、底面贴 y=0，让使用方不必再猜原点在哪。"""
    low = vertices.min(axis=0)
    high = vertices.max(axis=0)
    shifted = vertices.copy()
    shifted[:, 0] -= (low[0] + high[0]) / 2.0
    shifted[:, 2] -= (low[2] + high[2]) / 2.0
    shifted[:, 1] -= low[1]
    return shifted


def write_crystal_glb(path: Path, vertices: np.ndarray, faces: np.ndarray) -> None:
    """写出单网格 / 单材质 / 无贴图的结晶 GLB。"""
    normals = compute_normals(vertices, faces)
    index_dtype = np.uint16 if len(vertices) <= 65535 else np.uint32

    binary = bytearray()
    buffer_views: list[dict] = []
    accessors: list[dict] = []

    def add_block(block: np.ndarray, component_type: int, accessor_type: str,
                  with_bounds: bool, count: int) -> None:
        while len(binary) % 4:  # bufferView 起点必须 4 字节对齐
            binary.append(0)
        offset = len(binary)
        payload = block.tobytes()
        binary.extend(payload)
        buffer_views.append({"buffer": 0, "byteOffset": offset, "byteLength": len(payload)})
        accessor = {
            "bufferView": len(buffer_views) - 1,
            "componentType": component_type,
            "count": count,
            "type": accessor_type,
        }
        if with_bounds:
            accessor["min"] = [float(value) for value in block.min(axis=0)]
            accessor["max"] = [float(value) for value in block.max(axis=0)]
        accessors.append(accessor)

    add_block(vertices.astype(np.float32), 5126, "VEC3", True, len(vertices))
    add_block(normals.astype(np.float32), 5126, "VEC3", False, len(normals))
    add_block(faces.astype(index_dtype).ravel(), 5123 if index_dtype == np.uint16 else 5125,
              "SCALAR", False, faces.size)

    document = {
        "asset": {"version": "2.0", "generator": "SpaceTraveler bake_crystal_asset.py"},
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"name": "asset", "mesh": 0}],
        "meshes": [{
            "name": "asset",
            "primitives": [{
                "attributes": {"POSITION": 0, "NORMAL": 1},
                "indices": 2,
                "material": 0,
                "mode": 4,
            }],
        }],
        "materials": [{
            "name": "crystal",
            "alphaMode": "OPAQUE",     # 与 transmission 不可叠加，见 build_crystal_instruments.py
            "doubleSided": True,       # 薄壳件单面剔除会露出"洞"
            "pbrMetallicRoughness": {
                "baseColorFactor": CRYSTAL_BASE_COLOR,
                "metallicFactor": 0.0,
                "roughnessFactor": ROUGHNESS,
            },
            "extensions": {
                TRANSMISSION_EXTENSION: {"transmissionFactor": TRANSMISSION_FACTOR},
                VOLUME_EXTENSION: {
                    "thicknessFactor": THICKNESS_FACTOR_M,
                    "attenuationDistance": ATTENUATION_DISTANCE_M,
                    "attenuationColor": ATTENUATION_COLOR,
                },
                IOR_EXTENSION: {"ior": IOR},
                CLEARCOAT_EXTENSION: {
                    "clearcoatFactor": CLEARCOAT_FACTOR,
                    "clearcoatRoughnessFactor": CLEARCOAT_ROUGHNESS,
                },
                IRIDESCENCE_EXTENSION: {
                    "iridescenceFactor": IRIDESCENCE_FACTOR,
                    "iridescenceIor": 1.32,
                    "iridescenceThicknessMinimum": 180.0,
                    "iridescenceThicknessMaximum": 520.0,
                },
            },
        }],
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(binary)}],
        # 只声明 Used，不声明 Required：不认扩展的加载器安静退回白瓷件而不是拒绝加载
        "extensionsUsed": [
            TRANSMISSION_EXTENSION,
            VOLUME_EXTENSION,
            IOR_EXTENSION,
            CLEARCOAT_EXTENSION,
            IRIDESCENCE_EXTENSION,
        ],
    }

    json_bytes = json.dumps(document, separators=(",", ":")).encode("utf-8")
    json_bytes += b" " * ((4 - len(json_bytes) % 4) % 4)
    binary += b"\x00" * ((4 - len(binary) % 4) % 4)
    body = (
        struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
        + struct.pack("<II", len(binary), 0x004E4942) + bytes(binary)
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(struct.pack("<III", 0x46546C67, 2, 12 + len(body)) + body)


def main() -> int:
    parser = argparse.ArgumentParser(description="把 GLB 烘成单网格单水晶材质（去量化、去贴图、可减面、可定尺）")
    parser.add_argument("input", type=Path, help="输入 .glb")
    parser.add_argument("--out", type=Path, required=True, help="输出 .glb")
    parser.add_argument("--drop-mesh", type=int, action="append", default=[],
                        help="按 mesh 序号剔除子网格（可重复）")
    parser.add_argument("--target-triangles", type=int, default=None,
                        help="减面目标（面数）；不给就不减")
    parser.add_argument("--height-m", type=float, default=None,
                        help="等比缩放到指定总高（米）；不给就保持原尺寸")
    parser.add_argument("--keep-origin", action="store_true",
                        help="不重新摆位（默认水平居中并让底面贴 y=0）")
    args = parser.parse_args()

    document, binary = read_glb(args.input)
    vertices, faces = collect_geometry(document, binary, set(args.drop_mesh))
    print(f"[weld ] 焊接后 顶点 {len(vertices):,}  三角面 {len(faces):,}")

    if args.target_triangles is not None:
        vertices, faces = decimate(vertices, faces, args.target_triangles)
        print(f"[decim] 减面后 顶点 {len(vertices):,}  三角面 {len(faces):,}")
    if args.height_m is not None:
        vertices = scale_to_height(vertices, args.height_m)
    if not args.keep_origin:
        vertices = place_on_ground(vertices)

    write_crystal_glb(args.out, vertices, faces)

    low = vertices.min(axis=0)
    high = vertices.max(axis=0)
    size = high - low
    print(f"[ok  ] {args.out}")
    print(f"       三角面 {len(faces):,}   顶点 {len(vertices):,}"
          f"   文件 {args.out.stat().st_size / 1024:,.1f} KB")
    print(f"       尺寸 {size[0]:.3f} × {size[1]:.3f} × {size[2]:.3f} m   底面 y={low[1]:+.4f}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
