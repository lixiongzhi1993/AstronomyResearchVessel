# BUG-0094：没有飞行会话时调试指令永远排队（`shot.py --hide-panels` 静默失效）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（组合根每帧无条件 `drainDebugCommands()`） |
| 复现次数 | 1（2026-11-14，截图取证时发现） |
| 影响模块 | `debug/command`（局域网指令通道）+ `content`（帧循环）+ `tablet`（编辑器宿主） |
| 回归锁 | 无 JVM 锁（要真发 HTTP 才触发）；判据见 §6，一条命令即可复测 |
| 相关文档 | KB **C60**；审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §10.2；截图姿势 [`.cursor/skills/emulator-screenshot/SKILL.md`](../../.cursor/skills/emulator-screenshot/SKILL.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 指令没反应 / 点了没反应 / `已排队` / `pending=1` / `pending` 只增不减 | HTTP 回包一直是"已排队，下一帧执行" |
| `shot.py --hide-panels` 面板还在 / 截图里挡着一大块 | 取证时最常见的表象 |
| `panel hide` / `tablet hide` / `hud hide` / `status` 全部无效 | 所有指令都无效，不只是某一个 |
| `无飞行会话` / `船头(宇宙)=无飞行会话` | 触发条件：进了场景但还没起飞 |

**可观察的行为**：刚通过「调试：进入场景」进到空间场景（日志有 `STAGE-OPEN` / `STARMAP:` / `HUD:`），
此时发调试指令，HTTP 回 `ok: …（已排队，pending=1，下一帧执行；本次未在 1800 ms 内执行）`，
连续再发两条会看到 `pending=2`、`pending=3`；`logcat -s SpaceTraveler` 里只有
`DEBUG-CMD: 收到「…」→ 已排队`，**从来没有** `DEBUG-CMD: 执行「…」→`。

**不成立的行为**（排除误解）：

- 不是端口 / 转发问题：`adb forward` 正常，`help` 能回（`help` 不走 inbox）。
- 不是指令解析失败：回包是 `ok:` 而不是 `error: …`。
- 不是应用卡死：日志、星表加载、截图都在动，`PxrMetric` 显示 48–53 fps。

## 2. 复现条件

- 环境：模拟器（Emulator 6.2.1 / Pico AVD），debug 包。
- 前置：`adb shell am start -n com.spacetraveler/.platform.LaunchActivity` → 点「调试：进入场景」，
  **不要**起飞（不要发 `tier` / `arrival` / 点平板上的飞行图标）。
- 步骤：`adb forward tcp:8766 tcp:8766` → `python tools/debug/send-command.ps1 "hud hide"`。
- 必现（3/3）。

## 3. 根因

两段代码各自都对，组合起来就死：

1. `PortholeEditorHost.advanceFlight(deltaSeconds)` **第一行**调 `drainDebugCommands()`，
   也就是说指令只在飞行帧循环里执行；
2. `content/UniverseStage.kt` 的帧循环是 `LaunchedEffect(editor.flight) { if (editor.flight == null) return@LaunchedEffect … }`
   —— **没有飞行会话就没有帧循环**，`advanceFlight` 一次都不会被调，inbox 永远不被取。

而"收起面板再截图"是本项目取证的标准姿势（`shot.py --hide-panels`），
进场景后默认状态恰恰是**没有飞行会话**，于是取证脚本静默失效：截图仍然成功，只是面板没被收起。

## 4. 修复

- `UniverseStage`：帧循环改为 `LaunchedEffect(Unit)` 常驻；每帧先 `editor.drainDebugCommands()`，
  再 `if (editor.flight != null) { advanceFlight(...) ; followEye(...) }`。没有飞行会话时不推进动力学、不跟眼。
- `PortholeEditorHost.drainDebugCommands()`：`private` → `fun`（组合根要在飞行会话之外调用），
  注释写明"曾经只有 `advanceFlight` 调它"的成因。

**不变式**：*任何一帧，只要组合根还活着，`DebugCommandInbox` 里排队的指令都会被取走执行*——
与有没有飞行会话无关。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 进场景（无飞行会话）后发 `status` | 立刻回 `ok: status` + `失败：飞行会话还没建好（场景未就绪）`（这是**执行**后的业务回执，不再是"已排队"） | `模拟器已验证` |
| 同状态发 `hud hide` | 立刻回 `隐藏 HUD 面板 …`，不再 pending | `模拟器已验证` |
| 随后用 `tablet hide/show`、`hud expand` 做截图 A/B | 指令逐条生效（`tablet` 那对差 51.22% 像素） | `模拟器已验证` |
| `assembleDebug` / `testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |

## 6. 复测清单

1. 装 debug 包 → 进场景 → **不起飞** → `send-command.ps1 "hud hide"`：回包必须是执行结果，不能含"已排队"。
2. `logcat -s SpaceTraveler | Select-String "DEBUG-CMD: 执行"` 必须出现对应那一行。
3. 起飞后再发一次同样的指令：仍然生效（帧循环没有因为 key 换成 `Unit` 而重复启动）。

## 7. 踩坑教训

- **"通道可用"要分两步验**：能收到请求 ≠ 请求会被执行。回包里的 `pending=N` 是唯一可靠信号，
  不能只看 `ok:`。
- 取证脚本"静默降级"最危险：`--hide-panels` 失败时不报错，只是画面里多一块面板，
  而人眼会把它当成"场景内容"。
- **如果只能留一句**：任何"下一帧执行"的调试通道，都要有一个**不依赖业务状态**的驱动源，
  否则它的可用性会绑在最不该绑的那个状态上（这里是"有没有起飞"）。
