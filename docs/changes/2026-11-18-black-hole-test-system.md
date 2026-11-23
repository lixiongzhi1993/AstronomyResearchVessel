# 修改报告：外部黑洞测试行星系（阶段 3）

- 日期：2026-11-18
- 触发：用户需求（阶段 3「在太阳系不远的位置构建一个以黑洞为中心、中子星/矮星为轨道天体的测试小行星系」）+ 用户拍板 `debug_near` 方案（调试直达 + 摆近太阳系）
- 影响面：需求 · 设计 · 代码（`universe` / `navigation` / `debug` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 黑洞 / 中子星只能作**中心天体**（`SystemCenterKind`），`Planet`（有反照率、可着陆、R⊕）与 `Moon`（绕母行星转）都无法表达"绕中心天体转的致密残骸" | 新增 `CompanionBody`（绕转致密残骸）+ `PlanetarySystem.companions`；新增 `SystemCenterKind.WHITE_DWARF`（白矮星） | 用户 2026-11-18 |
| 2 | 需求新增 | 无 authored 黑洞行星系 | 新增 `BlackHoleTestSystem`：黑洞中心（10 M☉ 母星 → 3 M☉ 残骸）+ 中子星 0.5 AU + 白矮星 2.0 AU 绕转 | 用户 2026-11-18 |
| 3 | 需求新增 | 调试指令没有黑洞直达入口 | 新增 `bh` / `blackhole` 指令 → `DebugCommand.ArriveBlackHoleTest` | 用户拍板 `debug_near` |
| 4 | 设计 | （伴生天体渲染没有先例） | 伴生天体**自发光**（无昼夜相位方向）、黑体温度着色、按**物理半径**画点；调试直达用 `SystemSkyFromCruise.bodiesOf`（不是 `SystemSkyLayout`） | 实测几何（黑洞抵近距离 ~110 km 会把 0.5–2 AU 伴星吹成 60°） |
| 5 | 设计 | `WHITE_DWARF` 无渲染/目标/表面映射 | 白矮星映射到 `SkyBodyKind` / `WarpTargetKind` / `CenterBodySurfaceStyle.SMOOTH_COMPACT`（0 米粒、0 黑子、无日珥） | 用户 2026-11-18 |

## 2. 每条变更的展开

### 2.1 数据模型：`CompanionBody` + `WHITE_DWARF`

- **原来的实现**：`PlanetarySystem` 只有 `star` / `planets` / `moons` / `centerKind`。`Planet` 携带反照率、大气/地壳、可着陆语义，半径单位 R⊕；`Moon` 绕母行星转。二者都表达不了"绕中心天体转、公里级半径、自发光、不可着陆"的致密残骸。
- **新的实现**：
  - `universe/SystemCenter.kt`：新增 `SystemCenterKind.WHITE_DWARF`（`M = 0.6 M☉`、`R = 7 000 km ≈ 0.01 R☉ ≈ R⊕`、`T = 12 000 K`，DA 型）。白矮星**不进程序化抽样**（`SystemCenterKind.sample` 只产恒星 / 中子星 / 黑洞），只用于 authored 系统。
  - `universe/PlanetarySystem.kt`：新增数据类 `CompanionBody(name, kind, semiMajorAxisAu, massSolar)`，派生 `radiusSolar` / `temperatureK` / `luminositySolar`（全部来自 `kind`，不共享、不伪造）；`PlanetarySystem` 新增 `val companions: List<CompanionBody> = emptyList()`；`summary()` 在 `companions` 非空时输出伴生类型（`黑洞 · 中子星 · 白矮星`），而不是"0 颗行星"。
- **为什么改**：用户明确要「黑洞为中心、中子星、矮星为轨道天体」。把致密残骸硬塞进 `PlanetKind` 会污染表面绘制、高度场、反照率公式与着陆状态机（`modular-decoupling.mdc`：只为已出现的第二个实现抽类型，而不是给旧类型加分支）。
- **影响**：`universe/SystemCenter.kt`、`PlanetarySystem.kt`、`SkyBody.kt`、`WarpTarget.kt`、`CenterBodySurface.kt`。
- **没覆盖的**：伴生天体不参与程序化系统生成；`CompanionBody` 目前只承载中子星 / 白矮星，不承载"伴生行星"（那仍是 `Planet` 的职责）。

### 2.2 渲染：伴生天体是自发光光点

- **原来的实现**：窗外天体只有中心天体（恒星 / 中子星 / 黑洞）与行星 / 卫星；行星的亮面由 `sunDirectionStage`（中心天体方向）决定昼夜相位。
- **新的实现**：
  - `universe/SkyBody.kt`：`SkyBodyKind.WHITE_DWARF`（`isSystemCenter = true`），`centerKindToSkyBodyKind` 补白矮星分支。
  - `universe/CenterBodySurface.kt`：白矮星 → `SMOOTH_COMPACT`（简并电子气表面：0 米粒、0 黑子、无日珥）。
  - `navigation/SystemSkyFromCruise.kt` 与 `universe/SystemSkyLayout.kt`：把 `system.companions` 摊成 `SkyBody`，用确定性方位角 `companionAzimuthRadians` 摆进黄道面、`sunDirectionStage = null`（自发光、无相位）、颜色由黑体温度 `kelvinToRgb(companion.temperatureK)`、角半径用物理半径 `asin(R/d)`。
  - `universe/VirtualDesignation.kt`：`companionNameOf` / `companionLetterOf`（`B` / `C`…，`A` 留给中心天体）。
- **为什么这样画**：伴生天体自己在发光，不能复用"被中心天体照亮"的相位；它们的物理角径在 AU 距离下天然是点，不参与 14° 到站引导球。
- **影响**：`SystemSkyFromCruise.kt`、`SystemSkyLayout.kt`、`VirtualDesignation.kt`。

### 2.3 目标与锁定：可锁定、不可着陆

- `universe/SystemBodyTargets.kt`：`system.companions` 摊成 `WarpTarget`（`centerKindToTargetKind(companion.kind)` + `companion.semiMajorAxisAu` 作 `orbitalRadiusAu`）。
- `universe/WarpTarget.kt`：新增 `WarpTargetKind.WHITE_DWARF("白矮星")`，`isCelestialBody = true`、`isSystemCenter = true`、`isPlanetLike = false`（不可着陆、无轨道线、可在 HUD 列表列出）。
- 三个穷尽 `when (kind)` 更新：`GalacticSkyLayout.kt`、`WarpLanding.kt`、`WarpTargeting.kt` 处理 `WarpTargetKind.WHITE_DWARF`（归入既有星体分支 `STAR / BLACK_HOLE / NEUTRON_STAR / WHITE_DWARF / PLANET / DWARF_PLANET / MOON`）。

### 2.4 authored 测试床与调试直达

- `universe/BlackHoleTestSystem.kt`：`BlackHoleTestSystem.SYSTEM`（`id = "BH-Test"`，`centerKind = BLACK_HOLE`，母星 10 M☉、`starClass = B`，残留 3 M☉；伴生：中子星 `BH-Test B` @ 0.5 AU、白矮星 `BH-Test C` @ 2.0 AU；`virtual = false`）。
- `debug/command/DebugCommand.kt` + `DebugCommandParser.kt`：新增 `ArriveBlackHoleTest`，动词 `bh` / `blackhole`。
- `tablet/PortholeEditorHost.kt`：`installDebugBlackHoleTest()` —— 船位 = `SystemSkyLayout.arrivalDistanceAu(system)`（按中心半径反解 14°），档位超巡，层级写 `BH-Test`；**关键**：摊开用 `SystemSkyFromCruise.bodiesOf` 而不是 `SystemSkyLayout.bodiesOf`，否则黑洞 ~110 km 抵近距离会把 0.5 / 2.0 AU 的伴星算成 60° 大圆盘（见 §2.4 理由）。
- **为什么用 `SystemSkyFromCruise`**：`SystemSkyLayout` 把所有天体角半径按"到中心天体的距离"反算，且行星按排序等分角距——两者在黑洞系统里都失真。`SystemSkyFromCruise` 用真实半长轴摆位 + 物理角径，黑洞按 ~14° 画真球、伴星在 AU 外自然成点。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/glossary.md` | §7 中心天体补「白矮星」；新增「伴生天体」（`CompanionBody`）一条 |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` | §2.5 与阶段表把「黑洞测试行星系」标为已实施 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `BlackHoleTestSystemTest`（8 例） | 中心是黑洞且残留 3 M☉；伴生按序为中子星 / 白矮星；伴生物理量来自各自类型且半长轴递增；summary 用伴生类型；白矮星 → 渲染/目标映射；窗外伴生是自发光点且不被放大；伴生可锁定不可着陆；伴生命名走 B/C 惯例 —— 全过 | 未验证（JVM 逻辑） |
| JVM 单测 `SystemCenterTest`（白矮星 2 例）+ `CenterBodySurfaceTest`（白矮星 1 例）+ `DebugCommandParserTest`（`bh` 1 例） | 白矮星半径/温度/光度是简并残骸量级；白矮星是 `SMOOTH_COMPACT` 且无日珥；`bh` / `blackhole` 解析且不接受参数 —— 全过 | 未验证（JVM 逻辑） |
| 全量单测 `:app:testDebugUnitTest` | 通过（新增 12 例无回归） | 未验证（JVM 逻辑） |
| 模拟器实拍黑洞测试系统 | 2026-11-18 `bh` 直达后连拍取证（`.tmp-shots/2026-11-18-tour/space-blackhole.png`）：舷窗区（实测 x 321–2063 / y 618–1709，占画幅 28%）里 13% 像素亮度 < 30、7% > 200，呈「中央致密暗区 + 边缘亮环」；伴随的天体在窗外为小光点。**只证明"画出来了 + 构图符合预期"，不证明观感与帧率** | 模拟器已验证（像素统计） |

## 5. 未决问题

- **「摆近太阳系（几光年内）」未落到数据**：`debug_near` 方案原文是「authored 测试床，只由 debug 指令跳转，不进星图/不污染真实导航；船位初值摆在太阳系附近（几光年内）体现「不远」」。本轮只实现了前半句（`bh` 直达超巡）；「测试床在银河系内位于太阳系几光年外」这个**位置坐标**没有写进任何星表 / 星系结构（因为它不进星图）。若要在 `bh` 系统的银河背景里体现"离太阳系几光年"（比如背景恒星 / 深空与太阳系邻域一致），需要单独决定银河背景从哪取，本轮未做。
- **伴星只是光点、没有近景**：`bh` 只摆到黑洞到站距（14°），中子星 / 白矮星在 0.5 / 2.0 AU 上只是窗外光点，没有「抵近看伴星」的调试入口。要验伴星的圆面 / 白矮星平滑高温面，得另加一条调试指令（例如 `bh <伴星下标> <半角>`），本轮不做。
- **白矮星只用于 authored**：`SystemCenterKind.sample` 不产白矮星中心。若将来想让程序化系统也能抽到白矮星（作中心或伴生），需要先决定它在 `COMPACT_CENTER_SHARE` 里的占比，本轮不动。
