# 自动驾驶与航线（现行设计）

> 口径来源：[`changes/2026-11-20-landing-dock-and-takeoff.md`](../changes/2026-11-20-landing-dock-and-takeoff.md)
> 与 [`requirements/notes-2026-11-20.md`](../requirements/notes-2026-11-20.md)。
> 本文只写**现在是什么**；为什么这样改看修改报告。

## 1. 边界

| 属于本功能 | 不属于本功能 |
| --- | --- |
| 航线（去哪、降落还是路过）、执行游标、跳过策略 | 飞船位姿与动力学（`flight/`） |
| 地表停靠四段（200 m 摆平 → 扫描 → 垂直下降 → 5 m 停靠） | 落点判定与全息盘（`landing/`） |
| 停靠时的输入闸、起飞按钮流程 | 跃迁分级下潜（`warp/`） |

速率只有一条律：`landing/ReactionSpeedLaw`，`v = max(h/5, 1 m/s)`。
降落时 `h` = 到接触面的剩余距离；起飞时 `h` = 到 100 m 目标高度的剩余距离。

**锁定目标不属本功能**：航线控制器只是 `warp.target` 的**外部指令调用方之一**（另两个是玩家点
平板、测试模块发调试指令）。游戏机制本身**不得在无外部指令时自动写** `warp.target`；
写入必须走同一个入口（单一所有者），见
[`changes/2026-11-21-design-review-rulings.md`](../changes/2026-11-21-design-review-rulings.md) §2.6。

## 1.1 驱动方式硬约束（2026-11-22）

**自动驾驶是玩家操作的替代者，不是导演。** 依据
[`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四 与
[`changes/2026-11-22-first-principles-and-autopilot-control.md`](../changes/2026-11-22-first-principles-and-autopilot-control.md)。

| 允许 | 禁止 |
| --- | --- |
| 发姿态 / 推力 / 档位 / 锁定 / 降落 / 起飞**意图** | 直接设定飞船位置 / 姿态 / 高度 |
| 读只读状态（遥测 / 判定 / 档位 / 相位） | 直改档位状态机内部、跳过充能或下潜 |
| 按飞控规则等待（READY / 接管 / 窗口） | 用 `delay()` 或传送制造"已到位" |
| 失败时放弃该航点并记原因 | 失败时把船摆到目标点"保证流程走完" |

必须遵守的飞控机制：近目标自动降档、视界 / 接近走廊限速、强制退巡航 / 退跃迁、
停靠输入闸（`DockedInputGate`）与起飞解锁、地表接近四段与起飞剖面、接管门。

**故本章 §1 的边界表不再意味着"位姿不归本功能管"**：位姿的**写入**仍归 `flight/`，
但航线的每一段到达都必须由它**通过操作接口驱动**产生，而不是由调试摆位代劳。

### 1.1.1 「跳变」与「连续运动学」

| 形态 | 判定 | 本项目实例 |
| --- | --- | --- |
| 一帧之内从 A 挪到 B，中间没有过程 | **跳变，禁止** | `installDebugLand` 摆到 150 m 上空 |
| 每帧按时间剖面推进连续量，且仍受限速与判定约束 | **允许**，文档须注明"运动学非动力学" | `SurfaceApproach` 的下降 / 起飞剖面、`WarpApproachPlanner` 的逼近调速 |

判据：把中间帧录下来，能不能看出"船在飞"。看不出 = 跳变。

### 1.1.2 调试通道的边界

`installDebugLand` 只允许出现在两处：调试指令（`land` / `route` 的调试实现）与单测前置条件
（测试名必须写清"从摆位开始"）。**不得**被 `RouteRunner` 当作"到达下一航点"的手段。

### 1.1.3 已落地：飞船操作接口（A1，2026-11-22）

`autopilot` 与飞控之间现在只有一条通道 `ShipOperations`（四个能力接口 + 只读遥测）
与一个帧驱动 `RouteDirector`；`RouteRunner` 只发意图、只读遥测，**不持有宿主、不摆位**。
决策与验收见 [`ADR-0027`](../architecture/ADR-0027-ship-control-interface.md)。

| 现在的形态 | 说明 |
| --- | --- |
| 意图入口 | `ShipManeuverControl`（姿态 / 推力杆）、`ShipTierControl`（档位）、`ShipNavigationControl`（去 / 取消）、`ShipSurfaceControl`（降落 / 起飞 / 中止） |
| 只读入口 | `ShipTelemetryReader.readTelemetry()` → 不可变 `ShipTelemetry`（阶段 / 停靠 / 高度 / 落点判定 / 档位） |
| 停靠闸 | `DockedShipOperations`（意图层）+ `FlightSession(inputFilter = …)`（杆位层），判据同源 `DockedInputGate` |
| 帧驱动 | `RouteDirector.advance(dt)` → `RouteEvent` 列表，宿主只负责把事件翻译成日志 |

**A1 阶段的导航消费者是"如实受理但不推进"**：`requestWaypointApproach` 只记日志并返回 `true`，
所以自动航线会在 `SEEK` 超时后**可见地**跳过航点（`RouteSkipReason.UNREACHABLE`）。
这是正确结果，不是缺陷——真实推进属 `A2`。

### 1.1.4 已落地：航线驱动的系内真实巡航（A2，2026-11-22）

航段不再有"到达摆位"：`PortholeEditorHost.advanceWaypointApproach` 每帧只发**意图**，
位置由飞控的系内巡航积分推进。设计取舍与验证见
[`changes/2026-11-22-system-cruise-autopilot.md`](../changes/2026-11-22-system-cruise-autopilot.md)。

| 环节 | 口径 |
| --- | --- |
| 转向 | `ApproachSteering`（纯函数）：目标方向转到船体系 → 偏航 / 俯仰轴；死区 1.0°，满舵 28.6°（`0.5 rad`） |
| 档位 | 壳外 2 倍 `SUPERCRUISE`；壳内 2 倍 `SUBLIGHT`（早于 72.5° 强制退巡航角）；`upshiftLocked` 期间恒 `SUBLIGHT` |
| 杆位 | 超巡 `0.95`（低于 0.96 跳变区）；亚光速 `1.0`；到站清轴 + 杆位回零速位置 `0.50` |
| 位移 | 由飞控推进，受 `ApproachCorridor.clampedStepAu`（闭合速度 ≤ 距离 ÷ 10 s）、`gravityWellCappedStepAu`、`clampOutsideCruiseShellDouble` 夹取 |
| 到站 | 球心距 ≤ 接近壳 `shellAu = radiusAu / sin(72.5°)` ⇒ 写 `waypointArrivedLabel`，交回 `SurfaceApproach` |
| 等到达超时 | **无进展** 180 s：`targetDistanceAu` 每缩 1%（`SEEK_PROGRESS_FRACTION`）清零计时 |
| 降落目标校验 | `LandingTargetGuard`：候选天体必须就是导航目标，否则 `Rejected(TARGET_HAS_NO_TERRAIN)`（BUG-0172） |
| 不可降落目标 | 到站 → 拒绝 → 重试一次 → 跳过该航点（`RouteSkipReason.LANDING_REJECTED`），**船位不动** |

### 1.1.5 已落地：意图生产者与操纵混音器（C9，2026-11-23，**只做接口**）

"发意图的人"从此有名字：新增 `ShipIntentProducer`（身份 + 优先级）、`ShipManeuverProducer`
（每帧 `pollManeuver()`）与 `ShipManeuverIntent`（杆位口径的不可变意图），
由 `ShipManeuverMixer` 合成一帧交给 `ShipManeuverControl`。
取舍与"为什么本轮不接线"见 [`changes/2026-11-23-ship-intent-producers.md`](../changes/2026-11-23-ship-intent-producers.md)。

| 规则 | 口径 |
| --- | --- |
| 谁生效 | 每帧**只有一个**生产者生效：`priority` 大者胜，同优先级**后注册者**胜；不叠加 |
| 松手 | `pollManeuver()` 返回 `null` ⇒ 混音器补**一帧** `(0,0,0)`，**不动推力杆**；之后不再写 |
| 注销 | 认领者被 `unregister` ⇒ 下一帧走同一套回中 |
| 被拒 | 契约拒绝（停靠闸 / 无飞行会话）⇒ 本帧不认领、不锁存，下一帧继续问 |
| 夹紧 | 越界杆位在混音器里夹到 `[-1,1]` / `[0,1]`，生产者不必自己保证范围 |
| 采集 | 每个生产者每帧**只 poll 一次**（实现不许在读的时候做重活） |

**开关条件（重要）**：混音器目前**没有产品生产者**。启用前必须先把**玩家轮盘 / 手柄**
与**自动驾驶转向**都注册成生产者 —— 否则自动驾驶到站"松手回中"会写一帧零杆位，
跟玩家正握着的手抢杆。接线分三步（各一处）：玩家输入生产者 → 自动驾驶生产者 →
组合根注册三行 + 删掉 `advanceWaypointApproach` 里直接写轴的三行。

## 2. 航线契约（`com.spacetraveler.autopilot`，纯领域）

| 类型 | 职责 |
| --- | --- |
| `RouteAction` | **航线航点**的动作，只有 `FLYBY`（无动作 / 路过）与 `LAND`（降落）两种。动作是航点的属性，不是航段终点 |
| `RouteTarget` | **航线航点** = 天体标签 + 纬度（北正 `[-90, 90]`）+ 经度（东经正 `[0, 360)`）+ 动作。纬度 / 经度只在 `LAND` 时有意义（`FLYBY` 不落到地表） |
| `RoutePlan` | 只读航点列表 + 文本格式 `动作\|天体\|纬度\|经度`（`#` 行与空行跳过，失败带行号） |
| `RouteDraft` | 玩家的**半成品航线**（P3-C3）：只描述"想飞什么"，不启动任何东西；每次编辑返回新实例，`plan()` 才交给执行器；文本编解码复用 `RoutePlan` |
| `RouteRunInfo` | 执行状态的**只读快照**（每帧从 `RouteRunner` 抽）：运行 / 结束 / 第几站 / 跳过数 / 提前结束原因，界面只消费它 |
| `RouteProgress` | 执行游标：`advance()` 正常到达、`skip(reason)` 跳过下一点、`isAtLastWaypoint` |
| `RouteRunner` | 阶段机：`SEEKING`（发导航意图并等遥测到达）→ `WAITING_SITE`（等落点 + 产品受理）→ `DESCENDING`（等停靠）→ `TAKING_OFF`（等起飞到位）；**只由 `RouteDirector` 推** |
| `ShipOperations` 及 4 个能力接口 | 与飞控之间的唯一通道（ADR-0027）：姿态 / 推力、档位、导航、起降意图 + 只读遥测 |
| `DockedShipOperations` | 契约层停靠闸：`DOCKED` 时只放行 `requestTakeoff()` |
| `RouteDirector` | 一帧驱动：读 `ShipTelemetry` → 推 `RouteRunner` → 发意图 → 产出 `RouteEvent`；不含 SDK、不含摆位 |
| `DockedInputGate` | 5 m 停靠时的输入闸（纯函数），并回答"档位 / 跃迁 / 降落 / 起飞"四个开关 |
| `SurfaceApproach` | **地表接近状态机**（纯逻辑）：给一帧读数（离地 / 倾角 / 脚下是否 READY），给回本帧指令（目标高度 / 水平速度 / 是否调平 / 是否停靠） |
| `SurfaceGeometry` | 纯几何：船体倾角（船体上方向 vs 当地天顶）、扫描段的东向漂移方向 |

### 2.1 航线航点的语义（2026-11-21 负责人确认）

| 规则 | 说明 |
| --- | --- |
| 航点 = **某个天体附近** | 不是一个具体高度点。裸称「航点」在航线语境下指航线航点；跃迁语境的「航点」是上级结构（星系团 / 星系），两者不同，见 [`glossary.md`](../glossary.md) |
| 动作二选一 | **无动作（`FLYBY`，路过）** 或 **降落（`LAND`）**；`LAND` 额外挂**天体降落点坐标**（纬度 / 经度） |
| 路过不停 | `FLYBY` 不停靠、不锁输入，到达判定按"经过"（判据未定，见 §5） |
| 降落后必须起飞才能走 | `LAND` 停靠后要去下一个航点，**必须先起飞**（升到 100 m 的起飞流程走完），之后才继续按航线飞。不存在"停靠状态下直接续飞" |

**跳过语义**（拍板）：落点不可用 / 被云顶拦住 / 逃逸锥干扰 / 扫描超时 → **跳过下一点**，
不降落但继续飞；原因写进 `SkippedWaypoint`，HUD 与日志直接读 `RouteSkipReason.label`。
`RouteSkipReason.NOT_LANDABLE` 现在只作**防御分支**保留（所有天体都可降之后，正常路径不该命中）。

**A4（2026-11-22）：请求开始接近 ≠ 落点已经 READY。**
`requestLanding` 只要求"有落点评估 + 目标天体已记下"，判定 `SLOPE` / `ROUGH` 时照样进入
`LEVEL` → `SCAN`，由扫描段横向找可落点；60 s 仍找不到才按上面的口径跳过。
产品入口的回答是三态（`LandingAttempt`）：受理 / 下一帧再试 / 拒绝（带具体原因），
拒绝原因**原样**进 `RouteEvent.detail`，不再出现"原因被记成 `SCAN_TIMEOUT`"。

## 3. 状态机（地表停靠）

```
APPROACH ─降到 200 m→ LEVEL ─倾角≤5°且保持 0.5 s→ SCAN ─找到 READY 点→ DESCENT ─5 m→ DOCKED
                        ↑                          │
                        └── 扫描超时：跳过该航点 ←───┘
DOCKED ─点「起飞」（或航线还有下一段）→ TAKEOFF（升到 100 m）─→ 还有下一段：续飞 / 没有：交出控制
```

> 航线的最后一个航点是 `LAND` 时，落地即航线结束、船停在 5 m，**不会自己起飞**；
> 起飞按钮是玩家动作。有下一段时由自动驾驶发起同一个 `TAKEOFF`，到 100 m 立刻续飞。

阶段名的**代码口径**就是 `SurfacePhase` 的枚举名：`IDLE` / `APPROACH` / `LEVEL` / `SCAN` /
`DESCENT` / `DOCKED` / `TAKEOFF`（日志与 `landing status` 直接打 `name`，不另起中文码）。

| 段 | 关键约束 |
| --- | --- |
| `APPROACH` | 从任意高度降到 200 m；速率 `max(h/5, 1)`，`h` = 距 200 m 的剩余高度 |
| `LEVEL` | **保持进入时的高度**（> 200 m 时为 200 m；≤ 200 m 手动降落时就是当前高度，不会把船顶回去），船底对当地水平面调平（`GroundSkyOrientation.leveledShipAttitude`，指数逼近 τ = 0.4 s） |
| `SCAN` | 高度保持不变，沿当地东向 20 m/s 慢速飞，每 200 ms 重判 37 点足迹；画面用全息盘，视距不动 40 km |
| `DESCENT` | 垂直下降，速率走 `ReactionSpeedLaw`，逐帧不越 5 m；收尾时**精确摆到 5.000 m**；下降全程保持**水平姿态** |
| `DOCKED` | **位姿锁定**：位置钉 5 m、姿态 = 到点那一刻的贴地姿态；**输入闸实测生效**（杆位 / 姿态清零并保持前进速度，档位 / 跃迁 / 导航 / 再降落由契约拒绝），只有「起飞」能解 |
| `TAKEOFF` | 速率同一条律，`h` = 距 100 m 的剩余高度；到 100 m 后切回 `FLIGHT` 地板并交出控制 |

**末段姿态贴地（2026-11-21 要求，未实现）**：降到 5 m 的那一帧，船体姿态要**与当地地面水平倾角
贴合**（取 `LandingSite` 拟合平面的法线），而不是固定为"当地水平面"。现在的 `DESCENT` / `DOCKED`
都传 `levelAttitude = false`，即保持 `LEVEL` 段调平后的姿态 ⇒ 斜坡上停靠会看起来"悬在水平面上"。

**两条"离开地表"的路径必须分开**：航段离开（自动驾驶在 `LAND` 停靠后发起，
**同样走 100 m 起飞流程**，只是到 100 m 立刻续飞、不设停留节拍）≠ 起飞按钮
（玩家发起，100 m 是流程完成态并把控制交回玩家）。两条路径共用同一个 `TAKEOFF` 阶段，
不允许"停靠状态下直接续飞"。

## 4. 当前实现状态（2026-11-22）

| 项 | 状态 |
| --- | --- |
| `ReactionSpeedLaw`（降落与起飞共用） | 已实现，JVM 锁住 |
| 航线数据模型 / 文本持久化 / 游标 / 停靠输入闸 | 已实现，JVM 锁住 |
| 状态机 `SurfaceApproach`（`APPROACH` … `DOCKED` … `TAKEOFF`） | 已实现，JVM 锁住（全程时序） |
| 接进组合根：驾驶台「降落」/「起飞」、`landing start` / `landing takeoff` | 已实现，模拟器已验证（150 m → 5.000 m 停靠 22.0 s；起飞 → 100 m 19.8 s） |
| **航线执行器（A1 契约版）**：`RouteDirector` 每帧推 `RouteRunner`，只经 `ShipOperations` 发意图；导航消费者目前"受理但不推进"，所以航线会超时跳过并记 `UNREACHABLE` | 已实现，JVM 锁住（`RouteDirectorTest` 13 例） |
| **地表接近完备（A4，2026-11-22）** | 已实现：① 请求接近不再要求 `READY`（`SCAN` 可进入）；② `DESCENDING` 120 s / `TAKING_OFF` 45 s 超时，超时先中止接近或结束航线（`ROUTE_ABORTED`），不把已停靠的航点记成跳过；③ 产品三态回答（`LandingAttempt`）→ 受理 / 等 / 拒绝，拒绝原因原样进事件。JVM 锁住 6 例；模拟器已验证整条链路（见 §4.1） |
| **停靠输入闸接线（A1b）** | 已实现：`DockedShipOperations`（意图）+ `FlightSession.inputFilter`（杆位）；JVM 锁住（`DockedShipOperationsTest` / `DockedFlightInputTest`） |
| **停靠态中止接近的守卫（A3，2026-11-22）** | 已实现：`DockedInputGate.allowsLandingCancel` 同时管契约层（`abortLanding`）与组合根（`cancelLanding` 早退），停靠态拒绝并打日志；模拟器已验证（`shipops abort` → 拒绝、模式/阶段不变） |
| **停靠态读数核对入口（A3）** | `shipops status` / `shipops tier <档位>` / `shipops abort`：经 `ShipOperations` 契约请求一次，用来验闸；**调试专用，产品路径不得复用** |
| **87 m 上下同高度取证（`landing hover <米>`，2026-11-23）** | 已实现：`SurfacePhase.HOVER` 在 `5 m … 200 m` 之间任意高度静态停留，逐帧按 `ReactionSpeedLaw` 逼近（不瞬移、不锁存、不绕飞控判据）；停靠态拒绝。**调试专用**（`P2-B4` 的 A/B 入口，产品路径不复用） |
| **航线驱动的系内真实巡航（A2，2026-11-22）** | 已实现：`ApproachSteering` 转向轴 + 距离驱动档位 / 杆位，位移由飞控 `advanceSystemCruise` 推进；到站判据 = 接近壳 `radius/sin(72.5°)`；等到达改"无进展"超时；降落目标校验 `LandingTargetGuard`。JVM 锁住（`ApproachSteeringTest` 7 例 / `RouteDirectorTest` 进度超时 3 例 / `LandingTargetGuardTest` 4 例）；模拟器已验证（见 §4.1.1） |
| **航点选择 UI + 航线持久化（P3-C3，2026-11-23）** | 已实现：平板导航页「航线」区（加入锁定目标 / 逐行移除 / 清空 / 开始 ⇄ 停止 / 反馈行），草稿经 `SharedPreferences("route_plan")` 整条一段文本落盘、重启恢复，运行中禁止改草稿；调试通道 `route draft\|add\|remove\|clear\|start`。读数与未验证边界见 §4.2 |
| **跨行星系跃迁段由航线驱动**（A5）、航线进度上 HUD | **未实现**（草稿目前只接受**本系**天体；HUD 侧属 `P3-C5`） |
| **末段姿态贴地 + 位姿锁定** | **未实现**：`DESCENT` / `DOCKED` 都是 `levelAttitude = false`，姿态停在 `LEVEL` 的调平结果；`DOCKED` 只钉位置不锁姿态 |
| 气巨 / 恒星 / 中子星 / 白矮星的平坦伪高度场 | **已实现**（`P2-B7`，2026-11-23）：气巨 / 冰巨 / 恒星 / 中子星 / 白矮星在 5 m 停靠，落点恒 `READY`；**黑洞仍不开放**（地面画面未定） |
| 停靠时 `landedLatched` 的读数一致性（起飞爬升中仍读到 true） | 已知残留：只影响 `landing status` 的锁存一栏，按钮与流程已按 `SurfacePhase` 判 |

### 4.1 A4 模拟器验收读数（2026-11-22，`emulator-5554`，地球）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 降落全链路（`land 150 2` → `landing start`） | `阶段=LEVEL` → `DESCENT`（离地 150 → 5.1 m 连续 22 s）→ `DOCKED`（5.000 m，锁存=true） | `模拟器已验证` |
| 停靠态请求降落给出**具体**原因 | `landing start` → `LANDING: 被拒绝（已停靠，离开停靠只有起飞）` | `模拟器已验证` |
| 起飞时长（用于定超时） | 5 m → 99.3 m 用 19 s，t+21 s 回 `IDLE`；两次实测均 ≈ 19.8 s | `模拟器已验证` |
| 两航点航线端到端 | 地球：`DESCENDING` → 停靠 → `TAKING_OFF`（19.8 s，未触发 45 s 超时）→ `SEEKING`；谷神星：15 s 后 `跳过 原因=航点不可达`（A2 未做，正确结果） | `模拟器已验证` |
| `SCAN` 在非 READY 落点可达 | **未在模拟器造出非 READY 落点**（地球 150 m 采样 5 个经纬度全是 `READY`，倾角 5.1° / 起伏 0.13 m 也仍是 READY）；该判据只有 JVM 用例 `脚印判定未就绪时也允许请求接近` | `JVM 已验证`（模拟器侧 `未验证`） |

### 4.1.1 A2 模拟器验收读数（2026-11-22，`emulator-5554`）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 岩质双站全程 | `land 200000 2` → `route start LAND\|地球\|0\|0;LAND\|火星\|0\|0`：地球 `APPROACH`→`DESCENT`→停靠 5 m → 自动起飞 → 火星 `SEEKING` **135 s**（无假超时）→ `NAV-ARRIVE` → `DESCENT` 82 s → `DOCKED 5.000 m`，`航线完成 天体=火星 跳过=0` | `模拟器已验证` |
| 长航段不假超时 | `谷神星 → 海王星`（31 AU）连续飞 >400 s，`SEEK` 计时被进度反复清零；`谷神星 → 地球` 单段 159 s | `模拟器已验证` |
| 不可降落航点不动船 | `land 200000 8` → `route start LAND\|海王星\|0\|0`：`LANDING: 拒绝接近 原因=目标天体没有可降落的地形 导航目标=海王星 候选天体=冥王星` → `跳过=1`；前后 `船位=(-22.61530, 0.00007, -19.81781)AU` 逐位一致 | `模拟器已验证` |
| 到站日志不再印别人的离地数 | `ROUTE: 已到航点上空 天体=海王星 离地=—（落点判定天体=冥王星 不是本航点）` | `模拟器已验证` |
| 转向轴在末段收敛 | `NAV: 飞向 天体=火星 偏差=1.4° 偏航=0.00 俯仰=-0.04`（死区 1.0° 内） | `模拟器已验证` |

### 4.2 P3-C3 模拟器验收读数（2026-11-23，`emulator-5554`，太阳系）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 加入航点 | `route add 火星` → `共 1 个航点`；`route add 谷神星` → `共 2 个`；`route draft` = `航点=2 · 1.火星(LAND) 2.谷神星(LAND)` | `模拟器已验证` |
| 非本系天体被拒 | `route add 比邻星` → `本系没有「比邻星」；可用：太阳 / 水星 / … / 月球` | `模拟器已验证` |
| **重启回读** | `force-stop` + 冷启动 + 进场景后 `route draft` 仍是 `航点=2 · 1.火星 2.谷神星` | `模拟器已验证` |
| 草稿启动 / 运行读数 | `route start` → `已开始 航点=2 首个=火星`；`route status` = `运行=true 阶段=SEEKING 航点=1/2 天体=火星` | `模拟器已验证` |
| 运行中禁改 | `route add 地球` / `route remove 1` → 都回 `正在运行，先「停止」再改航点` | `模拟器已验证` |
| 停止 / 移除 | `route stop` → `运行=false`；`route remove 1` → `已移除 火星（剩 1 个航点）` | `模拟器已验证` |
| 清空 + 空草稿启动 | `route clear` → `草稿已清空（存档一并清除）`；`route start` → `草稿是空的…`；重启后 `航点=0`（存档确实清了） | `模拟器已验证` |
| 导航页可打开 | `tablet show` + `tablet navigation` → `路线=NavigationApp`，无崩溃、无异常日志 | `模拟器已验证（仅"能打开且不崩"）` |

**未验证**：

- **平板航线区的像素 / 人眼判据**：`tablet show` 与 `tablet hide` 两帧逐像素差 **0.00%**
  —— 这台模拟器的空间层截图是冻结的（KB C20 / C62）。按钮**行为**由调试通道覆盖
  （调的是与 `onClick` 相同的函数），长相 / 换行只能人工看真机或录像。
- **面板按钮的真实点击**（KB C13）；**真机**整条链未装包。

## 5. 未决

1. 扫描段水平速度与超时**已定为** 20 m/s / 60 s（`SurfaceApproach` 常量），是否要在真机上按观感再调。
2. 「跳过」在 HUD 上停留多久。
3. 特殊天体（恒星 / 黑洞 / 致密星）的**降落画面**：恒星 / 中子星 / 白矮星的接触面与停靠**已接入**（`P2-B7`，2026-11-23），
   画面用既有 `PhotosphereSurfacePainter`；**黑洞仍无口径** —— 视界不发光，"地面"画什么未定，暂不开放降落。
4. 起飞爬升期间 `landedLatched` 仍为 true：要不要在离开地板那一帧就清掉（现在只影响一行读数）。
5. **`FLYBY` 的"到达"判据**：按角度（进入天体 60° 停靠窗）还是按距离（最近距离 ≤ X）未定；
   `RouteProgress` 的实现要先于它拍板。
6. **末段姿态贴地的角度上限**：地面坡度上限 30°，船体贴 30° 坡时舷窗 / HUD 朝向是否穿帮只能真机看。
