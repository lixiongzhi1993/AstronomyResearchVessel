# ADR-0027：飞船操作接口——自动驾驶只能发意图、只读遥测

- 状态：**已定（2026-11-22）· A1 / A1b 已实施 · 2026-11-23 追加生产者侧契约（§8，`P3-C9`）**
- 决策者：Agent（按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四与
  [`docs/review/module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md) §3.2 取证），
  由负责人以「执行计划下一步」放行
- 触发：审查缺口 **#5（自动航段是传送）** 与 **#6（停靠输入闸零调用）**；
  计划 [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) §3 P0-A1 / P0-A1b
- 关联：[ADR-0008](ADR-0008-domain-sdk-boundary.md)（领域层不碰 SDK）·
  [ADR-0011](ADR-0011-tier-speed-recalibration.md)（档位与速度）·
  [ADR-0020](ADR-0020-galaxy-model-and-tiered-warp-descent.md)（跃迁与降档）·
  [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md)（地表接近四段）

---

## 0. 一句话

**「我想让船怎么动」与「船怎么真的动」分开**：`autopilot` 只通过 `ShipOperations` 发四类意图
（姿态与推力 / 档位 / 导航 / 起降）并读一份不可变遥测；位置、速度、阶段只能由飞控自己逐帧推进。
契约里**不存在** `setPosition` / `setAltitude` / `teleport`，也不存在任何"跳过充能 / 跳过下降"的入口。

---

## 1. 现状取证（2026-11-22，改动前）

### 1.1 摆位混在航段里

改动前的 `PortholeEditorHost.advanceRoute`：

| 位置 | 行为 | 为什么违规 |
| --- | --- | --- |
| `RouteRunPhase.NEED_PLACE` 分支 | 调用 `installDebugLand(target)`，把船摆到离地 150 m，然后当成"已到达"推进游标 | 一帧之内位置不连续 = 跳变；中间帧看不出"船在飞"（原则 1 的判据） |
| 整段 `advanceRoute` | 直接读写宿主内部字段（`landingReading`、`surfaceApproach`、`landingBodyLabel`…） | `autopilot` 与 1.4 万行组合根强耦合，任何分支都无法在 JVM 里测；接错不会变红 |

### 1.2 停靠闸只有日志

`DockedInputGate` 在改动前有 6 条纯函数单测、**产品调用 0 处**：
停靠时日志打"输入已锁"，而 `FlightSession` 的输入链路上没有任何一道门，
舵面 / 杆位照常生效。纯函数测试全绿并不代表行为正确——这就是审查 §3.2 的"假信心"。

---

## 2. 决策

### 2.1 契约按**能力**拆四个 + 一个只读入口

| 接口 | 方法 | 为什么单独成接口 |
| --- | --- | --- |
| `ShipManeuverControl` | `requestAttitude(yaw,pitch,roll)`、`requestThrustLever(position)` | 参数是**操作台杆位**（`-1..1` / `0..1`），不是角度或位移；翻译成角速度与速度的是动力学（唯一所有者） |
| `ShipTierControl` | `requestTier(tier)` | 档位状态机在 `flight`，这里只表达"想升 / 降档"；拒绝必须如实返回 `false` |
| `ShipNavigationControl` | `requestWaypointApproach(waypoint)`、`cancelWaypointApproach()` | "去哪"是导航意图；不承诺何时到，更不允许跳变 |
| `ShipSurfaceControl` | `requestLanding()`、`requestTakeoff()`、`abortLanding()` | 起降是产品四段剖面的入口，落在同一个闸上 |
| `ShipTelemetryReader` | `readTelemetry()` | 只读快照；把"可能没有"的量写成 `NaN` / `null`，不用 0 冒充 |

组合接口 `ShipOperations` 只做继承，不新增方法：

```kotlin
interface ShipOperations :
    ShipManeuverControl,
    ShipTierControl,
    ShipNavigationControl,
    ShipSurfaceControl,
    ShipTelemetryReader
```

**为什么按能力拆而不是一个大接口**：生产者看到的面越小，越不容易写出"顺手改档位"的路径；
将来虚拟操纵杆只依赖 `ShipManeuverControl`，信息台只依赖 `ShipTelemetryReader`。
组合根仍然只认 `ShipOperations`，所以接线只改一处。

### 2.2 单一所有者

| 状态 | 唯一写者 | 其他人 |
| --- | --- | --- |
| 船位、姿态、速度 | `flight`（`FlightDynamics` / `FlightSession`） | 只能通过 `ShipManeuverControl` 发杆位意图 |
| 档位 | `flight`（`TierController`） | 只能通过 `ShipTierControl` 请求 |
| 地表接近阶段、是否停靠 | `surface`（`SurfaceApproach`） | 组合根每帧采集进 `ShipTelemetry`；闸的 `phaseSource` 直接读它 |
| 航线游标与跳过记录 | `autopilot`（`RouteRunner`） | 只读经 `RouteDirector.runner` |
| 停靠闸判据 | `autopilot`（`DockedInputGate`，纯函数） | 两个入口（契约装饰器 / `FlightSession` 输入过滤）同源调用，不各存一份布尔 |

**不允许**出现第二份 `docked` 布尔：两份状态必然漂移，漂移的表现就是
"日志说锁了、船还在动"。

### 2.3 停靠闸做在**契约层**，同时接在输入链上

两层，判据同源，入口不同：

| 入口 | 位置 | 挡什么 |
| --- | --- | --- |
| 意图入口 | `DockedShipOperations`（装饰器） | 停靠时拒绝姿态、推力、档位、导航、降落、再次起飞；只放行 `requestTakeoff()` |
| 杆位入口 | `FlightSession(inputFilter = …)` | 停靠时把 `yaw/pitch/roll/strafe/longitudinal/throttle` 清零，并把前进速度钉在当前值（"锁住"≠"刹停"） |

`DockedShipOperations.readTelemetry()` 用权威 `phaseSource()` 覆盖 `surfacePhase` / `docked`，
所以即使宿主采集代码写错，航线也不会静默跑到错的分支。

### 2.4 帧驱动挪出组合根

`RouteDirector`（新）承担一帧的完整流程：读遥测 → 推 `RouteRunner` 阶段 → 经 `ShipOperations` 发意图，
产出结构化的 `RouteEvent` 列表。宿主只做两件事：构造遥测、把事件翻译成日志。
于是"产品拒绝降落怎么办""停靠后要不要起飞""没有任何推进者时会怎样"
全部可以在 JVM 里用假实现断言，不需要模拟器。

**A1 的消费者是"如实受理但不推进"**：`requestWaypointApproach` 只记一条日志并返回 `true`，
于是航线在等待超时后**可见地**跳过该航点（`RouteSkipReason.UNREACHABLE`）。
这一步的正确结果是"跑不完"，不是"到了"——真实推进属 A2。

### 2.5 明确不提供的入口

| 不提供 | 原因 |
| --- | --- |
| `setPosition` / `setAltitude` / `setAttitude` / `teleport` | 位置只能由飞控按限速与判定逐帧推进产生 |
| `setTargetSpeed(km/s)` | 档位 + 杆位才是产品定义的速度表达；直写目标速度会绕过档位状态机 |
| `forceDock` / `skipDescent` | 跳过接近四段等于伪造成功 |
| `setPhase(...)` | 阶段归 `surface`；航线只能读它、请求改变它 |

---

## 3. 被否决的方案

| 方案 | 否决理由 |
| --- | --- |
| 保留 `installDebugLand`，只把它挪到别处 | 跳变本身违规；换个位置仍然是"一帧到位"，而且会诱导下一个人继续用它 |
| 让 `RouteRunner` 直接持有宿主函数引用 | 测试仍要拉起 SDK；"删掉模块只改组合根"判据不成立 |
| 只做输入过滤、不做契约闸 | 档位 / 跃迁 / 降落不经过 `FlightInput`，锁了杆位仍能升档；新生产者还会各自绕开 |
| 只做契约闸、不接 `FlightSession` | 玩家杆位是另一条链路，停靠时仍能把船推走 |
| 一个大接口 `ShipControl` 全塞进去 | 生产者面过大，容易"顺手"改自己不该碰的能力；能力拆分成本几乎为零 |

---

## 4. 实施清单

| 文件 | 改动 |
| --- | --- |
| `autopilot/ShipOperations.kt` | 新增：`ShipWaypoint`、`ShipTelemetry`、4 个能力接口、`ShipTelemetryReader`、组合接口 |
| `autopilot/DockedShipOperations.kt` | 新增：停靠闸装饰器（意图入口） |
| `autopilot/RouteDirector.kt` | 新增：帧驱动 + `RouteEvent`（**不含**摆位、不含 SDK） |
| `autopilot/RouteRunner.kt` | `NEED_PLACE` → `SEEKING`；`notePlaced()` → `noteArrived()`；`notePlacementFailed()` → `noteNavigationFailed(reason)`；降落改为"先问产品、受理后才进 `DESCENDING`" |
| `autopilot/RouteProgress.kt` | 新增 `RouteSkipReason.UNREACHABLE` / `APPROACH_ABORTED` |
| `autopilot/RouteTarget.kt` | 新增 `toShipWaypoint()` |
| `flight/FlightSession.kt` | 新增 `inputFilter: (FlightInput) -> FlightInput`，在动力学之前应用 |
| `tablet/PortholeEditorHost.kt` | 删除 `installDebugLand` 与航段摆位；`advanceRoute` 只推 `RouteDirector`；实现 `hostShipOperations()` / `dockedShipOperations()`；`FlightSession` 接 `DockedInputGate.apply` |
| 测试 | `RouteDirectorTest`、`DockedShipOperationsTest`、`DockedFlightInputTest`（新）；`RouteRunnerTest`（改） |

---

## 5. 验收

| 判据 | 手段 | 结论 | 档位 |
| --- | --- | --- | --- |
| ① `rg "installDebugLand" app/src/main/java/com/spacetraveler/autopilot` 为 0 | ripgrep | 0 命中（产品路径已无摆位） | JVM 已验证 |
| ② 契约由假实现驱动时，`RouteRunner` 状态转移可测 | `RouteDirectorTest`（导航只发一次、超时跳过、降落被拒、停靠起飞、阶段不一致） | 全绿 | JVM 已验证 |
| ③ 没有任何推进者时，航线**跑不完但过程可见** | `RouteDirectorTest` 的不可达用例 | 15 s 后 `SKIPPED(UNREACHABLE)`，不伪造到达 | JVM 已验证 |
| ④ 停靠时意图被拒、未停靠时放行 | `DockedShipOperationsTest` | 全绿 | JVM 已验证 |
| ⑤ `docked` 接错必须变红 | `DockedFlightInputTest`（停靠 / 未停靠两条相反期望） | 全绿 | JVM 已验证 |
| ⑥ 模拟器里停靠时推杆船不动 | 需起模拟器 + 读数 | 未做（本步只到 JVM） | 未验证 |

命令：`.\gradlew.bat :app:testDebugUnitTest`（结果见本轮交接）。

---

## 6. 没覆盖的（明确留给后续）

1. **真实系内推进**（A2）：`requestWaypointApproach` 目前"受理但不推进"，所以自动航线在 A1 之后
   仍然到不了任何天体。这是**故意**的：消费者的实现属 A2，A1 只保证"不摆位、失败可见"。
2. **按距离 / ETA 的寻找超时**：`DEFAULT_SEEK_TIMEOUT_SECONDS = 15 s` 只服务 A1 的"暴露无推进者"；
   A2 接上真实巡航后必须换掉，否则几 AU 外的航点会被误判不可达。
3. **玩家停靠输入闸的 `DOCKED` 守卫**（A3）：`cancelLanding` 的早退、日志与实际一致、
   `route stop` 的阶段矛盾仍在 A3 处理；本步只接上闸本身。
4. **跃迁入口**：`ShipOperations` 有意不含 `requestWarpJump`；越界档与星系跃迁的语义（负责人待拍板）
   未定之前不抽接口，避免先固定一个会漂的形状。
5. **真机 / 模拟器读数**：本轮未起模拟器；"停靠时推杆船不动"仍记 `未验证`。

---

## 7. 后果

- **好的**：任何新输入源（虚拟操纵杆、手柄重映射、全息信息台）都只需要实现"发意图"，
  不会出现第二个绕过飞控的写位置路径；停靠锁从此有单一判据与两条强制入口。
- **代价**：多了一层接口与装饰器；A1 阶段自动航线"看得见地失败"，看起来比之前"更差"——
  但之前那个"到得了"是摆位伪造的，按原则 1 不能算实现。
- **必须遵守**：以后给 `autopilot` 加能力，先问"这是意图还是状态"；是状态就不许进契约。

---

## 8. 追加（2026-11-23）：生产者侧契约与操纵混音器（`P3-C9`）

### 8.1 补的是什么缺口

§2.1 只定义了**消费者侧**（谁能把意图落成动作）。"发意图的人"在 A1 之后仍是隐式的：
玩家轮盘 / 手柄直接写 `FlightControl.setAxis`，自动驾驶转向（`advanceWaypointApproach`）
也在同一函数里直接写三根轴。两个来源同时存在时，**谁在开船是时间顺序的偶然产物**。

### 8.2 决策

| 新增 | 内容 |
| --- | --- |
| `ShipIntentProducer` | 生产者身份：`producerId`（注册键 + 日志标识，必须唯一）+ `priority`（大者优先，必须非负） |
| `ShipManeuverProducer` | 每帧采集口 `pollManeuver(): ShipManeuverIntent?`；`null` = **本帧不握杆**（不是"回中"） |
| `ShipManeuverIntent` | 杆位口径的不可变意图：`yaw/pitch/roll ∈ [-1,1]`、`thrustLever ∈ [0,1]` 或 `null`（不管杆位） |
| `ShipManeuverMixer` | 注册表 + 每帧只取一个生效者交给 `ShipManeuverControl`；松手 / 注销补**一帧**回中；被拒不锁存 |

四条规则（都是可测纯逻辑）：**不叠加**（杆位相加会越界且相互抵消）、
**松手只发一帧回中且不动推力杆**（杆位是保持量）、**同优先级后注册者胜**、
**每个生产者每帧只 poll 一次**。

### 8.3 为什么本轮不接任何产品生产者

玩家轮盘尚未注册成生产者。此时若把自动驾驶转向接进混音器，到站"松手回中"会写一帧零杆位，
**跟玩家正握着的手抢杆**。规则只说一半比不说更危险，所以本轮只交付契约 + 机制 + 判据，
接线按三步留给虚拟操纵杆落地那一轮（玩家输入 → 自动驾驶 → 组合根注册三行 + 删三行直接写轴）。

### 8.4 验收

`ShipManeuverMixerTest` 11 例（JVM 已验证），全量 328 类 3116 例 0 失败。
模拟器本轮无可观察行为（产品生产者 0 个），不记"模拟器已验证"。
详见 [修改报告](../changes/2026-11-23-ship-intent-producers.md)。
