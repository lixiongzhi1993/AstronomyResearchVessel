# BUG-0065：贴天体表面 / 行星系内高速超巡时画面卡顿

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-10 |
| 最后更新 | 2026-11-10 |
| 状态 | **T2 表面侧已修复**；**巡航侧仍有残余**（`cruiseOrbitSwap` 79–95 ms / 每 4 帧一次，见 §12，修复方案待拍板）（模拟器已验证；真机未验证） |
| 复现次数 | 2 |
| 影响模块 | `universe`（`PortholeSpace.showOrbitRings` / `showSurfaceView`）、`surface`（`SurfaceViewRasterizer` / `TerrainSurfacePainter` / `SurfaceViewAdapter` / `TerrainHeightField`）、`navigation`（`OrbitRingRefreshGate` / `SystemOrbitRings`） |
| 回归锁 | `SystemOrbitRingsTest."超巡低帧率下 重建频率由帧数下限约束"`（帧门控）· `surfaceRasterDecision` 四分支单测 · `TerrainScalarOverloadTest`（法线带限后与向量版仍逐位一致） |
| 相关文档 | KB C31 / C43 / **C50**（后台建贴图）· `docs/design/landing-and-terrain.md` §6.1 · `docs/changes/2026-11-10-frame-budget-and-off-main-thread-texture.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前在天体表面时，以及行星系内巡航速度较快时画面卡顿怎么回事？天体表面卡顿我怀疑是所有画面采用实时渲染，没有预加载+缓存导致的。」

| 关键词 | 说明 |
| --- | --- |
| `卡顿` / `掉帧` / `一顿一顿` / `速度越快越卡` | 用户口径 |
| `贴表面` / `半角 80°` / `曲壳带` / `T2` | 表面场景 |
| `超巡` / `SUPERCRUISE` / `满杆` | 巡航场景 |
| `ST/systemCruise` / `ST/cruiseOrbitRings` / `ST/cruiseSurfaceBand` / `ST/t2Raster` / `ST/t2Upload` | `FRAME:` 明细里的切片名 |

**可观察的行为**（模拟器前台、6 扇窗、3 扇活跃）：

- 贴行星表面（`planet 80`，曲壳带半角 80°）时 `res` 读数：帧间隔 **683–1000 ms**、帧体 **680–1217 ms**
  （对比同一台机静止基线：间隔 42 ms、帧体 15.5 ms、**23.6 fps**）。
- 行星系内超巡满杆时：帧间隔均 **108.9 ms**（p95 291.7、最大 1166.7），帧体均 **82.3 ms**、最大 **960 ms**；
  慢帧日志里 `ST/systemCruise` 占 96%，其中 `ST/cruiseOrbitRings` 单次 **201–852 ms**。
- 两种场景都表现为「速度/贴近程度越大，卡顿越重」，且帧越长下一帧越重（见 §3 的正反馈）。

**不成立的行为**（用来排除误解）：

- ❌ 不是 GC 分配问题：`BUG-0011` 的每帧兆级分配早已修掉，本次慢帧明细里没有 `GC` 相关切片，
  内存 PSS 稳定（261–279 MB，峰值 RSS 632–654 MB）。
- ❌ 不是「窗太多」：同一场景 `休眠跳过 3 扇`，实际只有 3 扇在画。
- ❌ 不是天体的 CPU 生成（行星系 / 地形高度场都有缓存命中）：`ST/cruiseProximity` 只有 2–7 ms。
- ❌ 不是平台省电降频：测前已用 `SetForegroundWindow` 把模拟器窗口调到前台（KB C43），
  静止时能跑 23.6 fps 就是同一条件下的对照。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（6.1.0，前台、`adb forward tcp:8766`）· 模拟器帧间隔由 KB C31/C43 决定 |
| 前置 | 太阳系开局 → `tier super` + `lever 1`（巡航）；或 `lever 0` + `planet 80`（表面） |
| 步骤 | 1. `tools\ui-auto\input.ps1 -Action focus -Title "PICO Emulator"`（必须前台）2. `tools\debug\send-command.ps1 "res reset"` 3. 等 12–16 s 4. `send-command.ps1 "res"` + `adb logcat -d -s SpaceTraveler \| Select-String "FRAME:"` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：两条独立的「每帧全量重算」路径，且它们的节流判据都以**时间间隔**为准；
模拟器一帧本来就有 0.7–1 s，判据于是一帧不落地放行 ⇒ 每帧重算 ⇒ 帧更长 ⇒ 下一帧更会放行。

- **根因 A（表面）：T2 曲壳带每帧把 3 扇窗各重画一遍，且每次新建 GPU 贴图**
  （路径：`PortholeSpace.showSurfaceView` → `SurfaceViewRasterizer.render` + `SurfaceWindowMaterialSlot.upload`）
  - 时间闸 `SURFACE_VIEW_MIN_INTERVAL_NANOS = 200 ms` 是**下限间隔**：帧间隔 700–1000 ms 时永远满足，
    于是每帧都按「全质量」重画；实测 `本帧画 3 扇` 每条 `SURFACE-VIEW` 日志都出现。
  - 单扇 128×85 = 10,880 纹素，实测 **189–336 ms/扇**（`ST/t2Raster` 3 扇 567–1008 ms）。
    每纹素约 17–31 µs：`heightForTexelM`（大陆 2 层 + 细节 7 层）+ `normalAtInto`
    （4 × `heightM` ≈ 36 层噪声，占 80% 以上）+ `NearSurfaceDetail`（FastNoiseLite 域扭曲）。
  - **法线几乎白算**：半角 80° 时纹素地距 ≈ 2.15 km，`detailWeightForTexel` 只给出 **≈0.058** 的权重，
    法线只按 5.8% 混进颜色，却付了全价（代码里的门槛是 `detailWeight > 0.0`）。
  - 每次换图都走 `TextureResource.create(bitmap)` + `close(旧图)`（`SurfaceViewAdapter.kt`），
    实测 `ST/t2Upload` 3 扇 **93–171 ms**，外周档下另一次测量出现 **936–2521 ms**（平台侧对象成本，抖动很大）。
    平台 `TextureResource` **没有**「更新已存在贴图像素」的 API（官方 api-reference 只有
    `create(Bitmap)` / `load(path)` / `close()`），所以这条路径无法改成原地更新。
  - 与设计注释的偏差：`PortholeSpace` 的常量注释写「128×59 约 15–20 ms」，本次 128×85 实测 189–336 ms
    （10–17 倍）。差异主因是半角 80° 时细节权重从 0 抬到 0.058（法线由「不算」变成「全算」），
    以及 `128×131` 这类更高窗比（16,768 纹素）。

- **根因 B（巡航）：行星轨道线在超巡时几乎每帧全量重建**
  （路径：`PortholeEditorHost.refreshOrbitRings` → `SystemOrbitRings.pathsOf` → `createOrbitRingMeshModel` → `MeshResource.replaceWithMeshModel`）
  - 门控是相对位移 `0.05% × 到主星距离`（`OrbitRingRefreshGate`）。超巡标称速度下**每帧位移 ≈ 0.0032 AU**：
    船在 3.3 AU 处时相对位移 ≈ **0.097% > 0.05%** ⇒ 每帧通过。船越靠近主星，越必然每帧通过。
  - 每次重建 13 条线 × 240–480 段 ≈ 12k–25k 顶点，全部重新生成（Kotlin 侧逐段 `unitOf`/`sideOf`）
    再 `replaceWithMeshModel` 整块上传 ⇒ 实测 **201 / 213 / 310 / 219 / 524 / 852 ms**。
  - 设计注释里的「一帧走的距离只让方向变几毫角秒」是**亚光速 + 真机 14 ms 帧**的前提；
    超巡 + 模拟器 1 s 帧时，一帧走的是「一个真实秒」的距离，角位移本来就超过 1 px。

**两条根因各自单独成立**：表面场景 `cruiseOrbitRings` 为 0（行星数少 / 门控未通过），
巡航场景 `t2Raster` 为 0（不在曲壳带）。它们共用一个放大器：
**判据只用「时间」不用「帧数/工作量预算」，低帧率会反过来让判据放行更多工作。**

**为什么以前没发现**：

1. `FRAME:` 日志的明细拼接有运算符优先级缺陷——`if (…) "A" else "B" + 明细` 里的 `+` 只绑在 `else`
   分支，于是**「在等引擎 / 渲染」时明细整段丢失**；而模拟器慢帧恰好全落在这一支。
   本轮补了括号才看到切片名（`ST/cruiseOrbitRings` 此前从没出现在日志里）。
2. `ST/cruiseOrbitRings` / `ST/cruiseSurfaceBand` / `ST/t2Raster` / `ST/t2Upload` 此前**没有埋点**，
   `ST/systemCruise` 是一个 3000 ms 的大黑盒。
3. 表面场景的 15–20 ms 单价是在低半角（细节权重 0）下量的，没有覆盖 80° 大半角。

## 4. 修复

**已修复（2026-11-10）**。五处改动，按"降频 → 降单价 → 移出主线程"三层：

| # | 改了什么 | 关键路径 | 针对 |
| --- | --- | --- | --- |
| 1 | `normalAtInto` 加 `detailWeight` 参数：差分的四个采样点改走**带限高度场**，权重 ≤ 0 直接返回球面法线（0 次噪声） | `surface/TerrainHeightField.kt` | 根因 A 的 36 层噪声 |
| 2 | 着色器加 `NORMAL_DETAIL_MIN_WEIGHT = 0.15` 门槛：权重低于它**根本不调用** `normalAtInto` | `surface/TerrainSurfacePainter.kt` | 同上（80° 半角时权重只有 0.058） |
| 3 | `showSurfaceView` 拆成两阶段：判定收集候选 → 按**帧预算 25 ms** 逐扇画，超预算的延后到下一帧（"没图 → 注视窗 → 最久未刷新"优先） | `universe/PortholeSpace.kt` | 根因 A 的"一帧画 3 扇" |
| 4 | 贴图创建移出主线程：主线程只准备 `Bitmap`，`TextureResource.create` 走 `ST-T2-Upload` 单线程执行器，回主线程换绑；后台失败则永久降级回主线程 | `surface/adapter/SurfaceViewAdapter.kt` + `universe/PortholeSpace.kt` | 根因 A 的 `t2Upload` 800–919 ms |
| 5 | `OrbitRingRefreshGate` 加**帧数下限** `ORBIT_RING_MIN_FRAME_GAP = 4`（换锁定绕开）；`SAMPLES_PER_RING` 240 → 128 | `navigation/OrbitRingRefresh.kt` + `SystemOrbitRings.kt` | 根因 B 的每帧重建 |

**不变式**（修复后必须一直成立）：

> 在模拟器前台、6 扇窗（3 活跃）条件下，超巡满杆与贴表面（半角 80°）两个场景的
> `帧体` 均不超过相邻两次重建的重建成本之和，且**不允许出现「每帧都重建」** ——
> 即 `ST/cruiseOrbitRings` 与 `ST/t2Raster` 的单帧出现频率必须由**帧数下限**约束，
> 不能只靠时间间隔（帧间隔 > 阈值时时间判据恒真）。

落地后的三条具体判据：

1. `ST/T2-Upload` 线程存在且 `ST/t2Upload` **不再出现在 `FRAME:` 明细里**（上传已不在主线程）。
2. `SURFACE-VIEW` 日志的「本帧画」恒为 **1 扇**（帧预算生效），不再是 3。
3. `ST/cruiseOrbitRings` **不是每帧出现**，单次 < 40 ms。

## 5. 验证

### 5.1 修复前（2026-11-10 上午）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 + `res` + `FRAME:` 明细 | 静止 15.5 ms/帧 → 超巡 82.3 ms（尖峰 960 ms，96% 在 `cruiseOrbitRings`）→ 表面 680–1217 ms（96% 在 `cruiseSurfaceBand`，其中 `t2Raster` 567–1008 + `t2Upload` 93–171） | `模拟器已验证` |
| 同一终端复测（6 窗 / 3 活跃） | 表面 `帧体` 2036–3087 ms，`t2Upload` **1525–2517 ms**、`t2Raster` 503–1400 ms、「本帧画 3 扇」 | `模拟器已验证` |

### 5.2 修复后（2026-11-10 16:47–16:50，同一台模拟器）

| 场景 | 指标 | 修复前 | 修复后 | 变化 |
| --- | --- | --- | --- | --- |
| 贴表面 80°（纹素地距 2147 m） | `帧体均` | 1118 ms | **157.9 ms** | −86% |
| 同上 | `帧体最大` | 6076.9 ms | **256.7 ms** | −96% |
| 同上 | CPU 单核 | 45.3% | **20.2%** | −55% |
| 同上 | `ST/t2Upload` | 800–919 ms（明细里） | **不再出现**（移到 `ST-T2-Upload` 线程，占 1.7%） | 移出主线程 |
| 同上 | 「本帧画 N 扇」 | 3 | **1**（预算延后 2） | 帧预算生效 |
| 超巡满杆 | `帧体均` | 82.3 ms | **21.1 ms** | −74% |
| 同上 | `帧体最大` | 962 ms | **56.7 ms** | −94% |
| 同上 | `ST/cruiseOrbitRings` | 201–852 ms | **7–24 ms** | −96% |
| 同上 | CPU 单核 | — | **10.7%** | — |

**关键结论（平台事实，已回写 KB C50）**：

- `TextureResource.create` 可以在**后台线程**调用 —— 官方 api-reference 它没有 `@MainThread` 标注，
  实测在 `ST-T2-Upload` 线程上创建并回主线程 `setBaseColorTexture` 成功，**没有** `CalledFromWrongThread`
  或 `INVALID_CONTENT`，画面正常。
- 它的**单次成本是 800–919 ms**（128×85 与 128×131 一样慢 ⇒ 平台对象成本，与像素数无关）。

**未验证的部分**：

- 真机单价。模拟器上 `t2Raster` 单扇仍是 **130–270 ms**（3 扇窗轮转，摊到每帧 ~50–90 ms），
  真机预计 1/3–1/5，但**没量过**，不进性能预算。`未验证`。
- 帧间隔恒为 1000 ms（`res` 的 `间隔均`），这是模拟器自身的出帧节流，与本次改动无关；
  所以本次结论以 **`帧体`** 为准，不以 fps 为准。`模拟器已验证`（口径说明）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

1. 模拟器窗口**必须前台**（KB C43），否则读数是 1–4 fps 的平台节流，结论全废。
2. `res`：静止基线的 `帧体均` 应 < 20 ms。
3. 超巡满杆 15 s：`FRAME:` 明细中 `ST/cruiseOrbitRings` **不是每帧出现**（低于 1/3 帧），
   且单次不再超过 100 ms。
4. `planet 80` 后 15 s：`FRAME:` 明细中 `ST/t2Raster` **不是每帧出现**，
   单帧 3 扇合计 < 200 ms；`SURFACE-VIEW` 日志的「本帧画 N 扇」不再是每条日志都是 3。
5. **新增**：`FRAME:` 明细里**不允许再出现 `ST/t2Upload`**；
   出现即说明后台上传又退回主线程了（查 `SURFACE-VIEW: 后台建贴图失败` 日志）。
6. **新增**：`res` 的热线程里应能看到 `ST-T2-Upload`（在 T2 带内），占单核 < 5%。
7. **新增**：`SURFACE-VIEW` 日志里的「本帧画」应为 1，且带「预算延后 N 扇」。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **时间间隔不是节流，是「上限频率」的近似**。帧间隔超过阈值时，时间判据恒真，
   等于「每帧都画」。凡是「每帧重算 N 毫秒」的东西，节流判据必须同时有**帧数下限**
   （对照：`OrbitRingRefreshGate` 的 `MIN_MOVE_AU` 是同一个思路，但它对超巡不够）。
2. **埋点要先能打出来**。这次的明细被一个 `if/else` 的运算符优先级吃掉了整整一天的量，
   而「看不到切片名」和「切片不存在」在日志上长得一模一样。
3. **单价要按最贵的输入量**。T2 的 15–20 ms 是细节权重 0 时的数；
   半角 80° 时权重 0.058 让法线从「不算」变成「全算」，单价涨 10 倍以上。
4. **平台的「对象成本」在模拟器上是百毫秒级**：`TextureResource.create` 没有更新 API，
   每帧换图 = 每帧新建 + 释放。要降本只能降频率 / 降分辨率，不能指望「原地更新」。
5. **「必须在主线程」要先查证再信**。项目里两处注释写着「`TextureResource.create` 必须在渲染线程调用」，
   但那是**推断**，官方 api-reference 并没有 `@MainThread` 标注。实测放到后台线程创建完全可行
   （KB C50），而这一步就把 `帧体` 从 1118 ms 砍到 158 ms —— **比前面四项加起来还多**。
   凡是"平台对象成本几百毫秒"的地方，先问"它为什么必须在主线程"，而不是先想怎么少调。

**如果只能留一句**：凡是「每帧按时间闸决定要不要重算」的地方，在低帧率设备上都会退化成每帧重算，
必须再叠一条帧数下限。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-10 | 模拟器（前台，6 窗 / 3 活跃） | 超巡满杆 / `planet 80` | —（首次） | 首次记录 + 当日修复 |
| 2 | 2026-11-10 17:52 | 模拟器（前台，6 窗 / 3 活跃，`OPEN_STAGE true` 冷启动） | `tier super` + `lever 1` 满杆 10 s | **上次只把"每帧重建"改成"每 4 帧重建"，单次成本没动**：`replaceWithMeshModel` 是线性成本（11.5 ms/1000 顶点），13 条 × 128 段 = 6.7k 顶点 ⇒ 单次 79–95 ms，每 4 帧付一次仍是 6 次/秒的 90 ms 停顿。当时记的 7–24 ms 是"线少 + 采样少"的稀疏场景，被误当成通用单价 | 新增三个埋点把 90 ms 拆开（`cruiseOrbitPaths` / `cruiseOrbitModel` / `cruiseOrbitSwap`）；确认平台替换占 79–95 ms，Kotlin 侧只 20–30 ms；表面侧（T2）读数仍保持修复后水平（`帧体均` 50.6 ms），残余只在巡航 |

## 9. 未决 / 边界

- **已选方案 3 的一部分**（用户 2026-11-10 拍板）：先落「帧预算 + 单价移出主线程 + 降采样」，
  再落「行分片」（同日 §10）；**不含**「纹素级跨帧复用」「多窗共享一张图」「轨道线近场/远景分层」——
  这三项要等单帧成本再降一个数量级时才划算（见修改报告 §5）。
- 帧间隔恒 1000 ms 是模拟器自身节流（窗口被遮挡时，KB C43）；真机上时间判据会重新成为主导，
  所以 `SURFACE_VIEW_MIN_INTERVAL_MS = 200` 在真机上仍然有效，没有被本轮改动绕过。`未验证`（真机）。
- `t2Upload` 在「外周档」下曾出现 936–2521 ms 的单次值，本轮没有单独做隔离实验；
  移出主线程后它已不影响帧体，暂不单独立项。
- **冷启动建窗仍会偶发 ANR**（2026-11-10 17:06 复现一次，`portholeBuild` 1020 ms + `skyLayers` 1956 ms，
  首帧合计 14.3 s ⇒ `Input dispatching timed out`）。这与本轮 T2 改动无关（T2 此时还没开始画），
  是 BUG-0049 的残余；设备表现是屏幕上挂一个「等待 / 关闭应用」对话框，点 Wait 可继续。
  已在 §11 记一条，避免下次把它误当成 T2 回归。

## 10. 行分片（同日追加，修掉 §9 的「单扇 130–270 ms」）

### 10.1 改了什么

| 位置 | 改动 |
| --- | --- |
| `surface/SurfaceView.kt` | 新增 `SurfaceViewRasterizer.SliceJob`：构造时冻结 `eyeM / viewport / painter / 尺寸`，`renderNextSlice()` 每次画 `ceil(高 / 8)` 行，`finish()` 才做地平线羽化并返回图像；`newJob(...)` 开出**不立即渲染**的任务；`render(...)` 改为「跑完所有片再 finish」，与分片共用同一份主循环 |
| `surface/SurfaceView.kt` | 新增 `SURFACE_VIEW_SLICE_COUNT = 8`（为什么是 8 见该常量的注释） |
| `universe/PortholeSpace.kt` | 新增 `SurfaceRenderTask`（窗 id + 贴图槽 + 宽高 + job）与 `surfaceRenderTasks`（按窗 id 的 `LinkedHashMap`）；阶段 B 由「逐扇整幅画」改成「先补任务 → 每帧推进 ≤8 片或 ≤25 ms，至少 1 片 → 完成的当场 finish + 上传 + 摘除」 |
| `universe/PortholeSpace.kt` | 换天体 / 窗休眠 / 离开 T2 带 / dispose 四处丢弃在途任务（旧任务的几何属于上一个天体或旧窗形） |
| `test/.../SurfaceViewRasterizerTest.kt` | 新增 3 例：分片与整幅**逐像素一致**、未完成就 finish 抛异常、退化摆位直接完成且全透明 |

### 10.2 为什么分片必须「冻结快照」

任务一旦开始就固定住几何。若每帧按最新几何重算已画过的行，不同片会来自不同时刻 ——
船在动时拼出来的图会错位。代价是这张图的时刻比当前帧早 N 帧（模拟器 8 片 ≈ 0.8 s），
T2 本来就有 200 ms 抽帧，观感从「卡」变「略迟钝」，但单帧成本真降下来了。

### 10.3 验证

| 场景 | 指标 | 分行前（同日 16:49） | 分行后（17:14，`res reset` 后 25 s） |
| --- | --- | --- | --- |
| `planet 80` 稳态 | `帧体均` | 157.9 ms | **50.6 ms** |
| 同上 | `帧体最大` | 256.7 ms | **110.6 ms** |
| 同上 | `ST/t2Raster` | 130–270 ms（整扇） | **30–54 ms**（单片，8 片/扇） |
| 同上 | fps | — | **6.0**（帧间隔均值 165.7 ms） |

- 日志读数：`本帧完成 1 扇、推 1 片、在途 2 扇、延后 2 扇` —— 说明每帧只推一片、
  一扇窗跨 8 帧完成，预算与配额都在起作用。
- 拼缝：`模拟器已验证`（同一份代码在 JVM 上逐像素一致 + 截图未见横线）；
  **像素级接缝检测没做**。
- 真机：`未验证`。真机上单片预计 3–10 ms，25 ms 预算够推 3–5 片，实际延迟 1–2 帧。

### 10.4 分片的代价（写清楚，不要下次当成 bug）

| 现象 | 是 bug 吗 | 说明 |
| --- | --- | --- |
| 贴表面时地表图像更新变慢（模拟器 ~1.2 Hz） | 不是 | 8 片 × 一帧一片。T2 本就是抽帧显示 |
| 船在表面上方快速掠过时地表"滞后" | 不是 | 冻结快照的固有代价；T2 只用于近距低速 |
| `SURFACE-VIEW` 日志里「在途 N 扇」不为 0 | 不是 | 正在分片 |
| 「延后 N 扇」不为 0 | 不是 | 本帧没轮到的任务，下一帧继续 |

## 11. 与 T2 无关但同场复现：冷启动 ANR

| # | 日期 | 现象 | 归因 | 处理 |
| --- | --- | --- | --- | --- |
| 1 | 2026-11-10 17:06 | `SpaceTraveler isn't responding`（Wait / Close app），`am_anr ... Input dispatching timed out ... Waited 5193ms for FocusEvent` | 冷启动建窗：`ST/portholeBuild 1020 ms + ST/skyLayers 1956 ms + ST/updateHud 3989 ms`，首帧 14.3 s | 点 Wait 可继续；不是本轮改动引起（T2 尚未开始）。属 BUG-0049 残余，未在本轮修 |

## 12. 2026-11-10 晚：巡航残余复查（`cruiseOrbitRings` 单次 90 ms 仍未消）

§4/§5.2 的修复把「每帧重建」压成了「每 4 帧重建」，超巡满杆 `帧体均` 从 82.3 ms 降到 21.1 ms。
但在**同一台模拟器上重新复测**（`OPEN_STAGE true` 冷启动进 Stage → `tier super` + `lever 1`）时，
残余依然可感知，且当时记录里 7–24 ms 的单价没有复现。本节把两个疑问（单价为什么变了、
该优化哪一半）用**拆开的埋点**一次量清。

### 12.1 复测读数（模拟器前台，6 窗 / 3 活跃，太阳系 98.99 AU 处满杆 10 s）

| 指标 | 数值 |
| --- | --- |
| 帧 | 样本 176，`间隔均` 52.6 ms（p95 125，最大 166.7），`帧体均` **31.4 ms**，最大 **165 ms** → 19.0 fps |
| 慢帧日志节流 | 1 Hz（`SLOW_FRAME_LOG_INTERVAL_NANOS`）⇒ 日志里"每秒一条"实际代表**约 6 次/秒**都超 50 ms |

慢帧明细（节流后每条都命中重建帧，说明重建频率 ≥ 1 Hz）：

```
帧体=135 ms  111ms@ST/systemCruise、102ms@ST/cruiseOrbitRings、92ms@ST/cruiseOrbitUpload、9ms@ST/cruiseOrbitPaths、14ms@ST/starDustBake
帧体=118 ms  103ms@ST/systemCruise、 95ms@ST/cruiseOrbitRings、80ms@ST/cruiseOrbitUpload、15ms@ST/cruiseOrbitPaths
帧体=138 ms  107ms@ST/systemCruise、 92ms@ST/cruiseOrbitRings、89ms@ST/cruiseOrbitUpload、18ms@ST/starDustBake
```

### 12.2 新增埋点把 90 ms 拆成三段（本轮加的，保留在代码里）

| 切片 | 位置 | 实测 | 语义 |
| --- | --- | --- | --- |
| `ST/cruiseOrbitPaths` | `SystemOrbitRings.pathsOf` | **9–22 ms** | 纯 Kotlin 投影（可搬后台） |
| `ST/cruiseOrbitModel` | `createOrbitRingMeshModel` | ≤ 16 ms（未进 top5） | 纯 Kotlin 顶点数组构建（可搬后台） |
| `ST/cruiseOrbitSwap` | `MeshResource.replaceWithMeshModel` | **79–95 ms** | 平台网格替换（只能主线程） |

**结论**：90 ms 里 **79–95 ms 是平台替换**，Kotlin 侧合计只有 20–30 ms。
所以「照 BUG-0065 教训第 5 条把构建搬后台」在这里**只能省 1/4**，不解决问题。

### 12.3 单价为什么与 §5.2 的 7–24 ms 不一致

KB §7.4 已经量过 `replaceWithMeshModel` 对 63–75 三角形是 **2.74 ms 均值 / 12.25 ms 最大**
（≈ 9.1 ms/1000 顶点），§5.2 记的 7–24 ms 对应的是**少量线 + 少采样**的稀疏场景。
本场景是 13 条 × 128 段 = **6.7k 顶点** ⇒ 按 KB 的 11.5 ms/1000 顶点线性外推 = **77 ms**，
与实测 79–95 ms 吻合。

> 平台事实（补 KB C50 同族结论）：`replaceWithMeshModel` 是**线性**成本，
> 与 `createWithMeshModel` 的「固定 0.5 s 对象成本」不同 —— 前者按顶点数付，后者按对象付。

### 12.4 为什么没有当场改（取舍未拍板）

| 想法 | 卡在哪 |
| --- | --- |
| `SAMPLES_PER_RING` 128 → 64 | 64 段 = 5.63°/段 > `SUBDIVIDE_STEP_DEGREES` 4° ⇒ `subdivideNearArc` 会把它再对折回 128 段，**净顶点不降反升**。要真降必须先抬细分阈值，那样近弧（船贴着轨道飞的那段）折角会露出来 |
| 搬到后台线程 | 只对 `pathsOf` + `createOrbitRingMeshModel`（20–30 ms）有效；`replaceWithMeshModel` 替换的是正在被渲染的网格，风险同 BUG-0047（原位改写 ⇒ 闪） |
| 继续抬 `ORBIT_RING_MIN_FRAME_GAP` | 单个 cost 不变；超巡满杆每帧位移 0.0032 AU，抬到 8 帧 = 336 ms 时线相对行星偏 ~0.22°，**开始能看出来**（违背"线永远穿过行星"的硬承诺） |

### 12.5 三个可选方案（待拍板，见修改报告的"未决"）

| 方案 | 做法 | 单次成本 | 首次建成本 | 代价 |
| --- | --- | --- | --- | --- |
| **A 最小改动** | 96 段（3.75°/段，仍 < 4°）+ 门控 4→6 帧 | ~68 ms / 每 250 ms | 不变（1 个网格 0.5 s） | 只从"每 4 帧卡 90 ms"变"每 6 帧卡 68 ms"，仍是可见顿挫 |
| **B 分 3 组** | 13 条线按半长轴分 3 组、每组建一个网格实体，按组判"角变化 > 阈值"才重传；首次分帧建 | **~25 ms / 组**，通常只 1 组变 | 3 × 0.5 s（分散到 3 帧） | 结构改动中等；要加 `pumpPendingOrbitMeshes` |
| **C 逐条** | 13 个网格实体、逐条判据 | **~6 ms / 条** | 13 × 0.5 s（必须分帧，否则 ANR） | 结构改动大、13 个 draw call；冷启动多 13 帧建网格 |

倾向 **B**：单次 25 ms 落到"轻微顿一下"的量级，首次建成本可分帧摊掉，改动面比 C 小一半。

### 12.6 同场另一个周期性项（不在本 bug 范围）

`ST/starDustBake` 在超巡时也周期性出现 **8–38 ms**（每帧一扇窗的重烘，BUG-0032/0055 的机制）。
它与轨道线的峰不在同一帧时影响小，但两者叠加时会形成 130+ ms 的帧。方案 B 落地后应重测叠加。

## 13. 2026-11-10 深夜：方案 B 落地（13 条线拆 6 组 + 角变化门控）

### 13.1 改了什么

| 位置 | 改动 |
| --- | --- |
| `OrbitRingMesh.kt` | 新增 `ORBIT_RING_GROUP_COUNT = 6`、`ORBIT_RING_GROUP_ANGLE_TOLERANCE_DEG = 0.1f`、`ORBIT_RING_GROUP_ANGLE_PROBES = 8`，以及纯函数 `orbitRingGroupChanged` |
| `PortholeSpace.kt` | 单 `orbitRingMesh` → `orbitGroupMeshes[6]` + `orbitGroupDrawnPaths[6]` + `orbitGroupPendingPaths`；`showOrbitRings` 按半长轴分组、只重传"角变化 > 0.1°"那几组；`pumpOrbitGroupBuilds` 每帧最多建 1 组 |
| `PortholeEditorHost.kt` | `refreshOrbitRings` 在 `OrbitRingRefreshGate` 之前调 `pumpPendingOrbitGroupBuilds`（否则静止时外圈 5 组永远建不出来） |
| 埋点 | `ST/cruiseOrbitRings` 拆成 `cruiseOrbitPaths` / `cruiseOrbitModel` / `cruiseOrbitUpload` / `cruiseOrbitSwap` |
| 测试 | `OrbitRingGroupChangedTest` 6 条（首次建、0.05° 不重传、0.3° 重传、锁宽变化、条数变化、采样数变化） |

0.1° 的来历：线宽 `ORBIT_LINE_HALF_WIDTH_DEG` 的两倍是 0.24°，半宽 0.12°/组内 3 条线
⇒ 0.1° 的方位漂移在线上小于半个线宽，看不出来。

### 13.2 复测读数（模拟器前台，太阳系 15 天体 / 13 条弧，六组已建齐）

| 场景 | 帧体均 | 帧体最大 | 间隔均 | 结论 |
| --- | --- | --- | --- | --- |
| 系内超巡 0.42 杆位（2094 km/s，位移极小） | **20.9 ms** | 58.7 | 42.2 | 23.7 fps |
| 系内超巡 0.92 杆位（2.07e7 km/s，位移 0.0035 AU/帧） | **27.9 ms** | 155.8 | 54.7 | 18.3 fps |
| 对照 §12.1（同场景满杆，修复前） | 31.4 ms | 165 | 52.6 | 19.0 fps |

慢帧明细（0.92 杆位，同一段 window）：

```
帧体=114 ms  65ms@ST/systemCruise、50ms@ST/cruiseOrbitRings、42ms@ST/cruiseOrbitUpload、39ms@ST/cruiseOrbitSwap、29ms@ST/starDustBake
帧体=146 ms  73ms@ST/systemCruise、52ms@ST/cruiseSkyUpdate、  47ms@ST/starDustBake、17ms@ST/cruiseProximity
帧体= 23 ms  15ms@ST/systemCruise、 6ms@ST/cruiseOrbitRings、 6ms@ST/cruiseOrbitPaths、5ms@ST/cruiseProximity
```

### 13.3 结论（两好一坏，别只看第一行）

| 判断 | 依据 |
| --- | --- |
| ✅ 轨道线单次替换 **90–111 ms → 39–50 ms** | `cruiseOrbitSwap` 39 ms、`cruiseOrbitRings` 50 ms（组内 256–384 段 ≈ 2–3k 顶点 × 11.5 ms/1000 吻合） |
| ✅ 首次建不再一次性冻结 3.0 s | `pumpOrbitGroupBuilds` 每帧 1 组，6 帧摊完，静止时也能补建（`pumpPendingOrbitGroupBuilds` 在 gate 之前） |
| ❌ **总帧率只从 19.0 → 18.3 fps（噪声内）**，帧体均 31.4 → 27.9 | 腾出来的时间被 `cruiseSkyUpdate`（52 ms 星空重烘）和 `starDustBake`（47 ms/扇）占回，两者现在成了新的最大单帧 |

所以「轨道线」这一半已经不再是 >50 ms 的第一名，但超巡的顿挫没有消失 —— 根因从 1 个变成 2 个更小的。
下一步应把 §12.6 的 `starDustBake` 与 `cruiseSkyUpdate` 合并成一次「星空层重烘」预算再测。

### 13.4 本轮教训

1. **线性成本只能靠"少传顶点"治**：分组不是在优化算法，是在减少每次 `replaceWithMeshModel` 的顶点数。
   后台线程对 79–95 ms 里的 0 毫秒有效，这一点 §12.2 已经量死。
2. **必须按半长轴分组，不能按数组下标随便切**：内圈线变化快、外圈线几乎不动，
   按下标切会把"不动的大环"和"在飞的小环"绑进同一组，等于没拆。
3. **分帧建网格要和"是否需要刷"的门控解耦**：本轮就踩了这个 ——
   静止时 `OrbitRingRefreshGate` 不放行，`showOrbitRings` 根本不进，排队的外圈组永远建不出来，
   表现为"太阳系少了 5 条轨道线"。修法是在 gate 之前单独泵一次。

### 13.5 验证档位

`模拟器已验证`（本次读数均为模拟器前台、六窗三活跃、Sol 开局 34 s 后测量）。
真机未验证：真机 `replaceWithMeshModel` 单价可能不同（KB 只有模拟器数据），落地后需真机重测本表。

## 14. 2026-11-10 夜：天体 impostor 门控（`ST/skyImpostorSwap` 每帧消失）

### 14.1 先说一个结论上的修正：§13 的 52 ms / 47 ms 是**峰值**，不是常态

按 §12 的教训先拆埋点、再动手（这次没有先改行为）：

| 新切片 | 位置 | 拆之前 | 拆之后实测 |
| --- | --- | --- | --- |
| `ST/cruiseSkyUpdate` | `PortholeSpace.updateCruiseSkyBodies` | 52 ms（单次采样） | **8–25 ms** |
| ├ `ST/skyImpostorSwap` | `replaceBodyImpostorsWithoutDetachingStar` 里的 `replaceWithMeshModel` | — | **7–25 ms（每帧都跑）** |
| ├ `ST/skyImpostorModel` | `createBodyImpostorMeshModel` | — | 未进 top5（< 5 ms） |
| ├ `ST/skyProxy` | `updatePlanetSphereProxies` | — | 未进 top5 |
| `ST/starDustBake` | 组合根 | 47 ms | **5–13 ms** |
| ├ `ST/starDustField` | `StarDustRig.takeBake`（纯 Kotlin 场计算） | — | 1–2 ms |
| └ `ST/starDustSwap` | `updateStarDust` 里的替换 | — | **3–11 ms** |

两件事因此明确：

1. **55–90% 的星空更新成本都在 `replaceWithMeshModel`**，不是场计算 —— 星尘更极端（场 2 ms、替换 11 ms）。
   所以"星空层重烘"不该往后台挪，该往"少传"上做。
2. `skyImpostorSwap` **每帧无条件跑**：`createBodyImpostorMeshModel` 把方向
   （`center = direction × 半径`）、半角（`tan(半角) × 半径 × 2.6`）、颜色、相位太阳方向
   全部烘进顶点，所以只要天球方向变了，几何就整份重传。

### 14.2 修法：`SkyBodyImpostorGate`（角变化门控）

| 判据 | 阈值 | 依据 |
| --- | --- | --- |
| 方位角变化 | 0.05° | 1080p / FOV 45° ≈ 42 px/° ⇒ 约 2 px |
| 半角相对变化 | 1% | 圆盘直径的像素变化落在抗锯齿噪声里 |
| 顶点色分量 | 0.02 | 归一化 RGB 的 2% |
| 相位太阳方向 | 0.05° | 晨昏线位置只由它决定 |
| 天体条数 / label / 天球半径 | 任一变化即重建 | 换系统、进/出真球、球半径改动 |

超巡时为什么能挡掉大部分帧：0.92 杆位位移 0.0035 AU/帧，到主星 97 AU
⇒ 视差角 **0.002°/帧**，要 25 帧才累积到 0.05°。

跳过重建时**仍然补挂实体并写可见性**（`attachBodyImpostorIfReady` + `setEntityVisible(true)`）：
新建的窗、刚在别处建好的网格都靠这两步挂上去，漏了就是"新开一扇窗什么天体都没有"（BUG-0064 同族）。

### 14.3 两个必须 `reset()` 的失败路径（否则门控把自己锁死）

`shouldRebuild` 在返回 true 时**已经把本帧键记为"已烘"**，所以：

| 路径 | 不 reset 的后果 |
| --- | --- |
| `createBodyImpostorMesh` 返回 null | 天体层永远建不出来，而且每帧都"很便宜"（看起来像修好了） |
| `replaceWithMeshModel` 抛异常 | 停在旧几何上，之后再也不重试 |

另外 `showBodyImpostors`（到站 / 换系统的拆球重挂）与 `clearSkyBodies` 也要 reset：
前者必须无条件重建，后者的旧签名代表的是"已经不在天上的东西"。

### 14.4 复测读数（模拟器前台，Sol 15 天体 / 13 条弧，0.92 杆位，10–12 s 窗）

| 指标 | 门控前（同日、同场景） | 门控后 |
| --- | --- | --- |
| 帧体均 | 27.2–27.9 ms | **18.3 ms** |
| 帧体最大 | 81.7–155.8 ms | **71.7 ms** |
| 帧率 | 18.3–21.3 fps | **22.5 fps** |
| CPU 单核 | 74.8–78.8% | **59.3%** |
| `ST/skyImpostorSwap` | 7–25 ms（每帧） | 不进明细（约 2 s 一次，单次 1–3 ms） |

最重的那一帧明细已经看不到天体层与星空层，只剩：

```
帧体=47 ms  34ms@ST/systemCruise、28ms@ST/cruiseOrbitRings、16ms@ST/cruiseOrbitUpload、14ms@ST/cruiseOrbitSwap、13ms@ST/cruiseOrbitPaths
```

### 14.5 边界与下一处

- **转向不会触发重建**，这是设计而不是漏判：天体方向是**天球坐标**，转向由 `skyRig.apply` 旋转天球根完成，
  网格内容不需要变。实测转向 5° 后画面天体跟着转、`skyImpostorSwap` 不出现，符合预期。
- **大位移会立刻重建**：`planet 4` 之后那一帧 `skyImpostorSwap` 8 ms / 4 ms 正常出现（门控放行）。
- 新暴露的一个场景：**贴着行星时** `cruiseOrbitRings` 仍 41–48 ms（`planet 4` 后 2 条弧也这么贵）。
  原因是 `subdivideNearArc` 把近段细分到远超 128 段。这是轨道线的独立问题，不在本轮范围。
- 星尘仍是每帧一扇窗（`ST/starDustSwap` 3–18 ms）。它的频率由 `STAR_DUST_SNAPSHOT_INTERVAL_SECONDS`
  决定，降频会让条纹相位停顿，暂不动。

### 14.6 验证档位

`模拟器已验证`（读数：Sol 开局 36 s 后置超巡 0.92 杆位、六窗三活跃、`res reset` 后 12 s）。
单测：`SkyBodyImpostorGateTest` 11 条；全量 `:app:testDebugUnitTest` **1511 用例 / 0 失败**。
真机未验证（真机 `replaceWithMeshModel` 单价未知，需重跑本表）。

## 15. 2026-11-10 深夜：轨道线粗采样按**投影角长**自适应

### 15.1 先否掉一个假设：近弧细分不是元凶

§12.4 与 §14.5 都把「贴行星时 41–48 ms」归给 `subdivideNearArc` 的二分加密。
本轮先量了它在**不同船位下的实际追加点数**（临时度量，跑完删除）：

| 船位 | 13 条线总采样点 | 相对 13×129 的额外 |
| --- | --- | --- |
| 开局（98.99 AU，黄道面上方 70 AU） | 1677 | **0** |
| 贴木星轨道（5.2 AU，面上） | 1728 | +51 |
| 贴地球轨道（1 AU，面上） | 1747 | +70 |
| 距主星 0.99 AU | 1789 | +112 |
| 距主星 40 AU | 1865 | +188 |

**从没接近过 `NEAR_ARC_MAX_EXTRA_SAMPLES = 240` 的上限**，最多 +11% 顶点。
所以"给近弧细分设上限"这条路就算做了，也省不下任何东西 —— 假设不成立。

那条 41–48 ms 的真实来源是**同一帧重建了两组**（`perfTrace` 同名累加），
每组仍是 128–139 段 ≈ 1.1k 顶点 ⇒ 每组 ~18 ms，两组合计 37–40 ms。

### 15.2 真正的浪费在反方向：小闭环仍用 128 段

同一份度量给出的另一个数字才是问题：**开局时 13 条线的投影总角长只有 9–84°**
（船在 70 AU 高处俯瞰整个太阳系，每条轨道在窗外只是个小圈），
而它们仍按 128 段均分 ⇒ **每段 0.07–0.65°**，比线宽 0.12° 还细。

改法：先按 32 个探针点测这一圈在窗外的总角长，再按
`ceil(角长 / RING_SAMPLE_STEP_DEGREES)` 定段数，夹在 `MIN_RING_SAMPLES = 8`
与 `SAMPLES_PER_RING = 128` 之间。下限 8 是为了行星高亮带（14°）的明暗过渡不被多边形化。

`RING_SAMPLE_STEP_DEGREES = 360 / 128 = 2.8125°` —— 与旧的"128 段画整圈"完全等价，
所以整圈场景（船在全部轨道圆里、线绕身一圈）的段数**一点没变**。

### 15.3 读数（模拟器前台，Sol 15 天体 / 13 条弧）

开局六组的段数（同一次冷启动）：

| 组 | 改前 | 改后 |
| --- | --- | --- |
| 组 0（3 条） | 384 | **24** |
| 组 1（2 条） | 256 | **16** |
| 组 2（2 条） | 256 | **19** |
| 组 3（2 条） | 256 | **56** |
| 组 4（2 条） | 256 | **101** |
| 组 5（2 条） | 256 | **139** |
| 合计 | **1664** | **355（−79%）** |

超巡 0.92 杆位（12–14 s 窗，两次）：

| 指标 | 门控后（§14） | 自适应后 |
| --- | --- | --- |
| 帧体均 | 18.3 ms | 20.3 / 20.4 ms |
| 帧率 | 22.5 fps | 23.6 / 23.0 fps |
| 帧体最大 | 71.7 ms | 57.3 / 72.9 ms |
| `cruiseOrbitUpload` | 16–24 ms | **10–20 ms**（单组） |
| 轨道线单帧最高 | 28 ms | 37–40 ms（**两组同帧**，非单组变贵） |

**要如实说的一点**：超巡的帧体均没有变好（18.3 → 20.3，噪声内甚至略差），
因为 98 AU 处轨道圈角长仍有 89–139 段，本来就没多少水分可挤。
这一轮真正拿到的是**开局顶点 −79%**（首次建组、内存、上传都跟着降）与单组上传 30–40% 的下降。

### 15.4 新榜首：星尘

同一段读数里出现了本轮最贵的一帧：

```
帧体=96 ms  75ms@ST/starDustBake、74ms@ST/starDustSwap、7ms@ST/systemCruise
帧体=57 ms  44ms@ST/starDustBake、42ms@ST/starDustSwap、7ms@ST/systemCruise
```

星尘的 `replaceWithMeshModel` 峰值到 **74 ms**（常态 3–11 ms）。
它随速度档变长变多（`StarDustLengthTable`），0.92 杆位时单窗顶点数远超注释里写的 640。
这是下一处候选，但它和"降频会不会让条纹停顿"绑在一起，需要人眼判断。

### 15.5 教训

1. **先量"是不是真到上限"，再决定加不加/减不减**：§12.4 的"近弧细分要设上限"是**推理**，
   实测追加点数从来没到上限的 1/3。凭推理动手会白改一轮。
2. **同一个常量在两种船位下含义完全不同**：128 段画"绕身一圈"是刚好，
   画"窗外一个小闭环"就是 60 倍浪费。采样数不该是常量，该是"角长 ÷ 步长"。
3. **同名埋点在同一帧累加**：`ST/cruiseOrbitUpload` 一帧重建两组就翻倍，
   读明细时必须先确认"这一帧动了几组"，否则会把"两组"误读成"单组变贵"。

### 15.6 验证档位

`模拟器已验证`（同上环境；两次 12–14 s 窗读数一致）。
单测：新增 `SystemOrbitRingsAdaptiveSamplesTest` 4 条（俯视必降采样 / 平均段长不超过步长 /
首尾闭合 / 段数公式边界），全量 **1515 用例 / 0 失败**。
真机未验证。

## 16. 2026-11-10 夜：星尘顶点替换的单价（74 ms → 13 ms）

### 16.1 观测：顶点少、单价反而最高

§15.4 记下的两次尖峰里，`ST/starDustSwap` 到 **74 ms**，而同一帧的星尘顶点只有
`MAX_STREAKS_PER_WINDOW = 160` 条 × 4 顶点 = **640 顶点**。
对照轨道线：1536–2304 顶点只要 14–21 ms —— **单价差 4–7 倍**。

顶点数与耗时倒挂，说明瓶颈不在"顶点多"，而在**每次替换本身要做的事**。
先把 `ST/starDustSwap` 拆成三段埋点（本轮新增）：

| 埋点 | 包住什么 |
| --- | --- |
| `ST/starDustModel` | `createStarDustMeshModel`（纯 Kotlin 组顶点） |
| `ST/starDustBounds` | `starDustBoundingBox`（扫一遍端点求轴对齐盒） |
| `ST/starDustUpload` | `mesh.replaceWithMeshModel`（平台侧替换） |

拆分后的读数定性：`Model` 与 `Bounds` 各 1–3 ms，**`Upload` 占了大头**。

### 16.2 假设：包围盒每帧都在变

同一平台上，轨道线的盒子由 `orbitRingBoundingBox(radiusM)` 从**固定半径**算出，
整场不变；星尘的盒子由**本帧端点现算**，粒子每帧流动 ⇒ `center` / `halfExtent`
在 `0.083 → 0.084 → 0.082` 之间连续微变。

推测：平台对"几何 + 新包围盒"的替换会重做与包围盒相关的结构（AABB 层次 / 剔除缓存），
盒子一变就整份重做；盒子不变时能走更便宜的路径。

### 16.3 改法：把盒子量化到 0.5 m 网格（无状态）

`stableStarDustBounds(streaks)`（`StarDustMesh.kt` 里的纯函数）：

1. 中心各轴 `round(center / 0.5 m) * 0.5 m`；
2. 半跨各轴 `ceil(need / 0.5 m) * 0.5 m`，`need` = 该轴实际范围到量化中心的距离；
3. 盒子必然包含全部光条（靠 `ceil` 保证）。

**为什么不是"缓存 + 只放大"**：光条沿视线持续流动，只放大会让盒子随航程单调膨胀，
几百帧后变成几十米，剔除就没意义了（单测 `盒子不会随光条持续平移单调膨胀` 锁这一条）。
量化是周期性的：粒子在同一个 0.5 m 格子里怎么动，输出的三个分量完全相同。

量化步长 0.5 m 的选法：星尘在 10 m 天球半径上（最远光条约 8.5 m），0.5 m ≈ 5%；
盒子多包一点只影响剔除宽紧，不影响画面。

### 16.4 A/B 读数（模拟器前台，同一条命令序列，超巡 1.00 杆位）

命令统一为：`res reset` → `tier super` → `lever 1` → 等 16 s（最后一次 30 s）→ `res`。
两组各两次独立冷启动 + 最后一次长窗复查。

| 组 | 均帧体 | 帧率 | 最大帧体 | CPU 单核 | `starDustUpload` 峰值 |
| --- | --- | --- | --- | --- | --- |
| A 稳定化（1） | 18.2 ms | 32.0 fps | 45.4 ms | 70.9% | 10 ms |
| A 稳定化（2） | 19.6 ms | 31.8 fps | 53.9 ms | 74.4% | — |
| A 稳定化（30 s 窗） | 20.6 ms | 30.4 fps | 86.4 ms | 83.0% | — |
| B 原样（1） | 22.2 ms | 29.0 fps | 50.6 ms | 88.8% | 13 ms |
| B 原样（2） | 25.5 ms | 26.8 fps | **71.5 ms** | 84.6% | 9 ms |

结论只说站得住的部分：

- **均帧体 −4~6 ms、帧率 +3~5 fps、单核 CPU −10~14 个百分点**，两组重复方向一致；
- §15.4 的"74 ms 单帧"在 A 组未再出现，但 A 的长窗也出现过一次 86.4 ms —— **单帧峰值不算修好**，
  别把"没复现"当证据；
- B 组内部两次差 3.3 ms，A 组内部差 1.4 ms，**组间差大于组内噪声**，方向可信。

### 16.5 一个没采用的方案：跳帧门控

原计划是"按速度档 + 角变化门控跳过重建"。实测后放弃，理由：

- 剩余成本里 `ST/starDustBake`（组顶点）与 `Upload` 同量级，跳过重建只省 `Upload`；
- 20–30 fps 下跳一帧 = 光条位移 33–50 ms 的流动，人眼能看出顿挫；
- 包围盒稳定化已经拿掉主要的一段，且**完全不影响条纹相位**（每帧仍然重建）。

跳帧门控留作下一轮候选，前提是先量到"`Upload` 又变成大头"。

### 16.6 教训

1. **顶点数少 ≠ 便宜**：单价（ms/1000 顶点）在同一平台上能差 4–7 倍，
   差异往往在"每帧传入的参数有没有变"，不在顶点数本身。先拆埋点，再猜。
2. **"缓存 + 只放大"在流动物体上会单调膨胀**：稳定化要选**周期性**做法（量化/吸附），
   不是"记住上一次"。判据：连续 N 帧后盒子的尺寸是否收敛。
3. **能量化到什么粒度，取决于量化代价**：0.5 m 的盒子误差只影响剔除；
   如果量化的是位置或姿态，5% 就是可见的跳变。别把这条经验平移。

### 16.7 验证档位

`模拟器已验证`（上文 A/B，两组各两次 + 一次 30 s 长窗）。
单测：新增 `StarDustStableBoundsTest` 5 条（格内微动不变 / 中心落在网格 / 必包住全部光条 /
不随平移单调膨胀 / 空列表不崩），全量 `:app:testDebugUnitTest` 通过。
真机未验证：真机 `replaceWithMeshModel` 是否同样"盒子变了就贵"未知。

## 17. 2026-11-10 深夜：星尘 Kotlin 侧分配卫生（组顶点已接近零）

### 17.1 先定位：`ST/starDustBake` 的父子关系

明细里 `ST/starDustBake` 与 `ST/starDustSwap` 经常同帧出现且数值接近，容易误读成两笔。
实际关系是**父子**：`starDustBake`（组合根，`PortholeEditorHost`）包住
`takeBake`（场计算 `ST/starDustField`）+ `updateStarDust`（`ST/starDustSwap`）。

所以"星尘组顶点"的真实成本 = `ST/starDustBake` − `ST/starDustSwap` ≈ **0–1 ms**，
剩下的全在 `ST/starDustUpload`（平台替换）。

### 17.2 改了什么（只减分配，不改几何）

| 位置 | 原来 | 现在 |
| --- | --- | --- |
| 每条光条 4 个 UV | 每帧新建 4 × 143 ≈ 572 个 `Vector2` | 4 个全局常量实例复用 |
| 三角形索引 | 每帧 858 次 `Int` 装箱 + `ArrayList` 扩容 | 按"四边形个数"缓存 `List<Int>` |
| 头 / 尾顶点色 | 每帧新建 286 个 `Color4` | 强度没变就复用上一对 |
| 兜底视线方向 | 每帧新建 `Vector3(0,0,-1)` | 全局常量 |

### 17.3 读数（同一命令序列，超巡 1.00 杆位）

| 阶段 | 均帧体 | 帧率 | `ST/starDustUpload` |
| --- | --- | --- | --- |
| §16 包围盒量化后 | 18.2 / 19.6 ms | 31.8–32.0 fps | 7–10 ms |
| §17 分配卫生后 | 20.4 ms | 30.3 fps | 2–13 ms（波动仍在） |

**要如实说**：本轮**没有**可测的帧率提升（20.4 vs 18.2–19.6 落在噪声内）。
这一改的价值是"每帧少造约 1700 个临时对象"，**GC 压力与时序抖动**，不是帧体。
`ST/starDustBake` 与 `ST/starDustSwap` 现在基本相等（差 0–1 ms），可以确认组顶点已不是成本项。

### 17.4 结论：这条路的终点

平台单价是 `≈11.5 ms / 1000 顶点`（KB §7.4.1），星尘 143–160 条 = **572–640 顶点**
⇒ 理论上限 6.6–7.4 ms，实测 2–13 ms。**Kotlin 侧已经没有可挤的水分**；
要继续降只有两条路，都动视觉：

| 路 | 省下的 | 代价 |
| --- | --- | --- |
| 降条数上限（`MAX_STREAKS_PER_WINDOW` 160 → 96/120） | `Upload` 按顶点数线性省 25–40% | 星尘密度下降（可用更长拖尾补偿一部分） |
| 几何刷新降到每 2 帧一扇 | 每帧平均省一半 | 光条端点每 66 ms 才更新一次；**位置**仍由 `framesNow()` 残余补偿逐帧跟随，所以不会"停住"，但极端转速下可能出现端点滞后 |

两条都属于**视觉验收口径的变更**（改 ADR-0017 的分档表），需要人眼判断，不由实现方拍板。

### 17.5 验证档位

`模拟器已验证`（模拟器冷启动 → 装包 → `res` 一次窗口）。
单测：全量 `:app:testDebugUnitTest` **1520 用例 / 0 失败**。
真机未验证。

## 18. 2026-11-10 深夜：表面侧复测（无回退，瓶颈仍是 `ST/t2Raster` 单片）

星尘两轮改完后回表面侧复核一遍，确认巡航侧改动没有把表面链路带坏。

复现命令（模拟器窗口必须前台，否则 KB C43 节流成 1 fps）：

```
input.ps1 -Action focus -Title "PICO Emulator"
res reset → lever 0 → planet 80 → 等 18 s → res
```

| 指标 | §10.3 分行后（旧基线） | 本轮复测（2026-11-10 23:0x） |
| --- | --- | --- |
| 帧体均 | 50.6 ms | **46.5 ms** |
| 帧体最大 | 110.6 ms | 115.2 ms |
| fps | 6.0（窗口非前台，见 KB C43） | **14.0**（窗口前台） |
| `ST/t2Raster` 单片 | 30–54 ms | **27–56 ms** |

明细里每一帧都是同一条链：`systemCruise` ≈ `cruiseSurfaceBand` ≈ **`ST/t2Raster`**，
其余项全部 ≤ 1 ms。fps 从 6.0 到 14.0 的差别来自窗口是否前台，**不是代码变化**。

### 18.1 结论：没有回退，但表面卡顿本身仍在

分片把"单扇 130–270 ms"压成了"单片 27–56 ms"，代价落在了**每帧至少推 1 片**这条兜底上：
单片本身超过 `SURFACE_SLICE_BUDGET_MS = 25`，所以预算判据永远命中、每帧都要付 27–56 ms。
贴着行星（半角 80°）时这就是 14 fps 的全部来源。

### 18.2 能动的三个旋钮（都要动画质或观感，未拍板）

| 旋钮 | 效果 | 代价 |
| --- | --- | --- |
| T2 光栅分辨率（144×108 → 112×84） | 单片成本线性 −40% | 近距地表更糊（T2 只在近距显示） |
| 片数 8 → 16 | 单片减半、单帧峰值更平滑 | 一扇窗跨 16 帧完成，地表图像更"迟钝" |
| 降低 `SURFACE_SLICE_BUDGET_MS` 并允许"本帧 0 片" | 帧率回升 | 地表刷新变慢（预算小到推不完一片时会长时间不动） |

### 18.3 档位

`模拟器已验证`（前台窗口，`planet 80` 稳态 18 s 窗）。真机未验证。
