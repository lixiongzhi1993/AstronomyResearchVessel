# BUG-0208：装配窗口在真实跃迁到站上从未开窗（`ASSEMBLY:` 一行都没有）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-26 |
| 最后更新 | 2026-11-30 |
| 状态 | **已修复（方案 A+：抵达帧定档）** · 模拟器已验证 |
| 复现次数 | **1**（2026-11-26 模拟器，两次连续跃迁到站均复现） |
| 影响模块 | `universe`（`ArrivalTierPin` / `RenderTierPump`）· `warp`（`WarpApproachRig` / `WarpApproachTimeline`）· `tablet`（组合根） |
| 回归锁 | `RenderTierPumpTest` 3 例（定档 / 到期交回 / 解档幂等）；复测判据见 §6 |
| 相关文档 | [方案 §16](../design/render-target-tiers-and-leg-pacing.md)、[修改报告](../changes/2026-11-30-arrival-tier-pin.md)、[交接 §20](../handover/handoff-2026-11-26.md) |

## 1. 现象（关键词优先，写用户原话）

> **开发者指令**：「开始模拟器端验证，需要分析 log 并录制视频。」

| 关键词 | 说明 |
| --- | --- |
| `ASSEMBLY` 0 行 | `adb logcat` 里 grep 不到任何 `ASSEMBLY:` 开 / 换件 / 冻结 / 结束 |
| `主=无` | `render tiers status` 在抵达表演期间回答"没有主渲染目标" |
| `装配=未开窗` | 同一读数的装配相位恒为 `CLOSED` |
| `PACE: 抵达表演` | 抵达表演**确实在跑**（`7.4 s` → `3.2 s` → `本段完成`），不是"没进表演" |
| `WARP-APPROACH: 段=光点` | 抵达表演内真正在画的逼近物是 `WarpApproachRig` 的光点，不是分级泵的目标 |
| `chart:group/…/s7` | 导航目标（目的地行星系）在 `arrivedBodies` 里**不存在** |

**可观察的行为**：

- 真实星际跃迁（`arrival` → `warp lock chart:group/5064336/g0/s7` → `tier super` + 杆 1）到站全程，
  `ASSEMBLY:` **0 行**；`render tiers status` 在 `PACE: 抵达表演 7.4 s` 那一刻读到的仍是 `主=无 … 装配=未开窗`。
- 同一次抵达表演的 `WARP-APPROACH` 行显示 `段=光点（剩余 7.42 s / 模型=false 世界=false 可见=false）`，
  说明抵达表演的视觉对象由逼近装配（`WarpApproachRig`）承载。
- 抵达表演期间泵的候选表只有**出发系统**的 2 颗天体（`debug-star-ahead-0 A` 等），
  并有 `TIER-SWITCH: debug-star-ahead-0 A …` 行。

**不成立的行为**（用来排除误解）：

- 不是"没进抵达表演"：`PACE` 明确打出 `抵达表演 7.4 s / 装配窗口 5.4 s`。
- 不是"泵没被调用"：同一帧仍有 `TIER-SWITCH` 行（分类与计划照常跑）。
- 不是"日志级别 / 通道被过滤"：同一 TAG 的 `PACE-DEGRADE` / `TIER-SWITCH` 都能看到。
- 不是"`buildsPerTier = false`"：读数为 `auto（新分级）`，`装载 就位=2`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（PICO OS 6 / Emulator 6.2.1），debug 包 |
| 前置 | 冷启进 Stage；`log on`（可选，`ASSEMBLY` 不依赖探针通道） |
| 步骤 | 1. `arrival`（摆到站位置，档位超巡）<br>2. `warp lock chart:group/5064336/g0/s7`<br>3. `tier super` + `lever 1`（等自动对齐 / 充能 / 入档）<br>4. 等 `PACE: 抵达表演` 出现，读 `render tiers status`、grep `ASSEMBLY:` |
| 触发概率 | **必现**（2/2 次连续跃迁） |

时间线（`PACE` 1 Hz，2026-11-26 21:3x 第一次）：

```
飞行表演 37.9 s → 32.8 → 27.8 → … → 3.1 → 0.5
抵达表演 7.4 s · 入场=球面代理 装配窗口=5.4 s
抵达表演 3.2 s · 入场=球面代理 装配窗口=1.2 s
本段完成
```

## 3. 根因

**一句话**：抵达表演期间，**被表演的那颗星（目的地主星）不在分级泵的候选表里**，
泵算不出 `primaryId`，装配窗口按设计在"没有主目标"时直接 `close()`，所以一行都不打。

### 3.1 直接原因（路径：`RenderTierPump.applyAssemblyWindow`）

`ArrivalAssembly.advance` 的第一个分支是：

```kotlin
if (remaining == null || input.primaryId == null) return close()
```

而 `primaryId` 来自 `RenderTargetFrame.primaryId`，即"本帧候选里角色为 `PRIMARY` 的那一颗"。
抵达表演期间候选表 = `arrivedBodies`（**出发系统**），导航目标 `chart:group/…/s7` 不在其中 ⇒
没有候选被标成 `PRIMARY` ⇒ `primaryId = null` ⇒ 窗口永远 `CLOSED`。
`PortholeEditorHost.advanceRenderTiers` 只把 `arrivedBodies` 转成 `RenderCandidate`，
没有、也无法把"目的地主星"塞进去（它此刻还不是窗外天体）。

### 3.2 深层原因（设计与现状不符）

方案 §16 的前提是"抵达表演期间主目标已在窗外，只是画得粗（`PLATE`）"。
实测现状是：抵达表演的**整段视觉**由 [`WarpApproachRig`](../../app/src/main/java/com/spacetraveler/universe/adapter/WarpApproachRig.kt)
按 [`WarpApproachTimeline`](../../app/src/main/java/com/spacetraveler/warp/WarpApproachTimeline.kt) 的六段自己画：

| 段 | 时间（剩余秒） | 画什么 |
| --- | --- | --- |
| `STAR_POINT` 光点 | 10 → 6 | 正前方一个光点 |
| `GLARE_COVER` 光斑遮挡 | 6 → 3 | 径向光斑盖住目标，后台建模型 |
| `MODEL_REVEAL` 显形 | 3 → 2.4 | 光斑退、模型显形 ← **这就是"换件"** |
| `IN_FACE` 贴脸 | 2.4 → 0.6 | 模型涨到出框 |
| `STREAK_FLASH` 拉线闪白 | 0.6 → 0.05 | 拉线 + 白闪 |
| `SKY_SWAP` 换天 | 0.05 → 0 | 换天、隐藏模型 |

也就是说：**抵达表演的"换件"已经存在，执行者是 `WarpApproachRig`，不是 `RenderTierPump`**；
且它天然满足 §16 想要的"`> 2 s` 换、最后 2 s 不换"（显形在剩余 3.0–2.4 s，之后只有贴脸 / 闪白 / 换天）。

**为什么以前没发现**：§16 落地时只做了 JVM 单测（喂的是人工构造的 `AssemblyInput`），
从没在真实跃迁到站上跑过；而低成本入口（`arrival` / 同系航线）都不产生 `LegRun`，
唯一的真实入口是 330 kly 级的 `Sol`，本次才第一次用 `chart:group/…/s7` 跑通到站。

## 4. 修复（2026-11-30 · 方案 A+：抵达帧定档）

**做法**：删掉 `ArrivalAssembly`（及其 10 例单测）与装配窗口的三条分支（抑制降档 / 冻结 / 失败回退），
新增 [`ArrivalTierPin`](../../app/src/main/java/com/spacetraveler/universe/ArrivalTierPin.kt)，由组合根在
**到站那一帧**（白闪满盖）调一次：

1. `showArrivalOf` 摆好扑面起点的天体表之后，按**扑面终点**角径（`asin(中心天体半径 / 落点距)`）
   给中心天体定档，时长 = 扑面时长（5.0 s）；
2. `RenderTierPump.update` 每帧把这个 id 的层级**覆写**为定档值，分类结果不参与（不升也不降），
   滞回起点一并归位；
3. 扑面结束（`advanceArrivalApproach` 的 `progress ≥ 1`）解档，原因 `扑面结束`；
   跃迁中断 / 出系（`showVoidExitOf`）解档，原因 `离开行星系`；时钟兜底到期也解档。

**为什么选它**（相对 §4 的三条候选）：A 承认了 `WarpApproachRig` 是换件执行者，但没有解决
"到站后 5 s 扑面里主星从贴片长成真球"这一条（那 5 s 里 `WarpApproachRig` 已经退场，画面由
`arrivedBodies` 承担）。A+ = A 的结论 + **在白闪那一帧把层级一次定死**，两侧都覆盖，且不新增画法
（定档值就是终态分类值，不是新的一档）。

**不变式**（达成后必须一直成立，可断言）：

> 一次抵达表演里，主目标的层级**恰好换档一次**，且发生在白闪满盖的到站帧；
> 扑面 5 s 内该天体没有任何 `TIER-SWITCH`；解档那一帧的计划 == 定档值（交回分类不产生变化）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器真实跃迁（2 次，修复前） | `ASSEMBLY:` **0 行**；`PACE` 抵达表演正常；`render tiers status` 报 `主=无 … 装配=未开窗` | `模拟器已验证`（缺陷现象） |
| `WARP-APPROACH` 段读（修复前） | `段=光点（剩余 7.42 s / 模型=false / 世界=false）` | `模拟器已验证` |
| 录像（修复前） | `.tmp-record/assembly-arrive.mp4`（45 s，覆盖飞行尾段 + 抵达表演 + 到站后约 7 s），**仅供人工观看** | 已产出，内容未分析 |
| **模拟器真实跃迁到 Sol（修复后）** | `ASSEMBLY: 定档 主=太阳 档=低模 依据=扑面终点 30.00°` → 5 s 后 `ASSEMBLY: 解档 主=太阳 保持=低模 原因=扑面结束`；太阳唯一的换档 `光斑→低模` 落在**到站帧**，扑面 5 s 内无 `TIER-SWITCH` | `模拟器已验证`（2026-11-30） |
| **模拟器到中子星系（修复后）** | `ASSEMBLY: 定档 … 档=贴片 依据=扑面终点 0.69°`，与终态一致（小角径天体本该是贴片） | `模拟器已验证`（2026-11-30） |
| JVM 全量 | `:app:testDebugUnitTest` **4516 例 / 0 失败**（含新增 3 例） | 已验证 |

实测原文（Sol，2026-11-30 08:59）：

```
ARRIVAL: 太阳（恒星系）→ 落入 Sol G 型黄星 · 13 颗行星 天体=15 落点距=0.009AU 扑面起=94.892AU→0.009AU 5.0s
ASSEMBLY: 定档 主=太阳 档=低模 依据=扑面终点 30.00°（角径档=球面代理） 持续=5.0s
TIER-SWITCH: 太阳 光斑→低模 原因=角色上限背景 θ_phys=0.00° θ_disp=0.00°
ARRIVAL-APPROACH: 扑面结束 日距=0.0093AU 天体=15 轨道线=13 主星半角=30.00°
ASSEMBLY: 解档 主=太阳 保持=低模 原因=扑面结束
RENDER-TARGET: 显著=太阳(低模 θ_phys=30.00° …)
```

**未验证的部分**：

- 真机、多窗。
- 定档的伴星覆盖：本轮（§5.2）已扩到「会跨档且终态可见」的伴星；终态 `AMBIENT` 的跨档伴星故意不定档。
- 模拟器帧率是否因定档变化（定档只改计划值，不新建画法，预期无变化，未测）。

### 5.1 第二轮复测（2026-11-30 09:10 / 09:17，跨系真实跃迁两次）

| 场景 | 关键读数 | 档位 |
| --- | --- | --- |
| 返航 Sol（JUMP_INTERGALACTIC，330 千 ly） | `定档 +0.08 s`（天体已预加载，白闪与抵达同帧）→ `解档 +5.13 s`；**扑面期间 0 条 `TIER-SWITCH`**（本轮连定档那一帧都没有换件行：太阳的档位在离开前已是低模、与定档值相同 ⇒ 无换件可打；未单独核实该状态是否跨跃迁保留） | `模拟器已验证` |
| 到中子星系（`chart:group/5064336/g0/s7`，0.69°） | `ARRIVAL` → `+2.30 s` 才 `定档 档=贴片` + **唯一一次** `TIER-SWITCH … 光点→贴片 θ_phys=0.00°` → `+5.82 s` `扑面结束 / 解档 保持=贴片` | `模拟器已验证` |

**新增事实（本轮才量出来）**：白闪帧（`showArrivalOf` / 定档那一帧）**不必然等于 `ARRIVAL:` 那一行**，
它被"目标天体预加载完成"门住 —— 预加载早就绪时是 `+0.08 s`，命中 `WARP-WAIT-BODIES … 暂不开退出窗口`
那类慢预加载时是 `+2.30 s`。两次都在**白闪满盖**下完成换件，所以观感不变；
但日志对时不能假定"定档紧跟 ARRIVAL"。

**像素证据的边界**：本轮想补"扑面 5 s 逐帧连拍"，三次尝试（`adb emu screenrecord screenshot` 8 帧 /
`pico-cli capture screenshot` 3 帧 / 宿主 `PrintWindow`）拿到的都是**同一张冻结帧**（逐像素差 0.0），
只有重建 Stage 才会换一张新的冻结帧 —— 已记为 KB **C93**。所以本 bug 的画面结论只能到
「日志里档位不变 + 单帧尺寸核对」，逐帧观感需真机或录像人工观看。

### 5.2 第三轮复测（2026-11-30 10:52 / 10:54，定档扩到伴星）

这一轮把定档从「只有中心天体」扩到「扑面里会跨档、且终态在视野内的伴星」，用两次真实跃迁做了一正一负两个对照：

| 场景 | 关键读数 | 档位 |
| --- | --- | --- |
| 负对照 `chart:group/186/g0/s1`（伴星 b 终态 2.36°，**离轴 52°** ⇒ 终态角色 `AMBIENT`） | `ASSEMBLY: 定档 主=… 档=低模`（**没有伴**行）；`解档 … 伴=0`；扑面 5 s 内 0 条 `TIER-SWITCH` | `模拟器已验证` |
| 正对照 `chart:group/1047/g0/s1`（伴星 c：0.227° → 1.25°，离轴 18.7°） | `ASSEMBLY: 定档 主=… 档=低模` + `ASSEMBLY: 定档 伴=chart:group/1047/g0/s1 c 档=贴片 依据=扑面终点 1.25°`；扑面 5 s 内**没有 c 的 `TIER-SWITCH`**；`解档 … 伴=1` 后也没有 c 的换档行（定档值 == 终态分类值） | `模拟器已验证` |

实测原文（正对照）：

```
ARRIVAL: …（恒星系）→ 落入 chart:group/1047/g0/s1 M 型红星 · 3 颗行星 天体=4 落点距=0.002AU 扑面起=0.053AU→0.002AU 5.0s
ASSEMBLY: 定档 主=chart:group/1047/g0/s1 A 档=低模 依据=扑面终点 30.00°（角径档=球面代理） 持续=5.0s
ASSEMBLY: 定档 伴=chart:group/1047/g0/s1 c 档=贴片 依据=扑面终点 1.25°（角径档=贴片）
ARRIVAL-APPROACH: 扑面结束 日距=0.0019AU 天体=4 轨道线=3 主星半角=30.00°
ASSEMBLY: 解档 主=chart:group/1047/g0/s1 A 保持=低模 伴=1 原因=扑面结束
TIER-SWITCH: chart:group/1047/g0/s1 b 光点→光斑 原因=角径 θ_phys=0.29° θ_disp=0.29°
```

负对照的 `解档` 那一帧有一条 `b 光点→光斑 原因=角色上限背景 θ_phys=2.36°`：b 没被定档（终态 `AMBIENT`），
解档瞬间交回分类，从光点升到光斑。**这是一次按终态角径算对的升级，不是降级**；它发生在离轴 52°（视野外），
且与 `解档` 同一毫秒 —— 与第一版「把 b 定成低模再掉回光斑」的形态不同（那次是可见的降档 pop，见 §9 第 2 条）。

**新增不变式（伴星部分）**：

> 定档名单 = 中心天体 ∪ {跨档 且 终态角色 ≠ `AMBIENT` 且 终态角径最大的至多 5 个伴星}；
> 名单里的天体在扑面 5 s 内没有任何 `TIER-SWITCH`，解档那一帧的档位与定档值相同。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.RenderTierPumpTest"
```

日志 / 读数判据（无法 JVM 化）：

1. 按 §2 步骤跑一次真实跃迁到站（`chart:group/5064336/g0/s7` 或 `warp lock Sol`）。
2. `ASSEMBLY: 定档` 必须**恰好 1 行**，且 `依据=扑面终点` 的角径 ≈ 扑面结束时 `ARRIVAL-APPROACH: 扑面结束 … 主星半角=` 那个数。
3. 扑面 5 s 内 `grep` 不到该天体的 `TIER-SWITCH`；该天体唯一的 `TIER-SWITCH` 时间戳必须与 `ASSEMBLY: 定档` 同一帧。
4. `ASSEMBLY: 解档` 恰好 1 行，`保持=` 的档位与同帧 `RENDER-TARGET` 里该天体的档位相同（无感解档）。
5. `render tiers status` 在扑面期间读 `抵达定档=定档=<档>`；扑面后 `已解档`。
6. 跃迁中断（半途 `tier auto` + `lever 0` 后走虚空退出）必须出现 `解档 … 原因=离开行星系`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **JVM 单测green 不能证明"接线接上了"**：`ArrivalAssembly` 10 例全过，但真实路径上它的输入恒为 `null`。
   凡"新模块只读某张表"的设计，必须在真实路径上验一次"这张表里有没有它要的对象"。
2. **"低成本入口"会掩盖缺口**：`arrival` / `route LAND` 都碰不到 `LegRun`，所以"没日志"被误读成"没到表演"。
   验证一个**航段内**的行为，必须走真跃迁（`warp lock` + `tier super` + 杆 1）。
3. **画同一个东西的组件可能有两个**：目的地主星在抵达表演里由 `WarpApproachRig` 画，
   到站后才进 `arrivedBodies`。任何"给主目标换档"的设计都要先问"这一帧主目标是谁画的"。

**如果只能留一句**：装配窗口不是没实现，是**它盯错了对象**——真实的换件在 `WarpApproachRig` 的 `MODEL_REVEAL` 段。

4. **（2026-11-30 补）修一个"盯错对象"的机制，最好的位置是"对象真的存在的那一帧"**：
   旧窗口想在"表演期间"换件，可目的地天体要到站才进表；新做法把决定挪到**到站帧**
   （白闪满盖），那一帧对象一定存在、玩家一定看不见。**先问"这件事唯一正确的时机是哪一帧"，
   再问"要不要一个时间窗"** —— 时间窗几乎总是"不知道确切时机"的替代品。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-26 | 模拟器 | `arrival` → `warp lock chart:group/5064336/g0/s7` → `tier super` + 杆 1 | —（首次） | — |

## 9. 未决 / 边界

1. ~~接管方选 A / B / C~~ —— 已定 **A+**（2026-11-30），见 §4 与[修改报告](../changes/2026-11-30-arrival-tier-pin.md)。
2. ~~**定档只覆盖中心天体**~~ —— **已扩到伴星**（2026-11-30 10:54 模拟器验收，见 §5.2）：
   名单由 `ArrivalPinPlanner` 选出（中心天体必修 + 跨档且终态角色 ≠ `AMBIENT` 的伴星，上限 6 个，
   超额的按终态角径从大到小保留）。仍留的边界：终态在视野外（`AMBIENT`）的跨档伴星**故意不定档**
   （钉它只会多建一次模型，解档时再可见地降一档）；上限 6 个之外的伴星按常规分级。
3. **`PACE` 的 `装配窗口=` 读数**仍按 `抵达剩余 − 2 s` 打印（节奏侧事实），渲染侧已不消费它；
   要不要连带清理属独立清理项，见修改报告「没覆盖的」。
4. 真机与多窗未验。
