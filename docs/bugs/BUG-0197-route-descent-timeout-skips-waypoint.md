# BUG-0197：航线「下降超时」把整段航点悄悄跳过，船还悬在空中

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25 |
| 状态 | 已修复（模拟器已验证；真机未验证） |
| 复现次数 | 1 |
| 影响模块 | `navigation`（航线执行 / 地表接近）、`autopilot`（横移扫掠 / 对准爬升） |
| 回归锁 | `LateralSweepLawTest`（反解 3 例）· `SurfaceApproachTest`（爬高 / 上限 / 降回 3 例）· `RouteDirectorTest`（无进展超时 ⇒ 航线中止） |
| 相关文档 | [修改报告](../changes/2026-11-25-landing-align-climb-and-fail-fast.md)（本轮修复）· [世界尺度拆场](../changes/2026-11-25-world-scale-scene-teardown.md) §4（首次发现）· [BUG-0191](BUG-0191-route-land-coordinates-ignored.md)（落点被忽略） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `跳过=1 上次跳过=地球:下降超时` | 航线收尾读数 |
| `ROUTE · 运行=false 阶段=FINISHED` | 航点没落成，航线却报完成 |
| `LANDING-ALIGN … 剩余=2190.1km 横速=7982.0m/s 扫掠上限=8.0km/s` | 横移在推进，但离地一直是 500 m |
| `下降超时` / `DESCENT_TIMEOUT` / `DEFAULT_DESCENT_TIMEOUT_SECONDS` | 代码里的判据名 |

**可观察的行为**：

- 在**地球 500 m 高度**（16.7°N / 14.4°E）下 `route start LAND|地球|0.0|25.0`；
- 连续 4 分钟 `LANDING-ALIGN`：横移按 7982 m/s 收敛，`剩余` 从 2190 km 缓慢减少，`离地` 恒为 500.000 m；
- 约 240 s 后 `route status` 变成 `运行=false 阶段=FINISHED 跳过=1 上次跳过=地球:下降超时`；
- `landing status` 回到 `模式=FLIGHT 阶段=IDLE 离地=500.000m`，**船仍在空中，没有停靠、也没有报错给用户**。

**不成立的行为**（用来排除误解）：

- 不是"航线没启动"：启动回执为 `ROUTE: 已开始 航点=1 首个=地球`，`运行=true` 持续 240 s；
- 不是"横移没在推进"：`剩余` 每 12 s 减少约 8 km（= 7982 m/s × 12 s），说明扫掠一直在跑；
- 不是"地形没生成"：`离地=500.000m` 与 `sweep` 读数同帧正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（Emulator 6.2.1 / Spatial SDK BOM 6.2.8） |
| 前置 | `land 500 2` 摆到地球 500 m（16.72°N / 14.44°E），档位 `SUBLIGHT`，`干扰=是 锥=否` |
| 步骤 | 1. `route start LAND\|地球\|0.0\|25.0`（航点与当前位置横距 2190 km）→ 2. 等 4 min → 3. `route status` / `landing status` |
| 触发概率 | 必现（只要横距 / 扫掠上限 > 240 s） |

## 3. 根因

**一句话**：下降超时是**固定 240 s**，而横移扫掠的速度上限被钉在 **8 km/s**，
2190 km 的横距需要约 274 s；时间不够就以"跳过航点"收尾，而跳过不会把船拉回安全态、也不告诉用户。

- 根因 A（`navigation/RouteDirector.kt:531`）：`DEFAULT_DESCENT_TIMEOUT_SECONDS = 240.0`，
  超时后走 `RouteSkipReason.DESCENT_TIMEOUT`（同文件 `:425`）。
- 根因 B（横移）：`LANDING-ALIGN` 的 `扫掠上限=8.0km/s`，在 500 m 高度上就是最终速度，
  2190 km ÷ 8 km/s ≈ 274 s > 240 s，因此**必然**撞上超时。
- 根因 C（用户可见结果）：超时被当成"这个航点办不到"，于是 `FINISHED + 跳过=1`；
  从玩家角度看是"自动降落没反应，然后说完成了"。

**为什么以前没发现**：此前成功的地球 / 火星降落都从**到站点**开始（横距只有几十到几百 km），
横移在 240 s 内自然收敛；没有用例覆盖"低空、远横距"这一入口。

## 4. 修复

2026-11-25 采用 **B + C** 两条一起做（设计细节与推导见
[修改报告](../changes/2026-11-25-landing-align-climb-and-fail-fast.md)）：

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增反解 `LateralSweepLaw.alignAltitudeM`：让横距 `L` 在 `ALIGN_SWEEP_BUDGET_SECONDS = 60 s` 内扫完所需的离地高度（`h = √(R² + (D/2)²) − R`，`D = L·20/60`） | `autopilot/LateralSweepLaw.kt` |
| 2 | 对准段（`APPROACH` 与低空 `LEVEL`）新增 `alignmentAltitudeCommand`：横距 ≥ 5 km 且上限有限时**一帧一步**爬向反解高度；`alignHoldAltitudeM` **只升不降** | `autopilot/SurfaceApproach.kt` |
| 3 | 对准收敛后**先降回摆平高度**（`holdAltitudeM`）再进扫描（原先直接进） | 同上（`LEVEL` 的降回分支） |
| 4 | 新增 `SurfaceTelemetry.alignCeilingM`（组合根给 `0.9 ×` 巡航退出壳；`NaN` = 不爬，旧调用方逐值不变） | `surface/PortholeEditorHost.alignCeilingAltitudeM` |
| 5 | 下降超时改**按进展续期**：横距比本段最小读数缩小 ≥ 5% 就清零计时 | `navigation/RouteDirector.kt` |
| 6 | 无进展超时不再 `SKIPPED`：`RouteRunner.noteDescentTimeout` 置 `abortReason` 并发 `ROUTE_ABORTED`（明确失败） | `navigation/RouteRunner.kt`、`RouteDirector.kt` |
| 7 | `ShipTelemetry.alignErrorM`：把对准残差送到航线判据（读 `SurfaceApproach.lateralErrorM`） | `autopilot/ShipOperations.kt`、`PortholeEditorHost.readTelemetry` |

**不变式**（将来必须一直成立）：

> 一条 `LAND` 航点的结果只有三种：停靠在目标点、明确失败并说明原因、用户主动中止；
> 不允许出现"航线报 FINISHED 但船在 500 m 空中"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 原场景 | `land 500 2` → `route start LAND\|地球\|0.0\|25.0`（横距 3 028.6 km）：`LANDING-ALIGN` 由 `离地=500.000m 扫掠上限=8.0km/s` 连续爬到 `离地=19 960m 扫掠上限=50.5km/s`，横移收敛到 `剩余=0.1km`；降回 200 m → `SCAN` → `DESCENT` → `LANDING: 已停靠 离地=5.000m` + `ROUTE: 航线完成 跳过=0`（169 s，22:29:48 → 22:32:37） | `模拟器已验证` |
| 模拟器 · 对照（横距≈0） | 同一天 `0.001°N / 25.000°E` 落点仍是 `APPROACH → DESCENT → DOCKED 5.000m`、无跳过 | `模拟器已验证` |
| JVM | `LateralSweepLawTest` 12 例 / `SurfaceApproachTest` 31 例 / `RouteDirectorTest` 19 例 0 失败；全量 `:app:testDebugUnitTest` 通过 | `JVM 已验证` |
| 真机 | — | `未验证` |

**未验证的部分**：

- 真机上"爬到 20 km 再横移"的观感（当前垂直速度沿用 `ReactionSpeedLaw`，模拟器里是几秒内窜上去）；
- 低空入口（≤ 200 m 直接 `LEVEL`）的爬升分支只在 JVM 覆盖，模拟器没跑；
- 214 s 这类"接近 240 s 但仍有进展"的边界时长未单独构造。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.*"
```

日志判据：

- `route start LAND|地球|0|25` 在 500 m 高度起步：横距 kilometre 级 ⇒ `LANDING-ALIGN` 的 `离地` 必须**先升后降**，最终 `DOCKED 5.000m` + `跳过=0`；
- 不允许再出现"`FINISHED` + `跳过=1` + `离地` 仍为起航高度"的组合；
- 构造"横距一直不收敛"（把落点设成脚下永远够不到的条件）时，必须出现 `ROUTE: 航线中止` + `abortReason=DESCENT_TIMEOUT`，且 `跳过=0`。

## 7. 踩坑教训

1. **固定超时 + 固定速度上限 = 对距离的隐性上限**。任何"等待收敛"的超时都要能说出
   "最坏情况下需要多久"，否则远端输入必踩。
2. **"跳过"不是失败态**。跳过把"做不到"包装成"做完了"，玩家与日志都读不出真实结果。
3. 成功用例都从到站点开始，就会漏掉"低空起航线"这条真实入口 —— 摆位便利性掩盖了入口差异。
4. **修完之后要复跑原场景**，不只是跑单测：这条的前提是"距离 × 限速"，只有模拟器能给出真实时序
   （本轮修复后 169 s 停靠，而单测只锁形状不锁耗时）。

**如果只能留一句**：超时要按最坏横距算，跳过要能说出为什么。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 地球 500 m（16.72°N/14.44°E）→ `route start LAND\|地球\|0.0\|25.0`，横距 2190 km | —（首次） | — |
| 2 | 2026-11-25 | 模拟器 | 同上场景（横距 3 028.6 km，`land 500 2` 默认落点）**修复后复跑**：爬到 19 960 m → 横移收敛 → 降回 200 m → 停靠 5.000 m，`跳过=0`，169 s | — | 修复版（B+C）；同一入口不再撞超时 |

## 9. 未决 / 边界

- **已关闭**：修复方向 B / C 均已落地（B = 先爬高再横移，C = 无进展超时改为航线中止）。原"需要产品口径"的两问已按 §4 处理：
  "自动降落最长等多久"改为"有进展就续期"，"是否允许先爬高"改为"允许，但上限是 0.9× 巡航退出壳"。
- **仍开放**：`SCAN` 段 60 s 超时仍按"跳过下一点"收尾，与本记录的口径（超时 = 明确失败）不一致，留给下一次统一；
  对准爬升的垂直速度观感（真机）未定。
- 与本记录相邻但不同的两件：落点坐标被忽略见 [BUG-0191](BUG-0191-route-land-coordinates-ignored.md)；
  起飞后起航线卡在干扰里见 [BUG-0192](BUG-0192-star-arrival-traps-autopilot-in-interference.md)。
  团外深空没有星图坐标见 [BUG-0198](BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md)。
