"""Blender 桥接客户端：一次调用 = 建连 → 发一行 JSON → 读一行 JSON → 断开。

为什么不做长连接
----------------
GUI 的所有操作都是「点一下、等结果」，请求频率极低（人手速度）。
每次新建连接让状态只剩「端口 + token」两个量，断线重连不需要任何重试逻辑，
比维护长连接的读写缓冲、心跳、半开检测都便宜。

协议（与 `blender_bridge.py` 成对，改一处必须改另一处）
------------------------------------------------------
请求：`{"token": "...", "id": 1, "cmd": "ping", "params": {...}}\\n`
应答：`{"id": 1, "ok": true, "result": {...}}\\n`
      `{"id": 1, "ok": false, "error": "TypeError: ..."}\\n`
"""

from __future__ import annotations

import json
import socket
from typing import Any

# 单次请求的最长等待，单位秒。
# 依据：导入 1 MB 级 GLB 实测 < 0.1 s；导出同样在亚秒级。5 s 足够覆盖冷启动与
# 杀毒软件扫描，又不会让界面在 Blender 崩掉时长时间假死。
DEFAULT_TIMEOUT_S = 5.0


class BridgeError(RuntimeError):
    """桥接不可用（连不上 / 超时 / Blender 侧报错）。调用方据此决定是否提示启动 Blender。"""


class BridgeClient:
    """与 `blender_bridge.py` 通信的最小客户端。"""

    def __init__(self, port: int, token: str, timeout_s: float = DEFAULT_TIMEOUT_S) -> None:
        """port 与 token 必须和启动 Blender 时传给桥接脚本的一致。"""
        self._port = port
        self._token = token
        self._timeout_s = timeout_s
        self._next_id = 1


    def call(self, command: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
        """执行一条命令，返回 `result`；失败抛 `BridgeError`。"""
        request_id = self._next_id
        self._next_id += 1
        payload = {
            "token": self._token,
            "id": request_id,
            "cmd": command,
            "params": params or {},
        }

        try:
            with socket.create_connection(("127.0.0.1", self._port), timeout=self._timeout_s) as sock:
                sock.settimeout(self._timeout_s)
                sock.sendall((json.dumps(payload, ensure_ascii=False) + "\n").encode("utf-8"))
                raw = self._read_line(sock)
        except (OSError, TimeoutError) as error:
            raise BridgeError(f"连不上 Blender 桥接（127.0.0.1:{self._port}）：{error}") from error

        try:
            response = json.loads(raw)
        except json.JSONDecodeError as error:
            raise BridgeError(f"Blender 回包不是合法 JSON：{raw[:200]!r}") from error

        if not response.get("ok"):
            raise BridgeError(str(response.get("error") or "Blender 侧未给出原因"))
        return dict(response.get("result") or {})


    def _read_line(self, sock: socket.socket) -> str:
        """读到换行为止；超过 1 MiB 仍未结束就判定对端不是我们的桥接。"""
        buffer = bytearray()
        while b"\n" not in buffer:
            chunk = sock.recv(65536)
            if not chunk:
                raise BridgeError("Blender 提前关闭了连接")
            buffer.extend(chunk)
            if len(buffer) > 1 << 20:
                raise BridgeError("回包超过 1 MiB，疑似连到了别的服务")
        line, _, _ = buffer.partition(b"\n")
        return line.decode("utf-8", errors="replace")


    def ping(self) -> dict[str, Any]:
        """探活。连得上说明 Blender 正在跑且桥接正常。"""
        return self.call("ping")
