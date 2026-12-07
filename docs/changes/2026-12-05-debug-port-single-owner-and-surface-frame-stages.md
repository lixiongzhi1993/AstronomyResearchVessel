# 修改报告：调试端口改为进程内单一所有者 + 地表 Stage 帧阶段表

- 日期：2026-12-05
- 触发：全项目审查结论 R10（调试端口两个 Stage 各绑一份，交接时指令会落到旧 Stage）
- 影响面：设计（调试通道架构 / 帧阶段契约）· 代码（`debug/command`、`content`、`tablet`、`frame`）· 缺陷记录 BUG-0187

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 舱内宿主与地表 Stage **各建一个** `DebugCommandServer` 监听 8766；谁先绑上谁是通道 | 套接字由 `DebugCommandChannel`（object）**进程内只绑一次**，Stage 只申请/交还"消费者身份" | 审查 R10；BUG-0187 的根因 A/B |
| 2 | 设计新增 | 无 | `DebugChannelOwnership` 纯状态机：同一时刻最多一个活跃所有者，后来者排队，`release` 时自动晋升；比较用同一性 | 同上（需要可测的顺序语义） |
| 3 | 行为修正 | 交接窗口里指令可能投给即将销毁的 Stage（回执 ok、画面不变） | 每次请求**解析当时**的活跃队列；两者都不活跃时回 `503 交接中` | 同上 |
| 4 | 实现删除 | 地表 Stage `8 × 200 ms` 绑定重试；舱内宿主每帧重试绑端口 | 两者都改成每帧 `claim`（拿到身份即早退）；保留限流失败日志 | 重试只是掩盖症状，且会让两个监听器并存 |
| 5 | 契约新增 | 只有舱内 `FrameStage`（35 段）一张帧阶段表 | 新增 `FrameStageEntry` 公共契约 + `FrameOrder` 通用检查器 + **地表** `SurfaceFrameStage`（16 段） | 审查 R10 后半句："把地表 Stage 的帧阶段也纳入同一张表" |
| 6 | 回归锁 | 端口无纯函数可锁 | `DebugChannelOwnershipTest`（9 条）+ `DebugCommandChannelSingleOwnerTest`（3 条源码锁）+ `SurfaceFrameStageOrderTest`（6 条） | 缺陷知识库"复现 ≤2 次也要能写纯函数就当场补" |

## 2. 每条变更的展开

### 2.1 端口归属：进程内唯一

**原来的设计**（`docs/architecture/debug-command-channel.md` §2 旧版）：

> `DebugCommandServer` 由舱内宿主与地表 Stage 各自创建；地表 Stage 用 8 次 × 200 ms 重试等
> 舱内套接字释放；舱内宿主每帧补一次 `start()`，失败限流打日志。

这条设计的两个后果在审查里被点名：

1. `EADDRINUSE`：两个套接字在交接窗口内必然重叠（KB C15：`SO_REUSEADDR` 不能让两个**同时在监听**
   的套接字共用端口）。缓解手段是重试，**根因没动**；
2. **指令落到错的 Stage**：旧 Stage 还没 `release()`（它还在监听），新指令先被它接走并回 ok，
   然后它才销毁 —— 脚本看到"受理了"，画面却没变。这是重试修不掉的那一半。

**新的设计**：

| 层 | 类型 | 职责 |
| --- | --- | --- |
| 套接字 | `DebugCommandChannel`（object） | 第一次 `claim` 时绑定；**永不**因 Stage 关闭而 close |
| 归属 | `DebugChannelOwnership<T>`（纯类） | `claim / release / activeOwner / waitingOwners / describe`；最多一个活跃，先来先得 |
| 投递 | `DebugCommandServer(sink = { ownership.activeOwner() })` | 每次请求**现取**消费者；空窗期回 503 |

**为什么改**：让"谁在消费"变成**显式状态**而不是"谁先抢到端口"。这样交接只剩一次状态迁移
（旧 release → 新自动晋升），没有套接字生灭，也就不存在重叠窗口。

**影响**：`SurfaceStage` 删掉 `debugServer` 字段、`DEBUG_SERVER_BIND_ATTEMPTS`、
`DEBUG_SERVER_BIND_RETRY_MS`；`PortholeEditorHost` 删掉 `debugCommandServer` 字段，
`close()` 里从 `close()` 改成 `DebugCommandChannel.release(...)`。

**没覆盖的**：没有做"多进程 / 多实例"协商（端口仍是常量 8766）；没有给客户端加 503 自动重试。

### 2.2 地表 Stage 的帧阶段表

**原来的设计**：只有舱内 `FrameStage`（R5 引入）。地表 `SurfaceWorldRig.update` 的顺序
只写在行间注释里（摇杆走 → 形象 → 地形 → 天空 → 阴影 → 遮罩 …）。

**新的设计**：

- `frame/FrameStageEntry.kt`：`interface FrameStageEntry { tracingId; titleZh; why }` +
  `object FrameOrder { firstViolation; missingFrom }` + `FrameOrderViolation<T>`；
  `FrameStageOrder` 变成薄包装（对外 API 不变，`FrameStageOrderTest` 原样通过）；
- `frame/SurfaceFrameStage.kt`：16 段，`DEBUG_CLAIM → DEBUG_DRAIN → SCENE_LOG_TICK →
  EYE_ANCHOR → LOCOMOTION → AVATAR_POSE → GROUND_GLOW → TERRAIN → SKY → SHADOWS → BEACON →
  EXTERIOR_DOOR → SHIP_GEAR → CURTAIN → FRAME_READOUT → SKY_LAYER_PUMP`；
- `SurfaceFrameStageOrderTest`：读 `SurfaceStage.kt` 与 `SurfaceWorldRig.kt` 的源码锚点，
  验证每个锚点唯一、且在函数体内按声明顺序出现（不插运行时打点 —— 地表每帧都在跑，
  16 个切片会实打实花帧时间）。

**为什么改**：这些顺序错误的形态全是"晚一帧"（对齐时错位、影子追不上人、摘遮罩闪一帧），
编译与单测都不会红，只有人眼盯帧才能发现 —— 和 R5 的理由完全一致。

**没覆盖的**：`terrainRig.update` 内部（地形块流式）没有再拆表；那一层的顺序约束以
"帧预算"为主，暂时由 `TerrainTakeoverGate` 与槽位上限约束。

### 2.3 留存策略（重要）

`claim` 是**幂等且可每帧调用**的。两个 Stage 都各有一个 `debugChannelReleased` 标记：
`close()/release()` 之后即使组合根还会多调一帧 `drainDebugCommands()`，也不会把已销毁的
Stage 重新变回活跃消费者（否则指令会投进一个不再推进的队列 —— BUG-0187 的形态）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/debug-command-channel.md` | 结构图加 Channel/Ownership；新增 §2.1 端口归属（含实测时间线）；执行侧补地表 Stage |
| `docs/bugs/BUG-0187-...md` | 加 §4.1 结构性修复、§5.1 验证、新复测判据、边界（503 / 端口不随 Stage 关闭） |
| `docs/review/code-review-2026-12-05.md` | R10 标为已完成，R5 的后半句（地表表）标为已完成 |
| `docs/index/files.md` / `modules.md` | 新增 3 个主源文件的探针；`frame` 模块行补地表表 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测（定向） | `frame.*` + `debug.command.*` 全绿（新增 18 条） | `模拟器已验证` |
| JVM 单测（全量） | `:app:testDebugUnitTest` 全绿 | `模拟器已验证` |
| 模拟器：出舱交接 | `19:47:43.629 交接完成` → `19:47:43.797 地表已接手`（168 ms），套接字全程未断 | `模拟器已验证` |
| 模拟器：回舱交接 | 舱内排队（`端口归属=活跃 排队=1`）→ `交接完成` → `第 3 次 claim 后接手` | `模拟器已验证` |
| 模拟器：`EADDRINUSE` | 两轮 `egress → board` 四段切换，logcat **0 次** | `模拟器已验证` |
| 模拟器：HTTP 连续性 | 450 ms 间隔 24 次轮询全程 200，无连接被拒；出舱后 1.4 s 起由地表回答 | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

## 5. 未决问题

1. **交接窗口内的排队超时**：即将关闭的 Stage 若已停止帧循环，指令会排队到 1.8 s 超时。
   是否要改成"release 时拒绝所有未执行请求"？本轮未做（会改变回执语义），留待脚本侧先重试。
2. **真机套接字行为**：真机上进程内 `ServerSocket` 生命周期预期一致，但未实测。
3. **`SurfaceWorldRig` 内部顺序**（地形块流式 / 槽位上传）还没有表；如果之后出现
   "地形晚一帧"类缺陷，再拆第三张表。
