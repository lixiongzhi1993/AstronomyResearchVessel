# 天体降落与世界切换：为什么"加载不顺畅"，业界怎么做（调研）

| 项 | 值 |
| --- | --- |
| 日期 | 2026-11-30 |
| 状态 | **调研完成，未拍板**（本轮不改代码） |
| 触发 | 用户原话：「飞船降落到星球过程中，天体表面世界加载过程非常不自然不顺畅，经常出现画面突变，似乎是根据距离无级加载存在问题；建议调研相关资料，查找优秀开源项目，分析天体降落与世界切换的方案」 |
| 相关缺陷 | [BUG-0160](../bugs/BUG-0160-autoland-two-jumps-ocean-to-land.md)（本次记为复现 #3）· [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) · [BUG-0071](../bugs/BUG-0071-t1-t2-hard-cut-and-threshold-drift.md) · [BUG-0230](../bugs/BUG-0230-tiled-stream-drops-inflight-chunks.md) |
| 相关设计 | [`t3-terrain-lod-level-switch.md`](t3-terrain-lod-level-switch.md)（换级，未拍板）· [`tiled-terrain-path.md`](tiled-terrain-path.md)（瓦片流，已默认）· [`landing-and-terrain.md`](landing-and-terrain.md) §5.3 / §8.4 · [ADR-0013](../architecture/ADR-0013-near-ground-world-stages.md) W2/W3（未实现） |
| 取证 | `.tmp-logs/remnant-2026-11-30.log` 02:27–02:29（地球降落→起飞）· 规则约束：**没有逐帧解析录像**（`emulator-video` 硬纪律），结论全部来自日志 |

---

## 0. 一页结论

先把"加载不顺畅"拆成三件不同的事，否则会拿一种手段去治另一种病：

| # | 事实（有日志/代码依据） | 玩家看到什么 | 这一条属于 |
| --- | --- | --- | --- |
| **A** | **真实地形几何只在 `h ≤ 87 m` 才允许存在**：`T3` 的进门判据是 `1.2 × 地平距 ≤ 40 km`（`SurfaceDrawDistance.canUseTerrainBand`），地球反解出 87 m。87 m 以上窗外没有地形：≈985 km 以上是 `T1` 球面代理，87 m–985 km 全是 `T2` 窗面（一张画） | "地表世界在最后一刻才被创建出来" | **P1 世界表达**（不是 LOD 算法） |
| **B** | **装配起点与可见起点是同一个高度门**：日志里 `T3-POOL 槽位建满 64 个 合计=2629.3 ms`，而 `T3 地形接管` 发生在 `离地=5.47 m`；起飞到 `离地=87.4 m` 又整层退回 `T2` | 落地时"地面才长出来"；起飞时"地面突然变糊" | **P2 交接时序** |
| **C** | **误差预算已经饱和**：`T3-TILED` 实测 `ε=27.5…289.0px`，而目标是 12 / 26 / 55 / 110 px；64 个叶子就是上限（`maxLeafCount = 64`）。细化只能"等到有空位再拆"，每拆一次就是同帧换块 | 下降过程中地面"一块一块变细、一跳一跳" | **P2 细化连续性 + 平台预算** |

另外还有两条放大器（不是根因，但会把上面三条放大成"突变"）：

- **帧时间**：这段起降窗口（02:26–02:29）里 220 条"本帧逻辑偏重"中有 **11 帧 > 300 ms**，最坏 **783 ms**；`t2Raster` 单项在重帧里最高 **543 ms**（18 次采样，均 302 ms）。帧间隔 0.5 s 时，任何换层都只能表现为"跳"。
- **近地画法换人**：`足迹 < 1 m` 时 GPU 窗面被拒（`SURFACE-VIEW: 窗 1 本帧走 CPU 光栅，GPU 判据未满足 —— 足迹(0.2m<1m)`），退回 128×59 的 CPU 光栅。于是最后一段是"糊图 → 3D 几何"两种画法的切换，不是同一画法的细节增减。

**业界没有"无级加载"这个魔法，只有四件具体工程**：

1. **同一套几何从轨道画到地面**（SpaceEngine / KSP PQS / Cesium），而不是"远看一张图、近看换几何"；
2. **换层交叉**（KSP 的 `fadeStart/fadeEnd` 60→120 km、Cesium 的 1 s LOD transition），旧层必须等新层完全淡入才退；
3. **细化用顶点渐变**（CDLOD / geometry clipmap），在换级前 15%–30% 的距离带里把细网格"压"成粗网格，swap 时已经没有差异；
4. **切档前预载**（Star Citizen 的 OCS/zone、OpenSpace 的预载），装载与所有权是两件事。

我们缺的正是第 1、2、4 条；第 3 条受平台约束（CPU 建网格 + 每帧 1 块上传）最难照搬，见 §4 D4。

**建议顺序**（详见 §5）：先做"甲"（装配与所有权解耦 + 起飞对称降级，1–2 天，直接消掉 B 与"A 的最后一刻感"），同时量深度为"丙"铺路；乙（交叉淡入）与丁（细化渐变）按甲的实测结果再排。

---

## 1. 现场证据（2026-11-30 02:27–02:29，地球）

### 1.1 时间线（原样摘录）

```text
02:28:35.055 T2-接管门: 接管（就绪 1/1，确认 2 帧） 夜面=无
02:28:35.067 FRAME: 间隔=633 ms 帧体=661 ms（本帧逻辑偏重）
             明细：641ms@ST/systemCruise、562ms@ST/cruiseSurfaceBand、451ms@ST/t2Raster
02:28:36.513 SURFACE-VIEW: 窗 1 本帧走 CPU 光栅，GPU 判据未满足 —— 足迹(0.2m<1m)
02:28:39.767 T3-POOL: 槽位建满 64 个 合计=2629.3ms 均=41.1ms 最坏=120.7ms
02:28:45.042 T3-DIAG 帧=1 离地=5.47m … 计划=63 在画=9 … 路径=TILED 槽位=64
02:28:45.043 SURFACE-VIEW: T3 地形接管 天体=地球
02:28:45.043 SURFACE-VIEW: 曲壳带窗面已隐藏（退回贴片 / 球面代理）
02:28:45.590 LANDING: 已停靠 天体=地球 离地=5.000m
02:28:45.679 LANDING: 起飞 天体=地球 → 100.000m
02:28:55.708 T3-GATE 退：视距不够 离地=87.4m … 需要视距=40000m
02:28:55.708 SURFACE-VIEW: T3 地形接管 天体=解除（退回 T1/T2）
02:28:55.794 T2-接管门: 接管（就绪 1/1，确认 2 帧） 夜面=无
```

### 1.2 三条读得出的结论

1. **世界是在 5.47 m 才出现的**，不是 87 m：槽位装配 2.6 s + 内环 9 块逐帧上传（每帧 1 块）之后，接管门才放行；这段延迟正好吃掉了 87 m → 5 m 的全部下降。
2. **起飞是一次对称的整层替换**：87.4 m 处 `视距不够` 直接把 T3 收回，T2 在 2 帧后接管。地形、天空穹顶、云穹顶、太阳盘、空气透视层一起进出（`T3-GATE 退` 分支调用 `hideSkyDome/hideCloudDome/hideCloudPuffs/hideSunDisk/hideAirDome`）。
3. **帧时间不足以承载任何过渡**：11 帧 > 300 ms、最坏 783 ms。就算做了交叉淡入，0.45 s 的斜坡在 2 fps 下只有 1–2 帧。

### 1.3 误差预算饱和（`T3-TILED` 原样）

```text
02:28:47.049 T3-TILED: 叶=63 覆盖=12974m 地平=19115m ε=28.3…289.1px εd=0.11…190.8px 失衡=44 顶点=45423 兜底=0
02:28:50.607 T3-TILED: 叶=63 覆盖=26877m 地平=28738m ε=27.5…289.0px εd=0.06…74.14px 失衡=44 顶点=45423 兜底=0
```

目标（`TiledPlannerSettings`）是近 12 px / 中 26 / 远 55 / 视锥外 110。实测最近的叶子 **27.5 px**、
最远 **289 px**，且 `兜底=0`、`叶=63` 贴着 64 的上限 ⇒ **不是"没有按距离无级"，
是"预算只够画到这么细"**。每拆一次块，几何就跳几十像素。

---

## 2. 我们现在的机制（as-built，避免拿方案当现状）

| 带 | 谁在画 | 是几何吗 | 进门判据 |
| --- | --- | --- | --- |
| `T0` 贴片 | 圆面 impostor 贴图 | ❌ | 半角 < 12° |
| `T1` 球面代理 | 低模球 + 顶点色（保角径/相位） | 几何，但不是地形 | 12°–60° |
| `T2` 曲壳带 | **窗面上的画**：GPU 片元着色器（足迹 ≥ 1 m）或 CPU 光栅 128×59（足迹 < 1 m） | ❌（名字叫"曲壳"，实现是窗面） | 60° 起；**85°–θ_ground（89.70°）这一段 T3 被视距门挡住，实际仍由 T2 画** |
| `T3` 地形带 | 立方球四叉树瓦片，CPU 建网格、逐块上传 | ✅ | **`1.2 × 地平距 ≤ 40 km` ⇒ 地球 h ≤ 87 m** |
| `T4` 落地 | 同 T3 | ✅ | h ≤ 5 m |

已有、**不要重做**的机制（这次调研确认它们都在，且都工作正常）：

- **父级兜底**（`TileResidency.protectedAncestors`）：子块没到时保留父块，屏幕上不出现洞；
- **2:1 平衡 + 裙边**（`enforceBalance` / `TiledSeamDepthTest`）；
- **滞回**（`mergeHoldRatio = 0.8`）与**速度自适应叶边长**（`leafCrossSeconds = 0.5`）；
- **内容就绪门**（`T2TakeoverGate`：逐窗三态 + 连续 2 帧确认 + 可回收）；
- **T3 所有权锁存**（`TerrainTakeoverLatch`：接管后只要有 1 块在画就不退回）。

缺的三件（与本轮调研一一对应）：

| 缺 | 代码位置 | 后果 |
| --- | --- | --- |
| 装载与所有权**同门** | `PortholeEditorHost.advanceTerrainBand` 在 `canUseTerrainBand` 之前直接 `return false`，`rig.attach` 只在门内被调用 | 87 m 才开始装配，永远来不及 |
| 换层**没有交叉** | `PortholeSpace.showSurfaceView` 在 `T3 地形接管` 那一帧 `hideSurfaceView()` | 87 m / 5 m 两处硬切 |
| 细化**没有渐变** | `TerrainStreamer` 的 swap：新叶子建好上传后直接上屏，父块在等它的那几帧兜底（不露洞），但**替换本身是一帧完成** | 每次拆块跳几十像素 |

---

## 3. 业界做法（只取公开资料；不逆向、不拷闭源代码）

> 许可纪律：SpaceEngine / KSP / 《星际公民》/《无人深空》都是**闭源**，
> 本节只引用**官方博客、公开演讲、公开 Wiki** 描述的方法；不读二进制、不引用其数值。
> 开源项目的许可逐条标注。见 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)。

### 3.1 SpaceEngine：同一套立方球四叉树从轨道画到地面

官方开发博客写得很具体（[Terrain engine upgrade #3](https://spaceengine.org/news/blog171120/)）：

- 每颗行星 = **6 个立方球面，每面一棵四叉树**；零级节点 256×256 纹理 / 33×33 顶点；
- 拆分判据是**投影后纹理超过 256 px**（屏幕空间误差，不是固定距离）；
- **几何生成与纹理生成分离**，有优先级系统；纹理按需生成/加载，**只有当前可见的才做**；
- 关键一句：几何分辨率比纹理低 8 倍，所以可以**跳 3 级**生成纹理，且"**用祖先节点的纹理渲染**"
  ⇒ "几何（山的轮廓）立即以完整细节出现，只是纹理要模糊一会儿"；
- 用户手册里有一个 **Landscape loading speed（1–20 张纹理/帧）** 的选项
  （[User manual](https://spaceengine.org/manual/user-manual)）——**业界最好的产品也承认"贴图是逐帧长出来的"**，
  它保证的是"**轮廓先对、细节后补**"，不是"一帧全好"。

我们能直接拿的一条：**先保轮廓、后补细节**。这正是父级兜底在做的事，
但我们的父块在低空只有 12–55 px 目标，轮廓本身就粗。

### 3.2 KSP：两套表示 + 高度区间交叉淡入

KSP 的近地与远天球是**两个**表示：`PQS`（Procedural Quad Sphere，可走可撞的细分地形）与
`ScaledVersion`（远处的低模球）。公开 Wiki（[PQS](https://kopernicuswiki.org/Syntax/PQS)、
[PQS Vacuum Material](https://kopernicuswiki.org/Syntax/Material/PQS/Vacuum)）记录：

- `fadeStart = 60000` / `fadeEnd = 120000`（米），并且要求 **PQS 的 fadeStart 对齐 ScaledVersion 的 fadeEnd**；
- 材质里 `planetOpacity`（`_PlanetOpacity`）就是用来**在两套表示之间做逐像素 alpha 交叉**的，
  混合方式是 `OneMinusSrcAlpha SrcAlpha`；
- 即：**在 60–120 km 这 60 km 的高度带里，两层同时画**，谁都不是"一刀切"。

对我们的含义：T2→T3 的交接也可以做成"**在高度带里两层同时画**"，
而不是"87 m 这一帧收掉 T2"。KSP 选的带宽是 60 km；我们不需要那么宽，0.8–1.5 s 即可，
但**必须重叠**。

### 3.3 《星际公民》：4 km 瓦片 + 中景瓦片 + 远景着色器"替未加载的资产画画"

只取官方公开描述（CitizenCon 2949「Terra Firmer」转录、[Planet Tech v5 Wiki](https://starcitizen.tools/Planet_Tech_v5)、
[Genesis 官方视频](https://www.youtube.com/watch?v=3Z7sTgd2ilA)）：

- **统一 4×4 km 高度图瓦片**，每张附带 flow / temperature / humidity，
  保证相邻瓦片"**数值完全一致**"，引擎里可以无缝混合成一张连续画布；
- 地表颜色/材质由气候数据 + 全局规则推导，**不是逐瓦片手绘**（所以瓦片边界没有"换脸"）；
- v5 加 **medium tiles**（叠在 4 km 瓦片上、按坡度/土壤/侵蚀选点）补"脚下尺度"的细节；
- v5 明确写"**行星着色器能在远处评估没加载的资产（树、草）应贡献的颜色**，性能提升且 **pop-in 被消除**"；
- 关于 LOD 弹跳，官方在访谈里承认：**v4 没有改变 pop 的底层加载**，改善的是"资产挂载的数据更稳定、淡入更多"。

对我们的含义有两条：①**远景颜色要由同一个着色器/同一套配色规则给出**，
否则换层就是"换脸"；②**看不见的细节也要参与远景颜色**（我们没有树草，但可以同理处理地貌细节幅度）。

### 3.4 《无人深空》：GDC 2016「Continuous World Generation」

公开演讲（[GDC Vault](http://www.gdcvault.com/play/1024265/Continuous-World-Generation-in-No)，
[Polygon 报道](https://www.polygon.com/2017/3/2/14790028/no-mans-sky-was-flat-procedural-world-generation-maths/)）：

- 世界数据存在"数学立方体"里再映射到球面（cubed-sphere），不是平面折叠；
- 体素 + 对偶等值面（Dual Contouring）出网格；
-  **LOD 接缝**的处理是"每块向邻块多铺一点、用更低的等值面让边界重合"
  （社区转述见 [Zylann/godot_voxel #24](https://github.com/Zylann/godot_voxel/issues/24)）；
- 演讲里被听众记下的一条：**他们混合 LOD 时出现过明显的抖动（dither）瑕疵** ——
  这反证了"NMS 的 LOD 之间是**交叉混合**的"，不是同帧 swap。

### 3.5 开源与论文：连续 LOD 的两条正统做法

| 方法 | 出处 / 许可 | 核心 | 能不能用 |
| --- | --- | --- | --- |
| **CDLOD**（连续距离相关 LOD） | Filip Strugar 公开论文（[PDF](https://aggrobird.com/files/cdlod_latest.pdf)）；参考实现 [nickyvanurk/cdlod](https://github.com/nickyvanurk/cdlod) **MIT** | 每个 LOD 距离段是上一段的 2 倍；在段末 **15%–30%** 的 morph 区里，顶点逐个向"粗一级的位置"插值，8 个三角形收成 2 个，swap 时已经没有差异 | 思路可用；**实现方式要改**（我们不是顶点着色器采样高度场，见 §4 D4） |
| **Geometry Clipmap** | Losasso & Hoppe 2004；GPU Gems 2 第 2 章（[NVIDIA](https://developer.nvidia.com/gpugems/gpugems2/part-i-geometric-complexity/chapter-2-terrain-rendering-using-gpu-based-geometry)） | 一组嵌套的规则网格环，随视点**环状平移**、只补增量；每级外缘有一段**过渡区**，几何与纹理都向粗一级 morph；几何被当作高度图"图像"处理 | 结构可用（"环 + 增量 + 过渡区"），但我们每块是独立 mesh，环状平移的增量更新换不来收益 |

### 3.6 Cesium / OpenSpace：交叉期"两套瓦片同时画"

- Cesium 的 3D Tiles 客户端有一个明确的 `enableLodTransitionPeriod`（默认关）与
  `lodTransitionLength = 1.0 s`：**换 LOD 时旧瓦片保留**，`getLodTransitionFadePercentage`
  给客户端淡入淡出比例，且"**旧瓦片要等新瓦片完全淡入后才开始淡出**"
  （[TilesetOptions.h](https://github.com/CesiumGS/cesium-native/blob/main/Cesium3DTilesSelection/include/Cesium3DTilesSelection/TilesetOptions.h)）。
- Cesium for Unreal 的实现是**抖动透明**（dithered opacity mask）+ **互补抖动**：
  两块用同一阈值、其中一块取反，所以过渡期 watertight；代价是**两层都要画**，
  但"没有 overdraw、没有排序成本、不影响遮挡剔除"
  （[Cesium 博客](https://cesium.com/blog/2022/10/20/smoother-lod-transitions-in-cesium-for-unreal/)）。
- 这就是 BUG-0157 教训 1 的正解：**新层就绪 → 同帧开始交叉 → 旧层最后退**，
  而不是"按秒淡出旧层"。

### 3.7 一张对照表

| 机制 | 治哪一条 | 谁在用 | 我们的可行度 |
| --- | --- | --- | --- |
| 同一套几何从轨道到地面 | A | SpaceEngine / Cesium / OpenSpace | **低**：要抬视距或加粗壳，先量深度 |
| 切档前预载（装载 ≠ 所有权） | B | Star Citizen / OpenSpace / 通用 | **高**：`attach` 已支持渐进装配，只需提前调用 |
| 两层重叠 + 时间交叉 | B | KSP（60–120 km）/ Cesium（1 s） | **中**：CPU 窗面有 alpha；GPU 窗面没有可变 alpha |
| 细化顶点 morph | C | CDLOD / clipmap / UE | **低**：CPU 建网格 + 每帧 1 块上传 |
| 细化两层抖动交叉 | C | Cesium（Unreal） | **中**：要改 `terrainChunk.glsl` + USDA 重建，且抖动要屏幕坐标 |
| 远景由同一着色器评估 | A/换脸 | 《星际公民》v5 | **中**：T2 与 T3 已经是两套着色器，色板已镜像但雾/细节规则不同 |

---

## 4. 逐项差距（对着证据说，不写"感觉"）

### D1 世界的存在范围不同（A）

他们：从轨道到地面是**同一棵四叉树**，远级只是粗，不是"另一种东西"。
我们：87 m 以上没有 3D 地面，窗外是一张窗面画。
⇒ 这不是 LOD 参数问题；**在不改这条的前提下，任何平滑都只是把"换画法"做得不那么刺眼**。

### D2 换层没有重叠（B）

他们：KSP 60 km 重叠、Cesium 1 s 重叠。
我们：`T3 地形接管` 那一帧 `hideSurfaceView()`，T2 立刻消失（起飞时相反）。
⇒ 硬切是**设计写明的**（`SurfaceBand.kt` KDoc：换带不做交叉淡入），
原因是 2026-11-13 没有可靠的交叉手段；现在 `T2TakeoverGate` 已经有"内容就绪"判据，
可以把它升级成"就绪 → 交叉 → 退旧层"。

### D3 细化没有渐变（C）

他们：CDLOD 在 15%–30% 距离带里 morph；Cesium 两层抖动 1 s。
我们：一帧换块（父块兜底不露洞，替换本身没有斜坡），但**几何差异直接可见**（ε 27–289 px）。

### D4 平台预算不同（C 的硬约束）

| 约束 | 数字 | 依据 |
| --- | --- | --- |
| 每帧上传 | **1 块** | `DEFAULT_MAX_UPLOADS_PER_TICK = 1` |
| 单块上传成本 | 625 顶点 **9.29 ms** | 模拟器实测（KB `pico-spatial-runtime`） |
| 叶子上限 | **64** | `TileBudget.SLOT_CAPACITY_TARGET` |
| 槽位装配 | 64 槽 **2629 ms**（均 41 ms，最坏 121 ms） | 2026-11-30 日志 |
| 目标误差 | 近 12 px | 实测 27.5 px（预算饱和） |

他们的连续 LOD 依赖"顶点着色器采样高度图"（clipmap/CDLOD）：**每帧只改 uniform，不改网格**。
我们是 CPU 建网格、逐块上传。要照搬"顶点 morph"，需要额外的顶点属性（父级高度）+
逐块 uniform（每个槽位已经各有一份 `ShaderGraphMaterial`，这条可行）+
一次 USDA 重建回合。**未验证平台是否支持新增顶点属性**——这是 §7 的未决项。

### D5 近地画法换人（放大器）

`足迹 < 1 m` ⇒ GPU 窗面被拒 ⇒ CPU 128×59 光栅（`t2Raster` 最高 543 ms/帧）。
这既是**画法切换**（糊图 → 几何），也是**帧率悬崖**。在 87 m 附近同时发生，
所以"最后一刻"的观感特别差。

### D6 帧时间（放大器）

11 帧 > 300 ms、最坏 783 ms。**任何** 0.45 s 的斜坡在 2 fps 下只有 1–2 帧。
⇒ 甲的验收里必须带一条帧时间判据，否则"淡入"会被读成"闪一下"。

---

## 5. 候选方案（代价 / 收益 / 风险 / 判据）

> 估算是**工程量级**，不是承诺；每条都要先过 §6 的判据。

### 甲（建议先做，1–2 天）：装配与所有权解耦 + 起飞对称

> **状态 2026-11-30：进门那一半已实施**（预装配带 `PRELOAD_REACH_MULTIPLE = 2.0`，
> `TerrainSurfaceRig.pumpAssemblyOnly()`）。实测装配提前到 2 156 m 开始、1 162 m 完成，
> 接管 **5.47 m → ≈230 m**。**未做**：① 预上传（建好但不可见）；② 起飞侧对称退层。
> 详见 [`changes/2026-11-30-ground-draw-ceiling-100km.md`](../changes/2026-11-30-ground-draw-ceiling-100km.md) §6。

| 项 | 内容 |
| --- | --- |
| 改什么 | ① `advanceTerrainBand` 在**进门之前**（建议 `h ≤ 400–600 m` 且仍在下降）就 `attach` 并每帧泵装配，但**不接管**；② 起飞时不要等 87.4 m 一刀切：在 `h ≥ 60 m` 起就停止细化并**提前开始退层**，退层时保持 T2 作为背板；③ 交接帧把"T2 隐藏"延后到 T3 连续 N 帧满覆盖。**注意**：`TerrainSurfaceRig.update` 在 `ownershipActive = false` 时第一行就 `return`，而 `setOwnershipActive(false)` 会 `streamer.reset()` + 清 `builtMeshes` —— 所以预载**不能**靠每帧开关所有权实现，需要一个"只装不上屏"的档（装配期抑制 `show()`、`isTerrainEnabled = false`），且**中途不许**调 `setOwnershipActive(false)`，否则预载白做 |
| 代价 | 中低（比"1–2 天"的上沿）。`attach` 已是渐进装配（`pumpPreparing`），但需要新增一个预载状态位 + 抑制上屏；多占 64 个槽位的内存（落地时本来也会占） |
| 收益 | 直接消掉 B：落地时地形**在门外就已经建好**；起飞时不再"突然变糊" |
| 风险 | ① 提前装配会占用 2.6 s 的 CPU 时间（分散到每帧 1 槽，约 41 ms/帧——**这本身会掉帧**，要放在下降巡航段而不是最后一秒）；② 需要一条"门外装配失败就放弃"的降级 |
| 判据 | 一次 300 m → 5 m → 150 m：`T3 地形接管` 发生时 `在画 ≥ 9` 且 `离地 ≥ 20 m`；所有权切换 ≤ 2 次；起飞无 `视距不够` 的硬切（改为主动退层） |

### 乙（2–4 天）：T2 ↔ T3 时间交叉

> **状态 2026-11-30：判定为平台边界，不做**（三条证据都堵死，任一条成立即否决）：
> ① T2 GPU 窗面材质**必须** OPAQUE —— 盘外天空由着色器画，`TRANSPARENT` 拿不到逐像素 alpha
> （`PlanetSurfaceShaderSurface.kt:311`、KB 06 §4.0.4.2）；
> ② T3 地形块**不能**加 opacity 端口 —— 给 `UnlitSurface.inputs:opacity` 接第二个 CustomFunction
> 会让整份 `TerrainChunkMaterial` 从 bundle 静默消失（pack 仍退出码 0，见 `TerrainChunkScene.usda`
> 2026-11-18 记录）；
> ③ 窗面着色器只有 `out vec3 colorOut`，没有 alpha 端口（`planetSurfaceLite.glsl`）。
> **替代形态（已实施）**：两条边沿都是「新层画满 → 旧层退」——
> 下降侧门开同帧 `上屏翻牌 显示 62 块` + `接管`（预装配，甲）；
> 起飞侧 `T3-EXIT` 交接门等窗面覆盖 ≥0.98 再收旧层（滞回：视距 ×1.03 ⇒ 地球 545 → **578 m**）。
> CPU 光栅四边形那条路（`slot.setOpacity` 0.45 s 斜坡）仍是淡入，只是仅近地（足迹 < 1 m）才用。
> 见 [`changes/2026-11-30-takeoff-exit-handover.md`](../changes/2026-11-30-takeoff-exit-handover.md) §2.2。

| 项 | 内容 |
| --- | --- |
| 改什么 | 交接时 T3 先画，T2 窗面在 0.8–1.2 s 内 alpha → 0 再隐藏；起飞反向。CPU 窗面已有 `slot.setOpacity`；GPU 窗面**没有可变 alpha**（BUG-0157 §4 已写明），需要先查着色器有没有 opacity 端口，或改为"背板保留 + 延迟 1 s 隐藏"（无 fade，但不硬切） |
| 代价 | 中。要重写 `hideSurfaceView` 的调用点，并为 CPU/GPU 两条路径各写一份策略（组合根选一次）。**斜坡原语可以复用 `CrossBandFade`**（纯时间斜坡、`MAX_STEP_SECONDS` 已经防"一帧跳完"），但**触发点必须改成"新层 alpha = 1 才让旧层 aimAt(0)"**，不能一进带就开始倒数 —— 那正是 BUG-0157 的教训 1 |
| 收益 | 87 m 与 5 m 两处不再"跳"；与甲叠加后，**换层＝新层先就位 → 交叉 → 旧层退**，正好是 BUG-0157 教训 1 要求的形态 |
| 风险 | 两块内容本来就是"糊图 vs 3D"，交叉期会看到"重影"；斜坡时长 > 1.2 s 会被读成鬼影（`CrossBandFade` KDoc 已记）；GPU 路径若只能"延迟隐藏"，效果打折 |
| 判据 | 连拍窗区：交接前后 12 帧内**不存在**"上一帧 > 20、下一帧 < 5"的断崖；日志顺序必须是 `T3 接管 → T2 开始淡出 → T2 已隐藏` |

### 丙（1 周+，先量再定）：让世界在 87 m 以上也存在

> **状态 2026-11-30：丙-1 已实施**（上限 40 → 100 km ⇒ 地球入口 545 m），**丙-2 已否**。
> 理由：四叉树的基础 3×3 块（边长 ≈ 地平距）已经就是远景粗几何，再加一层"粗壳"
> 等于把同一件事做第二遍，还多付一条必须交叉淡入的接缝（与第一条原则冲突：
> 冗余表示会让"世界是什么"有两个来源）。实测：丙单独不够（390 m/s 下降时 2.2 s 装配 = 859 m），
> 必须与甲叠加。详见 [`changes/2026-11-30-ground-draw-ceiling-100km.md`](../changes/2026-11-30-ground-draw-ceiling-100km.md)。
>
> **状态 2026-12-11：800 m 档另立调研（不改上限）。** 真机实测确认：800 m 时 63 块计划**已经画到地平线**
> （`T3-TILED 叶=63 覆盖=100958m 地平=100958m`），窗口只是被 `1.2 × D ≤ 100 km` 的门关着；
> 而 100 km 在该高度的俯角与真地平线**角差 0 px**。也就是说这一档不一定要动 `ceiling`
> （动它会同时推高天空层半径与深度量子）。可行性、候选判据与必须补的验证见
> [`t3-takeover-altitude-research.md`](t3-takeover-altitude-research.md)。

| 子方案 | 内容 | 卡点 |
| --- | --- | --- |
| 丙-1 抬视距上限 | 把 `GROUND_DRAW_CEILING_M = 40 km` 抬到 150–300 km，T3 直接覆盖到 **1.2 km / 4.9 km** 高度（`d²/2R`） | **深度量化**：已实测 40 km 处量子 1000–2500 m、4.65 km 处 8–25 m；150 km 会差到什么程度**没量过**。抬之前必须先测 |
| 丙-2 粗壳真几何 | ADR-0013 的 W1+W2：球冠 + 以落点为心的粗 LOD 真几何（40–600 km 视距），T2 从"窗面画"变成"粗几何" | 工作量周级；要新建一层 LOD 与槽位预算；W3 交接仍要做 |
| 收益 | 治本：从 1 km 起窗外就是真 3D，"世界"不再在最后一刻出现 |
| 风险 | 深度精度、槽位/上传预算、真机未量；与 D4 的预算墙正面冲突（远处要覆盖 600 km，叶子数会爆） |

### 丁（研究项，先做小实验）：细化交叉

| 项 | 内容 |
| --- | --- |
| 改什么 | 子块上屏时父块保留 N 帧，两块用**互补抖动**（`terrainChunk.glsl` 加一个 per-slot `fade` 端口）或 alpha（不透明材质排序会坏，优先抖动） |
| 代价 | 中高：USDA 重建回合 + 每槽多一份网格（父块）+ 抖动需要屏幕坐标（未验证） |
| 收益 | 直接消掉 C；是 CDLOD/Cesium 的正统做法 |
| 前置 | 先做 **2 块** 的 A/B 小实验（同一机位、强制父块+子块重叠），确认平台能出抖动、且不掉到 5 fps。**不通过就不做全量** |

### 戊（不建议单独做）：冻结级别 / 降低质量目标

`t3-terrain-lod-level-switch.md` 的方案 1（降落全程冻结级别）能把"换级"降到 0，
但代价是雾墙提前、近景精度不再随高度变好。它治的是 C 的一个子集，
**不治 A/B**，单独做会让"最后一刻"更明显（世界更晚才细）。

---

## 6. 验收判据（可断言，先写在这里，实施时照抄）

> 一次完整起降（`land 300` → `landing start` → `DOCKED` → `landing takeoff` → `land 150`）：

1. **所有权切换 ≤ 2 次**（进一次、出一次）；`T3 地形接管` 事件必须发生在 `离地 ≥ 20 m`。
2. **任意一帧** `residentChunkCount ≥ min(planned, 9)`；交接前后 12 帧内窗区亮度
   **不存在"上一帧 > 20、下一帧 < 5"的断崖**（像素判据用 `emulator-screenshot` 的连拍；
   空间层截图冻结时（KB C20/C62）改用日志 + 人眼，并写明档位）。
3. **起飞不出现 `T3-GATE 退：视距不够` 的一刀切**：退层必须是主动的、有斜坡的。
4. **帧时间**：起降全程 `FRAME` 的 p95 ≤ 120 ms、最坏 ≤ 300 ms（当前 11 帧 > 300 ms，
   最坏 783 ms）；不达标时先修 `t2Raster` / `cruiseSurfaceBand`，不往画面上叠过渡。
5. `T3-TILED` 的近处 ε ≤ 目标 × 2（当前 27.5 px vs 目标 12 px）；超了就说明预算不够，
   要么加槽位、要么承认"最后一跳"仍在。

---

## 7. 未决（写清没查的，下一次不要重新猜）

1. **GPU 窗面能不能做 alpha / 抖动**：**2026-11-30 已答：不能**（三条证据见 §5 乙的状态框）。
   跨带淡化只能做在 CPU 光栅四边形那条路上（`slot.setOpacity`），GPU 路径只能是"新层画满 → 旧层退"。
2. **深度量化在 150–300 km 是多少**：40 km 已有 1000–2500 m 量子；抬视距之前必须补测
   （`2026-11-17-depth-buffer-measured.md` 的方法可复用）。
3. **平台是否支持新增顶点属性 / `uv1`**：丁如果要走"顶点 morph"而不是抖动，必须知道这一点。
4. **抖动需要屏幕坐标**：Custom Function 里能不能拿到 `fragCoord`，未验。
5. **真机数字**：9.29 ms/块、2629 ms/64 槽都是模拟器数字，不能当真机预算（`research-before-decide`）。
6. **帧时间的根因**：`t2Raster` 最高 543 ms 是"CPU 光栅分辨率/片数"还是"每帧都在整扇重画"，
   本轮只看了日志，没有 profile。

---

## 8. 参考与许可

| 来源 | 用途 | 许可 / 边界 |
| --- | --- | --- |
| SpaceEngine 官方博客 / 用户手册 | 立方球四叉树、屏幕误差细分、祖先纹理、逐帧纹理生成 | 闭源；**只取公开描述，不读二进制、不逆向**（EULA 禁止） |
| KSP / Kopernicus Wiki | PQS / ScaledVersion、`fadeStart`/`fadeEnd`、`planetOpacity` | 闭源；只取公开文档的机制描述 |
| 《星际公民》CitizenCon 2949 转录、Planet Tech v5 Wiki、Genesis 官方视频 | 4 km 瓦片、medium tiles、气候数据驱动、远景着色器消除 pop-in | 闭源；只取官方公开描述，不引用其数值 |
| 《无人深空》GDC 2016 演讲、Polygon 报道 | 立方球映射、体素/对偶等值面、LOD 重叠与混合 | 闭源；只取公开演讲描述 |
| Filip Strugar, *CDLOD* | 连续 LOD + 顶点 morph | 论文公开；参考实现 MIT（[nickyvanurk/cdlod](https://github.com/nickyvanurk/cdlod)） |
| Losasso & Hoppe, *Geometry Clipmaps*；GPU Gems 2 第 2 章 | 嵌套环 + 过渡区 morph | 论文公开；章节为 NVIDIA 免费在线章节 |
| Cesium Native `TilesetOptions.h` + Cesium 博客 | 1 s LOD 过渡、旧瓦片等新瓦片淡入、互补抖动 | Apache-2.0（只取机制，不拷代码） |
| OpenSpace `RenderableGlobe` 文档 | 分层 renderable / 瓦片 globe | MIT（只取机制） |

**没有做**：没有安装、没有读二进制、没有逆向 SpaceEngine / Star Citizen / KSP / NMS；
没有逐帧解码录像（`emulator-video` 纪律）。所有"业界怎么做"都来自上表的公开文字。
