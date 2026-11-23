"""把 `starship_v1_rigged.blend` 导出成自包含 GLB（网格 + 骨骼 + 蒙皮 + 三段动画 + 材质贴图）。

为什么需要这个脚本
------------------
`starship_v1` 的绑定是负责人在 Blender GUI 里手工做的（`body` 骨架 8 根骨、5 个硬权重顶点组），
绑定结果只存在 `.blend` 里。导出参数一旦被人改错（例如勾上「应用修改器」），
蒙皮会**静默失效**——GLB 还是能出，但动画不再带动网格。所以把参数固化下来，
并在导出前后各做一次断言，让「导出成功」有可判定的含义。

用法
----
    & "E:\\blender-5.4.0-release\\blender.exe" --background `
        "docs\\resources\\starship\\starship_v1_rigged.blend" `
        --python tools\\tripo3d\\export_starship_v1_glb.py

默认写出 `docs/resources/starship/starship_v1_rigged.glb`（与输入 .blend 同目录）。
退出码非 0 表示断言失败，产物不可用。

导出前断言（对应 docs/bugs/BUG-0063 的回归锁）
---------------------------------------------
- 网格 `starship_v1`：9 296 顶点 / 7 515 三角面；`body` 骨架 8 根骨
- 三段动作都在：LandingGear_Cycle / Deploy / Retract
- 5 个顶点组的顶点数与包围盒仍在审定范围内（复用 `check_gear_group_envelope.py`）
- 3 张 2048² 贴图已打包进 .blend

导出后断言
----------
- GLB 里 `skins == 1`、`animations == 3`、`materials == 1`、`images == 3`
- 三角面仍是 7 515，POSITION 包围盒与导出前一致（1 cm 容差）
"""

from __future__ import annotations

import json
import os
import sys

import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import check_gear_group_envelope  # noqa: E402  (路径先入 sys.path)
import validate_glb  # noqa: E402

MESH_NAME = "starship_v1"
ARMATURE_NAME = "body"
EXPECTED_VERTICES = 9296
EXPECTED_TRIANGLES = 7515
EXPECTED_BONES = [
    "root",
    "land.front",
    "land01.R",
    "land02.R",
    "land01.L",
    "land02.L",
    "land01.L.002",
    "land01.R.002",
]
EXPECTED_ACTIONS = ["LandingGear_Cycle", "LandingGear_Deploy", "LandingGear_Retract"]
EXPECTED_IMAGES = 3
BBOX_TOLERANCE_M = 0.01


def fail(message: str) -> None:
    """断言失败：打印原因并以非 0 退出，避免把坏产物当成功。"""
    print("EXPORT_FAILED: " + message)
    raise SystemExit(1)


def current_glb_path() -> str:
    """输出路径：与当前 .blend 同目录、同名加 `_rigged` 后缀。"""
    blend_path = bpy.data.filepath
    if not blend_path:
        fail("当前没有已保存的 .blend，无法确定输出目录")
    base = os.path.splitext(os.path.basename(blend_path))[0]
    if base.endswith("_rigged"):
        base = base[: -len("_rigged")]
    return os.path.join(os.path.dirname(blend_path), base + "_rigged.glb")


def assert_scene(mesh_obj, armature_obj) -> dict:
    """导出前断言：几何、骨骼、动作、顶点组、贴图都在位。"""
    if bpy.context.mode != "OBJECT":
        bpy.ops.object.mode_set(mode="OBJECT")

    triangles = sum(len(polygon.vertices) - 2 for polygon in mesh_obj.data.polygons)
    if len(mesh_obj.data.vertices) != EXPECTED_VERTICES:
        fail("顶点数 {} ≠ {}".format(len(mesh_obj.data.vertices), EXPECTED_VERTICES))
    if triangles != EXPECTED_TRIANGLES:
        fail("三角面数 {} ≠ {}".format(triangles, EXPECTED_TRIANGLES))

    bones = [bone.name for bone in armature_obj.data.bones]
    if bones != EXPECTED_BONES:
        fail("骨骼列表与审定值不一致：{}".format(bones))

    missing_actions = [name for name in EXPECTED_ACTIONS if name not in bpy.data.actions]
    if missing_actions:
        fail("缺少动作：{}".format(missing_actions))

    envelope = check_gear_group_envelope.run_check(mesh_name=MESH_NAME)
    if not envelope["passed"]:
        fail("顶点组回归检查未通过：{}".format("; ".join(envelope["failures"])))

    packed_images = [
        image for image in bpy.data.images
        if image.packed_file is not None and image.size[0] == 2048 and image.size[1] == 2048
    ]
    if len(packed_images) != EXPECTED_IMAGES:
        fail("打包的 2048² 贴图数 {} ≠ {}".format(len(packed_images), EXPECTED_IMAGES))

    # 导出前的世界包围盒，导出后要用它核对尺寸没被改
    world_points = [mesh_obj.matrix_world @ vertex.co for vertex in mesh_obj.data.vertices]
    bbox_min = [min(point[axis] for point in world_points) for axis in range(3)]
    bbox_max = [max(point[axis] for point in world_points) for axis in range(3)]

    return {
        "vertices": len(mesh_obj.data.vertices),
        "triangles": triangles,
        "bones": bones,
        "actions": [action.name for action in bpy.data.actions],
        "packed_images": [image.name for image in packed_images],
        "bbox_min": bbox_min,
        "bbox_max": bbox_max,
    }


def export(mesh_obj, armature_obj, output_path: str) -> None:
    """按审定参数导出 GLB。任何一项改动都要同步改 manifest 的 `params.export_options`。"""
    bpy.ops.object.select_all(action="DESELECT")
    mesh_obj.select_set(True)
    armature_obj.select_set(True)
    bpy.context.view_layer.objects.active = armature_obj

    if os.path.exists(output_path):
        os.remove(output_path)

    bpy.ops.export_scene.gltf(
        filepath=output_path,
        export_format="GLB",
        use_selection=True,
        # 不能应用修改器：Armature 修改器一被烘焙，蒙皮就没了
        export_apply=False,
        export_animations=True,
        export_animation_mode="ACTIONS",
        export_nla_strips=True,
        export_bake_animation=False,
        export_force_sampling=True,
        export_frame_step=1,
        export_optimize_animation_size=True,
        export_optimize_animation_keep_anim_armature=True,
        # 帧 1 = 1/24 s → 平移到 0 s，运行时从 0 开始播
        export_anim_slide_to_zero=True,
        export_anim_single_armature=True,
        export_reset_pose_bones=True,
        export_current_frame=False,
        export_skins=True,
        export_all_influences=False,
        # 保留全部 8 根骨（root / land02.* 没有权重，但层级要留）
        export_def_bones=False,
        export_rest_position_armature=True,
        export_leaf_bone=False,
        export_materials="EXPORT",
        export_image_format="AUTO",
        export_texcoords=True,
        export_normals=True,
        export_tangents=False,
        export_yup=True,
        export_extras=True,
        export_cameras=False,
        export_lights=False,
        export_shared_accessors=False,
    )


def assert_glb(output_path: str, before: dict) -> dict:
    """导出后断言：skin / 动画 / 材质 / 贴图 / 三角面 / 尺寸都还在。"""
    info = validate_glb.inspect(output_path)

    if info["skins"] != 1:
        fail("GLB 里 skins = {}，蒙皮没导出来".format(info["skins"]))
    if info["animations"] != len(EXPECTED_ACTIONS):
        fail("GLB 里 animations = {} ≠ {}".format(info["animations"], len(EXPECTED_ACTIONS)))
    if info["materials"] != 1:
        fail("GLB 里 materials = {} ≠ 1".format(info["materials"]))
    if info["images"] != EXPECTED_IMAGES:
        fail("GLB 里 images = {} ≠ {}".format(info["images"], EXPECTED_IMAGES))
    if info["triangles"] != EXPECTED_TRIANGLES:
        fail("GLB 三角面 {} ≠ {}".format(info["triangles"], EXPECTED_TRIANGLES))

    # glTF Y-up 重排：gltf.x = blender.x, gltf.y = blender.z, gltf.z = -blender.y
    expected_min = [before["bbox_min"][0], before["bbox_min"][2], -before["bbox_max"][1]]
    expected_max = [before["bbox_max"][0], before["bbox_max"][2], -before["bbox_min"][1]]
    for axis in range(3):
        if abs(info["bbox_min"][axis] - expected_min[axis]) > BBOX_TOLERANCE_M:
            fail("包围盒 min 轴 {} 变了：{} vs {}".format(axis, info["bbox_min"][axis], expected_min[axis]))
        if abs(info["bbox_max"][axis] - expected_max[axis]) > BBOX_TOLERANCE_M:
            fail("包围盒 max 轴 {} 变了：{} vs {}".format(axis, info["bbox_max"][axis], expected_max[axis]))

    return info


def main() -> dict:
    mesh_obj = bpy.data.objects.get(MESH_NAME)
    armature_obj = bpy.data.objects.get(ARMATURE_NAME)
    if mesh_obj is None or armature_obj is None:
        fail("找不到 {} 或 {}".format(MESH_NAME, ARMATURE_NAME))

    output_path = current_glb_path()
    before = assert_scene(mesh_obj, armature_obj)
    export(mesh_obj, armature_obj, output_path)
    after = assert_glb(output_path, before)

    return {
        "output": output_path,
        "bytes": os.path.getsize(output_path),
        "before": before,
        "after": after,
    }


if __name__ == "__main__":
    print("EXPORT_OK " + json.dumps(main(), ensure_ascii=False))
