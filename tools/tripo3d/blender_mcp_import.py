"""MCP 实验用 Blender 启动脚本：只导入 GLB 并摆好视口，不进入绘制模式。

为什么不复用 `blender_paint_setup.py`：
那个脚本会切到 Texture Paint 并绑定画布，适合「人手动涂装」；
本脚本用于「AI 通过 MCP 写 bpy 脚本改模型」的实验，需要保持对象模式，
方便脚本做选择、加修改器、定位顶点。

用法：
    blender.exe --python tools/tripo3d/blender_mcp_import.py -- <model.glb>

参数：
    argv[1]  GLB 文件绝对路径；缺省用 ship 的 hull_v1。

副作用：
    - 删掉启动场景里的 Cube / Camera / Light（否则会和飞船叠在一起）
    - 把最大网格对象选中并 view_selected，避免相机停在 18.4 m 外看不清 1 m 的模型
"""

from __future__ import annotations

import sys
from pathlib import Path

import bpy


DEFAULT_GLB = Path(r"E:\SpaceTraveler\app\src\main\assets\starship\hull_v1.glb")


def _clear_startup_objects() -> None:
    """删掉默认场景物体。

    保留 World（环境光），否则材质预览里金属/高光全黑，看不出改动效果。
    """
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)


def _import_glb(glb_path: Path) -> list[bpy.types.Object]:
    """导入 GLB 并返回新增的网格对象（可能为空，调用方需判空）。"""
    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=str(glb_path))
    return [obj for obj in bpy.data.objects if obj not in before and obj.type == "MESH"]


def _frame_viewport(meshes: list[bpy.types.Object]) -> None:
    """让视口对准模型。

    依据：`view_selected` 在「无选中物体」时不会改变视距，默认停在 18.4 m，
    1 m 量级的飞船会缩成一个点，所以必须先真正选中。
    """
    if not meshes:
        return
    bpy.ops.object.select_all(action="DESELECT")
    for obj in meshes:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = max(meshes, key=lambda o: len(o.data.vertices))
    for area in bpy.context.screen.areas:
        if area.type != "VIEW_3D":
            continue
        for space in area.spaces:
            if space.type == "VIEW_3D":
                space.shading.type = "MATERIAL"
        for region in area.regions:
            if region.type != "WINDOW":
                continue
            with bpy.context.temp_override(area=area, region=region):
                bpy.ops.view3d.view_selected()


def main() -> None:
    argv = sys.argv
    glb_path = Path(argv[argv.index("--") + 1]) if "--" in argv else DEFAULT_GLB
    if not glb_path.is_file():
        raise FileNotFoundError(f"找不到 GLB：{glb_path}")

    _clear_startup_objects()
    meshes = _import_glb(glb_path)
    _frame_viewport(meshes)

    verts = sum(len(obj.data.vertices) for obj in meshes)
    tris = sum(len(obj.data.loop_triangles) for obj in meshes)
    print(f"[mcp-import] {glb_path.name} objects={len(meshes)} verts={verts} tris={tris}")
    print("[mcp-import] MCP addon auto-start 已开启，监听 localhost:9876")


if __name__ == "__main__":
    main()
