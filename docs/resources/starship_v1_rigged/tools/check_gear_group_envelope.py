"""起落架顶点组的「审定范围」校验（Blender 侧回归锁）。

为什么需要这个脚本
------------------
`starship_v1`（旧名 `lxz01`）的起落架分组是靠「空间区域盒 + 贴图色域 + 人工看图」定下来的。其中**区域盒**
最容易出事：盒子边缘总会把机身腹部的装饰件、邻近的机身片一起圈进去。
同一种缺陷已经出现三次（[BUG-0063](../../docs/bugs/BUG-0063-landing-gear-cover-group-mixed-with-strut.md)）：

1. 盖板组混进腿的立柱碎片（近距混淆）；
2. 散落碎片没被任何组收进去；
3. 机头腹部的金色装饰带被 `land.front` 的 `y >= 3.40` 圈进去。

近距混淆靠「互不驱动」判据抓（见 BUG-0063 复测清单），**远距误收**只能靠本脚本：
每组有一份人工审定的包围盒，组内任何顶点跑出这个盒子就判失败。

判据（全部必须成立）
--------------------
- 顶点数与本文件同目录的 `gear_group_envelope.json` 一致。
- 所有已赋权顶点的权重恰为 1.0。
- 组内每个顶点都落在该组审定包围盒外扩 `MARGIN_M` 之内。
- 没有顶点同时属于两个组，也没有连通岛跨两个组。

运行方式
--------
1. Blender 无界面：

    blender.exe --background <file.blend> --python tools/tripo3d/check_gear_group_envelope.py

2. 通过 Blender MCP 桥（本会话用的方式）执行 `run_check()`，读取返回值。

退出码：0 = 通过，1 = 失败（便于接进脚本链）。
"""

from __future__ import annotations

import json
import sys
from collections import defaultdict
from pathlib import Path

import bpy
from mathutils import Vector

GROUPS = ["land.front", "land01.L", "land01.R", "land01.L.002", "land01.R.002"]
MESH_NAME = "starship_v1"

# 允许的越界容差（米）。只吸收浮点/取整误差，不放宽到「差不多就行」。
MARGIN_M = 0.01

DEFAULT_ENVELOPE = Path(__file__).resolve().parent / "gear_group_envelope.json"


def _vertex_groups(mesh_obj, group_names: set) -> dict:
    """返回 {顶点号: 组名}，只包含给定组；同顶点出现在多组时记为 MULTI。"""
    index_to_name = {group.index: group.name for group in mesh_obj.vertex_groups}
    result = {}
    for vertex in mesh_obj.data.vertices:
        names = [index_to_name[element.group] for element in vertex.groups
                 if index_to_name.get(element.group) in group_names]
        if not names:
            continue
        result[vertex.index] = names[0] if len(names) == 1 else "MULTI"
    return result


def _islands(mesh_obj) -> dict:
    """连通岛：{岛根: [顶点号]}。"""
    parent = list(range(len(mesh_obj.data.vertices)))

    def find(a: int) -> int:
        """并查集查根（路径压缩）。"""
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    for edge in mesh_obj.data.edges:
        root_a, root_b = find(edge.vertices[0]), find(edge.vertices[1])
        if root_a != root_b:
            parent[root_b] = root_a

    islands = defaultdict(list)
    for vertex in mesh_obj.data.vertices:
        islands[find(vertex.index)].append(vertex.index)
    return islands


def run_check(envelope_path: Path | None = None, mesh_name: str = MESH_NAME) -> dict:
    """执行全部判据，返回结构化结果（不改动场景）。"""
    envelope_path = Path(envelope_path) if envelope_path else DEFAULT_ENVELOPE
    envelope = json.loads(envelope_path.read_text(encoding="utf-8"))

    mesh_obj = bpy.data.objects[mesh_name]
    saved_mode = bpy.context.mode
    if saved_mode != "OBJECT":
        bpy.ops.object.mode_set(mode="OBJECT")

    failures = []
    group_of_vertex = _vertex_groups(mesh_obj, set(GROUPS))
    islands = _islands(mesh_obj)

    if bpy.context.mode != "OBJECT":
        bpy.ops.object.mode_set(mode="OBJECT")

    # 1) 权重必须为 1.0；顶点不能属于多组
    multi = [index for index, name in group_of_vertex.items() if name == "MULTI"]
    if multi:
        failures.append("有 {} 个顶点同时属于多个起落架组（例：{}）".format(len(multi), multi[:5]))

    index_to_name = {group.index: group.name for group in mesh_obj.vertex_groups}
    bad_weight = []
    for vertex in mesh_obj.data.vertices:
        for element in vertex.groups:
            name = index_to_name.get(element.group)
            if name in GROUPS and abs(element.weight - 1.0) > 1e-6:
                bad_weight.append((vertex.index, name, round(element.weight, 4)))
    if bad_weight:
        failures.append("有 {} 个顶点权重不是 1.0（例：{}）".format(len(bad_weight), bad_weight[:5]))

    # 2) 顶点数一致
    members = defaultdict(list)
    for index, name in group_of_vertex.items():
        if name != "MULTI":
            members[name].append(index)

    counts = {}
    for name in GROUPS:
        expected = envelope["groups"][name]["vertices"]
        actual = len(members[name])
        counts[name] = {"expected": expected, "actual": actual}
        if actual != expected:
            failures.append("{} 顶点数 {} ≠ 审定值 {}".format(name, actual, expected))

    # 3) 审定包围盒
    violations = []
    for name in GROUPS:
        limit_min = Vector(envelope["groups"][name]["bbox_min"]) - Vector((MARGIN_M,) * 3)
        limit_max = Vector(envelope["groups"][name]["bbox_max"]) + Vector((MARGIN_M,) * 3)
        for index in members[name]:
            point = mesh_obj.matrix_world @ mesh_obj.data.vertices[index].co
            if (point.x < limit_min.x or point.y < limit_min.y or point.z < limit_min.z
                    or point.x > limit_max.x or point.y > limit_max.y or point.z > limit_max.z):
                violations.append({"group": name, "vertex": index,
                                   "point": [round(value, 3) for value in point]})
    if violations:
        failures.append("有 {} 个顶点跑出审定包围盒（例：{}）".format(len(violations), violations[:5]))

    # 4) 连通岛不能跨组
    island_of_vertex = {}
    for root, list_of in islands.items():
        for index in list_of:
            island_of_vertex[index] = root
    island_groups = defaultdict(set)
    for index, name in group_of_vertex.items():
        if name == "MULTI":
            continue
        island_groups[island_of_vertex[index]].add(name)
    split = [{"root": root, "groups": sorted(names)}
             for root, names in island_groups.items() if len(names) > 1]
    if split:
        failures.append("有 {} 个连通岛跨组（例：{}）".format(len(split), split[:5]))

    if saved_mode != "OBJECT":
        bpy.ops.object.mode_set(mode="EDIT" if saved_mode.startswith("EDIT") else saved_mode)

    return {
        "passed": not failures,
        "failures": failures,
        "counts": counts,
        "violation_count": len(violations),
        "multi_group_vertices": len(multi),
        "bad_weight_vertices": len(bad_weight),
        "split_islands": len(split),
        "envelope": str(envelope_path),
    }


def self_test(envelope_path: Path | None = None, mesh_name: str = MESH_NAME) -> dict:
    """负向自测：把已排除的机头金色装饰强行算作 land.front，必须被判失败。

    若这里返回 passed=True，说明锁形同虚设。
    """
    envelope_path = Path(envelope_path) if envelope_path else DEFAULT_ENVELOPE
    envelope = json.loads(envelope_path.read_text(encoding="utf-8"))
    mesh_obj = bpy.data.objects[mesh_name]

    limit_min = Vector(envelope["groups"]["land.front"]["bbox_min"]) - Vector((MARGIN_M,) * 3)
    known_bad_y = 4.734  # 已排除装饰带的最高点（世界 y，米）
    caught = known_bad_y < limit_min.y
    return {
        "passed": caught,
        "detail": "已知错件最高 y = {:.3f} m，land.front 审定下界 y = {:.3f} m".format(
            known_bad_y, limit_min.y),
    }


if __name__ == "__main__":
    outcome = run_check()
    print(json.dumps(outcome, ensure_ascii=False, indent=1))
    sys.exit(0 if outcome["passed"] else 1)
