# 修改报告：把自动驾驶航段从「宿主摆位」改成「飞船操作接口」

- 日期：2026-11-22
- 触发：执行 [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) 的
  W0 / P0-A1 + P0-A1b；依据 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四
  与审查 §3.2
- 影响面：设计（自动驾驶驱动模型）· 代码（`autopilot`、`flight`、`tablet` 组合根）· 测试

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | `RouteRunner` 的阶段机由组合根 `advanceRoute` 直接推，且 `NEED_PLACE` 分支调用 `installDebugLand` 把船摆到 150 m 当"已到达" | 新增 `ShipOperations` 契约（4 个能力 + 只读遥测）与 `RouteDirector` 帧驱动；`RouteRunner` 只发意图、只读遥测，阶段改名 `SEEKING` | ADR-0027；原则 1 的"跳变禁令" |
| 2 | 设计 | 航线"到达" = 摆位成功 | 航线"到达" = 遥测报已到；没有推进者时超时跳过并记 `UNREACHABLE`（**跑不完是正确结果**） | 计划 P0-A1 验收判据 ③ |
| 3 | 设计 | 停靠输入闸只有纯函数与日志，产品零调用 | 意图层 `DockedShipOperations` + 杆位层 `FlightSession(inputFilter)`，判据同源 | 审查 #6；计划 P0-A1b |
| 4 | 实现 | `RouteRunner.noteSiteAssessment()` 直接进 `DESCENDING` | 先返回"是否该请求降落"，产品受理后才 `noteLandingStarted()` 进下降 | 产品拒绝时不能假装成功 |
| 5 | 测试 | `advanceRoute` 无任何测试 | `RouteDirectorTest` / `DockedShipOperationsTest` / `DockedFlightInputTest`；`RouteRunnerTest` 补"降落被拒" | 接错必须变红 |

## 2. 展开

### 2.1 契约的粒度与"谁可写"

- **原来**：`RouteRunner` 由宿主逐帧调用，`advanceRoute` 直接读写 `surfaceApproach`、
  `landingReading`、`landingBodyLabel`，并在 `NEED_PLACE` 时 `installDebugLand(150 m)`。
- **现在**：四个按能力拆的接口 + 只读遥测，组合成 `ShipOperations`。位置 / 姿态 / 档位内部
  仍由 `flight` 与 `surface` 独占写；`autopilot` 只能发意图。
- **为什么按能力拆**：生产者看到的面越小，越不会"顺手"改自己不该碰的能力；
  虚拟操纵杆只依赖姿态与推力那一支。组合根仍只认组合接口，接线只改一处。
- **没覆盖的**：跃迁入口（越界档语义待拍板）、`FLYBY` 的到达判据。

### 2.2 停靠闸的两个入口

- **原来**：`DockedInputGate` 6 条纯函数测试全绿，产品 0 调用；日志打"输入全锁"。
- **现在**：`DockedShipOperations`（意图）与 `FlightSession.inputFilter`（杆位）都调同一个
  `DockedInputGate`；权威判据只有 `surfaceApproach.phase == DOCKED`。
- **为什么两处都要**：档位 / 跃迁 / 降落不经过 `FlightInput`；杆位也不经过契约层的
  `requestAttitude`（玩家直接推杆），缺一条就仍然"看起来锁了"。

### 2.3 测试替代了什么

- **原来**：没有任何一条测试会在"接错宿主"时变红。
- **现在**：`DockedFlightInputTest` 用**两条相反期望**（未停靠输入原样、停靠清零）锁住接线；
  `RouteDirectorTest` 用假实现覆盖导航只发一次 / 超时跳过 / 降落被拒 / 停靠起飞 / 阶段矛盾。
- **为什么这样写**：把 `docked` 恒接 `false` 或恒接 `true` 都必然让其中一条失败，
  不存在"两边都对"的写法。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/ADR-0027`](../architecture/ADR-0027-ship-control-interface.md) | 新建：契约分层、单一所有者、两条停靠闸、被否决方案、验收与未覆盖项 |
| [`design/autopilot.md`](../design/autopilot.md) | §1.1.3 从"尚未落地"改成已落地；§2 契约表补 `RouteRunner` / `ShipOperations` / `DockedShipOperations` / `RouteDirector`；§4 实现状态改写 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | §9 状态表 A1 / A1b 改已完成 |
| [`bugs/BUG-0143`](../bugs/BUG-0143-window-raster-coarse-screen-flaky-under-parallel-build.md) | 验收时第 5 次复现（比值 12.0 击穿上限）；改"逐轮配对比值取中位数"并补复现历史 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `rg "installDebugLand" app/src/main/java/com/spacetraveler/autopilot` | 0 命中 | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.*"` | 全绿 | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest`（并行全量，含 `--rerun-tasks`） | **2923 例 / 1 skipped / 0 失败**（被 skip 的是 [BUG-0143](../bugs/BUG-0143-window-raster-coarse-screen-flaky-under-parallel-build.md) 的性能粗筛，独占机器上显式打开通过：比值 10.0） | JVM 已验证 |
| 模拟器：停靠时推杆船不动 | 未做 | 未验证 |
| 真机 | 无设备 | 未验证 |

## 5. 未决

1. **A2 的真实推进**：`requestWaypointApproach` 目前只受理不推进，自动航线仍到不了任何天体。
2. **寻找超时的 A2 版本**：15 s 只用于暴露"没有推进者"，接真实巡航后必须按距离 / ETA 重写。
3. **A3 的 `cancelLanding` DOCKED 守卫与日志一致性**：本步只接闸，产品行为的收尾属 A3。
4. **越界档 / 星系跃迁入口**：负责人未拍板前不抽接口，避免先固定一个会漂的形状。
