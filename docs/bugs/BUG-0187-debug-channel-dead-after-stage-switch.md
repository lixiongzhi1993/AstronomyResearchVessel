# BUG-0187：出舱 / 回舱后调试指令全都没响应（指令通道绑不上端口）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-24 |
| 最后更新 | 2026-12-05（结构性修复：端口改为进程内唯一所有者） |
| 状态 | 已修复（模拟器已验证；2026-12-05 结构性收口） |
| 复现次数 | 2（出舱一次、回舱一次，同一根因的两个入口） |
| 影响模块 | `content`（`SurfaceStage` / `UniverseStage`）、`tablet`（`PortholeEditorHost`）、`debug/command` |
| 回归锁 | `DebugChannelOwnershipTest`（纯状态机）+ `DebugCommandChannelSingleOwnerTest`（源码扫描：只许 Channel 构造监听器）；复测判据 = logcat 无 `EADDRINUSE` 且含 `交接完成 / 已接手调试指令通道` |
| 相关文档 | [`design/surface-world.md`](../design/surface-world.md) §5、[`changes/2026-11-24-surface-world-assembly.md`](../changes/2026-11-24-surface-world-assembly.md) |

## 1. 现象（关键词优先，写用户原话）

> **现象原话**：「出舱以后 `send-command.ps1` 报『基础连接已经关闭: 连接被意外关闭』，
> `surface world` / `board` 全发不进去，只能 force-stop 重开。」

| 关键词 | 说明 |
| --- | --- |
| `连接被意外关闭` / `连接失败` | 宿主脚本侧看到的症状 |
| `EADDRINUSE` / `bind failed` | 设备日志里的真实原因 |
| `指令通道启动失败 port=8766` | 舱内宿主的日志串 |
| `指令通道已关闭` | 旧 Stage 迟到的清理日志 |
| `DEBUG-CMD` 无回执 | 指令排队但永远不被执行 |

**可观察的行为**：

- `egress` 受理后切到地表 Stage，第一帧地表日志里出现
  `DEBUG-CMD: 指令通道启动失败 port=8766 -> BindException: bind failed: EADDRINUSE`，
  随后约 0.4 s 才出现旧宿主的 `DEBUG-CMD: 指令通道已关闭`；
- 通道没起来 ⇒ `board` 也发不进去，玩家卡在地表 Stage 只能强杀进程；
- 回舱同理：新宿主 init 时，地表 Stage 的套接字还没释放。

**不成立的行为**：

- 不是 HTTP 客户端问题（`adb forward` 正常，`port 8766` 在设备上确实无人监听）；
- 不是权限问题（同一颗包在舱内时通道正常）；
- 不是"Stage 切换太慢"（等 10 s 后仍连不上，通道不会自己恢复）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554` |
| 前置 | debug 包，已 `landing start` 到 5 m 停靠（T3 贴地带） |
| 步骤 | 1. `send-command.ps1 "egress"`；2. 等 5 s；3. `send-command.ps1 "surface world"` |
| 触发概率 | 必现（Stage 往返走一次就必现一次） |

## 3. 根因

**一句话**：监听套接字的释放**晚于**下一个 Stage 宿主的初始化，而两个宿主都只调一次 `start()`。

- 根因 A（`content/SurfaceStage.kt:startDebugServer`）：地表 Stage 建好后**只**尝试绑定一次。
  实测时间线：地表 Stage `11:18:14.674` 首次绑定失败，舱内宿主 `11:18:14.946` 才打出"已关闭"。
  两者相隔 272 ms ⇒ 先到的那次注定失败。
- 根因 B（`tablet/PortholeEditorHost.kt:startDebugCommandServerIfDebuggable`）：回舱时反向同理。
  `closeStage()` 把地表 Stage 的服务器随组合树销毁，但 `ServerSocket.close()` 到内核真正
  释放 `LISTEN` 状态不是同一时刻（`SO_REUSEADDR` 只在 `TIME_WAIT` 上帮得上忙，
  不能让两个**同时在监听**的套接字共用端口）。

**为什么以前没发现**：这个 bug 只在"两个 Stage 互相切换"时出现，而本项目此前的 Stage
只有 `UniverseStage` 一个入口（启一次、活到底）。出舱是第一次真正的 Stage 往返。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 地表 Stage 绑定改成**带间隔重试**（8 × 200 ms，覆盖实测 0.4 s 的释放延迟） | `content/SurfaceStage.kt` `startDebugServer` |
| 2 | 舱内宿主改成**每帧顺手补一次绑定**（`drainDebugCommands` 开头），成功即停 | `tablet/PortholeEditorHost.kt` `drainDebugCommands` |
| 3 | 失败的日志**限流**（前 3 次 + 每 300 次一行），避免每帧一条日志冲掉取证日志 | `tablet/PortholeEditorHost.kt` `startDebugCommandServerIfDebuggable` |

**不变式**：

> Stage 往返之后 1 s 内，`0.0.0.0:8766` 必须处于监听状态；任一次绑定失败都必须
> 在日志里留一行，且后续帧/重试必须继续尝试，直到成功。

### 4.1 2026-12-05 结构性修复（审查 R10）

上面的"重试"只是让症状不出现，根因仍在：**两个 Stage 各自拥有一个监听器**。审查 R10 指出
它还有第二个后果 —— 交接窗口里指令会落到即将销毁的那一侧（回执 ok、画面不变），
光靠重试解决不了。于是改成"端口进程内唯一所有者"：

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 4 | 套接字由 `DebugCommandChannel`（`object`）**只绑一次**，Stage 关闭时不再 `close()` | `debug/command/DebugCommandChannel.kt` |
| 5 | "谁消费"由 `DebugChannelOwnership` 决定：最多一个活跃所有者，其余排队，`release` 时自动晋升；比较用同一性（`===`） | 同上 |
| 6 | 请求投递改为**每次解析当前活跃队列**；交接空窗期回 `503 交接中`，绝不投给旧 Stage | `DebugCommandServer.handleCommand` |
| 7 | 两个 Stage 删掉自建监听与 8×200 ms 重试，改成每帧 `claim`（拿到身份即早退） | `SurfaceStage` / `PortholeEditorHost` |

**新不变式**：

> 同一进程内 `0.0.0.0:8766` 只有一个 `ServerSocket`，从第一次绑定到最后一次进程退出都不关闭；
> 任何时刻最多一个 Stage 能收到指令；两者都不在时请求得到 503 而不是"回了 ok 但没执行"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | `SURFACE-STAGE: 指令通道第 2 次绑定成功`（第 1 次 `EADDRINUSE`） | `模拟器已验证` |
| 模拟器指令 | 出舱后 `surface world` 有回执（`地形=on 块=36/36 … 就绪=true`），`board` 有回执并真的回到 `Mixed` | `模拟器已验证` |
| 模拟器（同日二次往返） | 回舱方向实测 **第 7 次**才绑上（`指令通道在第 7 次尝试绑上`，随后 `status` 正常回执）⇒ 释放延迟不是固定 200 ms 量级，**只试一次必然永久失联**；重试上限要留足 | `模拟器已验证` |
| 回舱后 | `send-command.ps1 "status"` / `landing status` 正常回执 | `模拟器已验证` |

**未验证的部分**：

- 真机（同一颗包，真机上套接字释放时机可能不同）；`未验证`。
- 连续快速往返 5 次以上是否仍能绑上（本轮只走了一次往返）。

### 5.1 2026-12-05 结构性修复后的验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `DebugChannelOwnershipTest`（9 条：单活跃、幂等 claim、排队晋升、非活跃 release 不影响、同一性比较）+ `DebugCommandChannelSingleOwnerTest`（3 条源码锁） | `模拟器已验证`（同轮全量单测通过） |
| 模拟器日志（出舱方向） | `19:47:43.629 交接完成` → `19:47:43.797 SURFACE-STAGE: 已接手`，间隔 168 ms，套接字全程未断 | `模拟器已验证` |
| 模拟器日志（回舱方向） | `19:48:11.538` 舱内宿主排队（`端口归属=活跃 排队=1`）→ `19:48:12.731 交接完成` → `19:48:12.855 第 3 次 claim 后接手` | `模拟器已验证` |
| 模拟器 `EADDRINUSE` 计数 | 一轮 `egress → board → egress → board` 四段切换，logcat **0 次** | `模拟器已验证` |
| 模拟器 HTTP 连续性 | 24 次 450 ms 间隔轮询全程 `200`，没有一次连接被拒绝；出舱窗口内 `status` 由舱内回答，1.4 s 后由地表回答（`地表 Stage 只处理 board / …`） | `模拟器已验证` |
| 模拟器第二轮回舱 | `board` 受理 → 7 s 内 `status` 由舱内回出完整遥测；`scene objects` 在两侧都正常 | `模拟器已验证` |

**残留（不阻塞）**：Stage 交接窗口内，即将关闭的那一侧若已停止帧循环，指令会排队并在
1.8 s 超时后回"已排队、下一帧执行"。这是"活跃消费者 = 仍在渲染的那个 Stage"的直接后果，
脚本应重试一次（本轮观测到 1–2 次），不是通道故障。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

日志判据（无法 JVM 化）：

- `adb logcat -s SpaceTraveler | Select-String "指令通道"` 必须见到
  `第 2 次绑定成功`（或第 N 次），**不允许**只有"启动失败"而没有"已监听"；
- `.\tools\debug\send-command.ps1 "surface world"` 与 `"board"` 都必须有回执。

2026-12-05 起改为结构性判据（同样在每次 Stage 往返后看）：

- `adb logcat | Select-String "EADDRINUSE"` 必须**为空**（端口不再被两个 Stage 抢）；
- 必须看到一对 `交接完成` + `已接手调试指令通道`（出舱）或 `第 N 次 claim 后接手`（回舱）；
- 两次 `status` 之间不允许出现连接被拒绝（`adb forward` 仍在，socket 从不关闭）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"幂等"不等于"只试一次"**。`start()` 幂等指的是重复调用安全，不是"调用一次就够"。
   在"资源释放有延迟"的场景（套接字、GL 资源、文件句柄）必须把重试写进**帧循环**，
   而不是写在初始化里。
2. **切换链路的失败必须留在日志里**，否则表现是"客户端连不上"，而根因在设备端——
   两个症状隔着 adb，很难联想到一起。
3. 每帧重试的路径**必须限流打日志**，否则会重演 BUG-0183（日志被自己的重试冲掉）。

**如果只能留一句**：凡是跨 Stage 交接的平台资源，初始化失败都要在帧循环里重试，不能只试一次。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-24 | 模拟器 | `egress` → 地表 Stage | —（首次） | — |
| 2 | 2026-11-24 | 模拟器 | `board` → 舱内 Stage | 只修了地表侧，舱内宿主仍只试一次 | 反向路径，同一根因 |

## 9. 未决 / 边界

- 端口是常量 8766；如果将来需要同一台设备上跑两个实例（多用户），要改成会话内协商。
- 通道只在可调试包里启用（`FLAG_DEBUGGABLE`），release 包没有 `INTERNET` 权限，不受影响。
- 套接字**不随 Stage 关闭**（这是修复手段）。因此进程退出前它会一直占着 8766；
  模拟器里 `force-stop` 包后端口立即释放，实测无残留。
- 交接空窗期（两者都不活跃）返回 503 而非 200：脚本若把非 200 当失败，应把 503 视为"重试"。
