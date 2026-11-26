# 修改报告：落点对准先爬高再横移 + 下降超时改为「有进展就续期、无进展就明确失败」

- 日期：2026-11-25
- 触发：自查发现（[BUG-0197](../bugs/BUG-0197-route-descent-timeout-skips-waypoint.md)：地球 500 m 起航线，横距 2 190–3 029 km，240 s 后被判「下降超时」、航点被静默跳过、船仍悬在 500 m）
- 影响面：设计（地表接近剖面 / 航线失败口径）· 代码（`autopilot` 的 `LateralSweepLaw` / `SurfaceApproach` / `RouteRunner` / `RouteDirector`、`tablet/PortholeEditorHost` 组合根）
- 当前状态：**已实现并在模拟器验证**（2026-11-25 22:29–22:32，`emulator-5554`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（飞行剖面） | 对准段**固定保持在进入接近时的高度**上横移；横速上限 `2√(h²+2Rh)/20 s` 由这个高度决定 | 横距 ≥ 5 km 时**先按扫掠律反解需要的高度爬上去**，再在那个高度横移；爬多高 = 让剩余横距在 `ALIGN_SWEEP_BUDGET_SECONDS = 60 s` 内扫完 | BUG-0197 根因 B：500 m 高度上限 7.98 km/s，2 190 km 要 274 s |
| 2 | 设计（飞行剖面） | 对准高度只增不减，收敛后直接进摆平 / 扫描 | 对准收敛后**先降回摆平高度**（`holdAltitudeM ≤ 200 m`）再进扫描段 | 扫描要贴地找落点，停在 10–20 km 上扫没有意义 |
| 3 | 设计（安全边界） | 无 | 对准爬升有**硬上限** `alignCeilingM = 0.9 × 巡航退出壳`（地球约 280 km），保证不穿出超巡壳、不与巡航状态机抢高度 | 穿壳会把"贴地"换成"超巡"，两套状态机同时写高度 |
| 4 | 设计（失败口径） | 下降超时**固定 240 s**；超时 = 该航点 `SKIPPED`，航线继续 / 收尾报 `FINISHED` | 超时**按进展续期**：横距比本段最小读数缩小 ≥ 5% 就把计时清零；只有**无进展**满 240 s 才中止，且**中止整条航线**（`abortReason = DESCENT_TIMEOUT` + `ROUTE_ABORTED`），不标 `SKIPPED`、不报"完成" | BUG-0197 根因 A / C：超时是"距离的隐性上限"，而"跳过"把做不到包装成做完了 |
| 5 | 代码（数据契约） | `SurfaceTelemetry` 无爬升上限字段；`ShipTelemetry` 无对准残差 | 新增 `SurfaceTelemetry.alignCeilingM`（`NaN` = 不爬，旧调用方逐值不变）与 `ShipTelemetry.alignErrorM` | 组合根是唯一知道"当前天体退出壳在哪里"的地方 |

## 2. 每条变更的展开

### 2.1 对准段「先爬高再横移」

- **原来的设计**：[`2026-11-25-route-land-alignment.md`](2026-11-25-route-land-alignment.md) 与 [`2026-11-25-lateral-sweep-speed-law.md`](2026-11-25-lateral-sweep-speed-law.md) —— 对准段保持进入时的高度横移，横速 = `min(h/5, 2√(h²+2Rh)/20 s)`。
- **新的设计**：
  - 反解：要让横距 `L` 在预算 `B = 60 s` 内扫完，需要可见地面直径 `D ≥ L · 20 / B`；由 `D = 2√(h²+2Rh)` 得 `h = √(R² + (D/2)²) − R`（`LateralSweepLaw.alignAltitudeM`）。
  - 例：地球 `L = 3 029 km` ⇒ `D = 1 009 km` ⇒ `h ≈ 19.9 km`，那个高度的上限约 `50.5 km/s`（500 m 处只有 7.98 km/s）。
  - 爬升是**连续剖面**：一帧只走 `ReactionSpeedLaw.nextHeightM` 那一步，不是瞬移（判据：录制中间帧能看出船在升）。
  - 只有 `L ≥ CLIMB_MIN_REMAINING_M = 5 km` 才爬；`ceilingM` 非有限时**不爬**（保持旧行为）。
- **为什么改**：低空小高度上的扫掠上限是"对距离的隐性上限"，远横距必然撞超时；而这条上限本身随高度变快（约 `√h`），抬高是唯一不违反限速律的解法。
- **影响**：`SurfaceApproach`（两个入口：`APPROACH` 与低空 `LEVEL` 共用 `alignmentAltitudeCommand`）、`LateralSweepLaw`（新增反解）、`PortholeEditorHost.alignCeilingAltitudeM`。
- **没覆盖的**：对准**下降段**（收敛后从 20 km 回 200 m）仍复用垂直 `ReactionSpeedLaw`，没有单独的观感标定；低空入口（≤ 200 m 直接进 `LEVEL`）的爬升与 `APPROACH` 同一条剖面，模拟器未单独复测。

### 2.2 下降超时：进展续期 + 明确失败

- **原来的设计**：`RouteDirector.DEFAULT_DESCENT_TIMEOUT_SECONDS = 240.0` 固定；超时 ⇒ `RouteSkipReason.DESCENT_TIMEOUT` ⇒ 航点计入 `跳过`。
- **新的设计**：
  - 记录本段"最小对准残差" `descentProgressErrorM`；`alignErrorM` 每比它小 5%（`DESCENT_PROGRESS_FRACTION`）就把 `descentElapsedSeconds` 清零并更新基准。
  - 无进展满 240 s：`surfaceApproach.cancel()` 后调 `runner.noteDescentTimeout(DESCENT_TIMEOUT)`，`phase = FINISHED` **且** `abortReason` 非空，并发 `RouteEventKind.ROUTE_ABORTED`。
  - `ROUTE_ABORTED` 是"明确失败"：`ROUTE: 航线中止`，不写 `跳过`，不再出现"FINISHED + 跳过=1 + 仍悬在空中"的组合。
- **为什么改**：BUG-0197 的不变式 —— 一条 `LAND` 航点的结果只有三种：**停靠在目标点 / 明确失败并说明原因 / 用户主动中止**。
- **影响**：`RouteDirector`（判据）、`RouteRunner`（新增 `noteDescentTimeout`）、`ShipTelemetry`（`alignErrorM` 供判据读）。
- **没覆盖的**：`SCAN` 段超时（60 s）仍走"跳过下一点"的旧口径 —— 扫描超时意味"这里找不到平地"，与"降不下来"不同性质，本轮不动。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/BUG-0197`](../bugs/BUG-0197-route-descent-timeout-skips-waypoint.md) | 状态改「已修复」；§4 修复落点、§5 验证、§6 复测清单、§8 复现历史、§9 边界 |
| [`bugs/README.md`](../bugs/README.md) | BUG-0197 行的次数 / 状态 / 最近验证 / 回归锁 |
| `docs/design/autopilot.md` | §3.1 的地表横向一行补「远横距先按 `alignAltitudeM` 爬高」；失败口径补「下降超时 = 航线中止」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `LateralSweepLawTest` | 新增 3 例：2 190 km 反解 ≈ 10.4 km 且预算刚好够（低 20% 就不够）· 反解随横距单调 · 非法几何返回 `NaN`；12 例 0 失败 | `JVM 已验证` |
| JVM `SurfaceApproachTest` | 新增 3 例：远距离对准先爬高（峰值 9–20 km、单帧位移 < 100 m、最终进 `LEVEL`）· 无上限时不爬（500 m 高度上限 8.1 km/s）· 低空入口爬高后降回 150 m 再进扫描；31 例 0 失败 | `JVM 已验证` |
| JVM `RouteDirectorTest` | 无进展超时 ⇒ `ROUTE_ABORTED` + `DESCENT_TIMEOUT` + `skippedCount = 0` + `isFinished`；横距每帧缩 10% 时 30 tick 不判超时；19 例 0 失败 | `JVM 已验证` |
| JVM 全量 `:app:testDebugUnitTest` | `BUILD SUCCESSFUL`（0 失败） | `JVM 已验证` |
| 模拟器：`land 500 2` → `route start LAND|地球|0.0|25.0`（横距 3 028.6 km） | `LANDING-ALIGN` 从 `离地=500.000m 扫掠上限=8.0km/s` 连续爬到 `离地=19 960m 扫掠上限=50.5km/s`（每帧一步），横移收敛到 `剩余=0.1km`；随后**连续降回 200 m** → `SCAN` → `DESCENT` → `LANDING: 已停靠 离地=5.000m` + `ROUTE: 航线完成 跳过=0`，**总耗时 169 s**（22:29:48 → 22:32:37） | `模拟器已验证` |
| 对照（旧行为） | 同一路径在改动前必然 `跳过=1 上次跳过=地球:下降超时`、`离地=500m` | 记录在 BUG-0197 §1 |

## 5. 未决问题

1. `ALIGN_SWEEP_BUDGET_SECONDS = 60` 与 `GROUND_SWEEP_SECONDS = 20` 都是**感知**标定值，目前只在模拟器上凭读数通过，没有真机观感；
2. 对准爬升的**垂直速度**沿用 `ReactionSpeedLaw`（时间常数 5 s），20 km 爬升在画面上是"几秒内窜上去"；若真机上观感突兀，需要给它一条独立的缓升剖面；
3. 低空入口（≤ 200 m 直接 `LEVEL`）在本轮模拟器用例里没有单独跑（JVM 已锁），因为 `land 500 2` 走的是 `APPROACH`；
4. `SCAN` 超时仍是"跳过"，与本轮"超时 = 明确失败"的口径不一致，留给下一次统一。
