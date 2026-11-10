"""窗口级自检：下拉框接线 + 工作线程取贴图（两条都只能靠「真建窗口」验）。

为什么需要它
------------
`app.py` 有两处缺陷在人工点按钮时**看不出来**，只能在这里暴露：

1. 工作线程读了 `tkinter.Variable`（见 `docs/bugs/BUG-0045`）：
   `mainloop()` 在跑时 Tcl 会跨线程 marshalling，静默可用；本脚本主线程跑的是
   `root.update()` 轮询，一旦有人把 `.get()` 写回工作线程就会抛
   `RuntimeError: main thread is not in main loop`。
2. 导出模式下拉框的接线：选「仅贴图」必须走贴图分支、选「模型+贴图」必须走完整导出，
   并且选择要落进配置文件。

第 5 步会真启动 Blender 并导入模型，走的是与「仅贴图」按钮**同一对函数**
（`_prepare_session` + `_painted_texture`），不是测试里另写的版本。

用法：
    python tools/blender-glb/gui_selftest.py [--blender <blender.exe>] [--glb <模型.glb>]

退出码：0 全部通过 / 1 任一步失败。结束时会把 `export_mode` 恢复成默认值，
并关掉自己启动的 Blender 进程。
"""

from __future__ import annotations

import argparse
import sys
import threading
import time
import tkinter as tk
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import app  # noqa: E402

DEFAULT_BLENDER = r"E:\blender-5.4.0-release\blender.exe"
# 必须用**带两张贴图**的模型：只有一张图时「画布指到底色」是必然成立的假阳性
DEFAULT_GLB = r"E:\SpaceTraveler\tools\tripo3d\out\starship\hull\v1_mr.glb"

# 工作线程等 Blender 起来 + 存贴图的最长时间，单位秒
PICK_TIMEOUT_S = 120.0


def _fail(message: str) -> int:
    """打印失败原因并返回非零退出码。"""
    print(f"[FAIL] {message}")
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(description="BlenderGLB 窗口级自检")
    parser.add_argument("--blender", default=DEFAULT_BLENDER)
    parser.add_argument("--glb", default=DEFAULT_GLB)
    args = parser.parse_args()

    blender = Path(args.blender)
    model = Path(args.glb)
    for required in (blender, model):
        if not required.is_file():
            return _fail(f"缺少文件：{required}")

    root = tk.Tk()
    window = app.MainWindow(root)
    root.update()  # 不 update 的话 winfo_x 全是 0，布局判定会假通过

    try:
        # [1] 下拉项与初值
        # cget 在部分 Python 版本返回 Tcl_Obj，直接比字符串会「假失败」，一律先 str() 化
        values = [str(value) for value in window.export_mode_box.cget("values")]
        expected_modes = [app.EXPORT_MODE_LABELS[m] for m in (app.EXPORT_MODE_MODEL, app.EXPORT_MODE_TEXTURE)]
        if values != expected_modes:
            return _fail(f"下拉项不对：{values}，应为 {expected_modes}")
        if str(window.export_mode_box.cget("state")) != "readonly":
            return _fail("下拉框不是只读态，用户能敲进任意文字")
        print(f"[1] 下拉项 OK  {values}")

        # [2] 布局：必须在「导出」按钮右侧
        if window.export_mode_box.winfo_x() <= window.export_button.winfo_x():
            return _fail("下拉框不在「导出 GLB…」右侧")
        print(
            f"[2] 布局 OK  导出按钮 x={window.export_button.winfo_x()} < 下拉框 x={window.export_mode_box.winfo_x()}"
        )

        # [3] 分派：两种模式必须各走各的分支
        calls: list[str] = []
        window._export_model = lambda: calls.append("model")          # type: ignore[method-assign]
        window._export_texture = lambda: calls.append("texture")      # type: ignore[method-assign]
        window.export_mode_var.set(app.EXPORT_MODE_LABELS[app.EXPORT_MODE_TEXTURE])
        window._on_export()
        window.export_mode_var.set(app.EXPORT_MODE_LABELS[app.EXPORT_MODE_MODEL])
        window._on_export()
        if calls != ["texture", "model"]:
            return _fail(f"「导出」分派错误：{calls}，应为 ['texture', 'model']")
        print(f"[3] 分派 OK  {calls}")

        # [4] 选择要落盘：下次启动还得是同一个模式
        window.export_mode_var.set(app.EXPORT_MODE_LABELS[app.EXPORT_MODE_TEXTURE])
        window._on_export_mode_change()
        saved = app.AppConfig()
        saved.load()
        if saved.export_mode != app.EXPORT_MODE_TEXTURE:
            return _fail(f"配置没记住导出模式：{saved.export_mode}")
        print(f"[4] 配置持久化 OK  export_mode={saved.export_mode}")

        # [5] 工作线程取贴图：BUG-0045 的锁。主线程只 update()，不进 mainloop
        window.blender_path.set(str(blender))
        result: dict[str, object] = {}

        def work() -> None:
            try:
                # paint=True：与用户勾了「绘制模式」后点「仅贴图导出」同一条路径
                result["ready"] = window._prepare_session(model, True)
                slots = app.glb_texture.read_slots(model)
                slot = app.glb_texture.pick_base_color(slots) or slots[0]
                blob, label = window._painted_texture(slot)
                result["label"] = label
                result["bytes"] = len(blob)
                result["mime"] = app.glb_texture.sniff_mime(blob)
            except Exception as error:  # noqa: BLE001  自检要把异常变成结论
                result["error"] = f"{type(error).__name__}: {error}"

        thread = threading.Thread(target=work, daemon=True)
        thread.start()
        deadline = time.time() + PICK_TIMEOUT_S
        while thread.is_alive() and time.time() < deadline:
            root.update()
            time.sleep(0.05)
        thread.join(timeout=5)

        if "error" in result:
            return _fail(f"工作线程取贴图失败：{result['error']}")
        if not result.get("ready"):
            return _fail("Blender 没连上（_prepare_session 返回 False）")
        if not result.get("bytes"):
            return _fail("取到的贴图是空的")
        print(
            f"[5] 工作线程取贴图 OK  {result.get('label')} "
            f"{result.get('bytes')} 字节 {result.get('mime')}"
        )

        print("\n全部通过")
        return 0
    finally:
        process = window.session.last_process
        if process is not None and process.poll() is None:
            process.terminate()
        # 恢复默认模式，别把测试选择留给用户
        window.export_mode_var.set(app.EXPORT_MODE_LABELS[app.EXPORT_MODE_MODEL])
        window._on_export_mode_change()
        root.destroy()


if __name__ == "__main__":
    sys.exit(main())
