# 修改报告：小行星带接舷窗渲染（阶段 2.4 小行星带部分）

- 日期：2026-11-18
- 触发：用户需求（阶段 2.4「星环 / 小行星带接渲染」）+ 用户拍板渲染方案「天球投影带」
- 影响面：需求 · 设计 · 代码（`universe` / `navigation` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
    10|| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 太阳系主带（2.1–3.3 AU）只有离线目录 `celestial/orbit/SolarSystemCatalog` 的 `BeltSpec`，未接渲染 | 主带接进舷窗：带内一圈圈同心轨道投影成天球上的**淡灰色带**，复用行星轨道线投影管线 | 用户 2026-11-18 选 `sky-band` 方案 |
| 2 | 设计 | （无带渲染） | 带画成 `ringCount` 圈同心轨道，亮度 = **径向密度 × 重合归一**，无行星就近高亮；颜色灰褐、明显暗于黄色导航线 | 正确处理「船穿进带内」+ 带是稀疏尘埃不是连续盘 |
| 3 | 设计 | `SystemOrbitRings` 的投影循环只服务行星轨道线 | 抽出共用 `projectRing`（采样 + 近弧细分 + 步长），行星线 `ringOf` 与小行星带 `beltRingOf` 复用同一份几何 | 消除重复，投影结果逐位不变 |

## 2. 每条变更的展开

### 2.1 authored 带规格（`universe/AsteroidBelt.kt`）

- `AsteroidBelt(innerAu, outerAu, ringCount, tint, halfWidthDegrees)`：主带 2.1–3.3 AU、24 圈。
    20|  - `radii`：`ringCount` 个半长轴从内缘到外缘**均分含端点**；端点圈密度为 0，起界桩作用。
  - `densityOf(radius)`：内外缘各 `EDGE_FADE_AU = 0.15` 内三次平滑渐隐，中间恒 1 —— 软边，
    避免天球投影里出现硬边亮线。
- `AsteroidBelts.beltOf(systemId)`：只有 `SolarSystem.ID` 有主带，生成系统不产带（与 `PlanetRings`
  同一条「带是 authored 数据」的口径）。**柯克伍德空隙与 2.5 AU 密度峰不建模**：一圈圈淡线上
  看不出起伏，只会让密度公式变复杂。

### 2.2 投影（`navigation/SystemOrbitRings.kt`）

- 新增 `beltPathsOf(belt, cruise, starStageDirection)`：与 `pathsOf` 同一套采样 / 投影 / 近弧细分，
    30|  差别只在亮度：
  - **重合归一**：船在带圈里面（`a ≥ 水平船距`）时该圈投成覆盖整圈的大圆、互相重合；
    归一系数 = `1 / 重合圈数`，**只算带自己的圈**（不把行星轨道线算进来，两者颜色不同，
    叠加不会把任一色通道裁到饱和）。与 `bandWeightOf` 同一思路。
  - **无行星就近高亮**：每一圈亮度 = `densityOf(a) × (覆盖整圈 ? 1/圈数 : 1)`，整圈均匀。
- 抽出 `projectRing(semiMajorAxisAu, azimuthRad, ...)`：把「自适应采样 + 采样点生成 + 近弧二分加密 +
  逐点最大相邻夹角」从 `ringOf` 里提出来，行星线与带圈共用。`ringOf` 行为逐位不变（
  `SystemOrbitRingsTest` 全过）。

### 2.3 组合根接线（`tablet/PortholeEditorHost.refreshOrbitRings`）

    40|- 行星轨道线算完后，若 `AsteroidBelts.beltOf(system.id)` 非空，把 `beltPathsOf` 的结果**追加**进
  同一批 `showOrbitRings` —— 带圈与行星线走同一套 6 组分组建网格 / 分帧首建 / 重建门控，
  不需要为带另开一条管线。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` | §2.4 与阶段表把「小行星带」标为已实施 |
    50|
## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `AsteroidBeltTest`（4 例） | 内外缘/圈数、径向密度软边（内升外降、中间恒 1、界外 0）、只有太阳系有带、线宽 ≤ 轨道线半宽（不被误判为锁定线）—— 全过 | 未验证（JVM 逻辑） |
| JVM 单测 `SystemAsteroidBeltTest`（6 例） | 一圈一条闭合线、带外看是太阳旁一小片（<6°）、船进带内时覆盖整圈的圈归一/未覆盖保持满亮、带外每圈亮度=径向密度、用带颜色与线宽、退化输入不崩 —— 全过 | 未验证（JVM 逻辑） |
| 全量单测 `:app:testDebugUnitTest` | 通过（新增 10 例无回归，`SystemOrbitRingsTest` 因 `ringOf` 抽取 `projectRing` 后仍全绿） | 未验证（JVM 逻辑） |
| 模拟器实拍小行星带画面 | **未做**：需摆位到太阳系巡航看带圈（`planet` / `nav` 摆到 2.1–3.3 AU 附近，`emulator-screenshot` 技能） | 未验证 |

## 5. 未决问题

- **小行星带画面尚未模拟器取证**：代码与 JVM 单测已落，但「带圈叠成黄道面一条淡灰带、穿进带内
  不裁剪、比黄色导航线明显更暗」需要巡航摆位截图。
- **圈数是"淡带"还是"一堆细线"**：24 圈、相邻圈天球角距约 1–3°，肉眼可分。若用户观感是「太稀、
  不像一条带」，可上调 `ringCount`（代价：顶点数线性涨，带内整圈时 24 圈 ≈ 1.2 万顶点，
  与 13 条行星轨道线的上限同量级）。
- **带与行星轨道线在黄道大圆上叠加**：两者各自归一（各合计亮度 ≈ 1 条线），叠加后黄道带最亮约
  `(0.61, 0.47, 0.16)`，未饱和；若真机观感过亮再谈合并归一。
