"""启动 / 连接 Blender 的会话管理，不含任何界面代码。

为什么要把这段从 `app.py` 拆出来
--------------------------------
它同时被两处使用：
  1. GUI 的按钮回调（必须能在后台线程里跑，不能碰 tkinter 控件）；
  2. 打包后自检 `BlenderGLB.exe --selftest`（根本没有窗口）。
把「怎么起进程、怎么判断连上」留在这里，界面只管画控件和转日志。

为什么没有「重连」逻辑
----------------------
每次操作前都现 ping 一次，通就用、不通就起新的进程。
状态只剩「端口 + token」两个标量，断线重连不需要任何状态机。
"""

from __future__ import annotations

import socket
import subprocess
import sys
import time
from pathlib import Path
from typing import Any, Callable

from bridge_client import BridgeClient, BridgeError

# 启动后等桥接就绪的最长时间，单位秒。
# 依据：本机实测从进程启动到桥接可 ping 约 6–8 s（含插件扫描）；
# 30 s 覆盖冷启动与杀毒软件首扫，再长会让用户以为程序卡死。
LAUNCH_TIMEOUT_S = 30.0

# 传给 Blender 的创建标志：不弹黑框。Blender 是 GUI 程序，没有控制台也能正常跑。
_CREATE_NO_WINDOW = 0x08000000


def bridge_script_path() -> Path:
    """桥接脚本位置。打包后位于 PyInstaller 解包目录（`sys._MEIPASS`）。

    为什么不能像 `bridge_client` 那样靠 import 收集：这个脚本是被 Blender 用
    `--python <路径>` 直接读取执行的普通文件，不是被本程序 import 的模块。
    """
    bundle_dir = getattr(sys, "_MEIPASS", None)
    if bundle_dir:
        return Path(bundle_dir) / "blender_bridge.py"
    return Path(__file__).resolve().with_name("blender_bridge.py")


def free_port() -> int:
    """向系统要一个当前空闲的端口。

    竞态说明：从「放掉」到「Blender 绑上」之间理论上可能被别的进程抢走。
    概率极低，且真抢走会表现为 ping 一直失败（GUI 会明确提示重试一次），
    比加锁或预占端口简单得多。
    """
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.bind(("127.0.0.1", 0))
        return int(probe.getsockname()[1])


class BlenderSession:
    """一个 Blender 实例的遥控器。

    `port` / `token` 存在外部配置里（见 `app.AppConfig`），本类只读不改，
    这样「同一个 Blender 关掉程序后还能被下一次启动的 GUI 连上」。
    """

    def __init__(self, port: int, token: str, log: Callable[[str], None]) -> None:
        """port 与 token 必须与桥接脚本启动参数一致；log 接受一行中文文本。"""
        self._port = port
        self._token = token
        self._log = log
        # 最近一次由本会话启动的 Blender 进程。自检要用它收尾；
        # GUI 不依赖它（用户自己关窗口是常态，进程句柄只作兜底）。
        self.last_process: subprocess.Popen | None = None


    @property
    def port(self) -> int:
        """当前使用的端口，GUI 状态栏与配置文件都要读它。"""
        return self._port


    def set_port(self, port: int) -> None:
        """换端口（上次的端口被占用时用）。"""
        self._port = port


    def client(self, timeout_s: float | None = None) -> BridgeClient:
        """按当前端口 / token 新建客户端（无状态，随时可丢）。

        `timeout_s`：单次请求最长等待，缺省用 `bridge_client.DEFAULT_TIMEOUT_S`（5 s）。
        导出一批 2048² 贴图实测要几秒，那种请求要给更长的时间，否则会被当成断线。
        """
        if timeout_s is None:
            return BridgeClient(self._port, self._token)
        return BridgeClient(self._port, self._token, timeout_s=timeout_s)


    def ping(self) -> dict[str, Any] | None:
        """连得上返回 ping 结果，连不上返回 None（不抛异常，供轮询用）。"""
        try:
            return self.client().ping()
        except BridgeError:
            return None


    def launch(self, blender_exe: Path, glb: Path | None, paint: bool) -> bool:
        """启动 Blender 并等桥接就绪。返回是否连上。

        会阻塞到就绪或超时（最长 `LAUNCH_TIMEOUT_S`），调用方必须在工作线程里跑。
        """
        if not blender_exe.is_file():
            self._log(f"✗ 找不到 blender.exe：{blender_exe}")
            return False
        script = bridge_script_path()
        if not script.is_file():
            self._log(f"✗ 找不到桥接脚本：{script}")
            return False

        command = [
            str(blender_exe),
            "--python", str(script),
            "--",
            "--port", str(self._port),
            "--token", self._token,
        ]
        if glb is not None:
            command += ["--glb", str(glb)]
        if paint:
            command += ["--paint"]

        self._log(f"启动 {blender_exe.name}（端口 {self._port}）")
        try:
            self.last_process = subprocess.Popen(command, creationflags=_CREATE_NO_WINDOW)
        except OSError as error:
            self._log(f"✗ 启动失败：{error}")
            return False

        deadline = time.time() + LAUNCH_TIMEOUT_S
        while time.time() < deadline:
            if self.ping() is not None:
                self._log("✓ Blender 已就绪")
                return True
            time.sleep(0.5)
        self._log(
            f"✗ {LAUNCH_TIMEOUT_S:.0f} 秒内没连上桥接。"
            "若 Blender 窗口已弹出，可能是端口被占用或被杀毒软件拦截；关掉 Blender 重试一次。"
        )
        return False


    def ensure(self, blender_exe: Path, paint: bool) -> bool:
        """已连就用现有的；没连就起一个空场景。"""
        if self.ping() is not None:
            return True
        return self.launch(blender_exe, None, paint)
