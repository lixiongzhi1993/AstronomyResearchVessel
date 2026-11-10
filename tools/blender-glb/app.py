"""BlenderGLB —— 一个只做五件事的小窗口：启动 Blender、导入 GLB、存 .blend、导出 GLB、仅换贴图。

为什么要有它
------------
1. GLB 不能直接传给 `blender.exe`（参数会被当 `.blend` 解析，报「文件格式不支持」），
   必须启动后再 `File > Import > glTF 2.0`。这层包装把这几步压成一次点击。
2. 「导出当前工程」只能发生在**正在编辑的那个 Blender 会话**里，
   所以通过 `blender_bridge.py` 在 Blender 内部开一个 localhost 端口来执行。
3. 「导出」有两种完全不同的含义，界面上用右边的下拉框区分：
     模型+贴图（完整导出）  → Blender 重新生成一遍几何，顶点顺序会变
     仅贴图（几何不动）      → 以原始 GLB 为底稿，只替换图片字节，几何逐字节保留
   第二种才是「手工改了贴图」的正确出路，见 `tools/tripo3d/glb_texture.py`。

打包
----
    powershell -ExecutionPolicy Bypass -File tools\\blender-glb\\pack.ps1

依赖：tkinter（随 Python 提供）+ 本项目 `tools/tripo3d/glb_texture.py`（纯标准库）。
打包成单文件 exe 后不需要装 Python。

自检（打包后仍然可用，用来确认「exe + Blender + 桥接 + 贴图替换」这条链没断）
--------------------------------------------------------------------------
    BlenderGLB.exe --selftest [--blender <blender.exe>] [--glb <模型.glb>]
    BlenderGLB.exe --guismoke [--blender <blender.exe>]
    BlenderGLB.exe --opensmoke <模型.glb> [--blender <blender.exe>]
    BlenderGLB.exe --texsmoke --glb <模型.glb> --out <输出.glb> [--png <贴图.png>]

注意 `--opensmoke` / `--texsmoke` 的**值紧跟在自己后面**（`--arg value` 形式），
写成 `--opensmoke --blender X <glb>` 会把 `--blender` 当成模型路径。

配置文件（首次运行后生成，删掉即回到初始状态）
----------------------------------------------
    %APPDATA%\\SpaceTraveler\\blender-glb-tool.json
    字段：blender_exe（路径）、port（端口）、token（校验串）、paint_mode（布尔）、
          export_mode（model / texture，对应下拉框选中项）

日志
----
    %APPDATA%\\SpaceTraveler\\blender-glb-tool.log
"""

from __future__ import annotations

import json
import os
import queue
import sys
import tempfile
import threading
import time
import tkinter as tk
import uuid
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from blender_session import BlenderSession, bridge_script_path, free_port
from bridge_client import BridgeError


def _texture_tool_dir() -> Path:
    """`glb_texture.py` / `glb_io.py` 所在目录。

    贴图替换的实现放在 `tools/tripo3d/`（命令行脚本与本源 GUI 共用一份，避免漂移）。
    打包后这两个文件被 PyInstaller 解到 `sys._MEIPASS`，与 `app.py` 同目录。
    """
    bundle_dir = getattr(sys, "_MEIPASS", None)
    if bundle_dir:
        return Path(bundle_dir)
    return Path(__file__).resolve().parent.parent / "tripo3d"


sys.path.insert(0, str(_texture_tool_dir()))

import glb_texture  # noqa: E402  必须在 sys.path 调整之后导入

# ---------------------------------------------------------------- 常量

APP_TITLE = "Blender GLB 工具"

# 配置文件与日志都放用户漫游目录：写在 exe 旁边会在 Program Files 下被 UAC 拒写
APP_DIR = Path(os.environ.get("APPDATA", Path.home())) / "SpaceTraveler"
CONFIG_PATH = APP_DIR / "blender-glb-tool.json"
LOG_PATH = APP_DIR / "blender-glb-tool.log"

# 状态灯刷新间隔，单位秒。只用来看「Blender 还在不在」，不需要更频繁。
STATUS_POLL_S = 3.0

# 导出模式的内部代号（存进配置文件，也用于分支判断）
EXPORT_MODE_MODEL = "model"
EXPORT_MODE_TEXTURE = "texture"

# 下拉框里的显示文字。**顺序即下拉顺序**，第一项是默认值。
EXPORT_MODE_LABELS: dict[str, str] = {
    EXPORT_MODE_MODEL: "模型+贴图（完整导出）",
    EXPORT_MODE_TEXTURE: "仅贴图（几何不动）",
}
_MODE_BY_LABEL = {label: mode for mode, label in EXPORT_MODE_LABELS.items()}


# ---------------------------------------------------------------- 配置


class AppConfig:
    """配置读写。字段含义见模块文档。"""

    def __init__(self) -> None:
        self.blender_exe: str = ""
        self.port: int = 9878
        self.token: str = uuid.uuid4().hex
        self.paint_mode: bool = True
        self.export_mode: str = EXPORT_MODE_MODEL

    def load(self) -> None:
        """读配置；文件缺失或损坏时保持默认值（坏配置不该挡住启动）。"""
        try:
            data = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return
        self.blender_exe = str(data.get("blender_exe") or self.blender_exe)
        self.port = int(data.get("port") or self.port)
        self.token = str(data.get("token") or self.token)
        self.paint_mode = bool(data.get("paint_mode", self.paint_mode))
        # 认不出的值直接退回默认：改过文案的手写配置不能让它启动就崩
        mode = str(data.get("export_mode") or "")
        if mode in EXPORT_MODE_LABELS:
            self.export_mode = mode

    def save(self) -> None:
        """落盘。失败只记日志，不打断用户操作。"""
        try:
            APP_DIR.mkdir(parents=True, exist_ok=True)
            CONFIG_PATH.write_text(
                json.dumps(
                    {
                        "blender_exe": self.blender_exe,
                        "port": self.port,
                        "token": self.token,
                        "paint_mode": self.paint_mode,
                        "export_mode": self.export_mode,
                    },
                    ensure_ascii=False,
                    indent=2,
                ),
                encoding="utf-8",
            )
        except OSError:
            pass


def write_log_file(text: str) -> None:
    """把一行日志追加到文件。失败静默：日志写不进去不该影响主功能。"""
    try:
        APP_DIR.mkdir(parents=True, exist_ok=True)
        with LOG_PATH.open("a", encoding="utf-8") as handle:
            handle.write(time.strftime("[%H:%M:%S] ") + text + "\n")
    except OSError:
        pass


def exe_dir() -> Path:
    """exe 所在目录。PyInstaller --onefile 时 `sys.executable` 才是真正的 exe 位置。"""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


def detect_blender(config: AppConfig) -> str:
    """按优先级猜 Blender 位置，返回空串表示没找到。

    顺序：配置里记的 → exe 同级 `Blender\\` → exe 同级 → 上一级 `Blender\\`
    → `C:\\Program Files\\Blender Foundation\\Blender *\\blender.exe`。
    前四个服务于「exe + Blender 文件夹一起打包」的分发形态，最后一个兜本机安装。
    """
    candidates: list[Path] = []
    if config.blender_exe:
        candidates.append(Path(config.blender_exe))
    base = exe_dir()
    candidates += [
        base / "Blender" / "blender.exe",
        base / "blender.exe",
        base.parent / "Blender" / "blender.exe",
    ]
    candidates += sorted(
        Path(r"C:\Program Files\Blender Foundation").glob("Blender */blender.exe"),
        reverse=True,
    )
    for candidate in candidates:
        if candidate.is_file():
            return str(candidate)
    return ""


def looks_like_glb(path: Path) -> bool:
    """按扩展名粗判。不做魔数校验：真导入失败时 Blender 的报错更具体。"""
    return path.suffix.lower() in {".glb", ".gltf"}


def pick_image_for_slot(
    images: list[dict], slot: "glb_texture.TextureSlot"
) -> dict | None:
    """从 Blender 导出的贴图列表里挑出该替换目标槽位的那一张。

    挑选顺序：角色一致 → 当前绘制画布 → 唯一那张。

    为什么不匹配名字：Blender 会给自己命名的贴图生成 `Image_1` 这类编号，
    与 glTF 里的 `images[i].name` 完全对不上；材质槽位（角色）才是可靠依据。

    `images` 是桥接 `export_images` 的返回项列表，每项含
    `name` / `path` / `width` / `height` / `roles` / `is_paint_canvas`。
    """
    if not images:
        return None
    wanted = set(slot.roles)
    matched = [img for img in images if wanted and wanted & set(img.get("roles") or [])]
    if not matched:
        matched = [img for img in images if img.get("is_paint_canvas")] or images
    # 同一角色有多张时优先绘制画布（用户眼睛盯着的就是它）
    matched.sort(key=lambda img: not img.get("is_paint_canvas"))
    return matched[0]


# ---------------------------------------------------------------- 主窗口


class MainWindow:
    """全部交互都在这个类里。耗时操作丢到工作线程，结果经队列回到 UI。"""

    def __init__(self, root: tk.Tk, pending_open: Path | None = None) -> None:
        """`pending_open`：由命令行 / 文件关联带进来的模型，窗口一出来就自动导入。

        为什么用「窗口先出、再导入」而不是「导入完再开窗」：
        导入要起 Blender 进程并等最多 30 s，期间如果窗口不出现，用户会以为双击没反应
        （`--noconsole` 的 exe 连黑框都没有）。先出窗口能把进度写进日志。
        """
        self.root = root
        self.config = AppConfig()
        self.config.load()
        self.session = BlenderSession(self.config.port, self.config.token, self._log)
        self.messages: queue.Queue[tuple[str, str]] = queue.Queue()
        self.busy = False
        # 「仅贴图」导出的底稿：本会话导入过哪个 GLB。None 表示还不知道。
        self.source_glb: Path | None = None
        # UI → 工作线程的只读快照。tkinter 变量只能在主线程读写，
        # 工作线程一律读这四个普通字段（由 trace_add / 主线程赋值同步更新）。
        self._blender_path_value: str = ""
        self._paint_mode_value: bool = True
        self._export_mode_value: str = self.config.export_mode
        # 连接状态文案的影子副本：`_drain_messages` 在主线程写，
        # `_export_texture` 用它判断「Blender 是否连着」而不去碰 status_var（BUG-0045）
        self._status_value: str = "○ 未连接 Blender"

        root.title(APP_TITLE)
        root.geometry("760x520")
        root.minsize(680, 460)

        self._build_widgets()
        self._log(f"配置文件：{CONFIG_PATH}")
        self._log(f"桥接脚本：{bridge_script_path()}")
        self.blender_path.set(detect_blender(self.config))
        if not self.blender_path.get():
            self._log("未自动找到 blender.exe，请点「浏览…」指定。")

        self.root.after(120, self._drain_messages)
        self.root.after(400, self._schedule_status_poll)
        if pending_open is not None:
            self.root.after(300, lambda: self._import_path(pending_open))


    # ------------------------------------------------------------ 界面

    def _build_widgets(self) -> None:
        """搭界面：一行 Blender 路径 + 一行主按钮 + 状态 + 日志。"""
        outer = ttk.Frame(self.root, padding=12)
        outer.pack(fill="both", expand=True)

        path_row = ttk.Frame(outer)
        path_row.pack(fill="x")
        ttk.Label(path_row, text="Blender：").pack(side="left")
        self.blender_path = tk.StringVar()
        ttk.Entry(path_row, textvariable=self.blender_path).pack(side="left", fill="x", expand=True, padx=(0, 6))
        ttk.Button(path_row, text="浏览…", command=self._pick_blender).pack(side="left")
        ttk.Button(path_row, text="启动", command=self._on_launch).pack(side="left", padx=(6, 0))

        action_row = ttk.Frame(outer)
        action_row.pack(fill="x", pady=(12, 0))
        self.import_button = ttk.Button(action_row, text="导入 GLB → Blender", command=self._on_import)
        self.import_button.pack(side="left")
        self.save_button = ttk.Button(action_row, text="保存工程 (.blend)…", command=self._on_save_blend)
        self.save_button.pack(side="left", padx=6)
        self.export_button = ttk.Button(action_row, text="导出 GLB…", command=self._on_export)
        self.export_button.pack(side="left")
        # 导出模式下拉框：紧贴「导出」按钮右侧，改的是同一个按钮的行为
        self.export_mode_var = tk.StringVar(value=EXPORT_MODE_LABELS[self.config.export_mode])
        self.export_mode_box = ttk.Combobox(
            action_row,
            textvariable=self.export_mode_var,
            state="readonly",
            values=[EXPORT_MODE_LABELS[mode] for mode in (EXPORT_MODE_MODEL, EXPORT_MODE_TEXTURE)],
            width=21,
        )
        self.export_mode_box.pack(side="left", padx=(4, 0))
        self.export_mode_box.bind("<<ComboboxSelected>>", self._on_export_mode_change)

        self.paint_mode = tk.BooleanVar(value=self.config.paint_mode)
        ttk.Checkbutton(
            action_row,
            text="导入后进入贴图绘制",
            variable=self.paint_mode,
            command=self._on_toggle_paint,
        ).pack(side="left", padx=(14, 0))

        status_row = ttk.Frame(outer)
        status_row.pack(fill="x", pady=(12, 6))
        self.status_var = tk.StringVar(value="○ 未连接 Blender")
        self.status_label = tk.Label(status_row, textvariable=self.status_var, anchor="w", fg="#888888")
        self.status_label.pack(side="left")

        log_row = ttk.Frame(outer)
        log_row.pack(fill="both", expand=True)
        self.log_text = tk.Text(log_row, height=14, wrap="word", state="disabled")
        scroll = ttk.Scrollbar(log_row, orient="vertical", command=self.log_text.yview)
        self.log_text.configure(yscrollcommand=scroll.set)
        self.log_text.pack(side="left", fill="both", expand=True)
        scroll.pack(side="right", fill="y")

        # 三条 trace：控件一改就把值抄进普通字段，工作线程只读那些字段
        self.blender_path.trace_add("write", lambda *_: self._sync_ui_snapshot())
        self.paint_mode.trace_add("write", lambda *_: self._sync_ui_snapshot())
        self.export_mode_var.trace_add("write", lambda *_: self._sync_ui_snapshot())
        self._sync_ui_snapshot()


    def _sync_ui_snapshot(self) -> None:
        """把界面状态抄成普通字段，供工作线程读取。

        为什么需要这一层：`tkinter.Variable.get()` 只能在主线程调用。
        实测（自检脚本里主线程不在 `mainloop` 时）跨线程读会直接抛
        `RuntimeError: main thread is not in main loop`；即使 mainloop 在跑，
        那也只是碰巧靠 Tcl 的跨线程 marshalling，属于不该依赖的行为。
        """
        self._blender_path_value = self.blender_path.get()
        self._paint_mode_value = bool(self.paint_mode.get())
        self._export_mode_value = self.export_mode_var.get()


    # ------------------------------------------------------------ 消息 / 日志

    def _log(self, text: str) -> None:
        """写界面日志并追加到文件。任意线程可调（只往队列塞）。"""
        self.messages.put(("log", text))


    def _drain_messages(self) -> None:
        """把工作线程的消息搬到界面上（tkinter 只能在主线程改控件）。"""
        while True:
            try:
                kind, text = self.messages.get_nowait()
            except queue.Empty:
                break
            if kind == "status":
                self._status_value = text
                self.status_var.set(text)
                self.status_label.config(fg="#2e7d32" if text.startswith("●") else "#888888")
            elif kind == "source":
                # Blender 自己知道最近导入了什么，用它兜「GUI 没记到」的情况
                if self.source_glb is None:
                    candidate = Path(text)
                    if candidate.is_file():
                        self.source_glb = candidate
            elif kind == "busy":
                self._set_busy(text == "1")
            else:
                self.log_text.configure(state="normal")
                self.log_text.insert("end", text + "\n")
                self.log_text.see("end")
                self.log_text.configure(state="disabled")
                write_log_file(text)
        self.root.after(120, self._drain_messages)


    def _set_busy(self, busy: bool) -> None:
        """忙时禁用主按钮，避免连点触发两次启动 / 两次导出。"""
        self.busy = busy
        state = "disabled" if busy else "normal"
        for button in (self.import_button, self.save_button, self.export_button):
            button.configure(state=state)
        # 下拉框忙碌时也不能改：否则「点了导出、再改模式」会让日志与产物对不上
        self.export_mode_box.configure(state="disabled" if busy else "readonly")


    def _run_in_background(self, label: str, work) -> None:
        """统一的后台执行包装：置忙、跑函数、把异常变成日志。"""
        if self.busy:
            return
        self.messages.put(("busy", "1"))
        self._log(f"— {label} —")

        def runner() -> None:
            try:
                work()
            except BridgeError as error:
                self._log(f"✗ {error}")
            except Exception as error:  # noqa: BLE001  GUI 必须兜住一切，否则线程静默死掉
                self._log(f"✗ {type(error).__name__}: {error}")
            finally:
                self.messages.put(("busy", "0"))

        threading.Thread(target=runner, daemon=True).start()


    # ------------------------------------------------------------ 状态

    def _schedule_status_poll(self) -> None:
        """定时探活，只更新状态标签，不改其它 UI。"""
        def poll() -> None:
            info = self.session.ping()
            if info:
                self.messages.put(
                    ("status", f"● 已连接 {info.get('blender', 'Blender')} · 端口 {self.session.port}")
                )
                source = str(info.get("source_glb") or "")
                if source:
                    self.messages.put(("source", source))
            else:
                self.messages.put(("status", "○ 未连接 Blender"))
        threading.Thread(target=poll, daemon=True).start()
        self.root.after(int(STATUS_POLL_S * 1000), self._schedule_status_poll)


    def _blender_exe(self) -> Path:
        """取界面上的 Blender 路径（每次现读，用户可能刚改过）。"""
        return Path(self._blender_path_value.strip())


    def _prepare_session(self, glb: Path | None, paint: bool) -> bool:
        """保证有一个可用会话；需要时换端口并持久化配置。阻塞，须在工作线程调用。"""
        exe = self._blender_exe()
        if not exe.is_file():
            self._log("✗ 找不到 blender.exe，请先点「浏览…」指定路径。")
            return False
        if self.session.ping() is not None:
            return True
        # 上次残留的 Blender 可能占着端口但 token 对不上 → ping 失败，换一个空端口
        self.session.set_port(free_port())
        self.config.port = self.session.port
        self.config.blender_exe = str(exe)
        self.config.save()
        return self.session.launch(exe, glb, paint)


    # ------------------------------------------------------------ 按钮回调

    def _pick_blender(self) -> None:
        """让用户手动指定 blender.exe（分发到别的电脑、或换版本时用）。"""
        chosen = filedialog.askopenfilename(
            title="选择 blender.exe",
            filetypes=[("Blender 可执行文件", "blender.exe"), ("可执行文件", "*.exe")],
        )
        if not chosen:
            return
        self.blender_path.set(chosen)
        self.config.blender_exe = chosen
        self.config.save()
        self._log(f"Blender 路径已设为：{chosen}")


    def _on_toggle_paint(self) -> None:
        """记住勾选状态，下次启动照旧。"""
        self.config.paint_mode = bool(self.paint_mode.get())
        self.config.save()


    def _current_export_mode(self) -> str:
        """下拉框当前模式。标签认不出时退回默认，避免改文案就把程序搞崩。"""
        return _MODE_BY_LABEL.get(self._export_mode_value, EXPORT_MODE_MODEL)


    def _on_export_mode_change(self, _event: object = None) -> None:
        """记住导出模式，并把两种模式的代价写进日志（避免选错还以为贴图没生效）。"""
        mode = self._current_export_mode()
        self.config.export_mode = mode
        self.config.save()
        if mode == EXPORT_MODE_TEXTURE:
            self._log("导出模式：仅贴图 —— 以原始 GLB 为底稿，只替换图片字节，几何逐字节保留。")
        else:
            self._log("导出模式：模型+贴图 —— 由 Blender 完整导出，会重排顶点顺序、重算法线。")


    def _on_launch(self) -> None:
        """只启动 Blender，不导入任何东西。"""
        self._run_in_background("启动 Blender", lambda: self._prepare_session(None, self._paint_mode_value))


    def _on_import(self) -> None:
        """选一个 GLB 交给 Blender。"""
        chosen = filedialog.askopenfilename(
            title="选择要导入 Blender 的模型",
            filetypes=[("glTF 二进制", "*.glb"), ("glTF", "*.gltf"), ("所有文件", "*.*")],
        )
        if not chosen:
            return
        model = Path(chosen)
        if not looks_like_glb(model):
            if not messagebox.askokcancel("扩展名不像 glTF", f"{model.name} 不是 .glb/.gltf，仍要尝试导入吗？"):
                return
        self._import_path(model)


    def _import_path(self, model: Path) -> None:
        """把一个已知路径的模型交给 Blender。按钮、文件关联、命令行三个入口都走这里。

        未连接 → 直接带着模型启动（省一次 IPC，且启动即取景）；
        已连接 → 让正在跑的那个会话导入，不动用户已有场景。
        """
        if not model.is_file():
            self._log(f"✗ 找不到文件：{model}")
            return
        # 记下来：「仅贴图」导出要用它当底稿（几何取自这份原始文件）
        self.source_glb = model

        def work() -> None:
            was_connected = self.session.ping() is not None
            if not self._prepare_session(model, self._paint_mode_value):
                return
            if was_connected:
                result = self.session.client().call("import_glb", {"path": str(model)})
                self._log(
                    f"✓ 已导入 {model.name}：{result.get('objects')} 个网格 / {result.get('vertices')} 顶点"
                )
            else:
                self._log(f"✓ Blender 已用 {model.name} 启动")

        self._run_in_background(f"导入 {model.name}", work)


    def _on_save_blend(self) -> None:
        """另存为 .blend。"""
        target = filedialog.asksaveasfilename(
            title="保存 .blend 工程",
            defaultextension=".blend",
            filetypes=[("Blender 工程", "*.blend")],
        )
        if not target:
            return

        def work() -> None:
            if not self._prepare_session(None, self._paint_mode_value):
                return
            result = self.session.client().call("save_blend", {"path": target})
            self._log(f"✓ 工程已保存：{result.get('path')}（{int(result.get('bytes', 0)) / 1024:.0f} KB）")

        self._run_in_background("保存工程", work)


    def _on_export(self) -> None:
        """按下拉框选的模式导出：完整导出（重写几何）或仅换贴图（几何不动）。"""
        if self._current_export_mode() == EXPORT_MODE_TEXTURE:
            self._export_texture()
        else:
            self._export_model()


    def _export_model(self) -> None:
        """完整导出：把当前场景交给 Blender 重新生成一份 GLB。先提示代价，再选路径。"""
        confirmed = messagebox.askokcancel(
            "完整导出会重写几何",
            "导出会把整个场景重新生成一遍：重排顶点顺序、重算法线、重新压缩贴图，\n"
            "结果与原始 GLB 不再逐字节相同（形体细节可能随之变化）。\n\n"
            "如果只是想在 Blender 里画贴图、保留原来的几何，请把导出按钮右边的\n"
            "下拉框改成「仅贴图（几何不动）」。\n\n继续完整导出吗？",
            icon="warning",
        )
        if not confirmed:
            return
        target = filedialog.asksaveasfilename(
            title="导出 GLB",
            defaultextension=".glb",
            filetypes=[("glTF 二进制", "*.glb")],
        )
        if not target:
            return

        def work() -> None:
            if not self._prepare_session(None, self._paint_mode_value):
                return
            result = self.session.client().call("export_glb", {"path": target})
            self._log(
                f"✓ 已导出：{result.get('path')}（{int(result.get('bytes', 0)) / 1024 / 1024:.2f} MB）"
            )

        self._run_in_background("导出 GLB（模型+贴图）", work)


    def _export_texture(self) -> None:
        """仅贴图导出：把改好的贴图换回原始 GLB，几何一个字节不动。

        为什么必须有「原始 GLB」：这个模式的全部价值就是不重新生成几何，
        底稿只能是一份既有文件 —— 本会话刚导入过就用它，否则让用户挑。

        新贴图从哪里来：
          Blender 连着 → 直接让 Blender 把材质里的贴图存成 PNG（画好的像素只在这里）
          Blender 没开 → 退回到「从磁盘选一张改好的图片」
        """
        source = self._source_glb()
        if source is None:
            return
        try:
            slots = glb_texture.read_slots(source)
        except Exception as error:  # noqa: BLE001  读文件可能因权限 / 损坏失败
            self._log(f"✗ 读不了 {source.name}：{error}")
            return
        if not slots:
            self._log(
                f"✗ {source.name} 没有内嵌贴图，这个模式下没有可替换的对象；"
                "请改用「模型+贴图（完整导出）」。"
            )
            return
        slot = glb_texture.pick_base_color(slots) or slots[0]
        self._log(f"底稿：{source.name}")
        self._log(f"目标槽位：{slot.describe()}")

        connected = self._status_value.startswith("●")
        texture_path: Path | None = None
        if not connected:
            self._log("未连接 Blender，改为从磁盘选一张改好的贴图。")
            chosen = filedialog.askopenfilename(
                title="选择改好的贴图（PNG / JPG）",
                filetypes=[("图片", "*.png *.jpg *.jpeg"), ("所有文件", "*.*")],
            )
            if not chosen:
                return
            texture_path = Path(chosen)

        target = filedialog.asksaveasfilename(
            title="导出 GLB（仅替换贴图，几何不动）",
            defaultextension=".glb",
            initialdir=str(source.parent),
            initialfile=f"{source.stem}_tex.glb",
            filetypes=[("glTF 二进制", "*.glb")],
        )
        if not target:
            return
        output = Path(target)
        if output.resolve() == source.resolve():
            self._log("✗ 输出不能覆盖原始 GLB：覆盖后就没有原始几何可回退了，请换个文件名。")
            return

        def work() -> None:
            if texture_path is not None:
                blob = texture_path.read_bytes()
                origin = f"文件 {texture_path.name}"
            else:
                blob, origin = self._painted_texture(slot)
            report = glb_texture.patch_textures(source, output, {slot.index: blob})
            for line in report.lines(origin):
                self._log(line)

        self._run_in_background("导出 GLB（仅贴图）", work)


    def _source_glb(self) -> Path | None:
        """「仅贴图」导出的底稿：本会话导入过的优先，否则让用户选一份。"""
        if self.source_glb is not None and self.source_glb.is_file():
            return self.source_glb
        chosen = filedialog.askopenfilename(
            title="选择要打补丁的原始 GLB（几何取自这份文件）",
            filetypes=[("glTF 二进制", "*.glb"), ("所有文件", "*.*")],
        )
        if not chosen:
            return None
        return Path(chosen)


    def _painted_texture(self, slot: glb_texture.TextureSlot) -> tuple[bytes, str]:
        """从正在编辑的 Blender 会话里取贴图像素。**必须在工作线程调用**。

        挑选规则见模块级 `pick_image_for_slot`（角色一致 → 绘制画布 → 唯一那张）。
        """
        work_dir = Path(tempfile.mkdtemp(prefix="blenderglb-texture-"))
        result = self.session.client(timeout_s=60.0).call("export_images", {"dir": str(work_dir)})
        images = list(result.get("images") or [])
        chosen = pick_image_for_slot(images, slot)
        if chosen is None:
            raise BridgeError(
                "Blender 里没有可导出的贴图：场景里可能没导入模型，或材质没有图片节点。"
                "可以先导入模型再画，或改用磁盘上的图片文件。"
            )
        if not (set(slot.roles) & set(chosen.get("roles") or [])):
            self._log("提示：Blender 里没有与目标槽位角色一致的贴图，改用当前绘制画布 / 唯一那张。")

        blob = Path(str(chosen["path"])).read_bytes()
        label = f"Blender 贴图 {chosen['name']}（{chosen['width']}×{chosen['height']}"
        if chosen.get("is_paint_canvas"):
            label += "，当前绘制画布"
        label += "）"
        return blob, label


# ---------------------------------------------------------------- 命令行自检


def _cli_selftest(argv: list[str]) -> int:
    """不带窗口地跑一遍「启动 → ping → 存 .blend → 导出 → 校验魔数」。

    为什么打包后还要留着这个入口：`--noconsole` 的 exe 起不来时没有任何提示，
    用户只能看到「双击没反应」。它把结果写进日志文件，是本机排查的唯一抓手，
    也是我验证「冻结后的 exe 能不能找到解包出来的桥接脚本」的手段。
    """
    def emit(text: str) -> None:
        "同时写日志文件与（若存在的）标准输出。"
        write_log_file(text)
        try:
            print(text, flush=True)
        except (OSError, ValueError):
            pass

    blender = Path(_arg_value(argv, "--blender") or "")
    model = Path(_arg_value(argv, "--glb") or "")
    config = AppConfig()
    config.load()
    if not blender.is_file():
        detected = detect_blender(config)
        blender = Path(detected) if detected else blender
    if not blender.is_file():
        emit("✗ [selftest] 找不到 blender.exe，给 --blender <路径>")
        return 1
    if not model.is_file():
        emit("✗ [selftest] 找不到模型，给 --glb <路径>")
        return 1

    session = BlenderSession(free_port(), uuid.uuid4().hex, emit)
    emit(f"[selftest] blender={blender}")
    try:
        if not session.launch(blender, model, paint=False):
            emit("✗ [selftest] 启动或连接失败")
            return 1
        info = session.ping() or {}
        emit(f"[1/4] ping OK blender={info.get('blender')} objects={info.get('objects')}")

        work_dir = Path(tempfile.mkdtemp(prefix="blenderglb-selftest-"))
        saved = session.client().call("save_blend", {"path": str(work_dir / "selftest.blend")})
        emit(f"[2/4] save_blend OK bytes={saved.get('bytes')}")

        exported = session.client().call("export_glb", {"path": str(work_dir / "selftest.glb")})
        glb_path = Path(str(exported.get("path")))
        magic = glb_path.read_bytes()[:4]
        if magic != b"glTF":
            emit(f"✗ [selftest] 导出文件魔数不对：{magic!r}")
            return 1
        emit(f"[3/4] export_glb OK bytes={exported.get('bytes')} magic=OK")

        # 第 4 步：贴图导出链路。这是「仅贴图」模式的 Blender 侧，
        # 只验「能不能把材质贴图存成 PNG」，替换本身由 --texsmoke 在无 Blender 情况下验。
        images = session.client(timeout_s=60.0).call("export_images", {"dir": str(work_dir / "images")})
        records = list(images.get("images") or [])
        names = "、".join(str(r.get("name")) for r in records[:3])
        emit(f"[4/4] export_images OK {len(records)} 张 {names}")
        if not records:
            emit("⚠ [selftest] 这张模型没有可导出的贴图：--texsmoke 无法覆盖，请换一个带贴图的模型")
        emit(f"✓ [selftest] 全部通过，产物目录 {work_dir}")
        return 0
    except BridgeError as error:
        emit(f"✗ [selftest] {error}")
        return 1
    finally:
        process = session.last_process
        if process is not None and process.poll() is None:
            process.terminate()


def _cli_texture_smoke(argv: list[str]) -> int:
    """只验「仅贴图」这条导出链：读槽位 → 拿新贴图 → 替换 → 校验几何未变。

    两种跑法：
      --png <图片>  不启动 Blender，纯文件替换（打完包也能在没 Blender 的机器上验）
      不给 --png     真启动 Blender、导入模型、让桥接把贴图存成 PNG（验 Blender 侧）

    判据（任一不满足就退出码 1）：
      * 输出文件以 `glTF` 魔数开头
      * `patch_textures` 逐 accessor 比对通过（几何 / UV 没动）
      * 输出里那一张贴图的字节数等于新贴图的字节数（确实换进去了）
    """
    def emit(text: str) -> None:
        "同时写日志文件与（若存在的）标准输出。"
        write_log_file(text)
        try:
            print(text, flush=True)
        except (OSError, ValueError):
            pass

    source = Path(_arg_value(argv, "--glb") or "")
    if not source.is_file():
        emit("✗ [texsmoke] 找不到模型，给 --glb <路径>")
        return 1
    output = Path(_arg_value(argv, "--out") or (Path(tempfile.mkdtemp(prefix="blenderglb-texsmoke-")) / f"{source.stem}_tex.glb"))

    try:
        slots = glb_texture.read_slots(source)
    except Exception as error:  # noqa: BLE001  自检必须把异常变成结论
        emit(f"✗ [texsmoke] 读槽位失败：{error}")
        return 1
    if not slots:
        emit(f"✗ [texsmoke] {source.name} 没有内嵌贴图")
        return 1
    slot = glb_texture.pick_base_color(slots) or slots[0]
    emit(f"[texsmoke] {source.name} → 目标槽位 {slot.describe()}")

    png = _arg_value(argv, "--png")
    blob: bytes | None = None
    origin = ""
    if png:
        path = Path(png)
        if not path.is_file():
            emit(f"✗ [texsmoke] 找不到贴图：{path}")
            return 1
        blob, origin = path.read_bytes(), f"文件 {path.name}"
        emit("[texsmoke] 用 --png 给的图片，不启动 Blender")
    else:
        blender = Path(_arg_value(argv, "--blender") or "")
        if not blender.is_file():
            detected = detect_blender(AppConfig())
            blender = Path(detected) if detected else blender
        if not blender.is_file():
            emit("✗ [texsmoke] 找不到 blender.exe，给 --blender <路径> 或改用 --png")
            return 1
        session = BlenderSession(free_port(), uuid.uuid4().hex, emit)
        try:
            if not session.launch(blender, source, paint=False):
                emit("✗ [texsmoke] 启动或连接失败")
                return 1
            work_dir = Path(tempfile.mkdtemp(prefix="blenderglb-texsmoke-src-"))
            result = session.client(timeout_s=60.0).call("export_images", {"dir": str(work_dir)})
            images = list(result.get("images") or [])
            chosen = pick_image_for_slot(images, slot)
            if chosen is None:
                emit(f"✗ [texsmoke] Blender 里找不到角色为 {sorted(slot.roles)} 的贴图（共 {len(images)} 张）")
                return 1
            blob = Path(str(chosen["path"])).read_bytes()
            origin = f"Blender 贴图 {chosen['name']}（{chosen['width']}×{chosen['height']}）"
            emit(f"[texsmoke] 从 Blender 取到 {chosen['name']}（{chosen['bytes']} 字节）")
        finally:
            process = session.last_process
            if process is not None and process.poll() is None:
                process.terminate()
        if blob is None:
            emit("✗ [texsmoke] 没拿到贴图")
            return 1

    try:
        report = glb_texture.patch_textures(source, output, {slot.index: blob})
    except glb_texture.TexturePatchError as error:
        emit(f"✗ [texsmoke] 替换失败：{error}")
        return 1
    for line in report.lines(origin):
        emit(f"       {line}")

    if output.read_bytes()[:4] != b"glTF":
        emit("✗ [texsmoke] 输出文件魔数不对")
        return 1
    slots_after = glb_texture.read_slots(output)
    patched = next((item for item in slots_after if item.index == slot.index), None)
    if patched is None or patched.byte_length != len(blob):
        emit(f"✗ [texsmoke] 输出里的贴图没换成新字节：{patched.byte_length if patched else '缺失'}")
        return 1
    emit(f"✓ [texsmoke] 通过：{output}（几何校验 {report.accessors_verified} 个 accessor）")
    return 0


def _arg_value(argv: list[str], name: str) -> str | None:
    """取 `--name value` 形式的值；没有就返回 None。"""
    if name in argv:
        index = argv.index(name)
        if index + 1 < len(argv):
            return argv[index + 1]
    return None


def _gui_smoke(argv: list[str]) -> int:
    """两种窗口级冒烟，共用同一套判定：

    `--guismoke`              建窗口 → 调「启动」回调 → 等桥接连上
    `--opensmoke <glb>`       走完整的「双击 .glb」路径：窗口带 pending_open 起来，
                              等 Blender 起来且场景里**真有网格**才算通过

    为什么不用模拟鼠标点击来验证：窗口位置、DPI、前后台顺序都会让坐标偏移，
    失败时无法区分「按钮坏了」和「点歪了」。这里直接调用同一个回调函数或同一个
    构造参数，失败了一定是代码问题。

    用 `--selftest` 验「进程 + 桥接」，用本入口验「窗口 + 按钮 / 文件关联」，三者互补。
    """
    blender = Path(_arg_value(argv, "--blender") or "")
    if not blender.is_file():
        detected = detect_blender(AppConfig())
        blender = Path(detected) if detected else blender
    if not blender.is_file():
        write_log_file("✗ [guismoke] 找不到 blender.exe，给 --blender <路径>")
        return 1

    open_path = _arg_value(argv, "--opensmoke")
    pending = Path(open_path) if open_path else None
    if pending is not None and not pending.is_file():
        write_log_file(f"✗ [opensmoke] 找不到模型：{pending}")
        return 1

    root = tk.Tk()
    window = MainWindow(root, pending_open=pending)
    window.blender_path.set(str(blender))

    state: dict[str, object] = {"started": False, "ok": False, "deadline": time.time() + 60.0}

    def step() -> None:
        "每 500 ms 推进一次：`--opensmoke` 由构造参数自动触发，`--guismoke` 手动点按钮。"
        if not state["started"]:
            state["started"] = True
            if pending is None:
                write_log_file("[guismoke] 已触发「启动」按钮回调")
                window._on_launch()
            else:
                write_log_file(f"[opensmoke] 走文件关联路径，自动导入 {pending.name}")
        else:
            info = window.session.ping()
            # pending 模式下必须真有网格：只连上但没导入，等于双击没打开文件
            enough = info is not None and (pending is None or int(info.get("meshes") or 0) > 0)
            if enough:
                state["ok"] = True
                detail = f"meshes={info.get('meshes')}" if info else ""
                write_log_file(f"✓ [smoke] 链路通过 {detail}")
                root.after(200, root.destroy)
                return
            if time.time() > float(state["deadline"]):
                write_log_file("✗ [smoke] 60 秒内没达到预期，见上方日志")
                root.after(200, root.destroy)
                return
        root.after(500, step)

    root.after(300, step)
    root.mainloop()

    process = window.session.last_process
    if process is not None and process.poll() is None:
        process.terminate()
    return 0 if state["ok"] else 1


# ---------------------------------------------------------------- 入口


def _requested_model(argv: list[str]) -> Path | None:
    """从命令行取出要打开的模型路径。

    三种来源都归到这里：
      1. 资源管理器双击 `.glb`（文件关联传 `"%1"`）→ 位置参数
      2. 手动 `BlenderGLB.exe D:\\a.glb` → 位置参数
      3. `--open <路径>` → 显式写法，便于脚本调用与测试

    忽略其它以 `-` 开头的参数（`--selftest` / `--guismoke` 等），
    也不做存在性校验 —— 交给 `_import_path` 报错，那里能写进界面日志。
    """
    positional = [arg for arg in argv[1:] if not arg.startswith("-")]
    if positional:
        return Path(positional[0]).expanduser()
    explicit = _arg_value(argv, "--open")
    if explicit:
        return Path(explicit).expanduser()
    return None


def main() -> None:
    if "--selftest" in sys.argv:
        sys.exit(_cli_selftest(sys.argv))
    if "--texsmoke" in sys.argv:
        sys.exit(_cli_texture_smoke(sys.argv))
    if "--guismoke" in sys.argv or "--opensmoke" in sys.argv:
        sys.exit(_gui_smoke(sys.argv))
    pending = _requested_model(sys.argv)
    root = tk.Tk()
    MainWindow(root, pending_open=pending)
    root.mainloop()


if __name__ == "__main__":
    main()
