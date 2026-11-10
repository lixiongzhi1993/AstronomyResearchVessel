"""把 GLB 导入 Blender 并直接进入「贴图绘制」状态。

为什么要有这个脚本：GLB 不能用 `File > Open`（Ctrl+O 只认 .blend），必须走
`File > Import > glTF 2.0`。导入后还要手工做五六步（删默认立方体、选中船体、
设活动贴图、切到 Texture Paint、把视口改成材质预览）才能开始画 —— 这里一次做完，
避免每次都靠记坐标点菜单。

用法（GUI 模式，必须带 --python，脚本自己读参数）：
    "E:\\blender-5.4.0-release\\blender.exe" --python tools/tripo3d/blender_paint_setup.py -- <模型.glb>

只导入 + 摆好视角，不进绘制模式：
    ... -- <模型.glb> --no-paint
"""

from __future__ import annotations

import sys
from pathlib import Path

import bpy


def parse_args() -> tuple[Path, bool, Path | None, bool]:
    """解析 `--` 之后的参数。

    支持：`<模型.glb>` `--no-paint` `--snapshot <png>` `--quit`
    - `--no-paint`：只导入 + 摆好视角，不进绘制模式
    - `--snapshot <png>`：布局完成后截一张窗口图（自动化取证用）
    - `--quit`：截图后退出（与 `--snapshot` 搭配，做「无人值守验证」）
    """
    argv = sys.argv[sys.argv.index("--") + 1 :] if "--" in sys.argv else []
    paint = "--no-paint" not in argv
    snapshot = None
    if "--snapshot" in argv:
        index = argv.index("--snapshot")
        if index + 1 < len(argv):
            snapshot = Path(argv[index + 1]).resolve()
    # 取值参数本身不是模型路径，别把它当成模型
    skip = {argv[argv.index("--snapshot") + 1]} if "--snapshot" in argv and snapshot else set()
    paths = [a for a in argv if not a.startswith("--") and a not in skip]
    if not paths:
        raise SystemExit(
            "用法：blender_paint_setup.py -- <模型.glb> [--no-paint] [--snapshot <png>] [--quit]"
        )
    return Path(paths[0]).resolve(), paint, snapshot, "--quit" in argv


def remove_default_objects() -> None:
    """删掉启动场景里的立方体 / 灯 / 相机。

    不删的话立方体正好压在船的位置上，选中、刷贴图都会同时命中两个物体。
    只删这三类默认物体，不碰别的（避免误删用户已有的文件内容）。
    """
    for obj in list(bpy.data.objects):
        if obj.name.split(".")[0] in {"Cube", "Light", "Camera"}:
            bpy.data.objects.remove(obj, do_unlink=True)


def import_model(path: Path) -> list[bpy.types.Object]:
    """导入 GLB，返回其中的 MESH 对象列表。"""
    bpy.ops.import_scene.gltf(filepath=str(path))
    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if not meshes:
        raise SystemExit(f"{path.name} 里没有网格")
    return meshes


def frame_view(objs: list[bpy.types.Object]) -> None:
    """把所有视口对准模型。

    `view_selected` 依赖「有选中物体」：没有任何选中时它会原地不动，视口停在启动文件的
    默认取景距离（实测 18.4 m 看 1 m 的船 ≈ 占画面 5%，几乎看不见）。
    所以这里先全选、取景，再由 `setup_paint` 把选中改回船体本身。
    """
    # 后台模式没有 screen/area，视图相关操作全部跳过（`--background` 下调试用）
    if bpy.context.screen is None:
        return
    bpy.ops.object.select_all(action="SELECT")
    for area in bpy.context.screen.areas:
        if area.type != "VIEW_3D":
            continue
        for space in area.spaces:
            if space.type != "VIEW_3D":
                continue
            # 材质预览：要看贴图必须用这个，Solid 模式只会显示单色
            space.shading.type = "MATERIAL"
            space.shading.use_scene_lights = False
            space.shading.use_scene_world = False
            # 演播室灯光名在 5.4 改成了 .exr（旧的 "paint.sl" 会抛 enum 错误）
            space.shading.studio_light = "studio.exr"
            space.shading.studiolight_rotate_z = -0.6
            space.clip_start = 0.001
            space.clip_end = 100.0
        region = next((r for r in area.regions if r.type == "WINDOW"), None)
        if region:
            override = {"area": area, "region": region}
            with bpy.context.temp_override(**override):
                bpy.ops.view3d.view_selected(use_all_regions=False)


def setup_paint(objs: list[bpy.types.Object]) -> None:
    """选中船体、设好活动贴图、切到贴图绘制模式。"""
    obj = max(objs, key=lambda o: len(o.data.vertices))
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj

    material = obj.data.materials[0] if obj.data.materials else None
    image = None
    # 5.4 起材质恒为节点式，`use_nodes` 已弃用（会在 Blender 6.0 移除）
    if material and material.node_tree:
        for node in material.node_tree.nodes:
            if node.type == "TEX_IMAGE" and node.image:
                image = node.image
                break

    if image is None:
        print("[warn] 材质里没有找到贴图节点，跳过绘制模式设置")
        return

    # 关键一步：Texture Paint 的画布必须是这张图，否则画笔会新建一张空白图，
    # 画完导出时才发现之前所有笔触都没落在 albedo 上。
    bpy.context.scene.tool_settings.image_paint.canvas = image
    bpy.context.scene.tool_settings.image_paint.mode = "MATERIAL"

    bpy.ops.object.mode_set(mode="TEXTURE_PAINT")

    packed = "（已打包在 GLB 内）" if image.packed_file else f"外部文件 {image.filepath}"
    print(f"[ok] 活动物体 {obj.name}，贴图 {image.name} {tuple(image.size)} {packed}")
    print("[提示] 画完用 Image > Save As 存成 PNG，再用 tools/tripo3d/replace_texture.py 装回 GLB")
    print("[警告] 不要用 File > Export > glTF 导出：会重排顶点、重算法线，几何就不是原来那份了")


def schedule_snapshot(path: Path, quit_after: bool) -> None:
    """布局完成后再截图。

    为什么必须延后：`bpy.ops.screen.screenshot` 抓的是屏幕上**已经画出来的**像素，
    脚本刚执行完时窗口还没重绘，直接抓只会得到一张空白图。
    用 timer 延到 1.5 秒后，等视口完成首帧渲染再抓。
    """

    def capture() -> None:
        try:
            # 5.4 起 `full` 参数已移除（传了会报 unrecognized），只按文件路径抓
            bpy.ops.screen.screenshot(filepath=str(path))
            print(f"[ok] 窗口截图 -> {path}")
        except Exception as error:  # noqa: BLE001  只是取证，失败不该中断交互
            print(f"[warn] 截图失败：{error}")
        if quit_after:
            bpy.ops.wm.quit_blender()

    bpy.app.timers.register(capture, first_interval=1.5)


def main() -> None:
    path, paint, snapshot, quit_after = parse_args()
    if not path.exists():
        raise SystemExit(f"找不到文件：{path}")
    remove_default_objects()
    meshes = import_model(path)
    total = sum(len(o.data.vertices) for o in meshes)
    print(f"[ok] 导入 {path.name}：{len(meshes)} 个网格，{total} 个顶点")
    frame_view(meshes)
    if paint:
        setup_paint(meshes)
    if snapshot:
        schedule_snapshot(snapshot, quit_after)


if __name__ == "__main__":
    main()
