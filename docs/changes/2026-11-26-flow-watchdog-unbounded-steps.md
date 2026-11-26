# 修改报告：卡滞看门狗改成「按动作令牌计时 + 无界令牌不监控」

- 日期：2026-11-26
- 触发：自查（交接 §14.3 第 2 项）+ 模拟器实跑回填（`docs/design/log-probe-system.md` §7.1）
- 影响面：设计（探针判据）· 代码（`trace`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 判定口径 | 停留计时从**进入该段**算起，段内 `step` 变化不重置 | 计时从**当前动作令牌**算起：同令牌重复不重置、令牌变化重置 | `WAIT_MATCH`（等剩余航程，实测 79–80 s）与 `TICK`（窗口心跳，每秒一行）量级完全不同，共用一份预算必然误报 |
| 2 | 上限数值 | `WARP_WINDOW` = 15 s | 120 s | 窗口冻结等目标天体预加载实测 76 s（KB C86），1.6 倍 |
| 3 | 无界令牌 | 无此概念 | `END` / `WAIT_LOAD` / `WAIT_MATCH` 不判卡滞 | `END` 之后没有自动阶段（等玩家）；`WAIT_LOAD` 等预加载 73 s、`WAIT_MATCH` 等剩余航程 79 s，与 `WARP_TRANSIT` 同类 |
| 4 | 回归锁 | `FlowWatchdogTest` 11 例 | 15 例：新增「令牌变化从新令牌起算」「无界令牌不判卡滞」「窗口上限盖住实测冻结时长」「无界令牌表的口径」 | `bug-knowledge-base.mdc` §三 |

## 2. 每条变更的展开

### 2.1 计时单位从"整段"改成"动作令牌"

**原来的设计**（`log-probe-system.md` §3 原文）：

> 段内 `step` 变化**不重置**计时（`WARP_WINDOW` 每秒一个 `TICK` 不该让窗口永远"刚开始"）。

**新的设计**：

- 阶段变化 → 重新计时（不变）；
- 同一令牌重复（每秒 `TICK`）→ **不**重置（保留旧行为，这是防"永远刚开始"的那一条）；
- 令牌**变化**（`WAIT_LOAD → WAIT_MATCH → OPEN → TICK`）→ 重置。

**为什么改**：§7.1 的实跑回填显示 `WARP_WINDOW` 的 15 s 预算被 `WAIT_LOAD` + `WAIT_MATCH`
吃光（这两步合计 88 s，其中 `WAIT_MATCH` 跟的是**剩余航程**，与 `WARP_TRANSIT` 同量级）。
旧口径下这一段"每次正常往返必报一次"，看门狗从信号退化成噪声。

**代价（有意接受）**：一段里两种令牌来回交替时会一直重置、永远不报。本项目 15 段没有一段
是设计上交替的，而"交替"本身在日志里就是有活动的证据 —— 看门狗抓的是**沉默**，不是"慢"。

### 2.2 `WARP_WINDOW` 上限 15 s → 120 s

**原来的设计**：15 s（按"窗口 10 s 的 1.5 倍"取）。

**新的设计**：120 s。`WAIT_LOAD` / `WAIT_MATCH` 由 2.3 移出监控，剩下的 `OPEN` / `TICK`
覆盖"窗口打开后等速度匹配"的实测 76 s（KB C86：`TICK` 从 17.3 s 到 93 s），取 1.6 倍。

**为什么改**：窗口冻结不是异常，是"天体已就绪但飞行时间还没对上"的正常状态。

### 2.3 三个动作令牌不再判卡滞

| 令牌 | 语义 | 依据 |
| --- | --- | --- |
| `END` | 抵达扑面结束 | 该段之后**本来就没有自动阶段**（等玩家操作），实测每次必误报一次（`dwell=15.0s`） |
| `WAIT_LOAD` | 等目标天体预加载 | 冷启实测 73 s（KB C86） |
| `WAIT_MATCH` | 等速度与距离匹配 | 2026-11-26 实测 80.6 s（星系际跃迁）；它跟的是剩余航程，不是收敛过程 |

**为什么不是"调大上限"**：给这三步任何有限上限都会在更慢的一趟上误报；而且它们与
`WARP_TRANSIT`（已明确不监控"合法可长达一小时"）是同一类等待。窗口本身仍有 120 s 兜底，
窗口打开后每秒一行 `TICK` 也让人眼看得见"在走"。

**没覆盖的**：如果某天真要判"预加载永不结束"，应该给 `WAIT_LOAD` 配一个**进度判据**
（例如 `PRELOAD_READY` 之后多少秒仍无 `WARP_ARRIVE`），而不是给它一个停留上限 —— 这条留给下一轮。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/log-probe-system.md`](../design/log-probe-system.md) | §2 阶段表的 `WARP_WINDOW` / `ARRIVAL_APPROACH` 两行；§3 判定口径整节改写（含 `dwell=` / `limit=` 真实字段名）；§7 验证状态；新增 §7.2 收口记录与复测表；§8 未覆盖项 |
| [`docs/requirements/index.md`](../requirements/index.md) | 全流程日志探针那一行的描述（"段内 `TICK` 不重置"→"按动作令牌计时 + 无界令牌不监控"） |
| [`docs/index/files.md`](../index/files.md) | `FlowWatchdog.kt` / `FlowWatchdogTest.kt` 两行探针 |
| [`docs/index/modules.md`](../index/modules.md) | `trace` 模块行与「全流程日志探针」链路的判据描述 |
| [`docs/handover/handoff-2026-11-26.md`](../handover/handoff-2026-11-26.md) | §14.3 第 2 项标为已做，新增 §16 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FlowWatchdogTest` | 15 例通过（含新增 4 例） | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 421 套 / 4 015 例 / 0 失败 | JVM 已验证 |
| 模拟器同一趟冷启往返（`arrival` → `warp lock chart:group/5064336/g0/s7` → 杆 1） | `step=STALL` **0 行**（改动前同流程 1–2 行）；阶段 11 段齐全；`WAIT_MATCH` 持 80.6 s 未误报；`ARRIVAL_APPROACH/END` 之后无报 | 模拟器已验证 |
| `tools/debug/flow-check.ps1 -Run 1 -Expect warp` | 退出码 **0**（"关键阶段齐全、无卡滞、无顺序回退"） | 模拟器已验证 |
| 真机 | 未做 | 未验证 |

## 5. 未决问题

- `SURFACE_APPROACH` 的 180 s 上限仍紧（金星那次 `dwell=180.1s` 触发过）：该现象已在
  [BUG-0207](../bugs/BUG-0207-surface-approach-descent-crawl-unreproduced.md) 建档但**未复现/未定性**，
  在根因清楚之前不动这个数（动了会把真卡死也一起放过）。
- `ARRIVAL_BODIES` 的 45 s 在冷启预加载 73 s 那趟照样报一次（KB C86）。这是**有意保留**的
  "慢"信号（读法是"之后有没有越过"），不并入本次改动。
