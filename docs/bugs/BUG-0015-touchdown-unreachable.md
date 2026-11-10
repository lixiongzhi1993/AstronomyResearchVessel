# BUG-0015：飞不到地表 —— 撞停被挡在 100 km 高空，T3 / T4 永远进不去

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `surface`（碰撞）/ `navigation`（船位精度）/ `tablet`（组合根） |
| 回归锁 | `SurfaceContactTest` · `TerrainSkyFillTest` · `SurfaceRaycastTest` |
| 相关文档 | [landing-and-terrain.md §7.2](../design/landing-and-terrain.md) · [修改报告](../changes/2026-11-03-touchdown-reachable-and-sky-fill.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「飞船抵达天体表面时，再向四周查看应该看到的是地平线，而不是弧度很大的星球边界圆弧。」

| 关键词 | 说明 |
| --- | --- |
| `抵达天体表面` / `贴地` / `落地` | 玩家以为已经贴到地表 |
| `100 km` / `clearance` / `撞停` | 日志与常量名 |
| `T3 地形带` / `T4 落地` / `TOUCHDOWN_ALTITUDE_M` | 分带名 |
| `SURFACE-GATE: 亚光速撞停` | 旧日志串（本 bug 期间唯一能看到的接触证据） |

**可观察的行为**：

- 地球：被强制退出超巡后约 2.3 s，位置停在 **100 km 高**（卡门线），窗外是一整片贴图地表，
  但**既看不到真正的近景地形，也永远到不了 5 m**；
- 月球 / 谷神星 / 火卫一：`clearance = 100 km` 的**地板**大于退出壳高度（84.3 km / 22.8 km / 0.5 km），
  所以**还没到"天体占满视野"就先被刷停**；火卫一半角最多 5.7°，连 T1 都进不去；
- 日志里 `SURFACE-GATE` 只会出现"亚光速撞停"，从不出现任何 T3 / T4 字样。

**不成立的行为**：

- 不是"速度归零失效"（那是 [BUG-0007](BUG-0007-sublight-brake-noop.md)，已修，速度确实归零了）；
- 不是"T2 地平线算错"（射线–球面求交是对的，实测地平线在窗口里是直的，见第 5 节）；
- 不是"没加载地形"（`TerrainChunkMeshBuilder` 存在，只是没人调用）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM 可算（高度 / 时间），人眼验收需模拟器 |
| 前置 | 任意岩质行星（地球最典型）；任意档位；进入 72.5° 退出壳后持续向下 |
| 步骤 | 1. 超巡飞向地球 2. 被强制降到亚光速 3. 满推继续下降 4. 看停止高度 |
| 触发概率 | 必现（判据是纯几何） |

## 3. 根因

**一句话**：**防抖间隙 `clearanceAu` 被当成了碰撞面**，而它有一个 100 km 的地板；
真正的地表（`R + heightAt(方向) + 5 m`）从来没有参与过判定。

- 根因 A（`surface/SurfaceProximity.kt:clearanceAu`）：
  `clearanceAu = max(0.1% R, 100 km)` 的注释写明它是"刷回时停在 R + clearance，避免贴在数学球面上抖"，
  即**防抖量**；但 `shouldSnapToSurface` 直接用它当"是否已穿入表面"的判据。
- 根因 B（`tablet/PortholeEditorHost.kt:applyProximity`）：
  岩质行星与气巨 / 恒星走同一条平均球面路径，没有把 `TerrainHeightField` 接进碰撞；
  `SurfaceContact` / `TerrainChunkMeshBuilder` / `SurfaceBandSelector` 全都没有组合根调用。
- 根因 C（`navigation/SystemSkyFromCruise.planetCentersLocalAu`）：
  行星中心返回 `Vec3`（Float）。在 1 AU 处 Float 的 ULP 约 **9 km**，
  所以即使把门槛改成 5 m，判定也会被 9 km 噪声淹没 —— **不做精度修复，5 m 判定不可能成立**。
- 根因 D（`surface/SurfaceView.kt:SurfaceRaycast.hitInto`）：
  地平线判据 `sinψ ≥ sinθ` 只在 `ψ ∈ [0°, 90°]` 单调；`ψ > 90°` 的射线（贴地时窗口上半）
  会被**误判为命中地表**。修完 A~C 后玩家第一次能贴地，这一条会立刻显形为"上半窗糊满地表"。

四条各自独立成立：A 造成 100 km 硬顶，B 造成"没有真实碰撞"，C 造成"改到 5 m 也测不准"，
D 造成"贴地后画面错"。修复必须一起做。

**为什么以前没发现**：`TOUCHDOWN_ALTITUDE_M` 只被 `SurfaceBand` 引用，而 `SurfaceBandSelector`
从未接线 —— 没有任何一条链路会去问"现在能不能落地"，所以"落地不可达"没有判据、没有日志、
也不会有测试失败。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增解析高度场接触判定（采样 + 一帧位移扫掠 + 悬停距离） | `surface/SurfaceContact.kt`（新） |
| 2 | 岩质行星走 `离地 = 球心距 − (表面半径 + heightAt(方向))`，到 5 m 刷回并逼停 | `tablet/PortholeEditorHost.kt:applyProximity` |
| 3 | 行星中心与刷回全部改双精度（新增 `planetCentersLocalAuDouble` / `snapToDistanceAu` / `clampOutsideCruiseShellDouble`） | `navigation/SystemSkyFromCruise.kt` · `surface/SurfaceProximity.kt` |
| 4 | 地平线判据补 `cosψ ≤ 0 → 未命中` | `surface/SurfaceView.kt:SurfaceRaycast.hitInto` |
| 5 | 地平线以上填大气渐变（无大气保持透明） | `surface/SurfaceView.kt` · `surface/TerrainSurfacePainter.kt` |
| 6 | 1 AU 米数收成 `SurfaceProximity.METERS_PER_AU` 唯一来源 | `surface/SurfaceProximity.kt` · `universe/PlanetLanding.kt` |

**不变式**：

> 对任意岩质行星，`SurfaceContact.sample(...).altitudeM ≤ HOVER_ALTITUDE_M` 时，
> 刷回后的 `altitudeM` 必须落在 `[HOVER_ALTITUDE_M, HOVER_ALTITUDE_M + 1]` 米内；
> 且 `SurfaceContact.HOVER_ALTITUDE_M == SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M`（5 m，唯一来源）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SurfaceContactTest`（7 例） | 1 AU 尺度上 +6 m / +4 m 可分辨；扫掠能发现终点下方 1 km；水平位移不误报 | JVM 已验证 |
| `TerrainSkyFillTest`（3 例） | 5 m 高、窗口水平：下半命中地表、上半填天空且越上越暗；无大气保持透明 | JVM 已验证 |
| `SurfaceRaycastTest`（原有 12 例） | 加 `cosψ ≤ 0` 后全部仍通过 | JVM 已验证 |
| 全量单测 | 98 套件 / 0 失败 | JVM 已验证 |
| 高度表（纯算术） | 地球退出壳 309 km → 5 m，满推约 2.3 s；木星 17.8 s；太阳 167 s | JVM 已验证（推算） |

**未验证的部分**：

- 模拟器上"贴地后窗外是不是地面 + 天空"的人眼观感（T2 仍是**单窗贴图**，
  没有远景层、没有近景几何，观感只保证"不空"）；
- 气巨 / 恒星仍是平均球面 + clearance（云顶与光球没有高度场，故意不改）；
- `SurfaceBandSelector` / T3 分块几何仍未接线（本 bug 只修"碰撞可达"，不修"渲染分带"）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceContactTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.TerrainSkyFillTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceRaycastTest"
```

人工 / 日志判据：

- 下降到底后日志出现 `SURFACE-GATE: 触地悬停 天体=<名> 最小离地=…m 悬停=5.0m`；
- 窗外不应整片透明；朝下能看到地表细节，朝前地平线以上是大气色（无大气天体是星空）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"防抖间隙"不能当碰撞面**：一个是"刷回时留多少余量"，一个是"低于多少就算穿入"。
   共用一个常量时，任何"地板值"都会变成"永远到不了的高度"。
2. **精度要在判据那条链上验，不是只看类型**：`SystemCruiseState` 是 Double，
   但 `positionAu()` 是 Float 投影，中心点也是 Float —— 链路中间一步降精度，
   5 m 判定就整体失效。修的时候必须从"最远的那一个 Float"开始查。
3. **改了门槛要顺手查单调性**：`sinψ ≥ sinθ` 在 `ψ > 90°` 反号，这是三角函数的经典陷阱。
   加一条 `cosψ ≤ 0` 比事后调着看便宜得多。
4. **不可达的分带没有测试会永远不可达**：`TOUCHDOWN_ALTITUDE_M` 没有任何调用方，
   就没有任何测试会失败。新增"分带/门槛"常量时，至少要有一条断言能证明它**可达**。

**如果只能留一句**：一个常量如果同时表示"余量"和"边界"，它最终一定会把某个东西挡在门外。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 读码 + JVM 推算 | 下降到地表 | —（首次） | — |

## 9. 未决 / 边界

- **T4 的界面/视觉未接**：现在只有"撞停 + 日志 + 5 m 悬停"，
  `SurfaceBandSelector` 与 T3 分块几何仍是域层能力，组合根未接线（下一步）。
- **气巨 / 恒星没有真实碰撞面**：云顶与光球没有高度场，仍走 `R + clearance`；
  气巨的 100 km 间隙是否合理，需要单独定（不在本 bug 范围）。
- **小天体的 100 km 地板仍在**：`clearanceAu` 的 `max(0.1% R, 100 km)` 没改，
  所以月球 / 火卫一仍然"先撞停再退出超巡"。本 bug 只让**岩质行星**能贴到 5 m，
  小天体的间距策略要单独设计（否则会贴到 100 km 高处的"空气墙"）。
