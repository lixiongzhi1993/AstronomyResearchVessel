# 修改报告：云的形状核（W1）与受光模型（W2）

- 日期：2026-11-27
- 触发：负责人 2026-11-27 提出「体积云尝试参考 petalwake.non.io/v2/」，并在调研报告的多条候选里选定 `w1w2`
- 影响面：设计（`docs/design/petalwake-and-star-citizen-research.md` 的 W1 / W2）· 代码（`surface` 包的 `CloudField` / `CloudLayer` / `surface.adapter.CloudPuffMesh`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 云团遮罩只有值噪声（fbm），云块边缘是"云絮"而不是团状凸起 | 值噪声定低频走向 + **反相 3×3×3 worley** 定团心/格边，两者按权重混合 | Petalwake `src/world/clouds.js` 的 cellular 项；Worley 1996（公开文献） |
| 2 | 设计 | 同一条垂线上四层壳各自是常数高度，同一片云看起来是等厚的板 | 每个格子查一次**塔高**（3.4 km 格距的 vn2），在 `[24%, 100%]` 云带厚度上截断，顶边 800 m 软边 | Petalwake per-cell tower height |
| 3 | 设计 | 受光 = 单散射透射 `0.30 + 0.70×T`，再乘朝向 `mix(0.45, 1.0, facing)` | 多散射近似 `max(T, 0.62×T^0.22)` × 归一化三瓣 HG 相位 + **高度环境光**（底部 0.55 → 顶部 1.0，低空偏蓝 0.18） | Petalwake 双分支 beer + 高度环境光 + 三瓣 HG |
| 4 | 实现 | `CloudField.Sampler.compositeInto` 与 `GPULayer.compositeVolumeInto` 各写一份受光公式 | 收敛到一个纯函数 `CloudField.cloudLight`，两条路径同参调用 | 模块解耦：受光模型只能有一个权威 |
| 5 | 标定 | `PUFF_CONTRAST_WHITE_AT = 0.74` / `GAIN = 1.67`（对应旧分布 p10–p90 = 0.53–0.74） | `0.86` / `2.50`（对应新分布 p10–p90 = 0.667–0.838） | 2026-11-27 实测（`seed=23`、云量 0.7） |

## 2. 每条变更的展开

### 2.1 形状核：塔高 + 反相 worley（W1）

- **原来的设计**：`CloudField.Sampler.puffMask` 只对 `ValueNoise3` 做 `smoothstep(0.27, 0.47)`；四层壳的垂直剖面由 `verticalProfile` 给出固定高斯，同一方向四层都满。云的"高度起伏"完全靠值噪声碰巧给出。
- **新的设计**：
  - `towerTopShare(dir, radiusM)`：以 `TOWER_CELL_M = 3_400 m` 为格，取独立噪声层 `TOWER_SEED_LAYER = 4`，得到该格的塔顶占云带厚度的比例，夹在 `[TOWER_TOP_SHARE_MIN = 0.24, 1.0]`；
  - `volumeDensity` 里用 `towerCut = 1 − smoothstep(towerTop − 800 m, towerTop, altitudeM)` 乘进密度；
  - `puffMask = mix(valueMask, cellularMask, WORLEY_WEIGHT)`，`cellularMask` 来自反相 worley `1 − sqrt(d)`，阈值 `WORLEY_LOW = 0.16 / HIGH = 0.58`。
- **为什么改**：值噪声的等值面在 2–3 倍频后仍是"云絮"，没有明确团边界；塔高让同一片云有"底宽顶窄"的轮廓，而不是几层等厚切片。
- **影响**：`CloudField.kt`（常量、`Sampler.towerTopShare` / `worleyMask` / `puffMask` / `volumeDensity`）。
- **没覆盖的**：worley 遮罩没有做均值归一化，只能靠 `WORLEY_WEIGHT = 0.32` 折中；`WORLEY_WEIGHT = 0.55` 会把 `密度/包络` 中位数压到 0.254（见下）。

### 2.2 受光模型：多散射 + 高度环境光 + 相位（W2）

- **原来的设计**：`brightness = (0.30 + 0.70 × sunTransmittance) × mix(0.45, 1.0, facing) × day`。厚云顶被压到 0.30 的灰，云整体偏暗；且没有任何"云底比云顶更冷/更蓝"的暗示。
- **新的设计**（`CloudField.cloudLight(sunTransmittance, altitudeShare, sunDot, out)`）：

  ```
  beer    = max(T, 0.62 × T^0.22)          // 多散射地板
  phase   = clamp((0.74 + 2.3·HG(0.80) + 0.5·HG(−0.30)) / 0.79, 0.75, 1.35)
  sunTerm = min(beer × phase, 1.0)          // 峰值必须 ≤ 1
  ambient = mix(0.55, 1.0, altitudeShare)   // 蓝通道再加 0.18×(1 − altitudeShare)
  out     = 0.62 × sunTerm + 0.38 × ambient
  ```

- **为什么改**：单散射只能表达"厚 = 黑"，多云层叠加后云顶过暗、云底死灰；多散射地板抬住厚云，高度环境光把云底压凉，相位给出迎光侧的银边。
- **关键实现约束**：`sunTerm` 必须 `min(…, 1.0)`。不钳时薄云方向的系数可达 1.21，`CloudDomeShading` 的归一化亮度被 `coerceIn(0, 1)` 全部压成 1.0，云穹顶与云团同时读成"一片纯白"，`云底比云顶暗` 与 `云团明暗跨度` 两条锁会一起变红（2026-11-27 实测）。
- **影响**：`CloudField.kt`（常量与 `cloudLight` / `hgPhase`）、`CloudLayer.kt`（`compositeVolumeInto` 的累加权重）、`CloudPuffMesh.kt`（对比度标定）。
- **没覆盖的**：`powder` 项（`1 − exp(−d·90·σ)`）没有引入——本项目密度是 0–1 归一化而不是物理消光，直接套会出现"整片发白"；GPU 两档（`planetSurface.glsl` / `planetSurfaceLite.glsl`）**尚未镜像 W1/W2**，仍是旧公式。

### 2.3 云团对比度重标定

- **原来的设计**：`PUFF_CONTRAST_WHITE_AT = 0.74`、`GAIN = 1.67`，白点按旧分布（p10–p90 = 0.53–0.74）取。
- **新的设计**：`0.86` / `2.50`，按 W2 后的实测分布（p10–p90 = 0.667–0.838、p50 = 0.742）取。
- **为什么改**：W2 把分布整体上移后，旧白点让 p50 也贴近纯白，片间跨度掉到 0.087（判据 ≥ 0.20），云读成一层均匀的灰。
- **影响**：`CloudPuffMesh.kt` 两个常量与注释。
- **没覆盖的**：`CloudPuffMeshTest` 的钳位占比上限（≤ 25%）在新白点下仍有约 8% 贴纯白，属预期。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/petalwake-and-star-citizen-research.md` | W1 / W2 的状态从"候选"改成"已实现（JVM 已验证）"，补上实测分布与钳制约束 |
| `docs/index/files.md` | `CloudField.kt` / `CloudLayer.kt` / `CloudPuffMesh.kt` 三行补 W1 / W2 探针词 |
| `docs/index/symbols.md` / `symbols.json` | 重生成（新增 `cloudLight` / `hgPhase` / `towerTopShare` / `worleyMask`） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "*Cloud*"` | 103 例全部通过 | JVM 已验证 |
| `:app:testDebugUnitTest`（全量） | BUILD SUCCESSFUL，0 失败 | JVM 已验证 |
| `:app:assembleDebug` | BUILD SUCCESSFUL | JVM 已验证 |
| 亮度分布探针（临时用例，已删除） | `seed=23`、云量 0.7、仰角 3°–42°：p10 = 0.667 / p50 = 0.742 / p90 = 0.838 | JVM 已验证 |
| 模拟器（T3 地表，`surface world cloud on/off` 连拍 A/B） | 云团 `顶点=19129`、首片 `alpha=0.4475 可见=true`；整幅差 0.755 级 / 0.88% 像素；受影响像素净幅度 mean 85.2 / p90 143.0；云区亮度 p10 113.7 → p90 216.0（跨 102 级） | 模拟器已验证（通道与幅度） |
| 模拟器（W1/W2 的**形态**：塔高轮廓、迎光银边） | 云只占 0.88% 画面且集中在视野右侧，头姿固定、地表 Stage 不接受 `turn` / `sun phase`，无法判断 | 未验证（见 [BUG-0167](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) §19） |

## 5. 未决问题

1. **GPU 两档未镜像**：`planetSurface.glsl` / `planetSurfaceLite.glsl` 仍是旧受光公式，换绘制路径时云会跳色。需要按 `gpu-dual-path` 同步，或明确窗口档只用模拟器版。
2. **worley 权重偏低**：0.32 是为了不压稀整体密度，形状核的"圆润凸起"被削弱。正解是给 `cellularMask` 做均值归一化（除以其实测均值），保留形状强度而不改变平均云量。
3. **`CloudFieldParityTest` 文档口径过期**：探针正文写的判据区间是 `[0.40, 0.85]`，实际断言是 `0.30–0.85`，本次未改（不属本变更范围）。
4. **无模拟器画面取证**：塔高与相位是否真的在画面上读得出，需要 `emulator-screenshot` 连拍 A/B。
