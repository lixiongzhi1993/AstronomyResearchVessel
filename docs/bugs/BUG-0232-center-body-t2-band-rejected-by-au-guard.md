# BUG-0232：贴着恒星 / 黑洞停靠，舷窗里永远是"0 扇窗面"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-30 |
| 最后更新 | 2026-11-30 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（2026-11-30 模拟器黑洞视界停靠） |
| 影响模块 | `tablet/surface`（`SurfaceBandAssembly`）、`porthole`（T2 窗面接管） |
| 回归锁 | `SurfaceBandCenterBodyTest`（JVM，4 例） |
| 相关文档 | [BUG-0233](BUG-0233-center-body-far-field-not-suppressed-under-t2.md)、`docs/requirements/index.md` P2-B11 |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `窗面=0扇` | `PortholeEditorHost` 窗面诊断行的读数 |
| `曲壳带=关` | 同上，T2 曲壳带是否进带 |
| `天体=无` / `船位=无（不在行星系 / 无可见天体）` | 同上，归属判定 |
| 贴视界 / 贴星面 / 中心天体登陆 | 触发场景 |
| `SURFACE-BAND: 进入曲壳带` 从不出现 | 日志判据 |

**可观察的行为**：

- `bh` → `surface 5` → `landing start` 之后，`landing status` 是 `阶段=DOCKED 离地=5.000m 天体=BH-Test A`（降落链路完全正常），
  但窗外**没有** T2 窗面：`surface gpu status` 只打出判据行，`surfaceBandStatusText()` 返回 `null`；
  日志里没有 `SURFACE-BAND: 进入曲壳带`，也没有 `[RENDER] T2 窗面`。
- 同一现象在**恒星**上一样成立（`surface 5` 贴光球，同样 0 扇窗面）。

**不成立的行为**（用来排除误解）：

- 不是"窗被删了 / 房间没扫到"：`porthole list` 有 1 扇 `REAL` 窗，`room status` 相位 `READY`。
- 不是"接管门没等到贴图"：接管门根本没被调用（连 `T2=激活` 都没有）。
- 不是"黑窗口径不对"：`landing status` 的 `离地=5.000m` 与 `PlanetLanding.centerSurfaceRadiusAuOf` 一致。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器 6.2.1 / SDK 6.2.8 / 舱内 Stage |
| 前置 | 舷窗存在且已挂墙（`porthole list` 有 1 扇 REAL） |
| 步骤 | 1. `bh` 2. `surface 5` 3. `landing start` 4. `surface gpu` |
| 触发概率 | 必现（中心天体，恒星与黑洞都一样） |

## 3. 根因

**一句话**：`SurfaceBandAssembly.geometryOf` 用 **AU 平方** 当"是否在天体中心"的判据，
把一切贴着中心天体的船位都判成退化。

- 根因 A（`app/src/main/java/com/spacetraveler/tablet/surface/SurfaceBandAssembly.kt:geometryOf`）：

  ```kotlin
  // 修复前
  if (outward.lengthSquared() < 0.5) return null
  ```

  `outward` 是 `船位 − 天体中心`，单位是 **AU**。黑洞视界 `R_s ≈ 8.86 km ≈ 5.9 × 10⁻⁸ AU`，
  停在 5 m 上时 `|outward|² ≈ 3.5 × 10⁻¹⁵ ≪ 0.5` ⇒ 每次都被判成"船在原点、方向无意义"，
  `geometryOf` 返回 `null` ⇒ `widestGeometryOf` 拿不到几何 ⇒ T2 曲壳带根本进不去。
- 这不是"偶尔偏一点"：`0.5 AU²` 对应 **0.71 AU ≈ 1.06 亿 km** 的半径，任何"贴着中心天体"的
  船位都在这个球里。行星不受影响，因为行星的 `outward` 是相对行星中心算的（量级 AU 的百分之几）。

**为什么以前没发现**：中心天体登陆（`P2-B11`）是 2026-11-30 才第一次真跑通；
此前所有 T2 验证都在行星上做，判据对行星成立。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 判据换成**米**：`outward.length() * AstronomicalUnit.METERS_PER_AU > 1.0`，1 m 以内才算退化 | `SurfaceBandAssembly.kt` |
| 2 | 中心天体的接触半径改用 `PlanetLanding.centerSurfaceRadiusAuOf(...)`（黑洞 = 事件视界 `R_s`，不是远场 `3 R_s`） | 同上 |

**不变式**：

> 只要船与天体中心的距离 > 1 m，`geometryOf` 就必须返回非空几何；
> 中心天体的 `surfaceRadiusM` 必须与 `PlanetLanding.centerProfileOf(...).surfaceRadiusM` 逐位相同。

锁在 `SurfaceBandCenterBodyTest`：黑洞 / 恒星在 5 m 高处必须非空，只有原点才返回 `null`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `SurfaceBandCenterBodyTest` 4 例全绿 | `模拟器已验证`（JVM 侧） |
| 模拟器 logcat | 修复后 `SURFACE-BAND: 进入曲壳带 天体=BH-Test A 类型=黑洞 半角=81.43°`、`SURFACE-VIEW: 曲壳带窗面网格已建立`、`surface gpu status` → `T2=激活 画=43 接管=BH-Test A 窗1[图=有…四边形=可见]` | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 6. 复测清单

1. `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.surface.SurfaceBandCenterBodyTest"`
2. 模拟器：`bh` → `surface 5` → `landing start`，`logcat | Select-String "进入曲壳带"` 必须有一行 `天体=BH-Test A`。
3. `surface gpu` 必须打出 `T2=激活 … 窗1[图=有…四边形=可见]`。

## 7. 踩坑教训

- **量纲要写进判据的注释里**。这条 `0.5` 没写单位，读代码的人会以为是 0.5 m。
- 中心天体的 `outward` 天然极小（几公里在 AU 里是 10⁻⁸ 量级），任何"以 AU 为单位的绝对阈值"
  都会把它判成原点。凡是拿位置做"是否退化"的判据，先换到**米**。

如果只能留一句：**退化判据一律用米，不要用 AU。**
