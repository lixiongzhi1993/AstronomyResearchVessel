# ADR-0024：地球高程走 GPU 的唯一可行通道 —— 贴图当数据、图内取样后送进 Custom Function

- 状态：**已定（2026-11-20 负责人拍板：先查行业做法，无更优解就选「C：着色器自己采 DEM／反照率贴图」）·
  P0 / P1 / P2 / P3 的**读数级判据全部通过**（P0 2026-11-20；P1 UV 链 `debug 19`；P2 DEM 采到数据 `debug 20`；
  P3 四向邻域 + DEM 高度 `debug 25`）；**画面级取证仍 `未验证`**（见 §15.4）。
  2026-11-21 补 §16：与 R-T3-1（舷窗只做透视）的关系已澄清，两条不再互斥。**
- 决策者：项目负责人（「渲染必须走 GPU」+「先调研行业案例」）、Agent（取证与方案排序）
- 触发：[BUG-0154](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) 定位完成 —— 着色器与射线数学无问题，
  真正的问题是默认地形途径 `earth-dem` 被 `PlanetSurfaceRecipe.supportsGpuPath` 排除，
  地球 T2 段退回 CPU 光栅（`t2Raster` ≈ 32 ms/帧），且那条光栅在 100 m 只画一条平涂 `(16,32,64)`。
- 关联：[ADR-0022](ADR-0022-gpu-render-share-order.md)（渲染归 GPU）· [ADR-0023](ADR-0023-planet-skin-single-source.md)
  （天体一层皮）· [`landing-and-terrain.md`](../design/landing-and-terrain.md) §5.1
- 关联知识库：`06-api-surface.md` §4.0.9（顶点阶段可采样贴图）· §4.0.10（贴图运行时可替换，名字 `<节点>_file`）·
  §4.0.4（Custom Function 端口 = 20 参数 + 2 连线）

---

## 0. 一句话

**行业没有人「为同一份高程写两套渲染器」**：大家一律把高程与影像当**贴图数据**，
在 GPU 上按 LOD 网格采样。本项目要保住「真实地球」又要走 GPU，只有一条路 ——
把 DEM／反照率做成材质图里的 `image` 节点，**在图内按片元 UV 取样**，再把取样结果
以连线（link）形式送进 `planetSurfaceLite.glsl` 的 Custom Function。

---

## 1. 现状：为什么今天必须二选一

| 配置 | 谁画地球 T2 | 100 m 窗内地面 | 帧代价 |
| --- | --- | --- | --- |
| `relief procedural`（`usesRealElevation = false`） | GPU 四边形 | 天空 + 有渐变与结构的地面（`debug 1` 上半窗黑＝未命中、下半窗灰 0.75＝命中） | 未单独量 |
| `relief earth-dem`（默认，`usesRealElevation = true`） | **CPU 光栅**（`四边形=可见`、GPU 件停在 `(0,−50,0)`） | 平涂 `(16,32,64)`，竖扫 12 点零色散 | `t2Raster` ≈ 32 ms/帧 |

`supportsGpuPath` 的三条判据里，第三条直接排除 `usesRealElevation`：
因为现有着色器的地形高度是**程序化纯函数**，喂不进真实高程；而 CPU 光栅手里有真实高度场。

⇒ 「真实地球」与「走 GPU」在当前实现下互斥，这不是着色器缺陷，是**数据通道缺失**。

## 2. 行业案例怎么解（公开文献与公开产品文档）

| 案例 | 做法 | 对本项目的意义 |
| --- | --- | --- |
| **Geometry Clipmaps**（Losasso & Hoppe, SIGGRAPH 2004；GPU 版见 GPU Gems 2 第 2 章） | 每一级 LOD 存一张**高程贴图**（`n×n` 顶点常量 xy + 贴图取样 z），顶点着色器里位移；法线另存一张双倍分辨率的贴图；层间用顶点**形变（morph）**过渡 | 高程是**贴图数据**，不是 CPU 网格；LOD 之间不是两套渲染器，是同一套公式的不同采样密度 |
| **Ellipsoidal Clipmaps**（Computers & Graphics 2015；High-performance 版 2023） | 把 clipmap 搬到椭球：**网格在顶点着色器里按 WGS-84 现生成**，高程仍是贴图；三片分区无缝缝合；强调「亚像素精度靠 GPU 单精度 + 相对眼坐标」 | 行星级用「相对眼」保精度 —— 本项目已有同样的 `quadCenterRel` 锚点相对坐标，这条路线上是熟的 |
| **Cesium**（quantized-mesh + `GlobeFS.glsl`） | 高程是四叉树瓦片（quantized mesh），影像／水体掩膜是**贴图**，片元里 `texture()` 采样；用 **GPU RTE（相对眼）** 保精度；不同重叠影像层现场拼 uber shader | 与 clipmap 同一结论：**所有地表属性都以贴图形式进 GPU** |
| Cesium LOD 交接（父/子瓦片同绘 + dithered opacity mask，0.5 s；或 Cesium-for-Unreal 的抖动淡出） | **不做顶点形变**，而是父子两层同时画、抖动透明渐变交接，中点交换深度归属 | 「两套渲染器突然切换」是公认要处理的问题；行业做法是**同一种几何的淡入淡出**，不是「网格 ↔ 光线步进」两种画法互换 |
| Outerra / 商业行星引擎（公开访谈） | 分页高程／影像纹理 + GPU 位移，整颗星球一套管线 | 同上 |

**共同点（三条）**：

1. **高程与反照率一律是贴图**，CPU 只负责「选哪一级、把哪几块送到 GPU」。
2. **LOD 只改采样密度**，不改画法；交接靠形变或抖动淡出，不靠换渲染器。
3. **精度靠相对眼坐标**（RTE），不靠放大世界坐标。

**对本项目的直接推论**：本项目现在是「T3 真几何（CPU 高度场 + GPU 片元）↔ T2 光线步进
（程序化纯函数）」，恰好是行业明确避免的「两套画法互换」。要让 T2 也吃真实高程，
唯一与行业一致的做法就是**把 DEM 变成贴图送进 GPU**。

## 3. 方案比较

| 方案 | 做法 | 优点 | 代价 / 阻塞 |
| --- | --- | --- | --- |
| A | 默认改回 `relief procedural` | 零新管线，立刻全 GPU | 地球**全域**（含 87 m 以下 T3）失去真实高程与真实反照率；推翻 2026-11-20 三份修改报告的工作 |
| B | 保持 `earth-dem` | 保住真实地球 | T2 段 CPU 光栅 32 ms/帧，违反「渲染必须走 GPU」；100 m 平涂不消失 |
| **C**（选定） | 材质图加 `image` 节点（DEM 高度 + 反照率），UV 由图内按**片元位置**现造，取样结果以连线送进 Custom Function | 与行业一致；两条都保住；贴图运行时可替换（KB §4.0.10 已验） | 需要 1–2 个 bundle 回合；**P0 未验**：`image` → Custom Function 的连线是否在**片元**阶段逐像素求值（KB §4.0.9 只验了顶点阶段） |
| D | T3 用 DEM、T2 用程序化 GPU | 两条各自最快 | 87 m 交接处可见色／形断层，正是行业花力气消除的现象 |

**选 C**。A 会推翻真实地球的全部工作；B 违反硬约束；D 制造新缺陷。

## 4. 决策：C 的分阶段实施

| 阶段 | 做什么 | 通过判据 |
| --- | --- | --- |
| **P0** | 一次性探针：`.usda` 里加 `Image`（64×64 起，`filtertype = "linear"`）＋ 由**片元位置**造的 UV，取样结果连线进 Custom Function，函数只把它当 `vec3` 输出 | 屏幕上出现**硬边**色块（每像素取样）而不是插值渐变（顶点取样）。硬边 ⇒ P0 通过，C 可行；渐变 ⇒ 只能走 P0′（见 §6）。**2026-11-20 已通过**：采样器用 `closest`（`linear` 会把格边糊成过渡带，削弱判据），判据与读数见 §10 |
| **P1** | 把 DEM 高度烘成一张全局等距柱状投影贴图（复用 `EarthSkin` 已有栅格，10 km/纹素先起步），Web 端不入库、运行期由 Kotlin 从 assets 读 → `TextureResource.create` → `setParameter("<node>_file", …)` | 100 m 窗内的地面**与 CPU 光栅同址**（同一经纬度取样的高度差 ≤ 1 个纹素量化步长） |
| **P2** | 反照率同样做成贴图送进函数（T2 与 T3 共用同一张） | 87 m 上下同一落点的地面均值色差 ≤ 3/255 |
| **P3** | 去掉 `supportsGpuPath` 对 `usesRealElevation` 的排除；CPU 光栅只保留为降级路径 | `earth-dem` 下 `GPU=已建 四边形=隐藏`，`t2Raster` 从帧明细里消失；100 m／3 km／30 km 三档都是「上天空 + 下地面」，色散 > 5 |

**不变式（P3 完成后必须成立）**：

> 同一落点、同一姿态（`surface attitude <航向> -10`）下，`relief procedural` 与 `relief earth-dem`
> 都必须由 GPU 四边形画窗，且窗内地面部分色散 > 5；两条途径的地理差异只允许体现在
> 「山在哪、海岸线在哪」，不允许体现在「谁在画」。

## 5. 精度与工程约束（不新造轮子，沿用已有事实）

- **精度**：窗面坐标已是锚点相对（`quadCenterRel`，米级量），与 GPU RTE 同一思路；
  30 km 高度上 `eyeDistanceM ≈ 6.4e6`、`b² ≈ 1e12` 仍在 fp32 有效位内（本次实测 `debug 17` 整窗命中）。
- **贴图约束**（KB §4.0.9 / §4.0.10，均已实测）：最小 64×64；必须 `texture()`；`filtertype = "linear"`
  与 `u/vaddressmode = "clamp"` 均被接受；运行期替换用 `material.setParameter("<节点名>_file", TextureResource.create(bitmap))`；
  `getParameterNames()` 返回空数组 ⇒ 参数名必须从打包产物的 `.parameterinfo` 里抄。
- **只有 2 个连线**：Custom Function 是「20 参数 + 2 连线」，其中参数只能 scalar/vector，
  贴图**不能**当参数。所以最多两级贴图（高度、反照率）能上，第三级（例如云影）要另想办法。
  > **2026-11-20 更正**：「20 参数 + 2 连线」是 `§4.0.4.4` 那次探针的规模，**不是上限**。
  > 现状：`PlanetSurfaceLiteMaterial` = 32 参数 + 2 连线；`TerrainChunkMaterial` = 19 参数 + **6 连线**。
  > 所以 DEM 与反照率各占一条连线**不是额度问题**；真正的成本是手写节点数与每回合 ~40 s 的打包。
  > 见 KB 06 §4.0.12。
- **顶点采样不是片元采样**：KB §4.0.9 的"渐变 + 零纯色"只证明顶点阶段；P0 的判据就是硬边色块。
- **改 GLSL 必清缓存**：删 `editor-asset/src/main/res3d/probe/.CacheData` + `editor-asset/build/spatial`
  后重打包，否则 bundle 里还是上一版字节码（这正是 BUG-0154 里 `debug 2/8` 毫无反应的真正原因）。

## 6. 如果 P0 不通过（P0′ 备选）

若 `image` → Custom Function 的连线确实退化成顶点插值，则 C 需要换形态：
**把 DEM 只在图内取样、算出「锚点高度 / 海岸线掩膜」两个标量**，再作为参数喂给现有着色器 ——
这样能救「落点高度与海陆判定」，救不了「逐像素地形起伏」；那时只能回到
「把 T3 的视距门槛抬到几十公里（真几何覆盖低空）」这一条，代价是块数与上传量，另写 ADR。

## 7. 明确不做

- 不改 T3 的真几何管线（P3 只换「谁画 T2」）。
- 不引入第二套世界坐标（继续锚点相对）。
- 不为「以后可能有第三张贴图」提前抽象：两条连线用完再说。
- 不采用 D（两条途径各画一半），它会在 87 m 交接处留下可见断层。

## 8. 未验证清单

| 项 | 怎么验 |
| --- | --- |
| ~~`image` → Custom Function 连线在片元阶段逐像素求值（P0）~~ | ✅ **2026-11-20 已验**：硬边棋盘（窗区纯黑 35.95% / 纯白 38.70%；`debug 0` 同机位 0%/0%），见 §10 |
| 运行期替换大贴图（2048×1024 级）的成本 | 换一次计时，模拟器只能给方向；真机必须实测 |
| 真机帧率（DEM 采样 + 15 段程序化噪声叠加） | 真机；模拟器数字不外推 |
| 30 km 高度上 10 km/纹素 DEM 是否够 | P2 后按地平线位置与色散判 |
| **节点图里能否算「片元射线 → 球面命中点 → 经纬度」**（P1 的前置） | `.usda` 里要有 `ND_atan2` / `ND_asin` / `ND_sqrt` 等算术节点；未查证前不写 P1 |

## 9. 来源（可追溯）

- Losasso & Hoppe, *Geometry Clipmaps: Terrain Rendering Using Nested Regular Grids*, SIGGRAPH 2004 —
  <https://hhoppe.com/geomclipmap.pdf>
- *Terrain Rendering Using GPU-Based Geometry Clipmaps*, GPU Gems 2 ch.2 — <https://hhoppe.com/gpugcm.pdf>
- *Ellipsoidal Clipmaps — A planet-sized terrain rendering algorithm*, Computers & Graphics 2015 —
  <https://dlnext.acm.org/doi/10.1016/j.cag.2015.06.006>
- *High-performance Ellipsoidal Clipmaps*, Graphical Models 2023 — <https://dlnext.acm.org/doi/10.1016/j.gmod.2023.101209>
- Cesium `quantized-mesh` 规范与 `GlobeFS.glsl`（水体掩膜／影像贴图 / GPU RTE） —
  <https://github.com/CesiumGS/quantized-mesh> · <https://github.com/CesiumGS/cesium/blob/0c585fe5/packages/engine/Source/Shaders/GlobeFS.glsl>
- Cesium 的 LOD 交接（dithered opacity mask）— <https://cesium.com/blog/2022/10/20/smoother-lod-transitions-in-cesium-for-unreal/>
- 本项目的平台实测：`docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.9 / §4.0.10 / §4.0.4

> 以上均为**公开文献与公开产品文档**。没有使用任何逆向工程得到的实现细节
> （见 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)）。

---

## 10. P0 结果：**通过**（2026-11-20 晚，模拟器；一个 bundle 回合）

### 10.1 改了什么

| # | 位置 | 改动 |
| --- | --- | --- |
| 1 | `editor-asset/.../Assets/probeCheckerboard64.png` | 新增 64×64 **单纹素**黑白棋盘（168 B） |
| 2 | `Sources/Scenes/PlanetSurfaceScene.usda`（**两份材质都改**） | 加 `ProbeImage`（`ND_image_color3`，`closest` + `clamp`）与 UV 链（`ProbePosition` → `ProbeExtractX/Y` → `ProbeCombine` → `ProbeUv`）；Custom Function 新增第 34 个输入 `color3f inputs:Default_33`（**连线**），输出端口改名 `Default_34` |
| 3 | `Assets/planetSurface.glsl` · `planetSurfaceLite.glsl` | 形参尾部新增 `vec3 probeTexColor`（端口顺序继续保持两版一致）；新增 `debug 18`：`colorOut = probeTexColor`，写在**求交之前** |
| 4 | `PlanetSurfaceShaderSurface.kt` · `DebugCommandParser.kt` | `DEBUG_MODE_MAX` 17 → 18（两处必须同步） |

### 10.2 读数（同一进程、同一机位 A/B/A）

机位：`relief procedural` → `land 100 2 23 10` → `surface attitude 0 -10`（`surface where` 复核 `俯仰=-10°/翻滚=0°`）；
窗区 = x 300–1700 / y 640–1440。

| 帧 | 序列 | 纯黑 <12 | 纯白 >243 |
| --- | --- | --- | --- |
| A1 | `surface gpu debug 18` | **35.95%** | **38.70%** |
| B | `surface gpu debug 0` | 0.00% | 0.00% |
| A2 | `surface gpu debug 18` | **35.95%** | **38.70%** |

- 逐行（y=1000）：`黑 34–37 px → 过渡 1–3 px → 白 34–37 px` 严格交替，一条线上 37 段。
- 逐列（x=1000）：周期 10–13 px（窗面 6.9 × 3.2 m，横竖比例对得上）。
- 窗面四边形只有 **4 个顶点**：顶点采样只能给出 4 个角色的双线性渐变，**不可能**出现纯黑白交替。

### 10.3 结论

1. **方案 C 成立**：`image` → Custom Function 的连线在**片元**阶段逐像素求值 ⇒ ADR §6 的 P0′ 不需要走。
2. 判据刻意用 `closest`（§4 原写 `linear`）：`linear` 会把格边糊成过渡带，让"硬边 vs 渐变"变得靠猜；
   P1 起再按 §5 的采样器要求换 `linear`（换采样器只改 `.usda`，不影响这条结论）。
3. **连线额度不是瓶颈**（§5 更正）：DEM 与反照率各占一条连线不存在名额问题。
4. 格边仍有 1–3 px 过渡带（`closest` 下不该有），成因未定位 —— 不影响"逐像素"这个结论，
   但 P1 若要靠贴图值做**数值**判据（高度差），要先排除这层糊边。

### 10.4 对 P1 的直接后果（新发现，免得下一轮重猜）

P0 只证明了"能逐像素采样"，**没有**解决"按什么 UV 采样"：

- DEM 是**全局等距柱状投影**时，UV 只能由**命中点**的经纬度给出；
- 命中点 = `normalize(centerRel + x·2·quadRight + y·2·quadUp)` 打一颗球（`eyeDistanceM` / `radiusM`），
  再点乘 `toBody` 三轴翻到天体固定系，然后 `lat = asin(y)`、`lon = atan2(x, z)`；
- 这些量**在节点图里都能拿到**（`quadCenterRel` 等既可作未接线节点输入参数写，KB §4.0.11），
  但需要 `ND_atan2` / `ND_asin` / `ND_sqrt` / `ND_dotproduct_vector3` 这些算术节点 —— **尚未查证是否齐备**。

⇒ P1 的第一个动作不是烘贴图，而是**在 `.usda` 里搭出这条 UV 链并用与 P0 同样的 A/B 方法验证它算得对**
（判据：把 `uv.u/uv.v` 直接当颜色输出，与 CPU 侧同一批像素的经纬度对拍）。

若 `ND_atan2` / `ND_asin` 不可用，则 P1 退回 **P1′：窗口局部 DEM 补丁贴图**
（UV 直接用 P0 这条链，代价是每次位姿变化 CPU 烘一小张并上传，且多窗不共享），
届时另写 ADR 并说明放弃了什么样的行业一致性。

---

## 11. P1 结果：UV 链**通过**（2026-11-20，模拟器，一个 bundle 回合 + 一次重装）

### 11.1 做了什么

`.usda` 的两份材质（`PlanetSurfaceMaterial` / `PlanetSurfaceLiteMaterial`）各加 **30 个算术节点**，
在**节点图里**逐像素算命中点经纬度并映射成等距柱状 uv，再用 `ND_combine3_color3` 压成
`color3` 走**第二条连线**（`inputs:Default_34`，输出端口随之顺延到 `outputs:Default_35`）送进 Custom Function：

| 段 | 节点 | 与 GLSL 的对应 |
| --- | --- | --- |
| 射线 | `DemOffsetX/Y`（`half · fragPos`）、`DemRayCenterPlusX`、`DemRayRaw`、`DemRay` | `normalize(center + x·halfRight·2 + y·halfUp·2)` |
| 求交 | `DemRayDotCenter`、`DemRayDotSquared`、`DemDiscriminant`、`DemDiscriminantClamped`、`DemDiscriminantRoot`、`DemHitDistance`、`DemHitStage` | `t = ray·C − √((ray·C)² − planeTerm)` |
| 天体系 | `DemHitToCenter`、`DemBodyX/Y/Z`、`DemHitRadius` | `dot(hit − C, toBodyX/Y/Z)` |
| 经纬 | `DemSinLatitude`、`DemSinLatitudeClamped`、`DemLatitude`（`ND_asin_float`）、`DemLongitude`（`ND_atan2_float`，端口 `iny`/`inx`） | `asin(dir.y)`、`atan2(dir.x, dir.z)` |
| uv | `DemLongitudeScaled`（×1/2π）、`DemU`（+0.5）、`DemLatitudeScaled`（×1/π）、`DemV`（0.5−）、`DemUv`、`DemUvColor` | `u = lon/2π + 0.5`、`v = 0.5 − lat/π` |

8 个两端量（窗心、两条半轴、眼→球心、`|C|²−R²`、天体三行基）由 Kotlin 在 `applyParameters` 里
**用 double 先算好**再写进材质参数（KB 06 §4.0.11 的唯一形态：`<节点名>_in1`）。

### 11.2 判据与读数（`debug 19`：单帧自证，无需参考图）

GLSL 侧用**同一套 float32 运算**再算一遍 uv，并逐像素比较：

| 颜色 | 含义 |
| --- | --- |
| 纯绿 `(0,255,0)` | 命中且两侧 uv 差 ≤ 5e-4（≈2048 宽等距柱状图 1 个纹素） |
| 红 | 命中但超阈值，`R = clamp(误差×1000)` |
| 深蓝 `(0.02,0.02,0.35)` | 该像素没打到球（不参与对拍） |
| 洋红 | 节点图给的 uv 非有限值 |

实测（模拟器，`relief earth-dem` + `land 800 2`，`shot.py` 取帧 + `color_bbox.py` 统计）：

| 预置 | 纯绿 | 纯红 | 深蓝 | 结论 |
| --- | --- | --- | --- | --- |
| `preset near`（200 km 高、96 m 足迹） | **30 706 px**（包围盒 `[1129,1030]-[1353,1167]`，即整扇窗） | 0 | 0 | 该窗内每个像素都一致 |
| `preset far`（3R 视距、9 km 足迹） | **1 143 087 px**（包围盒 `[573,554]-[1908,1644]`） | 0 | 147 px（临边未命中） | 换整套参数组仍一致，且"未命中"分支确实可达 |

**"未命中"档出现深蓝**同时说明颜色编码不是写死绿的：绿只在两侧算得一致时出现。

### 11.3 一个必须先解决的平台坑（本轮撞到）

首版把 8 个量写成 `ND_constant_*` 节点，结果 `spatialbundle` **静默**丢整份材质：
`uniformValues` 变 `{}`、`setParameter` 全 `NO_ENTRY`。已改「恒等 add 节点 + 未接线 `in1`」并加回归锁，
详见 [BUG-0155](../bugs/BUG-0155-material-graph-constant-node-drops-params.md) 与 KB 06 §4.0.12。

### 11.4 对 P2 的直接后果

- uv 已有**同一个颜色通道**（`Default_34`）承载，P2 只剩「把 DEM 烘成等距柱状贴图 → `DemUv` 接
  `ND_image_color3.inputs:texcoord` → 输出接到 `Default_34`」这一件事；`debug 19` 保留为回归判据。
- 采样器届时改 `linear`（数值判据要平滑），但**判据阈值要按纹素重算**，不能沿用 5e-4。


## 12. P2 结果：DEM 贴图**接进材质并采到数据**（2026-11-20，模拟器，两个 bundle 回合 + 两次重装）

### 12.1 做了什么

| 层 | 改动 | 文件 |
| --- | --- | --- |
| 资产 | 沿用已有的 `height_2048.png`（2048×1024 等距柱状，灰度），不做二次烘焙 | `EarthSkinLoader.HEIGHT_ASSET` |
| Kotlin | 新增 `EarthDemTexture`：解码成 `Bitmap` → `TextureResource.create` → 进程内缓存（只解一次） | `surface/adapter/EarthDemTexture.kt` |
| 材质图 | 两份材质各加两个 `ND_image_color3`：`DemElevationImage`（`DemUv`，物理射线 uv）与 `DemMapPreview`（object 空间 uv，`u = x+0.5`、`v = 0.5-y`），输出分别接到 `CustomFunction.inputs:Default_35` / `Default_36`；输出端口顺延到 `outputs:Default_37` | `PlanetSurfaceScene.usda` |
| GLSL | `planetSurface` 增两个 `vec3` 形参 `probeDemColor` / `probeDemMapColor`，新增 `debug 20`（物理 uv 的 `r`）、`debug 21`（`r*0.5`，用于反解传递函数）、`debug 22`（预览 uv 的 `r`） | `planetSurface.glsl` / `planetSurfaceLite.glsl` |
| 绑定 | `applyParameters` 里 `setParameter("DemElevationImage_file", tex)` / `setParameter("DemMapPreview_file", tex)`；探针容器把 `demTextureProvider` 一路穿到组合根 | `PlanetSurfaceShaderSurface.kt` / `PlanetSurfaceGpuProbe.kt` / `UniverseStage.kt` |
| 命令 | `surface gpu debug` 上限放到 22，帮助文本列出 20/21/22 | `DebugCommandParser.kt` |

### 12.2 判据与读数

| 判据 | 做法 | 读数 | 结论 |
| --- | --- | --- | --- |
| 贴图真的进了材质 | `list_params.py` 读打包产物 | 两份材质各 **86** 个 uniform 键，`samplerParameters` 里有 `DemElevationImage_file` / `DemMapPreview_file` | 通过 |
| 绑定真的执行了 | logcat | `EARTH-DEM-TEX: DEM 贴图已建件 2048×1024` / `SURFACE-GPU: DEM 贴图已绑 -> DemElevationImage_file` / `-> DemMapPreview_file` | 通过 |
| 采样值真的来自贴图 | 同机位 `debug 20` / `debug 22` 与 `debug 0` 的窗区差异；绑定日志逐条对照 | `debug 20` 窗区一片均匀灰（80–85），`debug 22` 出现 32 档连续亮度；绑定日志两条都在 | 通过（"能从图上取到数"这一层） |
| 全图可读 | `debug 22` + 32 档亮度直方图 | 32 档全部被占用，跨度 0–192；与 `height_2048.png` 的南北亮度轮廓正相关 | 通过 |

### 12.3 `debug 20` 为什么看不出大陆形状（这是预期，不是失败）

`preset near` 的足迹只有 96 m，而 2048×1024 等距柱状图在赤道处一个纹素约 **19.5 km**。
所以整扇窗落在**同一两个纹素**里，`debug 20` 必然是**一片均匀灰**（实测 80–85）。
据此不能说"贴图没接上"，也不能用它判断大陆形状 —— 判断全图必须用 `debug 22`（object 空间 uv 铺满整窗）。

⇒ **P2 的验收判据从此分两档**：
`debug 20` 只证明"物理 uv 这条链取到了图"，`debug 22` 证明"整张图与朝向都对"。
低空真实地形要看形状，必须等 P3 把 DEM 送进 `psHeightM` 之后再看真实画面，而不是看 `debug 20`。

### 12.4 本轮撞到的两个坑

1. **`uaddressmode = "wrap"` 让整份材质静默降级**（与 §11.3 的 `constant` 节点同形态）。
   改成 `periodic` 后 86 个参数恢复。已回写 KB 06 §4.0.14 并加单测锁（`.usda` 里出现 `"wrap"` 即失败）。
2. **`SpatialViewContent` 换了实例，探针实体挂在旧 content 上就整块不画**。
   成因是 `SpatialView` 重组时会传新的 content 实例，而材质窗面持有旧引用。
   修复：`PlanetSurfaceShaderSurface.rebindContent(next)`，探针 `attach` 时对已有窗面重绑。
   症状极具误导性（`debug 4` 全屏无洋红、日志一切正常），已写进 KB 06 §4.0.15。

### 12.5 对 P3 的直接后果

- 贴图与 uv 两条链都已就位，**P3 只剩三件事**：
  ① GLSL 里把 `probeDemColor.r` 反解成米（`psHeightM` 的高程项换成 DEM 项，细节噪声仍按原式叠加）；
  ② `PlanetSurfaceRecipe.supportsGpuPath` 去掉 `!usesRealElevation`；
  ③ 产品窗面（`PortholeSpace` 那条链）把 `EarthDemTexture.texture(context)` 注入 `PlanetSurfaceShaderSurface`。
- **反解系数必须先标定**：`debug 21`（`r*0.5`）就是为此准备的。同一张图的 `r` 在屏幕上不是线性值
  （材质出口走线性→sRGB，KB 06 §4.0.11），所以「归一化高度 → 米」的换算要用**同机位三帧标定**得出，
  不能按 `r*海拔上限` 直接乘。
- 反照率贴图（P2 的后半）**本轮没做**：DEM 这条链先打通并验收，反照率另起一个 bundle 回合。

## 13. P3 前置：**传递函数已标定**，但法线还有一条硬缺口（2026-11-20 深夜，模拟器）

### 13.1 结论一：`probeDemColor.r` 是**线性化后的灰度**（`r = sRGB_to_linear(g/255)`）

用 [DEBUG_DEM_RAMP] 把 DEM 换成 256 列灰阶斜坡，`debug 22` 在探针窗面内读出整条曲线
（窗面包围盒 `[1128,1030]-[1354,1167]`，扣掉 6 px 边框后取列均值）：

| u | 0 | 0.25 | 0.5 | 0.75 | 1.0 |
| --- | --- | --- | --- | --- | --- |
| 屏幕亮度 | 7.0 | 79.4 | 128.0 | 188.0 | 248.0 |

即 **屏幕 ≈ 源图灰度**（`0..255` 线性铺开），说明采样时的 sRGB→线性与输出时的线性→sRGB
互相抵消。再用 `debug 21`（`r × 0.5`）把两次变换分开：窗面内读数**恒 92.0**。
同一处（u≈0.5，屏幕 128 ⇒ `r = sRGB_to_linear(0.502) = 0.2158`）：

| 假设 | 预测屏幕值 | 实测 |
| --- | --- | --- |
| 采样解码 sRGB、输出编码 sRGB（0.5 乘在**线性**空间） | `255·sRGB(0.5×0.2158)` = **92.4** | **92.0** |
| 两端都不做变换（0.5 乘在**字节**空间） | 64.0 | ✗ |
| 采样原样当线性、只做输出编码 | 137.0 | ✗ |

⇒ 反解公式（P3 的入口）：

```
g01  = sRGB_encode(probeDemColor.r)          // 0..1，与源图字节一一对应
demM = ELEVATION_MIN_M + (ELEVATION_MAX_M − ELEVATION_MIN_M) · g01   // −11 500 … 9 500 m
```

两个端点常量**必须**取自 `EarthSkin.ELEVATION_MIN_M / ELEVATION_MAX_M`（与 `bake_earth.py` 同源），
不能在 GLSL 里另写一份 —— 否则烘焙脚本一改，GPU 与 CPU 的高程就差一个量程。

**档位**：`模拟器已验证`（2026-11-20，PICO Emulator；斜坡为临时开关 `DEBUG_DEM_RAMP`，验完已置回 false）。

### 13.2 结论二：**高程能接进去，法线接不进去** —— 这是 P3 的真正缺口

`psHeightM(direction, …)` 只拿得到一个方向。DEM 的采样点在**节点图**里，按当前片元的
物理 uv 取一次；`psNormalAt` 需要在东 / 西 / 南 / 北三个偏移方向上各求一次高程（中心差分），
而这三个方向**没有贴图值**。于是 P3 只有三条路：

| 方案 | 做法 | 代价 | 观感 |
| --- | --- | --- | --- |
| **N1**（4 次邻域采样） | 材质图再加 4 个 `ND_image_color3`（uv 由节点图的 uv 偏移 ±1 个纹素或 ±半个足迹算），把四个邻域值送进 Custom Function | 每份材质 +4 个节点 +4 个端口（现在 36 → 40），一次 bundle 回合；片元采样从 2 次变 6 次 | 正确：大尺度坡面也参与光照 |
| **N2**（DEM 只管高程，法线仍程序化） | `psHeightM` 返回 DEM 米值；`psNormalAt` 继续用程序化频带 | 零新增端口 | **错**：晨昏线 / 明暗来自另一套地形，海岸线处的坡向与轮廓对不上 |
| **N3**（DEM + 短波细节，法线由细节求） | 高程 = DEM + `< 30 km` 细节；法线只由细节项求（DEM 视为局部平面） | 零新增端口 | 近地可接受（96 m 足迹下 DEM 的坡度确实平缓），**但山体整体坡向丢失**；在 1–10 km 尺度上会看出"山是平的" |

判断依据（可复算，不用新数据）：DEM 一个纹素约 **19.5 km**（2048×1024 等距柱状，赤道），
`preset near` 的窗面足迹 96 m ⇒ 在一个纹素内部，DEM 的坡度贡献趋近 0，
**N3 在低空可以蒙混过关**；一旦足迹涨到 10 km 以上（`preset far` / 高空），
N3 的山体会明显发平。

**未决策**：选 N1（正确但要一轮 bundle）还是先落 N3（能立刻让 BUG-0154 的窗外出现真实地形，
再补 N1）。这条留给负责人拍板，不在本轮自行选择。

### 13.3 顺带发现

- `debug 21` 在**物理 uv** 档下必然是常数（窗面只覆盖一个纹素），它的价值只在"减半发生在哪个空间"，
  不要指望它出图像。
- `EarthDemTexture` 的建件日志原先写死 `2048×1024`，标定斜坡是 256×256 时日志会撒谎，已改为读实际位图尺寸。

## 14. P3 结果：N1 已落地（四向邻域 + DEM 高度），**画面待人工取证**（2026-11-20，模拟器）

负责人 2026-11-20 选 **N1**（材质图再加 4 个邻域贴图节点，一轮 bundle 做对）。

### 14.1 做了什么

| 层 | 改动 |
| --- | --- |
| `.usda`（两份材质各一份） | 新增 `DemUvOffsetU` / `DemUvOffsetV`（未接线输入 = 运行时写）→ `DemUEast` / `DemUWest` / `DemVNorth` / `DemVSouth` → 4 个 `combine2_vector2` → 4 个 `ND_image_color3`（`DemNorthImage` / `DemSouthImage` / `DemEastImage` / `DemWestImage`）；另加 `DemRealElevation` 标志节点。端口：`Default_37..40`（四向贴图）+ `Default_41`（float 标志），输出顺延 `Default_42` |
| `planetSurface*.glsl` | 形参新增 `probeDemNorth/South/East/West` 与 `float demRealElevation`；新增 `psSrgbEncode` / `psDemMeters` / `psDemDetailM` / `psTaperDetailToDem` / `psDemNormalAt`；主函数按 `demRealElevation` 选高度与法线来源；新增调试档 **23**（`0.5 + 40·(北 − 中心)`） |
| Kotlin 适配层 | 两处 uv 偏移（`DemUvOffsetU_in1` / `DemUvOffsetV_in1`）+ 真实高程开关（`DemRealElevation_in1`）+ 4 个邻域贴图绑定（同一份 `TextureResource` 绑 5 次）；`DEBUG_MODE_MAX` 22 → 23 |
| `PlanetSurfaceRecipe` | `supportsGpuPath` **去掉** `!usesRealElevation`；`PlanetSurfaceView.shaderRequest` 的振幅改用 `relief.preferredAmplitudeM`（真实高程 11 500 m，否则 DEM 会被 6 000 m 量程夹掉） |

### 14.2 一个必须记住的坑：**偏移小于一个纹素 ⇒ 四向采样全部落回中心**

第一版按 `psNormalAt` 的老步长（`足迹 × 1.5`）换算 uv：近景足迹几十米，
而 DEM 纹素是 19.5 km，`Δu` 只有 1e-5 量级 ⇒ `debug 23` **满屏恒灰 188**
（= 线性 0.5，差为 0）。改成「一个纹素」`Δu = 1/2048`、`Δv = 1/1024` 后同一档
出现 179–245 的真实纹理差。

**推论**：DEM 法线的差分尺度由**纹素**决定，不是由屏幕足迹决定；更细的起伏只能
交给细节噪声项（本轮取 26 km 一段）。

### 14.3 验证

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| `list_params.py` 两份材质各 144 参数，含 `Dem*Image_file` / `DemUvOffsetU_in1` / `DemRealElevation_in1` | 通过（bundle 没被静默降级） | 模拟器已验证 |
| `debug 23`（`relief earth-dem`，`land 3000`） | 灰度 179–245、非恒定 ⇒ 四向采样真的采到邻域纹素 | 模拟器已验证 |
| `surface gpu on` 判据行 | `T2=激活 … 接管=地球 … 足迹=60.6m GPU参数=有` ⇒ **真实高程天体已经上图**（BUG-0154 的关断条件消失） | 模拟器已验证 |
| 贴图绑定日志 | `DEM 贴图已绑 / DEM 预览贴图已绑 / DEM 四向邻域贴图已绑` 三条齐 | 模拟器已验证 |
| GPU 与 CPU 光栅同机位画面 | 窗心区亮度分布差得较多（GPU std 52.8 vs CPU 18.0），**无法仅凭统计判定对错** | **未验证** |
| `:app:testDebugUnitTest` | 2737 例全过 | 模拟器已验证（JVM） |

### 14.4 交给下一轮的第一件事

1. 人工看 `surface gpu debug 0` 与 `surface gpu product off` 两张同机位图（`.tmp-shots/p3-gpu-dem.png` / `p3-cpu-dem2.png`），
   判断 DEM 地貌是否一致、法线是否有"塑料感"或翻折。
2. 若法线过强/过弱，调 `psDemNormalAt` 里的 `demSlope` 权重（当前 1.0）。
3. `debug 2`（法线色）在 DEM 模式下仍调 `psNormalAt`（程序化），要同步改成 `psDemNormalAt` 才能用它取证。

## 15. P3 收尾：`debug 2` 已接 DEM 法线，邻域偏移有单测咬合（2026-11-20 晚）

§14 的三条遗留里，第 3 条已完成，第 1/2 条**本轮仍然做不了**（原因见 §15.4）。

### 15.1 `debug 2` 现在按档位分派

`planetSurface.glsl` / `planetSurfaceLite.glsl` 的 2 号档改成：

```glsl
vec3 n = (demRealElevation > 0.5)
    ? psDemNormalAt(hitDirection, radius, footprintM, metersPerUnit, seed,
        probeDemNorth, probeDemSouth, probeDemEast, probeDemWest)
    : psNormalAt(hitDirection, radius, footprintM, metersPerUnit, seaLevelM, amplitudeM, seed, ridgeSeed);
```

不改的话，DEM 档的 `debug 2` 画的是**程序化地形的坡向**，与 `debug 0` 的明暗来源不是同一套，
拿它给 DEM 法线取证会得到错误结论（看起来"DEM 法线正常"，其实那根本不是 DEM 的法线）。

### 15.2 新增 24 / 25 两档（都只读已接线的端口，不需要重打包 bundle 之外的东西）

| 档 | 输出 | 为什么需要 |
| --- | --- | --- |
| 24 | `vec3(demRealElevation)` | 纯白 = 真实高程档生效。写错端口时它停在 0（纯黑），比"看画面猜"快 |
| 25 | `vec3(中心.r, 北.r, 东.r)` | 三路采样原样出图，**一个像素同时给出三个纹素**，用来核对邻域偏移真的落在相邻纹素上 |

### 15.3 `debug 25` 的实测读数（`relief earth-dem`、`land 3000 2 23 10`、俯仰 −10°）

窗内 34.2 万像素：

| 判据 | 读数 | 说明 |
| --- | --- | --- |
| 三通道**全同**的像素 | **0.96 %** | 四向采样没有落回同一个纹素（若偏移按足迹算，这里会是 ~100 %） |
| `|北 − 中心| > 1` 的像素 | **71.9 %**，均值 2.69 灰阶 | 相邻纹素的高程差在 19.5 km 基线上约 200 m，量级正确 |
| `|东 − 中心|` | 均值 1.88 灰阶，P99 17 | 同上 |
| 中心通道换回贴图字节 | 中位 **143.9**（线性 → sRGB 编码后） | 落点（23°N, 10°E）附近高程图字节中位 **148** ⇒ 差 4 个字节 ≈ 330 m，属于"窗口覆盖范围比 ±4° 大"导致的正常出入 |

结论：**邻域采样与高程传递都成立**，档位 `模拟器已验证`。

### 15.4 为什么画面级取证仍然记 `未验证`

本轮模拟器**意外退出两次**（宿主侧没有任何 qemu 崩溃日志，冷启动后能恢复设备），恢复过程中确认了两条
与画面无关、但会直接造出"全黑截图"的环境事实（已回写 `docs/knowledge-base/pico-emulator/05-observed-limits.md`
的 C67 / C68）：

- 调用进程不在前台时 `SetForegroundWindow` **静默失败**，XR 运行时停在 `FPS=22/60`，
  连续几次 `screencap` 会返回**方差完全相同**的同一帧（不是"画面黑"，是"采到的是旧帧"）；
- 系统"进入全空间"确认弹窗在场时，`uiautomator dump` 是**空的**、`screencap` 只拿到 2D 面板层。

所以本轮**没有**产出可信的 `debug 0` / `debug 2` 同机位对照图。按 `bug-knowledge-base.mdc` 的
档位要求，画面质量（地貌是否一致、法线是否有塑料感 / 翻折、坡向正负是否反）仍记 `未验证`，
留给下一次在模拟器窗口可见、且确认已进入 Stage 的一轮做。

### 15.5 一条新的回归锁（JVM）

`PlanetSurfaceShaderParityTest.P3 的四向邻域偏移是一个 DEM 纹素且方向不反` 把三件事咬在一起：

1. Kotlin 的 Δu / Δv 必须由 `EarthDemTexture.HEIGHT_TEXTURE_WIDTH/HEIGHT` 推导（不许手写常数）；
2. 着色器坡度分母的角步长必须 = 2π/2048 与 π/1024（±1e-6）；
3. `.usda` 里北 = `v − Δv`、南 = `v + Δv`、东 = `u + Δu`、西 = `u − Δu`（写反不报错，只会让光照反向）。

改分辨率只改一处、或把方向写反，都会当场红。（全量单测 2738 例全过。）


---

## 16. 与 R-T3-1 的关系：不互斥（2026-11-21 澄清）

`landing-and-terrain.md` §0.1 的 **R-T3-1** 在 2026-11-17 被写成「产品路径禁止把四边形当世界内容」，
2026-11-20 本 ADR 的方案 C 又把「DEM 贴图进产品窗面四边形的 Custom Function」定为唯一可行通道 ——
两张"已拍板"的字面要求互斥。负责人 2026-11-21 澄清了 R-T3-1 的**本意**：

| 项 | 结论 |
| --- | --- |
| R-T3-1 禁止什么 | **把窗外世界烘焙成贴图挂在玻璃 / 窗面上**，以及让**舷窗**承担场景绘制。舷窗的职责只有**透视** + **限制可见区域** |
| 为什么 | 2026-11-03 那版"舷窗自己画整帧贴图"是显示缺陷的集中来源；改法是"舷窗只开孔，世界自己渲染" |
| 本 ADR 的 T2 四边形属于什么 | **宇宙世界内的独立实体**（挂在宇宙世界根下、按窗位姿摆放、只覆盖窗孔），属**过渡档的显示载体**，不是"贴在玻璃上的画" |
| 不变的红线 | 碰撞与落点判定**永远读 `TerrainHeightField`**，不读任何四边形；档位必须打日志 |

展开见 [`changes/2026-11-21-design-review-rulings.md`](../changes/2026-11-21-design-review-rulings.md) §2.1。

**仍然记债**：T2 光线步进 ↔ T3 真网格的双渲染器交接（87 m 门槛）没被这条澄清消掉，
与本 ADR §2 引用的行业共识（"同一份高程不写两套渲染器"）相反。消债方案另立 ADR，不在本轮决定。
