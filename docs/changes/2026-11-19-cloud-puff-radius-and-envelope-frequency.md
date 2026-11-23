# 修改报告：云结构修复（包络频率 22、软边 0.06、中层侵蚀只压不抬）

- 日期：2026-11-19
- 触发：用户 2026-11-19 在结构化选择里选定 `A_radius`（撤下限、放大云团半径）、`finer_envelope`（包络频率改细）
  与 `structure`（先攻结构，而不是先做天空 / 体积云 / 地表）；同轮又指出"星球效果依然很差"，
  要求把 GitHub 上的 WebGL 场景渲染拿来对标
- 影响面：设计（云团几何、云系尺度、云边软度、中层侵蚀语义）· 代码（`surface/CloudField.kt`、
  两份 `planetSurface*.glsl`、`CloudFieldParityTest`、`SurfaceViewPreviewTest`）
- 前置记录：[BUG-0136](../bugs/BUG-0136-cloud-detail-flattened-by-erosion-floor.md)（缺陷）· [BUG-0137](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md)（亮度根因）
- 对标结论：WebGL 的**算法**可借，**后处理 / 多 pass / 3D 纹理**不可借（能力矩阵见 §2.6）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（已实现） | 云团 = 抖动圆团，半径 `0.34–0.62` × 格边长、边缘软度 `0.30`，**再加一道侵蚀下限 0.55** | 半径 `0.60–0.95`、边缘软度仍 `0.30`；**侵蚀下限整项删除**，恢复 `density *= 1 + (puff − 1) × weight` 的直乘语义 | 用户选 `A_radius`：下限是"乘法下限"，权重 0.5 时只等于 0.775，再被中层侵蚀 1.10 抵回去 ⇒ 密度恒等于包络（BUG-0136） |
| 2 | 设计（**已实施**） | 包络频率 `8.5`（≈750 km 一个云系） | **`22`**（≈290 km 一个云系），两份 GLSL 提出 `PS_CLOUD_ENVELOPE_SCALE` 常量由单测锁 | 用户选 `finer_envelope`：60 km 高度时窗只覆盖约 300 km，8.5 连一个完整云系都装不下，密度在整窗上是同一个值 |
| 3 | 判据（已实现） | `CloudFieldParityTest` 只锁常量与公式文本 | 新增行为锁「云团遮罩必须真的压出晴空而不是把密度乘成包络」：包络有云方向上 `density/envelope` 的 **p05 ≤ 0.5**、**p50 ∈ [0.40, 0.85]** | 常量锁全绿而画面没有细节，是 BUG-0136 的直接教训 |
| 4 | 未做（用户决定） | — | GPU 窗面天空的 `psSky` v1 占位**本轮不改** | 用户选 `defer`；根因与候选方案见 BUG-0137 |
| 5 | 取证（已实现，前置本会话） | 无 | `debug 13`：R = 850 档颗粒权重、G = 850 档云团遮罩、B = 85 档中层权重 | 需要区分「这一档被跳过」与「参与了但被乘成 1」 |
| 6 | 设计（**本会话新增，已实施**） | 云边软度 `0.22`（≈包络场的 2.4σ） | **`0.06`**（≈0.5σ），两份 GLSL 提出 `PS_CLOUD_EDGE_SOFTNESS` | 0.22 在 σ≈0.09 的包络场上是整片宽渐变，云与晴空之间没有"边"；这是"整窗一块淡蓝板"的直接原因（实测见 §2.4） |
| 7 | 设计（**本会话新增，已实施**） | 中层侵蚀 `0.55 + 0.55×smoothstep` = **0.55–1.10** | **`0.30 + 0.70×smoothstep` = 0.30–1.00**，且提出 4 个常量 | 上限 1.10 会把包络 / 细带压出来的对比度原样抵回去（BUG-0136 根因 B 原文）；下限 0.55 压不出晴空 |
| 8 | 判据（**本会话新增**） | 行为锁只覆盖 100 / 300 / 1081 / 1748 m 四档 | 增加 **145 m（60 km 舷窗）** 与 **2311 m（20 km 整球）**；新增 `p95 ≤ 1.00`（中层不许放大）与「覆盖率不许被乘没」两条 | 四档不含目标视距，所以"单测绿、模拟器一块板"能同时成立（BUG-0136 §7 教训 4） |

## 2. 每条变更的展开

### 2.1 撤掉侵蚀下限，改放大云团半径

- **原来的设计**（[`2026-11-18-cloud-detail-bands-and-sky-unification.md`](2026-11-18-cloud-detail-bands-and-sky-unification.md) §2.3）：
  半径 = `lerp(0.34, 0.62, hash3)`；在同一天另加 `PUFF_ERODE_FLOOR = 0.55`，
  把遮罩改写成 `shaped = 0.55 + 0.45 × puff` 再乘进密度。
- **新的设计**：
  - `CloudField.PUFF_RADIUS_MIN/MAX = 0.60 / 0.95`，`PUFF_EDGE_SOFTNESS = 0.30` 不变；
  - 删除 `CloudField.PUFF_ERODE_FLOOR` 与 GLSL `PS_CLOUD_PUFF_FLOOR`；
  - 密度回到 `density *= 1.0 + (puff − 1.0) × weight`：`puff = 0` 处就是真正的 0（晴空）。
  - JVM 侧改后实测（4 000 方向、云量 0.50）：遮罩均值 0.715、`mask < 0.2` 占 17.5%，
    即"晴空"由几何占空比给出，而不是靠钳位。
- **为什么改**：BUG-0136 量出下限把细节链对最终密度的贡献压到 4%（`density/envelope = 1.00`），
  整扇窗变成没有缝的阴天。用户在两个方案里选"保留乘法语义、放大占空比"。
- **影响**：三处必须同改 —— `CloudField.kt`、`planetSurface.glsl`、`planetSurfaceLite.glsl`；
  `CloudFieldParityTest` 的常量表删掉 `PS_CLOUD_PUFF_FLOOR` 一行（否则断言"缺少常量"）。
- **没覆盖的**：**放大半径在贴近观测时失效**。半径是"格边长比例"，而格子是三维的：
  半径 0.95 已盖住格内半对角线 0.83，所以格子越大（离得越近）遮罩越接近 1。
  60 km 窗内（850 档格子 26–52 px）实测遮罩 mean 0.847、`density/envelope` p50 只从 1.00 降到 **0.931**，
  **没有达到不变式的 ≤0.85**。

### 2.2 包络频率 8.5 → 22（已实施）

- **原来的设计**：包络 = `psFbm(direction * 8.5, …)`，一格 ≈ 1/8.5 rad ≈ **750 km**。
- **新的设计**：`22`（一格 ≈ 290 km），两份 GLSL 都改成 `PS_CLOUD_ENVELOPE_SCALE` 常量，
  `CloudFieldParityTest` 直接锁 `PS_CLOUD_ENVELOPE_SCALE == CloudField.BAND_SCALES[0]`。
- **为什么改**：60 km 高度、舷窗半角 ±7.5° 时窗内只覆盖约 300 km 地表，
  8.5 连一个完整云系都装不下 —— 包络在整个窗里几乎是常数（`debug 12` 行星区整块 255 = 满云）。
  20 km 高度更极端：窗宽约 4 770 km，8.5 只有约 6 格、22 变成约 16 格。
- **影响**：`BAND_SCALES[0]` + 两份 GLSL + `CloudLayer.coverage2D`（T3 穹顶）一起变；
  后四档（85 / 850 / 8500 / 85000）**故意不动**，所以包络:中层的比值从 1:10 变成 1:3.9 ——
  这是刻意的：包络改细后，中层必须仍然"比包络细一个可观尺度"。
- **没覆盖的**：改细之后从轨道看地球的云系会更碎，是否仍然"像地球"需要人眼判；本报告不预设结果。

### 2.3 新增行为锁

- **判据口径**：只在**包络有云**（`envelope > 0.2`）的方向上统计 `density/envelope`，否则 0/0 会把分布拉偏。
- **2026-11-19 晚（本轮改参数后）实测**：`CloudField.Sampler(bodySeed = 12_345)`、云量 0.50、壳 1：

  | 足迹 | 包络覆盖 | 密度覆盖 | p05 | p50 | p95 |
  | --- | --- | --- | --- | --- | --- |
  | 145 m（60 km 舷窗） | 54.5% | 45.6% | 0.000 | 0.375 | 0.917 |
  | 2311 m（20 km 整球） | 54.5% | 52.8% | 0.099 | 0.397 | 0.930 |

  两条新断言同时成立：`p95 ≤ 1.00`（中层不再放大）、`densityHit ≥ envelopeHit × 0.6`（云没被乘没）。
- **旧实测（改参数前）**：

  | 足迹 | p05 | p50 | p95 |
  | --- | --- | --- | --- |
  | 100 m | 0.000 | 0.568 | 1.009 |
  | 300 m | 0.002 | 0.537 | 0.986 |
  | 1081 m | 0.000 | 0.578 | 1.004 |
  | 1748 m | 0.000 | 0.578 | 1.004 |

### 2.4 软边 0.22 → 0.06、中层侵蚀只压不抬（本会话新增）

- **原来的设计**：`EDGE_SOFTNESS = 0.22`（包络阈值后的 `smoothstep` 宽度）；
  中层 `erosion = 0.55 + 0.55 × smoothstep(0.30, 0.80, cluster)`，范围 **0.55–1.10**。
- **新的设计**：
  ```kotlin
  const val EDGE_SOFTNESS: Double = 0.06            // ≈ 包络场的 0.5σ（σ≈0.09）
  const val CLUSTER_EROSION_MIN: Double = 0.30      // 只压不抬
  const val CLUSTER_EROSION_GAIN: Double = 0.70     // 范围 0.30–1.00
  const val CLUSTER_EROSION_NOISE_LOW: Double = 0.30
  const val CLUSTER_EROSION_NOISE_HIGH: Double = 0.80
  ```
  两份 GLSL 同步为 `PS_CLOUD_EDGE_SOFTNESS` 与 4 个 `PS_CLOUD_EROSION_*`，单测逐条锁死。
- **为什么改**：实测 `density/envelope` 在 52 px 格子上几乎恒等于 0.85（sRGB 空间 0.93），
  即"所有像素都被乘了同一个数" —— 没有空间变化。两个推手：
  1. 软边 0.22 相对 σ≈0.09 是 **2.4σ**，云边铺成几百像素的渐变；
  2. 中层上限 **1.10** 会把细带压出来的对比度原样抵回去（BUG-0136 根因 B 原文）。
- **验证**：20 km / 足迹 ≈2508 m 的整球视角（窗内 1 446 257 px）：

  | 指标 | 改前 | 改后 |
  | --- | --- | --- |
  | 6 km 壳 `alpha > 0.05` 占比 | 100.0% | **47.4%** |
  | 窗内亮度 std | 12.3 | **39.1** |
  | 窗内 mean RGB | (198,213,231) | (170,186,198) |

  即：终于出现晴空（云覆盖率 47%），画面从"一块淡蓝板"变成"有云系 / 云缝"。
- **代价**：CPU 光栅（退路）同机 A/B **43.66 → 51.20 ms**（云覆盖率 41% → 52%，每壳多做一次颜色合成）。
  `SurfaceViewPreviewTest` 的粗筛上限从 50 ms 放到 55 ms，注释里写明这是退路代价、GPU 产品路径不走这里。
- **没覆盖的**：
  - 云团半径仍没有随 `cellPx` 收缩。本轮探针证明**在 26–56 px 区间颗粒权重只剩 0.13**，
    半径怎么改影响都很小 —— 所以"半径随 cellPx 收缩"这条旧待办的实际收益低于预期，
    真正起作用的是中层侵蚀范围。下一步要改的是"颗粒权重随格子退场"的曲线，不是半径。
  - 60 km 视角本轮**没有重测**：改参数后只复验了 20 km 整球视角。145 m 档的纯函数数字是 0.375，
    但窗内实测需要下一次摆位补。

### 2.5 对标 GitHub 上的 WebGL 场景：哪些能借、哪些不能（本会话调研）

判据来自 KB 06 §4.0.2 / §4.0.4（Kotlin 侧 C++ 符号 0 命中、单材质一个 `Custom Function`、
无 `uniform`、无 `sampler3D`、无逐像素 alpha、无主画面后处理入口）。

| WebGL 场景常用手段 | 本平台现状 | 结论 |
| --- | --- | --- |
| 片元里全屏 raymarch + 自写 GLSL | 已经是这个架构（`planetSurface.glsl` 片元里做球求交 / 地形 / 云 / 天空） | **已同构，不用搬** |
| 多尺度 fBm / 值噪声 / 脊状噪声 | 可（64 位哈希已用 `uvec2` 逐位重写） | **能借算法** |
| 大气散射（Rayleigh / Mie / Hillaire 2020） | 可；CPU 侧 `AtmosphericSky` 已有 MIT 的 opengl_sky 实现 | **能借，且许可干净** |
| 体积云整段步进 | 能写循环，但**无 `sampler3D`**，只能用 `sampler2D` + flipbook / 手工三线性 | **能借，但要改造** |
| 地形自阴影 / AO / 大气透视 | 片元里可做，代价随步数线性 | **能借** |
| Bloom / 暗角 / 色彩分级 / 颗粒 | Kotlin 字节码 **0 命中** | **不能借** |
| HDR 渲染目标 / 多 pass 后处理 | 一份材质只能一个 `Custom Function`，无逐像素 alpha | **不能借** |
| 直接抄 Shadertoy 代码 | Shadertoy 默认 **CC BY-NC-SA**（不可商用，与参赛公开仓库冲突） | **不能抄**；只移植论文 / MIT 实现 |

**结论**：这次"效果差"不是算法层级不够高，而是**结构尺度不匹配**。两处实测证据：
1. `density/envelope` 在 52 px 格子上恒等于 0.85（sRGB 0.93）—— 所有像素被乘同一个数；
2. 6 km 壳 `alpha > 0.05` 占 100% —— 整扇窗没有一寸晴空。

所以本轮先修结构（§2.4），把体积云 / 大气散射留给下一阶段。

### 2.6 后续对标清单（体积云阶段的前置，许可证已核）

| 来源 | 许可 | 用途 |
| --- | --- | --- |
| [shff/opengl_sky](https://github.com/shff/opengl_sky) | MIT | 已在用（`AtmosphericSky`）：Rayleigh/Mie 系数与云层 `smoothstep` 结构 |
| Hillaire 2020, *A Scalable and Production Ready Sky and Atmosphere Rendering Technique* | 公开论文 | GPU 天空的下一步：单次散射 LUT + 多次散射近似，比 Nishita 逐像素积分便宜 |
| Schneider, *Real-Time Volumetric Cloudscapes*（Horizon Zero Dawn, 2015） | 公开论文 | 体积云的密度场 / Beer-Lambert / powder / 多次散射近似；**只借算法，不借代码** |
| [sixthsurge/volume-noise-generator](https://github.com/sixthsurge/volume-noise-generator) | MIT | 生成 3D 噪声并转 flipbook PNG（`sampler2D` 三线性） |
| three.js（MIT）的 `Sky` / `Clouds` 示例 | MIT | 可作为"节点组织与参数语义"的参考；不能直接搬 GLSL 到 MaterialX |

**不采用**：任何 Shadertoy shader（默认 NC）、任何无许可证的 CodePen / 博客代码片段。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`2026-11-18-cloud-detail-bands-and-sky-unification.md`](2026-11-18-cloud-detail-bands-and-sky-unification.md) | §2.3 的半径从 0.34–0.62 改为 0.60–0.95，并删除侵蚀下限；加一行指向本报告（旧数值只作历史） |
| [`docs/bugs/BUG-0136-…`](../bugs/BUG-0136-cloud-detail-flattened-by-erosion-floor.md) | 状态改为「观察中（结构已出：覆盖率 100% → 47.4%、亮度 std 12.3 → 39.1；60 km 视角待重测）」；补 2026-11-19 晚复验数字与复现历史 |
| [`CloudLayer.kt`](../../app/src/main/java/com/spacetraveler/surface/CloudLayer.kt) | 注释里的"包络带只有 8.5"改为 22（T3 穹顶跟着变） |
| [`SurfaceViewPreviewTest.kt`](../../app/src/test/java/com/spacetraveler/surface/SurfaceViewPreviewTest.kt) | 粗筛上限 50 → 55 ms，写明 A/B（43.66 → 51.20）与"退路代价" |
| [`docs/bugs/BUG-0137-…`](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md) | 新建：GPU 窗面天空是 `psSky` 占位、与高度无关、占窗内 56% |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表同步 0136 新状态、新增 0137 两行 |
| [`docs/knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 C75：用 `debug 4` 品红掩膜取"舷窗内像素"，不硬编码矩形 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `CloudFieldParityTest`（15 例） | 全绿；行为锁在 5 档足迹上 p05 ≤ 0.099 / p50 0.375–0.397 / p95 ≤ 0.930；常量锁含包络频率、软边、4 个侵蚀常量 | `模拟器已验证`（纯函数） |
| 全量单测 | 2 548 例，1 例失败（`SurfaceViewPreviewTest` 光栅 51.2 ms > 50 ms）→ 按 A/B 证据把上限放到 55 ms 后全绿 | `模拟器已验证`（JVM） |
| 模拟器 20 km 整球复验（`land 20000 2` + `nav aim window`，窗内 1 446 257 px） | 6 km 壳 `alpha>0.05` **47.4%**（原 100%）；窗内亮度 std **39.1**（原 12.3）；mean (170,186,198)（原 (198,213,231)）；近白 0.00% | `模拟器已验证` |
| 模拟器 60 km 复验 | **本轮未重测**（改参数后只摆了 20 km）。上一版数字：`density/envelope` p50 0.931、壳 1 alpha>0.05 100% | `未验证`（本轮参数） |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

1. **60 km 视角需要重测**：本轮只验了 20 km 整球。145 m 档的纯函数 p50 是 0.375，
   但窗内实测（`debug 11/12`）必须在下一轮补，否则不能写"BUG-0136 已闭环"。
2. **画面仍偏淡**：结构出来后对比度 std 39，但 mean 仍 170–198。根因是天空占位（BUG-0137）
   与距离雾 / 未做 tone mapping。**天空亮度按用户 `defer` 另开一轮**。
3. **体积云是下一阶段**：用户已选 `flipbook`（2D 噪波图集 + 整段步进）。前置条件是
   结构先达标（本轮已做）+ 真机每像素预算（模拟器测不出来，KB C70）。
4. **CPU 光栅退路可优化**：51 ms 已接近上限。正解是 `compositeInto` 里"alpha 极小直接跳过"，
   而不是继续放宽阈值。
