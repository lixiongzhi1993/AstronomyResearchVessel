# 修改报告：云带高度接逐天体剖面 + T3 云团仰角放开 + 天空光学修正（W7 的 Kotlin 一半）

- 日期：2026-11-27
- 触发：用户反馈「云层高度看起来似乎太矮」+ 要求「调研确认当前项目的有大气天体的大气层高度参数是如何生成的」；
  决策弹窗（A 物理高度 / B 角分布 / 批次）中用户选定 **A+B 一起** 与 **W7**。
- 影响面：需求（云高度口径）· 设计（`landing-and-terrain` §8.5、`petalwake…` W7）·
  代码（`surface` / `surface.adapter` / `planet` / `tablet.surface`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（P1 模拟） | 云带高度是全局地球常数 2 / 6 / 9 / 13 km；`AtmosphereProfile` 的逐天体云壳只被 `describe()` 读 | 新增 `CloudDeck`：由 `AtmosphereProfile.cloudShellBaseM/TopM` 换算出四层云壳 + 随厚度缩放的剖面长度量；Kotlin 的三条渲染路径（T1 / T2 CPU / T3）全部改读它 | 用户反馈 + 2026-11-27 调研（`landing-and-terrain.md` §8.5） |
| 2 | 设计（P2 画面） | T3 云团候选仰角上限 **42°**（中位 10°、42° 以上零粒子） | 上限 **80°**（中位约 17°，天顶有云）；偏地平线的 `u^2.4` 权重不变 | 同上：「太矮」的第二来源是角分布 |
| 3 | 需求（P2） | 天空完全不知道云有多厚（云与天空两个独立球） | 新增 `SkyOptics.overcastOf / applyOvercast`：按天体云量把地平线色**压暗 + 去饱和**，经 `groundSkyLook` 同时作用于 T3 穹顶基色、地表雾色、地表环境光 | 调研报告 W7「云感知」 |
| 4 | 设计（P2） | 天空没有臭氧、只有单次散射 | `AtmosphereProfile.tauOzoneRgb`（Chappuis 带，R>G>B，按 1/g 缩放）+ `SkyOptics.ozoneTransmittanceOf`、`multipleScatterGain`，接进 `AtmosphericSky.sampleInto` 的视线消光、太阳盘与散射亮度 | 调研报告 W7「臭氧 / 多散射」 |
| 5 | 技术债（明确留下） | — | 两份 GLSL（`planetSurface.glsl` / `planetSurfaceLite.glsl`）**未镜像** #1 与 #4：T2 GPU 窗面仍按地球 2–13 km 与旧天空画 | 改 GLSL 要走 Editor + `spatialbundle` 构建回合（`gpu-dual-path.mdc`） |

## 2. 每条变更的展开

### 2.1 云带高度：从"全局常数"改成"逐天体剖面"

- **原来的设计**：`CloudField.SHELL_ALTITUDES_M = [2, 6, 9, 13] km` 是唯一权威，
  四条路径（T1 圆面代理 / T2 CPU 光栅 / T2 GPU 窗面 / T3 云穹顶 + 云团）都直接读它。
  `AtmosphereProfile.of(body).cloudShellBaseM/TopM` 早就算好了火星 15–25 km、金星 45–70 km、
  2 g 温带行星 1.0–6.5 km，但**只有日志与单测读它** —— 参数表与画面各说各话。
- **新的设计**：新增 `surface/CloudDeck.kt`。
  - `CloudDeck.of(profile)`：取剖面的上下沿，按地球的**相对位置** `0 / 4/11 / 7/11 / 1`
    摊出四层（地球档因此逐值回到 2 / 6 / 9 / 13 km）；
  - 高斯半宽、带边软起落、塔顶软边按**厚度比例**缩放（金星 25 km 厚的云带不会碎成四张薄片）；
  - `CloudDeck.EARTH` 是默认值，所有既有调用点与单测行为逐值不变；
  - `CloudField.Sampler(bodySeed, deck)` 携带高度表；`verticalProfile / shellAltitudeWeight /
    volumeDensity / 球壳合成 / 云塔顶` 全部改读 `deck`；
  - `CloudLayer.slabSpan`、云带内高度份额、`CloudDomeShading.vertexFootprintM` 也从
    `sampler.deck` 取（**不再新增参数**，避免同一个量两处传）；
  - 组合根三处按天体传入：`TerrainSurfacePainter`（T2 CPU）、`SphereProxy`（T1）、
    `SurfaceWorldRig` / `PortholeEditorHost` → `SurfaceBandAssembly.ensureCloudDome/Puffs`（T3）。
- **为什么改**：用户反馈"云太矮"，而调研发现问题的**物理那一半**是"云永远在 2–13 km"。
  地球档不变意味着既有画面、既有标定、既有 GLSL 镜像锁都不受影响，改动只对非地球天体生效。
- **影响**：`CloudDeck.kt`（新）、`CloudField`、`CloudLayer`、`CloudDomeShading`、
  `CloudDomeMesh`、`CloudPuffMesh`、`SurfaceBandAssembly`、`TerrainSurfacePainter`、
  `SphereProxy`、`SurfaceWorldRig`、`PortholeEditorHost`；`landing-and-terrain.md` §8.5。
- **没覆盖的**：两份 GLSL 的 `psCloudShellAltitude` 与 `PS_CLOUD_VOLUME_BASE/TOP_M` 仍是地球常数；
  T0 圆面贴图（只给地球用 `DiscCloudInput`）不传高度表，按地球档处理是正确的。

### 2.2 T3 云团仰角上限 42° → 80°

- **原来的设计**：`MAX_ELEVATION_RAD = 0.7330`（42°），注释的理由是"再高就进了高空卷云区"。
  实测后果：中位仰角 10.0°、75% ≤ 22.3°、30° 以上只剩 14%、**42° 以上没有任何云团**；
  抬头看天是空的，于是"云很低"。
- **新的设计**：`MAX_ELEVATION_RAD = 1.3963`（80°）。保留 `u^2.4` 的近地平线偏置，
  中位抬到约 17°；不取 90° 是为了避开极点处切向基退化与 `tan(89°)` 的放大。
- **为什么改**：这是"云太矮"的**观感那一半**。只改公里数不会让头顶出现云。
- **影响**：`CloudPuffMesh.kt` 的常量与注释；`MAX_ELEVATION_RAD` 同时被"塔节不越过上限"
  与"角径随仰角收窄"两处引用，语义不变。
- **没覆盖的**：画面判据（仰角 p90 ≥ 75°、低仰角白墙不复发）需要同机位连拍，本轮未做。
  > **2026-11-27 15:0x 补做**：`avatar travel 20 0` 走出飞船后抬头做云开/关 A/B，仰角 76° 机位
  > **40.65%** 像素被云改动、顶行（约 78–80°）仍有 13.6% ⇒ 头顶确实有云了。
  > 读数与取证方法（先走开再抬头）见 [`BUG-0167`](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) §20。

### 2.3 云感知（W7）：阴天压暗 + 去饱和

- **原来的设计**：云穹顶与天空穹顶是两个独立球，天空完全不知道云有多厚 ⇒
  "阴天"只表现为云自己变白，天空与地表辐照不变。
- **新的设计**：`SkyOptics.overcastOf(cloudCoverage01)` →
  `dimming = 26% × coverage^1.4`、`grayMix = 38% × coverage`；
  `applyOvercast` 先压暗再去饱和（顺序固定，否则压暗量会被灰的亮度掩盖）。
  `groundSkyLook(..., cloudCoverage01 = profile.cloudCoverage01)` 把结果写进
  `GroundSkyLook.horizon`，于是**穹顶基色 / 地表雾色 / 地表环境光**三者自动同源
  （`SurfaceAmbientLightModel.of(horizon = …)` 与 `SurfaceColorizer` 的雾都读它）。
- **为什么取这两个数**：真实全阴天太阳总辐照降到晴天的约 1/4，但那是**含直射**；
  这里只该改"天空那一半"。26% 让地球档（云量 0.55）实际只降 11% ——
  既让"阴了一点"看得出来，又不推翻已经标定过的天空与地表亮度。
- **影响**：`SkyOptics.kt`（新）、`AtmosphereSky.groundSkyLook`、`TerrainSurfacePainter`
  的 `daySky`（云与雾共用）、两处 `groundSkyLook` 调用点。
- **没覆盖的**：GPU 窗面（`planetSurface*.glsl` 的 `psSky`）没有阴天项；逐方向（云正下方更暗）
  也没有做 —— 现在的合成已经让"云挡住的那些方向"变亮，再逐方向压暗会双重计数。

### 2.4 臭氧 + 多次散射（W7）

- **原来的设计**：`AtmosphericSky` 只有 opengl_sky 的 Rayleigh/Mie 单次散射 + 尘霾，
  没有吸收项；暮光段偏暗偏红。
- **新的设计**：
  - `AtmosphereProfile.tauOzoneRgb`：地球（0.032 / 0.020 / 0.004，300 DU 气柱 × Chappuis 截面）、
    火星（0.001 / 0.0006 / 0.0001）、金星 0（主要吸收是 SO₂，不在模型内，未核实）；
    在 `of(body)` 里与 Rayleigh/Mie 同一条 `1/g` 缩放；
  - `AtmosphericSky.sampleInto`：视线消光与太阳盘乘 `exp(−τ·airMass)`（airMass 夹 1–33，
    再乘密度）；散射亮度乘 `1 + 12%·(1−e^{−τ_total·airMass})`。
- **为什么可见**：臭氧把长斜程里的红抽掉 ⇒ 天顶更蓝、暮光不去紫红；多次散射把暮光从"发黑"
  补回 12% 以内的能量。**三通道同乘**，所以多次散射不会改色相。
- **影响**：`AtmosphereProfile`（新字段，默认全 0 ⇒ 旧调用点逐值不变）、`SkyOptics.kt`、
  `AtmosphericSky`、`AtmosphereProfileTest`、`AtmosphericSkyProfileTest`（相对判据不变）。
- **没覆盖的**：`SurfaceSky`（GPU 窗面的 Kotlin 镜像）与两份 GLSL 未接，T2 GPU 窗面天空不变。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) §8.5 | 六来源表：云带高度改为"Kotlin 走 `CloudDeck`、GLSL 仍是地球常数"；逐天体后果与验收判据按现状重写 |
| [`design/petalwake-and-star-citizen-research.md`](../design/petalwake-and-star-citizen-research.md) W7 | 补"2026-11-27 已落地的部分 / 未做 GLSL 镜像" |
| 本报告 + [`changes/README.md`](README.md) | 新增一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（全量） | 0 失败；新增 `CloudDeckTest` 10 例、`SkyOpticsTest` 8 例、`AtmosphereProfileTest` 臭氧 1 例 | JVM 已验证 |
| `CloudDeckTest` | 地球档四层与 `SHELL_ALTITUDES_M` 逐值相同；火星 15/18.6/21.4/25 km；2 g 温带 1.0–6.5 km；金星 45–70 km；剖面 1 m 步长最大跳变 < 0.005 | JVM 已验证 |
| `SkyOpticsTest` | 云量 0 逐位不变；亮度 / 彩度随云量单调下降；臭氧 `T_R < T_G < T_B` 且随 airMass 下降；多散射增益 ∈ [1, 1.12] | JVM 已验证 |
| `:app:assembleDebug` | 退出码 0（51 s） | 构建已验证 |
| 模拟器：安装 + 启动 | `am start` 后 `pidof` 存在；`screencap` 均值 114.6 / 方差 5066（不是平画面），未见崩溃 | **模拟器已验证（只到启动不崩）** |
| 画面判据（云的形态 / 阴天观感 / 头顶是否出现云） | 已补做（2026-11-27 14:5x–15:3x，`avatar travel 20 0` 走出飞船后 `in-place` 抬头；地球 `0°N 0°E`，`sun phase 45`）：云团 `顶点=24753`、云穹顶 `顶点=12513`；云开/关 A/B 仰角 55° **平均差 33.3 / 差>8 占 27.67%**（云处 62.7 → 181.7，净 **+119.0**），仰角 76° **平均差 48.6 / 差>8 占 40.65%**（净 **+118.2**），顶行（约 78–80°）仍有 13.6% ⇒ **42° 以上到近天顶都有云**。阴天观感与塔高 / 银边仍靠人眼，模拟器头显帧无法判读 | **模拟器已验证（云确实铺到 80° 附近）**；`真机未验证` |

## 5. 未决问题

1. **GLSL 镜像什么时候做**：`psCloudShellAltitude` 要读端口才能逐天体；这同时也要把
   W1/W2（worley 形状核 + `cloudLight`）一起镜像，否则换绘制路径云会跳高度 + 跳色。
   一次构建回合能省两次装包，建议三件事合并做。
2. **臭氧对 T3 穹顶的可见性**：T3 穹顶的顶点色是**标量亮度份额**（`brightnessShare`），
   没有通道信息 ⇒ 臭氧的"天顶更蓝"在落地视角上看不到，只在 T2 CPU / 深空窗面生效。
   要让它可见，得把顶点色改成逐通道份额（`skyShareColor`），这是一次小重构 + 重新标定。
3. **阴天是否要逐方向**：现在按天体云量做**全局**压暗。逐方向（云正下方更暗）会与云穹顶的
   合成重复计数，除非把云穹顶从"叠加"改成"替换天空"。当前选择是全局，理由是"不做双重计数"。
4. **火星云带 15–25 km 的画面后果**：云离地更远 ⇒ T3 斜距更长、足迹更大 ⇒ 云会更"薄"。
   这是物理正确的方向，但阈值（`MIN/MAX_FOOTPRINT_M`、`MARCH_STEPS`）是按地球标定的，
   是否需要在非地球天体上分档，等一次火星落地截图再定。

## 6. 2026-11-27 晚补记：V1 把四项镜像进两份 GLSL

需求来自 [画面优化待办 V1](../plans/2026-11-27-visual-optimization-backlog.md)：Kotlin 侧四项
（云带高度 / W1 形状核 / W2 受光 / W7 天空）在 GLSL 侧一项都没有，同一个世界有两套口径。

### 6.1 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 6.1 | 设计（P1） | 两份 `.glsl` 写死 `PS_CLOUD_VOLUME_BASE_M = 2000` / `TOP_M = 13000`；火星 15–25 km、金星 45–70 km 的云被画在地球高度 | 云带上下沿 / 边缘坡长走**端口 48–50**（`cloudDeckBase/Top/EdgeM`），由 `PlanetSurfaceRecipe.cloudDeck = CloudDeck.of(atmosphere)` 写进材质 | V1 判据 1 |
| 6.2 | 设计（P1） | 云形状只用 value noise 包络 | 镜像 `CloudField` 的 W1：域扭曲 + **反相 worley**（权重 0.32、阈值 0.16/0.58）+ **每格塔高上限**（`PS_CLOUD_TOWER_CELL_M`、塔顶份额 0.24） | `CloudField.Sampler.volumeDensity` |
| 6.3 | 设计（P1） | 云受光 `(0.30 + 0.70·T) · mix(0.45,1,facing)` | 镜像 `CloudField.cloudLight`：**多散射 floor 0.62 / 衰减 0.22**、HG 双叶相位（g=0.80 / −0.30，钳在 0.75–1.35）、高度环境光 0.55–1.00 + 高空蓝偏 0.18，太阳/环境比 0.62/0.38，`sunTerm` 钳到 ≤ 1 | `CloudFieldParityTest` 逐常量比对 |
| 6.4 | 设计（P2） | `psSky` 没有臭氧、没有多次散射、不知道云量 | 镜像 `SkyOptics`：`exp(−τ_ozone·airMass)`（airMass 夹 1–33 × density）、多散射 `1 + 12%·(1−e^{−τ_total·airMass})`、阴天 `26%·c^1.4` 压暗 + `38%·c` 去饱和（先压暗再灰） | `SurfaceSkyTest` + `SkyOpticsTest` |

### 6.2 本轮踩到的坑（已建档）

`psCloudTowerTopShare` 里把噪声样本命名为 `sample` —— **GLSL ES 保留字**，`matc` 编译失败，
而 `spatialbundle pack` 对单个材质编译失败是**静默跳过**（退出码 0、默认日志零输出），
bundle 里少了两个 `*Material`，运行时 `NO_ENTRY`、窗面退回 CPU 光栅。
这是 [BUG-0124](../bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md) 的第 2 次复现；
已把变量改名 `towerNoise`，并补了 JVM 守卫 `GlslReservedWordTest`（去注释后按整词扫保留字，
自带一条"扫描器必须能命中"的反向自检）。

### 6.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 全量 `:app:testDebugUnitTest` | **4195 例 0 失败**（新增 `GlslReservedWordTest` 2 例；`CloudFieldParityTest` / `PlanetSurfaceShaderParityTest` / `SurfaceSkyTest` 的端口与签名判据已按新签名改） | JVM 已验证 |
| bundle 产物 | `editor-asset.bundle` 1 268 719 B；Zstd 解包后含 `PlanetSurfaceLiteMaterial`（12 条）与 `PlanetSurfaceMaterial`（5 条）条目 | 构建已验证 |
| 运行时加载 | 装机后 `SURFACE-VIEW: GPU 窗面已接管窗 1（足迹 5 m，窗面 6.90×3.23 m，云量 0.44 …）`；`surface gpu status` 的 `GPU=已建`；无 `NO_ENTRY` | 模拟器已验证 |
| T2 窗面云调制（A/B `debug 0` vs `debug 3`，地球 23°N 10°E / 离地 100 m / 俯仰 16° / `sun phase 45`） | 全幅均值 **2.952**、`>6/255` **3.33%**、云带区均值 **9.96**、<2/255 **88.67%** / 2–6 **0.07%** / 6–20 **0.12%** / 20–60 **2.32%** / >60 **8.81%**；调制行 564–704 与 1040–1175 | 模拟器已验证 |
| 对照 [BUG-0167 §16.7](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) 的**改前基线** | 基线 3.392 / 3.40% / 11.45 / 88.45 / 0.06 / 0.10 / 2.32 / 9.06、调制行 568–734 与 1030–1168 ⇒ **分布形状与幅度基本不变**（云带均值 −13%，主要是 W1 形状核与 W2 受光把厚云的权重重新分配） | 模拟器已验证 |
| GPU ⇄ CPU 底色 | 同一机位 CPU 回退光栅 p50 **(151,157,139)** vs GPU **(153,197,226)**，逐像素平均差 44.9 —— **不可当判据**：CPU 光栅烘的是"白天"贴图、不吃 `sun phase`（改相位前后 CPU 帧一致），GPU 是实时天空。计划里已写明"底色差只作参考" | `未验证`（口径不同源，不做结论） |

### 6.4 没覆盖的

1. **火星 / 金星的云带高度**只做了常量端口锁（`PlanetSurfaceLandformParityTest` 认端口 43–47 是地貌、
   48–50 是云带），没有再上火星 15–25 km 的机位量"云首次出现高度"。
2. **CPU 侧不吃 `sun phase`**：真实几何相位下 CPU 帧是白天、GPU 帧是夜晚（本轮实测）。
   这是 T2 CPU 光栅的既有口径，不是本轮引入的；要不要让它也吃相位需产品判断。
3. 真机未上机。
