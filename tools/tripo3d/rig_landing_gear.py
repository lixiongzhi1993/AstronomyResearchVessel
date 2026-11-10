"""给 `shipland.glb` 绑定起落架骨架，并烘焙「收起 / 伸出」两段动画。

为什么不用 Tripo 绑骨：Tripo 的 `/animations/rig` 只支持生物拓扑
（biped / quadruped / hexapod / octopod / avian / serpentine / aquatic / others），
`rig-check` 对这份飞船资产实测返回 `riggable=false`；`/animations/retarget` 也只能套
预设动作（walk / run / jump …），没有自定义关键帧接口。所以绑骨与动画在本机 Blender 里做。

骨架设计（坐标与 `shipland.glb` 一致：米、Y 向上、机头 +X、原点在包围盒中心）：

    hull_root      船体（其余全部网格）
    ├─ gear_nose  前起落架，枢轴在腿根 (+0.374, -0.053, 0.000)
    ├─ gear_main_L 左主起落架，枢轴 (-0.006, -0.047, +0.158)
    └─ gear_main_R 右主起落架，枢轴 (-0.006, -0.041, -0.158)

权重是**硬权重**（每个顶点 1.0 只属于自己的那根骨），机械件不需要蒙皮过渡，
这样也不会出现撕裂。网格按「连通分量 + 空间footprint」整块分配，不切断任何面。

两段动画各 2.0 s / 24 fps / 48 帧：
- `gear_retract`：放下 → 收起（绕枢轴内折 95°，同时沿世界 Y 抬 0.06 m）
- `gear_deploy` ：收起 → 放下（同一套关键帧的逐帧反向）

用法（无界面）：

    blender.exe --background --factory-startup `
      --python tools/tripo3d/rig_landing_gear.py -- `
      --input docs/resources/shipland.glb --output docs/resources/shipland_rigged.glb
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

import bpy
import numpy as np
from mathutils import Matrix, Quaternion, Vector

# --------------------------------------------------------------------------- 常量

# 24 fps 是官方《骨骼动画》建议档位之一（ADR-0014 §1.3），也便于在引擎里按帧数核对时长。
FRAMES_PER_SECOND = 24
CLIP_SECONDS = 2.0
FIRST_FRAME = 1
LAST_FRAME = FIRST_FRAME + int(round(FRAMES_PER_SECOND * CLIP_SECONDS))  # 49

# 起落架内折角度（度）。95° 略过 90°，让腿在收起后贴住舱底而不是停在水平位置。
FOLD_DEGREES = 95.0
# 收起时沿世界 Y 抬升的高度（米）。飞船总高 0.347 m，0.06 m ≈ 腿长的一半，
# 刚好把折叠后的腿收进机腹轮廓内；数值需要人眼在渲染图里确认。
RETRACT_LIFT_M = 0.06

# 与 `tools/tripo3d/retract_gear.py` 的默认分段一致：前段 x ∈ [0.23, 0.49]（中置），
# 中后段 x ∈ [-0.13, 0.11]（左右各一）。这里用于判定连通分量属于哪个起落架。
NOSE_GEAR_X_MIN = 0.20
NOSE_GEAR_HALF_WIDTH_M = 0.10
MAIN_GEAR_X_ABS_MAX = 0.17
MAIN_GEAR_HALF_WIDTH_MIN = 0.08
# 起落架碎块整体都在机腹以下；超过这个高度的连通分量一律算船体（避免把舱底蒙皮拉走）。
GEAR_TOP_Y_MAX = 0.02
# 紧凑度上限：起落架是细长小件，机腹整流罩/龙骨条会跨越大半船长。
# 实测（2026-11-07）：腿件最长 x 0.093 m / z 0.054 m；两块整流罩 ext_x 0.176 与 0.309 m，
# 用 0.10 / 0.085 可以干净分开，且左右两条腿的碎块数量对称。
GEAR_MAX_EXTENT_X_M = 0.10
GEAR_MAX_EXTENT_Z_M = 0.085
# 腿件最低点必须低于这个高度；机腹以上的小凸起不算起落架。
GEAR_BOTTOM_Y_MAX = -0.06

BONE_HULL = "hull_root"
BONE_NOSE = "gear_nose"
BONE_MAIN_LEFT = "gear_main_L"
BONE_MAIN_RIGHT = "gear_main_R"

CLIP_RETRACT = "gear_retract"
CLIP_DEPLOY = "gear_deploy"


# ----------------------------------------------------------------------- 几何分组
#
# 坐标系陷阱：Blender 的 glTF 导入器会把 glTF 的 Y-up 转成 Blender 的 Z-up，
# 顶点实际是 `blender = (gltf.x, -gltf.z, gltf.y)`。本文件所有**阈值与枢轴**都按
# `shipland.glb` 的原始坐标（机头 +X、Y 向上、米）写，读写顶点时用下面两个函数换算。


def model_positions(mesh) -> np.ndarray:
    """返回 glTF 坐标下的顶点位置（与 `shipland.glb` 一致），供分类与枢轴计算。"""
    raw = np.array([v.co[:] for v in mesh.vertices], dtype=np.float64)
    # blender(x, y, z) -> gltf(x, y, z) = (bx, bz, -by)
    return np.column_stack((raw[:, 0], raw[:, 2], -raw[:, 1]))


def to_blender(point: Vector) -> Vector:
    """把 glTF 坐标下的点换回 Blender 坐标（建骨骼用）。"""
    return Vector((point.x, -point.z, point.y))


def gltf_axis_to_blender(axis: Vector) -> Vector:
    """把 glTF 世界坐标轴换到 Blender：gx→x, gy→z, gz→-y。"""
    return Vector((axis.x, -axis.z, axis.y))



def _union_find_groups(mesh) -> dict[int, int]:
    """按边连通性把顶点并成连通分量，返回 {顶点下标: 分量根}。

    导出的 GLB 在 UV / 硬边处拆过顶点，所以一个「零件」通常是一个独立分量；
    按分量整块分配权重，可以保证不会从某个面片中间切开。
    """
    parent = list(range(len(mesh.vertices)))

    def find(index: int) -> int:
        while parent[index] != index:
            parent[index] = parent[parent[index]]
            index = parent[index]
        return index

    def union(a: int, b: int) -> None:
        root_a, root_b = find(a), find(b)
        if root_a != root_b:
            parent[root_b] = root_a

    for edge in mesh.edges:
        union(edge.vertices[0], edge.vertices[1])
    return {index: find(index) for index in range(len(mesh.vertices))}


def classify_vertices(mesh) -> dict[str, np.ndarray]:
    """把顶点分成 4 组，返回 {骨名: 顶点下标数组}。

    判据是「分量包围盒」而不是单个顶点：一个零件要么整块跟着腿动，要么整块留在船体，
    这样收起过程中不会出现半截腿被拉长。
    """
    roots = _union_find_groups(mesh)
    positions = model_positions(mesh)

    # 先按分量聚合包围盒
    by_root: dict[int, list[int]] = {}
    for index, root in roots.items():
        by_root.setdefault(root, []).append(index)

    groups: dict[str, list[int]] = {BONE_HULL: [], BONE_NOSE: [], BONE_MAIN_LEFT: [], BONE_MAIN_RIGHT: []}
    components: list[dict] = []

    for root, members in by_root.items():
        pts = positions[members]
        x_min, y_min, z_min = pts.min(axis=0)
        x_max, y_max, z_max = pts.max(axis=0)
        center_x = float(pts[:, 0].mean())
        center_z = float(pts[:, 2].mean())
        extent_x = float(x_max - x_min)
        extent_z = float(z_max - z_min)
        bone = BONE_HULL

        # 三个条件同时成立才判为起落架：紧凑、整体在机腹以下、落在某条腿的柱体内。
        # 单看包围盒会误吞机腹整流罩（跨大半船长），单看中心会把左右两条腿判到同一侧。
        compact = (
            extent_x <= GEAR_MAX_EXTENT_X_M
            and extent_z <= GEAR_MAX_EXTENT_Z_M
            and y_max < GEAR_TOP_Y_MAX
            and y_min < GEAR_BOTTOM_Y_MAX
        )
        if compact:
            if center_x > NOSE_GEAR_X_MIN and abs(center_z) < NOSE_GEAR_HALF_WIDTH_M:
                bone = BONE_NOSE
            elif abs(center_x) < MAIN_GEAR_X_ABS_MAX and abs(center_z) > MAIN_GEAR_HALF_WIDTH_MIN:
                bone = BONE_MAIN_LEFT if center_z > 0 else BONE_MAIN_RIGHT

        groups[bone].extend(members)
        components.append(
            {
                "bone": bone,
                "vertices": len(members),
                "x": [round(float(x_min), 3), round(float(x_max), 3)],
                "y": [round(float(y_min), 3), round(float(y_max), 3)],
                "z": [round(float(z_min), 3), round(float(z_max), 3)],
            }
        )

    report = {bone: len(members) for bone, members in groups.items()}
    print(f"[groups] 顶点分配 {report}")
    for bone in (BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT):
        pieces = [c for c in components if c["bone"] == bone]
        if pieces:
            xs = [c["x"] for c in pieces]
            ys = [c["y"] for c in pieces]
            zs = [c["z"] for c in pieces]
            print(
                f"  {bone}: {len(pieces)} 个碎块, "
                f"x[{min(p[0] for p in xs):+.3f},{max(p[1] for p in xs):+.3f}] "
                f"y[{min(p[0] for p in ys):+.3f},{max(p[1] for p in ys):+.3f}] "
                f"z[{min(p[0] for p in zs):+.3f},{max(p[1] for p in zs):+.3f}]"
            )
    return {bone: np.array(members, dtype=np.int64) for bone, members in groups.items()}


def pivot_of(positions: np.ndarray, vertices: np.ndarray) -> Vector:
    """取一组顶点的「腿根中心」作为枢轴：x/z 取均值，y 取该组最高点。

    枢轴必须在腿与船体的交界处，绕它旋转才是「收进舱内」；放在包围盒中心会让腿摆到机身外。
    """
    pts = positions[vertices]
    return Vector(
        (
            float(pts[:, 0].mean()),
            float(pts[:, 1].max()),
            float(pts[:, 2].mean()),
        )
    )


# ------------------------------------------------------------------------- 骨架构建


def build_armature(pivots: dict[str, Vector]) -> bpy.types.Object:
    """创建 4 根骨的骨架对象；起落架骨挂在船体骨下面，方便整体变换。"""
    armature = bpy.data.armatures.new("landing_gear_rig")
    armature_object = bpy.data.objects.new("landing_gear_rig", armature)
    bpy.context.collection.objects.link(armature_object)

    bpy.context.view_layer.objects.active = armature_object
    armature_object.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")

    hull_bone = armature.edit_bones.new(BONE_HULL)
    hull_bone.head = Vector((0.0, -0.02, 0.0))
    hull_bone.tail = Vector((0.0, 0.08, 0.0))

    for name in (BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT):
        bone = armature.edit_bones.new(name)
        head = to_blender(pivots[name])
        # 尾巴朝下（glTF -Y = Blender -Z），与腿的伸出方向一致；长度取到腿部最低点附近。
        bone.head = head
        bone.tail = head + Vector((0.0, 0.0, -0.12))
        bone.parent = hull_bone
        bone.use_connect = False

    bpy.ops.object.mode_set(mode="OBJECT")
    return armature_object


def bind_mesh(mesh_object: bpy.types.Object, groups: dict[str, np.ndarray], armature_object: bpy.types.Object) -> None:
    """按预分组写顶点组并挂 Armature 修改器（不用自动权重）。"""
    for bone_name, vertices in groups.items():
        vertex_group = mesh_object.vertex_groups.new(name=bone_name)
        if len(vertices):
            vertex_group.add([int(v) for v in vertices], 1.0, "REPLACE")

    modifier = mesh_object.modifiers.new(name="Armature", type="ARMATURE")
    modifier.object = armature_object
    mesh_object.parent = armature_object

    # 硬权重：每个顶点只有一根骨，权重 1.0。机械件不需要过渡带。
    print("[bind ] 顶点组写入完成，权重上限 4 已满足（实际每顶点 1 根骨）")


# ------------------------------------------------------------------------- 动画烘焙


def local_channel_for_world_motion(
    bone_rest: Matrix,
    pivot: Vector,
    axis: Vector,
    angle_radians: float,
    lift: Vector,
) -> tuple[Vector, Quaternion]:
    """把「绕世界轴转 + 沿世界方向平移」换算成 pose bone 的 location / rotation_quaternion。

    推导：父骨（hull_root）自身不动时，pose 矩阵 = rest @ T(loc) @ R(local)，
    所以 T(loc) @ R(local) = rest⁻¹ · T(world) · R(pivot) · rest。
    不这么换算而直接给欧拉角，会因为骨骼自身朝向不同，左右两条腿转反。
    """
    world_rotation = (
        Matrix.Translation(lift)
        @ Matrix.Translation(pivot)
        @ Matrix.Rotation(angle_radians, 4, axis)
        @ Matrix.Translation(-pivot)
    )
    local_matrix = bone_rest.inverted() @ world_rotation @ bone_rest
    location, rotation, _scale = local_matrix.decompose()
    return location, rotation


def smoothstep(t: float) -> float:
    """0→1 的 C1 缓动，避免起落架在首尾出现速度突变。"""
    return t * t * (3.0 - 2.0 * t)


def bake_clip(
    armature_object: bpy.types.Object,
    clips: list[tuple[str, float]],
    name: str,
    reverse: bool,
) -> bpy.types.Action:
    """烘焙一段动画。

    `clips` 是「(骨名, 收起进度 0→1)」的终点角度表；`reverse=True` 时逐帧取反向，
    保证伸出与收起完全对称（时长、缓动、路径一致）。
    """
    action = bpy.data.actions.new(name)
    action.use_fake_user = True
    armature_object.animation_data.action = action

    bpy.context.view_layer.objects.active = armature_object
    bpy.ops.object.mode_set(mode="POSE")

    bones = armature_object.pose.bones
    rest_matrices = {
        bone.name: armature_object.data.bones[bone.name].matrix_local.copy() for bone in bones
    }
    key_frames = list(range(FIRST_FRAME, LAST_FRAME + 1, 6))
    if key_frames[-1] != LAST_FRAME:
        key_frames.append(LAST_FRAME)

    for target_bone, progress in clips:
        pose_bone = bones[target_bone]
        pose_bone.rotation_mode = "QUATERNION"
        pivot = armature_object.data.bones[target_bone].head_local.copy()
        # 前起落架绕 glTF Z 内折（向后收），左右主起落架绕 glTF X 内折（朝机身中线收）。
        if target_bone == BONE_NOSE:
            axis_gltf = Vector((0.0, 0.0, 1.0))
            sign = -1.0
        else:
            axis_gltf = Vector((1.0, 0.0, 0.0))
            sign = 1.0 if target_bone == BONE_MAIN_LEFT else -1.0
        axis = gltf_axis_to_blender(axis_gltf)
        # 收起时沿世界「上」抬一段（glTF +Y 在 Blender 里是 +Z）。
        lift = gltf_axis_to_blender(Vector((0.0, RETRACT_LIFT_M, 0.0)))

        for frame in key_frames:
            t = (frame - FIRST_FRAME) / (LAST_FRAME - FIRST_FRAME)
            eased = smoothstep(1.0 - t if reverse else t) * progress
            angle = sign * math.radians(FOLD_DEGREES) * eased
            lift_vector = lift * eased
            location, rotation = local_channel_for_world_motion(
                rest_matrices[target_bone], pivot, axis, angle, lift_vector
            )
            pose_bone.location = location
            pose_bone.rotation_quaternion = rotation
            pose_bone.keyframe_insert(data_path="location", frame=frame)
            pose_bone.keyframe_insert(data_path="rotation_quaternion", frame=frame)

    bpy.ops.object.mode_set(mode="OBJECT")
    armature_object.animation_data.action = None
    print(f"[clip ] {name}: 帧 {FIRST_FRAME}–{LAST_FRAME}，{len(key_frames)} 个关键帧/骨")
    return action


def stash_to_nla(armature_object: bpy.types.Object, action: bpy.types.Action) -> None:
    """把 Action 放进独立 NLA 轨道；glTF 导出器按轨道导出成独立 animation。"""
    track = armature_object.animation_data.nla_tracks.new()
    track.name = action.name
    track.strips.new(action.name, int(action.frame_range[0]), action)
    track.mute = False


# ----------------------------------------------------------------------- 验证渲染


def report_pose_stats(
    mesh_object: bpy.types.Object,
    groups: dict[str, np.ndarray],
    scene: bpy.types.Scene,
) -> None:
    """逐帧量「哪些顶点动了多少」：船体必须基本不动，三条腿必须动，且收起后不再垂到最低点。

    数字判据（2026-11-07 本资产实测）：
    - hull_root 最大位移 ≤ 1e-4 m（硬权重下不应有任何漂移）
    - 三条腿在末帧位移 ≥ 0.05 m
    - 收起后腿部最低点 ≥ -0.12 m（原模型最低点 -0.174 m）
    """
    rest = model_positions(mesh_object.data)
    for frame in (FIRST_FRAME, 25, LAST_FRAME):
        scene.frame_set(frame)
        depsgraph = bpy.context.evaluated_depsgraph_get()
        evaluated = mesh_object.evaluated_get(depsgraph)
        deformed_mesh = evaluated.to_mesh()
        blender_points = np.array([v.co[:] for v in deformed_mesh.vertices], dtype=np.float64)
        evaluated.to_mesh_clear()
        deformed = np.column_stack((blender_points[:, 0], blender_points[:, 2], -blender_points[:, 1]))

        summary = []
        for bone_name in (BONE_HULL, BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT):
            indices = groups[bone_name]
            displacement = np.linalg.norm(deformed[indices] - rest[indices], axis=1)
            summary.append(
                f"{bone_name}: max Δ={displacement.max():.4f} m, y_min={deformed[indices][:, 1].min():+.4f}"
            )
        print(f"[pose ] frame {frame:02d} | " + " | ".join(summary))


def report_retract_coverage(
    mesh_object: bpy.types.Object,
    groups: dict[str, np.ndarray],
    scene: bpy.types.Scene,
) -> None:
    """收起后「还有多少腿顶点垂在机腹下面」——用从下方看是否被船体底面挡住来判定。

    判法：从每个腿部顶点正下方（Blender −Z 方向 0.5 m 处）向 +Z 发射线，
    取与船体面的第一个交点；若交点高于该顶点，说明顶点在机腹内侧（从下方看不见）。
    比「正上方有没有船体面」严格：那个判法把「腿挂在肚子外但头顶有甲板」也算成遮住。
    """
    from mathutils.bvhtree import BVHTree

    hull_indices = {int(index) for index in groups[BONE_HULL]}
    rest_vertices = [vertex.co.copy() for vertex in mesh_object.data.vertices]
    hull_faces = [
        tuple(polygon.vertices)
        for polygon in mesh_object.data.polygons
        if all(int(index) in hull_indices for index in polygon.vertices)
    ]
    if not hull_faces:
        print("[cover] 没有船体面，跳过遮挡测试")
        return
    hull_tree = BVHTree.FromPolygons(rest_vertices, hull_faces, all_triangles=False, epsilon=0.0)

    def hidden_ratio(indices: list[int], points: list[Vector]) -> float:
        hidden = 0
        for index in indices:
            point = points[index]
            origin = Vector((point.x, point.y, -0.5))
            hit, _normal, _face, _distance = hull_tree.ray_cast(origin, Vector((0.0, 0.0, 1.0)), 1.0)
            # 从下方看：船体底面在顶点**下面**（hit.z < point.z）才算被挡住；
            # 反过来（船体面在顶点上方）说明腿还垂在肚子外，正是要发现的情况。
            if hit is not None and hit.z < point.z - 0.001:
                hidden += 1
        return hidden / max(len(indices), 1)

    rest_points = [vertex.co.copy() for vertex in mesh_object.data.vertices]
    for frame in (FIRST_FRAME, LAST_FRAME):
        scene.frame_set(frame)
        depsgraph = bpy.context.evaluated_depsgraph_get()
        evaluated = mesh_object.evaluated_get(depsgraph)
        deformed_mesh = evaluated.to_mesh()
        deformed_points = [vertex.co.copy() for vertex in deformed_mesh.vertices]
        evaluated.to_mesh_clear()
        points = rest_points if frame == FIRST_FRAME else deformed_points
        for bone_name in (BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT):
            indices = [int(index) for index in groups[bone_name]]
            ratio = hidden_ratio(indices, points)
            print(f"[cover] frame {frame} {bone_name}: {ratio:.1%} 顶点已在机腹内侧")


def setup_verification_render(scene: bpy.types.Scene) -> None:
    """Cycles CPU + 正交相机；不用 Workbench（后台模式没有 GPU 上下文）。"""
    scene.render.engine = "CYCLES"
    scene.cycles.device = "CPU"
    scene.cycles.samples = 24
    scene.render.resolution_x = 720
    scene.render.resolution_y = 720
    scene.render.film_transparent = False

    world = scene.world or bpy.data.worlds.new("verification_world")
    scene.world = world
    world.use_nodes = True
    background = world.node_tree.nodes.get("Background")
    if background:
        background.inputs[0].default_value = (0.05, 0.05, 0.06, 1.0)
        background.inputs[1].default_value = 1.0

    camera_data = bpy.data.cameras.new("verification_camera")
    camera_data.type = "ORTHO"
    camera_data.ortho_scale = 1.35
    camera = bpy.data.objects.new("verification_camera", camera_data)
    bpy.context.collection.objects.link(camera)
    camera.location = Vector((1.9, -1.9, 1.5))
    direction = Vector((0.0, 0.0, 0.0)) - camera.location
    camera.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
    scene.camera = camera

    light_data = bpy.data.lights.new("verification_light", type="SUN")
    light_data.energy = 3.0
    light = bpy.data.objects.new("verification_light", light_data)
    bpy.context.collection.objects.link(light)
    light.rotation_euler = (math.radians(55), 0.0, math.radians(35))


def assign_group_colors(mesh_object: bpy.types.Object, groups: dict[str, np.ndarray]) -> list:
    """临时给 4 个组各上一块纯色材质，用渲染图核对分组是否正确；返回原材质列表。

    分组错了在最终动画里表现为「船体零件跟着腿飞走」，只看数字看不出来，必须看图。
    """
    original_materials = list(mesh_object.data.materials)
    palette = {
        BONE_HULL: (0.55, 0.57, 0.60, 1.0),
        BONE_NOSE: (0.90, 0.20, 0.15, 1.0),
        BONE_MAIN_LEFT: (0.20, 0.80, 0.30, 1.0),
        BONE_MAIN_RIGHT: (0.20, 0.45, 0.95, 1.0),
    }
    material_index = {}
    for slot, (bone_name, color) in enumerate(palette.items()):
        material = bpy.data.materials.new(f"verify_{bone_name}")
        material.use_nodes = True
        principled = material.node_tree.nodes.get("Principled BSDF")
        if principled:
            principled.inputs["Base Color"].default_value = color
            principled.inputs["Roughness"].default_value = 0.8
        mesh_object.data.materials.append(material)
        material_index[bone_name] = len(mesh_object.data.materials) - 1

    vertex_bone = {}
    for bone_name, vertices in groups.items():
        for index in vertices:
            vertex_bone[int(index)] = material_index[bone_name]

    for polygon in mesh_object.data.polygons:
        counts: dict[int, int] = {}
        for vertex_index in polygon.vertices:
            slot = vertex_bone.get(vertex_index)
            counts[slot] = counts.get(slot, 0) + 1
        polygon.material_index = max(counts, key=counts.get)
    return original_materials


def render_frames(output_dir: Path, frames: list[int], prefix: str) -> list[Path]:
    """渲染指定帧，返回 PNG 路径；文件名带帧号，便于肉眼看收放过程。"""
    output_dir.mkdir(parents=True, exist_ok=True)
    written = []
    for frame in frames:
        bpy.context.scene.frame_set(frame)
        path = output_dir / f"{prefix}_f{frame:03d}.png"
        bpy.context.scene.render.filepath = str(path)
        bpy.ops.render.render(write_still=True)
        written.append(path)
        print(f"[render] {path}")
    return written


# --------------------------------------------------------------------------- 主流程


def register_asset(
    asset_id: str,
    glb_path: Path,
    pivots: dict[str, Vector],
    derived_from: str,
    size_targets: str,
    tags: str,
    manifest_path: Path,
) -> None:
    """把产物登记进 `tools/tripo3d/manifest.json`（task_type=derived、credits=0）。

    Tripo 生成的资产走 `tripo.finalize_output`，那里带 task_id 与额度；
    本产物是本地 Blender 算出来的，所以字段对齐派生资产：task_id 为空、记 derived_from。
    与 Tripo 产物唯一的差别是**允许 skin**（ADR-0014 §2.3 的例外，理由写进 warnings 之外的 rig 块）。
    """
    import hashlib
    from datetime import datetime, timezone

    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import tripo  # noqa: E402
    import validate_glb  # noqa: E402

    info = validate_glb.inspect(glb_path)
    problems = validate_glb.check(
        info,
        max_triangles=8000,
        expect_height_m=None,
        max_materials=1,
        max_texture=2048,
        allow_skin=True,
    )
    for problem in problems:
        print(f"[warn] {asset_id}: {problem}")

    spatial_variants = {}
    for chunk in size_targets.split(","):
        role, _, meters = chunk.partition(":")
        if role.strip() and meters.strip():
            spatial_variants[role.strip()] = tripo.scale_block(info, float(meters), "x")

    manifest = tripo.load_manifest(manifest_path)
    record = {
        "id": asset_id,
        "category": asset_id.split("/")[0],
        "name": asset_id.split("/")[1],
        "variant": int(asset_id.rsplit("v", 1)[-1]),
        "tags": [tag for tag in tags.split(",") if tag],
        "prompt": None,
        "params": {
            "tool": "tools/tripo3d/rig_landing_gear.py",
            "fold_degrees": FOLD_DEGREES,
            "retract_lift_m": RETRACT_LIFT_M,
            "fps": FRAMES_PER_SECOND,
            "clip_frames": [FIRST_FRAME, LAST_FRAME],
        },
        "task_id": None,
        "task_type": "derived",
        "credits": 0.0,
        "files": {"glb": tripo.rel(glb_path), "preview": None},
        "sha256": hashlib.sha256(glb_path.read_bytes()).hexdigest(),
        "metrics": {
            "triangles": info["triangles"],
            "materials": info["materials"],
            "textures": info["textures"],
            "texture_sizes": info["texture_sizes"],
            "size_m": info["size_m"],
            "skins": info["skins"],
            "animations": info["animations"],
        },
        "rig": {
            "bones": [BONE_HULL, BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT],
            "weighting": "hard (1 bone per vertex, weight 1.0)",
            "clips": [CLIP_RETRACT, CLIP_DEPLOY],
            "clip_seconds": CLIP_SECONDS,
            "pivots_m": {name: [round(value, 4) for value in pivot] for name, pivot in pivots.items()},
        },
        "spatial": spatial_variants.get("exterior") or tripo.scale_block(info, None, "x"),
        "spatial_variants": spatial_variants,
        "warnings": problems,
        "derived_from": derived_from,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    manifest["assets"][asset_id] = record
    tripo.save_manifest(manifest_path, manifest)
    print(f"[ok  ] manifest += {asset_id}（derived_from={derived_from}）")
    for role, block in spatial_variants.items():
        print(
            f"       spatial[{role}]: scale={block['scale']} "
            f"pivot_bottom_offset_m={block['pivot_bottom_offset_m']} "
            f"(target {block['target_size_m']} m along {block['target_axis']})"
        )


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="给飞船模型绑定起落架骨骼并烘焙收放动画")
    parser.add_argument("--input", required=True, help="输入 GLB（默认应为 docs/resources/shipland.glb）")
    parser.add_argument("--output", required=True, help="输出 GLB（含骨架与两段动画）")
    parser.add_argument("--verify-dir", help="验证渲染图输出目录；不给就不渲染")
    parser.add_argument("--report", help="把分组/骨架/动画统计写成 JSON，便于回归比对")
    parser.add_argument("--asset-id", help="登记进 manifest 的资产 id，如 starship/shipland_rig/v1")
    parser.add_argument("--derived-from", default="docs/resources/shipland.glb", help="来源资产 id 或路径")
    parser.add_argument("--size-target", default="exterior:12", help="目标尺寸 role:米，逗号分隔")
    parser.add_argument("--tags", default="starship,landing_gear,rigged", help="manifest 标签")
    parser.add_argument(
        "--manifest",
        default=str(Path(__file__).resolve().parent / "manifest.json"),
        help="manifest 路径",
    )
    args = parser.parse_args(argv)

    input_path = Path(args.input).resolve()
    output_path = Path(args.output).resolve()
    if not input_path.is_file():
        raise SystemExit(f"找不到输入模型：{input_path}")

    # 清空出厂场景（Cube / Light / Camera），避免多出来的物体被一起导出。
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(input_path))

    mesh_objects = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
    if len(mesh_objects) != 1:
        raise SystemExit(f"期望 1 个网格对象，实际 {len(mesh_objects)} 个：{[o.name for o in mesh_objects]}")
    mesh_object = mesh_objects[0]
    print(f"[import] {input_path.name}: {len(mesh_object.data.vertices)} 顶点 / {len(mesh_object.data.polygons)} 面")

    positions = model_positions(mesh_object.data)
    groups = classify_vertices(mesh_object.data)
    pivots = {
        BONE_NOSE: pivot_of(positions, groups[BONE_NOSE]),
        BONE_MAIN_LEFT: pivot_of(positions, groups[BONE_MAIN_LEFT]),
        BONE_MAIN_RIGHT: pivot_of(positions, groups[BONE_MAIN_RIGHT]),
    }
    for bone_name, pivot in pivots.items():
        print(f"[pivot] {bone_name}: ({pivot.x:+.3f}, {pivot.y:+.3f}, {pivot.z:+.3f})")

    armature_object = build_armature(pivots)
    bind_mesh(mesh_object, groups, armature_object)
    armature_object.animation_data_create()

    retract = bake_clip(
        armature_object,
        [(BONE_NOSE, 1.0), (BONE_MAIN_LEFT, 1.0), (BONE_MAIN_RIGHT, 1.0)],
        CLIP_RETRACT,
        reverse=False,
    )
    deploy = bake_clip(
        armature_object,
        [(BONE_NOSE, 1.0), (BONE_MAIN_LEFT, 1.0), (BONE_MAIN_RIGHT, 1.0)],
        CLIP_DEPLOY,
        reverse=True,
    )
    stash_to_nla(armature_object, retract)
    stash_to_nla(armature_object, deploy)
    # 两条 NLA 轨道同一帧区间会互相覆盖；默认只让「收起」生效，渲染与统计才看得到它。
    armature_object.animation_data.nla_tracks[CLIP_DEPLOY].mute = True

    scene = bpy.context.scene
    scene.render.fps = FRAMES_PER_SECOND
    scene.frame_start = FIRST_FRAME
    scene.frame_end = LAST_FRAME

    report_pose_stats(mesh_object, groups, scene)
    report_retract_coverage(mesh_object, groups, scene)

    if args.verify_dir:
        verify_dir = Path(args.verify_dir).resolve()
        setup_verification_render(scene)
        original_materials = assign_group_colors(mesh_object, groups)
        render_frames(verify_dir, [FIRST_FRAME], "groups")
        # 还原原材质再渲染动作过程，避免颜色图被当成最终观感
        mesh_object.data.materials.clear()
        for material in original_materials:
            mesh_object.data.materials.append(material)
        for polygon in mesh_object.data.polygons:
            polygon.material_index = 0
        render_frames(verify_dir, [FIRST_FRAME, 25, LAST_FRAME], CLIP_RETRACT)
        deploy_track = armature_object.animation_data.nla_tracks[CLIP_DEPLOY]
        retract_track = armature_object.animation_data.nla_tracks[CLIP_RETRACT]
        retract_track.mute = True
        deploy_track.mute = False
        render_frames(verify_dir, [FIRST_FRAME], CLIP_DEPLOY)
        retract_track.mute = False
        deploy_track.mute = True
        for track in armature_object.animation_data.nla_tracks:
            track.mute = False
        # 验证用的相机与灯不能进产物：删掉对象和它们的数据块。
        for obj in list(bpy.context.scene.objects):
            if obj.type in {"CAMERA", "LIGHT"}:
                data = obj.data
                bpy.data.objects.remove(obj, do_unlink=True)
                bpy.data.cameras.remove(data) if isinstance(data, bpy.types.Camera) else bpy.data.lights.remove(data)

    output_path.parent.mkdir(parents=True, exist_ok=True)
    # 导出器会跳过静音轨道；两条轨道都必须在导出前解除静音。
    for track in armature_object.animation_data.nla_tracks:
        track.mute = False
    bpy.ops.export_scene.gltf(
        filepath=str(output_path),
        export_format="GLB",
        export_animations=True,
        export_animation_mode="NLA_TRACKS",
        export_frame_range=False,
        export_optimize_animation_size=False,
        export_anim_slide_to_zero=True,
        export_skins=True,
        export_tangents=True,
        export_apply=False,
    )
    print(f"[export] {output_path}")

    if args.asset_id:
        register_asset(
            args.asset_id,
            output_path,
            pivots,
            args.derived_from,
            args.size_target,
            args.tags,
            Path(args.manifest).resolve(),
        )

    if args.report:
        payload = {
            "input": str(input_path),
            "output": str(output_path),
            "bones": [BONE_HULL, BONE_NOSE, BONE_MAIN_LEFT, BONE_MAIN_RIGHT],
            "pivots_m": {name: [round(v, 4) for v in pivot] for name, pivot in pivots.items()},
            "group_vertex_counts": {name: int(len(v)) for name, v in groups.items()},
            "clips": {CLIP_RETRACT: [FIRST_FRAME, LAST_FRAME], CLIP_DEPLOY: [FIRST_FRAME, LAST_FRAME]},
            "fps": FRAMES_PER_SECOND,
            "fold_degrees": FOLD_DEGREES,
            "retract_lift_m": RETRACT_LIFT_M,
        }
        Path(args.report).write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"[report] {args.report}")
    return 0


if __name__ == "__main__":
    argv = sys.argv[sys.argv.index("--") + 1 :] if "--" in sys.argv else []
    sys.exit(main(argv))
