# BUG-0208：装配窗口在真实跃迁到站上从未开窗（`ASSEMBLY:` 一行都没有）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-26 |
| 最后更新 | 2026-11-26 |
| 状态 | 待定 · 需负责人选接管方（不是"实现写错"，是设计前提与现状不符） |
| 复现次数 | **1**（2026-11-26 模拟器，两次连续跃迁到站均复现） |
| 影响模块 | `universe`（`ArrivalAssembly` / `RenderTierPump`）· `warp`（`WarpApproachRig` / `WarpApproachTimeline`）· `tablet`（组合根） |
| 回归锁 | 无纯函数可锁（错在"输入从哪来"）；复测判据见 §6 |
| 相关文档 | [方案 §16](../design/render-target-tiers-and-leg-pacing.md)、[修改报告](../changes/2026-11-26-assembly-window-swap-timing.md)、[交接 §20](../handover/handoff-2026-11-26.md) |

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

## 4. 修复

**尚未修复。** 三条候选方案（都需要负责人拍板，见 §9）：

| 方案 | 做法 | 代价 |
| --- | --- | --- |
| A（推荐） | 承认 `WarpApproachRig` 是换件执行者：把 §16 的"抑制降档 / 冻结 / 失败回退"改成对 `WarpApproachStage` 的约束与探针，`ArrivalAssembly` 退化为时间线守卫（或删除） | §16 的泵侧代码大部分变成守卫 + 文档；`ASSEMBLY` 探针改由逼近装配打 |
| B | 抵达表演开始就把目的地主星装进候选表，由泵真正管它 | 同一颗星会同时被 `WarpApproachRig` 与泵画一次（两个画法打架）；换天前窗外出现目的地的语义问题 |
| C | 缩小范围：装配窗口只管"到站后"的主星层级热替换（`PLATE → PROXY`），不碰跃迁表演 | 与方案 §16 的"抵达表演内换件"目标不一致，等于改需求 |

**不变式**（达成后必须一直成立，可断言）：

> 一次抵达表演里，**主目标从粗到细的换件只能发生一次**，且必须发生在剩余 `> 2.0 s + max(dt, 0.1 s)`；
> 最后 2 s 只有贴脸 / 闪白 / 换天，不得有新建件。
> （现状由 `WarpApproachTimeline` 的段边界满足，但没有断言锁住它。）

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器真实跃迁（2 次） | `ASSEMBLY:` **0 行**；`PACE` 抵达表演正常；`render tiers status` 报 `主=无 … 装配=未开窗` | `模拟器已验证`（缺陷现象） |
| `WARP-APPROACH` 段读 | `段=光点（剩余 7.42 s / 模型=false / 世界=false）` | `模拟器已验证` |
| 录像 | `.tmp-record/assembly-arrive.mp4`（45 s，覆盖飞行尾段 + 抵达表演 + 到站后约 7 s），**仅供人工观看** | 已产出，内容未分析 |

**未验证的部分**：

- 方案 A/B/C 任一实现后的效果（未改代码）。
- 真机、多窗。
- 抵达表演内是否存在"主目标层级被分类器降档"的另一条路径（本次候选表里没有主目标，无法观察）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.ArrivalAssemblyTest"
```

日志 / 读数判据（无法 JVM 化）：

1. 按 §2 步骤跑一次真实跃迁到站（`chart:group/5064336/g0/s7` 可在任何位置复用）。
2. 在 `PACE: 抵达表演` 出现的 5–10 s 内执行 `render tiers status`：
   **要么** `主=<目的地主星>` 且 `装配=装配中 / 已冻结`，**要么** `ASSEMBLY:` 由逼近装配打出（方案 A）。
   两者都没有 ⇒ 本 bug 仍在。
3. `ASSEMBLY: 换件`（或方案 A 的等价行）的剩余秒必须 `> 2.0`；`冻结` 之后不得再有建件行。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **JVM 单测green 不能证明"接线接上了"**：`ArrivalAssembly` 10 例全过，但真实路径上它的输入恒为 `null`。
   凡"新模块只读某张表"的设计，必须在真实路径上验一次"这张表里有没有它要的对象"。
2. **"低成本入口"会掩盖缺口**：`arrival` / `route LAND` 都碰不到 `LegRun`，所以"没日志"被误读成"没到表演"。
   验证一个**航段内**的行为，必须走真跃迁（`warp lock` + `tier super` + 杆 1）。
3. **画同一个东西的组件可能有两个**：目的地主星在抵达表演里由 `WarpApproachRig` 画，
   到站后才进 `arrivedBodies`。任何"给主目标换档"的设计都要先问"这一帧主目标是谁画的"。

**如果只能留一句**：装配窗口不是没实现，是**它盯错了对象**——真实的换件在 `WarpApproachRig` 的 `MODEL_REVEAL` 段。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-26 | 模拟器 | `arrival` → `warp lock chart:group/5064336/g0/s7` → `tier super` + 杆 1 | —（首次） | — |

## 9. 未决 / 边界

1. **接管方选 A / B / C**（见 §4）：这是产品与架构取舍，需负责人决定后再写修改报告。
2. 若选 A：`ASSEMBLY` 探针是否保留在泵侧（作为"泵没有主目标"的诊断行），还是整体搬到逼近装配。
3. 抵达表演期间是否允许"主星层级"这个概念存在（它现在就是个光点 → 模型，与七档无关）。
4. 真机与多窗未验。
