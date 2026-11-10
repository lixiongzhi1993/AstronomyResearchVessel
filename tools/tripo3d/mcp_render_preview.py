"""MCP 渲染探针：给飞船补一台相机与三点光，渲染一张 EEVEE 预览图到磁盘。

为什么要自己建相机与灯：
启动脚本删掉了默认场景（避免 Cube/Camera/Light 与飞船叠在一起），
所以当前场景里没有相机也没有灯，直接 render 会因为「无相机」失败。

为什么用 `BLENDER_EEVEE` 而不是 `BLENDER_EEVEE_NEXT`：
Blender 5.4 Alpha 的引擎枚举实测只有 `BLENDER_EEVEE`（见 mcp_probe.py 输出），
写 `_NEXT` 会抛 enum not found。

返回：
    result = {"camera": 相机名, "engine": 引擎标识, "output": 输出路径, "samples": 采样数}
"""

import bpy
from mathutils import Vector

OUTPUT_PATH = r"E:\SpaceTraveler\tools\tripo3d\out\mcp-preview.png"

# 飞船世界尺寸约 1.0 × 0.81 × 0.35 m（mcp_probe.py 实测），相机按这个量级摆
CAMERA_DISTANCE_M = 1.9
CAMERA_HEIGHT_M = 0.55

scene = bpy.context.scene
ship = next((obj for obj in scene.objects if obj.type == "MESH"), None)
if ship is None:
    raise RuntimeError("场景里没有网格对象，先跑 blender_mcp_import.py")

# --- 相机：从右前上方看，用 Track To 约束保证始终对住飞船 ---
camera_data = bpy.data.cameras.new("MCP_Camera")
camera = bpy.data.objects.new("MCP_Camera", camera_data)
scene.collection.objects.link(camera)
camera.location = Vector((CAMERA_DISTANCE_M * 0.75, -CAMERA_DISTANCE_M * 0.75, CAMERA_HEIGHT_M))
camera_data.lens = 55
track = camera.constraints.new(type="TRACK_TO")
track.target = ship
track.track_axis = "TRACK_NEGATIVE_Z"
track.up_axis = "UP_Y"
scene.camera = camera

# --- 灯光：主光 + 补光 + 轮廓光，避免单灯下一侧全黑看不出轮廓 ---
def add_area(name: str, location: tuple[float, float, float], energy_w: float, size_m: float) -> None:
    """加一盏面光。

    参数：
        energy_w  功率，单位瓦；1 m 量级物体的可用区间实测在 30–120 W。
        size_m    发光面边长，单位米；越大阴影越软。
    """
    data = bpy.data.lights.new(name, type="AREA")
    data.energy = energy_w
    data.size = size_m
    obj = bpy.data.objects.new(name, data)
    obj.location = location
    scene.collection.objects.link(obj)


add_area("MCP_Key", (1.2, -1.0, 1.4), 90.0, 1.2)
add_area("MCP_Fill", (-1.4, -0.6, 0.6), 35.0, 1.5)
add_area("MCP_Rim", (-0.4, 1.4, 0.9), 55.0, 1.0)

# --- 渲染设置 ---
scene.render.engine = "BLENDER_EEVEE"
scene.render.resolution_x = 1280
scene.render.resolution_y = 720
scene.render.resolution_percentage = 100
scene.render.image_settings.file_format = "PNG"
scene.render.filepath = OUTPUT_PATH
scene.eevee.taa_render_samples = 32

# 世界背景给一个中灰，金属反射才有东西可反射
world = scene.world or bpy.data.worlds.new("MCP_World")
scene.world = world
world.use_nodes = True
background = world.node_tree.nodes.get("Background")
if background:
    background.inputs["Color"].default_value = (0.18, 0.19, 0.21, 1.0)
    background.inputs["Strength"].default_value = 1.0

bpy.ops.render.render(write_still=True)

result = {
    "camera": camera.name,
    "engine": scene.render.engine,
    "output": OUTPUT_PATH,
    "samples": scene.eevee.taa_render_samples,
}
