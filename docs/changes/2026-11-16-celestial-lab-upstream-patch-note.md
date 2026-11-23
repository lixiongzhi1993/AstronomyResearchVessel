# 上游补丁说明：`pre_dev_celestial_lab` 侧需要回灌的改动

- 日期：2026-11-16
- 对象：`E:\pico\labs\pre_dev_celestial_lab`（独立仓库）
- 方向：**父项目 → 子项目**（单向回灌，子项目**不**接入父仓库；见 ADR-0021 的拍板口径）
- 背景：[阶段 A](2026-11-16-celestial-lab-phase-a.md) 逐字迁入纯函数；
  [阶段 B](2026-11-16-celestial-lab-phase-b-replacement.md) 接外观渲染；
  [阶段 E](2026-11-16-celestial-lab-terrain-replacement.md) 接地形几何。
  为了让父项目满足"每帧分配预算"与"球形地表"两条约束，在父项目一侧做了下面三处**增量**改动，
  数学在默认参数下与子项目**逐位一致**。建议把它们原样回灌，避免两边的参考出图失去对照。

## 1. 新增：零分配采样入口（外观）

| 文件 | 增量 | 说明 |
| --- | --- | --- |
| `celestial/color/MutableLinearColor.kt` | 新类 | 双精度可变 RGB 容器（`set` / `mixToward` / `toLinearColor`） |
| `celestial/shading/SurfaceScratch.kt` | 新类 | 调用方自备的复用容器：`color` / `warp: DoubleArray(3)` / `isWater` |
| `celestial/shading/PlanetSurfaceShader.kt` | `sampleInto(appearance, noise, nx, ny, nz, detailFrequencyScale, scratch)` | 与 `sample` 同一个公式，只是写进 `scratch` |
| `celestial/noise/ValueNoise3.kt` | `warpInto(x, y, z, strength, scale, out)` | 与 `warp` 逐位一致，不新建 `DoubleVec3` |

**为什么必须回灌**：父项目 T2 每帧要算约 7 552 个纹素。`sample` 每个纹素新建
`SurfaceSample` + `LinearColor`，实测 **1 125 731 B/帧**，超出 64 KiB 预算 17 倍；
改用 `sampleInto` 后降到 **38 252 B/帧**。

**一致性要求**：`sampleInto` 与 `sample` 必须共用同一组私有函数（`rockySurfaceInto` /
`gasSurfaceInto` / `iceSurfaceInto`），`sample` 自己也只是"建对象再调 Into"。
父项目当前就是这样实现的，回灌时不要复制第二份公式。

## 2. 新增：`detailFrequencyScale`（近景细节频率缩放）

- 位置：`PlanetSurfaceShader.sample` / `sampleInto` 的参数（默认 `1.0`）。
- 语义：只缩放**细节噪声的坐标**（乘在 `detail` 那一层上），不动纬度带、不动调色板。
- 为什么需要：公式按"整颗星"标定，最粗的细节波长约 3.2 万 km。
  在 12 km 视距的舷窗里，这一层退化成常数（梯度 0 ⇒ 平涂）。
  父项目的换算：`detailFrequencyScale = COARSEST_DETAIL_WAVELENGTH_M / (4 × texelGroundM)`
  并夹在 `[1.0, 16384.0]`。
- 默认 1.0 时与子项目的参考出图逐位一致（父项目的确定性用例锁着这一点）。

## 3. 新增：`SurfaceTerrain` 的标量重载（地形）

- 位置：父项目 `celestial/terrain/SurfaceTerrain.kt`（迁入自子项目 `descent/DescentTerrain.kt`）。
- 增量：`heightMeters(x, y, z, footprintMeters)` 与 `moisture(x, y, z, footprintMeters)`，
  与向量版共用同一段循环体；用例 `标量版与向量版逐点一致` 逐位比对。
- 为什么：T2 的热循环不能每纹素建 `DoubleVec3`（同 §1 的分配问题）。

## 4. 修正：`landFraction` 把水位减了两次

- 子项目现状：`heightMeters` 返回 `height − seaLevelMeters`，
  而 `landFraction(seaLevelMeters)` 又拿返回值与 `seaLevelMeters` 比 ⇒ 阈值变成 `2 × 0.55σ`，
  实测陆地占比 **13.5%**，而设计（`P(h > 0) ≈ 29%`）是 29%。
- 父项目改法：签名改为 `landFraction(extraSeaLevelOffsetMeters: Double = 0.0)`，
  比较 `heightMeters(...) > extraSeaLevelOffsetMeters`（默认 0 = 基准海平面）。
- 建议：子项目按同样语义修正，并把 `landFraction()` 的期望值写进它自己的回归锁
  （父项目当前锁 `0.19..0.39`，种子 2026）。

## 5. 不建议回灌的东西

| 内容 | 原因 |
| --- | --- |
| 父项目的 `TerrainHeightField`（3σ → 米 的换算、`0.004 R` 振幅上界） | 这是"天体尺度/性能预算"层的约束，属于父项目 |
| 父项目的 `PlanetAppearanceSource`（预设映射） | 依赖父项目的天体分类 |
| 子项目的 `surface/SurfaceWorld.kt`（4 km 平面）与 `descent/` 渲染器 | 不迁入父项目（见阶段 E 报告 §2.1） |

## 6. 验证状态

- 父项目侧：全量单元测试 2 149 例 0 失败；零分配改动有独立用例
  （`SurfaceViewAllocationTest` 气巨每帧分配在预算内）。
- 子项目侧：**未验证**（本轮没有在子项目里跑它的用例，回灌后需要它自己重新出参考图）。
