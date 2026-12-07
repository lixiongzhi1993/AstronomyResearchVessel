# 修改报告：传送门紫幕判据与超时、穿行消抖锚点

- 日期：2026-12-02
- 触发：自查（`board` 回舱时紫幕盖住已画好的世界；地表侧 `door walk 2.6` 走完不传送）
- 影响面：设计（R10 的"就绪"口径与超时数值、R5 的跨越判定口径）· 代码（`portal`、`surface`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求口径细化（R10） | 「窗内内容就绪」= 地形槽位池建满（`TerrainSurfaceRig.isReady = pool.isFull`） | 「窗内内容就绪」= 计划块里至少 `TerrainTakeoverGate.requiredResidentChunks(计划)`（= `min(9, 计划)`）块**已上屏** | [BUG-0239](../bugs/BUG-0239-portal-curtain-covers-ready-world.md)；`T3-TILED 在画=14` 时 `isReady` 仍为 false |
| 2 | 数值（R10） | 紫幕超时 `8.0 s` | 紫幕超时 `30.0 s` | 模拟器实测内容可看约 `21 s`（`T3-POOL` 3.7 s + 前 9 块），`8.0 s` 提前 13 s 放弃 |
| 3 | 判定口径（R5） | 跨越判定用**紧邻上一帧**采样当基准 | 用**锚点**（只有离开 `±2 cm` 消抖带的采样才前移） | [BUG-0240](../bugs/BUG-0240-traversal-swallowed-in-hysteresis-band.md)；走路每帧 ≈ 2 cm 必然命中带 |
| 4 | 注释 | 紫幕"就绪后 `0.45 s` 淡出" | `0.8 s`（与 `FADE_SECONDS` 一致） | 原注释与常量不符 |

## 2. 每条变更的展开

### 2.1 R10：「就绪」按"洞里能看"，不按"槽位建满"

- **原来的设计**（[`plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) §5 / §19、
  [`changes/2026-12-02-paired-portal-closeout.md`](2026-12-02-paired-portal-closeout.md) §2.3）：
  紫幕由「就绪事件」驱动，组合根把 `TerrainSurfaceRig.isReady` 当就绪位。
- **新的设计**：新增 `TerrainSurfaceRig.apertureContentReady`：
  每帧记下 `TerrainStreamTick.residentChunkCount` / `wantedChunkCount`，
  再复用 `TerrainTakeoverGate.canTakeOver`（计划块里至少 9 块上屏；计划 < 9 时按计划数）。
  组合根改喂它。**不另立第二套阈值**：这条门槛已经是项目里"窗外不许是空的"判据（BUG-0129）。
- **为什么改**：`pool.isFull` 是"64 个槽位都建完"的装配读数，与"洞里能不能看"无关。
  实测 `T3-TILED … 在画=14` 的同几秒里 `isReady` 仍为 `false`，紫幕一直盖到超时；
  修复后同一路径 `窗内内容就绪（等了 21.99s）—— 紫幕开始淡出`。
- **影响**：`portal/PortalLoadingCurtain.kt` 的 `TIMEOUT_SECONDS`、`tablet/PortholeEditorHost.kt` 的一行、
  `surface/adapter/TerrainSurfaceRig.kt` 的新增读数；`PortalLoadingCurtainTest` 用常量，语义不变。
- **没覆盖的**：换 Stage 后重建整套地形 rig 的 21 s 冷启动（属 `surface` 世界交接），本轮不动。

### 2.2 R10：超时 `8.0 s → 30.0 s`

- **原来的设计**：`8.0 s`（施工图 §12：「内容侧建网格约 `1 s`，留 8 倍余量」）。
- **新的设计**：`30.0 s`（实测 21 s 的 1.4 倍）。超时仍只是最后兜底：正常路径由 2.1 的就绪事件淡出。
- **为什么改**：那份估算漏了 `T3-POOL` 的槽位装配（实测 3.7 s / 64 槽）与其后前 9 块上屏。
  实测时间线 `03:01:10.4 紫幕亮 → 03:01:23.3 槽位建满 → 03:01:31.7 在画≥9`。
- **影响**：R10 的超时日志文案变成 `等待超过 30.0s`；`design/egress.md`、两份 plan、需求索引同步。
- **没覆盖的**：真机时间线未量；若真机更快，可再收，但不得回到 8 s（模拟器已证不足）。

### 2.3 R5：跨越判定用"锚点"

- **原来的设计**（[`portal/PortalTraversal.kt`](../../app/src/main/java/com/spacetraveler/portal/PortalTraversal.kt) KDoc）：
  「上一帧明确在某一侧（超出消抖带）才允许判跨越」，代价写作「人恰好停在带里漏一次」。
- **新的设计**：`DoorTickResult` 增加 `anchor`——只有 `|偏移| > 2 cm` 的采样才前移锚点；
  舱内门与舱外门都存锚点（`lastSample = step.anchor` / `lastDoorSample = step.anchor`）。
  判据本身不变（仍然要求"基准采样在带外"），变的只是**拿哪一帧当基准**。
- **为什么改**：那条"代价"低估了频率。1.2 m/s、60 fps 走路每帧前进 ≈ 2 cm，`±2 cm` 的带必然被命中，
  于是"走路穿门"几乎必漏一次传送。模拟器对照：`door walk 2.6`（步长 0.1 m，必落 `0.000`）走完不传送，
  `door walk 2.65` 能穿。修复后 `2.6` 也能穿（`偏移 +0.100→-0.100m`）。
- **影响**：`portal/PortalDoorTick.kt`（新增字段 + 判定）、`portal/adapter/CabinPortalRig.kt`、
  `surface/adapter/SurfaceWorldRig.kt`；`PortalDoorTickTest` 新增 2 例（9 例全过）。
- **没覆盖的**：绕弧跑过门洞时的插值偏差（按直线假设，`未验证`）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/BUG-0239`](../bugs/BUG-0239-portal-curtain-covers-ready-world.md)（新） | 紫幕判据 + 超时：现象 / 根因 / 修复 / 不变式 / 验证 / 复测清单 |
| [`bugs/BUG-0240`](../bugs/BUG-0240-traversal-swallowed-in-hysteresis-band.md)（新） | 消抖带吞跨越：同上 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加两行 |
| [`design/egress.md`](../design/egress.md) §模块表 | R10 的超时改成 `30.0 s`、就绪判据写清楚 |
| [`plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) | §S2 的超时值与判据行；§19 追加本轮修正 |
| [`plans/2026-11-30-paired-portal-verification.md`](../plans/2026-11-30-paired-portal-verification.md) | P6 / R10 行改成"就绪门槛 + `30.0 s` 兜底" |
| [`requirements/index.md`](../requirements/index.md) 行 55 | R10 的数值与判据同步 |
| [`handover/handoff-2026-12-02-paired-portal.md`](../handover/handoff-2026-12-02-paired-portal.md) | 新增"本轮修正"小节与新的复测判据 |
| [`index/files.md`](../index/files.md) / [`index/modules.md`](../index/modules.md) | `PortalLoadingCurtain` 的探针从 `8秒超时` 改为"就绪门槛 / `30 s` 兜底"；`PortalDoorTick` 探针补"锚点" |

历史记录 [`changes/2026-12-02-paired-portal-closeout.md`](2026-12-02-paired-portal-closeout.md)
里的 `8.0 s` **保留原样**（它记的是当时的施工结果），以本报告为最新口径。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "com.spacetraveler.portal.*"` | `PortalDoorTickTest` 9 例、`PortalLoadingCurtainTest` 8 例全过 | JVM 已验证 |
| 模拟器 `board` 回舱 | `窗内内容就绪（等了 21.99s）—— 紫幕开始淡出（R10）` → `紫幕可见=false`，无超时告警 | `模拟器已验证` |
| 模拟器舱内 `door walk 1.6` | `CABIN-DOOR: 穿门 THROUGH …` → `EGRESS: 已交接` → 地表 `舱外门 … 配对=成立` | `模拟器已验证` |
| 模拟器地表 `door walk 2.6` | `SURFACE-WORLD: 穿门 THROUGH … 偏移 +0.100→-0.100m` → `STAGE-SWITCH[穿门]: 回舱开始` | `模拟器已验证` |
| 产品门控 / R7 / R8 回归 | 停靠即建门（无开关）；`door edit cabin` 拒绝回执；`door place` 距离 / 朝向 / 坡度三条拒绝 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

- 换 Stage 重建地形 rig 的 ~21 s 冷启动：要根治得复用上一 Stage 的 rig（属 `surface` 世界交接），
  本轮仅把紫幕改成"跟着真实就绪走"。
- 紫幕盖 21 s 的观感（是否太久）需要人眼 / 真机复核；数值上已与内容就绪同刻。
- 锚点跨多帧后插值点的绕弧误差：`未验证`，当前按直线假设。
