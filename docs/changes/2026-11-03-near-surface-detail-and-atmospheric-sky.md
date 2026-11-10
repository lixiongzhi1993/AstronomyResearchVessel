# 修改报告：近景纹理走开源噪声 · 贴地天空走太阳盘与云层

- 日期：2026-11-03
- 触发：用户反馈「近景纹理不要自研，当前效果不佳，需要参考开源项目。太阳盘 + 天空方向性，云 / 雾层由你参考行业论文和方案，借鉴开源项目代码实现」
- 影响面：需求 · 设计 · 代码（`surface` · `math/vendor`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 近景 `surfaceTexture` 自研带限 fBm | FastNoiseLite OpenSimplex2 DomainWarp + Ridged（MIT） | 用户 2026-11-03；ADR-0002 §4 |
| 2 | 设计修正 | 天空 = 地平线→天顶两点渐变 | `AtmosphericSky`：太阳盘 + Rayleigh/Mie + 卷云/积云 | 用户；Nishita 1993；opengl_sky MIT |
| 3 | 设计修正 | ADR-0013「三样程序化」含自研纹理 | 明确**禁止**自研替代；许可指针落到 SOURCE | 同上 |

## 2. 每条变更的展开

### 2.1 近景纹理换成 FastNoiseLite

- **原来的设计**：`TerrainSurfacePainter.surfaceTexture` 用自研 `SeededNoise.bandLimitedFbm`（约 12 层），只乘 albedo。
- **新的设计**：`NearSurfaceDetail` 调用 vendored `math/vendor/FastNoiseLite.java`（MIT，保留原版权）：DomainWarpIndependent + Ridged；纹素地距 8–400 m 对数淡出；仍只改颜色，高度场不动。
- **为什么改**：用户判定自研近景效果不佳，且 ADR-0002 已指定地表噪声底走 FastNoiseLite。
- **影响**：删除 painter 内自研 `surfaceTexture`；新增 `NearSurfaceDetail.kt` + vendor；高度/碰撞路径不变。
- **没覆盖的**：气巨 `GasGiantSurfacePainter` 仍用 `SeededNoise`（云带语义不同，本次不改）。

### 2.2 太阳盘 + 方向性天空 + 云雾

- **原来的设计**：`skyColorInto` 按仰角做地平线色→天顶×0.35 线性插值，无太阳方位、无云。
- **新的设计**：`AtmosphericSky.sampleInto`（CPU）：Nishita 相位式 + opengl_sky 的 Br/Bm/g/nitrogen 消光与 cirrus/cumulus fBm；太阳角半径 0.267° 叠加强核心；坐标系天顶 = −球心。
- **为什么改**：用户明确要求太阳盘、方向性与云/雾，并要求借鉴开源（禁 GPL / SpaceEngine）。
- **影响**：`TerrainSurfacePainter.skyColorInto` 改调 `AtmosphericSky`；无大气仍返回 false。
- **没覆盖的**：无风动画（`CLOUD_PHASE` 固定）；不做体积雾几何；不做自定义 GLSL。

### 2.3 文档与许可留痕

- `math/vendor/{SOURCE.md,LICENSE}`、`surface/SOURCE-atmospheric-sky.md`
- ADR-0013 §2、`landing-and-terrain.md` T2 表与模块列表同步

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0013-near-ground-world-stages.md` | §2 改为开源移植路径 |
| `docs/design/landing-and-terrain.md` | T2 天空/近景行 + 模块树 |
| `docs/changes/README.md` | 本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `NearSurfaceDetailTest` · `AtmosphericSkyTest` · `TerrainSkyFillTest` · `HorizonAntialiasTest` · `SurfaceViewPreviewTest` · `SurfaceViewAllocationTest`（24 条） | 全过；含 5 m / 50 m 预览 PNG | `模拟器已验证`（JVM 单测） |
| 离线 PNG `artifacts/t2/horizon-5m-earth.png` · `terrestrial-5m.png` | 已写出，待人眼看太阳盘与近景脊线 | `未验证`（人眼） |

## 5. 未决问题

- 气巨近景是否也迁到 FastNoiseLite：本次不改，待单独判定。
- 云层相位是否跟会话时间推进：未做，需要产品点头再接线。
