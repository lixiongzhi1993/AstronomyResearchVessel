# 修改报告：逐天体大气剖面（标高 / 光学厚度 / 云壳）接进 T2 天空

- 日期：2026-11-23
- 触发：缺口清单 §3.3（计划项 **P2-B6**）——"逐天体大气标高 / 成分 / 云壳高度；按天体插值而非 4 档常量"
- 影响面：设计（`design/landing-and-terrain.md` §8.5）· 代码（`planet/`、`surface/`、`surface/adapter/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | T2 天空（`AtmosphericSky`）只有一套地球常数：`KR/KM` 由 `BR/BM` 与氮波长推得，云覆盖、雾色写死 | 新增 `AtmosphereProfile`（纯数据）：成分 / 地面温度 / 地面重力 / 标高 / `τR(G/B)` / `τM` / `mieG` / 云壳上下沿 / 云量 / 来源 | 计划 §3.3；`TerrainSurfacePainter` 一直是"一份地球天" |
| 2 | 设计新增 | 无"大气有多厚"的量 | 标高按理想气体 `H = R·T / (μ·g)` 由**成分 + 温度 + 该天体自己的重力**算出（地球 8.4 km / 火星 10.8 km / 金星 16.0 km） | 教科书标准式；原型值与 NASA Fact Sheet 差 1% 内 |
| 3 | 设计新增 | 无垂直衰减 | 天空按 `density = exp(−altitude/H)` 衰减；无大气 / 60 km 以上落深空底 | 计划验收"到太空了还是蓝天"必须不成立 |
| 4 | **行为改变** | 火星 T2 窗面的天空是地球蓝 | `τR`、`τM` 按 `g原型/g本天体` 缩放；**额外尘埃**（`max(0, τM − τM地球)`）在低仰角同时**加亮度 + 染色** | 火星天空的亮度来源是悬浮尘（τM≈0.9，地球 0.04），不是 Rayleigh |
| 5 | **行为改变** | 金星类（`CLOUDED`）天空比地球暗 | 金星原型 `τR` 改成"云顶等效"（地球 × 3），配合 `τM = 6` 得到比地球亮的黄白云顶 | 金星可见面是 45–70 km 云顶；取 1 倍会得到"金星比地球暗"，与观测相反 |
| 6 | 设计新增 | 云壳高度只有 4 档常量 | 云壳高度按 `H本天体 / H原型` 缩放（云在固定气压面上） | 同上 |
| 7 | 观测能力 | 模拟器上看不出"换天体后大气换了没有" | `T3-RIG: 大气剖面 …` 一行读数（成分 · H · τR · τM · 云壳） | 缺读数就只能靠人眼看颜色，无法定位 |

## 2. 每条变更的展开

### 2.1 `AtmosphereProfile`：把"哪颗天体的天"变成数据

- **原来的设计**：`AtmosphericSky`（`surface/AtmosphericSky.kt`）是 opengl_sky 的 Kotlin 移植，
  `BR/BM/G/nitrogen` 全是地球值，`CIRRUS/CUMULUS`（云覆盖）也写死。`TerrainSurfacePainter`
  对它只有"画不画太阳盘"这一个开关。
- **新的设计**：新文件 `app/src/main/java/com/spacetraveler/planet/AtmosphereProfile.kt`，
  领域层纯数据（零平台类型）：

  ```kotlin
  data class AtmosphereProfile(
      composition, surfaceTemperatureK, surfaceGravityG, scaleHeightM,
      tauRayleighRgb: DoubleArray, tauMie, mieG,
      cloudShellBaseM, cloudShellTopM, cloudCoverage01, source,
  ) {
      fun densityAtAltitude(altitudeM: Double): Double
      fun describe(): String          // 一行读数（日志用）
      companion object {
          val EARTH / MARS / VENUS / AIRLESS
          fun of(body: BodyScale): AtmosphereProfile
          fun scaleHeightMOf(temperatureK, composition, gravityG): Double
      }
  }
  ```

  原型参数与来源逐条写在 `EARTH` / `MARS` / `VENUS` 的 KDoc 里（温度、气压、成分、尘埃光学厚度、
  云带高度各自对应哪份公开数据）。`of(body)` 只做两件物理上成立的事：

  1. 标高按 `H = R·T/(μ·g)` 用**该天体的重力**重算；
  2. 光学厚度按 `g原型/g本天体`（垂直气柱质量 ∝ `P/g`）、云壳高度按 `H本/H原型` 缩放。

  取 `climate` 而不是天体名，与 `SurfaceClimate` 同一条理由（`ARID` 就是干旱档，
  不管它叫火星还是别的什么）。
- **为什么改**：计划 §3.3 要求"逐天体、可追溯"。没有数据类就只能继续在 `AtmosphericSky` 里
  加 `if (body == mars)`，既不可测也违反解耦（领域层要认识具体天体名）。
- **影响**：`AtmosphericSky.sampleInto` 新增三个可选参数（`profile` / `eyeAltitudeM` / 雾色），
  默认值 = 地球 + 海平面 + 无色偏 ⇒ 旧的相对判据逐值不变（`AtmosphericSkyTest` 无需改动）。
  `TerrainSurfacePainter` 在构造函数里算一次 `AtmosphereProfile.of(body)`、每帧算 `eyeAltitudeM`
  （`eyeDistanceM − radiusM`，不加地形高度，见 KDoc 里的理由）。
- **没覆盖的**：GPU 侧（`planetSurface.glsl` / `planetSurfaceLite.glsl`）的参数仍是**地球常数**。
  这不是遗漏而是欠账：那两份着色器要跟着 Editor + `spatialbundle` 重建回合（同 `P2-B5b`），
  所以本轮只让 **CPU 光栅路径**（模拟器上 T2 火星走的就是它）逐天体化。

### 2.2 尘霾：为什么必须"加亮度"而不只是"换色"

- **原来的设计**（本轮第一版，已推翻）：按气柱光学厚度把已算出的亮度**换色**（保亮度），
  让火星地平线偏暖。
- **新的设计**：`AtmosphericSky` 里多一条**饱和型散射源**：

  ```
  extraDust  = max(0, τM − τM地球)                 // 地球的 0.04 已含在 BR/BM 标定里
  斜程        = extraDust × density / max(仰角, 0.03)
  single     = 1 − exp(−斜程 × 0.6)
  亮度        += 1.0 × single × 昼侧因子            // HAZE_SCATTER_GAIN
  颜色         →  该天体白昼天光色（GroundSkyPalette.daySkyOf）
  ```

  换色的**目标亮度 = 原有亮度 + 尘埃散射**，所以"变暖"的同时"变亮"，
  而且地球这一项恒为 0（`τM` 正好等于基准），既有画面不漂。
- **为什么改**：只换色的实测结果是火星地平线 `(0.175, 0.159, 0.155)`，
  对地球 `(0.859, 0.948, 0.995)` —— **暗约 5 倍且几乎无彩**。真实火星天空约为地球的 1/3，
  是"暗一点的奶油色"，不是"夜里的灰"。丢掉的亮度正是尘埃散射的阳光，不能只改色。
- **影响**：火星地平线现在是 `(0.524, 0.424, 0.294)`，`R−B = +0.230`；地球 `R−B = −0.170`；
  两颗行星的冷暖差 **0.40**（约 102/255）。金星类云顶 `R+G+B ≈ 3.1`，比地球 `2.775` 更亮。
- **没覆盖的**：只做了单次散射饱和，没有做多次散射与气溶胶相函数（Henyey–Greenstein 的
  `mieG` 目前只进原 opengl_sky 的 Mie 项）。沙暴（`τM` 随时间变）不在本轮。

### 2.3 金星类：`τR` 是"云顶等效量"，不是海平面实测

- **原来的设计**：`VENUS.tauRayleighRgb = (0.020, 0.050, 0.120)`（比地球薄）。
- **新的设计**：`(0.147, 0.345, 0.843)`（地球 × 3），并在 KDoc 与 `source` 里写明
  **这是云顶等效量**：云顶往下是整层不透光的硫酸云，光在云里多次散射后才回到眼睛，
  可见散射介质明显比地球厚；把它折算成一条各向同性项才能让亮度落在"比地球亮一档"。
- **为什么改**：取 1 倍时实测金星类地平线 `R+G+B = 2.236 < 地球 2.802`，
  即"金星天空比地球暗"——与"金星云顶是天上最亮的东西之一"相反。
- **影响**：`CLOUDED` 档的天空变成黄白、且比 `TEMPERATE` 亮（`AtmosphericSkyProfileTest` 钉住）。
- **没覆盖的**：没有区分"云顶之上"与"云层之内"两个观察高度（气巨 / 金星的停靠面在流体层顶，
  那里本该在云里）。等 `P2-B9` 的云细节一起做。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §8.5 | 新增「逐天体大气剖面」小节：数据来源、标高公式、云壳缩放、尘霾两条支路的判据；并写明 GPU 侧仍是地球常数 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P2-B6` 行补模拟器读数与 JVM 判据，档位改成 `模拟器已验证（参数）` + `JVM 已验证（配色）` |
| `docs/index/files.md` | 新增 `AtmosphereProfile.kt` / `AtmosphereProfileTest.kt` / `AtmosphericSkyProfileTest.kt` 三行探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `AtmosphereProfileTest`（7 例） | 三个原型的标高与公开值差 ≤ 5%；`H ∝ 1/g`、`τ ∝ 1/g`、云壳 ∝ `H`；无大气档 `H=0`、`τ=0`；`source` 非空 | JVM 已验证 |
| `AtmosphericSkyProfileTest`（4 例） | 地球地平线 `(0.828, 0.949, 0.998)` `R−B=−0.170`；火星 `(0.524, 0.424, 0.294)` `R−B=+0.230`；冷暖差 0.40 ≥ 0.15。同一颗地球 60 km 亮度 `0.009` 对地面 `2.775`（≈300 倍）。无大气档 `R+G+B < 0.30`。金星类比温带档更亮更黄 | JVM 已验证 |
| 全量单测 `:app:testDebugUnitTest` | 325 套 / 3088 例 / 0 失败（退出码 0） | JVM 已验证 |
| 模拟器读数（`land` 到两颗天体、T3 rig 装配） | 火星：`大气剖面 二氧化碳 · H=10839 m · τR=(0.004, 0.007, 0.012) · τM=0.902 · 云 15037–25062 m`；地球：`大气剖面 氮氧 · H=8433 m · τR=(0.049, 0.115, 0.281) · τM=0.040 · 云 2000–13000 m` | 模拟器已验证（**参数层面**） |
| 模拟器像素判据（两颗行星地平线的截图 A/B） | **未验证**。KB C63：两条截图通道都拿不到应用窗口内容；且要以"同机位换天体"为前提，需要跨两次着陆与布置，判据不稳 | 未验证 |

## 5. 未决问题

1. **GPU 侧同步**（`planetSurface.glsl` / `Lite`）：现在 GPU 路径仍是地球天。跟着 `P2-B5b`
   的 Editor + `spatialbundle` 回合一起改，别单独为大气再开一轮 bundle 构建。
2. **沙暴与时间变化**：`τM` 是常量。火星沙暴（`τM` 1.5–5）将来要么走"天体天气"模块，
   要么进 `planetSurface` 的逐帧参数 —— 两者都会改对外行为，先记账不实现。
3. **金星 / 气巨的观察高度**：停靠面在流体层顶（等于云里），`eyeAltitudeM` 现在是相对
   **行星半径**算的，等于把云顶当海平面。`P2-B9` 做云细节时一并定口径（可能要给
   `AtmosphereProfile` 加"参考面带"）。
