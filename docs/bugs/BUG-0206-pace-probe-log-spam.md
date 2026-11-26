# BUG-0206：`PACE` / `PACE-BUDGET` 探针每帧刷屏，logcat 被冲掉

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-26 |
| 最后更新 | 2026-11-26 |
| 状态 | 已修复 · 模拟器已验证（日志计数） |
| 复现次数 | 1（本轮真实航段验证自查） |
| 影响模块 | `tablet`（组合根探针）· `flight`（读数与去重） · `warp`（新增节流闸门） |
| 回归锁 | `PaceTraceGateTest`（7 例）+ `:app:testDebugUnitTest` 全量 |
| 相关文档 | [`render-target-tiers-and-leg-pacing.md`](../design/render-target-tiers-and-leg-pacing.md) §9.1 R17；[`BUG-0128`](BUG-0128-surface-view-hide-log-spam.md)（同类：探针刷屏） |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `PACE: 飞行表演 …` 一秒钟十几行 | 刷屏的日志串 |
| `PACE-BUDGET: PACE-BUDGET:` 双前缀 | 同一行印了两遍前缀 |
| `188 行 / 9 秒`、`1080 行 / 70 秒`、`2084 行 / 3 分钟` | 观测量 |
| `logcat 被淹` / `WARP-PHASE` 查不到 | 后果 |
| `markPaceBudgetWarned` / `pacingTraceText` / `paceBudgetWarnedText` | 代码入口 |

**可观察的行为**：

- 一段真实跃迁（团外 → `chart:group/95594/g0`）里，`PACE:` 在 70 s 内打出 **1080 行**，
  `PACE-BUDGET:` 在爬档那 9 s 内打出 **188 行**，整段 3 分钟共 **2084 行** `PACE:`。
- 每行都以 `PACE-BUDGET: PACE-BUDGET: 预算未达成 …` 开头（前缀重复）。
- `WARP-PHASE` / `TIER-SWITCH` / `LOAD-RELEASE` 这些真正要看的探针被埋掉，
  只能按时间戳切日志追一条航段。

**不成立的行为**：

- 不是节奏算错：同一段里 `飞行表演 102.5 s` → `抵达表演 7.6 s · 装配窗口 5.6 s` 都正确。
- 不是 `FlightSession` 每帧重算导致的开销问题：`statusText` / `paceBudgetDeficitText`
  本来就允许每帧算，问题只在**打日志的判据**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`Pico(AVD) - 16`） |
| 前置 | 船在某星系团外、锁一个远星系目标（`chart:group/95594/g0`，2.3e7 ly） |
| 步骤 | 1. `turn` 对准目标使夹角 ≈ 0°；2. `lever 1.0` 进入 `ALIGNING → CHARGING → TRANSIT`；3. `adb logcat -s SpaceTraveler` 数 `PACE` 行 |
| 触发概率 | 必现（只要进入 `TRANSIT`） |

## 3. 根因

**一句话**：两个探针都拿"**含连续浮点数的文本**"当变化判据 ——
秒数 `%.1f` 与光年数科学计数法每帧都变，于是"变化即记"退化成"每帧即记"。

### 3.1 `PACE`：`pacingTraceText` 拿整串文本比

原实现（`tablet/PortholeEditorHost.kt:traceLegPacing`）：

```kotlin
if (text == pacingTraceText) return   // text 里带 "55.8 s" / "2.72e+03 ly"
pacingTraceText = text
```

`LegPacingPlanner.statusText` 的倒计时精确到 0.1 s ⇒ 10 fps 以上每帧都是新串。
60 s 的航段就是 600+ 行。

### 3.2 `PACE-BUDGET`：文本里有 `需=` / `顺延=`，且去重函数没接线

原实现（`tablet/PortholeEditorHost.kt:advanceRenderTiers`）：

```kotlin
val deficit = session.paceBudgetDeficitText()
if (deficit != paceBudgetWarnedText) { ... }   // 读数每帧都不同
```

`FlightSession.markPaceBudgetWarned()` **当时已经写好**（"同一段只打一次"），
但组合根从来没调用它 —— 死代码，去重完全没生效。爬档过程里
`需 = D_rem / T_left` 每帧都在变（分子分母同时变），于是每帧一行。

### 3.3 前缀重复

`paceBudgetDeficitText()` 自己返回 `"PACE-BUDGET: 预算未达成 …"`，
组合根又拼了一次 `"PACE-BUDGET: $deficit"` ⇒ `PACE-BUDGET: PACE-BUDGET: …`。
说明这段读数没有明确的"谁负责格式"约定：内容与日志前缀混在一个字符串里。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯状态机 `PaceTraceGate`：按**语义签名**判变化，否则按 5 s 心跳补一行 | `warp/PaceTraceGate.kt`（新文件） |
| 2 | `FlightSession.approachPaceTraceKey()`：签名只含航段 / 相位 / 档位 / 入场级别 / 装载完成 / 两个降级标记 / 预算两个时长，**不含任何连续量** | `flight/FlightSession.kt` |
| 3 | `traceLegPacing` 改用闸门；删掉 `pacingTraceText` | `tablet/PortholeEditorHost.kt` |
| 4 | `markPaceBudgetWarned()` 的去重键从"航段 id"改成"航段 id｜档位"，并真正接进组合根；删掉 `paceBudgetWarnedText` 字段 | `flight/FlightSession.kt` · `tablet/PortholeEditorHost.kt` |
| 5 | `paceBudgetDeficitText()` 不再自带 `PACE-BUDGET: ` 前缀（前缀由日志调用方负责） | `flight/FlightSession.kt` |

**为什么 `PACE-BUDGET` 按"航段 × 档位"而不是整段一次**：
缺口是"当前档吃不下"的判据，玩家升一档之后上限变了、顺延秒数完全不同，那一行是新信息；
同一档里缺口会在整个爬档期每帧成立，必须靠这个键拦住。

**不变式**：

> 一条航段里 `PACE:` 的行数 ≤ `2 × 航段秒数 / 5 + 状态变化次数 + 1`；
> `PACE-BUDGET:` 每个「航段 × 档位」最多 1 行；任何一行都不得出现两个 `PACE-BUDGET:` 前缀。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PaceTraceGateTest`（7 例：首帧 / 心跳内全拦 / 状态变即打 / 心跳到点 / 离开只一次 / 从未接管不打 / 重新接管即打） | 全过 | JVM 已验证 |
| 修复前计数（2026-11-26 15:08–15:11 真实航段，2.3e7 ly） | `PACE:` 2084 行 / 3 分钟；`PACE-BUDGET:` 188 行 / 9 s | `模拟器已验证` |
| 修复后计数（2026-11-26 15:21:21–15:22:00，2.7e7 ly，同一路径） | `PACE:` 40 s 内 **12 行**（爬档期间每档 1 行 + 之后严格 5 s 一行）；`PACE-BUDGET:` **每档 1 行**共 5 行（爬到第 6 档 `星系团跃迁` 时 `需=2.19e5 ly/s` 已在该档上限内，按设计不出行）；前缀只出现一次 | `模拟器已验证` |
| 修复后整段计数（15:22:25–15:25:59，含 3 段航段与两次抵达表演） | `PACE:` **51 行 / 3.5 分钟 = 0.24 行/秒**（修复前同量级航段 ≈ 10 行/秒） | `模拟器已验证` |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.PaceTraceGateTest"
```

日志判据（跑一段真实跃迁，`adb logcat -s SpaceTraveler`）：

1. `PACE:` 行数 ÷ 航段秒数 ≤ 0.5 行/秒（修复前 ≈ 10 行/秒）。
2. `PACE-BUDGET:` 每出现一个新的 `档=` 值最多 1 行；同一档不得重复。
3. 任何日志行里 `PACE-BUDGET:` 只出现一次。

## 7. 踩坑教训

1. **"变化即记"只对离散量成立**。文本里只要有一个 `%.1f` 秒数，这个判据就等于"每帧即记"。
   口径应是"语义签名变化 + 心跳"，见 `PaceTraceGate`。
2. **写好去重函数 ≠ 接上线**。`markPaceBudgetWarned()` 存在了整整一轮却没被调用，
   看起来"已经处理过了"，实际是死代码 —— 这类函数必须有测试或调用点，否则删掉。
3. **日志前缀属于调用方**。读数函数返回内容、调用方加前缀；两处都拼就会印两遍。
4. 同类问题已经两次（`BUG-0128` 的 `SURFACE-VIEW`、本条的 `PACE`）：
   新增探针时先问"这个串里有没有连续量"，有就配一个闸门。

**如果只能留一句**：日志串里带秒数时，判据必须是语义签名，不能是文本。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-26 | 模拟器 | 真实跃迁进入 `TRANSIT`，航段节奏接管 | —（首次） | — |

## 9. 未决 / 边界

- **抵达表演之后是否还有 10 s 退出窗口，不稳定**：15:11 那次（落在星系 `chart:group/95594/g0`）
  `抵达表演 0.0 s` 之后才 `WARP-WINDOW-OPEN`，再等 10 s 才真正 `ARRIVAL` / `DOCK` ——
  玩家看到的"抵达"总时长 = 抵达表演 7.6 s + 窗口 10 s；15:23 那次（落在星系群 `chart:group/10123`）
  `抵达表演 7.8 s` → `段=过站` → `PACE: 本段完成` 直接进入下一段，**没有**额外窗口。
  差别只在"到站门在抵达表演结束那一刻是否已满足"，设计文档没写这条关系。
  这是**时序设计问题**，已列入交接文档未决项，需负责人拍板后另写修改报告 —— 本条只记录，不改行为。
- `LOAD` 段在本轮两段航段里都是 0 s（数据层已就绪），`装载 x.x s` 分支未被真实触发过；
  该分支的日志同样经过新闸门，但**没有实测证据**。
