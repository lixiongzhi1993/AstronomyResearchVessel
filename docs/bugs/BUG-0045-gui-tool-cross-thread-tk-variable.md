# BUG-0045：工具窗口「启动 / 导出」在非 mainloop 环境下必崩：`main thread is not in main loop`

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-06 |
| 最后更新 | 2026-11-06 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tools/blender-glb`（工具，非 app） |
| 回归锁 | `python tools\blender-glb\gui_selftest.py` 第 5 步（工作线程真跑 `_prepare_session` + `_painted_texture`，主线程只 `update()`）；另加 `BlenderGLB.exe --guismoke` / `--opensmoke` / `--selftest` 三个退出码 |
| 相关文档 | [修改报告：仅贴图导出](../changes/2026-11-06-glb-texture-export-mode.md) |

## 1. 现象（关键词优先，写用户原话）

> **本轮没有用户原话**：属于自查发现（写「仅贴图」导出的测试脚本时第一次跑就崩）。

| 关键词 | 说明 |
| --- | --- |
| `main thread is not in main loop` | 异常原文 |
| `RuntimeError` | 异常类型 |
| `blender_path.get()` / `paint_mode.get()` | 出问题的读取点 |
| 双击没反应 | 用户在界面上可能看到的表现（异常被 `--noconsole` 吞掉，进程直接退出） |

**可观察的行为**：

- 用脚本（主线程只跑 `root.update()` 轮询、没有 `mainloop()`）构造 `MainWindow`，
  再在后台线程调 `_prepare_session()` → 立刻抛 `RuntimeError: main thread is not in main loop`。
- 在 normal GUI（`mainloop()` 在跑）下不抛，因此**人工点按钮时看不出来**。

**不成立的行为**（用来排除误解）：

- 不是 Blender 启动失败：异常发生在起进程之前，读控件的那一行。
- 不是端口 / token 问题：`--guismoke` 在这种崩法下会直接退出 1，日志里没有任何一行。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Windows 11 Build 26200 / Python 3.13 / tkinter |
| 前置 | 构造 `MainWindow` 后主线程**不在** `tkinter.mainloop()` 里（自检脚本、单测、自动化） |
| 步骤 | 1. `root = tk.Tk(); w = MainWindow(root)` 2. 后台线程调 `w._prepare_session(model, False)` |
| 触发概率 | 必现（该前置下 100%） |

## 3. 根因

**一句话**：工作线程里读了 `tkinter.Variable`（`StringVar.get()` / `BooleanVar.get()`），
而 tkinter 只在主线程（且主线程处于 `mainloop()` 时）允许这类调用。

- 根因 A（`tools/blender-glb/app.py:_blender_exe`）：返回 `Path(self.blender_path.get()...)`，
  被 `_prepare_session` 调用，而后者永远跑在 `_run_in_background` 的工作线程里。
- 根因 B（`tools/blender-glb/app.py` 的四个 `work()` 闭包）：`self.paint_mode.get()`
  写在工作线程内部，同样越界。

**为什么以前没发现**：`mainloop()` 在跑时 Tcl 会做跨线程 marshalling，
异常不出现——属于「碰巧能用」。所有既有自检都走 `after()` 回调（主线程）触发，
没有一条从别的线程直接读控件，所以这个约束一直没被踩到。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 界面状态抄成普通字段 `_blender_path_value` / `_paint_mode_value` / `_export_mode_value`，由三条 `trace_add` 在主线程同步 | `app.py:_sync_ui_snapshot` |
| 2 | 工作线程只读这些普通字段 | `app.py:_blender_exe`、各 `work()` 闭包 |

**不变式**（修复后必须一直成立的那句话）：

> 任何跑在 `threading.Thread` 里的代码都不得调用 `tkinter.Variable.get/set`、不得碰控件；
> 工作线程要的状态一律从 `self._*_value` 普通字段读。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 脚本（主线程 `root.update()`，工作线程调 `_prepare_session` + `_painted_texture`） | 修复后返回 `ready=True`、取到 4927922 字节 PNG；修复前抛 `RuntimeError` | `真机已验证`（本机 Windows 实测） |
| 冻结 exe 的 `--guismoke` / `--opensmoke` / `--selftest` / `--texsmoke` | 四条全部退出码 0 | `真机已验证` |

**未验证的部分**：

- 没有在 macOS / Linux 上跑（本项目工具只面向 Windows）。

## 6. 复测清单（每次改这个工具后）

```powershell
# 1) 源码级锁：下拉框接线 + 工作线程取贴图（BUG-0045 只能这样验），退出码必须是 0
python tools\blender-glb\gui_selftest.py --blender <blender.exe> --glb <带两张贴图的模型.glb>

# 2) 冻结后：三条自检，退出码必须是 0
out\BlenderGLB.exe --guismoke --blender <blender.exe>
out\BlenderGLB.exe --opensmoke <模型.glb> --blender <blender.exe>
out\BlenderGLB.exe --selftest --blender <blender.exe> --glb <模型.glb>
```

人工 / 日志判据：

- `gui_selftest.py` 打印 `[5] 工作线程取贴图 OK …` 且不含 `[FAIL]`。
  这一行消失或抛 `RuntimeError: main thread is not in main loop` 就是回归。
- `%APPDATA%\SpaceTraveler\blender-glb-tool.log` 里最后一行是 `✓ [smoke]` / `✓ [selftest]`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「mainloop 在跑时能用」不等于线程安全**。跨线程读 tkinter 变量在正常使用时
   完全静默，只有在自动化 / 自检环境才暴露——恰恰是自检环境最需要它稳定。
2. 这类缺陷不会在人工点按钮时被发现，所以**必须有一条不依赖 `mainloop()` 的测试**。
3. 同一个坑在四个闭包里各写了一遍（复制粘贴传播），修的时候要**全量搜**
   `\.get()` 直到剩下的都确认在主线程。

**如果只能留一句**：工作线程永远读普通字段，不读 `tkinter.Variable`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-06 | 本机 Windows 11 | 主线程不在 `mainloop()` 时后台线程调 `_prepare_session` | —（首次） | — |

## 9. 未决 / 边界

- `self.status_var.get()` 仍在主线程读（`_export_texture` 里判断是否连着 Blender），
  这是合规的；将来若把该方法挪进工作线程，需要一并改成快照字段。
