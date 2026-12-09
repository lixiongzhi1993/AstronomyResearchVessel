"""本地 GLB 模型查看器：极简静态服务 + 生成流程的自动打开入口。

只做三件事：
1. 送出 `viewer/` 与 `vendor/` 下的静态文件（ES module 必须走 http，不能 file://）。
2. `/api/open?path=` 读取本机上任意一份 `.glb` / `.gltf`，让页面能按「文件路径」加载。
3. `/api/repo-models` 列出仓库里已有的模型，给路径输入框做自动补全。

它同时是**模型生成工具链的一环**：[`tripo.py`](../tripo3d/tripo.py) 的 `view` 子命令与
`generate` / `batch` 生成成功后，都会调用本模块的 `launch()` 打开页面看结果。

用法：
    python tools/model-viewer/serve.py                       # 起服务并自动打开浏览器
    python tools/model-viewer/serve.py --open-model <path>   # 顺带直接加载某个模型
    python tools/model-viewer/serve.py --no-open             # 只起服务
    python tools/model-viewer/serve.py --port 8777

注意：
- 只监听 127.0.0.1，不对局域网暴露。
- `/api/open` 能读本机任意路径（这正是「按路径加载」的需求），但只放行
  `.glb` / `.gltf` 后缀、且必须是普通文件；不要把本服务开到 0.0.0.0。
"""

from __future__ import annotations

import argparse
import base64
import binascii
import json
import mimetypes
import os
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import List, Optional

TOOL_DIR = Path(__file__).resolve().parent      # tools/model-viewer
REPO_ROOT = TOOL_DIR.parents[1]                 # 仓库根目录
VIEWER_DIR = TOOL_DIR / "viewer"
VENDOR_DIR = TOOL_DIR / "vendor"

# 允许加载的模型后缀；`.gltf` 只支持单文件（内嵌 base64）形式
MODEL_SUFFIXES = {".glb", ".gltf"}

# 允许由查看器写回磁盘的图片后缀（多视图导出用；只白名单位图，杜绝写成脚本或可执行文件）
IMAGE_SUFFIXES = {".png", ".jpg", ".jpeg", ".webp"}

# 自动补全用的扫描目录（相对仓库根）
# `tools/asset/out` 是程序化资产的落地目录（水晶乐器等），放进来自动补全能直接选到。
AUTOCOMPLETE_DIRS = (
    "app/src/main/assets",
    "tools/tripo3d/out",
    "tools/asset/out",
    # 候选素材（尚未进包的美术件，例如蜂鸟代理体）也放进来自动补全，
    # 否则"看一个还没接线的候选模型"只能手打绝对路径
    "tools/asset/candidates",
    "docs/resources",
    "editor-asset",
)

# 扫描时跳过的目录：构建产物与版本库内部
SKIP_DIR_NAMES = {".git", ".gradle", "build", "node_modules", "__pycache__", ".idea"}


def is_within(candidate: Path, parent: Path) -> bool:
    """判断 candidate 解析后是否落在 parent 目录内，用于阻断 `../` 越界访问静态资源。"""
    try:
        candidate.resolve().relative_to(parent.resolve())
        return True
    except ValueError:
        return False


def resolve_model_path(raw: str) -> Optional[Path]:
    """把用户输入的路径解析成真实模型文件。

    支持三种写法：
    - Windows 绝对路径（`E:\\SpaceTraveler\\app\\...\\hull_v1.glb`，带引号也认）；
    - 仓库内相对路径（`tools/tripo3d/out/starship/hull/v1.glb`）；
    - 正斜杠写法（浏览器会原样传过来）。
    解析失败或后缀不对时返回 None，由调用方回 404。
    """
    text = (raw or "").strip().strip('"').strip("'")
    if not text:
        return None

    candidate = Path(text)
    if not candidate.is_absolute():
        candidate = REPO_ROOT / text

    try:
        resolved = candidate.resolve()
    except OSError:
        return None
    if not resolved.is_file() or resolved.suffix.lower() not in MODEL_SUFFIXES:
        return None
    return resolved


def list_repo_models() -> List[str]:
    """列出仓库内已有模型的相对路径，供路径框自动补全（按修改时间倒序）。"""
    found: List[tuple] = []
    for relative_dir in AUTOCOMPLETE_DIRS:
        root = (REPO_ROOT / relative_dir).resolve()
        if not root.exists() or not is_within(root, REPO_ROOT):
            continue
        for path in root.rglob("*"):
            if not path.is_file() or path.suffix.lower() not in MODEL_SUFFIXES:
                continue
            if SKIP_DIR_NAMES & set(path.relative_to(root).parts):
                continue
            try:
                found.append((path.stat().st_mtime, path.relative_to(REPO_ROOT).as_posix()))
            except OSError:
                continue
    found.sort(reverse=True)
    return [relative for _, relative in found]


class ViewerRequestHandler(BaseHTTPRequestHandler):
    """静态资源 + 两个 JSON/二进制接口。"""

    server_version = "ModelViewer/2.0"

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        """访问日志静音，避免每次刷新刷屏。"""
        return

    # ---------------------------------------------------------------- helpers

    def _send_bytes(self, body: bytes, content_type: str, cache: bool) -> None:
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "public, max-age=86400" if cache else "no-store")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _send_error(self, status: HTTPStatus, message: str) -> None:
        body = message.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    # ----------------------------------------------------------------- routes

    def do_HEAD(self) -> None:  # noqa: N802
        self.do_GET()

    def do_GET(self) -> None:  # noqa: N802
        parsed = urllib.parse.urlparse(self.path)
        route = parsed.path
        query = urllib.parse.parse_qs(parsed.query)

        if route in ("/", "/index.html"):
            self._serve_file(VIEWER_DIR / "index.html", cache=False)
            return

        if route == "/api/repo-models":
            payload = "[" + ",".join(
                '"' + item.replace('\\', '\\\\').replace('"', '\\"') + '"'
                for item in list_repo_models()
            ) + "]"
            self._send_bytes(payload.encode("utf-8"), "application/json; charset=utf-8", False)
            return

        if route == "/api/open":
            raw = (query.get("path") or [""])[0]
            model = resolve_model_path(urllib.parse.unquote(raw))
            if model is None:
                self._send_error(HTTPStatus.NOT_FOUND, f"找不到模型文件：{raw}")
                return
            try:
                body = model.read_bytes()
            except OSError as error:
                self._send_error(HTTPStatus.INTERNAL_SERVER_ERROR, f"读取失败：{error}")
                return
            # 文件可能改名后放进 assets，与实际后缀无关；一律按二进制 glTF 传
            self._send_bytes(body, "model/gltf-binary", False)
            return

        for prefix, root_dir, cacheable in (
            ("/vendor/", VENDOR_DIR, True),
            ("/viewer/", VIEWER_DIR, False),
            ("/", VIEWER_DIR, False),
        ):
            if not route.startswith(prefix):
                continue
            relative = route[len(prefix):]
            candidate = (root_dir / relative).resolve()
            if not is_within(candidate, root_dir) or not candidate.is_file():
                self._send_error(HTTPStatus.NOT_FOUND, f"资源不存在：{relative}")
                return
            self._serve_file(candidate, cache=cacheable)
            return

        self._send_error(HTTPStatus.NOT_FOUND, f"未知路径：{route}")

    def do_POST(self) -> None:  # noqa: N802
        parsed = urllib.parse.urlparse(self.path)

        if parsed.path != "/api/save-image":
            self._send_error(HTTPStatus.NOT_FOUND, f"未知路径：{parsed.path}")
            return

        # 只接受 JSON：{ "path": 仓库内相对路径, "data": "data:image/png;base64,..." }
        # 用于把查看器渲染出的多视图落到磁盘，供 Tripo 多视图重建使用。
        try:
            raw_length = int(self.headers.get("Content-Length") or 0)
            payload = json.loads(self.rfile.read(raw_length).decode("utf-8"))
        except (ValueError, json.JSONDecodeError):
            self._send_error(HTTPStatus.BAD_REQUEST, "请求体不是合法 JSON")
            return

        target = str(payload.get("path") or "").strip()
        data = str(payload.get("data") or "")
        if not target or "," not in data:
            self._send_error(HTTPStatus.BAD_REQUEST, "缺少 path 或 data")
            return

        # 只允许写图片，且必须落在仓库内，避免被当成任意文件写入
        candidate = (REPO_ROOT / target).resolve()
        if not is_within(candidate, REPO_ROOT) or candidate.suffix.lower() not in IMAGE_SUFFIXES:
            self._send_error(HTTPStatus.BAD_REQUEST, f"不允许写入该路径：{target}")
            return

        try:
            binary = base64.b64decode(data.split(",", 1)[1])
        except (ValueError, binascii.Error):
            self._send_error(HTTPStatus.BAD_REQUEST, "data 不是合法的 base64")
            return

        candidate.parent.mkdir(parents=True, exist_ok=True)
        candidate.write_bytes(binary)
        print(f"[model-viewer] 已保存视图：{candidate.relative_to(REPO_ROOT).as_posix()} ({len(binary)} bytes)")
        self._send_bytes(
            json.dumps({"path": candidate.relative_to(REPO_ROOT).as_posix()}).encode("utf-8"),
            "application/json; charset=utf-8",
            False,
        )

    def _serve_file(self, path: Path, cache: bool) -> None:
        """送出静态文件；`.js` 强制 text/javascript，否则 ES module 会被浏览器拒绝。"""
        try:
            body = path.read_bytes()
        except OSError:
            self._send_error(HTTPStatus.NOT_FOUND, f"读取失败：{path.name}")
            return
        content_type = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
        if path.suffix == ".js":
            content_type = "text/javascript; charset=utf-8"
        elif path.suffix in (".html", ".css"):
            content_type = f"{content_type}; charset=utf-8"
        self._send_bytes(body, content_type, cache)


def port_in_use(host: str, port: int) -> bool:
    """探测端口上是否已有服务在应答。

    Windows 上 SO_REUSEADDR 允许两个进程绑同一端口，只靠 bind 失败判断不出来，
    会出现「旧进程还在服务、新代码看起来没生效」的假象，所以先连一下。
    """
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.settimeout(0.25)
        return probe.connect_ex((host, port)) == 0


def build_viewer_url(host: str, port: int, model_path: Optional[str] = None) -> str:
    """拼查看器地址；带 `?path=` 时页面会直接加载这一个模型。

    路径用绝对路径传递：相对路径在服务器端会按「仓库根」解析，
    但两边都可能被 `..` 或反斜杠搞混，绝对路径没有歧义。
    """
    url = f"http://{host}:{port}/"
    if model_path:
        url += "?path=" + urllib.parse.quote(str(model_path))
    return url


def is_viewer_serving(host: str, port: int) -> bool:
    """判断端口上跑的是不是本查看器（而不只是「有人占着端口」）。"""
    if not port_in_use(host, port):
        return False
    try:
        with urllib.request.urlopen(
            f"http://{host}:{port}/api/repo-models", timeout=1.5
        ) as response:
            return response.status == 200
    except (urllib.error.URLError, OSError):
        return False


def find_running_port(host: str, start_port: int = 8777, tries: int = 20) -> Optional[int]:
    """在起始端口附近找一个**已经在跑**的查看器，用于复用而不是重复起进程。"""
    for port in range(start_port, start_port + tries):
        if is_viewer_serving(host, port):
            return port
    return None


def serve(host: str, start_port: int, open_browser: bool, model_path: Optional[str] = None) -> None:
    """起服务；端口被占用就往后找，最多试 20 个。"""
    httpd: Optional[ThreadingHTTPServer] = None
    for port in range(start_port, start_port + 20):
        if port_in_use(host, port):
            continue
        try:
            httpd = ThreadingHTTPServer((host, port), ViewerRequestHandler)
            break
        except OSError:
            continue

    if httpd is None:
        raise SystemExit(f"[model-viewer] 端口 {start_port}-{start_port + 19} 都被占用，请用 --port 换一个")

    url = build_viewer_url(host, httpd.server_address[1], model_path)
    print(f"[model-viewer] 已启动：{url}")
    print(f"[model-viewer] 仓库根目录：{REPO_ROOT}")
    print("[model-viewer] 页面里可「选择文件」或粘贴路径加载模型；Ctrl+C 停止")

    if open_browser:
        threading.Thread(
            target=lambda: (time.sleep(0.4), webbrowser.open(url)),
            daemon=True,
        ).start()

    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[model-viewer] 已停止")
    finally:
        httpd.server_close()


def launch(
    model_path: Optional[str] = None,
    *,
    host: str = "127.0.0.1",
    start_port: int = 8777,
    open_browser: bool = True,
    wait_seconds: float = 12.0,
) -> Optional[str]:
    """确保查看器在跑，然后返回可以直接打开的地址（供 tripo.py 等工具调用）。

    复用优先：端口上已有查看器就不再起第二个进程，只带 `?path=` 打开新页面。
    没有就 detached 起一个后台进程——生成命令跑完退出后，页面依然能用。
    返回 None 表示起不来（例如没有浏览器或端口全被占），调用方只提示、不阻断。
    """
    running = find_running_port(host, start_port)
    if running is not None:
        url = build_viewer_url(host, running, model_path)
        if open_browser:
            webbrowser.open(url)
        print(f"[view  ] 复用已运行的查看器：{url}")
        return url

    # 起后台进程：父进程先挑一个空端口，子进程直接用这个端口，避免事后猜端口
    port: Optional[int] = None
    for candidate in range(start_port, start_port + 20):
        if not port_in_use(host, candidate):
            port = candidate
            break
    if port is None:
        print(f"[view  ] 端口 {start_port}-{start_port + 19} 都被占用，跳过自动打开查看器")
        return None

    command = [
        sys.executable,
        str(Path(__file__).resolve()),
        "--host",
        host,
        "--port",
        str(port),
        "--no-open",
    ]
    creationflags = 0
    if os.name == "nt":
        # DETACHED_PROCESS：关掉父控制台也不拖死服务；NEW_PROCESS_GROUP 让 Ctrl+C 不串到子进程
        creationflags = getattr(subprocess, "DETACHED_PROCESS", 0) | getattr(
            subprocess, "CREATE_NEW_PROCESS_GROUP", 0
        )
    subprocess.Popen(
        command,
        cwd=str(REPO_ROOT),
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        creationflags=creationflags,
        close_fds=True,
    )

    deadline = time.time() + wait_seconds
    while time.time() < deadline:
        if is_viewer_serving(host, port):
            url = build_viewer_url(host, port, model_path)
            if open_browser:
                webbrowser.open(url)
            print(f"[view  ] 已启动查看器：{url}")
            return url
        time.sleep(0.25)

    print(f"[view  ] 查看器启动超时（端口 {port}），可手动运行：python tools/model-viewer/serve.py")
    return None


def main() -> None:
    parser = argparse.ArgumentParser(description="本地 GLB 模型查看器")
    parser.add_argument("--host", default="127.0.0.1", help="监听地址，默认仅本机")
    parser.add_argument("--port", type=int, default=8777, help="起始端口，默认 8777")
    parser.add_argument("--no-open", action="store_true", help="不自动打开浏览器")
    parser.add_argument("--open-model", metavar="PATH", help="打开时直接加载这个模型（绝对路径或仓库内相对路径）")
    args = parser.parse_args()
    serve(args.host, args.port, not args.no_open, args.open_model)


if __name__ == "__main__":
    main()
