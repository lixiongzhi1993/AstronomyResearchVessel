"""桥接自检：真启动一个 Blender，跑完 ping / import / save / export / 贴图 这几条命令。

为什么不做纯 JVM 式单测
----------------------
桥接脚本跑在 Blender 自己的 Python 里，依赖 `bpy` 与 Blender 的事件循环；
桩掉 `bpy` 只能验证协议拼装，验证不了「算子在这个版本能不能调」——
而历史踩坑（`studio_light` 改名、`screenshot` 少参数、引擎枚举改名）全都栽在这上面。
所以这里用真进程、真算子、真文件做验证。

用法（不要用 --background：后台模式不跑 timer，桥接收不到请求）：
    python tools/blender-glb/selftest.py [--blender <blender.exe>] [--glb <模型.glb>]

最后一次实测会验两件容易静默出错的事：
    * `export_images` 能不能把材质贴图存成 PNG（「仅贴图」导出的前置）
    * `paint_mode` 的画布是不是**底色图**，而不是材质里的第一张图
      （多贴图模型会指到金属度图上，见 docs/bugs/BUG-0046）

退出码：
    0  全部通过
    1  任一步失败
"""

from __future__ import annotations

import argparse
import socket
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path

# 允许直接 `python tools/blender-glb/selftest.py`：把本目录加入 sys.path 才能 import
sys.path.insert(0, str(Path(__file__).resolve().parent))

from bridge_client import BridgeClient, BridgeError  # noqa: E402

DEFAULT_BLENDER = r"E:\blender-5.4.0-release\blender.exe"
DEFAULT_GLB = r"E:\SpaceTraveler\app\src\main\assets\starship\hull_v1.glb"

# 冷启动到桥接就绪的最长等待，单位秒；实测本机 6–8 s，留足余量给杀软扫描
READY_TIMEOUT_S = 60.0


def _free_port() -> int:
    """取一个空闲端口（与 app.py 同策略：绑 0 再看系统给了什么）。"""
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.bind(("127.0.0.1", 0))
        return int(probe.getsockname()[1])


def _wait_ready(client: BridgeClient, timeout_s: float) -> dict:
    """轮询 ping 直到成功；超时抛 `BridgeError`。"""
    deadline = time.time() + timeout_s
    last_error = ""
    while time.time() < deadline:
        try:
            return client.ping()
        except BridgeError as error:
            last_error = str(error)
            time.sleep(0.5)
    raise BridgeError(f"{timeout_s:.0f} 秒内桥接未就绪：{last_error}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Blender 桥接自检")
    parser.add_argument("--blender", default=DEFAULT_BLENDER)
    parser.add_argument("--glb", default=DEFAULT_GLB)
    args = parser.parse_args()

    blender = Path(args.blender)
    model = Path(args.glb)
    bridge = Path(__file__).resolve().with_name("blender_bridge.py")
    for required in (blender, model, bridge):
        if not required.is_file():
            print(f"[FAIL] 缺少文件：{required}")
            return 1

    port = _free_port()
    token = uuid.uuid4().hex
    out_dir = Path(tempfile.mkdtemp(prefix="blender-glb-selftest-"))

    # 不传 --glb：先测空场景，再测「运行中导入」，覆盖两条真实路径
    command = [
        str(blender),
        "--python", str(bridge),
        "--",
        "--port", str(port),
        "--token", token,
    ]
    print(f"[..] 启动 {blender.name}，端口 {port}")
    process = subprocess.Popen(command)
    client = BridgeClient(port, token, timeout_s=30.0)
    try:
        info = _wait_ready(client, READY_TIMEOUT_S)
        print(f"[1] ping OK  blender={info.get('blender')} objects={info.get('objects')}")

        imported = client.call("import_glb", {"path": str(model)})
        print(f"[2] import OK  objects={imported.get('objects')} vertices={imported.get('vertices')}")
        if not imported.get("objects"):
            print("[FAIL] 导入后没有网格")
            return 1

        # 清过默认场景的话，导入后场景里应当只剩飞船自己（默认的 Cube/Camera/Light 都没了）
        after = client.ping()
        if int(after.get("objects") or 0) != 1:
            print(f"[FAIL] 场景对象数应为 1（只有飞船），实际 {after.get('objects')}")
            return 1
        print(f"[2b] 默认场景已清空 OK  objects={after.get('objects')}")

        blend_path = out_dir / "selftest.blend"
        saved = client.call("save_blend", {"path": str(blend_path)})
        print(f"[3] save_blend OK  {saved.get('path')} bytes={saved.get('bytes')}")

        glb_path = out_dir / "selftest.glb"
        exported = client.call("export_glb", {"path": str(glb_path)})
        print(f"[4] export_glb OK  {exported.get('path')} bytes={exported.get('bytes')}")

        # GLB 头四字节是 b"glTF"；只验这个，内容正确性由 validate_glb.py 负责
        magic = glb_path.read_bytes()[:4]
        if magic != b"glTF":
            print(f"[FAIL] 导出的文件魔数不对：{magic!r}")
            return 1
        print("[5] 导出文件魔数 OK")

        # 错误路径：token 不对必须被拒，否则等于没有校验
        try:
            BridgeClient(port, "wrong-token").ping()
        except BridgeError as error:
            print(f"[6] 错误 token 被拒 OK（{str(error)[:60]}）")
        else:
            print("[FAIL] 错误 token 竟然通过了")
            return 1

        # 「仅贴图」导出的前置：Blender 侧能不能把材质贴图存成 PNG
        images = client.call("export_images", {"dir": str(out_dir / "images")}).get("images") or []
        base_color = [img for img in images if "base_color" in (img.get("roles") or [])]
        print(f"[7] export_images OK  {len(images)} 张，其中底色 {len(base_color)} 张")
        if not images:
            print("[FAIL] 一张贴图都没导出（模型没贴图？换一个带贴图的 --glb 再跑）")
            return 1
        if not base_color:
            print("[FAIL] 没有任何贴图被识别成底色 baseColor：角色判定坏了")
            return 1

        # 画布必须指到底色图；指到 MR 图上会「画了等于没画」（BUG-0046）
        painted = str(client.call("paint_mode").get("message", ""))
        expected = str(base_color[0]["name"])
        if expected not in painted:
            print(f"[FAIL] 绘制画布没指到底色图：{painted}")
            return 1
        print(f"[8] paint_mode OK  画布={expected}")

        print(f"\n全部通过。产物目录：{out_dir}")
        return 0
    finally:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()


if __name__ == "__main__":
    sys.exit(main())
