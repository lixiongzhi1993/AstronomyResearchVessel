"""Tripo3D v3 API 客户端（仅依赖 Python 标准库，无第三方包）。

设计约束（来自当前项目）：
- 工具需要在没有 Android Studio / Gradle 的机器或 CI 上跑，避免 pip 依赖。
- 所有生成接口都是异步任务：先创建 task_id，再轮询。
- model_url 只有 5 分钟有效期，必须立即下载。
- 轮询间隔建议 2s，全局限速不超过 1 req/s。
- 国际站在国内网络下被 DNS 污染，必须走系统代理；urllib 默认只认环境变量，
  不认 Windows 注册表里的系统代理，所以这里自己解析（见 resolve_proxy）。
"""

from __future__ import annotations

import hashlib
import json
import mimetypes
import os
import shutil
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path
from typing import Any, Callable, Dict, Optional

# Tripo 分国际站与国内站，两套域名、两套账号体系。API 路径与请求体完全一致。
# 国内访问入口是 developers.tripo3d.com（对应 openapi.tripo3d.com），
# 国际站文档是 developers.tripo3d.ai（对应 openapi.tripo3d.ai）。
REGION_CN = "https://openapi.tripo3d.com/v3"
REGION_GLOBAL = "https://openapi.tripo3d.ai/v3"

# 顺序 = 尝试顺序。当前凭据是国际站签发的（国内站返回 401），所以国际站优先；
# 一条 Key 只能对一个区域有效，顺序错了只会多一次无意义的 401。
DEFAULT_BASES = [REGION_GLOBAL, REGION_CN]

# 值里出现这两个词时视为「强制直连」，用于临时排除代理自身的问题。
_PROXY_DISABLED_VALUES = frozenset({"none", "direct", "off", "0", "false"})

TERMINAL_FAILED = frozenset({"failed", "cancelled", "banned", "expired"})
USER_AGENT = "SpaceTraveler-TripoTool/1.0"

KEY_PREFIX = "tsk_"
CLIENT_ID_PREFIX = "tcli_"

# Windows 系统代理（WinINET）所在的注册表位置，与「Internet 选项 → 连接 → 局域网设置」同源
_WININET_KEY = r"Software\Microsoft\Windows\CurrentVersion\Internet Settings"


def _windows_system_proxy() -> Optional[str]:
    """读 Windows 系统代理。返回 'http://host:port' 或 None。

    只处理单代理（'host:port'）与按协议分列（'http=a;https=b'）两种常见形态；
    PAC 脚本（AutoConfigURL）不解析——那需要执行 JS，超出本工具范围。
    """
    if sys.platform != "win32":
        return None
    try:
        import winreg  # noqa: PLC0415 - 仅 Windows 需要
    except ImportError:
        return None
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _WININET_KEY) as key:
            enable, _ = winreg.QueryValueEx(key, "ProxyEnable")
            if not enable:
                return None
            server, _ = winreg.QueryValueEx(key, "ProxyServer")
    except OSError:
        return None
    server = (server or "").strip()
    if not server:
        return None
    if "=" in server:  # 形如 "http=127.0.0.1:7897;https=127.0.0.1:7897"
        mapping = {}
        for chunk in server.split(";"):
            scheme, _, hostport = chunk.partition("=")
            mapping[scheme.strip().lower()] = hostport.strip()
        server = mapping.get("https") or mapping.get("http") or ""
    if not server:
        return None
    return server if "://" in server else f"http://{server}"


def resolve_proxy() -> Optional[str]:
    """决定本次请求是否走代理。返回代理 URL（含协议）或 None 表示直连。

    优先级（高 → 低）：
      1. TRIPO_PROXY：本工具专用；写 none/direct/off 可强制直连
      2. HTTPS_PROXY / https_proxy：CI 与命令行常用
      3. Windows 系统代理：国内网络访问 openapi.tripo3d.ai 的唯一可用路径
    """
    for name in ("TRIPO_PROXY", "HTTPS_PROXY", "https_proxy"):
        raw = (os.environ.get(name) or "").strip()
        if not raw:
            continue
        if raw.lower() in _PROXY_DISABLED_VALUES:
            return None
        return raw if "://" in raw else f"http://{raw}"
    return _windows_system_proxy()


class TripoError(RuntimeError):
    """API 或任务级错误，保留定位问题所需的全部字段。"""

    def __init__(
        self,
        message: str,
        *,
        code: Optional[int] = None,
        suggestion: Optional[str] = None,
        request_id: Optional[str] = None,
        http_status: Optional[int] = None,
        payload: Optional[Dict[str, Any]] = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.suggestion = suggestion
        self.request_id = request_id
        self.http_status = http_status
        self.payload = payload or {}

    def __str__(self) -> str:  # pragma: no cover - 展示用
        parts = [super().__str__()]
        if self.code is not None:
            parts.append(f"code={self.code}")
        if self.http_status is not None:
            parts.append(f"http={self.http_status}")
        if self.suggestion:
            parts.append(f"suggestion={self.suggestion}")
        if self.request_id:
            parts.append(f"request_id={self.request_id}")
        return " | ".join(parts)


class AuthError(TripoError):
    """鉴权失败：通常是拿了 client_id 当 API Key，或用了另一个区域的 Key。"""


class InsufficientCreditError(TripoError):
    """Key 有效但账户余额不足（HTTP 403 + code 2010）。

    必须与 AuthError 分开：误报成「Key 格式不对」会让人白折腾一轮。
    """


class TripoClient:
    def __init__(
        self,
        api_key: str,
        base_url: Optional[str] = None,
        *,
        timeout: float = 45.0,
        min_interval: float = 1.0,
        max_retries: int = 3,
        proxy: Optional[str] = None,
    ) -> None:
        if not api_key:
            raise TripoError("缺少 API Key：设置环境变量 TRIPO_API_KEY 或 tools/tripo3d/.env")
        if api_key.startswith(CLIENT_ID_PREFIX):
            raise AuthError(
                "这是 client_id（tcli_ 开头），不能用于调用 API",
                suggestion="请到 Tripo 控制台的「API 密钥」页面创建/复制 secret key（tsk_ 开头）",
            )
        self.api_key = api_key
        self._bases: list[str] = []
        # 显式给了 base_url（TRIPO_BASE_URL / --base-url）就是「锁区」：只用它。
        # 2026-11-08 实测教训：把 base_url 放在列表首位、后面还挂着另一个区域的域名时，
        # 轮询任务的一次网络抖动会触发 `_rotate_base()`，换到 Key 无效的那个区域拿 401，
        # 于是**已经在跑的任务被中断、task_id 丢失、额度照扣**（连续两次共 220 credits）。
        for candidate in [base_url] if base_url else DEFAULT_BASES:
            normalized = candidate.rstrip("/")
            if normalized not in self._bases:
                self._bases.append(normalized)
        self._base_index = 0
        self.timeout = timeout
        self.min_interval = min_interval
        self.max_retries = max_retries
        self._next_request_at = 0.0
        # 代理必须在构造期定下来：中途换代理没有意义，且会让「哪个请求成功的」无法复现
        self.proxy = proxy if proxy is not None else resolve_proxy()
        # 代理必须按协议注册：urllib 用 scheme（http/https）查表，
        # 直接拿 "http://127.0.0.1:7897" 当键会让 https 请求静默走直连。
        proxy_map = {"http": self.proxy, "https": self.proxy} if self.proxy else {}
        self._opener = urllib.request.build_opener(urllib.request.ProxyHandler(proxy_map))

    @property
    def base_url(self) -> str:
        return self._bases[self._base_index]

    def _rotate_base(self) -> bool:
        """网络层失败时换区域重试。返回是否还有候选域名。"""
        if self._base_index + 1 >= len(self._bases):
            return False
        self._base_index += 1
        return True

    # ------------------------------------------------------------------ 基础

    def _throttle(self) -> None:
        now = time.monotonic()
        if now < self._next_request_at:
            time.sleep(self._next_request_at - now)
        self._next_request_at = time.monotonic() + self.min_interval

    def _build_request(
        self,
        method: str,
        path: str,
        body: Optional[Dict[str, Any]] = None,
        *,
        multipart: Optional[Dict[str, Path]] = None,
    ) -> urllib.request.Request:
        url = f"{self.base_url}{path}"
        headers = {"Authorization": f"Bearer {self.api_key}", "User-Agent": USER_AGENT}
        data: Optional[bytes] = None

        if multipart:
            boundary = f"----TripoBoundary{uuid.uuid4().hex}"
            chunks = []
            for field, file_path in multipart.items():
                filename = Path(file_path).name
                ctype = mimetypes.guess_type(filename)[0] or "application/octet-stream"
                chunks.append(f"--{boundary}\r\n".encode())
                chunks.append(
                    f'Content-Disposition: form-data; name="{field}"; filename="{filename}"\r\n'.encode()
                )
                chunks.append(f"Content-Type: {ctype}\r\n\r\n".encode())
                chunks.append(Path(file_path).read_bytes())
                chunks.append(b"\r\n")
            chunks.append(f"--{boundary}--\r\n".encode())
            data = b"".join(chunks)
            headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
        elif body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json"

        return urllib.request.Request(url, data=data, headers=headers, method=method)

    # @probe tool.tripo-rate-limit | 全局限速, 4xx不重试, 区域自动切换
    def _request(
        self,
        method: str,
        path: str,
        body: Optional[Dict[str, Any]] = None,
        *,
        multipart: Optional[Dict[str, Path]] = None,
    ) -> Dict[str, Any]:
        # 创建类任务（POST）是非幂等的：一次 5xx / 超时并不代表服务端没接单。
        # 所以对 POST 只在 429（明确未接单）时重试，绝不换区重发——否则可能扣两次额度。
        idempotent = method.upper() in ("GET", "HEAD")
        attempt = 0
        rotations = 0
        max_rotations = len(self._bases) - 1
        last_error: Optional[TripoError] = None

        # 一条 Key 只对一个区域有效（国际站 / 国内站两套账号）。所以「换区域」只能是
        # 这一次请求内部的兜底，不能把自身上下文的 base 改掉：否则一次轮询的网络抖动
        # 就会让后续所有请求打到另一个站点，得到一串看不懂的 401。
        # 实测：几何任务成功、贴图轮询时抖动一次，之后 texture 请求全 401。
        start_index = self._base_index
        committed = False
        try:
            while attempt <= self.max_retries:
                self._throttle()
                req = self._build_request(method, path, body, multipart=multipart)
                try:
                    with self._opener.open(req, timeout=self.timeout) as resp:
                        raw = resp.read().decode("utf-8")
                except urllib.error.HTTPError as exc:
                    raw = exc.read().decode("utf-8", errors="replace")
                    status = exc.code
                    parsed = self._parse(raw)
                    error = self._error_from(parsed, status)
                    if status in (401, 403):
                        raise error
                    if status == 429:
                        # 限流是唯一「确定没接单」的重试理由，POST 也可以安全重发
                        last_error = error
                        time.sleep(min(2 ** attempt, 8) + 0.25 * attempt)
                        attempt += 1
                        continue
                    if status >= 500 and idempotent:
                        last_error = error
                        time.sleep(min(2 ** attempt, 8) + 0.25 * attempt)
                        attempt += 1
                        continue
                    # 4xx 与非幂等的 5xx 都不重试：重试只会重复消耗额度
                    raise error
                except OSError as exc:
                    # 网络不可达：换区域只对查询类请求安全（国内站 / 国际站域名不通很常见）。
                    # 走代理时把代理地址写进消息，否则「域名不通」与「代理挂了」会被混为一谈。
                    via = f"，经代理 {self.proxy}" if self.proxy else ""
                    last_error = TripoError(f"网络错误（{self.base_url}{via}）：{exc}")
                    if not idempotent:
                        raise TripoError(
                            f"{last_error}\n"
                            f"        这条是创建任务的请求，可能已被服务端受理。\n"
                            f"        请先到 Tripo 控制台「任务记录」确认是否已有该任务，避免重复扣额度；\n"
                            f"        确认没有再用同一条命令重跑。"
                        )
                    if rotations < max_rotations and self._rotate_base():
                        rotations += 1
                        continue
                    time.sleep(min(2 ** attempt, 8))
                    attempt += 1
                    continue

                payload = self._parse(raw)
                code = payload.get("code")
                if code not in (0, None):
                    raise self._error_from(payload, None)
                # 换区之后成功了，说明这条 Key 在该区域有效，保留这个 base；
                # 只是「中途碰运气」切过去的，回滚到起始区域
                committed = self._base_index != start_index
                return payload.get("data") or {}

            assert last_error is not None
            raise last_error
        finally:
            if not committed:
                self._base_index = start_index

    # @probe tool.tripo-error-classify | 额度不足2010, 鉴权401, 退出码语义
    def _error_from(self, payload: Dict[str, Any], http_status: Optional[int]) -> TripoError:
        message = payload.get("message") or f"HTTP {http_status}"
        suggestion = payload.get("suggestion")
        request_id = payload.get("request_id")
        code = payload.get("code")
        # 2010 = 额度不足。它也是 403，但和「Key 无效」是两回事，不能混报。
        if code == 2010:
            target = InsufficientCreditError
        elif http_status in (401, 403):
            target = AuthError
            # 401 有九成是「Key 与区域不匹配」：报错时把当时打的是哪个区域带上，
            # 否则看的人只会去反复检查 Key 格式。
            region_hint = f"当前请求的站点是 {self.base_url}"
            suggestion = f"{suggestion}；{region_hint}" if suggestion else region_hint
        else:
            target = TripoError
        return target(
            message,
            code=code,
            suggestion=suggestion,
            request_id=request_id,
            http_status=http_status,
            payload=payload,
        )

    @staticmethod
    def _parse(raw: str) -> Dict[str, Any]:
        try:
            parsed = json.loads(raw)
            return parsed if isinstance(parsed, dict) else {"data": parsed}
        except json.JSONDecodeError:
            return {"message": raw[:400]}

    # ------------------------------------------------------------------ 账户

    def balance(self) -> Dict[str, Any]:
        return self._request("GET", "/account/balance")

    def usage(self) -> Any:
        return self._request("GET", "/account/usage")

    # ------------------------------------------------------------------ 生成

    def text_to_model(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/generation/text-to-model", params)["task_id"]

    def image_to_model(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/generation/image-to-model", params)["task_id"]

    def multiview_to_model(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/generation/multiview-to-model", params)["task_id"]

    def text_to_image(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/generation/text-to-image", params)["task_id"]

    # ------------------------------------------------------------------ 后处理

    def convert(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/models/convert", params)["task_id"]

    def decimate(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/mesh/decimate", params)["task_id"]

    def texture(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/models/texture", params)["task_id"]

    def rig_check(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/animations/rig-check", params)["task_id"]

    def rig(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/animations/rig", params)["task_id"]

    def retarget(self, params: Dict[str, Any]) -> str:
        return self._request("POST", "/animations/retarget", params)["task_id"]

    def upload(self, file_path: Path) -> str:
        return self._request("POST", "/files", multipart={"file": Path(file_path)})["file_token"]

    # ------------------------------------------------------------------ 任务

    def get_task(self, task_id: str) -> Dict[str, Any]:
        return self._request("GET", f"/tasks/{urllib.parse.quote(task_id)}")

    def wait(
        self,
        task_id: str,
        *,
        poll_interval: float = 2.0,
        timeout: float = 900.0,
        on_progress: Optional[Callable[[str, Optional[int], Dict[str, Any]], None]] = None,
    ) -> Dict[str, Any]:
        deadline = time.monotonic() + timeout
        last_status = "unknown"
        while True:
            task = self.get_task(task_id)
            status = str(task.get("status", "unknown")).lower()
            progress = task.get("progress")
            if on_progress:
                on_progress(status, progress, task)
            if status == "success":
                return task
            if status in TERMINAL_FAILED:
                raise TripoError(
                    f"任务 {task_id} 失败：status={status}",
                    code=task.get("error_code"),
                    suggestion=task.get("error_message"),
                    payload=task,
                )
            if time.monotonic() >= deadline:
                raise TripoError(f"任务 {task_id} 轮询超时（最后状态 {last_status}）", payload=task)
            last_status = status
            time.sleep(poll_interval)

    # ------------------------------------------------------------------ 下载

    def download(self, url: str, dest: Path, *, verify_glb: bool = False) -> str:
        dest = Path(dest)
        dest.parent.mkdir(parents=True, exist_ok=True)
        tmp = dest.with_name(dest.name + ".part")
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        # 产物在 CDN 上，与 API 域名可能分属不同网络策略；沿用同一个 opener（含代理）
        with self._opener.open(req, timeout=self.timeout) as resp, open(tmp, "wb") as fh:
            shutil.copyfileobj(resp, fh, 1 << 16)
        if verify_glb:
            with open(tmp, "rb") as fh:
                if fh.read(4) != b"glTF":
                    tmp.unlink(missing_ok=True)
                    raise TripoError(f"下载内容不是合法 GLB：{url}")
        tmp.replace(dest)
        return sha256_file(dest)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()
