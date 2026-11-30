# BUG-0230：飞起来地面就空 / 块算完不上传 / 贴脚的地面一帧变粗一帧变细

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-29 |
| 最后更新 | 2026-11-29 |
| 状态 | **已修复 · 待模拟器人眼** |
| 复现次数 | 1（负责人 2026-11-29 报告「地形动态加载/距离分级渲染似乎都有问题」） |
| 影响模块 | `surface`（`TerrainStreamer` / `TiledTerrainPlanner` / `TileResidency` / `TerrainSurfaceRig`） |
| 回归锁 | `TiledStreamSimulationTest`（4 例，含 4 档速度 × 修前/修后 + 两项消融 + 槽位余量）、`TerrainStreamerTest`、`TileResidencyTest`、`TiledTerrainPlannerTest` |
| 相关文档 | 调研 [`terrain-lod-streaming-research.md`](../design/terrain-lod-streaming-research.md) · 修改报告 [`2026-11-29-tiled-stream-holes-and-thrash.md`](../changes/2026-11-29-tiled-stream-holes-and-thrash.md) · 设计 [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §4.3 / §5.2 / §6 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「地形动态加载/距离分级渲染似乎都有问题，关于场景画面的分级动态加载，
> 建议你先查阅相关资料，参考优秀的开源项目实现来对照当前项目实现，尝试优化画面加载/渲染的方案和相关算法」

| 关键词 | 说明 |
| --- | --- |
| `地形动态加载` `分级加载` `LOD` | 用户原话，最直接的检索词 |
| `地面不加载` `飞起来地面是空的` `脚下没有地` `天光漏出来` | 观测形态：飞行中地表整片缺失 |
| `一帧粗一帧细` `块在闪` `地形抖动` `跳变` | 抖动形态：分裂/合并振荡 |
| `上传 0 块` `onBuildFinished` `recentWantedChunks` `lastWantedChunks` | 代码侧检索词 |
| `protectedAncestors` `pinnedChunks` `forbidHoles` | 父级兜底 |
| `minLeafEdgeM` `MAX_NEW_CHUNKS_PER_SECOND` `DEFAULT_NEW_TILES_PER_SECOND` | 常量 |

**可观察的行为**：

- 在低空以 **≥ 50 m/s** 掠过地表：脚下与近景**整片没有几何**（不是"糊"，是完全空的，能看到天空/雾）
  并且**持续整个航段**，不是加载几秒后补上。
- 悬停（0 m/s）时：**约 0.5 s 才开始出现地面**，1 s 内长满——也就是说"加载慢"在静止时也存在，
  但能自愈；一旦移动就**永远追不上**。
- 以 150 m/s 飞过：叶块计划在相邻帧之间反复分裂又合并（仿真 7.23 次/帧），画面出现"贴脚一圈在闪"。

**不成立的行为**（排除误解）：

- ❌ 不是"槽位不够"：仿真里 `在画均 = 0.0` 而槽位有 64，槽位是**空的**。
- ❌ 不是"规划器没算出来"：同一帧计划内的叶子恒为 63，覆盖半径 6.3–6.9 km（正确）。
- ❌ 不是"上传太慢"：上传总次数 64 次里有 63 次紧接着被归还——**上传与归还同步发生**。
- ❌ 不是"雾/远景问题"：近景 2 km 内的洞帧率同样是 240/240。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM 逐帧仿真（`TiledStreamSimulationTest`）；生产路径 `TerrainPath.TILED`（2026-11-28 起为默认） |
| 前置 | 地球（`radius 6371 km`、`seed -4213041532`）、眼高 5 m、地速 10 / 50 / 150 m/s、建块延迟 3 帧、30 fps |
| 步骤 | 1. 按帧推进：规划 → 准入 → 建块（3 帧后完成）→ 上传（1 块/帧）→ 归还；2. 每帧统计"计划叶子是否被自己/祖先/后代覆盖" |
| 触发概率 | **必现**（≥ 50 m/s 时 240/240 帧） |

## 3. 根因

**一句话**：四件事同时错 —— **算完的块被当场丢弃**（根因 A，致命）、**父块被 LRU 顶掉**（B）、
**准入速率低于换块速率**（C）、**单阈值分裂/合并**（D）。A 单独成立即可让地面 100% 空；
B 让"洞"从"慢一拍"变成"真的缺"；C 让高速时永久欠账；D 制造抖动与无效建块。

- **根因 A（`TerrainStreamer.kt:onBuildFinished`）**：完成判据是
  `lastWantedChunks.contains(key) || lastPinnedChunks.contains(key)`，即**只认本帧计划**。
  建块是异步的（实测 1–3 帧），移动时块算完的那一帧早已出计划 ⇒ `releaseSlot(key)` 当场丢弃。
  仿真读数：50 m/s 下"上传 64 / 归还 65"——**净在画 0**。
- **根因 B（`TerrainSurfaceRig.kt` 的 `pinnedChunks`）**：瓦片流分支只有
  `TerrainLodPolicy.millimeterPinnedChunks(...)`（毫米级钉住），`TileResidency.protectedAncestors`
  **写好了但没接进去**。于是父块没有任何保护，槽位一紧就被 LRU 淘汰，
  而子块还在路上 ⇒ 那片区域**真的没有任何几何**。这与 Cesium `forbidHoles` 要治的是同一个病。
- **根因 C（`TerrainStreamer.DEFAULT_MAX_NEW_CHUNKS_PER_SECOND` = 8 / `TileBudget` = 12）**：
  换块速率随**地速**线性增长（叶子边长 `e`、地速 `v` ⇒ 每秒跨过 `v/e` 条边界）。
  50 m/s 实测 0.46 块/帧 ≈ 14 块/秒、150 m/s ≈ 27 块/秒；准入 8–12 ⇒ 计划永远欠账。
- **根因 D（`TiledTerrainPlanner.plan`）**：只用 `ratio > 1.0` 判断，分裂与合并共用同一阈值。
  边界附近的节点两帧内来回翻；每翻一次付"建 30 ms + 传 9 ms"，把上传预算全吃在换块上。

**为什么以前没发现**：规划器单测只断言"某帧的**计划**覆盖球冠"，流式器单测只断言"槽位守恒"。
两者都**不跨帧**，所以"跨帧后算完的块还有没有人要"这件事**没有任何判据**。
另外 `TILED` 是 2026-11-28 才转正的默认路径，此前生产走环带（36 块、整环刷新），缺陷被路径掩盖。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `recentWantedChunks`（FIFO，容量 `2 × slotCapacity` 帧的历史）：算完的块只要近 2 个容量的时长内被想要过，就**收下并上传**；真不需要的由后续 LRU 归还 | `TerrainStreamer.kt:onBuildFinished` / `update` |
| 2 | 暴露 `residentKeys()`，由 `TileResidency.protectedAncestors` 算"每个未驻留叶子的**最近一层**已驻留祖先"，进 `pinnedChunks` | `TerrainStreamer.kt`、`TileResidency.kt`、`TerrainSurfaceRig.kt` |
| 3 | 保护粒度从"整条祖先链"改成"最近一层"（上层已被它盖住，多保护纯浪费槽位） | `TileResidency.kt` |
| 4 | 瓦片流准入 12 → **24 块/秒**（= 1 块/帧上传预算的 80%）；环带保持 8（整环刷新不需要那么高） | `TileBudget.kt`、`TerrainSurfaceRig.kt` |
| 5 | `mergeHoldRatio = 0.8` + `shouldKeepExpanded`：分裂与合并用两套阈值 | `TiledTerrainPlanner.kt` |
| 6 | `minLeafEdgeM` 4 → **12 m**（高度场最高几何波长 1.8 m 的 6.7 倍） | `TiledTerrainPlanner.kt` |
| 7 | `leafCrossSeconds = 0.5`：`e_min = max(12, 0.5 s × 地速)`，换块速率钉在 ≤ 20 块/秒 | `TiledTerrainPlanner.kt`、`TerrainSurfaceRig.kt`（地速由锚点方向角位移算，快攻慢放） |

**不变式**（修复后必须一直成立）：

> ① 任一帧的近景（2 km 内）计划叶子，都必须"自己在画 / 祖先在画 / 后代在画"三者之一；
> ② 一块从提交到上传完成之间，不允许因为它"出了本帧计划"而被丢弃；
> ③ 稳态下 `上传总 ≥ 归还总`（否则就是在画数在净减）；
> ④ 瓦片流的每秒新块准入 ≥ 同速度下的实测换块速率。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 逐帧仿真（`TiledStreamSimulationTest`，4 例） | 0/10/50/150 m/s 下近景洞帧 **240 → 0**、在画均 0.0–54.7 → **57.9–62.9**、翻转 7.23 → 0.89 | `模拟器已验证`（仿真口径） |
| 消融（`滞回与父级兜底各自的贡献`） | 关掉父级兜底 ⇒ 有洞帧 43→84（10 m/s）、65→143（50 m/s）⇒ 兜底**单独贡献一半** | 同上 |
| 槽位余量（`槽位与归还预算的余量`） | 64 槽 + 归还 1 已够；80 槽不改善；300 m/s 下 64 槽 + 归还 2 时近景洞帧仍为 0 | 同上 |
| JVM 全量 | `:app:testDebugUnitTest` 4461 例全绿 | `模拟器已验证`（JVM） |
| 模拟器产品路径（**舱内贴地机位**：`land 5 2 23 10` → 5 m 悬停，窗面地形接管 rig，非 T3） | 稳态 `在画=63/64 在飞=0 待传=0 空闲=1 兜底=0`、`地速=2.7…5.7 m/s` 期间**读数不变**；故意 `terrain path ring` → `tiled` 整片重建，`在画` 单调 2→7→12→17→22→27→33→39→43→48→52→63（≈4.5 s 长满），**全程无回退、无槽位泄漏**；`res` 帧 29.8 fps / 帧体均 20.4 ms | `模拟器已验证`（读数；**rig 属 `PortholeEditorHost` 的窗面接管**，不是 T3 Stage —— 见交接 §6.3） |
| 模拟器人眼（低空 50 m/s 长航段） | **未做** | `未验证` |

**未验证的部分**：

- 模拟器上真实 50/150 m/s 长航段的**人眼观感**（仿真只证明"几何覆盖在"，不证明"看不出切换"）。
- 真机上传代价是否仍是 1 块/帧（仿真按 9.29 ms/块 的模拟器实测值建模）。
- `v × 0.5 s` 在 300 m/s 以上是否过粗（仿真只到 300 m/s）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.tiled.TiledStreamSimulationTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.tiled.*" --tests "com.spacetraveler.surface.TerrainStreamerTest"
```

判据（读 `SIM` 行）：

- `修复前` 变体必须**保持**"50 m/s 在画均 ≈ 0.3、近景洞帧 240"——它是反向锁，
  一旦有人把 `recentWantedChunks` 之类去掉而基线读数变了，说明基线本身失真了。
- `修好后` 变体：0/10/50/150 四档 `近景洞帧 = 0`；`在画均 ≥ 55`；`150 m/s 翻转/frame ≤ 1.2`。

人工 / 日志判据（模拟器）：

- `adb logcat` 抓 `TILED-` 前缀：稳态不应持续出现 `TILED-EVICT` 与 `TILED-BUDGET` 同时刷屏。
- 连拍 3 帧（`emulator-screenshot` 技能 §3）判"脚下地面帧间差是否只来自位姿"。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"异步"与"每帧重算的计划"天然冲突**：只要计划每帧全量重算，
   任何"按本帧计划收结果"的判据都会在移动时失效。**结果接收方必须用时间上的宽容窗口，不是快照。**
2. **单测只测一帧 = 什么都没测**：LOD 的两个组件各自"正确"，接起来的跨帧行为是错的。
   凡是"延迟 + 预算 + 缓存"三者同时存在的模块，**必须有逐帧仿真**。
3. **父级兜底写好不等于接上**：`protectedAncestors` 在 2026-11-28 就写好了，
   但只接在环带分支上；瓦片流分支传的是另一条策略。**新路径接进组合根时要逐条核对"哪些参数没传"。**
4. **下限不是手感值**：4 m 叶边长看着更"精细"，实际在 1.8 m 波长的场上完全是过采样——
   多付 4 倍换块、画面 0 变化。**最小叶边长应由数据带宽反推。**
5. **准入速率必须 ≥ 消耗速率**：8 块/秒在一个"每秒要换 14–27 块"的场景里不是"稳一点"，是**永久欠账**。

**如果只能留一句**：LOD 的病不在"分级"，在"分级之后谁还留着"——**丢弃判据与准入速率比细化算法更容易把画面打空。**

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-29 | JVM 仿真（复现生产参数） | 50 / 150 m/s 直线飞行，300 帧 | —（首次） | — |

## 9. 未决 / 边界

- 顶点 morph（消除分裂瞬间的跳变）没做，属 `gpu-dual-path.mdc` 真机版范围；当前靠滞回把切换频率压下来。
- `maxLeafCount = 64` 与 `TileBudget` 的槽位目标耦合；若将来上调槽位，`recentWantedChunks` 的容量系数要一并复核。
- 仿真不建模"同一帧内多块同时上传"的竞争，真机若上传更慢，需把 `DEFAULT_MAX_NEW_TILES_PER_SECOND` 跟着下调（保持 ≈ 上传吞吐的 80%）。
