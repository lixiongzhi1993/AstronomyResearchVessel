# 修改报告：自动驾驶的调试最小航线执行器（摆位 + 产品起降）

- 日期：2026-11-22
- 触发：开发人员要求「选定另一个行星系的无大气天体降落 → 返回地球降落在中国境内；使用自动驾驶设置航点；录制飞行视频」。
  现有 `RoutePlan` / `RouteProgress` 已实现但**没有执行入口**，且生成行星系不产出无大气岩质天体，
  经确认改用太阳系矮行星**谷神星**（`hasAtmosphere == false`），并把本轮范围限定为
  **摆位 + 产品起降**（不做真实系内 / 跨系巡航）。
- 影响面：代码 `autopilot/`（新增执行器）、`tablet/PortholeEditorHost`（帧循环接线）、
  `debug/command/`（新增 `route` 指令）；文档 `design/autopilot.md`、`requirements/index.md`。

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增执行器 | `RouteProgress` 只有游标，没有阶段机；组合根不知道"该摆位 / 该降落 / 该起飞" | 新增 `RouteRunner`：`NEED_PLACE → WAITING_SITE → DESCENDING → TAKING_OFF → FINISHED`，纯逻辑、JVM 可测 | 开发人员 2026-11-22 选择 `implement` |
| 2 | 新增调试入口 | 只有 `landing start/cancel/takeoff`，没有航线入口 | `route start <航点;航点>` / `route status` / `route stop` | 同上 |
| 3 | 组合根接线 | 航线模型未接进 `PortholeEditorHost` | 每航点摆到 150 m 上空 → `requestLanding()` → `DOCKED` 后自动 `requestTakeoff()` → 下一点；最后一个 `LAND` 停靠即结束 | 开发人员选择 `placement` 范围 |
| 4 | 范围限制 | 设计中的控制器要"规划跃迁 → 自动飞行 → 减速 → 姿态 → 降落" | 本轮只做 **LAND 航点**；航点之间用调试摆位到达，**不是**真实巡航；`FLYBY` 明确拒绝 | 同上；避免把摆位冒充巡航 |

## 2. 每条变更的展开

### 2.1 `RouteRunner` 阶段机

- **原来的设计**：[`design/autopilot.md`](../design/autopilot.md) §4 记录"接进组合根"只到
  驾驶台「降落」/「起飞」与 `landing start` / `landing takeoff`；航点选择 UI、路线写盘、HUD 未实现，
  但**没有说明航线执行器本身也没有接线**。
- **新的设计**：`com.spacetraveler.autopilot.RouteRunner` 持有 `RouteProgress` 与执行阶段；
  只回答四件事：当前航点、现在等什么、停靠后是否起飞、是否走完。它不摆位、不读 SDK、不调 `SurfaceApproach`。
  - `noteSiteAssessment(dt, siteReady)`：脚下可落时返回一次 `true`，由组合根开始降落；
  - `noteDocked()`：最后一个 `LAND` 返回 `false`（落地即结束、不自动起飞）；否则进入 `TAKING_OFF`；
  - `noteTakeoffFinished()`：起飞到位（`SurfacePhase.IDLE`）后前进一个航点；
  - `notePlacementFailed` / `noteSiteTimeout` / `noteDescentAborted`：按拍板口径**跳过当前点**，
    不原地等待、不整条作废。
- **为什么改**：没有阶段机时，"停靠后要不要起飞""最后一个点误起飞""扫描超时后卡在下降段"
  只能靠组合根里的布尔量拼，无法单测。
- **影响**：新增 `autopilot/RouteRunner.kt` 与 `RouteRunnerTest`；不改 `RouteProgress` / `RoutePlan` 契约。
- **没覆盖的**：`FLYBY` 的飞越语义、真实航段飞行、HUD 显示。

### 2.2 `route` 调试指令

- **原来的设计**：调试通道只有单点降落入口。
- **新的设计**：
  - `route start LAND|谷神星|0|0;LAND|地球|30.5|114.3`：`;` 是航点分隔（通道按行分隔指令），
    还原成换行后交给 `RoutePlan.decode`，校验与行号复用同一份实现；
  - `route status`：一行给出阶段 / 第几航点 / 天体 / 跳过数 / 接近阶段；
  - `route stop`：清执行器；正在下降则一并取消接近。已停靠时**不**自动起飞。
- **为什么改**：模拟器点不到 3D 驾驶台，且航点序列必须能脚本化下发；否则无法做端到端取证。
- **影响**：`DebugCommand` 三个变体、`DebugCommandParser.parseRoute`、帮助文本、`DebugCommandRouteParseTest`。
- **没覆盖的**：UI、路线记忆读写。

### 2.3 组合根接线与"跨天体残留"清理

- **原来的设计**：`landingReading` / `landingTarget*` 是单天体评估状态，跨天体摆位时不会自动失效。
- **新的设计**：`advanceRoute` 在 `advanceSurfaceApproach` **之前**跑；摆位成功后立即清空
  `landingReading` / `landingBodyLabel` / `landingAssessCenterAu` / `landingTarget*`，
  并要求 `landingBodyLabel == 当前航点天体` 才允许开始降落。
- **为什么改**：干跑时确认"新天体摆位后，同一帧仍可能拿到上一个天体的 READY"；
  不清空会朝旧目标下降，表现为"刚摆好就往反方向沉"。
- **影响**：`PortholeEditorHost.advanceRoute`。
- **没覆盖的**：真实巡航到达时的天体切换（本轮只有摆位）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/autopilot.md`](../design/autopilot.md) §4 | 新增"航线执行器（调试最小版）"行与验证数字；未实现项补"真实系内 / 跨系巡航控制" |
| [`requirements/index.md`](../requirements/index.md) 自动驾驶行 | 状态由"控制器未实现"改为"调试最小执行器已实现并模拟器验证；航点 UI / 写盘 / 真实巡航未实现" |
| [`changes/README.md`](README.md) | 新增本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | BUILD SUCCESSFUL（全量） | JVM |
| 新增 `RouteRunnerTest` / `DebugCommandRouteParseTest` | 16 条全通过（阶段序列、最后一点不起飞、超时跳过、坏航点整条拒绝） | JVM |
| 模拟器干跑：`route start LAND\|谷神星\|0\|0;LAND\|地球\|30.5\|114.3` | 谷神星 150 m → 5.000 m 停靠 → 起飞到 100 m → 地球 30.5°N/114.3°E 150 m → 5.000 m 停靠；`route status` 终态 `2/2`、跳过 0 | 模拟器已验证 |
| 正式录制：`python tools/emulator/record.py 100 .tmp-record/route-ceres-earth.mp4` | 100 s / 11.5 MB；录到完整两段起降与尾帧 | 模拟器已验证（视频供人工观看，AI 未抽帧） |
| 时间线（`adb logcat -s SpaceTraveler`） | 12:33:08 启动 → 12:33:35 谷神星停靠（26.7 s）→ 12:33:54.9 起飞到位 → 12:34:20.9 地球停靠；全程 72.5 s | 模拟器已验证 |

## 5. 未决问题

1. **真实巡航控制**：航点间如何规划跃迁 / 超巡、何时减速、如何对准，都还没做；本轮用摆位代替。
2. **`FLYBY` 语义**：当前执行器明确拒绝；若之后要支持，需要先定"飞越"的通过判据（距离 / 时间 / 角径）。
3. **跳过原因口径**：产品 `SurfaceApproach` 取消后，组合根统一记 `SCAN_TIMEOUT`；
   若以后要区分"玩家取消 / 目标丢失 / 扫描超时"，需要把原因从产品命令里带出来。
4. **最后一个航点结束后的状态**：`RouteRunner.isFinished` 为真但 `RouteProgress.currentIndex` 停在最后一点
   （便于 `route status` 显示结束位置）；HUD / UI 若要求"结束后 current 为空"，需要另定口径。
