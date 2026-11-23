# 修改报告：太阳系实景化 + 外部黑洞测试行星系

- 日期：2026-11-18
- 触发：用户反馈（新需求，四条）
- 影响面：需求 · 设计 · 代码（`universe` / `celestial` / `surface` / `debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 贴地/地形调试默认落点 = 程序化系统最外侧那颗超级地球（R ≈ 13 544 km，星空方位与轨道线都是程序化随机值） | `land` 默认落到太阳系地球（真实 6371 km，星空方位/轨道线用 `SolarSystem` 真值） | 用户 2026-11-18 |
| 2 | 需求新增 | 贴地 T3 海洋只有海陆分色，无水面渲染 | 把 T2 球面着色器里已验证的水面（波浪法线 / 菲涅尔 / 泡沫 / 双叶太阳高光 / 深度吸收）移植到贴地 T3 路径 | 用户 2026-11-18 |
| 3 | 需求新增 | 贴地天空 = 常量色 + 12° 渐变带，无云、无太阳盘 | 天空加**体积云（raymarch）** + 太阳盘；体积云只真机验证、模拟器降级 | 用户 2026-11-18 + 拍板 |
| 4 | 需求新增 | 太阳系天体数据层已有，但环 / 小行星带未接舷窗渲染，气巨/冰巨/无大气近距表面未逐颗验证 | 环 / 小行星带接进渲染；月球 / 火星等无大气天体近距表面逐颗验证 | 用户 2026-11-18 |
| 5 | 需求新增 | 黑洞 / 中子星仅作为**中心天体**程序化生成（`SystemCenterKind`） | 新增 authored 黑洞行星系：黑洞中心 + 中子星 / 白矮星绕转（扩展天体模型让绕转体可以是致密残骸） | 用户 2026-11-18 + 拍板 |
| 6 | 算法来源 | 参考工程 `holooooo/webgl-seascape-video`（GitHub API `license: null`，无许可证） | 自研重写：理解技术方案不照搬，算法出处写公开文献（Tessendorf《Simulating Ocean Water》/ GPU Gems 水体 / Nishita 大气散射）；需要美术素材时按 `asset-sourcing.mdc` 优先级找可商用来源 | 用户 2026-11-18 + `algorithm-provenance.mdc` |

## 2. 每条变更的展开

### 2.1 贴地落点改地球（本轮已实施）

- **原来的实现**：`debugPlanetSystem()` 从 `debug-planet-ahead-4` 前缀的程序化系统里挑一个带行星的系统；`installDebugLand` 默认取**最外侧**那颗行星。在调试种子序列里，那颗恰好是超级地球（R ≈ 13 544 km，`land` 命令注释里的原话），所以贴地/地形调试一直在测一颗 2.13 R⊕ 的假地球，星空方位与轨道线也都是程序化随机值。
- **新的实现**：
  - `debugPlanetSystem()` 直接返回 `SolarSystem.SYSTEM`（真实观测值）。
  - `installDebugLand` 默认下标改为 `SolarSystem.EARTH_INDEX`（地球，`land` 不再落到最外侧）。
  - 删除已无消费方的 `DEBUG_PLANET_SYSTEM_ID_PREFIX` 常量与其 import。
- **为什么改**：用户要求「将测试用的类地行星直接改为地球」。地球的半长轴（1 AU）、半径（6371 km）、星空方位、轨道线位置都必须用太阳系真值，才能和后续水面/体积云的验收尺度（真实地平距 10.7 km@9m 等）对齐。
- **影响**：`land` / `planet` 两个调试摆位命令改用太阳系（`planet` 默认仍是最外侧那颗，但现在是太阳系的阋神星）。`land` 的地形种子由 `"地球".hashCode()` 派生（`PlanetLanding.bodyScaleOf` 的既有规则，未动）。
- **没覆盖的**：`moon` 命令此前已单独指向太阳系（`solarSystemForDebugMoon`），本轮不动。

### 2.2 水面（本轮已实施）

T2 球面着色器 `planetSurface.glsl` 已有 `psShadeWater`（波浪法线 + Schlick 菲涅尔 + 双叶高光 + 深度吸收 + 近岸泡沫），但贴地 T3 的 `terrainChunk.glsl` 只有 `tcBiome` 的海陆分色。本轮把水面分支移植进 T3 片元着色器 `editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl`：

- **不加任何新 uniform**（避免重建 USDA 材质通道）：观察方向用已有的 `eyeOffsetFromAnchorBody`（眼相对块锚）与 `fragPos`（片元相对块锚）直接算 `viewDir = normalize(eyeOffsetFromAnchorBody − fragPos)`，两者都在体坐标系。
- **水面常量**：`TC_WATER_ABSORPTION_M = 220.0`（深度吸收 e 折）、`TC_FOAM_DEPTH_M = 12.0`（近岸泡沫带）、深/浅海与海底三色。
- **波浪法线** `tcWaterRippleNormal`：复用已有细格坐标 `detailFineBase` + `detailFineFraction` 做有限差分（步长 0.6 格、强度 0.25），保证跨块接缝无缝（不引入绝对行星半径进 float32 运算）。
- **水面着色** `tcShadeWater`：Schlick 菲涅尔（`F₀ = 0.02`）+ Blinn-Phong 双叶高光（镜面指数 300 + 闪光指数 30）+ 深度吸收 + 近岸泡沫。
- **主函数分支**：`heightM < 0` 时走水面（`seabed` 与 `water` 按深度混色），否则走原陆地 `albedo × lightFactor`。

### 2.3 体积云（本轮已实施：模拟器版 + 真机 raymarch 纯函数）

按拍板：直接做真体积云（raymarch），模拟器降级、只真机验证（`gpu-dual-path.mdc` 两版）。落地为**两版共用一个领域层**：

- **领域层 `surface/CloudLayer.kt`**（纯函数，不 import SDK）：
  - `CloudPath`（`EMULATOR` / `DEVICE_GPU`）+ `resolvedPath(requested, shaderBound)`：着色器资源未绑定时退回模拟器版，日志写明退了什么。
  - `cloudBaseColor(hasAtmosphere, sunUp)`：云基色 = 白昼暖白 × `AtmosphereSky.dayFactor` 昼夜因子，夜里归 0 ⇒ 加法混合下"夜里看不见云"是物理结果；`hasAtmosphere=false`（无大气天体）恒黑。
  - `coverage2D(elevationRad, azimuthRad, seed)`：仰角包络（8°–22° 起满）× 阈值化 fBm（阈值 0.55），给模拟器版烘穹顶顶点色。
  - `GpuCloudMarch.march(...)`：真机版视线步进纯函数 —— 云带 `CLOUD_BASE_ALT_M=1500`–`CLOUD_TOP_ALT_M=8000` m、24 步、最大不透明度 1.0、单步消光上限 0.35；与模拟器版共用同一套噪声核与阈值，切版时云的形状不跳。
  - `GpuCloudShader`：占位，`isBound=false`（着色器资源还没从 Spatial Editor 导出），组合根因此停在 `EMULATOR`。
- **适配层 `surface/adapter/CloudDomeMesh.kt`**：`cloudDomeMeshModel(radiusM, seed)` 把 `coverage2D` 烘进整球顶点色（128 平行环 × 96 经线 = 12 513 顶点），配 `UnlitMaterial(BlendingMode.ADD)`。
- **实体 `PortholeSpace`**：`showCloudDome` / `hideCloudDome` / `buildCloudDome`（与 `showSkyDome` 同一条生命周期，网格只在换半径时重建，`dispose` 释放）。
- **组合根 `PortholeEditorHost.advanceTerrainBand`**：云穹顶与天空穹顶用**同一个 `enuToStage`** 旋转（地平线对齐），基色 = `cloudBaseColor`。默认 `ACTIVE_PATH = EMULATOR`，改模式只动组合根这一处。

**验证**（模拟器，`模拟器已验证`）：

| 判据 | 结果 |
| --- | --- |
| 洋红探针 | 穹顶临时改纯洋红后实拍：顶点覆盖 `min=0.0000 max=0.7518 均值=0.0228 非零=1742/12513`（seed `721619`） |
| 像素判据 | `cloud-tint px`（天空区 `R-G>8 且 B-G>8`）= 7666，云层确实渲染进天空窗缓冲 |
| 生产色回滚 | 探针撤下，恢复 `red=cloudColor.red / green=cloudColor.green / blue=cloudColor.blue` |
| JVM 单测 | `CloudLayerTest` 16 例（2D 覆盖度只在中高仰角出现且依赖种子、云基色随昼夜、真机视线步进只进云带且覆盖度封顶） |

**未做（明确留到后续）**：真机着色器资源导出（`GpuCloudShader.bundlePath` 仍为 `null`）；太阳盘（见 §2.3.1）。

### 2.3.1 太阳盘（阶段 2.2 已实施）

`AtmosphericSky`（T2 CPU 光栅路径）已有太阳盘（角半径 0.267° + Rayleigh/Mie 方向性散射），但 **T3 地面天空穹顶此前仍是「常量色 + 12° 渐变带」**，太阳盘没有接进 `SkyDome` / `PortholeSpace`。阶段 2.2 把太阳盘作为天空穹顶的**第二个加法层**落地（太阳方向一个 0.267° 的亮斑，随 `sunUp` 起落、随天体切换方向），与体积云穹顶同一条「ENU→Stage + 加法球/面片」骨架；原「朝阳侧亮斑交给 `showStarGlare`」的口径被实测推翻（巡航眩光用的是巡航天球系方向，贴地时对不上号），改为独立地面太阳盘。见 [2026-11-18-sun-visual-verification.md](2026-11-18-sun-visual-verification.md)。

### 2.4 太阳系其他天体（部分已实施）

`celestial/orbit/SolarSystemCatalog.kt` 已有 JPL 轨道根数、土星/天王星环（NASA 环表）、小行星带 + 柯伊伯带；`celestial/ring/` 有环粒子/光学纯函数。

逐颗验证进度：气巨（木星/土星）、冰巨（天王星/海王星）近距表面**已实施**，见 [2026-11-18-gas-and-ice-giants-verification.md](2026-11-18-gas-and-ice-giants-verification.md)；无大气（月球/水星）见 [2026-11-18-moon-airless-surface-verification.md](2026-11-18-moon-airless-surface-verification.md)；星环（土星/天王星）**已实施**，见 [2026-11-18-planetary-rings-verification.md](2026-11-18-planetary-rings-verification.md)；小行星带（主带 2.1–3.3 AU 天球投影淡带）**已实施**，见 [2026-11-18-asteroid-belt-sky-projection.md](2026-11-18-asteroid-belt-sky-projection.md)。**待做**：薄大气（火星）近距表面。

### 2.5 黑洞测试行星系（已实施）

新增 authored 测试床 `BlackHoleTestSystem`（仿 `SolarSystem`）：中心黑洞（10 M☉ 母星 → 3 M☉ 残骸）+ 绕转的中子星（0.5 AU）与白矮星（2.0 AU）。绕转体用新类型 `CompanionBody`（致密残骸：公里级半径、有效温度、光度、自发光、不可着陆），不塞进 `Planet`/`Moon`；白矮星新增 `SystemCenterKind.WHITE_DWARF`。直达入口是调试指令 `bh`（`debug_near` 方案：只由 debug 跳转，不进星图 / 不污染真实导航）。详细见 [2026-11-18-black-hole-test-system.md](2026-11-18-black-hole-test-system.md)。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/glossary.md` | §13 新增「白矮星」；§7 新增「体积云」 |
| `docs/changes/README.md` | 追加本报告一行索引 |
| 后续 | 水面/体积云/黑洞的详细实施计划另立 `docs/design/` 文档（本轮先记需求与决策，不在本报告展开） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `land` 默认落点 = 地球 | 模拟器实拍：`到主星=0.99996AU`、`天体=15`、`T3-DIAG …半径=6371000m`、`地形高=-3686m`（深海落点）；`行星=地球` | 模拟器已验证 |
| T3 水面着色器打进 bundle | 清 `.CacheData/MaterialCache` + `.CacheData/BundleCache` 后 `spatial_pack_task` 重打包，`editor-asset.bundle` 613 870 B（> 550 000 B 阈值，未静默跳过） | 模拟器已验证（编译产物存在） |
| T3 水面渲染画面 | `land 9` + `sun phase 45` 实拍：色相图呈**蓝色水面 + 棕色陆地 + 海岸线边界**，水面有太阳高光 | 模拟器已验证 |
| JVM 全量单测 | `:app:testDebugUnitTest --rerun-tasks` 通过（含 GLSL 正则对齐 `AtmosphereSkyTest` / `TerrainChunkDetailFrameTest` / `PlanetSurfaceShaderParityTest` + 新增 `CloudLayerTest` 16 例） | 模拟器已验证（JVM） |
| 体积云穹顶出图 | 洋红探针实拍 `覆盖非零=1742/12513`，像素判据 `cloud-tint px=7666`（见 §2.3 验证表） | 模拟器已验证 |
| 索引 `--check` | ✅ 通过（`files.md` 补 3 行、`modules.md` 第 2 节补「体积云穹顶」一行，`build_index.py --check` 退出码 0） | 模拟器已验证（索引） |
| 阶段 3 黑洞测试行星系 JVM 单测 | `BlackHoleTestSystemTest`（8 例）+ 白矮星物理 / 表面 / `bh` 解析共 4 例，全量 `:app:testDebugUnitTest` 通过 | 模拟器已验证（JVM） |
| 十类天体逐颗取证（太空 + 地表，2026-11-18） | `:app:installDebug` 成功装机后按 `emulator-screenshot` 技能连拍取证：太阳（`nearstar`）/ 地球 / 月球 / 木星 / 土星 / 天王星 / 海王星 / 谷神星 / 小行星带 / 黑洞测试系各一张太空视角，地球 / 月球 / 谷神星 / 四颗巨行星各一张地表视角；舷窗成像区（实测 x 321–2063 / y 618–1709）RGB 均值逐类可分（木星土星暖棕 87–99 / 天王星青蓝 72,107,118 / 海王星深蓝 23,52,70 / 月球暗 40,67,79 / 太阳 80% 过曝）。交付物 `.tmp-shots/2026-11-18-tour/`（原图 + 舷窗裁切 + 两张联系表） | 模拟器已验证（像素统计，不含帧率 / 观感） |
| 星环画面 | 未拍到：`planet 60` 时行星圆面溢出舷窗（±7.5°×±5.0°），环落在窗框外；取景需偏心，见 [rings 报告](2026-11-18-planetary-rings-verification.md) §5 | 未验证 |

## 5. 未决问题 / 分阶段计划

执行顺序（用户指定）：**阶段 1 模拟地球 → 阶段 2 太阳系其他天体 → 阶段 3 外部黑洞行星系**。

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| 1.1 | `land` 默认落点改地球 | ✅ 本轮已实施 |
| 1.2 | 贴地水面（T2 `psShadeWater` → T3 `terrainChunk.glsl`） | ✅ 本轮已实施并模拟器验证 |
| 1.3 | 体积云（raymarch，真机版 + 模拟器降级）+ 太阳盘 | 🔶 体积云 ✅ 已实施（模拟器版 + 真机 raymarch 纯函数 + 16 例单测）；太阳盘 ✅ 已实施并归入阶段 2.2（§2.3.1，独立地面太阳盘，实测依据推翻了「交给 `showStarGlare`」的旧口径） |
| 2.1 | 无大气岩质天体（月球）贴地验证：硬晨昏线、无大气星空直下地平线、无云/无大气穹顶 | ✅ 已实施（`moon` 摆位补偿 + 姿态水平化 + 地面天空朝向接线）；见 [2026-11-18-moon-airless-surface-verification.md](2026-11-18-moon-airless-surface-verification.md) |
| 2.2 | 太阳盘 / 日冕 / 日珥视觉测试（太阳盘尺寸 1 AU ≈ 0.53°、日冕光晕、日珥） | ✅ 已实施（`nearstar` 3D 光球/日冕/日珥验证 + 地面太阳盘）；见 [2026-11-18-sun-visual-verification.md](2026-11-18-sun-visual-verification.md) |
| 2.3 | 气巨（木星/土星）/ 冰巨（天王星/海王星）大气甲板、条带着色 | ✅ 已实施（冰巨独立 `ICE_GIANT` 青蓝色板 + 云顶拦落，气巨保留暖棕条带）；见 [2026-11-18-gas-and-ice-giants-verification.md](2026-11-18-gas-and-ice-giants-verification.md) |
| 2.4 | 星环 / 小行星带接渲染 | ✅ 已实施（星环：土星/天王星，见 [2026-11-18-planetary-rings-verification.md](2026-11-18-planetary-rings-verification.md)；小行星带：主带天球投影淡带，见 [2026-11-18-asteroid-belt-sky-projection.md](2026-11-18-asteroid-belt-sky-projection.md)） |
| 3 | authored 黑洞行星系（黑洞 + 中子星 + 白矮星绕转） | ✅ 已实施（`CompanionBody` + `WHITE_DWARF` + `bh` 直达）；见 [2026-11-18-black-hole-test-system.md](2026-11-18-black-hole-test-system.md) |

未决问题：

- 体积云的「真机 raymarch」需要先核实平台着色器图通道能不能跑体积步进（无 `sampler3D`，见 `docs/changes/2026-11-16-gpu-surface-rendering-direction.md` 的边界），这一步放到阶段 1.3 开工前做探针。
- ~~「太阳系附近摆黑洞测试系统」的**附近**是导航可达距离还是调试直达距离，阶段 3 开工前与用户对齐。~~ **已定**：用户选 `debug_near`（调试直达 + 摆近太阳系）。「摆近太阳系」的位置坐标本轮未落到数据（见 [2026-11-18-black-hole-test-system.md](2026-11-18-black-hole-test-system.md) §5）。
- **贴地水面没有独立水面网格**：水面是「海底几何 + 蓝色着色」的着色技巧，不是真 3D 水面。`land` 落到深海时把船摆在 `半径 + 地形高 + 离地`（海底 + 9 m），即船在**海平面以下**；视觉上仍能看到蓝色水面与海岸线，但「船浮在水面」的观感不在本轮范围（要做真水面需另立水面网格 + 高度 0 的平面，走 USDA 材质通道重建回合）。
