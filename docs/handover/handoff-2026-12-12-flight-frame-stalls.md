# 交接：飞行 / 下降段一帧一帧地顿 —— 地形缝合表每帧全量重算

- 日期：2026-12-12（本地 04:20–04:50）
- 班次：真机调试（`DEVICE`），开发人员本轮明确要求"检查帧率，分析真机卡顿原因"
- 设备：PICO Space Pro `PB3110MGLB140225B`，无线 adb `192.168.31.124:8020` 仍在线，
  app 已按默认开关重启（`terrain seam` 默认 `on`）。**下一轮开工仍需开发人员一句新的授权。**

> 阅读顺序提示：§1–§4 是 04:20–04:50 那一轮（**只取证、没改产品代码**）；
> **§5.2 是同日 05:10 的修复轮**（根因 A 已修，模拟器已验证，详见该节）。

## 1. 变更内容

本轮**没有改产品代码**，只加了取证切片与文档。

| # | 改了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 地形 tick 内新增 12 个 `ST/terrain*` 子切片（`terrainBandPlan/Plan/Seam/Pin/Stream/Drain/Upload/Evict/Submit/Horizon/Lamp/Detail`） | 原来只有 `ST/cruiseSurfaceBand` 一个外层数，看不出地形带里是谁吃掉帧 | `surface/adapter/TerrainSurfaceRig.kt` §`advanceSurfaceShellBand` |
| 2 | 12 个切片登记进 `PerfModule.TERRAIN.ownedSections` | `PerfModuleTest` 要求模块认领自己的切片 | `debug/perf/PerfModule.kt` |
| 3 | `SLOW_FRAME_SECTION_COUNT` 8 → 12 | 外层 `ST/systemCruise` / `ST/cruiseSurfaceBand` 会把内层子切片挤出 `FRAME:` 明细 | `content/UniverseStage.kt` |
| 4 | 新建 [BUG-0372](../bugs/BUG-0372-terrain-streaming-frame-stalls.md) + `docs/bugs/README.md` 症状表 / 索引表各一行 | 记账 | 见 §4 |
| 5 | 本文件 | 交接 | — |

## 2. 开发总结（已验证的结果）

### 2.1 结论一句话

**地形流式的每帧墙钟成本没有任何预算闸，头号是 `ST/terrainSeam`（缝合表）每帧从头重算一遍；
单这一项就能让帧体均翻倍。** 根因已定量，**未修**。

### 2.2 对照实测（真机，同起点 `land 200000 2` → `land 20 2`，各采 24 s，只差一个开关）

| 开关 | `帧体均` | 间隔均 / p95 / 最大 | fps | `ST/terrainSeam` | 热线程 |
| --- | --- | --- | --- | --- | --- |
| `terrain seam on`（产品默认） | **205.5 ms** | 209.2 / 844.4 / 1888.9 ms | **4.8** | 出现 20/22 条慢帧，**26–209 ms** | `AndroidUI=58.6%` |
| `terrain seam off` | **107.5 ms** | 113.9 / 300.0 / 1444.4 ms | **8.8** | **0 次** | `AndroidUI` 不在前五 |

⇒ 关掉缝合表重算，**帧体均腰斩、fps 翻倍**。

### 2.3 各子切片的量级（同一段下降，逐帧）

| 切片 | 实测 | 归属 | 是否本 bug |
| --- | --- | --- | --- |
| `ST/terrainSeam` | **26–209 ms**（中位约 106），地形带内占 **60–76 %** | 地形 | ✅ 头号 |
| `ST/terrainUpload` | **14–538 ms**（预算 1 块/帧，设计口径约 7 ms） | 地形 | ✅ 次因 |
| `ST/terrainLamp` | **6–505 ms**（自身只写 50 个 uniform） | 地形 | ✅ 机制未定（排除 CPU） |
| `ST/starDustBake+Swap+Upload` | 40–533 ms（三者数值近乎相同） | 星尘 | ❌ BUG-0032 / BUG-0065 已知残余 |
| `ST/skyDomeBuild` | 36–255 ms（换带 / 进大气壳那一帧） | 天穹 | ❌ |
| `ST/musicBox` | 9–1117 ms（**播放开始那一帧 1117 ms**） | 音乐盒 | ❌ 与"播放前也顿"直接对应 |
| `ST/companion` | 725–1373 ms | 蜂鸟 | ❌ |
| `ST/updateNavSphere` | 504 ms | 导航球 | ❌ |

### 2.4 根因（细节见 [BUG-0372](../bugs/BUG-0372-terrain-streaming-frame-stalls.md) §3）

- **A（已定量）**：`updateSeamStitch` 每帧按 `计划叶子 ∪ 在屏块`（≈127）重算缝合表，
  `chordsFor` 对每个叶子再扫全集（O(N²)），每条边 25 点 × `heightM`（1.7 µs）；
  而弦缓存建在 `plan()` 内部，**集合变一块就全部重来** —— 下降时每帧都在变 ⇒ 等价于从不跳过。
- **B / C（现象已证、机制未定）**：单块 `pool.upload` 14–538 ms；`pumpShipLamp` 只写 50 个
  uniform 却量到 505 ms。共同指向"`setParameter` / `replaceWithMeshModel` 是同步跨进程调用，
  渲染服务端积压时阻塞主线程"。旁证：同期 `starDust*` / `skyDomeBuild` / `updateNavSphere` /
  `companion` **一起**膨胀。判别实验写在 BUG-0372 §6。
- **排除**：不是画面没画（`在画=24–25/计划=53 失败=0`）、不是 T2 光栅（`ST/t2Raster` 本段零次）、
  不是整机 CPU 打满（`整机=52.9%（8 核）`）。

### 2.5 设计判据在哪（下一轮动手前必须读）

| 文档 | 哪一条 |
| --- | --- |
| [`docs/design/tiled-terrain-path.md`](../design/tiled-terrain-path.md) §5.1 | 不变式 **I3「不超预算」** |
| 同上 §6.2 | 每帧建 / 传 = **2 / 1**（缝合表不在预算里 = 设计缺口） |
| 同上 §6.3 | 降级阶梯「建 / 传超预算 → 停止本帧细化」 |
| 同上 §10 | 地形 tick **p95 增幅 ≤ 3 ms** |
| 同上 §4.4 | 缝合判据（≤ 1 cm + 裙边 1 m）—— 修性能**不得**放松这条 |

## 3. 已验证 / 未验证

- 已实测（真机）：`seam on/off` 的帧体均 205.5 → 107.5 ms；三个地形子切片的量级；
  `RES: 整机=52.9%（8 核）`；`terrain seam on|off` 会触发 `重建 53 块`。
- 未实测：根因 B / C 的机制；模拟器同形态；真机"推杆 / 转向"对驻留集变化的放大效应；
  修复后任何数字（**代码没改**）。

## 4. 文档落点

| 文档 | 新增内容 |
| --- | --- |
| [`docs/bugs/BUG-0372-terrain-streaming-frame-stalls.md`](../bugs/BUG-0372-terrain-streaming-frame-stalls.md) | 新建：现象 / 三条根因（含"为什么以前没发现"）/ 5 条候选修法 / 不变式 / 真机 A/B / 复测清单 / 6 条教训 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各一行（BUG-0372） |
| 本文件 | 交接 |

**索引校验**：已通过（2026-12-12，`python tools/index/build_index.py --check` 退出码 0）。
文件行 1860 → 1901、符号 18919 → 19279 —— 差额来自本轮之前同一会话里的历史改动
（`gaze/`、`gesture/`、`musicbox/geometry|grab|playback/`、传送出口台等），本轮只对齐、没新增 `.kt`。

## 5. 未完成工作

| # | 事项 | 前置条件 |
| --- | --- | --- |
| 1 | **读设计再动手**：BUG-0372 §4 的 5 条候选里，1–3 是纯实现（A 类），4–5 要补设计 | 先读 `tiled-terrain-path.md` §5.1 / §6.2 / §6.3 / §10 |
| 2 | **根因 B / C 的判别实验**（拆 `pool.upload` 四段计时 + `terrain lamp off` A/B） | 真机授权 |
| 3 | ~~给缝合表加纯函数锁：同一 `basis` 连续两次 `plan`，第二次必须 0 次 `heightM`~~ → **已完成**（`TerrainSeamPlanBudgetTest`，见 §5.2） | — |
| 4 | 星尘 / 天穹 / 音乐盒 / 蜂鸟 / 导航球四项各自建档（本记录**不覆盖**它们） | 各自的负责人 |
| 5 | 把"运动中"（飞行 / 下降）加进真机帧预算的固定验收档位 | 设计口径 |

### 5.1 本轮复验（2026-12-12 05:00 左右，重新 `assembleDebug` + 装包 → 独立会话）

**开发人员要求**："更新app，重新实机测试，验证bug"。**代码仍一行未改**，只重装并复测。

| 协议 | `seam on` | `seam off` | 结论 |
| --- | --- | --- | --- |
| 跳变 `land 200000 2` → `land 20 2`，落地 **+7 s** 读 | 帧体均 **149.8 ms / 6.5 fps**，`terrainSeam` 61–169 ms（6 条慢帧里 4 条含） | 未单独跑 | 复现；+15 s 衰减到 41.8 ms |
| 持续飞行 `land 3000 2` + `cockpit lever 0.60`，采 12 s | **103.5 / 107.7 ms / 8.8–9.1 fps**，`terrainSeam` 33–106 ms，`terrainHorizon` 145–148 ms | **73.3 / 78.4 ms / 12.0–12.7 fps**，两者 0 次 | 复现；`seam` 吃掉帧体约 30 ms |
| 静止悬停（100 m，零推力） | 20.4 ms / 38.5 fps | — | **不触发** |

两条新的读数口径事实（已写进 BUG-0372 §5.2 / §7 第 7–8 条）：

- `res` 的帧统计是 **240 样本滚动窗口**（快帧时只覆盖约 6 s）。同一个跳变协议，落地 +7 s 读是
  149.8 ms，+26 s 读变成 20.4 ms —— **读晚了会误判"不复现"**。
- `land` 只是"摆位"，落地 ~10 s 就收敛；用户说的"**操作**飞船时卡"要**持续给推力 / 转向**才全程复现。
  `ST/terrainHorizon`（94–148 ms）与 `ST/terrainSeam` 同属"地形带里每帧重算、但不在 §6.2 预算表里"的一类。

### 5.2 根因 A 已修（2026-12-12 05:10，模拟器班次）

**开发人员要求**："制定方案，修复当前bug，先在模拟器测试验证后提交给我"。

| 项 | 内容 |
| --- | --- |
| 方案 | 把「要算弦的块」与「邻居基准集」拆开：每帧只给 `tick.builds`（≤ 2 块）算弦，基准仍是 `计划叶子 ∪ 在屏块`（≈ 127）；弦缓存上移到 `TerrainSeamPlanner`，跨帧保留 |
| 代码 | `surface/TerrainSeamStitch.kt`（`planForTargets` / `stitchStats` / `TerrainSeamPlanner`）、`surface/adapter/TerrainSurfaceRig.kt`（`updateSeamStitch` 移到 `streamer.update` **之后**、读数改用 `stitchStats`、三处 `reset()`） |
| 设计 | [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §4.4 口径修正 + §6.2 新增预算行；修改报告 [`2026-12-12-terrain-seam-per-frame-budget.md`](../changes/2026-12-12-terrain-seam-per-frame-budget.md) |
| 锁 | 新增 `TerrainSeamPlanBudgetTest` 6 例（63 叶夹具 875 → 75 次采样、第二帧 0 次、与全量口径逐位相同、换场失效、空目标 0 次、读数覆盖一致） |
| 模拟器复验 | `land 200000 2` → `land 20 2`：`ST/terrainSeam` 只在有建块的帧出现（11 / 5 / 3 ms），其余帧 0；持续下降 22 s 的 32 条慢帧里只出现 1 次 / 3 ms；`缝合=55块/96边`、`在画=42/计划=63` |
| 几何判据 | 未放松：C1 ≤ 1 cm / C2 ≤ 1 m 全部由既有 `TerrainSeamStitchTest` + 新增逐位一致例锁住 |

**下一根因**：`ST/terrainHorizon` 在"烘焙完成"那一帧单次 **833 ms**（模拟器），
与 A 同类（每帧主线程墙钟不在 §6.2 预算内），修法要先定口径（钳频率 or 贴图创建挪后台），
已写进 BUG-0372 §9 与修改报告 §5。

## 6. 注意事项（踩坑与硬约束）
- **`T3-FRAME`（唯一带 `地形tick p50/p95` 的读数）只在**地表 Stage**打**（`content/SurfaceWorldRig.kt:3685`）。
  舱内 / 舷窗视角看不到它，只能用 `FRAME:` 的 `ST/terrain*` 切片。
- **`FRAME:` 慢帧行是节流抽样**，不能用"行数"估频率；频率与均摊值读 `res`。
- **`perfTrace` 切片是嵌套的**：`systemCruise ⊃ cruiseSurfaceBand ⊃ terrain*`，**不能相加**。
- **A/B 必须同起点**：第一次 A/B（seam off 在高空、seam on 在低空）差值是 175 → 108 ms，
  几乎不可归因；改成"同一 200 km 起点各自下降 24 s"才得到可引用的 205.5 → 107.5。
- **`terrain seam on|off` 会触发 `重建 N 块`**（本轮 53 块）：采样必须等重建结束再开始，
  否则把重建成本算进开关头上。
- **静止悬停的帧率不代表飞行帧率**：上一轮真机读数（23.5–66.7 ms）量的是稳态，
  而用户说的是"**操作**飞船时卡顿" —— 操作 ⇒ 驻留集变 ⇒ 才触发本缺陷。
- **`send-command.ps1` 在重负载下会 8.8 s 超时**（本轮复现 3 次）：这不是通道坏了，
  是主线程被挂住（**本身就是本 bug 的旁证**）。`am force-stop` + 重启后端口
  `DEBUG-CMD: 端口 8766 已由调试通道接管`，约 25–40 s 恢复。
- **`terrain seam off` 不是降级方案**：它会复现 BUG-0361 的长直边台阶，只能当取证手段。
- 调试开关是**进程内内存**，重启即回默认（`terrainSeamStitch = true`）。

## 7. 不要做

- ❌ 在没读 `tiled-terrain-path.md` §5.1 / §6.2 / §6.3 / §10 之前改缝合表或加预算闸
  （那就是"用改代码代替对设计"）
- ❌ 为了让 `ST/terrainSeam` 变小而放松 §4.4 的缝合判据（≤ 1 cm / 裙边 1 m）
- ❌ 把星尘 / 天穹 / 音乐盒 / 蜂鸟 / 导航球算进地形的账，或用"关掉缝合"去顶替它们
- ❌ 用模拟器数字填真机预算；用静止悬停的读数证明"飞行不卡"
- ❌ 把 `FRAME:` 的嵌套切片相加当帧体
- ❌ 没跑 `:app:testDebugUnitTest` 就说修好了
