# BUG-0372：操作飞船时一帧一帧地顿（地形流式装配把主线程按死）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-12 |
| 最后更新 | 2026-12-12（根因 A 已修，模拟器已验证） |
| 状态 | **根因 A 已修**（缝合表只给本帧要建的块算 + 弦缓存跨帧；模拟器已验证，真机待复测）· 根因 B / C / 同族 `terrainHorizon` 未修 |
| 复现次数 | 2（2026-12-12 真机 ×2：开发者报告 + 自查量化；同日换包独立会话复验，两种协议均复现） |
| 影响模块 | `surface`（瓦片流地形：缝合表 / 上传 / 船灯 uniform）、`universe`（帧循环与 `perf` 切片） |
| 回归锁 | [`TerrainSeamPlanBudgetTest`](../../app/src/test/java/com/spacetraveler/surface/TerrainSeamPlanBudgetTest.kt) 6 例：采样上限 / 同 basis 第二帧 0 采样 / 与全量口径逐位一致 / 换场失效 / 空目标 0 采样 / 读数覆盖一致；墙钟判据见 §6 |
| 相关文档 | [BUG-0361](BUG-0361-terrain-block-seams-long-straight-steps.md)（缝合表就是它引入的）· [BUG-0349](BUG-0349-t3-assembly-single-frame-freeze.md)（同形态：单帧成本 > 帧预算的闭环）· [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §5.1 / §6.2 / §6.3 / §10 · [`tiled-terrain-path.md` §4.4 缝合](../design/tiled-terrain-path.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前操作飞船时，卡顿，包括播放前也是一帧一帧的顿挫感」
> 「检查帧率，分析真机卡顿原因」（2026-12-12，PICO Space Pro 真机）

| 关键词 | 说明 |
| --- | --- |
| `卡顿` `一顿一顿` `一帧一帧` `顿挫感` | 用户描述的表现 |
| `ST/terrainSeam` `缝合表` `ChunkEdgeChords` `chordsFor` | 本记录的头号成本项 |
| `ST/terrainUpload` `ST/terrainLamp` `ST/terrainDrain` | 地形 tick 内的其它子切片 |
| `FRAME:` `帧体=` `本帧逻辑偏重` `T3-FRAME` `地形tick` | 读数通道 |
| `Skipped 34 frames` `APP_3D_JANK` `SPR-ClientJankMetrics` | 平台侧同一条现象的旁证 |

**可观察的行为**（PICO Space Pro `PB3110MGLB140225B`，显示档 21 = 4160×2176 @ 90 Hz）：

- 舱内视角（SUBLIGHT）执行 `land 200000 2` → `land 20 2`（地球，200 km → 20 m）：全程
  `res` 读数 `帧体均=205.5ms 间隔均=209.2ms p95=844.4ms 最大=1888.9` ⇒ **4.8 fps**，
  持续 20 s 以上；`Skipped N frames!` 与 `SPR-ClientJankMetrics APP_3D_JANK` 同刻度刷。
- 同一段下降里 `FRAME:` 慢帧行逐条显示（节流抽样，20/22 条含 `ST/terrainSeam`）：

  ```
  FRAME: 间隔=145 ms 帧体=166 ms 明细：145ms@ST/systemCruise、141ms@ST/cruiseSurfaceBand、
                            105ms@ST/terrainSeam、15ms@ST/terrainUpload、13ms@ST/terrainLamp
  FRAME: 间隔=556 ms 帧体=1491 ms 明细：783ms@ST/systemCruise、577ms@ST/cruiseSurfaceBand、
                            504ms@ST/updateNavSphere、301ms@ST/terrainUpload、209ms@ST/terrainSeam
  ```

  —— 地形带（`ST/cruiseSurfaceBand`）里 **60–76 %** 是 `ST/terrainSeam`。
- 三条子切片各自的量级（同一段下降，逐帧）：`terrainSeam` **26–209 ms**（中位约 106 ms）、
  `terrainUpload` **14–538 ms**、`terrainLamp` **6–505 ms**。

**不成立的行为**（用来排除误解）：

- **不是"画面没画出来"**：`T3-DIAG` 同帧 `在画=24–25/计划=53`、`失败=0`、`裙边=25/25`，
  地形确实在画，只是每帧花的时间超预算。
- **不是 GPU 窗面路径**：真机被 BUG-0343 策略闸挡着，`t2Raster` 在本段完全没出现
  （`FRAME:` 明细里没有 `ST/t2Raster`）⇒ 与 BUG-0349 的 T2 光栅不是同一层。
- **不是整体 CPU 打满**：`RES: CPU 单核=423.0% 整机=52.9%（8 核）` —— 整机只忙到 53 %，
  仍有大量空核。所以"建块线程抢核"最多只解释一部分，不能解释单块上传 500 ms（见根因 B）。
- **不是 `perfTrace` 记账错**：`ST/terrainSeam` 这一项包的就是一次 `updateSeamStitch` 调用，
  里面没有别的工作；且关掉它之后帧体均直接腰斩（§5 A/B）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（PICO Space Pro `PB3110MGLB140225B`，无线 adb `192.168.31.124:8020`）；舱内视角 |
| 前置 | 产品默认 `terrain path tiled`、`terrain seam on`；有大气岩质天体（地球） |
| 步骤 A（跳变） | 1. `land 200000 2`（拉到 200 km，等 ≥ 10 s 让上一段流式收敛）；2. `res reset` + `adb logcat -c`；3. `land 20 2`；4. **落地后 7 s 内**读 `res`（见下面的窗口陷阱），再等 8 s 读第二次看衰减 |
| 步骤 B（飞行，更接近用户原话） | 1. `terrain seam on`、`cockpit lever 0.50`（零推力）；2. `land 3000 2` 等 15 s；3. `cockpit lever 0.60` 给前进推力，等 4 s 起速；4. `res reset` + `adb logcat -c`；5. 采 12 s 读 `res` / `FRAME:` |
| 触发概率 | 必现（只要驻留集 / 计划集每帧都在变：跳变后的前 ~10 s，或持续飞行时全程） |
| **采样窗口陷阱** | `res` 的帧统计是 **240 样本滚动窗口**：慢帧（108 ms）时覆盖约 26 s，快帧（26 ms）时只覆盖约 6 s。**跳变协议在落地 10 s 后读 `res` 会把尖峰滚掉**，会误判"不复现"（见 §8 第 2 条的教训） |

## 3. 根因

**一句话**：地形流式的**每帧墙钟成本没有任何预算闸**，而 `ST/terrainSeam` 每帧把整张缝合表
从头重算一遍 —— 单这一项就吃掉帧体的约一半。

### 根因 A（已定量，单独成立）：`updateSeamStitch` 每帧全量重算缝合表

> **2026-12-12 已修**（§4.1）。本节的行号与代码形态是**修复前**的快照，保留它是因为
> "病根长什么样"是下一次评审的判据，不是过时的代码地图。

- 路径：`surface/adapter/TerrainSurfaceRig.kt:1578 updateSeamStitch` →
  `surface/TerrainSeamStitch.kt:145 plan` → `chordsFor`（`TerrainSeamStitch.kt:163`）。
- 输入集是 `basis = 本帧计划叶子 ∪ streamer.residentKeys()`，典型 N ≈ 63 叶 + 64 在屏 ≈ **127**。
- `chordsFor(leaf, leaves, ...)` 对**每个**叶子再把 `leaves` 整个扫一遍（`TerrainSeamStitch.kt:170`
  `for (neighbor in leaves)`）⇒ **O(N²) ≈ 1.6 万次**配对判定，每帧都做；
- 真正的成本在采样：每条边 `quads+1 = 25` 个点，每点不是 `field.heightM(...)`（`TerrainSeamStitch.kt:188`）
  就是走弦（`chordHeightAt`，同样要 `heightM`）。`heightM` 的单次成本在 BUG-0116 已实测
  **1.7 µs/次**（换成 15 段频带高度场之后）⇒ 1 万次采样 ≈ **17 ms**，真机（约为 JVM 的 2–4 倍）≈ **35–70 ms**。
- **缓存只在一次调用内有效**：`TerrainSeamStitch.kt:151` 每次 `plan()` 都新建
  `HashMap<ChordKey, DoubleArray>()`。所以只要 `basis` 变化**一块**（下降时几乎每帧都变），
  全部弦都重算。文件头注释写的"缓存只在一次调用内有效"就是这条缺陷的自述。
- 指纹判据本身是对的（`TerrainSurfaceRig.kt:1591–1599`，与迭代顺序无关的逐项混合求和），
  问题在"指纹一变就全量重来"，而不是"变了就只重算变的那几块"。

**设计判据**：`docs/design/tiled-terrain-path.md` §5.1 不变式 **I3「不超预算」**、
§6.2「每帧建 / 传 = **2 / 1**（不变）」、§6.3 降级阶梯「建 / 传超预算 → 停止本帧细化，
计划截断到已排好的前缀」；§10 验收表的地形 tick 口径是 **p95 增幅 ≤ 3 ms**（模拟器行）。
实现里 `TileBudget` / `TerrainStreamer` 对**建 / 传 / 退的条数**有预算，**但对"缝合表重算"没有任何闸**，
也不受 §6.3 的降级阶梯约束 ⇒ 一条设计没覆盖的每帧成本被加进了主线程（B 类缺口，见 §9）。

### 根因 B（疑，需拆）：单块 `pool.upload` 实测 14–538 ms，设计口径 7 ms

- 路径：`TerrainSurfaceRig.kt:990 perfTrace("ST/terrainUpload")` → `pool.upload(...)`
  → `writeShaderParamsIfEnabled` → `pool.show`。
- 上传条数预算**已经生效**（`TerrainStreamer.DEFAULT_MAX_UPLOADS_PER_TICK = 1`、
  `TileBudget.DEFAULT_MAX_UPLOADS_PER_TICK = 1`），所以**不是"一次传太多"**。
- 1 块 = 721 顶点，`replaceWithMeshModel` 的旧口径是 11.5 ms / 1000 顶点 ⇒ 约 **7 ms**（§6.2 表）。
  实测 154–538 ms，**超出 20–70 倍**。

### 根因 C（排除 CPU 计算，指向同一假设）：`terrainLamp` 也会涨到 505 ms

- 路径：`TerrainSurfaceRig.kt:1120 pumpShipLamp` —— 唯一的工作是给最多 25 个槽位各写 2 个
  uniform（`TerrainMeshPool.setShipLamp` → `shader.setParameter` × 2）。
- 25 × 2 = 50 次 `setParameter` 不可能花 505 ms。

**B 与 C 共同指向同一假设**：`setParameter` / `replaceWithMeshModel` 是**跨进程同步调用**
（到 PICO 渲染服务端），服务端积压时调用方线程阻塞。旁证：同一批帧里
`starDustBake / starDustSwap / starDustUpload` 三者数值**几乎相等**（429/423/422、533/532/532）、
`skyDomeBuild` 234 ms、`updateNavSphere` 504 ms、`companion` 725–1373 ms 一起膨胀 ——
这是"整条主线程被挂住、当前栈上谁计时谁背"的形态，而不是各自在算东西。
**该假设未验证**，判别实验见 §6。

### 根因 D（不属于地形，但同期并列为最大项）

同一段下降里还有四项，**不在本记录范围内**，但交接时必须知道它们同时在场：

| 切片 | 实测 | 归属 |
| --- | --- | --- |
| `ST/starDustBake + Swap + Upload` | 40–533 ms（三者数值近乎相同） | 星尘（BUG-0032 / BUG-0065 的已知残余） |
| `ST/skyDomeBuild` | 36–255 ms（换带 / 进大气壳那一帧） | 天穹网格重建 |
| `ST/musicBox` | 9–1117 ms（**播放开始那一帧 1117 ms**） | 音乐盒（音频资源加载，与用户说的"播放前也是一帧一帧"直接对应） |
| `ST/companion` | 725–1373 ms | 蜂鸟 `bird.advance` |
| `ST/updateNavSphere` | 504 ms | 导航球 |

**为什么以前没发现**：① BUG-0361 的 §5「未验证的部分」第 4 条已经写明
"**缝合表重算的单次耗时**（只在集合变化时发生）"没量过 —— 本记录就是这一项到期；
② `ST/terrain*` 这组子切片是 2026-12-12 本轮才加进 `perf` 的，此前缝合表的成本被埋在
`ST/cruiseSurfaceBand` 里，`FRAME:` 只显示"地形带很贵"，看不出是谁吃掉的；
③ 上一轮的真机读数（[`handoff-2026-12-11-real-device-perf`](../handover/handoff-2026-12-11-real-device-perf.md)）
量的是**静止悬停**的稳态帧体，静止时驻留集不变、缝合表根本不会重算。

## 4. 修复

### 4.1 已实施（2026-12-12，根因 A）

**修法 = 候选 1 + 候选 2 一起做**（两条缺一不可：只拆集合、缓存仍在 `plan()` 里，下一帧照样全重算）。

| 改动 | 位置 | 说明 |
| --- | --- | --- |
| 拆分"目标集 / 基准集" | `surface/TerrainSeamStitch.kt` `planForTargets(targets, basis, field, quads, cache)` | `targets` = 要算弦的块；`basis` = 邻居基准（仍必须是计划叶子 ∪ 在屏块） |
| 弦缓存跨帧 | 同文件 `TerrainSeamPlanner` + `ChordCache` | 按「高度场对象不同一 / 种子不同 / `reset()` / 条目 > 2048」失效 |
| 调用点后移 | `surface/adapter/TerrainSurfaceRig.kt` `updateSeamStitch(tiledPlan, field, builds)` | 移到 `streamer.update(...)` **之后**，目标集取 `tick.builds`（≤ 2）；`builds` 为空 ⇒ 直接返回、不构造基准集 |
| 读数改口径 | 同文件 `seamStatsReadout` + `TerrainSeamStitch.stitchStats(basis)` | 纯整数边覆盖统计，不采样高度场；只在 `T3-FRAME`（2 s）与 `terrain status` 调用 |
| 设计口径 | [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §4.4 / §6.2 | 修正"叶子集变化时算一次"的措辞 + 预算表补一行 |

**几何不变**：新口径产出的弦数组与旧全量口径**逐位相同**（`TerrainSeamPlanBudgetTest`
的「结果与全量口径逐点一致」用 `assertArrayEquals(..., 0.0)` 锁住），所以 §4.4 的
C1（≤ 1 cm）/ C2（缝合边裙边 ≤ 1 m）判据一个字都没动。

**修复记录**：[`docs/changes/2026-12-12-terrain-seam-per-frame-budget.md`](../changes/2026-12-12-terrain-seam-per-frame-budget.md)

### 4.2 未实施（下一个根因）

| # | 候选 | 类别 | 现状 |
| --- | --- | --- | --- |
| 4 | 按 §6.3 给缝合表加预算闸（超 X ms 就跳过、下帧补） | 实现 + **设计要补一句** | **暂不需要**：常态成本已压到 0（无建块帧）与 ≤ 2 块（有建块帧）。若以后建块预算上调再回来补 |
| 5 | 缝合表搬到后台 `buildScope` | 纯实现 | 不做：结果只被 `submitBuilds` 消费，异步化要求"表就绪才允许建块"，会把建块推迟、与父级兜底抢时序；当前成本已达标 |
| 6 | `ST/terrainHorizon`（同族缺口，见 §9） | 需先定口径 | **待开发人员决定**：钳重烘频率 vs 贴图创建挪后台 |

**不变式**（修完必须一直成立，写成可断言的句子）：

> 「同一 `basis` 连续两帧调用 `TerrainSeamPlanner.plan` 的第二次必须不产生任何 `heightM` 调用」、
> 「本帧目标集为 N 块时的采样次数 ≤ N × 4 × 25 × 2」、
> 「只给目标块算出的弦与全量口径逐位相同」；
> 同时 §4.4 的缝合判据不变：细块边界顶点与粗块 24 段弦的差 ≤ 1 cm。

## 5. 验证

### 5.1 已实测（真机）

同一段 `land 200000 2` → `land 20 2`，**只差一个开关**，各采 24 s：

| 开关 | `帧体均` | `间隔均 / p95 / 最大` | fps | `ST/terrainSeam` | 热线程 |
| --- | --- | --- | --- | --- | --- |
| `terrain seam on`（产品默认） | **205.5 ms** | 209.2 / 844.4 / 1888.9 ms | **4.8** | 出现 20/22 慢帧，26–209 ms | `AndroidUI=58.6%`、DefaultDispatch 47.1/45.8/40.5% |
| `terrain seam off` | **107.5 ms** | 113.9 / 300.0 / 1444.4 ms | **8.8** | **0 次**（整窗口只有 3 条慢帧） | DefaultDispatch 58.9/54.8/54.0/41.2/38.3%（`AndroidUI` 不在前五） |

⇒ 关掉缝合表重算，**帧体均腰斩（205.5 → 107.5 ms）、fps 翻倍（4.8 → 8.8）**。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 `FRAME:` 子切片 + `res` | 根因 A 定量成立（缝合一开，帧体均翻倍） | **`真机已验证`**（成本归属） |
| 真机 `FRAME:` 子切片 | 根因 B / C 的量级成立（单块上传 / 纯 uniform 写到几百 ms） | **`真机已验证`**（现象）；**机制 `未验证`** |
| `RES: CPU 整机=52.9%（8 核）` | 排除"整机 CPU 打满" | `真机已验证` |

**未验证的部分**（不许省略）：

- 根因 B / C 的**机制**（是否真是渲染服务端 IPC 阻塞）—— 没有任何一条拆到 `pool.upload` 内部的读数；
- `terrain seam off` 那一段的 `107.5 ms` 里还有多少是地形（`terrainUpload` 仍在 14–19 ms）；
- 模拟器上的同形态（模拟器帧间隔 0.7–1 s 时这类"每帧重算"会自锁，见 BUG-0065 的教训，
  但模拟器数字不能填真机预算）；
- 真机上"操作飞船"这一侧（推杆 / 转向）对驻留集变化的**放大效应**没有单独量。

### 5.2 复验（2026-12-12 第二轮，重新构建装包 → 真机独立会话）

**结论：两种协议都复现，根因 A 的成本归属不变；新增两条读数口径事实。**

**协议 A · 跳变**（`land 200000 2` 等 16 s → `res reset` + `logcat -c` → `land 20 2`，同包同机）：

| 读取时刻 | `帧体均` | 间隔均 / 最大 | fps | `ST/terrainSeam`（`FRAME:` 抽样） |
| --- | --- | --- | --- | --- |
| 落地后 **+7 s** | **149.8 ms** | 154.0 / 388.9 ms | **6.5** | 120 / 110 / 61 / 169 ms（6 条慢帧里 4 条含它） |
| 落地后 **+15 s** | 41.8 ms | 48.6 / 388.9 ms | 20.6 | 0 次（已收敛） |

⇒ 尖峰**只在前 ~10 s**。上一轮"24 s 后读 `res` 拿 205.5 ms"是因为那时 `seam` 与流式在整段都没收敛；
本轮同协议在 26 s 后读会得到 **20.4 ms / 38.5 fps**（240 样本窗口已滚过尖峰）——
**这不是"不复现"，是读晚了**。

**协议 B · 持续飞行**（`land 3000 2` → 杆位 0.60 前进，起速后 `res reset` + `logcat -c`，采 12 s；
两次执行同起点同杆位）：

| 开关 | `帧体均` | 间隔均 / p95 / 最大 | fps | `ST/terrainSeam` | `ST/terrainHorizon` |
| --- | --- | --- | --- | --- | --- |
| `seam on` | **103.5 / 107.7 ms** | 109.4–113.1 / 155.6–222.2 / 311–322 ms | 9.1 / 8.8 | 93 / 100 / 106 / 104 / 33 ms | 145 / 148 ms |
| `seam off` | **73.3 / 78.4 ms** | 78.9–83.3 / 155.6 / 233–267 ms | 12.7 / 12.0 | **0 次**（16 条慢帧全无） | **0 次** |

**静止对照**（100 m 悬停、无推力）：`帧体均=20.4 ms / 38.5 fps`，`ST/terrainSeam` 仅落地瞬间 1 次 59 ms
⇒ **静止不触发**，与 §7 第 4 条一致；"操作飞船"才是触发条件。

**新发现（同一条根因，另一个没进预算的切片）**：`ST/terrainHorizon` 145–148 ms（飞行）
与 94 ms（跳变落地那帧）也出现在地形带里，且 `seam off` 时同样归零 ——
它与缝合表同属"每帧在地形带里重算、但不在 §6.2 的建/传预算表里"的一类，修根因时要一起核。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机重装包后 `res` + `FRAME:` A/B（跳变 + 飞行两套协议） | 根因 A 复现，`seam off` 归零、帧体均降 32 %（飞行）/ 73 %（跳变尖峰） | **`真机已验证`** |
| 同一 `res` 读数在不同读取时刻差异巨大 | `res` 帧统计是 240 样本滚动窗口，**必须卡尖峰窗口读** | **`真机已验证`** |

### 5.3 修复后复验（2026-12-12，模拟器 `emulator-5554`）

> 口径：模拟器的绝对数字**不能**填真机预算（KB `05-observed-limits.md`）；这一节只用于
> ① 证明病态形态消失（"每帧重算"→"只有建块帧才算"）、② 证明缝合仍生效。

| 手段 | 读数 | 结论 |
| --- | --- | --- |
| JVM `TerrainSeamPlanBudgetTest` | 63 叶夹具：全量口径 **875** 次 `heightM` vs 只给 2 块 **75** 次（11.7×）；同 basis 第二帧 **0** 次 | 采样量与目标数成正比，与基准集大小无关 |
| 同测试「与全量口径逐点一致」 | `assertArrayEquals(..., 0.0)` 全过 | 几何没变（C1 / C2 判据不受影响） |
| 模拟器跳变协议（`land 200000 2` → `land 20 2`） | `FRAME:` 明细 `ST/terrainSeam` = **11 / 5 / 3 ms**（仅出现在有建块的帧），其余帧**不出现** | 病态形态消失；单片成本与"本帧建 1–2 块"同阶 |
| 模拟器持续下降 22 s（`land 3000 2` → `land 30 2`） | 32 条 `FRAME:` 慢帧行里 `ST/terrainSeam` **1 次 / 3 ms** | 同一条流式链路持续换块时也不再是主项 |
| `terrain status`（同段） | `缝合=55块/96边`、`在画=42/计划=63`、`失衡=35` | 读数仍按基准集统计（不是"本帧建了几块"），缝合覆盖与 JVM 夹具同量级 |
| 同段 `ST/terrainHorizon` | **833 ms**（一次，烘焙完成那帧） | 同族下一根因，见 §9 |

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 A/B（修复前每帧出现 → 修复后只在建块帧出现） | 根因 A 修复成立 | **`模拟器已验证`** |
| JVM 采样次数 / 逐位一致 | 不变式成立 | **`JVM 已验证`** |
| 真机复测 | **未做**（本轮无真机授权，按开发人员要求只在模拟器验） | `未验证` |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.TerrainSeamPlanBudgetTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.TerrainSeamStitchTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.tiled.TiledSeamDepthTest"
```

`TerrainSeamPlanBudgetTest` 是**本 bug 的锁**（设备无关）：它一旦红，说明"每帧要算弦的块数"
又跟基准集绑在一起了 —— 先修它，再谈墙钟。

真机 / 日志判据（本 bug 无法在 JVM 表达"墙钟预算"）：

1. **两套协议都要跑**（缺一不算复测）：
   - 跳变：`land 200000 2` 等 ≥15 s → `res reset` + `logcat -c` → `land 20 2` → **落地后 7 s 内**读 `res`
     （不要等 20 s 以上，240 样本窗口会把尖峰滚掉）；
   - 飞行：`land 3000 2` 等 15 s → `cockpit lever 0.60` → 起速后 `res reset` + `logcat -c` → 采 12 s 读 `res`。
   判据：`FRAME:` 明细里 **`ST/terrainSeam` ≤ 3 ms**（设计 §10 口径），或至少 `seam on` 与 `seam off` 的
   `res` `帧体均` 差 **≤ 5 %**（2026-12-12 复验：跳变 149.8 ms、飞行 103.5–107.7 ms vs 73.3–78.4 ms）。
2. `ST/terrainUpload` 单块 ≤ 15 ms（设计 §6.2 的 7 ms + 着色器参数），不得再出现 > 100 ms。
3. `res` 的 `间隔均` 在下降段 ≤ 33 ms（30 fps）。
4. **根因 B / C 的判别实验**（做根因修复前必须先做这一条）：
   - 把 `ST/terrainUpload` 内部拆成 `upload / place / params / show` 四段再各计时一次；
   - `terrain lamp off` 走一段下降，看 `ST/terrainLamp` 与**同期其它切片**是否一起变小
     （一起变小 ⇒ 主线程被挂住；只有它变小 ⇒ 它自己就是成本）。

**读数通道的坑**（本轮踩到）：

- `T3-FRAME`（唯一带 `地形tick p50/p95` 的读数）**只在地表 Stage 打**
  （`content/SurfaceWorldRig.kt:3685 logFrameReadoutOnce`，由 `SurfaceWorldRig.advance` 驱动）。
  舱内 / 舷窗视角看不到它，必须用 `FRAME:` 的 `ST/terrain*` 切片。
- `FRAME:` 慢帧行是**节流抽样**（阈值 50 ms + 限流），不能用"行数"估频率；
  频率与均摊值只能读 `res`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"只在集合变化时发生"= 每帧发生**。写完一句成本描述必须换算成"每帧 / 每秒几次"：
   下降时驻留集**每帧都在变**，所以 BUG-0361 的"集合指纹不变则跳过"等价于"从不跳过"。
   凡是拿"变化才做"当性能前提的地方，都要先问"那它多久变一次"。
2. **缓存的作用域写错，等于没有缓存**。`HashMap` 建在 `plan()` 里面、注释还写着
   "缓存只在一次调用内有效" —— 注释诚实地记录了缺陷，但没人把它当缺陷读。
   评审时看到"只在一次调用内有效"这类措辞，应当当成红灯。
3. **`perf` 切片要在加功能的那一轮就加**。缝合表是 2026-12-11 加的，切片是 12-12 才加的，
   中间所有读数都只能说"地形带很贵"。新增一条每帧路径 = 新增一个切片，这是记账的一部分。
4. **静止悬停的帧率不能代表飞行帧率**。上一轮真机读数（23.5–66.7 ms）量的是稳态，
   而用户在说"**操作**飞船时卡顿"：操作 ⇒ 驻留集变 ⇒ 才触发本缺陷。
   性能验收必须包含"运动中"这一组档位。
5. **一个纯 uniform 写涨到 505 ms，说明量到的不是它自己的 CPU**。判断"某项是不是真的在算"
   有一个便宜的判据：看它**同期是不是所有项一起涨**。一起涨 ⇒ 主线程被挂住；
   只有它涨 ⇒ 它自己就是成本。本轮 `terrainLamp` 就是这条判据的反向用法。
6. **A/B 必须同起点**。第一次 A/B 是"seam off 在高空、seam on 在低空"，
   差值是 175 → 108 ms，几乎不可归因；改成"同一 200 km 起点、各自下降 24 s"后
   才是 205.5 → 107.5 ms 这个可引用的数。另外 `terrain seam on|off` 会触发
   `重建 N 块`（本轮 53 块），**采样必须等重建结束再开始**。
7. **`res` 的帧统计是 240 样本滚动窗口，读晚了等于没量**（2026-12-12 第二轮踩到）。
   同一协议在落地后 +7 s 读是 149.8 ms / 6.5 fps，+26 s 读变成 20.4 ms / 38.5 fps ——
   快帧时这个窗口只覆盖约 6 s。**读数时刻是判据的一部分**，必须写进复现步骤，
   否则下一个人会得出"不复现"的相反结论。
8. **"摆位"不等于"操作"**。`land` 只是把船搬到位，落地后流式 ~10 s 就收敛；
   用户说的"操作飞船时"是**持续给推力 / 转向让驻留集每帧都在变**，那一段才是全程卡。
   验性能要区分"摆位后的一次尖峰"与"运动中的持续成本"。

**如果只能留一句**：把"变化才做"的每一处，都换算成"每帧几次"，再问它是否 ≤ 帧预算。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-12 | 真机 `PB3110MGLB140225B` | 舱内 `land 200000 2` → `land 20 2`，`terrain seam on` | —（首次） | — |
| 2 | 2026-12-12 | 同一台真机，**重新构建装包 + 独立会话** | ① 同协议跳变；② `land 3000 2` + `cockpit lever 0.60` 持续飞行 | 上一轮只量了"跳变"且读数时机单一，**误以为 24 s 窗口内的均值就是常态**；`res` 240 样本窗口把尖峰滚掉后读数会变成 20.4 ms，一度判为"不复现" | 增加"持续飞行"协议；确认尖峰只在前 ~10 s；新增 `ST/terrainHorizon` 同类切片（145–148 ms）；`seam off` 飞行帧体均 73–78 ms vs `on` 103–108 ms |

## 9. 未决 / 边界

- **根因 A 已修（模拟器已验证），真机未复测**：复测要看的是 `ST/terrainSeam` 是否只在
  `tick.builds` 非空的帧出现、且 ≤ 3 ms（§6 判据 1）。若真机仍见 30 ms 以上，
  说明真机 `heightM` 单价远高于 1.7 µs，要把"弦采样点"再降一档（如按块级别缓存整条边的端点）。
- **`ST/terrainHorizon` 是同症状的下一个根因，未修**：模拟器同段下降单次 **833 ms**
  （2026-12-12，`cruiseSurfaceBand` 内，烘焙完成那一帧）；真机 94–148 ms（§5.2）。
  机制已定位到 `pumpHorizonShadow` 在主线程做的三件事：`createTextures`（3 张
  `TextureResource.create`）+ `bindHorizonTextures` + 重写 ≤ 64 个槽位的 UV 基。
  修法有两条，**需要口径**（`research-before-decide.mdc`）：
  ① 把重烘频率按时间预算钳住（如 ≥ 0.25 s 才允许下一次，飞行中阴影陈旧 0.25 s）；
  ② 把贴图创建挪到烘焙协程里（依赖"`TextureResource.create` 是否要求主线程"这一未验证平台事实）。
- **B 类设计缺口**：`tiled-terrain-path.md` §5.1 / §6.2 / §6.3 的预算只覆盖"建 / 传 / 退的条数"，
  **没有覆盖"每帧在主线程上的地形总墙钟"**（船灯 uniform、地平线重写、细节贴图绑定都不在预算里）。
  缝合表这一项本轮已按"只算必要块"压下去，但"要不要写成硬闸"仍未决定。
- 根因 B / C 的 IPC 假设**未验证**；如果成立，它的修法不在地形侧
  （减少每帧 `setParameter` 次数 / 把 uniform 合并成一次批量写），
  可能需要平台侧确认"`setParameter` 是否同步"。
- 本记录**不覆盖**同期并列为最大项的四项（星尘 / 天穹 / 音乐盒 / 蜂鸟 / 导航球），
  它们的现象与归属见 §3 根因 D 的表；不要把它们算进地形的账，也不要用地形的修法去"顺带"改它们。
- `terrain seam off` 会复现 BUG-0361 的长直边台阶 —— 它**不是**可用的产品降级方案，
  只能作为取证手段。
