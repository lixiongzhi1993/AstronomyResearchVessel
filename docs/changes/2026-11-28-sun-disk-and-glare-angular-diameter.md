# 修改报告：太阳角径三带统一为物理值（T1 光斑 / T2 片元日盘 / T3 地面太阳盘）

- 日期：2026-11-28
- 触发：用户选定视觉优化待办 **V7**（BUG-0168），并在「角径口径」二选一中选 **A · 物理优先**
- 影响面：需求（太阳观感口径）· 设计（角径唯一来源、眩光不再是"放大镜"）· 代码（`universe` / `surface` / `porthole` / `tablet.surface` / `editor-asset`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 太阳角径有三套：T1 光斑 0.843° / T2 片元 1.404°–2.562° / T3 0.267° | 三带都读 `SunAngularSize` 的同一个物理角径 `asin(R/d)` | 用户选 A；BUG-0168 根因 A |
| 2 | 设计 | T1 显示下限 0.6°（全角 1.2°），1 AU 也被抬到 0.6° | 显示下限 **0.15°**，只压亚像素抖动；≤1.78 AU 全按物理角径 | 用户选 A；0.15° ⇔ 1.78 AU |
| 3 | 设计 | 眩光把本体从 θ 放大成 `√(θ² + 0.8²)`（1 AU 处 3.16 倍） | 眩光**不放大几何**：`Θ = max(θ, G)`，只按 `L = (G/Θ)²` 压亮度，保持光通量 `L·Θ² = G²` | 用户选 A；V7 判据"眩光层不得把核放大成第二个盘" |
| 4 | 设计 | T2 日盘用 `smoothstep(0.9990, 0.9997, mu)` 写死（5.3–9.6 倍） | 改由输入端口 `sunHalfAngleDeg`（`Default_51`）逐天体逐帧给，形状走 `psSunDiscIntensity`（与 impostor 同一条曲线） | 用户选 A；火星 1.52 AU 处若仍写 0.267° 会大 52% |
| 5 | 设计 | T3 太阳盘固定 `SunDisk.HALF_ANGLE_DEG`（1 AU 值） | 逐天体现算：舷窗路径用 `centerRadiusSolar × R☉ / 星体距离`，地表 Stage 用 `radiusSolarOfLuminosity(光度, 温度)` 反解半径 | 同上；交接单只带光度与温度 |
| 6 | 设计 | T3 太阳盘贴图是 `sharedStarGlareTexture`（高斯点光源，核心只占 1/10 半径） | 换成 `sharedBodyImpostorTexture`（实心圆面占 1/2.6，外面一圈发光裙），与 T1 / T2 同一条临边昏暗 + 外晕 | 换带要"只换坐标系不换脸"（P2 判据） |
| 7 | 需求 | V7 判据原文写 `2·atan(R/d)` | 按 `2·asin(R/d)` 实现 | `atan` 用的是"切线"，真实投影是 `asin`；1 AU 处两者差 0.002°，但贴脸时必须用 `asin` 才不越界 |

## 2. 每条变更的展开

### 2.1 角径唯一来源 `SunAngularSize`

- **原来的设计**：[BUG-0168](../bugs/BUG-0168-sun-glare-size-jumps-between-bands.md) §3 —— 三套数各自有"当时看着还行"的理由，
  但没有任何契约要求连续。1 AU 处三者分别是 0.843° / 1.404°–2.562° / 0.267°。
- **新的设计**：新增 `com.spacetraveler.universe.SunAngularSize`（纯 Kotlin，无 SDK 依赖）：

  | 成员 | 含义 |
  | --- | --- |
  | `HALF_ANGLE_AT_ONE_AU_DEG = 0.26644f` | `asin(0.00465047)`，`0.00465047 AU` 取自 `PlanetModel.SUN_RADIUS_IN_AU`；只作兜底默认值 |
  | `DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15f` | 显示下限（全角 0.3°）。物理半角 ≥ 0.15° ⇔ 距离 ≤ 1.78 AU |
  | `halfAngleDegreesOfRatio(R/d)` | `asin` 解，比 > 1 夹到 1（贴脸代理不返回 NaN） |
  | `halfAngleDegrees(R, d)` / `halfAngleDegreesOfAu(R, d)` | 米 / AU 两个入口 |
  | `radiusSolarOfLuminosity(L, T)` | `R/R☉ = √(L/L☉) / (T/T☉)²`，`T☉ = StellarModel.SUN_TEMPERATURE_K`（5 772 K） |

- **为什么改**：用户选「A · 物理优先」；V7 原文判据是"同一恒星在 3 个距离上，日盘角径相对误差 < 5%"，
  只有把角径收成一个来源才可能成立。
- **影响**：`SystemSkyLayout`（T1 圆面 + 光斑）、`StarGlareModel`（T1 眩光）、
  `PlanetSurfaceShaderSurface` / `PlanetSurfaceRecipe` / `SurfaceBandAssembly`（T2 端口）、
  `PortholeEditorHost` 与 `SurfaceWorldRig`（T3 太阳盘）。
- **没覆盖的**：行星与卫星的显示下限（`PLANET_HALF_ANGLE_FLOOR_DEG = 0.35°`）不动 —— 那是"圆面贴片不闪"的
  显示下限，与太阳角径不是同一件事，本轮不合并。

### 2.2 眩光不再放大本体

- **原来的设计**：`StarGlareModel.glareOfBody` 里 `widened = sqrt(θ² + G²)`，`G = 0.8°`。
  1 AU 处 θ=0.267° ⇒ 0.843°，屏上 3.16 倍；这条"外晕"与本体同色同亮度，人眼读成一个更大的太阳。
- **新的设计**：

  ```kotlin
  val angle = max(theta, unity)            // unity = DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15°
  val fluxBrightness = (unity / angle) * (unity / angle)   // L · Θ² = G²
  ```

  眩光的**几何**等于本体角径，只按面积摊薄亮度。近距（θ ≥ 0.15°）时亮度恒 1、角径恒 θ。
- **为什么改**：V7 判据"窗内只出现一个亮核"；`√(θ²+G²)` 必然造出第二个盘。
- **影响**：`StarGlareModelTest` 原 4 条 `sqrt` 断言作废，改成物理角径 + 光通量守恒两组。
  1 AU 巡航太阳全角从 1.69° 缩到 0.53°。
- **没覆盖的**：外晕的**视觉**亮度（`G/Θ` 摊薄后近距完全无晕）是否够看，要真机人眼判。

### 2.3 T2 片元日盘改端口

- **原来的设计**：`planetSurface.glsl` 里 `smoothstep(0.9990, 0.9997, mu)` —— `mu` 是视线与太阳方向的余弦，
  0.9990 ⇔ 2.562°、0.9997 ⇔ 1.404°，与物理 0.267° 差 5.3–9.6 倍。
- **新的设计**：
  - 着色器函数签名加一个 `float sunHalfAngleDeg`（紧挨 `coverage` 之前），三处 `psSky` 调用同步；
  - 日盘改用 `psSunDiscIntensity(r)`，`r = acos(mu) / (radians(sunHalfAngleDeg) * PS_SUN_HALO_SCALE)`，
    `PS_SUN_HALO_SCALE = 2.6` 与 `BodyImpostorTexture` 的圆面/裙边比例同源；
  - 端口 `float inputs:Default_51`（两套材料各一份），Kotlin 侧 `PARAMETER_SUN_HALF_ANGLE = "CustomFunction_Default_51"`；
  - USDA 里 `Default_51` 默认 `0.26644`，`Default_52` 继续作输出色（原 `Default_51` 顺延）。
- **为什么改**：写死的 `mu` 阈值无法逐天体（火星 1.52 AU 物理半角 0.175°，写死值会大 52%）。
- **影响**：`PlanetSurfaceScene.usda`、`planetSurface.glsl`、`PlanetSurfaceShaderSurface`、
  `PlanetSurfaceRecipe`、`PlanetSurfaceShaderRequest`、`PlanetSurfaceView`、`SurfaceBandAssembly`、
  `PlanetSurfaceShaderParityTest`、`SurfaceSkyTest`；`editor-asset.bundle` 重打包（1 270 944 B）。
- **没覆盖的**：`assembleDebug` 时 `spatialbundle.exe` 的材质缓存按**文件名**哈希，
  改过着色器必须清 `.CacheData/MaterialCache` 与 `BundleCache`，否则打进旧字节码（本轮踩到过一次）。

### 2.4 T3 太阳盘逐天体 + 换贴图

- **原来的设计**：`createSunDiskEntity` 用 `sharedStarGlareTexture`（高斯 PSF，`σ=0.10`），
  本体核心只占四边形半径的 1/10 ⇒ 1 AU 的太阳在屏上落到 ~0.05°，是个针尖。
- **新的设计**：
  - 贴图换 `sharedBodyImpostorTexture`（实心圆面占 `1/BODY_HALO_SCALE`，外面发光裙），
    与 T1 行星圆面、T2 日盘共用同一条临边昏暗 + 外晕曲线；
  - 两处调用方各自现算半角：`PortholeEditorHost`（舷窗内）用 `centerRadiusSolar × R☉ / 星体距离`；
    `SurfaceWorldRig`（地表 Stage）用 `radiusSolarOfLuminosity(交接单光度, 温度)` 反解半径；
  - `SunDisk.HALF_ANGLE_DEG` 保留，但改为 `SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG` 的别名（兜底默认值）。
- **为什么改**：换带时"只换坐标系、不换大小、不换脸"。
- **影响**：`SkyDome.kt`（`createSunDiskEntity`）、`PortholeEditorHost`、`SurfaceWorldRig`、`SunDisk.kt`、`SunDiskTest`。
- **没覆盖的**：太阳盘在 2K 舷窗上 1 AU 只有约 12 px，**亮度**是否够（需要曝光/泛光）不在本轮。
- **后续修正（同日）**：贴图路线被 [BUG-0216](../bugs/BUG-0216-t3-sun-disk-not-rendered.md) 推翻 ——
  平台会给 `UnlitMaterial` 绑基色贴图时**整批不画该实体**。T3 太阳盘改成 169 顶点的径向扇面
  （`universe/SunDiskMesh.kt`），圆面 / 亮边 / 外晕由顶点色承担；形状曲线仍是
  `bodyImpostorIntensityAt`，所以第 2.4 节"与 T1 / T2 同一条曲线"的口径不变，
  变的只是"曲线采样在顶点上还是纹素上"。`sharedBodyImpostorTexture` 在 T3 这条路径上**不再使用**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [BUG-0168](../bugs/BUG-0168-sun-glare-size-jumps-between-bands.md) | 状态改「已修复」，补 §4 实施、§5 验证（JVM + bundle）、复现历史 |
| [`docs/plans/2026-11-27-visual-optimization-backlog.md`](../plans/2026-11-27-visual-optimization-backlog.md) | V7 标「已完成（2026-11-28）」，实施侧清单与"建议先做 V7"同步 |
| [`docs/changes/README.md`](README.md) | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测（全量） | 4 218 例 / 0 失败（新增 `SunAngularSizeTest` 8 例；改 `StarGlareModelTest`、`SunDiskTest`、`SurfaceSkyTest`、`SystemSkyLayoutTest`、`PlanetSurfaceShaderParityTest`） | `模拟器已验证`（JVM 侧） |
| `assembleDebug` | 通过；`editor-asset.bundle` 1 270 944 B | `模拟器已验证` |
| bundle 解包 | 两套材料都含 `CustomFunction_Default_51 = 0.26644` | `模拟器已验证` |
| 运行期（模拟器） | `surface gpu` 窗面建件 28.9 s 完成、端口写入无 `setParameter` 报错；`light` 读数 `视半角=0.27°`（与 `HALF_ANGLE_AT_ONE_AU_DEG` 一致） | `模拟器已验证`（端口/读数） |
| 画面：T2 日盘 | **未取得**：舷窗当前显示星空面（`porthole side` → `面=星空`），窗内没有地表着色器日盘；`surface gpu debug 3` 改写未改变像素 | `未验证` |
| 画面：T3 太阳盘 | **已取得**（2026-11-28 第二次取证，贴图路线改扇面后）：`dome/cloud/ship off` + `sun phase 30`，亮斑峰值 239、`th=40` 593 px（bbox 31×25）、径向剖面 239→213→161→111→85→57→33→10→0 平滑单调；发光外径 ≈1.40° 与 `四边形=1.39°` 吻合；头部转 −6.5° 亮斑移 +139 px（21.4 px/°）⇒ 世界锚定。详见 [BUG-0216](../bugs/BUG-0216-t3-sun-disk-not-rendered.md) §5 | `模拟器已验证` |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **T2 日盘的画面验收**：需要在"窗面确实由地表着色器画"的状态下取证 ——
   候选入口是出舱后的地表 Stage（`surface world sun on/off` A/B），或打开 `DEBUG_PLANET_SURFACE_PROBE`
   用 `surface gpu product on` 直接看窗面。本轮只验到端口与读数，**不得**把本项写成"画面已验证"。
2. **1 AU 太阳在 2K 舷窗上约 12 px 是否够亮**：这属于曝光/泛光，与本条（角径一致）是两件事。
3. **`DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15°` 的观感回调**：0.6° 时代的"远看恒星也要是个盘"是否仍然成立，
   要在 1.78 AU 之外（火星轨道外）看一眼才定。
