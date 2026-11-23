# 修改报告：有大气行星的体积云（同时收掉 BUG-0156 根因 B）

- 日期：2026-11-21
- 触发：用户 2026-11-21 排期「开始『有大气行星的体积云（同时收掉 BUG-0156 根因 B 的 T1 代理网格面片）』」
- 影响面：需求 · 设计 · 代码（`surface` 包的 `CloudField` / `CloudLayer` / `SphereProxy` / `TerrainSurfacePainter`；`editor-asset` 的两份 `planetSurface*.glsl`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 云 = **四条无限薄球壳叠加**（`R+2/6/9/13 km`），每条一个 alpha 上限后按视线-球求交混色 | 云 = **沿视线积分的体积密度**：2–13 km 的连续云带，四层高斯剖面取最大值 | 用户「没有体积云」；四层薄壳在掠射角只能给出四张平行的糊边 |
| 2 | 设计 | 自阴影不存在（每条壳只有常数 alpha） | **朝太阳 1.2 km 一步的 Beer–Lambert 自阴影**，云顶亮、云底暗 | 薄壳模型无法表达"云底灰" |
| 3 | 设计 | 夜侧只有地表被压暗，**云照样是白的** | 云按 `AtmosphereSky.dayFactor`（太阳仰角 `sin −0.18 → 0.10`）消光：夜侧只剩遮挡 | 天空已经全黑的夜里，白云是穿帮 |
| 4 | 设计（BUG-0156 根因 B） | T1 球面代理 / 贴地云穹顶的顶点色取**单点**云密度 | 取**顶点角足迹内的面积平均**（中心 + 4 个正交方位，半径 = 半个顶点间距） | 顶点间距 2–4°，包络带一格约 4.3° ⇒ 单点采样等于把云系当噪声采，云变成三角形花斑 |
| 5 | 设计 | CPU 光栅档 5 步、**1 步自阴影** | 5 步、**0 步自阴影** | `SurfaceViewPreviewTest` 实测：1 步自阴影让 CPU 光栅成本到标量核的 12.2 倍（上限 12），0 步 9.4 倍；CPU 档只在"窗面足迹小于 GPU 门槛"时接管，云远到看不出差别 |
| 6 | 需求 | 云只要求"有云 / 云量对" | 云要求"有体积、边缘无直线段" | BUG-0156 的用户原话「云是规则的多边形」 |

## 2. 每条变更的展开

### 2.1 四条薄壳 → 体积积分

- **原来的设计**：`docs/design/landing-and-terrain.md` 云层那一行（2026-11-18 版）
  「四条同心球壳（`R+2/6/9/13 km`，alpha ≤ 0.42/0.92/0.62/0.34）+ 五档频带；逐像素射线-球求交，
  视差来自壳与地表的眼睛高度差」。`GpuCloudMarch.march` 与 `psApplyCloudDecks` 各写一遍这个叠壳。
- **新的设计**：
  - **垂直剖面** `verticalProfile(h)`：四层高斯（中心 2 / 6 / 9 / 13 km，半宽 1.2 km，峰值 0.42/0.92/0.62/0.34）
    取**最大值**（不是求和：求和会让两层之间的空隙也被填满），云带上下沿各 0.6 km 软起落。
  - **形状场** `volumeDensity`：沿命中点方向按 `(R+h)/R` 放大后采样既有的五档频带 × 跨格噪声阈值
    （`threshold = clamp(1 − cloudCoverage, 0, 0.98)`），不新开一套噪声 —— 换带时云系位置不变。
  - **区间** `slabSpan`：解析求视线与云带上/下球壳的交点，按"眼在带下 / 带内 / 带上"分三支；
    **撞到行星本体就截断**（贴地向下看时，底壳远交点在对跖点上空 ≈ 2R 之外，不截断会把那一带的云画到脚下）。
  - **步进**：全量 16 步 / 自阴影 3 步（`planetSurface.glsl`），模拟器 Lite 8 步 / 2 步
    （`planetSurfaceLite.glsl`），CPU 光栅 5 步 / 0 步。单步 alpha `1 − exp(−ρ × 步长 / 2000)`
    上限 0.35，透过率 < 0.01 提前结束。
  - **着色**：`litCloudColor = mix(白, haze × 1.5 + 0.25, 0.35)`（沿用球壳版，换带不变色）；
    亮度 = `(0.30 + 0.70 × 太阳透过率) × mix(0.45, 1.0, 朝向) × 昼夜因子`。
- **为什么改**：用户看录像的原话是「没有体积云」。薄壳模型在掠射角只能给出四张平行的糊边，
  且在带内视角下没有"云在头顶"的遮挡感；体积积分把同一份密度场变成有厚度的介质，
  顺带给出自阴影与夜侧消光。
- **影响**：`CloudField`（新增 6 个常量 + 2 个纯函数）、`CloudLayer.GpuCloudMarch`（`march` → `compositeVolumeInto`
  + `Scratch` 零分配容器）、三份着色器、`TerrainSurfacePainter`（CPU 光栅改调体积版）、
  `CloudFieldParityTest` / `CloudLayerTest` / 新增 `CloudFieldVolumeTest`。
- **没覆盖的**：没有做体素 / `sampler3D`（平台没有，KB 06 §4.0.2），密度场仍是解析的；
  气巨的云带仍走 `psGas`，不接这条体积路径。

### 2.2 自阴影（云顶亮、云底暗）

- **原来**：没有。四条壳各自一个常数 alpha。
- **现在**：从采样点朝太阳走 `LIGHT_STEP_M = 1200 m` 一步，累加光学厚度后 `exp(−tau)` 当透过率；
  亮度里 `0.30 + 0.70 × 透过率`。三步正好覆盖主积云层的量级（3.6 km）。
- **为什么**：体积云最容易缺的就是"云团的上表面亮、下表面灰"，只靠 `朝向`（法线点太阳）
  表达不出同一朵云内部的自遮挡。
- **影响 / 没覆盖**：CPU 光栅档为 0 步（见 §2.4），所以那一档没有自阴影。

### 2.3 昼夜消光

- **原来**：夜侧地表被压暗，但 `GpuCloudMarch.march` 与着色器都把云按满亮混进去。
- **现在**：`day = dayFactor(sunElevation)`，`sunElevation = dot(surfaceDir, sunDir)` 取**地表命中点**的当地仰角，
  与云穹顶 / 天空用同一条 `AtmosphereSky` 曲线（`SUN_UP_LOW = −0.18`、`SUN_UP_FULL = 0.10`）。
  第三份实现（GLSL）用同两个常量的 `smoothstep`。
- **为什么**：`docs/knowledge-base` 里天空的晨昏线是已经做对的部分，云不跟就会在夜侧单独发亮。
- **影响**：`CloudLayerTest` 新增夜侧用例；`CloudFieldParityTest` 锁 `PS_CLOUD_DAY_LOW/FULL` 与 Kotlin 同值。
- **没覆盖的**：`hasAtmosphere` 在 Kotlin 侧恒传 `true`（云量 > 0 的天体必有大气的约定）；
  真要做成参数得让 `TerrainSurfacePainter` 多传一个布尔，本轮没加。

### 2.4 CPU 光栅档不再算自阴影

- **原来**：`LIGHT_STEPS_CPU = 1`。
- **现在**：`LIGHT_STEPS_CPU = 0`，并在常量注释里写明依据。
- **为什么**：`SurfaceViewPreviewTest.单帧光栅化成本在可接受量级` 在 144×108 上实测
  **12.2 倍标量核**（上限 12）→ 0 步后 **9.4 倍**。CPU 光栅只在"窗面足迹小于 GPU 门槛"
  （模拟器 < 1 m/texel、真机 < 64 m/texel）时接管，即玩家贴着地表时，云在几十公里外、
  只占几条扫描线，云底变暗的差异看不见；GPU 两档（2 步 / 3 步）仍有完整自阴影。
- **影响**：`GpuCloudMarch.LIGHT_STEPS_CPU` 一处 + 注释；`CloudFieldVolumeTest` 的三档不透明度对账用
  `LIGHT_STEPS_CPU`，但 alpha 不依赖光照，判据不变。
- **没覆盖的**：真机 CPU 档的实际帧率未测。

### 2.5 BUG-0156 根因 B：顶点色取面积平均

- **原来的设计**：`SphereProxy.vertexColorAt` 取 `envelopeDensity(顶点方向)` 单点值。
  BUG-0156 §4.2 曾把修法写成"改片元阶段求值，与 ADR-0024 §6 P0′ 同法"。
- **新的设计**：改 `Sampler.proxyDensity(dir, footprintRad, coverage)` —— 以顶点为心、取**角足迹的一半**
  为半径的切平面圆盘上 5 个点（中心 + 东 + 北 + 西 + 南）的包络密度平均。
  切向基的判据是「与参考轴平行才换轴」（`|dir·Y| > 0.97` 用 +X），不是"离赤道多近"。
- **为什么不是片元求值**：T1 代理只在半角 < 12° 时画，那时云在屏上只占几十像素，
  逐片元行进是纯浪费；面积平均把高频衰减到"三角形插值能表达"的尺度，边缘变成柔和渐变。
  这也是 `TerrainHeightField.continentHeightM` 早就在用的同一条带限做法。
  片元级体积云在 T2/T3（半角 > 12°）走的就是本轮 §2.1 的体积积分。
- **为什么不能"降低频率"**：把包络带从 22 降到 7 也能让云变平滑，但那会**换掉云系的位置**，
  T1 → T2 交接时云整体挪一次（BUG-0134 之后一直在防这类突变）。面积平均只衰减高频、不动低频骨架。
- **影响**：`SphereProxy`（`cloudFootprintRad = edgeAngleRad(subdivision)`）、`CloudLayer.coverage2D`（贴地云穹顶同一条）、
  `CloudField.Sampler.proxyDensity`、`CloudFieldParityTest` 里"穹顶天顶方向就是站点法线"一例。
- **没覆盖的**：面积平均只在**顶点**这一层；T1 代理的三角形内部的插值仍然是线性插值。
  半角 12° 处一个三角形约几像素，看不出来。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | 云层那一行改成体积积分口径（剖面 / 步进 / 自阴影 / 昼夜因子 / 四条路径的唯一权威） |
| [`docs/bugs/BUG-0156`](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) | 状态 → 已修（根因 A + 根因 B）；§4.2 改写成本轮实际做法；§5 补验证；§8 补复现历史第 3 行 |
| [`docs/bugs/README.md`](../bugs/README.md) | BUG-0156 那一行的状态 / 判据 / 最近验证 |
| [`docs/changes/README.md`](../changes/README.md) | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | 286 类 / **2801 例** 0 失败 | JVM |
| `CloudFieldVolumeTest`（新） | 剖面边界 = 0、跨层连续、体积密度只在云带内有值、三档步数的不透明度差 < 0.12、代理面积平均把顶点插值偏差 p99 从 **0.49 压到 0.10**（判据 < 0.20 且 < 旧值一半） | JVM |
| `CloudFieldParityTest` | 体积云的 11 个常量与两份 GLSL 逐项同值；步数 16/3 与 8/2 同值 | JVM |
| `SurfaceViewAllocationTest` | `Scratch` 复用后逐纹素零分配 | JVM |
| `SurfaceViewPreviewTest.单帧光栅化成本在可接受量级` | 9.4 倍（上限 12） | JVM |
| `spatialbundle pack` → `editor-asset.bundle` | **816 364 B**（BUG-0124 的判据是"缺材质会跌到 4xx KB 级"；本机近几版已因 DEM 参数涨到 8xx KB，无 `NO_ENTRY`） | 模拟器已验证 |
| 装机 + `debug 11/12` 窗内出图 | `debug 12`（云密度）与 `debug 0` 逐像素平均差 **23.19 / 最大 247 / 33.05% 像素差 > 8**；`debug 11`（云 alpha）窗口内有亮区 | 模拟器已验证 |
| 云边缘的**人眼**判据（无 > 20 px 直线段、同一团云两帧间渐变） | **未做** —— 需要人工看 `land 3000` 连拍 | **未验证** |
| 真机 | **未跑** | **未验证** |

## 5. 未决问题

1. **观感基准**：本轮只对齐了统计量（遮罩均值 0.721 / 晴空 17.3%）与成本，云的"蓬松程度"要人眼看一次
   再决定 `EXTINCTION_PER_M`（越厚越实）与 `PUFF_NOISE_HIGH` 要不要动。
2. **CPU 档无自阴影**：如果真机 CPU 档（足迹 < 64 m）实际看得见云底，需要把 `LIGHT_STEPS_CPU` 调回 1
   并把光栅预算上限抬到 13 —— 这是一次权衡，等真机数据。
3. **气巨云带**：`psGas` 还没接这套体积密度。按需求它归"特殊天体降落机制"那一阶段。
