"""跃迁涡管 GLB 的瘦身工具：去重 + 可选减面，产出候选资产与一份实测报告。

## 为什么要这个工具

`docs/跃迁特效.glb`（Sketchfab 导出，69.5 MB）是 6 段 Spiral 沿通道轴堆叠的涡管，
但文件里 **24 个 mesh 只有 4 份唯一几何**（每份重复 6 次，位置/法线/UV/索引逐字节相同），
外加 236 万三角面、双层透明、单个 baseColor alpha = 0.0047 的材质。
直接 `Entity.loadSuspend` 会同时踩三件事：包体、内存、填充率。

本工具只做**几何与文件层**的处理，不改观感参数：
- `--mode dedupe`：6 个节点共享 4 份几何（视觉等价），文件从 ~66 MB 降到 ~11.6 MB；
- `--mode lod`：在 dedupe 基础上做二次误差减面，按 `--target-per-strand` 给每份唯一几何的面数。

材质保持原样（便于对照），**不要**直接拿这份材质进产品：alpha 0.0047 会让它几乎不可见，
跃迁叠加应改用项目既有的加法 `UnlitMaterial` + 顶点色（与 `WarpRedshiftCurtain` 同一套）。

## 流向（实测）

- 通道轴 = 模型局部 `+X`（动画首帧把每段螺旋盘旋到面朝 `+X`，6 段沿 `+X` 依次堆叠）；
- 窄端（顶点）在 `-X`，开口（宽端）在 `+X`；开口半径约 1.32 m、轴向深度 1.68 m（世界，含 0.0175 缩放）；
- 每段螺旋盘绕 `+X` 旋转一整圈用 10.417 s（动画 `Animation`），6 段同向。

## 用法

    python tools/asset/build_warp_tunnel.py --mode dedupe
    python tools/asset/build_warp_tunnel.py --mode lod --target-per-strand 5000
    python tools/asset/build_warp_tunnel.py --mode lod --instances 3

输出目录：`tools/asset/candidates/warp_tunnel/`（候选，不进包）。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import struct
from dataclasses import dataclass
from pathlib import Path

import numpy as np

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_INPUT = REPO_ROOT / "docs" / "跃迁特效.glb"
DEFAULT_OUT_DIR = REPO_ROOT / "tools" / "asset" / "candidates" / "warp_tunnel"

COMPONENT_DTYPES = {
    5120: np.int8,
    5121: np.uint8,
    5122: np.int16,
    5123: np.uint16,
    5125: np.uint32,
    5126: np.float32,
}
TYPE_SIZES = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}
SPIRAL_NODES = (3, 8, 13, 18, 23, 28)


@dataclass
class UniqueMesh:
    """一份唯一几何（位置 / 法线 / UV / 索引），坐标仍是 GLB 里的网格局部坐标。"""

    name: str
    positions: np.ndarray
    normals: np.ndarray
    uvs: np.ndarray
    indices: np.ndarray


def load_glb(path: Path):
    """读取 GLB 的 JSON 与 BIN 块。"""
    with path.open("rb") as handle:
        magic, version, length = struct.unpack("<4sII", handle.read(12))
        if magic != b"glTF":
            raise ValueError(f"不是 GLB：{path}")
        chunks = []
        while handle.tell() < length:
            chunk_len, chunk_type = struct.unpack("<II", handle.read(8))
            chunks.append((chunk_type, handle.read(chunk_len)))
    gltf = json.loads(next(data for kind, data in chunks if kind == 0x4E4F534A).decode("utf-8"))
    bin_chunk = next((data for kind, data in chunks if kind == 0x004E4942), b"")
    return gltf, bin_chunk


def accessor_array(gltf, bin_chunk, index: int) -> np.ndarray:
    """把 accessor 读成 numpy 数组（支持 byteStride）。"""
    acc = gltf["accessors"][index]
    view = gltf["bufferViews"][acc["bufferView"]]
    dtype = np.dtype(COMPONENT_DTYPES[acc["componentType"]])
    comps = TYPE_SIZES[acc["type"]]
    offset = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    stride = view.get("byteStride", dtype.itemsize * comps)
    if stride == dtype.itemsize * comps:
        flat = np.frombuffer(bin_chunk, dtype=dtype, count=acc["count"] * comps, offset=offset)
        return flat.reshape(acc["count"], comps) if comps > 1 else flat
    out = np.empty((acc["count"], comps), dtype=dtype)
    for i in range(acc["count"]):
        out[i] = np.frombuffer(bin_chunk, dtype=dtype, count=comps, offset=offset + i * stride)
    return out


def collect_unique_meshes(gltf, bin_chunk) -> list[UniqueMesh]:
    """按数据指纹去重，返回 4 份唯一几何（索引 = 0..3，与原 mesh 0..3 一一对应）。"""
    seen: dict[str, int] = {}
    result: list[UniqueMesh] = []
    for mesh_index, mesh in enumerate(gltf["meshes"]):
        prim = mesh["primitives"][0]
        pos = accessor_array(gltf, bin_chunk, prim["attributes"]["POSITION"]).astype(np.float32)
        nrm = accessor_array(gltf, bin_chunk, prim["attributes"]["NORMAL"]).astype(np.float32)
        uv = accessor_array(gltf, bin_chunk, prim["attributes"]["TEXCOORD_0"]).astype(np.float32)
        idx = accessor_array(gltf, bin_chunk, prim["indices"]).astype(np.int64)
        digest = hashlib.sha1(pos.tobytes() + idx.tobytes()).hexdigest()
        if digest in seen:
            continue
        seen[digest] = len(result)
        result.append(UniqueMesh(name=f"strand{len(result)}", positions=pos, normals=nrm, uvs=uv, indices=idx))
    return result


def transfer_attributes(
    source: UniqueMesh,
    target_positions: np.ndarray,
) -> tuple[np.ndarray, np.ndarray]:
    """把源网格的 UV / 法线按最近顶点搬到减面后的顶点上。

    减面后的顶点是边收缩产生的新位置，不一定是原子集；最近邻在 6 mm 级三角形上误差很小，
    且这里只为保住贴图/法线的粗略对应，不追求严格插值。
    """
    from scipy.spatial import cKDTree

    tree = cKDTree(source.positions.astype(np.float64))
    _, nearest = tree.query(target_positions.astype(np.float64), k=1)
    return source.uvs[nearest], source.normals[nearest]


def decimate(meshes: list[UniqueMesh], target_per_strand: int) -> list[UniqueMesh]:
    """对每份唯一几何做二次误差减面。"""
    import fast_simplification

    result = []
    for mesh in meshes:
        faces = mesh.indices.reshape(-1, 3).astype(np.int32)
        positions, out_faces = fast_simplification.simplify(
            mesh.positions.astype(np.float32), faces, target_count=target_per_strand, agg=5
        )
        uvs, normals = transfer_attributes(mesh, positions)
        result.append(
            UniqueMesh(
                name=mesh.name,
                positions=positions.astype(np.float32),
                normals=normals.astype(np.float32),
                uvs=uvs.astype(np.float32),
                indices=out_faces.reshape(-1).astype(np.int64),
            )
        )
    return result


def align4(value: int) -> int:
    """bufferView 起点 / 长度按 4 字节对齐（glTF 规范要求 accessor 偏移对齐）。"""
    return (value + 3) & ~3


class GlbWriter:
    """最小 glTF 2.0 写出器：只写本工具需要的 accessor / mesh / node / material / texture。"""

    def __init__(self, gltf_source: dict):
        self.bin = bytearray()
        self.buffer_views: list[dict] = []
        self.accessors: list[dict] = []
        self.source = gltf_source

    def _add_view(self, payload: bytes, target: int | None = None) -> int:
        offset = align4(len(self.bin))
        self.bin.extend(b"\x00" * (offset - len(self.bin)))
        self.bin.extend(payload)
        view = {"buffer": 0, "byteOffset": offset, "byteLength": len(payload)}
        if target is not None:
            view["target"] = target
        self.buffer_views.append(view)
        return len(self.buffer_views) - 1

    def add_vec(self, array: np.ndarray, component_type: int, type_name: str, target: int | None) -> int:
        view = self._add_view(np.ascontiguousarray(array).tobytes(), target)
        accessor = {
            "bufferView": view,
            "componentType": component_type,
            "count": int(array.shape[0]),
            "type": type_name,
        }
        if type_name in ("VEC3",):
            accessor["min"] = np.min(array, axis=0).astype(float).tolist()
            accessor["max"] = np.max(array, axis=0).astype(float).tolist()
        self.accessors.append(accessor)
        return len(self.accessors) - 1

    def add_indices(self, indices: np.ndarray) -> int:
        if indices.max() < 65535:
            payload = indices.astype(np.uint16)
            component_type = 5123
        else:
            payload = indices.astype(np.uint32)
            component_type = 5125
        view = self._add_view(payload.tobytes(), 34963)
        self.accessors.append(
            {"bufferView": view, "componentType": component_type, "count": int(indices.size), "type": "SCALAR"}
        )
        return len(self.accessors) - 1


def build(gltf_source, bin_chunk, meshes, instance_indices, out_path: Path, root_scale: float, mode: str):
    """组装并写出 GLB。"""
    writer = GlbWriter(gltf_source)
    mesh_defs = []
    for mesh in meshes:
        pos_acc = writer.add_vec(mesh.positions, 5126, "VEC3", 34962)
        nrm_acc = writer.add_vec(mesh.normals, 5126, "VEC3", 34962)
        uv_acc = writer.add_vec(mesh.uvs, 5126, "VEC2", 34962)
        idx_acc = writer.add_indices(mesh.indices)
        mesh_defs.append(
            {
                "name": mesh.name,
                "primitives": [
                    {
                        "attributes": {"POSITION": pos_acc, "NORMAL": nrm_acc, "TEXCOORD_0": uv_acc},
                        "indices": idx_acc,
                        "material": 0,
                        "mode": 4,
                    }
                ],
            }
        )

    nodes = []
    root_children = []
    spiral_specs = []
    for slot, spiral_index in enumerate(instance_indices):
        source_node = gltf_source["nodes"][SPIRAL_NODES[spiral_index]]
        child_nodes = []
        for mesh_offset, child_index in enumerate(source_node["children"]):
            mesh_id = gltf_source["nodes"][child_index]["mesh"] % len(meshes)
            node = {
                "name": f"{source_node.get('name', 'Spiral')}_m{mesh_offset}",
                "mesh": mesh_id,
            }
            nodes.append(node)
            child_nodes.append(len(nodes) - 1)
        node = {
            "name": source_node.get("name", f"Spiral{spiral_index}"),
            "translation": [float(v) for v in source_node.get("translation", [0, 0, 0])],
            "scale": [float(v) for v in source_node.get("scale", [1, 1, 1])],
            "children": child_nodes,
        }
        nodes.append(node)
        root_children.append(len(nodes) - 1)
        spiral_specs.append((SPIRAL_NODES[spiral_index], len(nodes) - 1, source_node))

    root_index = len(nodes)
    nodes.append(
        {
            "name": "WarpTunnelRoot",
            "scale": [root_scale, root_scale, root_scale],
            "children": root_children,
        }
    )

    # 动画：旋转（绕通道轴自转），时间与四元数原样搬过来。
    animation = None
    source_animation = (gltf_source.get("animations") or [None])[0]
    if source_animation is not None:
        sampler_map = {}
        channels = []
        samplers = []
        for source_node_index, target_index, _ in spiral_specs:
            for channel in source_animation["channels"]:
                if channel["target"]["node"] != source_node_index or channel["target"]["path"] != "rotation":
                    continue
                source_sampler = source_animation["samplers"][channel["sampler"]]
                key = (source_sampler["input"], source_sampler["output"])
                if key not in sampler_map:
                    times = accessor_array(gltf_source, bin_chunk, source_sampler["input"]).astype(np.float32)
                    quats = accessor_array(gltf_source, bin_chunk, source_sampler["output"]).astype(np.float32)
                    time_view = writer._add_view(times.tobytes())
                    time_accessor = {
                        "bufferView": time_view,
                        "componentType": 5126,
                        "count": int(times.shape[0]),
                        "type": "SCALAR",
                        "min": [float(times.min())],
                        "max": [float(times.max())],
                    }
                    writer.accessors.append(time_accessor)
                    time_index = len(writer.accessors) - 1
                    quat_view = writer._add_view(quats.tobytes())
                    quat_accessor = {
                        "bufferView": quat_view,
                        "componentType": 5126,
                        "count": int(quats.shape[0]),
                        "type": "VEC4",
                    }
                    writer.accessors.append(quat_accessor)
                    quat_index = len(writer.accessors) - 1
                    sampler_map[key] = len(samplers)
                    samplers.append(
                        {
                            "input": time_index,
                            "output": quat_index,
                            "interpolation": source_sampler.get("interpolation", "LINEAR"),
                        }
                    )
                channels.append(
                    {"sampler": sampler_map[key], "target": {"node": target_index, "path": "rotation"}}
                )
        if channels:
            animation = {
                "name": source_animation.get("name", "Animation"),
                "channels": channels,
                "samplers": samplers,
            }

    # 材质与贴图：原样搬（这一步不改观感）。
    materials = json.loads(json.dumps(gltf_source.get("materials", [])))
    textures = json.loads(json.dumps(gltf_source.get("textures", [])))
    samplers = json.loads(json.dumps(gltf_source.get("samplers", [])))
    images = []
    for source_image in gltf_source.get("images", []):
        view = gltf_source["bufferViews"][source_image["bufferView"]]
        offset = view.get("byteOffset", 0)
        payload = bin_chunk[offset: offset + view["byteLength"]]
        bin_view = writer._add_view(payload)
        image = {k: v for k, v in source_image.items() if k != "bufferView"}
        image["bufferView"] = bin_view
        images.append(image)

    gltf = {
        "asset": {
            "version": "2.0",
            "generator": f"spacetraveler build_warp_tunnel.py ({mode})",
        },
        "scene": 0,
        "scenes": [{"nodes": [root_index]}],
        "nodes": nodes,
        "meshes": mesh_defs,
        "accessors": writer.accessors,
        "bufferViews": writer.buffer_views,
        "buffers": [{"byteLength": align4(len(writer.bin))}],
        "materials": materials,
        "textures": textures,
        "samplers": samplers,
        "images": images,
    }
    if gltf_source.get("extensionsUsed"):
        gltf["extensionsUsed"] = list(gltf_source["extensionsUsed"])
    if animation is not None:
        gltf["animations"] = [animation]

    binary = bytes(writer.bin) + b"\x00" * (align4(len(writer.bin)) - len(writer.bin))
    json_bytes = json.dumps(gltf, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    json_bytes += b" " * (align4(len(json_bytes)) - len(json_bytes))
    total_length = 12 + 8 + len(json_bytes) + 8 + len(binary)
    with out_path.open("wb") as handle:
        handle.write(struct.pack("<4sII", b"glTF", 2, total_length))
        handle.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(binary), 0x004E4942))
        handle.write(binary)

    return {
        "meshes": len(mesh_defs),
        "instances": len(spiral_specs),
        "triangles_unique": int(sum(m.indices.size // 3 for m in meshes)),
        "triangles_drawn": int(sum(m.indices.size // 3 for m in meshes)) * len(spiral_specs),
        "vertices_unique": int(sum(m.positions.shape[0] for m in meshes)),
        "bytes": total_length,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", type=Path, default=DEFAULT_INPUT)
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--mode", choices=("dedupe", "lod"), default="dedupe")
    parser.add_argument("--target-per-strand", type=int, default=5000, help="仅 lod 模式：每份唯一几何的目标面数")
    parser.add_argument("--instances", type=int, default=6, choices=range(1, 7), metavar="{1..6}")
    args = parser.parse_args()

    gltf, bin_chunk = load_glb(args.input)
    meshes = collect_unique_meshes(gltf, bin_chunk)
    print(f"唯一几何 = {len(meshes)} 份"
          f"（原始 {len(gltf['meshes'])} 个 mesh，重复 {len(gltf['meshes']) / len(meshes):.0f}×）")
    for mesh in meshes:
        print(f"  {mesh.name}: verts={mesh.positions.shape[0]:,} tris={mesh.indices.size // 3:,}")

    if args.mode == "lod":
        meshes = decimate(meshes, args.target_per_strand)
        print("\n减面后：")
        for mesh in meshes:
            print(f"  {mesh.name}: verts={mesh.positions.shape[0]:,} tris={mesh.indices.size // 3:,}")

    if args.instances == 6:
        instance_indices = list(range(6))
    elif args.instances == 1:
        instance_indices = [2]
    else:
        # 均匀抽稀，保留两端的尺度层次（小端 + 大端都要在）
        instance_indices = sorted({round(i * 5 / (args.instances - 1)) for i in range(args.instances)})

    root_scale = float(gltf["nodes"][0]["matrix"][0])
    suffix = "dedupe" if args.mode == "dedupe" else f"lod{args.target_per_strand // 1000}k"
    suffix += f"_x{len(instance_indices)}"
    args.out_dir.mkdir(parents=True, exist_ok=True)
    out_path = args.out_dir / f"warp_tunnel_{suffix}.glb"

    report = build(gltf, bin_chunk, meshes, instance_indices, out_path, root_scale, args.mode)
    report.update({"file": str(out_path.relative_to(REPO_ROOT)), "input_bytes": args.input.stat().st_size})
    print("\n=== 产物 ===")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    print(f"\n体积：{report['bytes'] / 1024 / 1024:.2f} MB"
          f"（原 {report['input_bytes'] / 1024 / 1024:.2f} MB，"
          f"缩小 {report['input_bytes'] / max(1, report['bytes']):.1f}×）")


if __name__ == "__main__":
    main()
