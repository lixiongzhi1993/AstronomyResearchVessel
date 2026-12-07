"""把飞船整机网格降成**黄色线框**，供中央仪表台右侧托盘的小飞船使用。

## 为什么离线做

托盘里的飞船只有约 10 cm 长。把 7 515 面的整机搬进舱内会带来：
① 每帧一次 7 515 面绘制；② 需要 2048² 贴图；③ 线框模式还得换材质。
而线框只需要**边的集合**：把整机按 0.55 m 的格距做顶点聚类，再抽不重复的边，
就能在 10 cm 的尺度上保住机身 / 机翼 / 发动机的剪影。

## 关键判据：用**骨权重**把起落架拆出来

整机是 `skins = 1` 的单网格单材质（7 515 面），几何上分不出"机身"与"起落架"。
但顶点带着 `JOINTS_0` / `WEIGHTS_0`，而骨骼里有 `land.front` / `land01.L` / `land01.R` /
`land02.L` / `land02.R`。按**主导权重骨**分组即可：

| 组 | 骨名 | 用途 |
| --- | --- | --- |
| `hull` | 其余 | 静止线框 |
| `gear_front` | `land.front` | 前起落架（绕髋部收放） |
| `gear_left` | `land01.L` / `land02.L` | 左主起落架 |
| `gear_right` | `land01.R` / `land02.R` | 右主起落架 |

## 输出

`app/src/main/assets/cockpit/ship_wireframe.json`：

```json
{
  "source": "starship/starship_v1_rigged.glb",
  "scale_reference_m": 17.441309,     // 整机长度，运行时按它算显示缩放
  "hull": {"vertices": [...], "edges": [[a,b], ...]},
  "gears": [
    {"name": "front", "hip": [x,y,z], "vertices": [...], "edges": [[a,b],...]}
  ]
}
```

- 顶点单位 = **米**，坐标系 = 飞船局部（机头 −Z、Y 上、原点 = 包围盒中心）；
- 起落架的顶点已平移到**髋部为原点**（`hip` 是它原来的局部位置），
  运行时把该组挂在一个位于 `hip` 的实体下，绕本地 X 转一个角度就是收放；
- 降采样后的边**不是**三角面轮廓，而是"聚类后的多边形轮廓"：用户明确允许省略小三角。

## 用法

    python tools/asset/build_ship_wireframe.py
    python tools/asset/build_ship_wireframe.py --cell 0.45 --min-edge 0.5
"""

from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path

import numpy as np

REPO_ROOT = Path(__file__).resolve().parents[2]
SHIP_GLB = REPO_ROOT / "app/src/main/assets/starship/starship_v1_rigged.glb"
OUT_JSON = REPO_ROOT / "app/src/main/assets/cockpit/ship_wireframe.json"

# 顶点聚类格距（米）。1.5 m 在 17.44 m 的船上是"翼展方向约 9 格 / 机身方向 12 格"：
# 10 cm 的托盘模型上每条边约 7 mm，线框能读出机身收腰、机翼、三台发动机，
# 又不会糊成一块黄面。更细（0.55 m）会得到 2393 条边，在托盘尺度上就是一团。
DEFAULT_CELL_M = 1.5

# 最短保留边（米）。小于它多半是两个相邻格点之间的碎边，画出来是噪点。
DEFAULT_MIN_EDGE_M = 1.25

# 起落架单独用更细的格距：腿只有 0.3–0.6 m 粗，用 1.5 m 的格会退化成一两条线。
# 0.35 m 下一条腿约 10–20 条边，收放时能看出"杆 + 轮"。
GEAR_CELL_M = 0.35
GEAR_MIN_EDGE_M = 0.22

# 三个起落架分组：骨名前缀 → 输出组名。
GEAR_GROUPS = (
    ("land.front", "front"),
    ("land01.l", "left"),
    ("land02.l", "left"),
    ("land01.r", "right"),
    ("land02.r", "right"),
)

# glTF componentType → numpy dtype / 元素个数
COMPONENT_DTYPE = {
    5120: np.int8,
    5121: np.uint8,
    5122: np.int16,
    5123: np.uint16,
    5125: np.uint32,
    5126: np.float32,
}
COMPONENT_COUNT = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def read_glb(path: Path) -> tuple[dict, bytes]:
    """拆出 GLB 的 JSON 块与 BIN 块。"""
    data = path.read_bytes()
    magic, version, _length = struct.unpack_from("<III", data, 0)
    if magic != 0x46546C67 or version != 2:
        raise SystemExit(f"不是 glTF 2.0 二进制：{path}")
    offset = 12
    document: dict | None = None
    binary = b""
    while offset < len(data):
        chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
        chunk = data[offset + 8 : offset + 8 + chunk_length]
        if chunk_type == 0x4E4F534A:
            document = json.loads(chunk)
        elif chunk_type == 0x004E4942:
            binary = chunk
        offset += 8 + chunk_length
    if document is None:
        raise SystemExit(f"GLB 没有 JSON 块：{path}")
    return document, binary


def accessor_array(document: dict, binary: bytes, index: int) -> np.ndarray:
    """按 accessor 定义读一段数组（只支持本资产用到的紧密排列）。"""
    accessor = document["accessors"][index]
    view = document["bufferViews"][accessor["bufferView"]]
    dtype = np.dtype(COMPONENT_DTYPE[accessor["componentType"]])
    components = COMPONENT_COUNT[accessor["type"]]
    count = accessor["count"]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride", 0)
    element_bytes = dtype.itemsize * components
    if stride and stride != element_bytes:
        raw = np.frombuffer(binary, dtype=np.uint8, count=stride * count, offset=start)
        raw = raw.reshape(count, stride)[:, :element_bytes].copy()
        return raw.view(dtype).reshape(count, components)
    raw = np.frombuffer(binary, dtype=dtype, count=count * components, offset=start)
    return raw.reshape(count, components)


def dominant_joint_names(document: dict, binary: bytes) -> list[str]:
    """每个顶点返回"权重最大的那根骨"的名字（小写）。"""
    mesh = document["meshes"][0]
    primitive = mesh["primitives"][0]
    skin = document["skins"][0]
    joint_nodes = skin["joints"]
    names = []
    for node_index in joint_nodes:
        name = (document["nodes"][node_index].get("name") or f"joint{node_index}").lower()
        names.append(name)
    joints = accessor_array(document, binary, primitive["attributes"]["JOINTS_0"])
    weights = accessor_array(document, binary, primitive["attributes"]["WEIGHTS_0"]).astype(np.float64)
    dominant = np.argmax(weights, axis=1)
    return [names[int(joints[i][dominant[i]])] for i in range(len(joints))]


def group_of(joint_name: str) -> str:
    """骨名 → 输出组。`hull` 表示不是起落架。"""
    for prefix, group in GEAR_GROUPS:
        if joint_name.startswith(prefix):
            return group
    return "hull"


def cluster_and_edges(
    vertices: np.ndarray,
    faces: np.ndarray,
    cell_m: float,
    min_edge_m: float,
) -> tuple[list[list[float]], list[list[int]]]:
    """顶点聚类降采样 + 抽不重复的边。

    聚类法：每个顶点落到 `cell_m` 的格子里，用格内平均位置代表它。
    这会把同一块蒙皮上的细碎三角面并成一条条折线 —— 正是线框想要的形态，
    也天然满足"允许省略小三角"（小于一格的面在聚类后退化，边自然消失）。
    """
    if len(vertices) == 0 or len(faces) == 0:
        return [], []
    cells = np.floor(vertices / cell_m).astype(np.int64)
    unique_cells, inverse = np.unique(cells, axis=0, return_inverse=True)
    # 每个格子的代表点 = 格内顶点均值
    sums = np.zeros((len(unique_cells), 3), dtype=np.float64)
    counts = np.zeros(len(unique_cells), dtype=np.float64)
    np.add.at(sums, inverse, vertices)
    np.add.at(counts, inverse, 1.0)
    rep = sums / counts[:, None]

    # 三角形 → 代表点下标；退化（两个及以上顶点落进同一格）的三角形丢弃
    tri = inverse[faces]
    keep = (tri[:, 0] != tri[:, 1]) & (tri[:, 1] != tri[:, 2]) & (tri[:, 0] != tri[:, 2])
    tri = tri[keep]
    if len(tri) == 0:
        return [], []

    edges = np.concatenate([tri[:, [0, 1]], tri[:, [1, 2]], tri[:, [2, 0]]], axis=0)
    edges = np.sort(edges, axis=1)
    edges = np.unique(edges, axis=0)
    # 删掉过短的边：聚类后相邻格点之间仍可能产生 0.1–0.3 m 的碎边
    lengths = np.linalg.norm(rep[edges[:, 0]] - rep[edges[:, 1]], axis=1)
    edges = edges[lengths >= min_edge_m]
    if len(edges) == 0:
        return [], []

    # 只保留真正被边用到的顶点，重新编号
    used = np.unique(edges)
    remap = -np.ones(len(rep), dtype=np.int64)
    remap[used] = np.arange(len(used))
    out_vertices = rep[used]
    out_edges = remap[edges]
    return (
        [[round(float(value), 4) for value in vertex] for vertex in out_vertices],
        [[int(a), int(b)] for a, b in out_edges],
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把飞船整机网格降成黄色线框（JSON）")
    parser.add_argument("--ship", type=Path, default=SHIP_GLB)
    parser.add_argument("--out", type=Path, default=OUT_JSON)
    parser.add_argument("--cell", type=float, default=DEFAULT_CELL_M)
    parser.add_argument("--min-edge", type=float, default=DEFAULT_MIN_EDGE_M)
    args = parser.parse_args(argv)

    document, binary = read_glb(args.ship)
    primitive = document["meshes"][0]["primitives"][0]
    positions = accessor_array(document, binary, primitive["attributes"]["POSITION"]).astype(np.float64)
    faces = accessor_array(document, binary, primitive["indices"]).astype(np.int64).reshape(-1, 3)
    joint_names = dominant_joint_names(document, binary)
    groups = np.array([group_of(name) for name in joint_names])

    hull_mask = groups == "hull"
    hull_faces = faces[np.all(groups[faces] == "hull", axis=1)]
    hull_lookup = -np.ones(len(positions), dtype=np.int64)
    hull_lookup[np.nonzero(hull_mask)[0]] = np.arange(hull_mask.sum())
    hull_vertices, hull_edges = cluster_and_edges(
        positions[hull_mask], hull_lookup[hull_faces], args.cell, args.min_edge
    )

    gears = []
    for name in ("front", "left", "right"):
        mask = groups == name
        gear_faces = faces[np.all(groups[faces] == name, axis=1)]
        if len(gear_faces) == 0:
            print(f"[warn] 起落架分组 {name} 没有三角形（骨名变了？）")
            continue
        local = positions[mask]
        # 髋部 = 该组最高的一批顶点（骨骼根在腿的上端）。
        top = local[:, 1].max()
        hip = local[local[:, 1] >= top - 0.05].mean(axis=0)
        vertex_lookup = -np.ones(len(positions), dtype=np.int64)
        vertex_lookup[np.nonzero(mask)[0]] = np.arange(mask.sum())
        local_faces = vertex_lookup[gear_faces]
        gear_vertices, gear_edges = cluster_and_edges(
            local - hip, local_faces, GEAR_CELL_M, GEAR_MIN_EDGE_M
        )
        gears.append(
            {
                "name": name,
                "hip": [round(float(value), 4) for value in hip],
                "vertices": gear_vertices,
                "edges": gear_edges,
            }
        )

    payload = {
        "source": "starship/starship_v1_rigged.glb",
        "scale_reference_m": round(float(document["accessors"][primitive["attributes"]["POSITION"]]["max"][2])
                                   - float(document["accessors"][primitive["attributes"]["POSITION"]]["min"][2]), 4),
        "cell_m": args.cell,
        "min_edge_m": args.min_edge,
        "hull": {"vertices": hull_vertices, "edges": hull_edges},
        "gears": gears,
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")

    total_edges = len(hull_edges) + sum(len(gear["edges"]) for gear in gears)
    print(f"[ok  ] 机身边 {len(hull_edges):4d} 条 / 顶点 {len(hull_vertices):4d}")
    for gear in gears:
        print(
            f"       起落架 {gear['name']:5s} 髋部 "
            f"({gear['hip'][0]:+.3f}, {gear['hip'][1]:+.3f}, {gear['hip'][2]:+.3f}) "
            f"边 {len(gear['edges']):3d} 条"
        )
    print(f"[ok  ] 合计 {total_edges} 条边 → {args.out}（{args.out.stat().st_size / 1024:.1f} KB）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
