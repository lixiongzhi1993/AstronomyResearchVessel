# BUG-0288：自动降落停在地板高度、阶段永远是 `LEVEL`（目标高度是负数）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（模拟器日志级 + JVM 复现） |
| 影响模块 | `autopilot`（`SurfaceApproach`）+ `tablet`（落位 / 地板） |
| 回归锁 | `autopilot/SurfaceApproachTest`（新增 2 例：`入口高度低于着陆地板时摆平段仍能进扫描` / `入口高度低于着陆地板时仍能降到五米停靠`） |
| 相关文档 | [BUG-0207](BUG-0207-surface-approach-descent-crawl-unreproduced.md)（同族：近地剖面；本次闭合了它的 §3.4 第 1 条假设的一半）· [BUG-0205](BUG-0205-basin-porthole-ground-disappears.md)（平均球面 vs 接触面） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `阶段=LEVEL` / `目标=-12.7m` / `对准高度=-12.697m` / `横速=0.0m/s` / `判定=不动` | 1 Hz `LANDING-PROFILE` / `LANDING-ALIGN` 的原始读数 |
| `离地=5.0m` / `地板=5.000m` | 船被地板钉在 5 m，而目标高度是负的 |
| `停靠=false`（`route status`）/ `接近阶段=LEVEL` | 航线一直在等 `docked`，永远等不到 |
| `剩余=0.1km` / `横差=95.7m` | 横距在 `ALIGN_TOLERANCE_M = 100 m` 以内，所以**不是**对准分支 |

**可观察的行为**：

- `route start LAND|地球|0|0`（0°N 0°E，地形比平均球面低约 12.7 m）→ 航线进入 `DESCENDING`，船降到 5.0 m 后**再不动**；`landing status` 恒为 `阶段=LEVEL`、`离地=5.000m`，`LANDING-PROFILE` 每秒一行 `目标=-12.7m 实测=0.00m/s 判定=不动 告警=是`。
- 持续 **2 分钟以上**，直到航线 240 s 的下降超时才可能退出；产品状态机自己不会前进。

**不成立的行为**（用来排除误解）：

- 不是"没进降落"：`模式=LANDING`、`下降中=true`。
- 不是横向对准卡住：`横速=0.0`、`横差=95.7m < 100m`，对准分支根本没进。
- 不是地形不可落：`判定=READY`。
- 不是帧循环停了：`FRAME:` 行每 50 ms 一条。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1（读数级） |
| 前置 | 地球 0°N 0°E（接触面比平均球面低 ~12.7 m）· `SUBLIGHT` · 杆位 0.5 |
| 步骤 | 1. `land 3000 2`（地球 3 km）→ 2. `route start LAND|地球|0|0` → 3. 等它降到 5 m |
| 触发概率 | 必现（JVM 用 `begin(-12.697)` + 地板假宿主 100% 复现） |

## 3. 根因

**一句话**：`SurfaceApproach.begin()` 把"入口离地高度"原样当成本段的**保持高度**（只夹了上限 200 m、没夹下限），而地板会把船钉在 5.0 m —— 保持高度是负数时，"降到保持高度"这个目标**永远不可达**，`LEVEL` 段的收敛判据永远不成立。

- 根因 A（路径：`autopilot/SurfaceApproach.kt:begin`）：
  ```kotlin
  holdAltitudeM = if (altitudeM.isFinite()) altitudeM.coerceAtMost(LEVEL_ALTITUDE_M) else LEVEL_ALTITUDE_M
  ```
  入口高度可以是负数：地形低于平均球面时（盆地 / 0°N 0°E 实测 −12.7 m），
  `landingReading.altitudeM`（`LandingSite.assessPatch` 的输入）可以是负的（该值来自
  扫掠最低高度，见 `landingCandidateAltitudeM`）。这次实测 `holdAltitudeM = −12.697`。
- 根因 B（路径：`tablet/PortholeEditorHost.kt:advanceSurfaceApproach` + 地板）：
  落位把船摆在 `R + 接触面高 + targetAltitude`，而 `SurfaceMode.LANDING` 的地板是 5.0 m：
  `targetAltitude = −12.7` 时船被夹在 5.0 m。
- A + B **必须同时成立**才出这条现象：A 单独在假宿主里会让船真的降到负高度（能收敛），
  B 单独不会让目标变成负数。所以回归锁里的假宿主**必须**模拟地板夹取，否则锁不住。

`LEVEL` 段的顺序是：
`lateralError > 100 m → 对准` → `aboveHold > 0.01 m → 降到保持高度` →
`倾角达标 0.5 s → SCAN`。保持高度为 −12.7 m 时第二支永远成立（`5 − (−12.7) = 17.7 m > 0.01`），
于是每帧都在"命令下降"，永远走不到倾角计时。

**为什么以前没发现**：BUG-0207 当初只观察到"下潜极慢"，没有"目标高度是负值"这一列；
而 `LANDING-PROFILE` 的 `目标=` 列是 2026-11-30 才加的（BUG-0207 §10）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `begin()` 把保持高度夹到 `[LANDING_HOVER_ALTITUDE_M, LEVEL_ALTITUDE_M]`；对准高度只夹下限 | `autopilot/SurfaceApproach.kt:begin` |

**不变式**（修复后必须一直成立）：

> 本段所有"保持高度"取值都 ≥ 着陆悬停地板（5.0 m）；`SurfaceCommand.targetAltitudeM`
> 在 `LEVEL` 段不得低于 `SurfaceContact.LANDING_HOVER_ALTITUDE_M`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `SurfaceApproachTest`（33 例） | 新增 2 例通过；把修复回退后**这 2 例失败**（先红后绿） | `模拟器已验证`（JVM 锁） |
| 模拟器端到端（2026-12-06 04:57） | `land 3000 2` → `route start LAND|地球|0|0` → `ROUTE 阶段=FINISHED 停靠=true`、`LANDING 阶段=DOCKED 离地=5.000m`，总耗时约 2 min（含 2 500 km 横移 + 爬高到 16.8 km 扫掠） | `模拟器已验证` |
| 修复前同一路径 | `阶段=LEVEL 目标=-12.7m 判定=不动`，2 分钟不动 | `模拟器已验证` |

**未验证的部分**：

- 真机未做（该缺陷与设备无关，是纯数学 + 地板夹取）。
- "入口高度为负"的**来源**（扫掠最低值 vs 瞬时值）没有逐帧插桩确认；本次只锁住了后果。
  若要彻底查清，需在 `requestLanding` 打一行 `入口离地=… 来源=…`。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.SurfaceApproachTest"
```

日志判据（模拟器）：

1. `route start LAND|地球|0|0` 后，`LANDING-PROFILE` 的 `目标=` 列**不得为负**。
2. 阶段序列必须出现 `LEVEL → SCAN → DESCENT → DOCKED`（`[FLOW] SURFACE_* ENTER` 行）。
3. `route status` 最终 `阶段=FINISHED 停靠=true`。

## 7. 踩坑教训

1. **"高度"这一类数值，来源可能差一整个地形高**：`surface where` 的 `离面` / `离地` / `接触面高`
   三个数在同一帧可以差十几米；任何"记住一个高度、之后拿它当目标"的代码都要写清用哪一个。
2. **只夹上限的 `coerceAtMost` 是半个约束**：这里下限由地板给出（5 m），漏掉它就成了
   "目标永远不可达"的死循环，而且日志上看起来像"船不动"（判定=不动），非常容易被误判成性能问题。
3. **回归锁必须复现"夹取"这个环境**：假宿主不做地板夹取时，控制器会自己降到负高度、误打误撞收敛，
   测试反而变绿 —— 锁不住 bug 的测试比没有更糟（会给人已修好的错觉）。

**如果只能留一句**：目标高度低于地板 = 永远收敛不了，`holdAltitude` 必须夹在 `[地板, 200 m]`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-06 | 模拟器 | 地球 0°N 0°E（地形 −12.7 m）· `land 3000 2` → `route start LAND|地球|0|0` | —（首次；BUG-0207 只有"下潜慢"的读数，没有 `目标=` 列） | — |

## 9. 未决 / 边界

- 入口高度的来源（扫掠最低 vs 瞬时）未插桩；现在靠"夹取"兜底，不依赖来源正确。
- 与 BUG-0207 的关系：那条记录仍是"未复现的下潜慢"；本记录的形态是**完全不动**，
  两者不是同一现象，不合并、不互相关闭。
