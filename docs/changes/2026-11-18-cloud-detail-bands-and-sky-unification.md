# 修改报告：云层改成"分包络 + 五档频带 + 抖动圆团"，四条渲染路径共用一个云场

- 日期：2026-11-18
- 触发：用户需求「有大气行星的体积云，在远处观察时可以是同心球面上的平面粒子点云，但是随着靠近粒子点云需要逐渐细致化，即将进入大气时，以平面粒子点云为基础生成体积云」；用户在结构化选择里选定 **A 路（片元内多层壳 + 点格子量化）** 与 **范围含贴地天空统一**
- 影响面：设计（云的细节分级与统一口径）· 代码（`schema/surface` 新增云场、两份 `planetSurface*.glsl`、T1/T2/T3 三条已落地路径的接线、`tablet` 组合根缓存键）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 云层 = **两张固定球壳**（6 km / 13 km），频率写死 8.5 / 20，只有"厚薄"两级 | 云层 = **四条同心球壳**（2 / 6 / 9 / 13 km，alpha 0.42 / 0.92 / 0.62 / 0.34），补层（2 km / 9 km）按"与最近主层的视差有几个像素"淡入 | 用户要"靠近后云更细致 + 有层次"；两层壳没有"低层雾 / 高层卷云"的层次 |
| 2 | 设计 | 云细节只有两档频率，远近变化靠密度阈值 | **五档频带**（8.5 / 85 / 850 / 8500 / 85000），每档按 `cellPx = R / (scale × footprintM)` 淡入（1.5 px 起、4 px 满） | 与地形 15 频带同一种做法：固定世界尺度 + 按像素淡入，靠近只是让更细的一档浮现 |
| 3 | 设计 | 细档仍是连续 fBm，远看是"糊一片白" | 细档每格画成**偏移 + 变径的圆团**（`PUFF_CENTER_JITTER 0.18`、半径 0.34–0.62 格、边缘软度 0.30）；`cellPx` 24→56 px 之间颗粒量化平滑退场。**2026-11-19 改**：半径 → 0.60–0.95、删除侵蚀下限，见 [`2026-11-19-cloud-puff-radius-and-envelope-frequency.md`](2026-11-19-cloud-puff-radius-and-envelope-frequency.md) | 「远处是平面粒子点云、靠近细化、进大气成体积云」需要一条连续曲线；点云 = 每格一个圆团，体积云 = 圆团退场成连续壳 |
| 4 | 修正 | 云的噪声/阈值在四条路径各写一套（T1 顶点色一套、T2 CPU 一套、GLSL 两版各一套、贴地穹顶 2D 仰角方位又一套） | 新增 `app/src/main/java/com/spacetraveler/surface/CloudField.kt` 作为**唯一权威**：壳表、频带、阈值、种子派生、采样器全在这里；GLSL 侧 `psCloud*` 逐条镜像，`CloudFieldParityTest` 锁常量 | 换带时云图案整体换一次（用户在落地视频里看到"突变"的直接来源之一） |
| 5 | 接线 | T1 球面代理顶点色**不含云**；T2 CPU 光栅**不含云**；只有 T2 GPU 窗面画云 | T1 顶点色叠**包络带**云（`T1_CLOUD_ALPHA 0.72`）；T2 CPU 光栅走 `Sampler.compositeInto`（含云影 + 四层壳 + 频带）；T2 GPU 维持 | 否则"云"只在某一段视距存在，换带必然跳 |
| 6 | 接线 | T3 贴地天空云穹顶用**自己的 2D 仰角/方位 fBm**，云量写死（阈值 0.55） | 穹顶改读同一个云场（包络带），云量取 `PlanetAppearance.cloudCoverage`（火星 0.07 ⇒ 稀薄尘云），并把顶点方向从**当地 ENU** 换基到**天体坐标系**（天顶 = 站点法线） | 不统一的话，穿进大气那一刻天上整体换一次云；火星还会出现"地面上空 45% 满云" |
| 7 | 缓存 | 云穹顶模型按**天体种子**缓存 | 按 **(种子, 云量, 落点格)** 缓存；落点格 = 锚点方向量化到约 1.8°（火星 ~106 km） | 换基要用落点 ENU：按精确锚点做键会每移动一点就重建 12k 顶点网格（~97 ms/次） |

## 2. 每条变更的展开

### 2.1 四条壳 + 补层视差门槛

- **原来的设计**：`planetSurface.glsl` 的 `psApplyCloudDecks` 对 6 km / 13 km 两张壳各做一次球求交。
  远处（足迹大）时两层的视差不到 1 像素，看起来就是一层。
- **新的设计**：壳表 `SHELL_ALTITUDES_M = {2000, 6000, 9000, 13000}`，主层是下标 1 / 3（6 km / 13 km，恒为权重 1），
  补层是下标 0 / 2（2 km 层云、9 km 高积云），权重
  `smoothstep(2 px, 6 px, |最近主层高度差| / footprintM)` —— 极高空 / 极大足迹时补层退到 0，
  免得四层叠成一层还白付两次求交。
- **为什么改**：用户要"层次感"。层次来自**视差**：只有壳与壳、壳与地面之间存在角度差时才有"上下两层"。
  四层在 T2 中的视差分别是 15 / 11 px（985 km 视距、260 m 足迹），刚好越过 6 px 门槛。
- **影响**：`planetSurface.glsl` / `planetSurfaceLite.glsl` / `CloudField.kt` 三处必须同表；
  两个 GLSL 的壳表是 `if (shell == n) return …` 形式（GLSL 无 const 数组字面量），
  由 `CloudFieldParityTest` 逐条解析比对。
- **没覆盖的**：2 km 层云与地表雾（`AtmosphericSky`）在贴地时会有叠加，本轮没有做互斥。

### 2.2 五档频带：一条"越近越细"的连续曲线

- **原来的设计**：两档频率 + 密度阈值，远近只改"多白"。
- **新的设计**：
  - `cellPx = R / (bandScale × footprintM)`（格子的屏幕像素宽度；与壳高度无关，因为壳半径与像素足迹同比放大）。
  - 出现权重 `presenceWeight = smoothstep(1.5, 4.0, cellPx)`；颗粒权重 `particleWeight = presenceWeight × (1 − smoothstep(24, 56, cellPx))`。
  - 频带 `{8.5, 85, 850, 8500, 85000}`；8.5 是包络（云系落在哪），85 撕出云块缝隙，850 及以下画颗粒。
- **为什么改**：用户原话「随着靠近粒子点云需要逐渐细致化」。这条曲线是它的数学表述：
  同一档在接近过程中从 0 涨到 1，没有换档跳变；再远一档根本不出场。
- **影响**：T2 每像素最多多算 3 次 `puffMask`（真机 4 阶 fBm / 模拟器 2 阶）；T1 与 T3 只用包络带（顶点间距 1–4° / 2.8°，画不出 0.67° 的云块，硬叠只会摩尔纹）。
- **没覆盖的**：频带没有跟 `PlanetAppearance.cloudScale`（火星 3.4、地球 2.35），要统一必须再加一个材质端口；
  本轮为控制"端口一多材质可能静默丢"的风险没做（见 §5）。

### 2.3 抖动圆团：点云与体积云之间的同一条曲线

- **原来的设计**：细档的 fBm 直接乘进云密度 ⇒ 近看是"糊"的连续噪声，远看是一块白斑。
- **新的设计**：细档按格子取 `puffMask`：
  - 格内中心偏移 = `(hash3(cell + 盐) − 0.5) × 2 × 0.18`（三个轴各自的盐）；
  - 半径 = `lerp(0.60, 0.95, hash3)`；**2026-11-19 改**（原为 0.34–0.62）：半径过小时遮罩均值只有 0.19，
    覆盖被连乘掉（BUG-0135）；中途试过的"侵蚀下限 0.55"又把细节压平成整片阴天（BUG-0136）⇒
    改为直接放大占空比，见 [`2026-11-19-cloud-puff-radius-and-envelope-frequency.md`](2026-11-19-cloud-puff-radius-and-envelope-frequency.md)；
  - 到偏移中心的距离 `< 半径 − 边缘软度` 时满覆盖，`半径` 之外 0。
  - 颗粒权重在 24–56 px 之间退场 ⇒ 同一档在"一格 30 px"时是点云，在"一格 60 px"时并成连续云体。
- **为什么改**：这就是用户要的"平面粒子点云 → 体积云"的**同一个生成器**：不换网格、不换材质，只换权重。
  规则格子会留下网格感，所以必加偏移与变径。
- **影响**：GLSL 与 CPU 的 `ValueNoise3` 必须逐位一致（`cellHash` 是露出给 puff 用的原始散列）。
  CPU 侧 `CloudField.Sampler.shellDensity` 与 GLSL `psCloudShellDensity` 一一对应。
- **没覆盖的**：圆团是**屏幕空间**判据下的世界尺度圆，未做真机上的抗锯齿复核。

### 2.4 一个云场，四条路径

- **原来的设计**：四条路径四套噪声（T1 `cloudScale` 一档、T2 CPU 一套、GLSL 两版各一套、贴地穹顶 2D 仰角方位）。
- **新的设计**：`CloudField` 提供
  - 常量表：壳高度 / 不透明度 / 背光亮度 / 频带 / 阈值 / 鼓包几何；
  - 派生：`cloudSeed(bodySeed) = bodySeed xor (0x51ED270B << 32 | 0x9E3779B9)`，`shellSeed(seed, i)`；
  - 纯函数：`cellPixels` / `presenceWeight` / `particleWeight` / `shellAltitudeWeight` / `clearThreshold`；
  - `Sampler`：持有四个 `ValueNoise3`，零分配地给出 `shellDensity` / `deckDensity` / `envelopeDensity` / `compositeInto`。
  四条路径只负责把自己的输入（方向、半径、足迹、云量、眼位）喂进来。
- **为什么改**：`modular_decoupling` 的单一所有者原则；也是本轮"不出现两套图案"的唯一办法。
- **影响**：`SphereProxy.vertexColorAt` 新增可选 `cloudSampler`（`build` 传、单测可不传）；
  `CloudLayer.coverage2D` 改为读 `CloudField` 的包络带并支持 ENU 换基。
- **没覆盖的**：`GpuCloudMarch`（真机 raymarch 版）仍用自己的一套 3D 阈值，因为它的着色器资源还没绑；
  让它与 `CloudField` 对齐等真机路径真正启用时再做（`gpu-dual-path.mdc` 的两版纪律）。

### 2.5 T1 / T2 CPU / T3 三条路径接线

- **T1 球面代理**：`vertexColorAt` 先算地表色，再按 `envelopeDensity` 把云色（白往 `daySky × 1.5 + 0.25` 拉 0.35）
  叠上去，最大混入 0.72。T1 只有顶点色（顶点间距 1–4°），只能用包络带。
- **T2 CPU 光栅**：`TerrainSurfacePainter` 在 `SurfaceColorizer.shadeInto` 之后调 `Sampler.compositeInto`，
  云量取 `appearance.cloudCoverage`，足迹取 `sample.texelGroundM`。
- **T3 贴地天空**：`CloudDomeMesh` 逐顶点调 `CloudLayer.coverage2D(sampler, 仰角, 方位, 云量, frame)`；
  `PortholeEditorHost.ensureCloudDomeModel` 传种子 / 云量 / 落点系，缓存键加落点格。
- **为什么改**：用户在范围选择里选了"含贴地天空统一"；云只在某一段视距存在才是"突变"的根源。
- **影响**：`TerrainSurfacePainter.kt`、`SphereProxy.kt`、`CloudLayer.kt`、`CloudDomeMesh.kt`、`PortholeEditorHost.kt`。
- **没覆盖的**：气巨 / 冰巨不叠云（条带本身就是云顶），本轮没动 `GasGiantSurfacePainter`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | T2 观感表的"云层"一行改成四壳 + 五频带 + 抖动圆团，并写明 `CloudField` 是唯一权威 |
| [`docs/design/universe-visuals.md`](../design/universe-visuals.md) | 平台能力表"体积云"一行：两壳 → 四壳 + 五频带，贴地抬头看云已补，完成度 60% → 75% |
| [`docs/changes/README.md`](README.md) | 本报告加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | BUILD SUCCESSFUL | `JVM 已验证` |
| `:app:testDebugUnitTest` | 2 546 例全绿（含新增 `CloudFieldParityTest` 10 例） | `JVM 已验证` |
| `CloudFieldParityTest` | 两份 GLSL 的壳高度 / 不透明度 / 亮度 / 细带频率 / 13 个阈值与 `CloudField` 逐条相等；穹顶天顶方向 = 站点法线 | `JVM 已验证` |
| `spatialbundle pack`（`editor-asset`） | 退出码 0，bundle 重新生成 | `JVM 已验证` |
| 模拟器 `land 9 3`（火星） | `T3-SKY: 地面天空云穹顶模型已建 … 云量=0.07 落点格=…`、`建件=97ms`；地形 36 块在画、`上传失败=0`；`sun phase 45` 前后窗区 20% 像素变化（天空随日照亮起） | `模拟器已验证` |
| 截图与 A/B | `.tmp-shots/cloud-land9.png`（夜面）/ `cloud-land9-day.png`（日面斜射），窗区 A/B 20.1% 像素变化；星下点 / 太空中不同半角的取证图另存 `cloud-a15.png` / `cloud-c15.png` / `cloud-e15.png` | `模拟器已验证（截图）` |
| 云颗粒"点云 → 体积云"的人眼判据 | **未做**：本轮无法把模拟器的固定眼位对准舷窗取到"云占满窗"的一帧，需要开发人员按下面的复测清单看一眼 | `未验证` |
| 真机 | 未跑 | `未验证` |

### 复测清单（每次动云常量后跑）

1. `.\gradlew.bat :app:testDebugUnitTest` 全绿（`CloudFieldParityTest` 会拦住"只改一侧"）。
2. `.\gradlew.bat :editor-asset:packageDebugAssets` 重新打包，否则模拟器还在用旧 GLSL。
3. 冷启 → `adb shell input tap 1214 544` 进场景 → `panel hide` / `tablet hide` / `hud hide`。
4. `planet 20 2`（地球，云量高）→ 截图：远看应是**稀疏白团**而不是一片白膜。
5. `planet 70 2` → 截图：云的边缘应能看出**小圆团**（点云），且与上一张相比云系位置不变。
6. `land 9 2` + `sun phase 45` → 截图：抬头应看到与 T2 同形状的云。
7. 火星 `land 9 3` + `sun phase 45`：云量 0.07，应只见稀薄尘云；对照 `cloud-land9-day.png`。

## 5. 未决问题

1. **频带没跟 `cloudScale`**：`BAND_SCALES` 是全局常量，`PlanetAppearance.cloudScale` 只影响 T1 之外的老路径。
   统一需要再加材质端口（`Default_34`），与上一轮"端口一多可能静默丢"的风险同源，
   建议与下一次材质端口改造一并做。
2. **`GpuCloudMarch`（真机 raymarch）与 `CloudField` 不是同一套阈值**：它仍是 2D fBm + 固定 0.55。
   真机着色器绑上之前不改（`gpu-dual-path.mdc`），但绑上时必须先对齐，否则切版会换云。
3. **性能没实测**：T2 每像素最多 3 次 `puffMask`（真机 4 阶 fBm）可能把帧预算吃掉；
   模拟器没有真机帧率，按 `research-before-decide.mdc` 不能拿模拟器数字填预算。
4. **贴地穹顶与 T2 壳的图案只保证"同一云场 + 同一朝向"**，不保证像素级一致：
   穹顶是 12.5k 顶点的包络带，T2 是逐像素的壳求交。换带那一瞬仍有细节差，
   只能靠"低频骨架相同"保证不跳形状。
