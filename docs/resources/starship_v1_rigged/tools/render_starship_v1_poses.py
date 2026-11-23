"""无头渲染 `starship_v1_rigged.glb` 的两个起落架姿态，产出交付取证图。

为什么要这个脚本：`starship_v1_rigged.glb` 是本项目唯一带骨骼动画的整机资产，
「骨骼 / 动画 / 材质是否真的在一起」只有从 **GLB 本身**渲染才看得出来 ——
从 `.blend` 预览只能证明源文件没问题。所以这里重新导入 GLB、用相机渲，
不依赖 GUI 视口（`--background` 可跑）。

输出（默认写到 `.tmp/blender-rig/final_export/`）：
- `pose_down.png`      `LandingGear_Retract` 帧 1（起落架放下）
- `pose_retracted.png` 同动作帧 49（完全收起）
- `two_poses_side_by_side.png` 两张并排，给负责人一眼确认

用法：
    & "E:\\blender-5.4.0-release\\blender.exe" --background --factory-startup ^
      --python tools\\tripo3d\\render_starship_v1_poses.py

坐标系：GLB 导入后是 Blender Z-up；机头沿 −Y、机翼沿 ±X、腹部贴近 z≈0。
"""

import os
import sys

import bpy
import numpy as np
from mathutils import Vector

# 仓库根目录：本文件在 tools/tripo3d/ 下，往上两级
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
GLB_FILENAME = "starship_v1_rigged.glb"
DEFAULT_OUT_DIR = os.path.join(REPO_ROOT, ".tmp", "blender-rig", "final_export")

# 动作名来自导出时的 Blender Action（glTF `animations[].name`），不要依赖下标
ACTION_NAME = "LandingGear_Retract"

# 姿态 → (动作内帧号, 输出文件名)。24 fps，2 s = 48 帧：
# 帧 1 是「放下」，帧 49 是「收起」的末帧。
POSES = [(1, "pose_down.png", "gear DOWN"), (49, "pose_retracted.png", "gear RETRACTED")]

# 渲染分辨率（单张）。放进文档拼图后仍能看清起落架细节
RENDER_WIDTH = 900
RENDER_HEIGHT = 700

# 背景色：中性深灰，避免亮背景把灰白涂装冲得看不出轮廓
BACKGROUND_GREY = 0.09

# 拼图参数：两块之间的间隔（像素）
COMPOSITE_GAP = 8


def output_dir() -> str:
    """取输出目录：`-- <dir>` 可覆盖默认值。"""
    argv = sys.argv
    if "--" in argv:
        rest = argv[argv.index("--") + 1 :]
        if rest:
            return rest[0]
    return DEFAULT_OUT_DIR


def resolve_glb_path() -> str:
    """定位 GLB：先看命令行参数，再看仓库布局，最后看「与本脚本同目录」。

    第三种是为了让交付包（zip 解开后 `tools/` 与 GLB 平级）能直接跑。
    """
    argv = sys.argv
    if "--" in argv:
        rest = argv[argv.index("--") + 1 :]
        for candidate in rest:
            if candidate.lower().endswith(".glb") and os.path.isfile(candidate):
                return candidate

    script_dir = os.path.dirname(os.path.abspath(__file__))
    candidates = [
        os.path.join(REPO_ROOT, "docs", "resources", "starship", GLB_FILENAME),
        os.path.join(script_dir, GLB_FILENAME),
        os.path.join(os.path.dirname(script_dir), GLB_FILENAME),
        os.path.join(script_dir, "..", "docs", "resources", "starship", GLB_FILENAME),
    ]
    for candidate in candidates:
        if os.path.isfile(os.path.normpath(candidate)):
            return os.path.normpath(candidate)
    raise RuntimeError("找不到 {}；试过：{}".format(GLB_FILENAME, [os.path.normpath(c) for c in candidates]))


def import_ship(glb_path: str) -> "bpy.types.Object":
    """清空场景并导入 GLB，返回骨架对象。"""
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=glb_path)
    armatures = [obj for obj in bpy.data.objects if obj.type == "ARMATURE"]
    if not armatures:
        raise RuntimeError("GLB 里没有骨架对象：{}".format(glb_path))
    return armatures[0]


def assign_action(armature: "bpy.types.Object", action_name: str) -> None:
    """把指定 Action 直接挂到骨架上。

    glTF 导入器会把每段动画建成 Action（也可能另外挂 NLA 轨道）。
    这里直接指定 Action 比拨 NLA 更好控：帧号就是动作内帧号，不受条带起点影响。
    """
    action = bpy.data.actions.get(action_name)
    if action is None:
        raise RuntimeError("找不到动作 {}；现有：{}".format(action_name, [a.name for a in bpy.data.actions]))
    if armature.animation_data is None:
        armature.animation_data_create()
    armature.animation_data.action = action
    # Blender 4.4+ 的 slotted action：不指定 slot 时空手道（姿态不生效）
    if action.slots:
        armature.animation_data.action_slot = action.slots[0]


def setup_render() -> "bpy.types.Scene":
    """配 EEVEE + 世界背景，够看材质又不至于渲一分钟。"""
    scene = bpy.context.scene
    scene.render.resolution_x = RENDER_WIDTH
    scene.render.resolution_y = RENDER_HEIGHT
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = False

    for engine in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            scene.render.engine = engine
            break
        except TypeError:
            continue
    scene.eevee.taa_render_samples = 32

    world = bpy.data.worlds.new("FinalPoseWorld")
    world.use_nodes = True
    background = world.node_tree.nodes["Background"]
    background.inputs[0].default_value = (BACKGROUND_GREY, BACKGROUND_GREY * 1.1, BACKGROUND_GREY * 1.25, 1.0)
    background.inputs[1].default_value = 1.0
    scene.world = world
    return scene


def add_sun(name: str, direction_to_light: Vector, energy: float) -> None:
    """加一盏平行光；direction_to_light 是「从物体指向光源」的世界方向。"""
    light_data = bpy.data.lights.new(name, type="SUN")
    light_data.energy = energy
    light_data.angle = 0.3
    light_object = bpy.data.objects.new(name, light_data)
    bpy.context.scene.collection.objects.link(light_object)
    light_object.rotation_mode = "QUATERNION"
    light_object.rotation_quaternion = direction_to_light.to_track_quat("Z", "Y")


def ship_bounds() -> tuple:
    """全部网格的包围盒：返回 (中心, 最长边)。相机距离据此算，不硬编码机长。"""
    corners = []
    for obj in bpy.data.objects:
        if obj.type != "MESH":
            continue
        corners.extend(obj.matrix_world @ Vector(corner) for corner in obj.bound_box)
    if not corners:
        raise RuntimeError("场景里没有网格")
    min_corner = Vector((min(c.x for c in corners), min(c.y for c in corners), min(c.z for c in corners)))
    max_corner = Vector((max(c.x for c in corners), max(c.y for c in corners), max(c.z for c in corners)))
    return (min_corner + max_corner) / 2, max(max_corner - min_corner)


def setup_camera(center: Vector, longest_edge: float) -> None:
    """3/4 前左上方机位：同屏能看到机头、左翼与机腹（起落架藏身处）。"""
    camera_data = bpy.data.cameras.new("FinalPoseCamera")
    camera_data.lens = 50.0
    camera = bpy.data.objects.new("FinalPoseCamera", camera_data)
    bpy.context.scene.collection.objects.link(camera)
    bpy.context.scene.camera = camera

    camera.location = center + Vector((-1.05, -1.25, 0.62)).normalized() * longest_edge * 1.45
    look_direction = (center - camera.location).normalized()
    camera.rotation_mode = "QUATERNION"
    camera.rotation_quaternion = look_direction.to_track_quat("-Z", "Y")


def read_pixels(path: str) -> np.ndarray:
    """把渲染出的 PNG 读成 (h, w, 4) float 数组（Blender 内存里的图，避免依赖 PIL）。"""
    image = bpy.data.images.load(path)
    width, height = image.size
    buffer = np.empty(width * height * 4, dtype=np.float32)
    image.pixels.foreach_get(buffer)
    bpy.data.images.remove(image)
    # Blender 的行序是从下往上，翻过来才是常见的「第一行在顶」
    return buffer.reshape((height, width, 4))[::-1]


def write_composite(path: str, panels: list) -> None:
    """把多张渲染并排拼成一张（左 = 放下，右 = 收起），四周留同宽深灰边。

    panels: [(pixels, label), ...]。label 只用于日志，画面上不叠文字 ——
    Blender 没有文字绘制 API，硬画点阵反而更容易看错。
    """
    height, width, _ = panels[0][0].shape
    total_width = width * len(panels) + COMPOSITE_GAP * (len(panels) + 1)
    total_height = height + COMPOSITE_GAP * 2
    canvas = np.zeros((total_height, total_width, 4), dtype=np.float32)
    canvas[:, :, :3] = (24 / 255, 26 / 255, 30 / 255)
    canvas[:, :, 3] = 1.0

    for index, (pixels, _label) in enumerate(panels):
        left = COMPOSITE_GAP + index * (width + COMPOSITE_GAP)
        top = COMPOSITE_GAP
        canvas[top : top + height, left : left + width] = pixels

    image = bpy.data.images.new("pose_composite", width=total_width, height=total_height, alpha=True)
    image.pixels.foreach_set(canvas[::-1].ravel())
    image.filepath_raw = path
    image.file_format = "PNG"
    image.save()
    bpy.data.images.remove(image)


def main() -> None:
    out_dir = output_dir()
    os.makedirs(out_dir, exist_ok=True)

    glb_path = resolve_glb_path()
    print("GLB_SOURCE {}".format(glb_path))
    armature = import_ship(glb_path)
    assign_action(armature, ACTION_NAME)
    scene = setup_render()

    add_sun("key", Vector((-0.4, -0.5, 0.75)), 4.0)
    add_sun("fill", Vector((0.7, -0.2, 0.2)), 1.6)
    add_sun("rim", Vector((0.1, 0.9, 0.4)), 2.2)

    center, longest_edge = ship_bounds()
    setup_camera(center, longest_edge)

    panels = []
    for frame, filename, label in POSES:
        scene.frame_set(frame)
        bpy.context.view_layer.update()
        path = os.path.join(out_dir, filename)
        scene.render.filepath = path
        bpy.ops.render.render(write_still=True)
        if not os.path.isfile(path):
            raise RuntimeError("渲染没有落盘：{}".format(path))
        panels.append((read_pixels(path), label))
        print("POSE_RENDERED {} frame={} bytes={}".format(path, frame, os.path.getsize(path)))

    composite_path = os.path.join(out_dir, "two_poses_side_by_side.png")
    write_composite(composite_path, panels)
    print("COMPOSITE_OK {} bytes={}".format(composite_path, os.path.getsize(composite_path)))


if __name__ == "__main__":
    main()
