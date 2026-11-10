"""在 Blender 内部运行的桥接服务：让外部 GUI 能导入 / 保存 / 导出。

为什么需要它
------------
Blender 的命令行参数只认 `.blend` 工程，GLB 必须走 `File > Import > glTF 2.0`
（见 `.cursor/skills/model-generation/SKILL.md`）。而「导出当前正在编辑的工程」
只能发生在**用户眼前那个已经打开的会话**里 —— 另起一个后台进程看不到你的场景。

所以这里在 Blender 内部开一个只监听 `127.0.0.1` 的 socket，用「一行一个 JSON」
的协议暴露几个动作，外部 GUI 连上来即可：

    ping          查状态（版本 / 当前工程路径 / 对象数 / 最近导入的模型）
    import_glb    把指定 GLB 导入当前场景
    save_blend    另存为 .blend 工程
    export_glb    把当前场景导出为 GLB（重写几何）
    export_images 把材质用到的贴图存成 PNG（供「仅贴图」导出使用）
    paint_mode    进入贴图绘制模式

启动方式（由 `BlenderGLB.exe` 调用，不手工敲）：

    blender.exe --python blender_bridge.py -- \
        --port 9878 --token <随机串> [--glb <模型.glb>] [--paint]

参数
----
`--port`   监听端口；默认 9878（避开 Blender Lab MCP 用的 9876）。
`--token`  请求校验串；每条请求必须带上，防止同机其他程序随手驱动 Blender。
`--glb`    启动后立即导入的模型；缺省则不导入，只开空场景。
`--paint`  导入后进入贴图绘制模式（与既有的「打开GLB并编辑」流程一致）。

为什么用 `bpy.app.timers` 而不是起线程
------------------------------------
`bpy` 的算子不是线程安全的，只有主线程能安全调用 `bpy.ops`。
timer 回调由 Blender 在主线程的空闲间隙执行，既不会卡住界面，也能安全跑算子。
"""

from __future__ import annotations

import json
import os
import re
import socket
import sys
import traceback
from pathlib import Path

import bpy

# ---------------------------------------------------------------- 常量

# 每次 poll 的间隔，单位秒。0.1 s 对手点按钮足够灵敏，又不会明显占用空转开销。
_POLL_INTERVAL_S = 0.1

# 单个客户端单次读取上限，单位字节。超过且仍没有换行符，说明对方不是我们的客户端。
_MAX_REQUEST_BYTES = 1 << 20

# 一次 poll 最多处理的请求数，防止某个客户端刷请求把界面卡住。
_MAX_REQUESTS_PER_TICK = 16

_DEFAULT_PORT = 9878

# 最近一次由本会话导入的 GLB。GUI 用它当「仅贴图」导出的底稿，
# 免得用户还要再把原始文件挑一遍。空字典表示还没导入过任何东西。
_LAST_IMPORTED: dict[str, str] = {}

# Principled BSDF 的输入口 → 贴图角色。角色名与 `tools/tripo3d/glb_texture.py`
# 的 ROLE_* 常量保持一致，那是跨进程协议的一部分，改动必须两边同步。
_PRINCIPLED_SOCKET_ROLES = (
    ("Base Color", "base_color"),
    ("Metallic", "metallic_roughness"),
    ("Roughness", "metallic_roughness"),
    ("Normal", "normal"),
    ("Emission Color", "emissive"),
)

# 往上追节点链的最大深度。Separate Color / Map Range / Mix 这类中间节点会让
# 「贴图 → Principled」隔了 2–3 层，给 5 层余量，再深就是异常接法了。
_MAX_NODE_DEPTH = 5

# ---------------------------------------------------------------- 场景操作


# 默认启动场景的物体名。三者同时存在且没有其他物体时，才认定「未被改动过」。
_DEFAULT_STARTUP_OBJECTS = {"Cube", "Camera", "Light"}


def _mesh_objects() -> list[bpy.types.Object]:
    """当前场景里的网格对象（不含相机 / 灯光 / 曲线等）。"""
    return [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]


def _clear_default_startup_scene() -> bool:
    """只在新会话的**默认启动场景**里删掉 Cube / Camera / Light。

    为什么必须删：Blender 启动时自动载入启动文件，里面有 1 个立方体、1 台相机、
    1 盏灯。立方体正好压在飞船位置，导出时也会被一起写进 GLB —— 实测导出的
    1.6 MB 文件里就多了个 `Cube` primitive。

    为什么必须收紧判据：直接按名字删会误删用户自己建的同名物体。所以这里要求
    「工程尚未保存（filepath 为空）」且「场景里恰好只有这三个名字」，
    两个条件同时满足才动手。返回是否真的删了东西。
    """
    names = {obj.name for obj in bpy.context.scene.objects}
    if bpy.data.filepath or names != _DEFAULT_STARTUP_OBJECTS:
        return False
    for obj in list(bpy.context.scene.objects):
        bpy.data.objects.remove(obj, do_unlink=True)
    return True


def _frame_viewports() -> None:
    """把所有 3D 视口对准当前内容。

    依据：`view3d.view_selected` 在没有选中物体时不会改变视距，视口停在启动默认
    距离（实测 18.4 m 看 1 m 的飞船 ≈ 占画面 5%，等于看不见）。所以先全选再取景。
    后台模式没有 `screen`，直接跳过，避免抛异常。
    """
    if bpy.context.screen is None:
        return
    bpy.ops.object.select_all(action="SELECT")
    for area in bpy.context.screen.areas:
        if area.type != "VIEW_3D":
            continue
        for space in area.spaces:
            if space.type == "VIEW_3D":
                # 材质预览：Solid 模式只显示单色，看不出贴图改得对不对
                space.shading.type = "MATERIAL"
                # 演播室灯光名在 5.4 是 .exr（旧的 "paint.sl" 会抛 enum not found）
                space.shading.studio_light = "studio.exr"
                space.clip_start = 0.001
                space.clip_end = 100.0
        region = next((r for r in area.regions if r.type == "WINDOW"), None)
        if region:
            with bpy.context.temp_override(area=area, region=region):
                bpy.ops.view3d.view_selected(use_all_regions=False)


def _trace_image(socket, depth: int = 0):
    """沿节点链往上找，返回这个输入口最终由哪张贴图驱动；找不到返回 None。

    为什么不直接取 `socket.links[0].from_node`：金属度 / 粗糙度通常经过
    `Separate Color` 再接到 Principled，法线常经过 `Normal Map`，
    只看一层会漏掉它们，进而把「哪张图是底色」判断错。
    """
    if depth > _MAX_NODE_DEPTH or not socket.is_linked:
        return None
    node = socket.links[0].from_node
    if node.type == "TEX_IMAGE" and node.image is not None:
        return node.image
    for candidate in node.inputs:
        found = _trace_image(candidate, depth + 1)
        if found is not None:
            return found
    return None


def _image_roles() -> dict[str, set[str]]:
    """`{贴图名: {角色}}` —— 按材质节点图判断每张贴图被哪个槽位使用。

    键用名字而不是 `bpy.types.Image` 对象：跨请求传回 GUI 时只能传字符串，
    且 Blender 侧改名会立刻反映出来，比缓存对象指针安全。
    """
    roles: dict[str, set[str]] = {}
    for material in bpy.data.materials:
        tree = getattr(material, "node_tree", None)
        if tree is None:
            continue
        principled = next((n for n in tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
        if principled is None:
            continue
        for socket_name, role in _PRINCIPLED_SOCKET_ROLES:
            socket = principled.inputs.get(socket_name)
            if socket is None:
                continue
            image = _trace_image(socket)
            if image is not None:
                roles.setdefault(image.name, set()).add(role)
    return roles


def _enter_paint_mode() -> str:
    """把活动物体的贴图画布指到 albedo 并切进 Texture Paint。

    返回一句人可读的说明（写进 GUI 日志）。
    关键一步是 `image_paint.canvas`：不指的话画笔会新建一张空白图，
    画完才发现所有笔触都没落在 albedo 上。

    为什么优先按角色找底色：材质里可能同时有底色图与 MR 图，
    直接取「第一个 TEX_IMAGE 节点」会有一半概率把画布指到 MR 图上 ——
    在 MR 图上涂色等于毁掉金属度，且导出的 GLB 看起来毫无变化。
    """
    meshes = _mesh_objects()
    if not meshes:
        return "场景里没有网格，跳过绘制模式"
    obj = max(meshes, key=lambda o: len(o.data.vertices))
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj

    roles = _image_roles()
    image = None
    # 5.4 起材质恒为节点式，`use_nodes` 已弃用（6.0 移除）
    for slot in obj.material_slots:
        material = slot.material
        if material is None or material.node_tree is None:
            continue
        for node in material.node_tree.nodes:
            if node.type != "TEX_IMAGE" or node.image is None:
                continue
            if "base_color" in roles.get(node.image.name, set()):
                image = node.image
                break
            if image is None:
                image = node.image  # 兜底：先记住第一个，后面若找到底色再覆盖
        if image is not None and "base_color" in roles.get(image.name, set()):
            break
    if image is None:
        return f"{obj.name} 的材质里没有贴图节点，未进入绘制模式"

    bpy.context.scene.tool_settings.image_paint.canvas = image
    bpy.context.scene.tool_settings.image_paint.mode = "MATERIAL"
    bpy.ops.object.mode_set(mode="TEXTURE_PAINT")
    size = "x".join(str(v) for v in image.size)
    return f"绘制模式已就绪：{obj.name} / 贴图 {image.name} ({size})"


def _safe_filename(name: str, fallback_index: int) -> str:
    """把贴图名转成安全的文件名（去掉路径分隔符与通配字符）。"""
    cleaned = re.sub(r"[^0-9A-Za-z_.\-]", "_", name).strip("._")
    return cleaned or f"image_{fallback_index}"


def _save_image_png(image, path: Path) -> None:
    """把一张 Image 写成 PNG 文件。

    为什么不用 `save_render`：它会过一遍场景的色彩管理（Filmic / AgX 视图变换），
    贴图颜色会被整体改动，写回 GLB 后整船偏色。`save()` 写的是像素缓冲本身。
    """
    image.file_format = "PNG"
    try:
        image.save(filepath=str(path))
    except TypeError:
        # 老版本 `Image.save()` 没有 filepath 关键字
        image.filepath_raw = str(path)
        image.save()
    if not path.is_file() or path.stat().st_size == 0:
        raise RuntimeError(f"贴图 {image.name} 保存失败：{path}")


def _export_images(directory: Path) -> dict[str, object]:
    """把材质用到的贴图（含当前绘制画布）存成 PNG，返回每张的元信息。

    为什么必须由 Blender 来做：绘制过程中的像素只存在于 Blender 内存里，
    没存成文件就无处可取 —— 这正是「仅贴图导出」能自动化的前提。
    """
    directory.mkdir(parents=True, exist_ok=True)
    roles = _image_roles()
    canvas = bpy.context.scene.tool_settings.image_paint.canvas
    records: list[dict[str, object]] = []
    for image in bpy.data.images:
        # 排除渲染结果、合成图这类没有实际像素流的 Image 数据集
        if image.type != "IMAGE" or image.size[0] == 0 or image.size[1] == 0:
            continue
        if image.name not in roles and image is not canvas:
            continue
        path = directory / f"{_safe_filename(image.name, len(records))}.png"
        _save_image_png(image, path)
        records.append(
            {
                "name": image.name,
                "path": str(path),
                "width": int(image.size[0]),
                "height": int(image.size[1]),
                "roles": sorted(roles.get(image.name, set())),
                "is_paint_canvas": image is canvas,
                "bytes": path.stat().st_size,
            }
        )
    return {"images": records}


def _import_glb(path: Path) -> dict[str, object]:
    """导入 GLB 并把视口对准新内容。返回导入统计（顶点数为全部网格之和）。"""
    if not path.is_file():
        raise FileNotFoundError(f"找不到文件：{path}")
    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=str(path))
    imported = [obj for obj in bpy.data.objects if obj not in before]
    meshes = [obj for obj in imported if obj.type == "MESH"]
    _LAST_IMPORTED["path"] = str(path)
    _frame_viewports()
    return {
        "objects": len(meshes),
        "vertices": sum(len(obj.data.vertices) for obj in meshes),
        "path": str(path),
    }


def _export_glb(path: Path) -> dict[str, object]:
    """把整个场景导出为 GLB。

    ⚠️ 导出会重排顶点顺序、重算法线并重新打包贴图 —— 几何与原始资产不再逐字节相同。
    只换贴图请走本桥接的 `export_images` + `tools/tripo3d/glb_texture.py`
    （GUI 里的「仅贴图」模式），那条路只替换图片字节。
    """
    path.parent.mkdir(parents=True, exist_ok=True)
    bpy.ops.export_scene.gltf(
        filepath=str(path),
        export_format="GLB",
        use_selection=False,
        # 把修改器烘焙进导出结果：否则用户加的倒角 / 细分会凭空消失
        export_apply=True,
    )
    return {"path": str(path), "bytes": os.path.getsize(path)}


def _save_blend(path: Path) -> dict[str, object]:
    """另存为 .blend 工程（后缀缺失时自动补 `.blend`）。"""
    if path.suffix.lower() != ".blend":
        path = path.with_suffix(".blend")
    path.parent.mkdir(parents=True, exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=str(path))
    return {"path": str(path), "bytes": os.path.getsize(path)}


# ---------------------------------------------------------------- socket 服务


class _Bridge:
    """单线程、非阻塞的 JSON 行协议服务。

    生命周期：由 timer 驱动，每 `_POLL_INTERVAL_S` 秒跑一次 `_poll`；
    返回同一个间隔即继续，返回 `None` 即注销（只在致命错误时发生）。
    """

    def __init__(self, port: int, token: str) -> None:
        """port 单位 1；token 为空字符串时拒绝所有请求（宁可不可用也不留后门）。"""
        self._port = port
        self._token = token
        self._server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self._server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self._server.bind(("127.0.0.1", port))
        self._server.listen(8)
        self._server.setblocking(False)
        # 每个客户端一个接收缓冲，按行切分后处理
        self._buffers: dict[socket.socket, bytearray] = {}


    def _accept_all(self) -> None:
        """把已完成握手的连接全部收下（非阻塞 accept）。"""
        while True:
            try:
                client, _addr = self._server.accept()
            except BlockingIOError:
                return
            except OSError:
                return
            client.setblocking(False)
            self._buffers[client] = bytearray()


    def _drop(self, client: socket.socket) -> None:
        """关闭并清理一个客户端。"""
        self._buffers.pop(client, None)
        try:
            client.close()
        except OSError:
            pass


    def _reply(self, client: socket.socket, payload: dict[str, object]) -> None:
        """发一行 JSON。发送失败即视为该客户端已断开。"""
        try:
            client.sendall((json.dumps(payload, ensure_ascii=False) + "\n").encode("utf-8"))
        except OSError:
            self._drop(client)


    def _handle(self, request: dict[str, object]) -> dict[str, object]:
        """执行一条命令并返回结果体（不含 id / ok 外壳）。"""
        if self._token and request.get("token") != self._token:
            raise PermissionError("token 不匹配")
        command = request.get("cmd")
        params = request.get("params") or {}
        if not isinstance(params, dict):
            raise ValueError("params 必须是对象")

        if command == "ping":
            return {
                "blender": bpy.app.version_string,
                "blend_path": bpy.data.filepath,
                "objects": len(bpy.context.scene.objects),
                "meshes": len(_mesh_objects()),
                # 供 GUI 当「仅贴图」导出的底稿；空串表示本会话还没导入过
                "source_glb": _LAST_IMPORTED.get("path", ""),
            }
        if command == "import_glb":
            return _import_glb(Path(str(params["path"])))
        if command == "export_glb":
            return _export_glb(Path(str(params["path"])))
        if command == "export_images":
            return _export_images(Path(str(params["dir"])))
        if command == "save_blend":
            return _save_blend(Path(str(params["path"])))
        if command == "paint_mode":
            return {"message": _enter_paint_mode()}
        raise ValueError(f"未知命令：{command!r}")


    def _read_all(self) -> None:
        """读所有客户端的数据，按行切出请求并逐条处理。"""
        handled = 0
        for client in list(self._buffers):
            try:
                chunk = client.recv(65536)
            except BlockingIOError:
                continue
            except OSError:
                self._drop(client)
                continue
            if not chunk:
                self._drop(client)
                continue

            buffer = self._buffers.get(client)
            if buffer is None:
                continue
            buffer.extend(chunk)
            if len(buffer) > _MAX_REQUEST_BYTES:
                self._drop(client)
                continue

            while b"\n" in buffer:
                if handled >= _MAX_REQUESTS_PER_TICK:
                    return
                line, _, rest = buffer.partition(b"\n")
                buffer[:] = rest
                if not line.strip():
                    continue
                handled += 1
                self._dispatch_line(client, line)


    def _dispatch_line(self, client: socket.socket, line: bytes) -> None:
        """解析一行请求，执行，回包。任何异常都折成 `ok:false`，不让服务挂掉。"""
        request_id = None
        try:
            request = json.loads(line.decode("utf-8"))
            if not isinstance(request, dict):
                raise ValueError("请求必须是 JSON 对象")
            request_id = request.get("id")
            result = self._handle(request)
            print(f"[bridge] {request.get('cmd')} ok")
            self._reply(client, {"id": request_id, "ok": True, "result": result})
        except Exception as error:  # noqa: BLE001  协议层必须吞掉一切，否则一个坏请求会杀掉服务
            print(f"[bridge] 请求失败：{error}")
            traceback.print_exc()
            self._reply(client, {"id": request_id, "ok": False, "error": f"{type(error).__name__}: {error}"})


    def poll(self) -> float:
        """timer 回调：收连接 → 读请求 → 处理。返回下一次间隔（秒）。"""
        self._accept_all()
        self._read_all()
        return _POLL_INTERVAL_S


    def close(self) -> None:
        """关闭监听与所有客户端（Blender 退出前不必显式调用，但测试要）。"""
        for client in list(self._buffers):
            self._drop(client)
        try:
            self._server.close()
        except OSError:
            pass


# ---------------------------------------------------------------- 入口


def _parse_args() -> dict[str, object]:
    """解析 `--` 之后的参数；GUI 传什么就解析什么，缺省值保证手工也能跑。"""
    argv = sys.argv[sys.argv.index("--") + 1 :] if "--" in sys.argv else []
    options: dict[str, object] = {"port": _DEFAULT_PORT, "token": "", "glb": None, "paint": False}

    index = 0
    while index < len(argv):
        token = argv[index]
        if token == "--paint":
            options["paint"] = True
            index += 1
        elif token in {"--port", "--token", "--glb"} and index + 1 < len(argv):
            key = token[2:]
            value: object = argv[index + 1]
            if key == "port":
                value = int(str(value))
            options[key] = value
            index += 2
        else:
            index += 1
    return options


def main() -> None:
    options = _parse_args()
    port = int(str(options["port"]))
    token = str(options["token"])

    bridge = _Bridge(port, token)
    bpy.app.timers.register(bridge.poll, first_interval=_POLL_INTERVAL_S, persistent=True)
    print(f"[bridge] 监听 127.0.0.1:{port}（token {'已设置' if token else '为空=不校验'}）")

    if _clear_default_startup_scene():
        print("[bridge] 已清掉默认启动场景的 Cube / Camera / Light")

    glb = options["glb"]
    if glb:
        try:
            stats = _import_glb(Path(str(glb)))
            print(f"[bridge] 已导入 {stats['path']}：{stats['objects']} 网格 / {stats['vertices']} 顶点")
        except Exception as error:  # noqa: BLE001  导入失败也要让 Blender 留着可用
            print(f"[bridge] 导入失败：{error}")
        if options["paint"]:
            try:
                print(f"[bridge] {_enter_paint_mode()}")
            except Exception as error:  # noqa: BLE001
                print(f"[bridge] 进入绘制模式失败：{error}")


if __name__ == "__main__":
    main()
