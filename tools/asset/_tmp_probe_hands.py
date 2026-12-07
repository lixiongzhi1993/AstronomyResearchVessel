"""临时诊断：列出 Shibu v4 的骨架层级、手部骨链，以及每个网格按"主导骨"分组的三角面数。

用途：
- 拆件前先确认手部骨链的完整名字（拇指 4 节 / 其余各 3 节 + 指尖）；
- 确认手/前臂的三角面在哪个网格、有多少，拆出来会不会把躯干切出大洞。
"""

import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

from merge_avatar_materials import read_glb  # noqa: E402
from preview_avatar_pose import read_vec_accessor  # noqa: E402

model_path = sys.argv[1]
document, binary = read_glb(model_path)
nodes = document["nodes"]
skin = document["skins"][0]
joints = skin["joints"]
print(f"skin joints={len(joints)}  nodes={len(nodes)}  meshes={len(document['meshes'])}")

# 父节点表
parent = {}
for index, node in enumerate(nodes):
    for child in node.get("children", []):
        parent[child] = index

names = [node.get("name", f"#{i}") for i, node in enumerate(nodes)]


def chain(node_index, limit=12):
    """从某节点往上打印到根（便于看手部链的命名规律）。"""
    path = []
    cursor = node_index
    while cursor is not None and len(path) < limit:
        path.append(names[cursor])
        cursor = parent.get(cursor)
    return " <- ".join(path)


print("\n=== 手部相关节点 ===")
for index, name in enumerate(names):
    if any(key in name for key in ("Hand", "Thumb", "Index", "Middle", "Ring", "Little", "LowerArm")):
        print(f"{index:4d} {name:28s} 父={names[parent[index]] if index in parent else '根'}")

print("\n=== 每个网格的主导演示 ===")
for mesh_index, mesh in enumerate(document["meshes"]):
    mesh_name = mesh.get("name", f"mesh{mesh_index}")
    for prim_index, primitive in enumerate(mesh["primitives"]):
        joints_accessor = primitive["attributes"].get("JOINTS_0")
        weights_accessor = primitive["attributes"].get("WEIGHTS_0")
        indices_accessor = primitive["indices"]
        if joints_accessor is None or weights_accessor is None:
            print(f"{mesh_name}#{prim_index}: 无蒙皮")
            continue
        joint_slots = read_vec_accessor(document, binary, joints_accessor, 4).astype(int)
        weights = read_vec_accessor(document, binary, weights_accessor, 4)
        taken = np.argmax(weights, axis=1)
        dominant = joint_slots[np.arange(len(joint_slots)), taken]
        indices = read_vec_accessor(document, binary, indices_accessor, 1).astype(int).reshape(-1)
        vertex_dominant = dominant
        counts = Counter()
        for start in range(0, len(indices), 3):
            triangle = indices[start:start + 3]
            bones = [names[joints[vertex_dominant[v]]] for v in triangle]
            # 取三角面里出现最多的骨名作为该面归属
            counts[Counter(bones).most_common(1)[0][0]] += 1
        total = sum(counts.values())
        top = counts.most_common(12)
        print(f"{mesh_name}#{prim_index} 面={total}")
        for bone, count in top:
            print(f"    {bone:32s} {count:5d} 面 ({count * 100.0 / max(total, 1):5.1f}%)")
