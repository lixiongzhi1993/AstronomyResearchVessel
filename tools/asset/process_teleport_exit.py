"""构建期资产加工：把 `docs/传送出口.glb` 变成舱内出舱台。

产物：`app/src/main/assets/portal/teleport_pad_v1.glb`

三件事（用户 2026-12-11 明确要求）：

1. **减面**：每个网格按三角面占比分到 2800 面的总预算（原 5,948 面）；
2. **水平压缩到 1 平方米范围内**：把世界包围盒的 X / Z 中较大者缩到
   `FOOTPRINT_MAX_M = 1.0 m`，同时 X/Z 居中、底面 `minY = 0`。处理后水平最大
   半径约 0.506 m，所以 `PortalPlacement.HATCH_RADIUS_M = 0.55` 能把整块台子
   放进墙内（多留 4 cm 余量）；
3. **贴图预算**：2048² 的法线贴图降到 1024²（GPU 显存 16 MB → 4 MB），其它
   贴图原样保留。

## 为什么不用 trimesh 的 `simplify_quadric_decimation`

它走 `ColorVisuals`，会把 glTF 的 `TEXCOORD_0` 丢掉，纹理一烘就变成纯色
（2026-12-11 实测 `AttributeError: 'ColorVisuals' object has no attribute 'uv'`）。
这里直接用 `fast_simplification` 只碰顶点与三角面，再按最近顶点把法线 / UV /
切线搬过去 —— 材质、贴图、扩展一律原样保留。

## 不做什么

- 不合并材质（9 个材质是原资产的切分方式，合并会改观感）；
- 不改节点层级（只在外层加一个归一化根节点，原有 Sketchfab 节点矩阵保留）；
- 不重新生成贴图内容（法线贴图只降分辨率，不重画）。

用法：

```powershell
python tools/asset/process_teleport_exit.py
```
"""

from __future__ import annotations

import io
import json
import struct
from pathlib import Path

import fast_simplification
import numpy as np
from PIL import Image
from scipy.spatial import cKDTree

# 仓库根：本脚本在 tools/asset/ 下，向上两级。
ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "docs" / "传送出口.glb"
DST = ROOT / "app" / "src" / "main" / "assets" / "portal" / "teleport_pad_v1.glb"

# 目标三角面总数：项目单件道具预算上限 3000，留 200 面余量给减面误差。
TARGET_TRIANGLES = 2800

# 水平足迹上限（米）：用户要求"压缩到 1 平方米范围内"，
# 即 max(width, depth) ≤ 1.0 m（外接矩形面积 ≤ 1 m²）。
FOOTPRINT_MAX_M = 1.0

# 法线贴图最长边（像素）：原 2048² 在 1 m 见方的台子上没有额外信息量。
NORMAL_MAP_MAX_PX = 1024

# glTF 组件类型：格式字符 + 单元素字节数。
COMPONENT_FORMATS = {
    5120: ("b", 1),   # BYTE
    5121: ("B", 1),   # UNSIGNED_BYTE
    5122: ("h", 2),   # SHORT
    5123: ("H", 2),   # UNSIGNED_SHORT
    5125: ("I", 4),   # UNSIGNED_INT
    5126: ("f", 4),   # FLOAT
}

# glTF 类型：分量个数。
TYPE_COMPONENTS = {
    "SCALAR": 1,
    "VEC2": 2,
    "VEC3": 3,
    "VEC4": 4,
    "MAT2": 4,
    "MAT3": 9,
    "MAT4": 16,
}

# 属性 → 新访问器的类型（位置 / 法线 / 切线 / UV）。
ATTRIBUTE_TYPES = {
    "POSITION": "VEC3",
    "NORMAL": "VEC3",
    "TANGENT": "VEC4",
    "TEXCOORD_0": "VEC2",
    "TEXCOORD_1": "VEC2",
    "COLOR_0": "VEC4",
}


def read_glb(path: Path) -> tuple[dict, bytes]:
    """读 GLB，返回 (JSON, BIN)。只支持 glTF 2.0 单 BIN 块（本资产就是）。"""
    blob = path.read_bytes()
    magic, version, length = struct.unpack_from("<III", blob, 0)
    if magic != 0x46546C67:
        raise ValueError(f"{path} 不是 GLB（magic=0x{magic:08X}）")
    if version != 2:
        raise ValueError(f"{path} 的 glTF 版本是 {version}，只支持 2")
    offset = 12
    gltf = None
    bin_chunk = b""
    while offset < length:
        chunk_length, chunk_type = struct.unpack_from("<II", blob, offset)
        chunk = blob[offset + 8: offset + 8 + chunk_length]
        if chunk_type == 0x4E4F534A:
            gltf = json.loads(chunk.decode("utf-8"))
        elif chunk_type == 0x004E4942:
            bin_chunk = chunk
        offset += 8 + chunk_length
    if gltf is None:
        raise ValueError(f"{path} 没有 JSON 块")
    return gltf, bin_chunk


def accessor_array(gltf: dict, bin_chunk: bytes, index: int) -> np.ndarray:
    """把访问器读成 (count, components) 的 numpy 数组（保持原始 dtype）。"""
    accessor = gltf["accessors"][index]
    view = gltf["bufferViews"][accessor["bufferView"]]
    fmt, element_size = COMPONENT_FORMATS[accessor["componentType"]]
    components = TYPE_COMPONENTS[accessor["type"]]
    count = accessor["count"]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride", element_size * components)
    dtype = np.dtype(fmt).newbyteorder("<")

    if stride == element_size * components:
        raw = bin_chunk[start: start + stride * count]
        return np.frombuffer(raw, dtype=dtype, count=count * components).reshape(count, components).copy()

    # 交错缓冲：逐元素拷出来（本资产没有，但不要假设）。
    out = np.zeros((count, components), dtype=dtype)
    for row in range(count):
        values = struct.unpack_from("<" + fmt * components, bin_chunk, start + row * stride)
        out[row] = values
    return out


def node_local_matrix(node: dict) -> np.ndarray:
    """节点的局部矩阵（列向量约定：`p_world = parent · local · p_local`）。"""
    if "matrix" in node:
        return np.array(node["matrix"], dtype=np.float64).reshape(4, 4).T
    matrix = np.eye(4)
    if "scale" in node:
        s = node["scale"]
        matrix = np.diag([s[0], s[1], s[2], 1.0]) @ matrix
    if "rotation" in node:
        x, y, z, w = node["rotation"]
        rotation = np.array(
            [
                [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
            ]
        )
        matrix = np.block(
            [[rotation, np.zeros((3, 1))], [np.zeros((1, 3)), np.ones((1, 1))]]
        ) @ matrix
    if "translation" in node:
        t = node["translation"]
        matrix = np.array(
            [[1, 0, 0, t[0]], [0, 1, 0, t[1]], [0, 0, 1, t[2]], [0, 0, 0, 1]],
            dtype=np.float64,
        ) @ matrix
    return matrix


def world_mesh_nodes(gltf: dict) -> list[tuple[int, int, np.ndarray]]:
    """遍历场景，返回每个带网格节点的 (node 下标, mesh 下标, 世界矩阵)。"""
    result: list[tuple[int, int, np.ndarray]] = []

    def walk(index: int, parent: np.ndarray) -> None:
        node = gltf["nodes"][index]
        world = parent @ node_local_matrix(node)
        if "mesh" in node:
            result.append((index, node["mesh"], world))
        for child in node.get("children", []):
            walk(child, world)

    scene_index = gltf.get("scene", 0)
    for root_index in gltf["scenes"][scene_index]["nodes"]:
        walk(root_index, np.eye(4))
    return result


def homogeneous(points: np.ndarray) -> np.ndarray:
    """Nx3 → Nx4（补 1）。"""
    return np.hstack([points, np.ones((len(points), 1), dtype=points.dtype)])


def decimate_primitive(
    gltf: dict,
    bin_chunk: bytes,
    primitive: dict,
    target_triangles: int,
) -> tuple[np.ndarray, np.ndarray, dict[str, np.ndarray]]:
    """减面一个 primitive，返回 (新位置, 新三角面, 逐属性新数组)。

    `fast_simplification` 只给出新顶点位置，不给属性映射；这里用最近顶点把
    法线 / UV / 切线搬过去。原资产顶点密度远高于新网格，最近顶点足够稳。
    """
    positions = accessor_array(gltf, bin_chunk, primitive["attributes"]["POSITION"])[:, :3].astype(np.float64)
    indices = accessor_array(gltf, bin_chunk, primitive["indices"]).astype(np.int64).ravel()
    faces = indices.reshape(-1, 3)
    source_attributes = {
        name: accessor_array(gltf, bin_chunk, accessor_index).astype(np.float64)
        for name, accessor_index in primitive["attributes"].items()
        if name != "POSITION"
    }

    if len(faces) <= target_triangles:
        new_positions = positions
        new_faces = faces
    else:
        new_positions, new_faces = fast_simplification.simplify(
            positions,
            faces,
            target_count=target_triangles,
            agg=8.0,
        )
        new_positions = np.asarray(new_positions, dtype=np.float64)
        new_faces = np.asarray(new_faces, dtype=np.int64).reshape(-1, 3)

    # 丢掉退化三角形：减面后偶尔会出现重复顶点下标。
    non_degenerate = (
        (new_faces[:, 0] != new_faces[:, 1])
        & (new_faces[:, 1] != new_faces[:, 2])
        & (new_faces[:, 0] != new_faces[:, 2])
    )
    new_faces = new_faces[non_degenerate]

    # 只保留被三角面引用的顶点，顶点缓冲不会被未引用点撑大。
    if len(new_faces) == 0:
        raise ValueError("减面后没有有效三角面")
    used = np.unique(new_faces)
    remap = np.full(len(new_positions), -1, dtype=np.int64)
    remap[used] = np.arange(len(used), dtype=np.int64)
    new_positions = new_positions[used]
    new_faces = remap[new_faces]

    # 属性按最近顶点搬运；法线重新单位化，切线把 w 手性保留。
    tree = cKDTree(positions)
    _, nearest = tree.query(new_positions, k=1)
    attributes: dict[str, np.ndarray] = {}
    for name, values in source_attributes.items():
        moved = values[nearest].copy()
        if name == "NORMAL":
            lengths = np.linalg.norm(moved[:, :3], axis=1, keepdims=True)
            moved[:, :3] = moved[:, :3] / np.clip(lengths, 1e-9, None)
        elif name == "TANGENT":
            lengths = np.linalg.norm(moved[:, :3], axis=1, keepdims=True)
            moved[:, :3] = moved[:, :3] / np.clip(lengths, 1e-9, None)
        attributes[name] = moved
    return new_positions, new_faces, attributes


class BufferPacker:
    """把新访问器 / 贴图顺序写进一个 BIN 块，返回 bufferView 下标。"""

    def __init__(self) -> None:
        self.data = bytearray()
        self.views: list[dict] = []

    def add(self, payload: bytes, target: int | None = None) -> int:
        """追加一段字节（4 字节对齐），返回新 bufferView 下标。"""
        while len(self.data) % 4 != 0:
            self.data.append(0)
        offset = len(self.data)
        self.data.extend(payload)
        view: dict = {"buffer": 0, "byteOffset": offset, "byteLength": len(payload)}
        if target is not None:
            view["target"] = target
        self.views.append(view)
        return len(self.views) - 1


def add_accessor(
    accessors: list[dict],
    buffer_view: int,
    component_type: int,
    count: int,
    type_name: str,
    values: np.ndarray | None = None,
) -> int:
    """登记一个新访问器；POSITION 必须带 min/max（glTF 规范要求）。"""
    accessor: dict = {
        "bufferView": buffer_view,
        "componentType": component_type,
        "count": count,
        "type": type_name,
    }
    if values is not None:
        accessor["min"] = [float(v) for v in values.min(axis=0)]
        accessor["max"] = [float(v) for v in values.max(axis=0)]
    accessors.append(accessor)
    return len(accessors) - 1


def main() -> None:
    gltf, bin_chunk = read_glb(SRC)

    # 本资产没有蒙皮 / 动画 / 相机；出现就说明选错了文件，不要静默丢掉。
    for unsupported in ("skins", "animations", "cameras"):
        if gltf.get(unsupported):
            raise ValueError(f"源资产带 {unsupported}，本脚本不支持")

    original_triangles = 0
    for mesh in gltf["meshes"]:
        for primitive in mesh["primitives"]:
            index_count = gltf["accessors"][primitive["indices"]]["count"]
            original_triangles += index_count // 3

    # 每个 primitive 按原面数占比分预算；小网格至少留 8 面，避免灯带被削没。
    total_weight = sum(
        gltf["accessors"][primitive["indices"]]["count"] // 3
        for mesh in gltf["meshes"]
        for primitive in mesh["primitives"]
    )
    budgets: dict[tuple[int, int], int] = {}
    for mesh_index, mesh in enumerate(gltf["meshes"]):
        for primitive_index, primitive in enumerate(mesh["primitives"]):
            source_tris = gltf["accessors"][primitive["indices"]]["count"] // 3
            share = source_tris / max(total_weight, 1)
            budgets[(mesh_index, primitive_index)] = max(8, int(round(TARGET_TRIANGLES * share)))

    packer = BufferPacker()
    accessors: list[dict] = []
    new_meshes: list[dict] = []
    new_triangle_total = 0

    # 先把贴图写进 BIN（与原资产一样集中放在前面，方便核对）。
    new_images: list[dict] = []
    for image_index, image in enumerate(gltf.get("images", [])):
        view_index = image["bufferView"]
        view = gltf["bufferViews"][view_index]
        start = view.get("byteOffset", 0)
        raw = bin_chunk[start: start + view["byteLength"]]
        mime = image.get("mimeType", "image/png")
        if image_index == 0 and mime == "image/png":
            decoded = Image.open(io.BytesIO(raw))
            if max(decoded.size) > NORMAL_MAP_MAX_PX:
                # 2048² 的法线贴图在 1 m 台子上没有额外信息；转 RGB 后再缩放，
                # 避免 P 模式调色板在缩放时被量化成另一种颜色。
                resized = decoded.convert("RGB").resize(
                    (NORMAL_MAP_MAX_PX, NORMAL_MAP_MAX_PX),
                    Image.Resampling.LANCZOS,
                )
                buffer = io.BytesIO()
                resized.save(buffer, format="PNG", optimize=True)
                raw = buffer.getvalue()
                print(f"贴图 {image_index}: {decoded.size} → {resized.size} ({len(raw)} B)")
        new_view_index = packer.add(raw)
        new_images.append(
            {
                **{k: v for k, v in image.items() if k not in ("bufferView", "uri")},
                "bufferView": new_view_index,
            }
        )

    for mesh_index, mesh in enumerate(gltf["meshes"]):
        new_primitives: list[dict] = []
        for primitive_index, primitive in enumerate(mesh["primitives"]):
            target_tris = budgets[(mesh_index, primitive_index)]
            positions, faces, attributes = decimate_primitive(
                gltf, bin_chunk, primitive, target_tris
            )
            new_triangle_total += len(faces)

            # POSITION 用 float32；减面库回 float64，这里转一次。
            positions32 = np.asarray(positions, dtype="<f4")
            attributes = {name: np.asarray(values, dtype="<f4") for name, values in attributes.items()}

            position_view = packer.add(positions32.tobytes(), target=34962)
            position_accessor = add_accessor(
                accessors,
                position_view,
                5126,
                len(positions32),
                "VEC3",
                positions32.astype(np.float64),
            )
            new_attributes = {"POSITION": position_accessor}
            for name, values in attributes.items():
                view = packer.add(values.tobytes(), target=34962)
                type_name = ATTRIBUTE_TYPES.get(name) or f"VEC{values.shape[1]}"
                new_attributes[name] = add_accessor(
                    accessors,
                    view,
                    5126,
                    len(values),
                    type_name,
                )

            # 索引按最大顶点号选 uint16 / uint32。
            max_index = int(faces.max()) if len(faces) else 0
            if max_index < 65536:
                index_values = np.asarray(faces, dtype="<u2").ravel()
                index_component = 5123
            else:
                index_values = np.asarray(faces, dtype="<u4").ravel()
                index_component = 5125
            index_view = packer.add(index_values.tobytes(), target=34963)
            index_accessor = add_accessor(
                accessors,
                index_view,
                index_component,
                len(index_values),
                "SCALAR",
            )

            new_primitive = {
                "attributes": new_attributes,
                "indices": index_accessor,
                "mode": primitive.get("mode", 4),
            }
            if "material" in primitive:
                new_primitive["material"] = primitive["material"]
            new_primitives.append(new_primitive)
        new_meshes.append({**{k: v for k, v in mesh.items() if k != "primitives"}, "primitives": new_primitives})

    # 用新几何重算世界包围盒：减面会让极值稍微收一点，归一化必须基于新数据。
    world_points: list[np.ndarray] = []
    for node_index, mesh_index, world in world_mesh_nodes(gltf):
        for primitive_index, primitive in enumerate(new_meshes[mesh_index]["primitives"]):
            position_accessor = accessors[primitive["attributes"]["POSITION"]]
            view = packer.views[position_accessor["bufferView"]]
            raw = packer.data[view["byteOffset"]: view["byteOffset"] + view["byteLength"]]
            local = np.frombuffer(raw, dtype="<f4").reshape(-1, 3).astype(np.float64)
            world_points.append((world @ homogeneous(local).T).T[:, :3])

    points = np.vstack(world_points)
    minimum = points.min(axis=0)
    maximum = points.max(axis=0)
    size = maximum - minimum
    scale = FOOTPRINT_MAX_M / max(size[0], size[2])
    center_x = (minimum[0] + maximum[0]) / 2.0
    center_z = (minimum[2] + maximum[2]) / 2.0
    translation = np.array([-scale * center_x, -scale * minimum[1], -scale * center_z], dtype=np.float64)

    scaled = points * scale + translation
    scaled_min = scaled.min(axis=0)
    scaled_max = scaled.max(axis=0)
    horizontal_radius = float(
        np.max(np.hypot(scaled[:, 0], scaled[:, 2]))
    )

    # 归一化根节点：原有 Sketchfab 节点全部保留，只在外面包一层。
    new_root_index = len(gltf["nodes"])
    scene_index = gltf.get("scene", 0)
    old_roots = list(gltf["scenes"][scene_index]["nodes"])
    normalized_root = {
        "name": "TeleportPadNormalized",
        "children": old_roots,
        "matrix": [
            float(scale), 0.0, 0.0, 0.0,
            0.0, float(scale), 0.0, 0.0,
            0.0, 0.0, float(scale), 0.0,
            float(translation[0]), float(translation[1]), float(translation[2]), 1.0,
        ],
    }
    gltf["nodes"].append(normalized_root)
    gltf["scenes"][scene_index]["nodes"] = [new_root_index]
    gltf["meshes"] = new_meshes
    gltf["images"] = new_images
    gltf["accessors"] = accessors
    gltf["bufferViews"] = packer.views
    gltf["buffers"] = [{"byteLength": len(packer.data)}]
    gltf["asset"]["generator"] = (
        "Sketchfab-16.87.0 / SpaceTraveler process_teleport_exit.py "
        f"(decimated to ≤{TARGET_TRIANGLES} tris, normalized to {FOOTPRINT_MAX_M:.1f} m footprint)"
    )

    # 写 GLB：JSON 块用空格补齐，BIN 块用 0 补齐（规范要求 4 字节对齐）。
    json_bytes = json.dumps(gltf, separators=(",", ":"), ensure_ascii=False, allow_nan=False).encode("utf-8")
    json_bytes += b" " * ((4 - len(json_bytes) % 4) % 4)
    bin_bytes = bytes(packer.data) + b"\0" * ((4 - len(packer.data) % 4) % 4)
    total_length = 12 + 8 + len(json_bytes) + 8 + len(bin_bytes)

    DST.parent.mkdir(parents=True, exist_ok=True)
    with DST.open("wb") as handle:
        handle.write(struct.pack("<III", 0x46546C67, 2, total_length))
        handle.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(bin_bytes), 0x004E4942))
        handle.write(bin_bytes)

    print(f"源三角面: {original_triangles}")
    print(f"新三角面: {new_triangle_total}（预算 {TARGET_TRIANGLES}）")
    print(f"源水平尺寸: {size[0]:.4f} × {size[2]:.4f} m")
    print(
        "归一化后包围盒: "
        f"X {scaled_min[0]:+.4f}…{scaled_max[0]:+.4f} "
        f"Y {scaled_min[1]:+.4f}…{scaled_max[1]:+.4f} "
        f"Z {scaled_min[2]:+.4f}…{scaled_max[2]:+.4f}"
    )
    print(
        "归一化后尺寸: "
        f"{scaled_max[0] - scaled_min[0]:.4f} × "
        f"{scaled_max[1] - scaled_min[1]:.4f} × "
        f"{scaled_max[2] - scaled_min[2]:.4f} m "
        f"（水平最大半径 {horizontal_radius:.4f} m）"
    )
    print(f"文件: {DST}（{DST.stat().st_size} B）")


if __name__ == "__main__":
    main()
