# 修改报告：触地可达（解析高度场碰撞）· 地平线以上填大气 · 地平线判据单调性

- 日期：2026-11-03
- 触发：用户反馈（"飞船抵达天体表面时，再向四周查看应该看到的是地平线"）
- 影响面：需求 · 设计 · 代码（`surface` / `navigation` / `tablet`）
- 缺陷记录：[BUG-0015](../bugs/BUG-0015-touchdown-unreachable.md)

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 碰撞面 = `R + clearance`（`max(0.1% R, 100 km)`），即"防抖间隙" | 碰撞面 = `R + heightAt(方向)`，悬停 = 碰撞面 + 5 m（岩质行星） | 用户要求能到地表；`clearanceAu` 注释自述是防抖量 |
| 2 | 设计新增 | 单帧只判终点，跨帧位移不看 | 沿本帧位移 16 点扫掠，取**最小离地**，≤ 5 m 即触地 | 200 km/s × 16 ms = 3.2 km，最细地形八度 ≈ 2.5 km，单点会穿山 |
| 3 | 精度修正 | 行星中心与刷回距离走 Float（1 AU 处 ULP ≈ 9.1 km） | 判定链改 Double（`planetCentersLocalAuDouble` / `snapToDistanceAu` / `clampOutsideCruiseShellDouble`） | 5 m 判定无法在 9 km 噪声下成立 |
| 4 | 设计修正 | 未命中地面的像素 = 透明（露出黑底） | 有大气：地平线色 → 天顶压暗 35% 的渐变；无大气：保持透明（露星空） | 5 m 高时地平线低于水平 0.07°，朝前窗口上半必然未命中 |
| 5 | 缺陷修正 | `sinψ ≥ sinθ` 判命中，`ψ > 90°` 时反号 | 先判 `cosψ ≤ 0 → 未命中` | 三角判据只在 `[0°, 90°]` 单调 |
| 6 | 需求明确 | "地面 5 m clearance"只是常量 | 常量与分带门槛同源：`SurfaceContact.HOVER_ALTITUDE_M == SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M` | 避免两处各写一个 5 |
| 7 | 设计修正 | T2 窗面贴图从固定 60° 起接管 | 从**保角径上限**（由房间尺度算出，实测 27.7°）起接管；60° 仍作物理分带与升档锁 | T1 代理在 27.7° 后角径被壳深钳住，60° 前无画法可换 |

## 2. 每条变更的展开

### 2.1 碰撞面：从"防抖间隙"改成"解析高度场"

- **原来的设计**（`docs/design/landing-and-terrain.md` §7.2 之前）：表格写"`离地高 = altitudeM − heightAt(up)`，
  低于 `TOUCHDOWN_CLEARANCE_M` 就钳住"，但**实现**用的是 `SurfaceProximity.clearanceAu`：
  `max(0.1% R, 100 km)`，注释原文是"刷回时停在 R + clearance，避免贴在数学球面上抖"。
  于是承诺的判据与生效的判据是两套。
- **新的设计**：岩质行星每一帧做三步（`tablet/PortholeEditorHost.kt:applyProximity`）：

  1. `SurfaceContact.minimumAlong(上一帧船位, 本帧船位, ...)` —— 16 等距采样，
     每点算 `离地 = |船位 − 球心| − (表面半径 + heightAt(方向))`；
  2. 若 `最小离地 ≤ 5 m`：把船位按**最小离地那个采样点**的方向刷到 `表面半径 + h + 5 m`，
     速度归零，记 `contactAltitudeM` / `contactBodyLabel`，日志 `SURFACE-GATE: 触地悬停`；
  3. 否则不动（仍由 `clampOutsideCruiseShellDouble` 保证不进天体内部）。

  气巨 / 冰巨 / 恒星 / 黑洞**不走这条路径**：它们的"地表"是云顶与光球，没有高度场，
  仍用 `R + clearance` 的平均球面（见 §5 未覆盖）。
- **为什么改**：用户要"抵达天体表面"。原判据的两个后果都是硬伤：
  地球被挡在卡门线（100 km），而月球 / 火卫一的退出壳只有 84 km / 0.5 km，
  **100 km 地板比"天体占满视野"还高**，玩家在进入近域之前就被刷停。
- **影响**：`SurfaceContact.kt`（新）、`SurfaceProximity.kt`（新增三个 Double 入口）、
  `SystemSkyFromCruise.kt`（新增 `planetCentersLocalAuDouble`）、`PortholeEditorHost.kt`（组合根）。
  `SurfaceBand` 的 5 m 门槛**第一次有调用方**。
- **没覆盖的**：不抬升、不截断水平位移（§7.2 的后两行）。现在是"到 5 m 悬停、速度归零"，
  贴着陡坡斜飞会停在坡前而不是沿坡爬升；`TerrainStreamer` / T3 分块几何仍未接线，
  所以"贴地后看到的是 T2 窗面贴图"，不是真几何。

### 2.2 地平线以上：从"透明"改成"大气渐变"

- **原来的设计**：`SurfaceViewRasterizer` 未命中地面就不写像素 → 露出黑底/星空。
  在 100–300 km 高空没问题（地平线离窗口下缘很远，整个窗口都命中地表）。
- **新的设计**：`SurfaceViewPainter.skyColorInto`（新方法）：
  `k = clamp(asin(rayY) / 90°)`，地平线向上插值：

  ```kotlin
  val horizon = SurfaceColorizer.horizonColor(hasAtmosphere)   // 地平线色
  val zenith = horizon * SKY_ZENITH_DARKEN                     // 0.35f
  ```

  有大气 → 写渐变；无大气 → 返回 false（保持透明，露星空）。
- **为什么改**：5 m 高时数学地平线在水平线下 **0.07°**（`arcsin(R/(R+5))`），
  朝前的窗口只要 FOV > 0.14° 就必然有像素越过地平线。不填就是一片黑。
- **影响**：`SurfaceView.kt`（接口 + 光栅化分支）、`TerrainSurfacePainter.kt`（实现）。
  新增 `TerrainSkyFillTest`（3 例）锁住"下半命中、上半填天、无大气透明"。
- **没覆盖的**：太阳位置、云、大气散射的**方向性**（现在是"地平线色 → 天顶压暗"的两点插值）。
  星空天体位置不变，因为天空填充只覆盖"未命中地面"的像素。

### 2.3 地平线判据：补 `cosψ ≤ 0`

- **原来的设计**（`SurfaceRaycast.hitInto`）：`sin²ψ ≥ sin²θ` ⇒ 命中（`cosψ = dot(ray, up)`）。
- **新的设计**：`cosψ ≤ 0` 直接返回未命中，再走原判据。
- **为什么改**：`sin²ψ` 在 `ψ ∈ [0°, 180°]` 关于 90° 对称，`ψ = 120°` 的射线（朝上偏后）
  会算成 `sin²ψ = 0.75`，若 `sin²θ ≤ 0.75` 就被判成"命中地表"。
- **影响**：`SurfaceView.kt`；`SurfaceRaycastTest` 12 例全部仍通过。
- **没覆盖的**：掠射角的地形遮挡（只判球面 + 高度场，没有沿视线的高度场步进）。

### 2.4 T1 / T2 之间的视觉缝隙：接管阈值改成"保角径上限"

- **原来的设计**：T1 球面代理负责 12°–60°，T2 窗面贴图从 60° 起。
- **实际发生的**：T1 的球心必须留在天球壳里（`10 m × 0.90 = 9 m`），保角径要求
  `d_c = c/(1−sinθ)`，`c = 眼到窗 4.47 m + 0.35 m`，于是
  `sinθ ≤ 1 − 4.82/9 = 0.4644` → **θ ≤ 27.7°**。
  超过它，`placementOf` 只能停在 9 m 并回收半径 —— 玩家看到"天体不再变大、只有花纹在变"
  直到 60° 才换画法。这就是 27.7°–60° 的缝隙（模拟器日志里"渲染角径 27.7°"就是它）。
- **新的设计**：
  - `CelestialDepthCompression.maxFaithfulHalfAngleDeg(minEyeClearanceM, maxRenderDistanceM)`：
    纯函数，由 `sinθ ≤ 1 − c/d_max` 反解保真上限；
  - `PortholeSpace.surfaceShellHandoverDeg()`：把房间尺度代入，夹在 `[12°, 60°]`；
  - `PortholeEditorHost.advanceSurfaceShellBand` 用它作**进入**阈值（退出仍是 −2° 回滞）；
  - `PortholeSpace.surfaceViewBodyLabel`：T2 接管的天体不再建 T1 代理、也不退回 impostor
    （否则窗里会同时出现"贴图地表 + 一颗远处的贴片行星"）。
- **为什么不用"放大天球壳"**：壳半径 10 m → 60 m 会把星点/深空/星尘的视差全部重标，
  且 Portal 远平面与 60 km 深度精度（V3）还没验。改画法只动一个阈值，风险小得多。
- **为什么不改 `T1_T2_BOUNDARY_DEG`**：它同时是 `SurfaceProximity` 的"解锁升档"判据（60°）。
  渲染接管与玩法锁是两件事，混用会得到"还没铺满视野就允许升档"。
- **影响**：`CelestialDepthCompression.kt`、`PortholeSpace.kt`、`PortholeEditorHost.kt`；
  `CelestialDepthCompressionTest` 新增 3 例（27.68° 实测值、超限角径回收、退化分支）。
- **没覆盖的**：接管瞬间是"3D 球 → 窗面贴图"的换画法，两者窗口内几何等价，
  但边缘光照与大气收边可能有一帧差异；模拟器人眼确认前按 `未验证` 处理。
  真正消除缝隙的是 T3 分块几何（S5），不是这个阈值。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §7.2 | 换成"现行实现"：`SurfaceContact`、16 点扫掠、5 m、Double 链路；标明气巨/恒星仍走平均球面 |
| `docs/design/landing-and-terrain.md` §10 表 S6 | 状态改 🔶，写清"触地可达已实现、抬升/截断未做" |
| `docs/design/landing-and-terrain.md` §10.2 | 补"接管阈值 = 保角径上限（实测 27.7°）、T2 接管的天体不再画 T1 代理" |
| `docs/bugs/README.md` | 症状表 + 索引表各加 BUG-0015 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SurfaceContactTest` | 1 AU 尺度 +6 m / +4 m 可分辨；向下 1 km 的位移能被扫掠捕获；水平位移不误报；悬停距离 = 5 m | JVM 已验证 |
| `TerrainSkyFillTest` | 5 m 高、水平窗口：下半命中地面、上半填天空、越上越暗；无大气天体保持透明 | JVM 已验证 |
| `SurfaceRaycastTest` | 加 `cosψ ≤ 0` 后原 12 例全绿 | JVM 已验证 |
| 全量单测 | 98 套件 / 0 失败 | JVM 已验证 |
| 高度表推算 | 地球 309 km → 5 m：满推亚光速 **2.3 s**；木星（云顶 17.8 s）；太阳（167 s） | JVM 已验证（算术，未经模拟器） |

**未验证**：模拟器人眼（贴地后画面观感）、真机（帧率与 Portal 远平面）。

## 5. 未决问题

- **气巨 / 冰巨 / 恒星仍然 100 km 空气墙**（地球已可达，木星不行）。云顶没有高度场，
  要么给气巨一个"名义云顶高度波动"的解析函数，要么单独把它的 `clearanceAu` 地板改小。
  需要拍板：**气巨允不允许"停进云层"**。
- **小天体（月球 / 火卫一）仍不可达**：`clearanceAu` 的 100 km 地板大于它们的退出壳，
  结论同上，需要单独一条"小天体间距"策略。
- **T3 分块几何未接线**：贴地后仍是 T2 窗面贴图（一张曲面图），
  所以"地平线附近没有近景起伏"。这是下一个阶段（S5 流式 + T3）的内容。
