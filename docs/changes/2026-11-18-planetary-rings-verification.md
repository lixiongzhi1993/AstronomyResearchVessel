# 修改报告：土星/天王星星环接舷窗渲染（阶段 2.4 星环部分）

- 日期：2026-11-18
- 触发：用户需求（阶段 2.4「星环 / 小行星带接渲染」）
- 影响面：需求 · 设计 · 代码（`surface` / `universe` / `celestial`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 土星 / 天王星只有球面代理（条带壳），没有星环；`celestial/ring` 的环分布模型未接渲染 | 土星 / 天王星在 T1 带内、行星升格为球面代理时，同步挂一圈**星环代理**（扁平环面，`RingSampler` 径向剖面 + 受光烘进顶点 RGBA） | 用户 2026-11-18 |
| 2 | 需求新增 | 有环行星的环数据只存在于离线目录 `celestial/orbit/SolarSystemCatalog` | 新增 authored 环来源 `universe/PlanetRings`：土星 = `RingPresets("saturn")`，天王星 = 内联窄暗环（NASA Uranus Fact Sheet 量级）；其余行星无环 | 用户 2026-11-18 |
| 3 | 设计 | 环与球面代理用同一份天球姿态 / 位置 / 缩放 | 环是球面代理的**姊妹实体**，挂在同一天球根、进同一 `rotatingEntities`，乘同一个 `radiusM`；材质独立为 `TRANSPARENT`（半透明尘层，覆盖率烘在顶点 alpha） | `gpu-dual-path.mdc` 模拟器版（网格 + 顶点色） |

## 2. 每条变更的展开

### 2.1 星环代理网格（`surface/RingProxy.kt`）

- **做法**：`RingProxy.build(system, sunDirection)` 生成一张**扁平环面**（径向 64 段 × 角向 96 段），
  半径用行星半径倍数（与 `SphereProxy` 的单位球同源）。每个顶点采样 `RingSampler.density`
  （环纹 / 团块 / 边缘淡出）× 环带不透明度 × 反照率 × `RingSampler.sunLight`（入射角 + 行星投影），
  烘成顶点 RGBA（alpha = 覆盖率，封顶 1）。**不搬** `RingOptics` 的逐像素体积积分（那是子项目
  离屏路径，一体机跑不动，见 ADR-0021 阶段 D）。
- **单位约定**：网格在行星半径单位里建；集成时与球面代理同一位置、乘同一 `radiusM`，
  环内缘 1.24 R 自然落在球面之外。
- **首版取舍**：单面（+pole 可见）；不做自转轴倾角（环面法线恒 = 行星代理的纬向带轴）。

### 2.2 SDK 适配（`surface/adapter/RingProxyAdapter.kt`）

- `createRingMeshModel` / `createRingResource`（`MeshResource.createWithMeshModel` + 立方体包围盒，取各轴最大范围留 5% 余量）、
  `createRingMaterial`（`UnlitMaterial(BlendingMode.TRANSPARENT)`，基色白 + 关色调映射 —— 与球面代理同两条硬要求）。

### 2.3 有环行星映射（`universe/PlanetRings.kt`）

- `ringSystemOf(planetName, seed)`：土星 → `RingPresets.create("saturn", seed)`（C/B/A/F 环 + 卡西尼缝）；
  天王星 → 内联窄暗环（α/β、γ/δ、ε 三组，半径 1.72–2.03 R，反照率 0.18–0.22，纯尘埃无陨石）。
- 其余行星（含木星、海王星）返回 `null`：它们的真实环是微弱尘埃环，不值得建模（与
  `celestial-generation-params.md`「程序化行星系不抽环」口径一致）。

### 2.4 组合根接线（`PortholeSpace.updatePlanetSphereProxies`）

- 行星升格球面代理的同一步，若 `PlanetRings.ringSystemOf(...)` 非空，建/复用星环实体：
  - 网格缓存 `planetRingMeshes`（key = `行星名#太阳方向量化键`，与球面代理共用 `quantizedSunDirectionKey`）。
  - 实体 `planetRings[label]`（世界级一份，挂在 `SharedUniverseWorld`），Transform 每帧与球面代理写同一 `local` / `radiusM`。
  - 可见性与行星代理同步（离开注视锥一起藏）；`clearPlanetSphereProxies` / `dispose` 同步释放。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` | §2.4 阶段表把「星环」标为已实施（小行星带仍待做） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `RingProxyTest`（5 例） | 环面规模（6 240 顶点 / 12 288 三角形）、顶点落 [内缘,外缘]、卡西尼缝 alpha≈0 而 B 环 alpha>0、行星影子压暗背光侧、垂直受光>掠射 —— 全过 | 未验证（JVM 逻辑） |
| JVM 单测 `PlanetRingsTest`（4 例） | 有环行星名 = {土星, 天王星}、无环行星返回空、天王星窄暗尘埃环半径 1.72–2.03 R —— 全过 | 未验证（JVM 逻辑） |
| 全量单测 `:app:testDebugUnitTest` | 通过（新增 9 例无回归） | 未验证（JVM 逻辑） |
| 模拟器实拍星环画面 | **仍未拍到环**（2026-11-18 试过）：`planet 60 6` / `planet 60 7` 取景时行星圆面半径 60° 远大于舷窗半视场（±7.5°×±5.0°，实测依据见 [2026-11-17 slice-h 报告](2026-11-17-slice-h-haze-curve-and-sky-band.md) §2.2），窗内只有条纹球面，环带（1.24–2.3 R）整圈落在窗框之外。舷窗区像素 RGB 均值土星 (99,80,63)、天王星 (72,107,118)，可证明球面代理与配色正确，**不能**证明环存在 | 未验证（环）· 模拟器已验证（球面） |

## 5. 未决问题

- **星环画面尚未模拟器取证，且不能靠「调小半角」解决**：环只在 T1 球面代理路径里建
  （`updatePlanetSphereProxies` 里 `halfAngleDegrees < T0_T1_BOUNDARY_DEG(12°)` 直接 `return`），
  而 12° 半径的圆面已经把整扇窗（±7.5°）铺满 ⇒ 窗内看不到行星边缘，也就看不到环。
  可试的取景办法是**偏心**：摆位后 `turn` 让行星偏离窗轴约一个角半径（12–20°），
  窗孔才覆盖 4.5°–19.5° 的角距区间，环的内缘（土星 1.24 R ⇒ 约 15°）才会扫过窗面。
  本轮未做这一步，因此「环套在赤道面、透明度正确、卡西尼缝可见」三条都还是 `未验证`。
- **自转轴倾角未做**：首版环面法线 = 行星代理纬向带轴（土星真实倾角 26.7°、天王星 97.8° 未表达）。
- **小行星带（阶段 2.4 另一半）**：本报告只覆盖「星环」；小行星带是另一类视觉（AU 尺度、稀疏分布），
  渲染方案（天球投影带 / 粒子盘 / 复用 Ceres）需先与用户对齐再动手。
