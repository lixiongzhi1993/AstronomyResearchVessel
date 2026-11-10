"""MCP 探针：只读，报出 Blender 版本、可用渲染引擎与飞船包围盒。

为什么不直接写死参数：
`bpy.context.scene.render.engine` 的枚举名在 4.2 之后改过一次（EEVEE → EEVEE Next），
Blender 5.4 是 Alpha，硬编码枚举名会在换版本时炸掉；先把实际枚举读出来再选。

返回：
    result = {
        "blender": 版本字符串,
        "engines": 可用渲染引擎标识列表,
        "objects": [{name, type, verts, dims_m, location}]  # dims 单位：米
    }
"""

import bpy

scene = bpy.context.scene
engines = [item.identifier for item in scene.render.bl_rna.properties["engine"].enum_items]

objects = []
for obj in scene.objects:
    entry = {
        "name": obj.name,
        "type": obj.type,
        "location": [round(v, 4) for v in obj.location],
    }
    if obj.type == "MESH":
        entry["verts"] = len(obj.data.vertices)
        entry["polys"] = len(obj.data.polygons)
        # dimensions 是「世界轴向上的尺寸」，不含父级缩放；单位：米
        entry["dims_m"] = [round(v, 4) for v in obj.dimensions]
        entry["materials"] = [m.name for m in obj.data.materials if m]
        entry["uv_layers"] = [layer.name for layer in obj.data.uv_layers]
    objects.append(entry)

result = {
    "blender": bpy.app.version_string,
    "engines": engines,
    "objects": objects,
}
