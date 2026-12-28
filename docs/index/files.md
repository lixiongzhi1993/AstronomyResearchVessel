# 文件索引

> **人写，脚本校验**：`python tools/index/build_index.py --check` 要求
> `app/src` 下每个 `.kt` 在这里都有一行，且探针列不能是 `TODO`。
> 新增 / 删除 / 改名文件时**必须**同步本表（这是"维护索引"任务的必做项）。
>
> 一行 = 文件 + **语义探针**（想不起文件名时会去搜的词）+ 一句话职责。
> 函数级探针不在这里 —— 在 [`symbols.md`](symbols.md)（自动生成）。

## `app` · 入口

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/Main.kt` | 入口, 容器声明, stage id, 启动 intent, 全部窗口 | 应用所有空间容器的声明入口与启动参数常量 |

## `atmosphere` · 气巨 / 冰巨的高程轴与画面配方（2026-11-23 起）

> 纯领域，禁 SDK：**高程轴**（气压 ↔ 高度）与**画面配方**（光谱海 / 云墙 / 贴身云团）都在这里出，
> 由 `surface` 的适配层与 GPU 窗面取用。改颜色只改这里，改公式要同时改两份 GLSL。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/atmosphere/DeepAtmosphereProfile.kt` | 气巨深度剖面, 流体层顶, 10 bar, 1 bar 高程, 标高, 光学厚度倍数, 只有高程, 不再决定画面 | 气巨 / 冰巨的**高程剖面**纯函数（2026-11-23 第二版瘦身）：只回答「高程 ↔ 气压」（10 bar → 1 bar）、标高、可见光光学厚度倍数。`fluidPhase` / `filterInto` / 云层带 / 云柱 / `deckBlend` **已删除** |
| `app/src/main/java/com/spacetraveler/atmosphere/GasGiantSeaSkin.kt` | 光谱海, 云墙, 贴身云团, 天体光谱色, 深红, 深绿, 深蓝, 种子选色, 涟漪, 45 m, 距离雾, 雾距随高度, 900–4500 m, 84 m 格子, 26–62 m, 任何高度都有云, 云不跟眼走, 天空不透明, 没有星空, p0..p4 色板, 零分配 | 气巨 / 冰巨的**画面配方**（2026-11-23 用户口径）：`seaColorInto`（光谱海 + 解析涟漪 + **眼高相关的距离雾**，2026-11-30 起）、`skyColorInto`（不透明云墙 + 贴身云团）、`cloudAlpha`（84 m 格 × 8 团解析球）；`palette` 的 `p0..p4` 也是 GPU 窗面的色板端口 |
| `app/src/main/java/com/spacetraveler/atmosphere/GasGiantWeather.kt` | 气巨天气场, 纬向风, 行波, 涡旋, 风暴, 时间演化, 平流不变性, 纯函数, 零分配, 种子确定性, A 方案大涡, 0.5-1.8 km | 气巨 / 冰巨流体层顶的天气场：风向量与涡旋表由种子确定性给出，密度 = (种子, 东, 北, 时间) 的纯函数；热路径零分配（复用 `Sample`），`P2-B9` ④ 的唯一数据源 |
| `app/src/test/java/com/spacetraveler/atmosphere/DeepAtmosphereTest.kt` | 深度剖面锁, 10 bar, 1 bar, 标高, 光谱色确定性, 色族至少 4 种, 不是糊黑, 云比海亮, 涟漪起伏, 远处吃成云墙, 任何高度有云, 云不跟眼走, 平视有云 | 高程轴 + 光谱海的纯函数事实锁（13 例）：气压单调、光谱色同种子同色、云团高度不变性、天空 100% 不透明 |
| `app/src/test/java/com/spacetraveler/atmosphere/GasGiantWeatherTest.kt` | 天气场锁, 逐位确定性, 种子不同天气不同, 30 s 会变, 平流不变性, 涡心等于强度, 半圈翻转, 值域 ±1, 负时间按 0, 参数范围 | `GasGiantWeather` 的 9 条纯函数锁：同 (种子, 位置, 时间) 逐位相等、沿风向平移不改变密度、涡旋只影响自己周围、风暴参数都在设计范围内 |

## `autopilot` · 航线与地表停靠契约（2026-11-21 起）

> 纯领域 + 一个输入闸：**禁止** `import com.pico.spatial.*`（航线不认识 SDK）。
> 位姿换算 / 状态机驱动在后续阶段接进来，都必须在适配层完成。
> 降落与起飞的速率共用 `landing/ReactionSpeedLaw`，本包不另写一条律。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/autopilot/RouteTarget.kt` | 航点, 航线, 降落还是路过, 经纬度, 北纬为正, 东经零到三百六十, 天体标签, 文本行 | 航线上的一个航点：去哪颗天体、落在哪个经纬度、到那要不要降落；带校验与一行文本编码。 |
| `app/src/main/java/com/spacetraveler/autopilot/RoutePlan.kt` | 航线, 航点列表, 文本格式, 版本头, 注释行, 解析失败带行号, 西经折算, 只读 | 一条航线 + 它的文本格式（`LAND\|天体\|纬度\|经度`）：编码与解析成对，解析失败给出行号。 |
| `app/src/main/java/com/spacetraveler/autopilot/GroundTrackAlign.kt` | 落点对准, 大圆距离, 球面旋转, 罗德里格斯, 分离角, 弧长, 末端夹住, 不越过目标, 极点反向不出NaN, 纯几何 | 落点对准的纯几何（BUG-0191）：两方向的大圆分离角 / 弧长，以及绕 `normalize(from × to)` 的精确球面步进（角步长 = 米 / 半径，末端被剩余角夹住）。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteProgress.kt` | 航线游标, 当前航点, 跳过下一点, 跳过原因, 走完, 最后一个航点, 空航线结束 | 航线执行游标：前进 / 跳过（记原因）/ 走完判定；只在最后一步用 `isAtLastWaypoint`。 |
| `app/src/main/java/com/spacetraveler/autopilot/SurfaceApproach.kt` | 地表接近, 状态机, 二百米摆平, 扫描落点, 垂直下降, 五米停靠, 起飞一百米, 扫描超时跳过, 阶段, 落点对准, 大圆弧横移, 横向误差, 低空入口对准, 一百米容差, 对准爬升, 反解高度, 天线高度上限, 降回摆平高度, 只升不降 | 地表接近状态机（纯逻辑）：从任意高度降到 200 m 摆平、慢速扫描找落点、垂直降到 5 m 停靠、起飞到 100 m；有落点请求且横向残差 > 100 m 时先保持高度沿大圆弧横移（`APPROACH` 与低空入口的 `LEVEL`）；横距 ≥ 5 km 时先连续爬到反解高度（上限 `alignCeilingM`）再横移，对准后降回摆平高度才扫描。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteRunner.kt` | 航线执行器, 执行阶段, 导航意图, 等到达, 等落点, 停靠后起飞, 最后一个点不飞, 跳过当前点, 起飞超时, 提前结束原因, 下降超时明确中止, 不记跳过, 纯逻辑 | 航线阶段机（纯逻辑）：`SEEKING → WAITING_SITE → DESCENDING → TAKING_OFF`，只回答"该不该发导航 / 该不该请求降落 / 停靠后要不要起飞 / 是否走完"；起飞超时、下降无进展超时都结束航线并记 `abortReason`（`noteDescentTimeout`，**不记成跳过**）；不摆位、不读 SDK、不自己发意图。 |
| `app/src/main/java/com/spacetraveler/autopilot/ShipOperations.kt` | 飞船操作接口, 发意图, 只读遥测, 姿态推力杆, 档位请求, 导航意图, 起降请求, 降落三态, 可重试, 拒绝原因, 没有 setPosition, 没有 teleport | 与飞控之间的唯一契约（ADR-0027）：4 个按能力拆的意图接口 + 只读遥测；`requestLanding` 回 `LandingAttempt`（受理 / 可重试 / 拒绝 + `LandingRejectReason`），不要求落点已 `READY`；参数是操作台杆位，不是角度 / 位移。 |
| `app/src/main/java/com/spacetraveler/autopilot/ShipIntentProducers.kt` | 意图生产者, 操作源, 注册表, 杆位口径, 每帧采集, 松手补回中, 优先级, 后注册者优先, 停靠被拒不锁存, 一帧一条命令, 不为 UI 反向依赖 | 把「想开船」的输入源统一成契约：`ShipIntentProducer`（id + 优先级）、`ShipManeuverProducer.pollManeuver()`（null = 松手）、杆位口径的 `ShipManeuverIntent`，由 `ShipManeuverMixer` 每帧只取一个生效者交给 `ShipManeuverControl`；松手 / 注销补一帧回中且不动推力杆，停靠被拒不锁存。本轮只做接口（P3-C9），产品生产者 0 个。 |
| `app/src/main/java/com/spacetraveler/autopilot/DockedShipOperations.kt` | 停靠闸, 装饰器, 只放行起飞, 权威阶段, 停靠时拒导航, 停靠时拒档位, 停靠时拒中止, 已停靠拒绝原因, 遥测阶段覆盖 | 给 `ShipOperations` 套上停靠锁：`DOCKED` 时拒绝姿态 / 推力 / 档位 / 导航 / 降落 / 中止接近，只放行起飞；停靠态请求降落回 `Rejected(ALREADY_DOCKED)`（带具体原因）；遥测的相位与停靠标志以权威 `phaseSource` 为准。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteDirector.kt` | 一帧驱动, 读遥测发意图, 结构化事件, 超时跳过, 下降超时, 起飞超时, 提前结束, 不可达, 降落被拒, 产品原因, 三态回答, 不摆位, 不猜时序, 按进展续期, 无进展中止, 横距缩小清零计时 | 航线执行器的一帧驱动：读 `ShipTelemetry` → 推 `RouteRunner` → 经 `ShipOperations` 发意图 → 产出 `RouteEvent`；`DESCENDING` 超时**按横距进展续期**（缩小 ≥5% 清零计时），真无进展才中止航线（`ROUTE_ABORTED`，不记跳过）；`TAKING_OFF` 有固定上限；产品拒绝原因原样进事件；不认识宿主与 SDK，不含任何摆位。 |
| `app/src/main/java/com/spacetraveler/autopilot/SurfaceGeometry.kt` | 倾角, 摆平, 船底对水平面, 扫描漂移, 当地东向, 极点兜底, 纯函数 | 地表接近的纯几何：船体倾角（船体上方向 vs 当地天顶）与扫描段的东向漂移方向。 |
| `app/src/main/java/com/spacetraveler/autopilot/DockedInputGate.kt` | 地表停靠, 锁死转向, 禁档位, 禁跃迁, 速度钉住, 起飞解锁, 停靠禁中止, 纯函数 | 5 m 停靠时的输入闸：转动 / 平移 / 档位 / 绝对目标速度 / 跃迁全部锁死，中止接近也被拒（否则会留下模式 FLIGHT + 阶段 DOCKED），只有起飞能解。 |
| `app/src/main/java/com/spacetraveler/autopilot/ApproachSteering.kt` | 转向意图, 偏航轴, 俯仰轴, 船体局部, 死区一度, 满舵二十八点六度, 目标正上正下, 零向量, 纯函数 | 一帧的转向意图：把"目标在船体系的方向"换成两个操作台轴位（`-1..1`）；死区 1.0°、满舵 0.5 rad，目标正上 / 正下时只给俯仰不给偏航。 |
| `app/src/main/java/com/spacetraveler/autopilot/LandingTargetGuard.kt` | 降落目标校验, 候选不是航点天体, 气巨没有高度场, 评估挑到几 AU 外, 拒绝不改变船位, 纯函数 | 把关"这一趟落的那颗天体"与导航目标是否同一颗：有导航目标时必须同名，否则拒绝（BUG-0172）；无导航目标（手动 / 调试摆位）放行。 |
| `app/src/main/java/com/spacetraveler/autopilot/LateralSweepLaw.kt` | 横向限速, 可见地面直径, 地平线, 高度越高允许越快, 二十秒扫完, 与反应律取小, 低空自动让位, 半径未知退回, 与帧率无关, 速度上限随尺度, 反解对准高度, 六十秒预算, 最小爬升横距 | 贴着天体表面横向移动时的限速律：上限 = 可见地面直径 / 20 s，与 `ReactionSpeedLaw` 取小；只在残差异常大时生效，低空自动让位给反应律。另有反解 `alignAltitudeM`：给定横距与 60 s 预算，算出扫完所需离地高度（几何非法 / 半径未知返回 `NaN`）。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteWaypointCheck.kt` | 航线航点校验, 活星体表, 名字或 id 命中, 跃迁后起不来, 母星系星表写死, 第一个未知航点, 纯函数, 不判能不能飞 | 把「航线里每个航点能否按名字 / id 在当前行星系活星体表命中」抽成一条纯判定，`route start` 用它代替写死的母星系星表（BUG-0178）；不判断可达性，那不归它管。 |
| `app/src/main/java/com/spacetraveler/autopilot/WaypointAim.kt` | 巡航瞄落点, 接近壳点, 偏轴, 安全锥, 夹到八十度, 硬顶八十九度, 大圆弧夹取, 不穿模, 退化与对跖不出NaN, 纯几何 | 系内接近的转向目标：从"天体中心"改成"落点方向上的接近壳点"，偏轴超过安全锥时沿大圆弧夹住 —— 允许瞄不准，不许穿模。 |
| `app/src/main/java/com/spacetraveler/autopilot/WaypointClearance.kt` | 天体遮挡, 两段式离场, 径向外飞, 表观半角, 排除目标天体, 规避切向, 盘面边缘加三度, 转向死区, 退化与共线, 纯几何, BUG-0192 | 到站点被第三颗天体挡住时的转向几何：取表观半角最大的天体（目标天体不参与），半角 > 60°（与升档锁释放角同一个数）时沿径向背离它；≤ 60° 但直线到瞄准点仍穿盘面时把转向贴到"盘面边缘 + 3°"的大圆切向；直线不穿则交回正常瞄准。 |
| `app/src/main/java/com/spacetraveler/autopilot/DetourGates.kt` | 背面落点, 绕行航路, 绕行门, 静态门, 六倍接近壳, 单段七十八度, 到门判据, 角度加半径带, 极限环, 两段上限, 末段相切, 不穿壳, 状态机, DetourCourse, 换段, 清门, 段数只增不减, 纯几何, 门必须飞到, 承诺, 转向后继续飞门, 每帧重新论证 | 背面落点的绕行门规划：夹取式瞄准是极限环（瞄准点跟着船头转），改成静态门 + 最多两段直线；门半径 6×壳由"末段在落点处相切"反推，到门要求角度与高度同时成立；`DetourCourse` 是门 / 段数的唯一所有者（组合根只打日志），并且**门一旦算出就必须飞到**（`clamped` 只在起段时参与判定，船转向之后不再撤销门）。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteDraft.kt` | 航线草稿, 加入锁定目标, 追加不去重, 再飞回来, 移除越界原样返回, 清空, 存盘文本, 坏文本整份当没有, 不可变, 不启动执行器 | 玩家在导航页一点点拼出来、还没开始跑的那条航线：只描述想飞什么、不启动任何东西；每次编辑返回新实例，文本编解码复用 `RoutePlan`。 |
| `app/src/main/java/com/spacetraveler/autopilot/RouteRunInfo.kt` | 执行快照, 只读, 人读序号从一, 草稿下标, 跳过几次, 提前结束原因, 已跳过下标, 相等不触发重组, 不推进状态 | 每帧末尾把 `RouteRunner` 抽成不可变快照给导航页订阅：界面只消费数值，不读阶段机、也改不了阶段。 |
| `app/src/main/java/com/spacetraveler/autopilot/PathClearance.kt` | 航线遮挡, 谁真的挡在航线上, 线段到球心最近距离, 有符号余量, 穿球负余量, 射线遮挡, 跃迁出航绕行, 绕行滞回, 锁定那一颗, 不追最挡路的, 两次阈值, 退出余量按半径比例, 小卫星不让绕几百倍, DepartureCourse, 只算方向不发意图 | 与"看起来最大那颗"无关的三维遮挡判定（线段 / 射线到球心距 < 半径 + 余量）：`PathBlocker` 带余量与最近点参数；`DepartureCourse` 是跃迁出航绕行的状态机（进 `余量<0`、出 `余量>半径×比例`，进入时锁住那一颗天体，避免两颗交替 worst 导致规避方向来回翻）。不发意图、不读会话。 |

## `avatar` · 手部数据与手势（虚拟形象 2026-12-12 已删除）

> 虚拟形象（`AvatarRig` / `AvatarMotion` / `AvatarRigEntity` / 刚性链 / 随身光源）2026-12-12 起整体删除，
> 本包只剩**手部数据契约与手势**（握拳 / 捏合 / 手枪瞄准 / 剑指），独立于形象继续工作。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/avatar/HandPose.kt` | 手部关节项目口径, 26关节枚举, HandJointKind, 不importSDK, 手腕WRIST, 五指METACARPAL, 拇指无INTERMEDIATE, 捏合语义, HandFrame, HandSource, 降级到手柄腕位姿 | 手部数据的**项目口径**（域数据，**不含 SDK 类型**）：26 个关节的枚举与 `HandFrame` / `HandJointPose`，让绑定与手势判定能在 JVM 上用假数据单测 |
| `app/src/main/java/com/spacetraveler/avatar/HandSampleGuard.kt` | 冻结骨架, 异常关节, 追踪停滞, 左右手 | 逐侧比较手追关节数据，剔除无效和长时间完全重复的样本。 |
| `app/src/main/java/com/spacetraveler/avatar/adapter/HandPoseSource.kt` | 手部数据适配层, 唯一import hand, HandTrackingProvider, ControllerTrackingProvider降级, 26关节, HAND_TRACKING权限, 没有Activity就放弃, pm grant, 手腕取WRIST | 手部数据的**适配层**（唯一 `import com.pico.spatial.tracking.hand.*` 的地方）：手部追踪可用则给 26 关节、否则退回手柄腕位姿；运行时申请 `HAND_TRACKING` 权限 |
| `app/src/main/java/com/spacetraveler/avatar/gesture/HandGesture.kt` | 手势语义, 握拳, 捏合, 手枪瞄准, 拇指并拢确认, 手掌张开, 项目自己的枚举 | 项目自己的**手势语义**（纯 Kotlin，无 SDK）：`FIST / PINCH / GUN_AIM / GUN_CONFIRM / OPEN`，上层只认这几个值，不认原始关节 |
| `app/src/main/java/com/spacetraveler/avatar/gesture/HandGestureClassifier.kt` | 26关节分类, 按掌宽归一化, 四指卷曲, 拇指竖起还是并拢, 手枪两态可分, 纯函数 | 26 关节 → 离散手势的**纯函数分类器**（无 SDK、JVM 可测）：按掌宽归一化后判"四指卷曲 / 食指伸直 / 拇指竖还是压"，把图 1 与图 2 分成两个状态 |
| `app/src/main/java/com/spacetraveler/avatar/gesture/HandGestureSynthesis.kt` | 手势反向合成, 合成26关节, 给模拟器用, 35度下俯让射线落地, 纯函数 | 由**手势语义反向合成 26 关节**（纯 Kotlin）：模拟器没有手部传感器时用它造真实形状的关节，含 35° 下俯让食指射线在形象前方与地面相交 |
| `app/src/main/java/com/spacetraveler/avatar/gesture/HandGestureTracker.kt` | 时序稳定器, 进入3帧退出2帧, 抖动过滤, 拇指一抖不移动, 纯状态机 | 手势的**时序稳定器**（纯 Kotlin）：进入 3 帧 / 退出 2 帧去抖，避免拇指抖动导致瞄准与确认之间乱跳 |

## `celestial` · 天体外观与轨道（纯函数，2026-11-16 起）

> 从独立子项目 `pre_dev_celestial_lab` 手工拷入（ADR-0021 阶段 A）。**禁止** `import com.pico.spatial.*`；
> 外观参数与公式不得在此处随手调，否则与子项目的参考出图失去对照价值。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/celestial/appearance/PlanetAppearance.kt` | 外观配方, 岩质, 气态, 冰质, 预置, 海平面, 大陆扭曲, 带纹湍流, 大气边缘光, 云色 | 一颗天体的外观配方（类型 + 参数 + 大气/光照），渲染器只读它；半径归一化为 1 |
| `app/src/main/java/com/spacetraveler/celestial/color/Blackbody.kt` | 黑体色, 有效温度, 普朗克谱, CIE 配色函数, 主序星夸张, 最大通道归一 | 有效温度 → 线性色：380–780 nm 上积分普朗克谱乘 CIE 1931 配色函数 |
| `app/src/main/java/com/spacetraveler/celestial/color/LinearColor.kt` | 线性光, 三通道, 色调映射, 显示 sRGB, 混合, 亮度 | 线性光三通道颜色（允许 HDR > 1），负责混合、亮度与到显示 sRGB 的映射 |
| `app/src/main/java/com/spacetraveler/celestial/color/MutableLinearColor.kt` | 可变颜色, 零分配, 热循环, 复用容器, 双精度, mixToward | 公式侧的可变颜色容器：光栅热循环逐纹素复用，避免每纹素新建颜色对象 |
| `app/src/main/java/com/spacetraveler/celestial/noise/ValueNoise3.kt` | 值噪声, 确定性, fbm, 脊状, 域扭曲, smootherstep, 整数哈希 | 确定性三维值噪声 + fBm / 脊状 / 域扭曲；与 `math.SeededNoise` 是两套实现，不可互换 |
| `app/src/main/java/com/spacetraveler/celestial/shading/PlanetSurfaceShader.kt` | 表面着色, 几何无关, 大陆, 海洋, 极冠, 云, 带纹, 涡旋, 裂隙, 是否水面, 零分配, sampleInto, 细节频率 | 与几何无关的程序化表面配色：法向 + 配方 + 噪声 → 颜色与"是否水面"；`sampleInto` 供光栅热循环零分配调用 |
| `app/src/main/java/com/spacetraveler/celestial/shading/SurfaceScratch.kt` | 复用容器, 零分配, 表面着色, 域扭曲, 水面标志, 热循环 | `sampleInto` 的调用方持有容器：颜色输出、域扭曲坐标与水面标志，逐纹素复用 |
| `app/src/main/java/com/spacetraveler/celestial/terrain/SurfaceTerrain.kt` | 频带下标, 分配预算, 地表高度场, 多频带, 自仿射, 海平面, 海陆比, LOD 淡出, 足迹, 山脊, 湿度, 斑驳度, 地表法线, 绝对米, 纯函数 | 迁入自子项目 `descent/DescentTerrain`：15 段自仿射频带（2,800 km→0.035 m）给出球面高程、湿度与斑驳度，海平面按 0.55σ 推导；几何/碰撞替换的公式来源 |
| `app/src/main/java/com/spacetraveler/celestial/orbit/SolarRingTable.kt` | 太阳系环表, 内外半径, 法向光学厚度, 反照率, 环带, 扇形弧 | 真实行星环的数据表（只有几何与光学厚度，没有粒子与积分；渲染模型在 `ring/`） |
| `app/src/main/java/com/spacetraveler/celestial/ring/RingDistribution.kt` | 环带分布, 采样器, 径向查找表, 扇形权重, 垂直软边, 光学深度, 环预置, 卡西尼缝 | 星环的分布模型：环带参数、径向环纹 LUT、扇形/垂直软边与光学深度采样 |
| `app/src/main/java/com/spacetraveler/celestial/ring/RingOptics.kt` | 体积光学, 光线积分, 解析区间, 透射率, 自吸收, 阴影透射, LOD 计数 | 星环体积光学：沿光线区间积分尘埃雾与颗粒，给出颜色与透射率 |
| `app/src/main/java/com/spacetraveler/celestial/ring/RingParticles.kt` | 陨石, 亮点, 雾, 投影半径分档, 覆盖率, 岩石色调 | 环内颗粒的三档画法（雾 / 亮点 / 陨石）与它们的颜色、覆盖率模型 |
| `app/src/main/java/com/spacetraveler/celestial/appearance/CloudDeck.kt` | 云带高度表, 四层云壳, 海拔米, 不透明度上限, 高斯半宽, 带边软起落, 塔顶软边, 厚度比例, 地球档逐值不变, 逐天体, cloudShell | 一颗天体的**云带高度表**（`AtmosphereProfile.cloudShellBaseM/TopM` 到渲染参数的唯一换算处）：四层云壳各自的海拔（米）、不透明度上限、高斯半宽 / 带边软起落 / 塔顶软边；长度量按云带厚度比例缩放，`CloudDeck.EARTH` 是默认值（地球档逐值等于旧的 2 / 6 / 9 / 13 km）。2026-12-05 从 `surface` 迁入：`universe` 画云影也要读它 |
| `app/src/main/java/com/spacetraveler/celestial/appearance/CloudField.kt` | 云场, 四壳, 五频带, 抖动圆团, 格子像素, 颗粒退场, 补层视差, 云量阈值, 直乘无下限, 包络频率22, 软边006, 中层只压不抬, 体积云, 垂直剖面, 高斯四层, 消光系数, 步长上限, 自阴影步长, 面积平均, proxyDensity, BUG-0156, 实心云核, coreFill, 按足迹填实, CORE_FILL_RAMP, 云塔高度, 反相worley, 形状核, 多散射, 高度环境光, 相位函数, cloudLight | 云层的**唯一权威**：四层高斯**垂直剖面**（高度由 `CloudDeck` 按天体剖面给出，地球档 2 / 6 / 9 / 13 km，半宽 1.2 km，0.6 km 软起落；体积积分的密度来源）、五档频带（**22**…85000）、`cellPx = R/(scale×footprintM)` 淡入、24→56 px 颗粒退场、抖动圆团（半径 0.60–0.95，**不许加乘法下限**，见 BUG-0136）、云边软度 **0.06**、中层侵蚀 **0.30–1.00 只压不抬**、消光 1/2000 m、单步视线上限 120 km、自阴影步长 1.2 km，以及顶点色路径的**面积平均**（`proxyDensity`，BUG-0156 根因 B）；中层侵蚀按足迹填实（`coreFill`：≤800 m 为 0 = 逐位旧式，≥4 000 m 为 1 = 云顶不封顶，见 BUG-0166）；CPU 侧 `Sampler` 与两份 GLSL 逐条镜像。2026-12-05 从 `surface` 迁入：`universe` 的云影补偿读同一份，不许再抄一份 |
| `app/src/main/java/com/spacetraveler/celestial/photometry/StellarConstants.kt` | 太阳表面温度, 5772K, 太阳半径, 0.00465047 AU, 唯一定标, 别名不复制字面量, 迁入动因 | 太阳基准的**唯一定标常数**：`SUN_TEMPERATURE_K = 5772`（黑体色与 Stefan–Boltzmann 反解都用它）、`SUN_RADIUS_IN_AU = 0.00465047`（1 AU 角径的来源）。2026-12-05 从 `universe` 的 `StellarModel` / `PlanetModel` 抽出：`surface` 与 `universe` 都要它，放在任一侧都会逼出反向 import |
| `app/src/main/java/com/spacetraveler/celestial/photometry/SunAngularSize.kt` | 太阳角径, 唯一来源, 显示下限, 0.15度, 1 AU 0.26644, asin 而非 atan, 单行委托 AngularSize, 光度反解半径, 光斑不放大, 三带一致 | 太阳（主星）角径的唯一来源：三带都读 `asin(R/d)`（委托 `math.AngularSize`，不再自持三角公式）；`DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15°` 只压亚像素抖动（生效到 1.78 AU），`HALF_ANGLE_AT_ONE_AU_DEG` 只作兜底，`radiusSolarOfLuminosity` 用 Stefan–Boltzmann 从光度+温度反解半径。2026-12-05 从 `universe` 迁入 |
| `app/src/main/java/com/spacetraveler/celestial/terrain/TerrainLandform.kt` | 地貌, 地貌成形器, 陨石坑场, 峡谷, 火山锥, 沙丘, 地貌巡测, 坑缘, 抛物线碗, 等值面窄带, 不对称锯齿, 种子风向, 8 格晶格完备搜索, 单位是天体振幅比例, 足迹淡出, LandformKind, LandformRecipe, LandformSurvey, unitOffsetAt, survey | 四类地貌的**纯函数成形器**（坑 / 谷 / 锥 / 丘）：输出"天体振幅的比例"，与频带共用同一条足迹淡出规则；`survey()` 把形状落成可断言的统计量 |

## `content` · 房间内界面与 Stage 场景

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/content/HomePage.kt` | 默认窗口, 房间界面, 2d 窗口, 启动页, 可调试, 双语按钮, 进入宇宙场景, 打开平板终端 | 房间里的默认 2D 窗口与其启动路由 |
| `app/src/main/java/com/spacetraveler/content/LaunchPanel.kt` | 启动面板, 版权说明, 教程勾选, 加载环, 空间附件 | 注册版权页与教学附件，绘制本次启动的选项和加载进度。 |
| `app/src/main/java/com/spacetraveler/content/LaunchRig.kt` | 启动星空, 深空图集, 水平跟随, 教学面板 | 协调开场星系、转场和练习时的空间面板摆位。 |
| `app/src/main/java/com/spacetraveler/content/LaunchSaveReset.kt` | 首次启动, 存档重置, 舱内布局 | 在调试启动时重置本局飞行存档和舱内布局，保留用户设置和航线。 |
| `app/src/main/java/com/spacetraveler/content/LaunchScene.kt` | 开场, 进舱, 教程选择, 预加载, 版权 | 协调启动、练习和进舱，接收存档选择并在勾选状态改变时通知保存。 |
| `app/src/main/java/com/spacetraveler/content/LaunchTimeline.kt` | 加载进度, 黑场, 转场, 竖直视线, 短弧 | 根据已完成的任务推进转场，在抬头和跨越角度边界时保持水平跟随稳定。 |
| `app/src/main/java/com/spacetraveler/content/UniverseStage.kt` | 异步首帧, 开场错帧, 舱内场景, stage, 穹顶, 穹顶网格缓存, 材质复用, 沉浸度, 首帧, 相机, 帧探针, 慢帧, 帧间隔, 帧体, 贴图退役, 换档换贴图, 无墙态自愈节拍, tickRoomScanSelfHeal, flight 为空也要推进 | Stage 舱内场景：房间网格、穹顶、材质与首帧装配；穹顶的球面网格 / 星点网格 / 材质**建一次复用**（沉浸度 0↔1 不再泄漏）；**帧耗时探针**（≥50 ms 才打 `FRAME:`、1 Hz 限流，区分"我们慢"与"等引擎"）；旧穹顶贴图走 `TextureBinding.retire` 延迟关闭（BUG-0237）；**房间无墙态自愈节拍挂在 `flight != null` 分支之外**（BUG-0313：无墙时飞行会话不存在，那正是要自愈的状态） |
| `app/src/main/java/com/spacetraveler/content/MediaReturnSlot.kt` | 沉浸播放, 回舱交接, 单次接收, 内存回收, 所有权 | 暂存一份跨场景数据，接收失败、替换或回收时释放。 |
| `app/src/main/java/com/spacetraveler/content/SurfaceStage.kt` | 地表Stage, Full, 产品路径, 交接单两入口, 探针场景保留, 指令通道重绑, 太阳平行光层, surface world sun, 环境光层与指数, door status, door walk, door move, 舱外门, 地表起降声, sound ship, 飞船位置音源 | 地表 Stage 的产品路径：有 `SurfaceHandover` 时装配真地表世界（地形 / 天空 / 飞船 / 形象），没有时退回 `StageStyle.Full` 三块纯色探针；负责本 Stage 的指令通道重绑与 `surface world`（含 `sun` 层）路由；起降声走飞船位置空间音频（`sound ship` 取证，舱内走全局音效） |
| `app/src/main/java/com/spacetraveler/content/SurfaceWorldRig.kt` | 地表世界装配, 无舷窗宇宙, 天球直画, 地形锚点钉在脚下, 太阳与地平线同源, 太阳平行光每帧写, 环境光每帧喂, 落点地形底色取样, 晨昏截止, 直射份额, 夜面反弹归零, 反弹有效值, 飞船落地摆放, 飞船放大落地, 起落架动画每帧推进, 光柱跟随落点, 分层显隐开关, world off 探取证, 指点瞬移, 瞄准原地不动, 松杆即世界平移, 舱外门每帧判定, 穿门回舱, 门 walk 假设眼位, R9 移动锁, 传送作废穿门锚点, 船体中心坐标, shipCenterStageM, 飞船音源位置 | 出舱后的地表世界装配层：`Mixed` 下不建舷窗，天球 / 星表网格直接铺满 360°；地形锚点钉在玩家脚下、太阳方向与地平线配色与舱内同源；挂 `SystemLightRig` 每帧把 `SurfaceSunLight` 写成 `DirectionalLightComponent`、把 `SurfaceAmbientLight` 喂给 IBL 适配层（下半球色相取落点地形底色，先真实反照率、再近景高度比；份额再乘直射份额，夜面 / 暮光归零）；飞船按显示缩放接地摆放、每帧推进起落架动画到末帧冻结、外移落点与光柱跟随；出舱移动是**指点瞬移**（`HoloportDriver` 瞄准段玩家原地不动、松杆 / 确认那一帧产出一次世界平移并 `isTeleport=true` 作废穿门锚点，防瞬移跨门误判回舱）；提供 `shipCenterStageM()`（地表起降声的音源位置，与影子同源）与 `surface world` 的分层显隐供截图 A/B 取证。**2026-12-05 从 `surface/adapter` 移到 `content`**：它同时认识 avatar / egress / portal / tablet / porthole，是 Stage 层的装配者，不是"地表渲染能力"（R6 拆环） |
| `app/src/main/java/com/spacetraveler/content/EgressStageTransition.kt` | 出舱切换执行者, 关场景再开场景, 重试三次, 250ms, 活得比两棵组合树长, 进程级串行, 防重入, 往返, 形态固定 Mixed, Full 关透传 | 出舱 / 回舱的 Stage 切换执行者：`closeStage()` 之后再 `openStage(style=...)`（失败重试 3 次、间隔 250 ms）；必须由进程级所有者发起，因为关掉 Stage 会销毁发起切换的那棵组合树。**出舱形态固定 `Mixed`**（`Full` 会关掉舱外门透传），见 `EgressStageStyleContractTest` |

## `debug` · 调试开关与探针（含 `debug/probe/porthole/`）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/debug/ControllerProbe.kt` | 手柄, 控制器, 追踪, 探针, 输入设备 | 手柄追踪能力探针：设备到底给不给手柄位姿 |
| `app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt` | 调试开关, 冷启预建, 锥外预采样, 验证开关, 时间表, 一键验证, 置回, 开局恒星, 致密中心, 布置开关, 五向观察舷窗, 产品包 | 全部调试开关的总闸（验证完必须置回 false；布置类开关另有 `DebugScenePlacementSwitchesTest` 强制为 false） |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommand.kt` | 调试指令, 摆位, 朝向, 档位, 面板显隐, sky fail 注入, starmap view, 转动星图, 视半径, res, 地形途径, relief, shipops 验闸, porthole stack, 叠加 n 次, 地表图层 sun, door status, door walk, door move, 舱内门与舱外门读数 | 可在运行时下发的调试指令（sealed，纯数据、不碰 SDK；含 `starmap view`、`porthole side`、`porthole stack`、`res`、`relief`、`shipops` 契约探针、`surface world` 的 `sun` 图层） |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandParser.kt` | 指令语法, 文本解析, 帮助文本, 拒绝原因, sky fail, starmap view, 转动星图, 偏航俯仰, 视半径, res status, 虚拟天体开关, virtual on off, relief, 途径标识, shipops 子指令, porthole stack, 1 到 12, 格式错当场拒绝, avatar aim, avatar stick, avatar travel, avatar hand, avatar gesture, avatar status, door 子指令, door walk 距离, door move start end | 文本 → 指令的唯一解析处；`starmap view` 只接受一个正的视半径，`res` 只认 status / reset，`virtual` 只认 on / off / status，`relief` 只认三条已注册途径或 `blend:<程序化>:<真实>`，`shipops` 只认 status / tier <档位> / abort，`porthole stack` 只认 1–12，`avatar` 一族只认 aim / stick / travel / hand / gesture / status（写错当场拒，不交给运行时静默退回） |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandInbox.kt` | 跨线程, 队列, 回执, 超时, 单写者 | 网络线程与帧循环的交界：投递 + 有限等待执行结果 |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandServer.kt` | 局域网, HTTP, 8766, 仅可调试包, 守护线程, 现取活跃队列, 503 交接中, 空窗期 | 手写最小 HTTP 服务：把 `GET /cmd` 转成**当前活跃 Stage** 队列里的指令；每次请求现取消费者，交接空窗期回 503 而不是投给旧 Stage |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandChannel.kt` | 端口归属, 进程内唯一, 只绑一次, 交接换消费者, 排队晋升, 同一性比较, 空窗期 503, EADDRINUSE, R10 | 调试端口的**单一所有者**：套接字首次 claim 时绑定、之后永不随 Stage 关闭而释放；`DebugChannelOwnership` 裁定谁消费（最多一个活跃、其余排队、release 时自动晋升）；把"用重试掩盖所有权缺失"换成显式状态迁移 |
| `app/src/main/java/com/spacetraveler/debug/perf/ProcessResourceMonitor.kt` | 资源读数, 单核百分比, 整机均摊, 热线程, PSS, RSS, 峰值, GPU 厂商节点不可用, 每秒采样, 只可调试包 | 应用内资源监视器：每秒读 `/proc/self/stat` 增量算 CPU，`Debug.MemoryInfo` + `/proc/self/status` 算内存，线程级统计每 5 个窗口一次；`res` 指令与日志共用同一份快照 |
| `app/src/main/java/com/spacetraveler/debug/perf/FrameBudgetMeter.kt` | 帧间隔, 帧体耗时, 环形缓冲, p95, 最长一帧, 帧率, 零阻塞 | 最近 240 帧的间隔 / 帧体统计：正常帧也能拿到帧率（`FRAME:` 日志只在慢帧时打），`res` 与慢帧日志之外共用 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerformanceFrames.kt` | 帧间隔, 帧体耗时, 加权帧率, 慢帧, Low | 将帧耗时与下一次回调间隔配对，按窗口和整段测试统计帧率 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerformanceLog.kt` | 性能日志, JSONL, 轮转, 限长下载, 清除 | 维护两段有大小上限的性能日志，下载时按开始时的长度读取 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerformanceMonitor.kt` | 性能监测, 舞台切换, 采样开关, 会话, 日志清理 | 管理跨舞台的监测开关与采样会话，离场保留日志，关闭监测后清理日志 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerformanceReading.kt` | 进程 CPU, 整机 GPU, 图形内存, 缺失计数器, 百分比 | 汇总帧率和后台资源采样，缺少有效分母时保留未知值 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerformanceServer.kt` | 只读接口, 鉴权, 性能快照, 下载日志 | 验证读取请求，提供性能读数与日志下载 |
| `app/src/main/java/com/spacetraveler/debug/perf/SectionMeter.kt` | 切片耗时, 均摊每帧, 出现时均值, p95, 环形缓冲, 分母是总帧数, perf on, perf report | 逐组件每帧耗时的常驻统计：66 条 `perfTrace` 切片各留 300 帧样本，同时给「均摊/帧」（分母是总帧数）与「出现时均值」（分母是它真跑过的帧数），另给窗口 p95 与最大 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerfModule.kt` | 组件模块表, 捆绑组, 地形含水, 不可关原因, 显隐指令, 帧序依据, 开关 | 性能分析的可关模块表：每个组件一行（切片归属 + 显隐指令 + 为什么不可关），地形与水体、天球三层、星图与标记按「同一次绘制 / 同一条数据流」捆绑成一个模块 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerfReport.kt` | 模块聚合, 未归属切片, 逐切片明细, 帧序表, 前缀 PERF, 纯排版 | `perf report` / `perf report raw` / `perf order` 的纯排版：模块聚合按均摊降序、未归属切片单列、帧序表把「声明依据 + 实测耗时」印在同一行 |

| `app/src/main/java/com/spacetraveler/debug/probe/porthole/MaterialProbe.kt` | renderMaterialToTexture · createRenderTexture · 棋盘 · ShaderGraphMaterial · asset bundle · 品红 · 对照跑 · 全路径 | 一次性探针：验证把材质渲到离屏贴图，以及自建 bundle 的着色器图材质能否在模拟器上渲出（开关默认关，见 KB 06 §4.0.3） |
| `app/src/main/java/com/spacetraveler/debug/probe/porthole/PortalShapeProbe.kt` | portal, 凹多边形, 自定义轮廓, 探针 | PortalComponent 能否挂非凸轮廓的探针 |
| `app/src/main/java/com/spacetraveler/debug/probe/porthole/PortalWorldShareProbe.kt` | portal, 共享世界, 多窗同世界, 多岛网格, 窗面掩码, 探针 | 探针：多个 Portal 引用同一个 PortalWorld 能否各自出图；单个网格的两块不相连岛能否只出图在岛内 |
| `app/src/main/java/com/spacetraveler/debug/probe/telescope/TelescopeRigProbe.kt` | 关节探针, 四关节逐个转, 打印节点树, 缺节点定位, 一次性 | 一次性探针：逐个转望远镜四个关节并打印节点树，用来区分"资产缺节点"与"代码没写" |
## `design` · 平板视觉

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/design/DesignTokens.kt` | 设计 token, 配色, 字号, 间距, 圆角 | 平板的颜色 / 字号 / 间距常量表 |
| `app/src/main/java/com/spacetraveler/design/DesignWidgets.kt` | 通用控件, 按钮样式, 卡片, 分割线 | 平板复用的按钮 / 卡片 / 标签外观 |
| `app/src/main/java/com/spacetraveler/design/PanelDrag.kt` | 面板拖拽, 自实现手势, 触控阈值, 4px, 垂直滚动, 不依赖平台 | 面板内自己实现的拖拽手势（4 px 阈值）与竖直滚动修饰符：不依赖平台 `touchSlop`，供平板与星图共用 |
| `app/src/main/java/com/spacetraveler/design/PanelSizeLogging.kt` | 尺寸探针, 像素, dp, 面板尺寸日志, 修饰符 | 把界面实际像素尺寸打进日志的探针修饰符；放 `design` 让 `window` 与 `tablet` 共用而不形成反向依赖 |

## `drive` · 档位内核（2026-11-21 起，零依赖叶子）

> **禁止** `import com.spacetraveler.*`（含 `flight` / `universe`）。
> `flight`、`warp`、`navigation`、`hud`、`universe` 都依赖这一层；
> 它一旦反向依赖任何一个，`flight ↔ warp` 那类领域环会立刻回来。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/drive/ThrottleStroke.kt` | 速度迟滞, 反算杆位, 非对称行程, 反推 | 按实际速度恢复行程位置并以约 71% 的手推速率追杆 |
| `app/src/main/java/com/spacetraveler/drive/ThrottleTier.kt` | 档位, 五档, 亚光速, 超巡, 跃迁档, 越界档, 滑块映射, 对数, 量程, 档间跳变, 后退速度, 200 km/s | 五档定义、档内滑块映射与单位换算；上限一律取旧值 1/10，档间允许速度跳变；超巡区间可由调用方传入（按系定标） |
| `app/src/main/java/com/spacetraveler/drive/TierController.kt` | 档位状态机, 越界档, 按住升档, 逐级降档, 充能请求, 降档原因, 2 秒计拍 | 何时升 / 降档：越界档 + 速度 97% + 按住 1.8 s；跃迁途中的拉杆降档交给会话按 2 s 计拍，降档原因分触界 / 逼近 / 距离 / 拉杆 |
| `app/src/main/java/com/spacetraveler/drive/SpeedUnit.kt` | 速度单位, 光速, 光年每秒, 千光年, 百万光年, 换算系数 | 速度显示单位枚举：每个单位自带换算系数，读数只需一次除法 |

## `flight` · 飞行域

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/flight/AccelerationModel.kt` | 加速度, 线性斜坡, 刹车, 参照量程, 到目标归零, 跟手 | 加速度式操控的唯一实现：杆位 = 速度上限 + 加速度 |
| `app/src/main/java/com/spacetraveler/flight/AutoFacingTurn.kt` | 自动朝向, 四段剖面, 加速恒速减速锁定, 恒速钉本轴上限, 刹车角反解, 剩余角扣死区, 单帧不超过斜坡, 只发轴位, 非法输入命令停止, 帧率无关, 纯函数 | 自动朝向的转向剖面：按"刚好刹停"反解理想角速度，四段从同一条曲线自然长出来；上限必在、刹车阈值不是拍固定角度；只回答角速度与等价轴位，姿态仍由 `FlightDynamics` 积分。 |
| `app/src/main/java/com/spacetraveler/flight/AutoFacingGuidance.kt` | 自动朝向, 五个条件, 越界档, 锁定目标, 两轴独立, 符号只翻一次, 闸住玩家姿态, 让位跃迁对准, 外部占用, 纯函数 | 自动朝向的启停判据与一帧命令：有锁定 + 杆在越界档 + 非跃迁档 + 时间线未启动 + 姿态未被外部占用才接管；目标方向（船体局部）分成偏航 / 俯仰两轴，各走四段剖面并换成轴位。 |
| `app/src/main/java/com/spacetraveler/flight/FlightControl.kt` | 输入契约, 离散操作, 连续轴, 推力杆, 全停, 合并, 只能向前, 输入归零 | 驾驶的对外契约：操作枚举、轴枚举、输入快照与合并状态机 |
| `app/src/main/java/com/spacetraveler/flight/FlightDynamics.kt` | 积分, 六自由度, 局部轴, 位置累加, 帧率无关 | 飞行动力学纯函数：姿态与速度的唯一积分实现 |
| `app/src/main/java/com/spacetraveler/flight/FlightSession.kt` | 会话, 超巡全停, 唯一所有者, 档位接线, 跃迁接线, tick, 挂起迁移, 自动对准, 自动朝向, 姿态输入闸, 越界档接管, 外部姿态让位, 停靠姿态, 抵达队列, 到站零速, 空中退出, 虚空层级, 越过目标, 捕获窗口冻结, 重锁, 缓变转向, 落点预告, 天体就绪, 距离降档, 5 秒节拍, 拉杆逐档降, 按需补表, 越界全停, 航段清空, 旧档零点, BUG-0437 | 一次驾驶会话：飞行状态唯一所有者，推进档位与跃迁时间线；推越界档且锁了目标时按四段剖面接管姿态并在积分前替换玩家轴位，跃迁时间线启动后让位给 `applyWarpAlignment`；到站减速则停靠、没减速则越过、半路退出留在虚空；退出窗口内冻结升档与航程；触界降档之后按 5 s 节拍一档一档降，拉杆每 2 s 降一档，锁定时可把星图成员补进目标表。越界清空航段后仍按实际档位处理显式全停。 |
| `app/src/main/java/com/spacetraveler/flight/FlightState.kt` | 状态, 速度分解, 姿态, 位置, 船体坐标, 舱室标定, 天球旋转, 只读导出, 不变式 | 飞行状态与船体坐标速度分解（km/s）；姿态拆成 `modelAttitude`（Δ，船↔舱）+ `skyRotation`（R，天球↔舱），`shipAttitude`（A = R⁻¹Δ）只读导出 |
| `app/src/main/java/com/spacetraveler/flight/PadShaping.kt` | 轮盘, 死区, 径向曲线, 摇杆 | 虚拟摇杆整形：死区 + 径向幂曲线 |
| `app/src/main/java/com/spacetraveler/flight/ShakeModel.kt` | 抖动, 震动, 幅频, abcdef, 包络, 启停, 换挡, 降落, 起飞两段, 贴脸结束, 保持型 | 座舱抖动的分级参数、波形与运行期状态机；配方对齐音效窗口，含保持型 `Sustain`（起飞循环） |
| `app/src/main/java/com/spacetraveler/flight/SpeedReading.kt` | 读数, 单位, 科学计数, 光速, 格式化 | 按档位把速度格式化成玩家可读的数值 + 单位 |
| `app/src/main/java/com/spacetraveler/flight/SystemCruiseBand.kt` | 超巡上限, 系尺度, 直径, 10 分钟, 600 秒, 伴生天体, 虚空默认, 定标, 速度区间 | 行星系超巡区间的**尺度定标**：`v_max = 直径 ÷ 600 s`，直径取最外侧绕转天体（含伴生残骸）；虚空回默认 200.1c，极小系有下限兜底 |
| `app/src/main/java/com/spacetraveler/flight/TierTargetKind.kt` | 档位到结构, 补锁类别, 跨越层级, 虚空退出截断, 速度量级反推 | 档位 → 目标类别 / 跨越层级的纯扩展（2026-11-21 从 `ThrottleTier` 移出）：`drive` 保持零依赖叶子，跃迁调度语义留在 `flight` |
| `app/src/main/java/com/spacetraveler/flight/WaypointRecord.kt` | 航点, 降档, 下一级, 抵达账, 锁谁 | 一次**航点**抵达的记录：到的是哪一级结构、接下来锁谁、降到哪一档 |
| `app/src/main/java/com/spacetraveler/flight/WarpHierarchy.kt` | 层级自洽, 太阳系只在银河系, 清团 id, 唯一写者, 坏存档修正, 天图剖面一致 | 层级（`WarpLocation`）的**自洽修正**：编制好的太阳系只可能属于银河系且不挂簇，读档 / 调试摆位 / 默认开局都过这一道（BUG-0290）。 |
| `app/src/main/java/com/spacetraveler/flight/TierControlMode.kt` | 档位锁定, 档位保持, 档位自动, 指令锁死, 系统可覆盖, 自动降档被挡, 物理出口仍生效, `automaticTierChangeBlocked` | 档位控制形态枚举（无状态）：`AUTO` 照常 / `HOLD` 指令先改档但系统仍可覆盖 / `LOCKED` 只有指令能改档；判定只有一句 `automaticTierChangeBlocked`，不携带任何速度或区间数据 |

## `frame` · 帧阶段顺序契约（2026-12-05 起，纯 Kotlin）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/frame/FrameStage.kt` | 帧阶段, 35段, 唯一合法顺序, 违反后果, perfTrace 切片绑定, 条件缺省, 到站晚一帧, 换完档才震, 握持键被抢, 星尘残余多叠, R5 | 一帧内**必须按声明顺序执行**的 35 个阶段（`tracingId` 与宿主 `perfTrace("ST/…")` 逐字绑定，零新增打点）；每项的 `why` 写**违反之后的后果**，是后续重构唯一的判据来源。声明顺序即唯一合法顺序 |
| `app/src/main/java/com/spacetraveler/frame/FrameStageOrder.kt` | 顺序检查器, 排名单调不减, 倒序检出, 允许缺省, 允许重复, 纯函数, 零运行时开销, 舱内表薄包装 | 帧阶段顺序的纯函数检查器（舱内表的薄包装，实体在 `FrameOrder`）：`firstViolation` 抓"后面的排到了前面"，`missingFrom` 给缺省清单；不负责读源码（那是测试的事），也不为校验引入每帧一次的开销 |
| `app/src/main/java/com/spacetraveler/frame/FrameStageEntry.kt` | 帧阶段公共契约, 两棵树两份表, 通用检查器, FrameOrder, 违反后果, 新增第三种 Stage 只加枚举, R5 R10 | 帧阶段表的公共契约与通用检查器：`tracingId / titleZh / why` 三字段 + `firstViolation / missingFrom`；舱内表与地表表共用同一套语义，新增第三种 Stage 时只加一个枚举 |
| `app/src/main/java/com/spacetraveler/frame/SurfaceFrameStage.kt` | 地表帧阶段, 16段, 钉锚, 摇杆走, 形象摆位, 光池, 地形流式, 天空, 阴影, 信标, 舱外门, 起落架, 遮罩, 读数, 补挂天空层, 晚一帧, R10 | 地表 Stage 一帧内必须按声明顺序执行的 16 个阶段（`SurfaceWorldScene.frame` + `SurfaceWorldRig.update`）；每项 `why` 写违反后果（对齐错位 / 影子追不上人 / 摘遮罩闪一帧），比舱内表多两条帧首调试阶段与一条帧尾补挂 |
| `app/src/test/java/com/spacetraveler/frame/FrameStageOrderTest.kt` | 源码顺序锁, 读宿主文本, 逐项一致, 未登记阶段报错, 倒序检出, 缺省不误报, 重复不误报, 摆平, 逃逸圈慢一帧, R5 | 对照 `advanceFlight` 的 `ST/…` 顺序与阶段声明，并锁定系内帧先摆平、更新地表天顶，再投影逃逸圈。 |
| `app/src/test/java/com/spacetraveler/frame/SurfaceFrameStageOrderTest.kt` | 地表源码顺序锁, 锚点唯一, 两处函数体, 声明顺序一致, 覆盖完整, 不插运行时打点, 影子追不上人, 摘遮罩闪一帧, R10 | 地表帧阶段的回归锁（6 例）：读 `SurfaceStage.kt` 与 `SurfaceWorldRig.kt` 的函数体，验证每个锚点唯一且按声明顺序出现；不插 `perfTrace` 是因为地表每帧都在跑，16 个切片会实打实花帧时间 |
| `app/src/test/java/com/spacetraveler/content/EgressStageStyleContractTest.kt` | 出舱形态锁, 产品等于 Mixed, 文档不许写出舱等于 Full, 旧句式正则, 探针固定 Full 不动, 透传 PASSTHROUGH, R16 | 出舱形态的文档一致性锁（2 例）：产品形态必须是 `StageStyle.Mixed` 且被 `requestSurface` 实际使用；main 源码里不许再出现"出舱 / 地表 Stage = Full"的 7 条旧句式（命中打印文件:行 + 原句）。V1 探针路径的 `Full` 是另一回事，故意不锁 |
| `app/src/test/java/com/spacetraveler/content/LaunchSaveResetTest.kt` | 存档重置, 布局恢复, 设置保留 | 验证重复重置可清除布局并允许重新存档，同时保留用户设置和航线草稿。 |
| `app/src/test/java/com/spacetraveler/content/LaunchSceneTest.kt` | 开场回归, 水平跟随, 黑场, 首窗, 存档, 版权清单 | 验证开场时序与跟随、首次布窗、轨道投影、位姿存档和版权信息。 |
| `app/src/test/java/com/spacetraveler/content/MediaReturnSlotTest.kt` | 回舱交接单测, 画质切换, 无效贴图, 取消 | 验证交接一次、替换与回收时不重用失效资源。 |
| `app/src/main/java/com/spacetraveler/frame/FramePressure.kt` | 压力档, 帧间隔EMA, 帧体EMA, 升档立刻, 降档停留, 帧率自适应, 无样本不误判 | 一帧的**压力读数**与四档判定（RELAXED / NORMAL / TIGHT / CRITICAL）：帧间隔与帧体各一条 EMA，`budget` 跟着实测最小帧间隔走（60 / 72 / 90 Hz 都判得准）；升档立刻、降档要停留 0.4 s，防两档之间来回抖 |
| `app/src/main/java/com/spacetraveler/frame/FrameScheduler.kt` | 仲裁器, 三层放行, 上下文优先, 节拍, 健康帧, 可花预算, 降级级数, 零分配读数, 单一写者 | 自适应调度的**仲裁器**：`admit`（抽帧）/ `admitHeavy`（只在连续 3 帧健康时开新工）/ `admitForced`（事件驱动）三条出口，上下文优先于压力；`overBudget` 是每帧读的零分配访问器。不读 `FrameBudgetMeter`、不直接改画面 |
| `app/src/main/java/com/spacetraveler/frame/FrameTask.kt` | 任务表, 抽帧, 重活, 倍数表, 接线状态, 预留理由, 上下文, NORMAL不降 | 可被节流的任务表：`CADENCE`（跳帧不坏状态）与 `HEAVY`（开始了就撤不回）两类成本形态、每档倍数表、`FrameContext`（为什么这件事现在做了没意义）与帧调度读数；文件头有**接线状态表**，写清哪几项已接、哪几项预留以及预留的硬理由 |
| `app/src/test/java/com/spacetraveler/frame/FramePressureTrackerTest.kt` | 升档不停留, 降档要停留, 帧率自适应, 无样本不误判, 比值口径 | 压力判定器的回归锁：卡顿必须几帧内升档、恢复要等停留时间、72 Hz 设备按 13.9 ms 判达标、还没有样本时不许判成超预算 |
| `app/src/test/java/com/spacetraveler/frame/FrameSchedulingCoreTest.kt` | 倍数翻间隔, 用实测帧长, 健康帧门, 上下文优先, 强制放行, 可花预算, NORMAL不抽 | 调度仲裁器的回归锁：倍数按**实测帧长**翻成"跳几帧"（用预算翻会让掉帧越多抽得越轻 —— 方向反了）、上下文说不需要时压力再低也不做、`NORMAL` 档一律放行、重活要在健康帧里开 |
| `app/src/main/java/com/spacetraveler/frame/FrameDataGate.kt` | 后台数据回来还算不算数, 代际作废, 想要的键, 单飞, 失败重试不推进代际, 帧数据契约, 旧帧继续画, 丢弃过期注册结果, 不加锁只在主线程 | 「后台数据回来了，还算不算数」的**唯一裁决处**：代际（换星系 / 换天体 / 拆舞台时 +1）+ 想要的键（这一帧真正要显示哪一张）双判据，`begin` 单飞、`finish` 采纳/丢弃、`abandon` 让失败可重试（不推进代际）、`invalidate` 换代；只管"还能不能用"，不管"该不该开工"（那是 `FrameScheduler`）。契约见 `docs/design/frame-data-contract.md` |
| `app/src/test/java/com/spacetraveler/frame/FrameDataGateTest.kt` | 代际作废, 单飞拒绝, 键不符丢弃, 失败可重试, 跨代际丢弃, 在途清空, 契约锁 | 帧数据裁决器的回归锁（8 例）：换场景后旧代际的结果必须丢、同一槽不许两张在途、想要的键变了要丢弃**但必须清在途**（否则链路永久堵死）、失败走 `abandon` 才能下一帧重试 |

## `galaxy` · 星系生成（2026-11-15 起，纯算法）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyArmLayout.kt` | 旋臂条数, 主臂, 小臂, 来源, 星表实测, 银河系 2+2 | 一个星系的**旋臂条数与来源**（星表实测 / 形态假设），决定画几条臂。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyBake.kt` | 离线烘, 贴片, 超采样, 相机距离, 星点档, 耗时随边长 | 把一份星系配方烘成一张贴片（图集格 / 逼近公告板）：固定"盘装进画面"的相机 + 按边长给的密度参数 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyBloom.kt` | 屏幕空间泛光, 阈值, 分离高斯, 降采样, HDR 缓冲 | 屏幕空间泛光：只让超过阈值的像素参与，分离高斯后加法叠回原图 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyCamera.kt` | 针孔, 无畸变, 盘面 XZ, Y 法线, 仰角方位, 投影, 每 kpc 像素 | 星系外部视角的针孔相机（双精度，盘面 XZ、+Y 法线）：给视线方向与球面投影 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyPlate.kt` | 贴片, 显示编码, 圆形淡出, 曝光归一, ACES, 峰值归一, 均值标定, 二分 gamma | 一张烘好的贴片：曝光归一 → 圆形淡出 → ACES → 峰值归一；另有按目标均值做 gamma 压缩的标定 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxySceneRenderer.kt` | 三层, 弥散光, 视线步进, 尘埃, 星点精灵, HDR 缓冲, 确定性 | 星系外部视角的三层离屏渲染器（纯 CPU、确定性、无平台依赖）：弥散光 / 尘埃 / 星点精灵 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyCloud.kt` | 点云, 亮星, HII, 尘埃团, kpc, 契约, 按光度截断 | 星系模型的数据契约：点云星点 / 尘埃 / 构建器（纯度量为 kpc，不带平台类型）。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyFactory.kt` | 配方, 造星系, 形态, 盘半径, 棒, 环, 星表 id, 基因串覆盖 | 按形态 + 旋臂布局 + seed 造一份星系配方（星表写死结构与基因串覆盖都在这里）。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyGenome.kt` | 基因串, 解析, 规范化, 手写配方, 结构参数, 往返 | 把一串字母数字解析成星系结构参数，也能回写成同一串（可手写、可复现）。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyModel.kt` | 密度场, kpc, 发光强度, 尘埃密度, 旋臂权重, 视线积分 | 三维连续密度模型：给定 kpc 坐标返回发光强度与尘埃密度（贴片与天球共用）。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyParameters.kt` | 配方, 盘, 核球, 棒, 旋臂, 尘埃, 调色板, 银河系样本 | 一颗星系的完整配方：几何 + 密度 + 恒星族配色，是所有生成路径的**唯一输入**。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxySampler.kt` | 采样, 盘星, 亮臂星, HII 区, 尘埃团, 两条随机流, 拒绝采样 | 按配方随机采出离散天体；恒星与尘埃各走一条随机流，开关尘埃不挪星点。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyPointLod.kt` | 星点分层, 点云, 近云, 渐入, 淡出, 边缘合并 | 划分点云层，控制逼近时的逐层补点、近景展开、云层交接和外围亮度。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxySeeds.kt` | 种子, splitmix64, FNV-1a, 命名空间, 星表 id, 大小写不敏感 | 星系 seed 的唯一分配规则：同 (世界, 命名空间, id 或序号) 永远同 seed。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyStructure.kt` | 宏观结构, 环, 臂刺, 翘曲, 潮尾, 星表, 随机兜底 | 主旋臂之外的宏观结构（环 / 臂刺 / 翘曲 / 潮尾）及其"实测优先、随机兜底"的来源。 |
| `app/src/main/java/com/spacetraveler/galaxy/OrderedExtinction.kt` | 消光, 发射吸收, 逐层, 透过率, 视线累加 | 沿视线的发射-吸收累积：每层按透过率衰减，不是简单相加。 |

| `app/src/main/java/com/spacetraveler/galaxy/GalacticFrame.kt` | 银道坐标, 天球方向, 旋转变换, 极轴反解, 盘面朝向 | 天球方向 ↔ 银道坐标的旋转：把"盘面法线指向哪"变成"带躺在天球的哪个平面上" |
| `app/src/main/java/com/spacetraveler/galaxy/InteriorGalaxySky.kt` | 视线积分, 盘内观察者, 薄层步进, 尘埃透射, 对比曲线 | 从盘内对同一个星系模型做视线积分，给出线性光与透射率（不含显示映射） |
| `app/src/main/java/com/spacetraveler/galaxy/InteriorSkyParameters.kt` | 观察点, 步数, 对比曲线, 深空底色, 与星系配方分开 | 内部视角的观察者与积分参数，与"星系长什么样"分成两份 |
| `app/src/main/java/com/spacetraveler/galaxy/InteriorSkyRadiance.kt` | 底光标定, Leinert 锚点, 显示曲线, 扣底光再开方, 暗底, 星等换算 | 可出图的内部天图：积分光 + 未分辨星光底光，并把"物理标定"与"显示映射"分成两层 |
| `app/src/main/java/com/spacetraveler/galaxy/IntergalacticAnchor.kt` | 越界锚点, 盘内径向距离, 折到星图坐标, 半径缩放, 原点航向兜底, 千秒差距换算 | 团外深空锚点：越界那一帧把"盘内沿径向飞出去的距离"折算成星图全局坐标（光年）；母星系在原点时按船头补一个盘外半径 |
## `hud` · 虚拟信息面板（屏幕外箭头已于 2026-11-06 移到导航球）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/hud/HudPanelSpec.kt` | 摆位, 右前方, 仰角, 阻尼, 张角, 退化兜底 | 面板摆位 / 跟随的纯函数：+25° −8° 1.15 m、指数阻尼 τ=0.12 s、方位角只在水平面 |
| `app/src/main/java/com/spacetraveler/hud/HudSnapshot.kt` | 恒 5 行, 分区, 缺数据破折号, 告警色, 半角量化, 停靠读数, 星表距离, 锁定优先, 目标名随语言, 专名显示名 | 遥测 + 面板专属读数 → 可直接画 / 直接打印的五行快照；目标 / 贴近天体两格在**成型时**过 `texts::displayName` |
| `app/src/main/java/com/spacetraveler/hud/HudPanelRasterizer.kt` | 位图, 纯黑底, 等宽数字, 缩字号截断, 收起图标 | 把快照画成 640×360 位图（CPU Canvas，不碰 SDK） |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudPanelAdapter.kt` | 加法四边形, 换贴图, 先绑后关, 贴图所有权, 后台上传, uploadAsync, pumpPendingUpload, 单张 in-flight, 贴图就绪日志, 无贴图不显示 | 场景里的一块 HUD 面板实体：位图上传（同步 / **后台**两条路径）+ 写 Transform；后台路径由主线程 `pumpPendingUpload` 换绑，同一实体只允许一张 in-flight |
| `app/src/main/java/com/spacetraveler/hud/adapter/PerformanceHud.kt` | HUD-5, 帧率, 性能面板, 只读, 无碰撞体 | 把监测读数绘制到独立面板，保持四个交互槽的计时独立 |
| `app/src/main/java/com/spacetraveler/hud/adapter/GrabUnlockHint.kt` | 抓握解锁, 拳头, 倒计时, 朝眼, 贴图复用 | 在手旁显示面向玩家的解锁倒计时，按秒切换预先生成的贴图。 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudMeshFactory.kt` | 网格共用, 加法混合, 不写深度, 关色调映射, 进程级缓存, toGlobal, valid 兜底, closed MeshResource | HUD 的两张网格与唯一材质配方（每种失败各对应一种穿帮） |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudSolidQuadEntity.kt` | 无贴图四边形, 纯色加法, 只换基色, 门框竖线, 方形光效 | 不带贴图的纯色加法四边形：门框竖线与传送门方形光效共用，每帧只改姿态与颜色 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudDeckCropMesh.kt` | UV 窗口, 裁剪而非缩放, 左右两张网格, 换网格模型, 门框 | 面板滑入竖线时的贴图窗口：预建左右两张四边形，运行期只换 UV（不新建网格） |
| `app/src/main/java/com/spacetraveler/hud/HudGaze.kt` | 视线求交, 归一化 uv, 背对不命中, 停留计时, 换行清零, 滑块抓取, 宽限, 不自激振荡, 图标判定共用 | 注视 → 面板上的一点（归一化 uv），以及"注视停留 / 抓滑块 / 指图标"三个状态机的入口 |
| `app/src/main/java/com/spacetraveler/hud/HudPanelLayout.kt` | 像素排版, 归一化矩形, 命中切行, 滑块带, 行星行, 与光栅化同源 | 面板贴图像素布局 ↔ 归一化矩形的唯一换算处，行 / 滑块 / 行星区的命中判定 |
| `app/src/main/java/com/spacetraveler/hud/adapter/ControllerRaySource.kt` | 手柄射线, 扳机, 触发点击, 适配层, 右手, 静态占位位姿, 降级注视, 帧序号, 点击认领观测 | 右手柄位姿 → 一条 `HudPointer`，并把扳机 / 自建注入记成待消费点击；唯一 import 手柄 SDK 的地方。2026-12-09 起带 `frameSerial` / `beginFrame()`（帧内有效、跨帧作废）与 `outcomeObserver`（认领 / 丢弃归因） |
| `app/src/main/java/com/spacetraveler/hud/adapter/TriggerClickLifetime.kt` | 点击寿命, 帧内有效, 跨帧作废, 重帧不吞点击, 扳机 0.25 s, 本帧超龄, 纯函数, BUG-0326 | 一次待消费点击的**寿命判定**（纯函数，无 SDK）：自建注入按**帧**（同帧必收、跨帧作废），真实扳机按 0.25 s 墙钟；让重帧不再吃掉同一帧注入的点击 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckContent.kt` | 位置链文本, 目标链, 缺级补横线, 经纬度文本, 四页装配, hudDeckPagesOf, 槽位分配 | 四屏页面的装配：位置 / 目标链文本、坐标文本、按编号把四页挂到槽位上（纯函数，可 JVM 测） |
| `app/src/main/java/com/spacetraveler/hud/HudDeckInput.kt` | 指向, 命中判定, 中央球抓取, 拖动锚点, 标称槽位矩形, 点击语义, 仰角偏移, 落点换回世界点 | 指向类型 + 命中判定（先球（仅手动模式）、再本帧可见面板、最后槽位标称矩形）+ 抓球 / 行停留 / 点击三个状态机 |
| `app/src/main/java/com/spacetraveler/hud/HudInventoryActivation.kt` | hud-4 物品行, 停留, 点击, 布置模式, 虚影, 免疫窗, 二次激活, HudInventoryRowPolicy, HudRowRearmGuard | 物品行激活的纯判定：停留只能收起已放出的行、放出/布置只能点击发起；以及同一行 0.40 s 免疫窗（挡住同帧双发 / 双击 / 停留重计） |
| `app/src/main/java/com/spacetraveler/hud/HudDeckLayout.kt` | 单块排版, 8 行, 行高 57, 归一化矩形, 命中切行, 与光栅化同源 | 单块 640×512 面板的像素排版 ↔ 归一化落点，以及落点切行（最多 8 行） |
| `app/src/main/java/com/spacetraveler/hud/HudDeckRasterizer.kt` | 四面板贴图, 640 × 512, 八行版式, 球渐变, 128², 4Hz 上传, 指向光点, 航线蛇形, 轨道图, 物品行 | 把一块面板的页面画成 640×512 位图（文字 / 航线链 / 轨道图 / 物品行）、中央球的 128² 径向渐变，以及手柄落点的点 + 环光点 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckSpec.kt` | 四面板布局, 槽位几何, hud-1..hud-4 编号, 朝眼倾斜, 中央球姿态, 定位核心, 整组旋转, 8 行 512 px, 仰角 ±15°, 光标角直径 0.7°, 兜底 1.15 m | 四面板槽位几何与按位置编号、每块朝眼的姿态、中央球（未抓取跟整组 / 拖动跟指针 / 松手回中下方）与指向光标的尺寸、整组旋转与角度折回 |
| `app/src/main/java/com/spacetraveler/hud/HudPointerCursor.kt` | 光点, 准星, 落点, 角直径, 兜底深度, 是否命中 | 手柄指向光标的一次摆位（Stage 坐标，米）：贴命中点，尺寸按 0.7° 角直径随距离换算 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckPortal.kt` | 传送门, 门框竖线, 滑入滑出, 时间轴反算, 贴图窗口裁剪, 方形光效, 竖线变灰, 反向连续, startReveal, 亮度不回跳 | 四面板开合的纯逻辑：阶段机、露出比例（可中途反向，从反向那一刻的实际露出继续）、竖线姿态与亮/灰插值、只有伸出时才有的方形光效 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckRuntime.kt` | 单屏展开, 每槽位独立, 视线离开 5 秒, 5.0 s, 传送门相位, lookAt, advance, 收起返回列表, 取代整组自动收起 | 四屏各自的开合状态机：视线落在哪块就展开哪块，该块视线离开 5.0 s 才收起，其余块不受影响 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudDeckRig.kt` | 随头跟随四屏, 独立装配, 不依赖舷窗宿主, 阻尼跟随, 中央球, 门框竖线, 4Hz 重绘, 注视展开五秒收起, 仰角偏移取证, 扳机与注视二选一 | 随头跟随的四屏 HUD **整组**（没有座舱宿主时的独立装配，例如天体表面）：装配 4 块面板实体 + 中央球 + 每槽门框竖线 / 方形光效，按 `hudDeckSlotPose` / `hudDeckHubPose` 阻尼跟随，喂 `HudDeckRuntime` 开合、`HudPointer` 命中与扳机点击，4 Hz 重绘贴图；`elevationOffsetDegrees` 只给调试取证把整组压进相机视线 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckPage.kt` | 类型化页面, sealed, 位置页, 天文结构页, 载具页, 物品页, equals 即重传判据, 一行读数, describe | 四屏内容页的类型定义与 `HudPanelContent.readout()`：页面不可变、相等即不用重传贴图 |
| `app/src/main/java/com/spacetraveler/hud/HudCelestial.kt` | 天文结构页, 星系团文字, 星系示意, 行星系轨道图, 对数半径, 点选黄圈, 锁定按钮, 已登陆天体 | hud-2 页面与轨道图布局：按所在层级出不同画面，含点选圈与右下「锁定」的命中矩形 |
| `app/src/main/java/com/spacetraveler/hud/HudRouteChain.kt` | 航线链, 蛇形, 每行 5 格, 15 格, 飞船标志, 空心圆环, 实心绿点, 已过暗灰, 截窗, 回看 2 格 | hud-1 第 5–7 行航线链的装配与格位布局：排版与命中判定共用一份归一化坐标 |
| `app/src/main/java/com/spacetraveler/hud/HudInventory.kt` | 物品清单, 舱内三件, 地表多媒体浏览器, 平板, 星图, 驾驶组件, 唱片机隐藏, 行布局 | hud-4 的语境 / 物品枚举 / 清单与会话内按钮行布局，点击即切换该物品的放出与收起 |
| `app/src/main/java/com/spacetraveler/hud/HudOrientation.kt` | 自动朝向, ±44°, 边界, 1 秒闸门, 90°/s, 追平 0.75°, 角差折回, 手动复位, 只追平才停 | 整组朝向模式与自动追随状态机：边界内方位不变、偏出满 1 s 后按固定角速度追到正前方 |
| `app/src/main/java/com/spacetraveler/settings/HudOrientationSettings.kt` | HUD 朝向, 手动, 自动, 放置默认手, 右手, hud.default_hand, hud.orientation_mode, 持久化 | 保存平板设置中的 HUD 朝向和放置默认手，缺失或无效的默认手回退为右手。 |

## `locomotion` · 地表移动与 Holoport（2026-11-24 起）

> 领域层只做几何与状态机，场地由 `GroundSampler` 注入；`adapter/` 才摸实体。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/locomotion/Holoport.kt` | 落点解算, 射线与地形求交, 死区0.35m, 最远8m, 坡度夹取, 视角方位换算, 米与度, 世界水平坐标 | Holoport 的一次采样与落点解算（纯函数）：射线穿地形求交、死区 0.35 m、最远 8 m、按可站立性夹取、方位是相对视角还是对世界 |
| `app/src/main/java/com/spacetraveler/locomotion/HoloportDriver.kt` | 三阶段, IDLE AIM SETTLE, 指点瞬移, 一次性世界平移, 落地吸附, 拒绝条件, 不直接写船位 | 地表移动状态机（指点瞬移）：`IDLE → AIM → SETTLE`，瞄准段只记落点、速度恒 0、玩家原地不动；松杆 / 确认那一帧一次性给出世界平移量让玩家落到落点；只产出"该平移多少"，不自己改世界 |
| `app/src/main/java/com/spacetraveler/locomotion/HoloportIndicatorPose.kt` | 弧线起点, 落点, 高差, 目标不可站, 纯几何, Stage 坐标 | 一次落点指示器的**几何**（Stage 坐标 / 米，纯数据）：弧从哪开始、落在哪、高差多少 |
| `app/src/main/java/com/spacetraveler/locomotion/adapter/HoloportIndicator.kt` | 落点指示器实体, 弧线网格, 环网格, 可站绿色, 不可站红色, 每帧重建, 显隐 | 落点指示器的实体层：按 `HoloportIndicatorPose` 画弧与落点环，可站绿 / 不可站红，每帧按采样结果重建 |
| `app/src/main/java/com/spacetraveler/locomotion/GunAim.kt` | 手枪指向, 一次采样, 落点与方向, 纯数据 | 一次"手枪指向"解出的移动输入（纯数据，Stage 坐标 / 米）：食指射线落点、朝向、该瞬移到的落点；不含状态 |
| `app/src/main/java/com/spacetraveler/locomotion/GunPointController.kt` | 手枪状态机, IDLE AIMING CONFIRMED SETTLING COOLDOWN, 瞄准不移动, 确认才锁存, 到点世界平移, 冷却, 帧驱动纯Kotlin | 手枪指向移动的**状态机**（纯 Kotlin，帧驱动）：瞄准只给预览且移动量恒 0，拇指并拢那一刻锁存落点，确认后产出一次世界反向平移（指点瞬移）并进入冷却 |

## `math` · 纯数学

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/math/RadialProjection.kt` | 半径 · 归一化 · 外缘压密 · 投影 | 计算保留单位半径、压缩外缘的径向投影比例。 |
| `app/src/main/java/com/spacetraveler/math/StructureApproachGeometry.kt` | 角径, 天球, 裁剪, 深度分层, 光晕 | 计算位于天球内的远平面、四层点云的投影尺度与外缘光晕权重。 |
| `app/src/main/java/com/spacetraveler/math/FlightQuat.kt` | 四元数, 姿态, 旋转, 旋转轴, 局部欧拉, 归一化, 插值, 最短弧, slerp | 单位四元数（纯 Kotlin，2026-11-21 从 `flight` 迁入）：船体姿态、旋转轴提取、slerp、近似比较 |
| `app/src/main/java/com/spacetraveler/math/DoubleQuat.kt` | 双精度四元数, 单位四元数, 任意轴, 最短弧, fromUnitVectors, 旋转角夹紧, 双重覆盖, 球关节, 零SDK | 双精度单位四元数（纯 Kotlin）：任意轴旋转、最短弧对齐、slerp、按旋转角夹紧，供望远镜球关节反解使用 |
| `app/src/test/java/com/spacetraveler/math/DoubleQuatTest.kt` | 四元数锁, 旋转保长, 轴角读数, 共轭逆旋转, 反向退化, 垂直轴, 一百八十度, 夹紧保持轴, slerp单位球 | `DoubleQuat` 的纯数学事实锁（10 例）：保长、双重覆盖、反向退化不产生 NaN、夹紧只缩角不改轴 |
| `app/src/main/java/com/spacetraveler/math/Vec3.kt` | 向量, 三维, 归一化, 叉乘, 点积 | 三维向量（纯 Kotlin，米），零 SDK 依赖 |
| `app/src/main/java/com/spacetraveler/math/DeterministicRandom.kt` | 伪随机, xorshift64, 跨版本稳定, 同种子同结果, 高斯 | 跨 JVM 版本稳定的确定性伪随机流；星系的星点分布靠它可复算。 |
| `app/src/main/java/com/spacetraveler/math/LinearColor.kt` | 线性光, 双精度, HDR, 累加, sRGB 输出, 亮度 | 双精度线性光颜色（允许 HDR），用于烘焙累加；与单精度 `LinearRgb`（顶点色）分工。 |

| `app/src/main/java/com/spacetraveler/math/CoordinateHash.kt` | 逐像素抖动, 无状态哈希, 同像素同值, 线程安全 | 整数坐标 → [0,1) 的稳定随机数：逐像素抖动不依赖遍历顺序 |
| `app/src/main/java/com/spacetraveler/math/PoleGuard.kt` | 极点退化, 参考轴平行, 点积阈值, 0.9995, 1.81 度, 唯一判据, 东向两套答案, 候选轴 | 方向与参考轴「视为平行」的唯一判据（`|dot| ≥ 0.9995` ≈ 1.81°）：ENU、相位基、跨带换算、云场共用一套阈值，消掉 76°–88° 纬度上东向的两种答案 |
| `app/src/main/java/com/spacetraveler/math/HorizontalPoint.kt` | 水平面点, 米, XZ, Stage 坐标, 水平距离, 忽略高度 | 水平面上的一个点（米，Stage 的 XZ 两轴）：只保留平面坐标，避免高度差混进水平距离 |
| `app/src/main/java/com/spacetraveler/math/Fnv1aHash.kt` | FNV-1a 64位, 字符串种子, 同串同值, 跨语言一致, 星系命名哈希, 零SDK | 字符串 → 稳定 64 位哈希（FNV-1a）：同名恒星 / 行星在任何设备、任何 JVM 版本上得到同一个种子。2026-12-05 从 `universe/PlanetarySystem` 迁入：`surface` 也要用它，留在 `universe` 会逼出反向 import |
| `app/src/main/java/com/spacetraveler/math/Smoothstep.kt` | 平滑阶跃, 两端斜率0, 夹取01, Double与Float两版, 退化区间, GLSL同语义, 收口9份重复 | 平滑阶跃 `t²(3−2t)` 的唯一实现（`Double` / `Float` 两个重载，退化区间 `edge1 ≤ edge0` 时退化成阶跃）。2026-12-05 把 `surface` 与其余 8 处私有副本收口到这里：云场、地形淡出、星点亮度共用同一口径 |
| `app/src/main/java/com/spacetraveler/math/IntergalacticOffset.kt` | 位移向量, 光年三分量, 逐帧按船头积分, 转向保留路径, 零点起算, 零SDK | 团外深空的位移向量：自锚点起"飞了多远"（x/y/z 分量单位光年）；按每帧船头方向与里程累加，转向不丢已飞路径 |

## `navigation` · 姿态→天球 / 星尘 / HUD

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/navigation/LoadingPace.kt` | 自动接近, 动态限速, 预热时间, ETA | 按在途状态限制自动接近速度，独立估计用图边界时间。 |
| `app/src/main/java/com/spacetraveler/navigation/ApproachCorridor.kt` | 接近走廊, 逼近减速, 一帧穿过星球, 闭合速度, 10 秒到撞, 退出壳, 径向分量, 倒车保号, 帧率无关, 纯函数, 瞄准点总步长, 目标点限速, 转身瞬移, 绕行门, cappedStepTowardAim | 逼近段限速：每帧闭合量 ≤ `d·(1−e^(−Δt/10s))`，对船头行进锥内的每颗天体取最小（纯函数，不碰 SDK）。**另有 `cappedStepTowardAim`**：航点飞行时对"到当前瞄准点的总步长"压同一条律（不看方向），因为超巡速度与船头刚性耦合、转身在大速度下就是瞬移（BUG-0193 根因 C）。 |
| `app/src/main/java/com/spacetraveler/navigation/FlightTelemetry.kt` | hud, 遥测, 快照, 读数, 跃迁面板, 升档进度, 已抵达小节, 仅前进提示, 重锁文案, 停靠结构, 观测距 | 驾驶 HUD 的一次性快照：**只存数值与状态**（距离 `TargetDistance` / 层级枚举 / `WarpStatus`），措辞交给 `readout` 包 |
| `app/src/main/java/com/spacetraveler/navigation/FlightTelemetryReadouts.kt` | 遥测读数, 航程, 油门, 运动, 层级链, 跃迁头部, 跃迁细节, 抵达成员行, 锁定按钮, 进度条标签, 按语言渲染 | `FlightTelemetry` 的措辞扩展（`odometerReadout(texts)` / `warpHeadline(texts)` …），中文逐字复刻旧实现，英文复用同一套规则 |
| `app/src/main/java/com/spacetraveler/navigation/adapter/SkyFlightRig.kt` | 天球, 姿态, 抖动, 旋转写反, 初始姿态, 水平正放, 银心, 大舷窗, 只读姿态导出 | 把 `skyRotation`（R）接到窗外天球的唯一转换处（抖动只叠在 R 上），与舷窗无关；开局 `Δ₀ = I`、`A₀ = 银心方向`、`R₀ = A₀⁻¹`（"窗外正前方是银心"与"模型水平正放"同时成立） |
| `app/src/main/java/com/spacetraveler/navigation/StarDustField.kt` | 星尘, Stage场, 孔径视锥, 立体角预算, 逐粒子, `ω×p`, 长度档, 静止不可见, 重生均匀, 按预算抽窗, 世界粒子数, 条数恒等于预算, 外周 10 赫兹, STAR_DUST_PERIPHERAL_INTERVAL_SECONDS, 调试单位窗 id | 一份 Stage 尘埃场：粒子只养在各窗孔径视锥的并集里；**重生按预算加权抽窗、沿视锥全长均匀**；每窗烘出条数 = 该窗预算；外周窗的重烘间隔常量（0.1 s）也在这里 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustRig.kt` | 多窗星尘, 一份世界场, 逐窗残余, 轮转重烘, Delta标脏, 倾斜吸附, 孔径随眼动, 窗缩放标脏, 流向投影, 帧内顺序, 烘后取残余, `framesNow`, 一顿一顿, 休眠窗剔除, 唤醒强制标脏, 预热, 外周降频, 10 赫兹, 逐窗重烘计数, `bakeCountOf`, peripheralWindowFlags, 逐窗状态按 windowId, `trackedWindowIds`, 删窗重排, 新窗标脏 | 驱动一份 `StarDustField`；`Δ`/窗位姿/眼睛位置/孔径尺寸变化整表标脏；每帧最多一扇；**残余必须在 `takeBake` 之后用 `framesNow()` 取**；休眠窗从轮转里剔除但不清时钟，唤醒那一帧强制标脏（预热）；外周窗（B 档）的 `due` 门槛放宽到 10 Hz，条数与方向不变；**逐窗状态按 `windowId` 对齐**（删窗 / 挪窗不再串状态） |
| `app/src/main/java/com/spacetraveler/navigation/StarDustStreak.kt` | 星尘光条, 尾+头, 窗面局部坐标, 亮度, 渲染契约 | 模型层输出给渲染层的一条光条（尾 / 头 / 亮度），坐标是窗面局部米 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustLengthTable.kt` | 长度档, 5 档离散, 长度单位, 每升一档加一阶, 星点, 截断高斯, 出生分位, 分层抽样, 档内速度比例, 对数归一 | 星尘拖尾长度阶梯表（纯函数）：速度档 → 基准阶梯（亚光速 5 档 0.30 m、每升一档 +0.30 m）、档内速度比例 → 5 档出现概率、分位 → 长度档 |
| `app/src/main/java/com/spacetraveler/navigation/SkyProfile.kt` | 剖面, 母星系档, 程序化档, 虚空档, 星点开关, 深空亮度, 层级判据 | 窗外那片天属于哪一档剖面，以及这一档该开哪些层 |
| `app/src/main/java/com/spacetraveler/navigation/NavigationList.kt` | 导航行, 顺序照抄不重排, 按 id 锁定, 距离文本, 锁定读数, 已停靠, 星表距离, 行名随语言, 专名显示名 | 平板导航页的行成型：顺序与锁定判据（id 而非下标）；**行名只换显示名**（`texts.displayName`），`id` 仍取数据名 |
| `app/src/main/java/com/spacetraveler/navigation/ArrivalApproach.kt` | 抵达扑面, 整个行星系, 远距, 落点距, 对数插值, easeOut, 五秒, 环步节流, 最外半长轴 | 「整个行星系铺面而来」的观测距时间线（纯函数）：远距 = max(1.4 × 最外半长轴, 落点距 × 2, 0.02 AU)，在**对数空间**按 easeOut 收到落点距，5 s 走完；天体与轨道线共用同一个返回值 |
| `app/src/main/java/com/spacetraveler/navigation/SurfaceGeography.kt` | 表面经纬度, 极轴 +Y, 本初子午线 +Z, 叙述性地理系, 当地北东天, 极点退化, 经度 0–360, 表面读数 | 表面地理系（纯函数）：叙述性极轴 / 本初子午线 → 纬度（`asin(d̂·POLE)`）/ 经度（`atan2(d̂·East₀, d̂·Prime)`），并给出当地 ENU 三轴供姿态解算 |
| `app/src/main/java/com/spacetraveler/navigation/SurfaceAttitude.kt` | 航向, 俯仰, 翻滚, 表面姿态, 可逆解算, 投影到地平线基, 高俯仰混进 roll, basisOf, measure, 夹角 | 表面姿态三元组（纯函数，可逆）：`measure` 由机身三轴解出航向 / 俯仰 / 翻滚，`basisOf` 由三元组造回正交基；翻滚必须投影到**垂直于机头**的地平线基，否则高俯仰会把 pitch 混进 roll |
| `app/src/main/java/com/spacetraveler/navigation/CruiseProjectionCache.kt` | 静置, 天球投影, 船位, 导航目标, 逐帧 | 以行星系实例、双精度船位和主星方向复用最近的巡航投影，覆盖态目标单独计算。 |
| `app/src/main/java/com/spacetraveler/navigation/SystemGeometryCache.kt` | 系内几何缓存, 按实例引用失效, 行星中心, 卫星中心, 双精度与单精度同源, 消掉 FNV 哈希, 消掉字符串插值, 卫星先走行星路径 | 一个行星系的**几何常量**（行星 / 卫星在系内局部坐标里的中心位置）按 `PlanetarySystem` **实例引用**缓存，同一实例每帧只算一次：`planetCentersLocalAuDouble` / `moonsWithCentersLocalAu` 每帧被调 8–12 次，每次重算 64 位哈希 + 字符串插值 + O(n²) 查找。卫星路径必须先经过行星路径，否则会命中一份空表 |
| `app/src/test/java/com/spacetraveler/navigation/CruiseProjectionCacheTest.kt` | 天体位置, 微小位移, 方向改变, 光照覆盖, 目标 | 验证精确复用、船位方向失效与覆盖隔离。 |
| `app/src/test/java/com/spacetraveler/navigation/SystemGeometryCacheTest.kt` | 一实例只算一次, 换实例即失效, 卫星与行星同源, 孤儿卫星跳过, 先算卫星再取行星不空, 双精度单精度同源, reset 重算 | 系内几何缓存的回归锁：同一实例只算一次、换实例立刻重算、卫星中心必须挂在母行星上、母行星不存在的卫星要跳过、**卫星路径不许把行星表清空后不填**（真实入口踩过） |

## `platform` · SDK 适配层

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/platform/DeviceStatus.kt` | 电量, wifi, 信号, 快照, 中立类型 | 设备状态中立快照（不含 SDK 类型） |
| `app/src/main/java/com/spacetraveler/platform/ResourceSubmissions.kt` | 并发控制, 资源提交, 贴图上传, 帧压力, 中断, 排队时间 | 后台串行创建纹理，用任务编号分开记录排队和平台调用。 |
| `app/src/main/java/com/spacetraveler/platform/RenderReserve.kt` | 预热暂停, 内存压力, 弱引用, 备用资源, 冷却, onTrimMemory | 通知各场景回收闲置资源，并限制冷却期内的预热。 |
| `app/src/main/java/com/spacetraveler/platform/DefaultContainerName.kt` | 容器名, 反射, 默认窗口, 收起面板, 截图取证 | 反射读平台的默认窗口容器名（无参重载收不到默认窗口，见 KB 06 §2.2） |
| `app/src/main/java/com/spacetraveler/platform/DeviceStatusMonitor.kt` | 订阅, 电量, wifi, 广播, 平台适配 | 电量与 WiFi 的平台适配层，产出中立快照 |
| `app/src/main/java/com/spacetraveler/platform/EmulatorRuntime.kt` | 模拟器判定, 强信号, ranchu, 指纹, 默认档, 误判方向 | 判断运行环境是不是模拟器：决定默认画质档用 2K 还是 4K（宁可漏判，不误判真机） |
| `app/src/main/java/com/spacetraveler/platform/DiagnosticsGate.kt` | 诊断通道判据, FLAG_DEBUGGABLE, diagnostics meta-data, perf 变体, ART 不给 debuggable 做 AOT, 78 µs/纹素, 产品包不可误开 | 「这个包要不要开诊断通道」的唯一判据（调试指令服务 / perf 探针 / `/proc` 采样）：`debuggable` **或** manifest 的 `com.spacetraveler.diagnostics`，后者只写在 `perf` 变体清单里 |
| `app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt` | activity, 启动, 空间应用, 运行时权限, GeckoRuntime | 宿主创建后预热网页运行时，串行分发权限请求和结果。 |
| `app/src/main/java/com/spacetraveler/platform/ActivityLookup.kt` | ContextWrapper解包, 找宿主Activity, 运行时权限, ContextThemeWrapper, 找不到返回null | 从 Compose / 适配层拿到的 `Context` 一层层向外找到真正的 `Activity`（申请运行时权限用）；没有 Activity 时回 `null`，让调用方安静降级 |
| `app/src/main/java/com/spacetraveler/platform/PerfTrace.kt` | Perfetto, 切片, 逐帧耗时, atrace, 埋点, 帧统计, 线程隔离, 慢帧明细 | 记录系统切片，并在开启统计的线程按帧复用计时槽。 |
| `app/src/main/java/com/spacetraveler/platform/QuatMath.kt` | 四元数, 几何, 对齐, 旋转向量, 最小值 | 空间几何小工具（四元数、方向对齐、把方向向量按四元数旋转） |
| `app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt` | application, 初始化, 生命周期 | Application 子类：进程级初始化 |
| `app/src/main/java/com/spacetraveler/platform/VectorBridge.kt` | 向量桥, vec3, vector3, 转换, 唯一 | Vec3 与 SDK Vector3 之间的唯一定义转换处 |
| `app/src/main/java/com/spacetraveler/autopilot/RoutePlanStore.kt` | 航线存档, 偏好, 单槽位, 整体一段文本, 存档无效回空草稿, 读不抛异常, 写失败只警告, 重启恢复草稿, 不存执行状态, R7 适配器跟着数据走 | 航线草稿的持久化：整条航线存成一段文本进 `SharedPreferences`；坏存档 / 读失败回空草稿并记一行警告，不把 Stage 拖死。住在 `autopilot` 而不是 `platform`（R7：存档格式属于领域，最低层不得反向 import）。 |

## `placement` · hud-4 抛物线放置（2026-12-03 起）

hud-4 的「指哪放哪」：纯函数求解抛物线落点与红绿合法性，适配层只画一个半透明盒体虚影。
零 SDK 依赖（`PlacementSolver` / `PlacementForm` 只吃 `Vec3`），方向是 `tablet → placement`。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/placement/PlacementSolver.kt` | 抛物线, 落点, 虚影, 红绿, 合法性, 贴墙, 望远镜只能贴墙, 前面是墙放不下, 太近, 太远, 射程, 步长, 重力, 初速, 墙面矩形, 地板, 纯函数, ghostHalfExtentsM, 虚影半尺寸 | 抛物线放置的**纯数学**：固定初速 4.6 m/s + 重力 9.81 m/s² 走 28 步，取最早的"地板 / 竖直墙面"交点，再按 `PlacementForm` 与射程 `0.6–4.0 m` 判红绿，并给出朝向（地面朝玩家 / 墙面朝房间内侧）；`ghostHalfExtentsM` 给每件物品的盒体半尺寸 |
| `app/src/main/java/com/spacetraveler/placement/adapter/SummonGhostRig.kt` | HUD-4, 放置外框, 线框, 长方体, 包络, 中心, 水平偏航, 淡出 | 按物品包络、中心和朝向绘制十二条棱，确认后保持该位姿并淡出。 |
| `app/src/main/java/com/spacetraveler/placement/CabinPlacement.kt` | 舱内放置, 凌空, 贴墙, 体积碰撞, 沉浸式星图, 望远镜, 驾驶三件套, 默认间距 | 维护舱内物体的放置类别、体积碰撞开关及默认占地，沉浸星图可凌空放置且不参与体积碰撞。 |

## `porthole` · 舷窗宇宙渲染（2026-11-21 起）

从 `universe` 拆出的**渲染装配层**：只放 Stage ECS / Portal 世界的装配与网格，宇宙内容（星表、行星系、贴图烘焙）仍留在 `universe`。
方向是单向的：`porthole → universe`（取数）与 `porthole → navigation`（读星尘条 / 超巡状态），`navigation` 通过 `adapter/SkyOrientationSink` 反向只认契约，不 import `porthole`。

| 文件 | 关键词探针 | 职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt` | 舷窗渲染包, 宇宙数据与渲染分层, 世界工厂, 天球朝向接收, SkyOrientationSink, 依赖倒置, 星空球, 星尘层, 天体层, 天球朝向, 中心天体球, 吸积盘贴图, 抵达逼近, 图层补建, 失败自愈, 超巡压缩, 行星代理, 星环首帧, 贴地天球旋转, SphereProxy, T1, 跨带淡化, 淡入淡出, BAND-FADE, 透明度斜坡, 代理重建, 曲壳带窗面, 接管阈值, 世界附加层, 后建补挂, 删世界, 摘引用, 注销, PortalMaterial 转 global, dispose 释放, 休眠窗, 跳过跟眼, dormant, 共用天球网格, 共享 MeshResource, 分帧打点, 共用宇宙世界, SharedUniverseWorld, SkyRig, worldRigs, windowId 取键, 引用计数, openWindowCount, pumpSkyLayers, 分割图层建网格, 图层分帧, 外周窗标记, setPeripheralWindows, peripheralWindowFlags, 轻量星点世界级, 可见性唯一写者, 幂等收敛, `surfaceRasterDecision`, 休眠整扇跳过, 曲壳带读数, 静默失败, 帧预算二十五毫秒, bodyRadiusM注入, 途径足迹换算, 待画队列 PendingSurfaceRaster, 预算延后, ST-T2-Upload, 后台建贴图, 上传在途防积压, 行分片, 在途任务 surfaceRenderTasks, SurfaceRenderTask, 推 N 片, 冻结几何丢任务, toGlobal 全局资源, closed MeshResource, valid 判据, 缓存被平台释放, 失败退避重试, persistSharedResource, starResourceCacheIsClosed, EarthDiscRefresher, 圆面按观察者重烘, 缓存键带船头量化, 皮肤帧进键, 天球圆面, 圆面接管, SKY_DISC, 圆面未接管原因, 物理米口径, 窗足迹, 日志去重键, 括号前类别, 圆面未接管原因, 轨道线分组显隐, orbitGroupActive, applyOrbitRingVisibility, 换系后旧轨道收起, clearOrbitRings 作废旧账 | 「窗外那个宇宙」的工厂：**全场景唯一**的 `SharedUniverseWorld`（锚 Stage 原点，被 N 个 Portal 面引用，`openWindowCount` 归零才销毁），窗口只登记 `SkyRig`；超巡每帧径向压缩真球；行星角径 ≥1.2° 挂**天球圆面**（`SKY_DISC`，逐像素地表 + 体积云），建不出来时退回 T1 球面代理；T2 窗面贴图按保角径上限接管同一颗天体；建好的世界回调 `UniverseWorldDecorator` 让别的层往里挂实体，删窗时对称地摘掉引用（BUG-0027）；共享窗面 `PortalMaterial` 转 global 由 `dispose` 释放（BUG-0030）；休眠窗按 `windowId` 判、跳过天球跟眼 / 星尘摆位 / **曲壳带光栅化**；**星空球网格全场景共用一份**（BUG-0049 Phase 1）；**三份图层由 `pumpSkyLayers()` 每帧建一份**（Phase 1.5）；星点 / 晕圈 / 轻量星点三层的可见性只有 `applyWorldContentTier` 一个写者（幂等）；**跨实体共用的网格 / 贴图一律 `toGlobal()`**（星体六份 + 行星球面代理），只有各自的释放函数能 `close()`（BUG-0112 / BUG-0114） |
| `app/src/main/java/com/spacetraveler/porthole/CruiseResourcePlan.kt` | 巡航, 预取, 航点, 程序图集 | 稳定锁定后选择原图或生成路径，按实际任务状态提供限速依据。 |
| `app/src/main/java/com/spacetraveler/porthole/CruiseBodyCache.kt` | 巡航, 行星系实例, 代理数据, 云量, 稳定锁定, 全球图预取 | 缓存当前行星系的静态派生量，锁定目标一秒后尝试预取，空闲时预取近轨大行星。 |
| `app/src/main/java/com/spacetraveler/porthole/PlanetProxyPreparation.kt` | 球面代理, 顶点色, 后台采样, 锥外预取, 光照, 贴图接管, 过期任务 | 单线程准备球面模型，首次可见时校验预取光向和朝向，丢弃过期结果。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyLensTracking.kt` | 视角滞回, 静止跳帧, 过期回调, 阴影投影 | 按黑洞身份、方向和视半角决定偏折、补新层和离开复原。 |
| `app/src/test/java/com/spacetraveler/porthole/SkyLensTrackingTest.kt` | 静止万帧, 入场退出, 斜视窗角, 旧批次 | 锁定透镜更新边界和偏轴舷窗视野。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyLensRig.kt` | 黑洞近景, 引力透镜, 天空偏折, 原始坐标, 异步提交, 离开复原, 交错顶点, 短弧索引 | 分批快照银河与星点网格，后台计算偏折，主线程只提交当前结果，离开后复原。 |
| `app/src/main/java/com/spacetraveler/porthole/DynamicSkyMesh.kt` | 红移, 轨道环, 星尘, 索引快照, RawMesh, 增量上传, 顶点色, 纹理坐标 | 同槽位固定拓扑写动态顶点，变更时重建，失败回退原 MeshModel。 |
| `app/src/main/java/com/spacetraveler/porthole/CurtainMeshes.kt` | 红移, 前蓝后红, 离屏网格, 顶点色 | 独立线程按同一外观和相位写前后两片，跟踪网格所有权并在主线程释放。 |
| `app/src/main/java/com/spacetraveler/porthole/CurtainPairRenderer.kt` | 红移, 双缓冲, 预热, 实体换绑 | 在场景回调成对换入已完成的颜色流，处理绑定失败和退出。 |
| `app/src/main/java/com/spacetraveler/porthole/StarGlareLayer.kt` | 舷窗, 主星, 亮核, 偏轴散射, 逆旋转, 视角阈值, 共享网格 | 用共享网格和径向图绘制亮核与外晕，按累计视角、尺寸和颜色变化更新变换与基色。 |
| `app/src/main/java/com/spacetraveler/porthole/SurfaceRasterWorker.kt` | 光栅化下沉, 后台单线程, ST-T2-Raster, 完成队列, ConcurrentLinkedQueue, 一片画完整幅, 主线程只收图, drain, submit, shutdown, 冻结几何, 六毫秒预算 | T2 曲壳带 CPU 光栅化的**后台单线程**执行器（2026-12-11 真机：数学 135 ms 占主线程 ⇒ 帧间隔锁在 13 ms）。任务在主线程建、后台一次画完、主线程 `drain` 只换贴图（几十微秒）；`SurfaceRenderTask` 仍是本类的键，执行器不碰 ECS / 平台对象 |
| `app/src/main/java/com/spacetraveler/porthole/StarDustMesh.kt` | 星尘网格, 拖尾几何, 光条, 梯形宽度, 加法混合, 角宽, 现算包围盒, 一次性烘焙, `starDustBoundingBox`, 外扩余量, 最小半跨, 包围盒量化, 稳定化, 半米网格, 替换单价, 分段埋点, 分配卫生, 索引缓存, 复用 UV | 星尘光条的顶点生成（固定 1.2 m、梯形宽度、包围盒按这一批顶点现算）+ **包围盒量化到 0.5 m 网格**（`stableStarDustBounds`，让平台替换单价从 74 ms 降到 13 ms，BUG-0065 §16）；替换拆成 model / bounds / upload 三段埋点 |
| `app/src/main/java/com/spacetraveler/porthole/RedshiftCurtainMesh.kt` | 双水幕网格, 三角带, 加法混合, 每帧重建, 顶点色预乘, 平台侧封装 | 把红移 / 蓝移双水幕的顶点数据（位置 + 预乘顶点色）摊成**一块加法混合网格**，每帧重建一次；平台侧只负责材质与实体，色表与波形留在纯函数里 |
| `app/src/main/java/com/spacetraveler/porthole/ShaderDomeGpu.kt` | GPU 穹顶, 着色器图材质, cloudDome, surfaceSky, 加法混合, 单位球缩放, GpuDomeSpec, 无逐像素 alpha, 材质加载 | 用一份 `ShaderGraphMaterial` 画的**球面穹顶**（云 / 天空+云共用）：单位球网格半径烘成 1、真实半径由实体缩放给，绘制逻辑一套、只有 [GpuDomeSpec] 不同（`CloudDomeScene` / `SurfaceSkyScene`、着色器入口、端口名） |
| `app/src/main/java/com/spacetraveler/porthole/ProxyBodyClaim.kt` | 天体认领, 显示名不是身份键, matchesBodyName, bodyId, 生成行星系, 球面代理认领, 母星系恰好一致, BUG-0180 | 在窗外天体表里认领"生产者描述的那一颗"：走 `SkyBody.matchesBodyName`（有 `bodyId` 只认它），不再比显示名 —— 生成行星系里代理链因此认得到行星 |

## `readout` · 领域读数的文案层（2026-11-23 起，纯 Kotlin）

领域对象只存数值与状态，**措辞**全在这里出：同一份读数按 `ReadoutLanguage` 渲染成中文或英文。
日志与调试回执固定走 `ReadoutTexts.Chinese`，不随界面语言漂移；本包不依赖 Android / Compose，
JVM 单测直接比两句话（"英文里不许有汉字"就是一条断言）。

| 文件 | 关键词探针 | 职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/readout/ReadoutTexts.kt` | 读数文案, 双语, 中英相邻, 航程, 油门, 目标距离, 跃迁状态, 降落说明, 航线读数, 星图 ETA, 档位全名, 英文 SI 前缀, 日志恒中文, HUD 四面板, 离面高度, 中心天体类型, 恒星光谱型, 航线单复数, 专名显示名, displayName, 天体英译名, 星表前缀英译, 未收录原样, 星图面板按钮, starMapMessage, 25 变体 | 玩家可见读数的**唯一文案表**：数量 / 距离 / 层级 / 相位 / 降落 / 航线 / 星图 / HUD 四面板 / 星图桌边面板与状态行，中文与英文紧挨着写（改一处就能看到另一处）；**专名的显示层映射**也在这里（`displayName`：14 个真实天体表 + 命名前缀表，中文早返回、未收录原样，绝不写回数据模型） |
| `app/src/main/java/com/spacetraveler/readout/TargetDistance.kt` | 目标距离, 观测距, 轨道半径, 绕母行星, 光年, 千 km, 不写 0.00 AU, 结构化 | 目标距离的四种结构（观测 / 轨道 / 绕母行星 / 光年），附向后兼容的格式化函数 |
| `app/src/main/java/com/spacetraveler/readout/StarMapMessage.kt` | 星图状态, 结构化回执, 25 变体, 不拼中文, 日志恒中文, 锁定名走 displayName | 星图操作结果的**结构化消息**（有意向量 / 半径 / 目标名 / 角度），句子一律留给 `ReadoutTexts.starMapMessage`；领域状态机不再拼中文串 |
| `app/src/main/java/com/spacetraveler/readout/LandingReadouts.kt` | 降落按钮, 起飞, 降落中, 状态说明, 离地高度, 坡度过大 | `LandingReadout` 的措辞（按钮四种状态 + 按钮下说明），中英各一份 |
| `app/src/main/java/com/spacetraveler/readout/WarpStatusTexts.kt` | 跃迁状态一行, 日志恒中文, statusText, 中文回执 | `WarpTransit.statusText()`：日志 / 调试回执专用的中文一行（不随界面语言变） |

## `room` · 空间感知

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/room/RoomScan.kt` | 墙, 墙皮补丁, 吸附, 选墙, 扫描结果, 落点, 坐标空间换算, transformedPoints, 房间几何进内容空间 | 房间扫描结果：墙面、墙皮补丁、选墙与落点吸附；`transformedPoints` 把整份几何从 Stage 换到内容空间（唯一入口） |
| `app/src/main/java/com/spacetraveler/room/FrontWallChoice.kt` | 前墙唯一出口, chooseFrontWall, 船头墙, noseWall 取不到退回 bestWall, 望远镜安装面, 风挡, 小墙退墙心 | **前墙选择的几何唯一出口**：`noseWall()` 取不到才退回 `bestWall()`；望远镜安装面 / 离墙窗默认落面 / 风挡都只认它 |
| `app/src/main/java/com/spacetraveler/room/HorizontalSurface.kt` | 水平面, 地板, 天花板, 承载面 | 一块水平承载面的类型与几何 |
| `app/src/main/java/com/spacetraveler/room/adapter/MeshRoomScan.kt` | 网格, 墙面提取, 聚类, 地板矩形 | 从空间网格提取墙面 / 地板矩形 |
| `app/src/main/java/com/spacetraveler/room/adapter/PlaneHorizontalSurfaces.kt` | 平面锚点, 地板, 天花板, 水平 | 从平面锚点取水平承载面 |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomScanSources.kt` | 数据来源, 轮询, 超时, 降级, 网格, 平面, 降级判据, hasHostableWall, 门扇不算墙, 网格只扫到门 | 房间扫描的数据来源与超时 / 降级策略；**降级判据是「有没有能承载的墙」而不是「walls 非空」**（BUG-0313：网格只扫到一扇门时旧判据不降级，相位定死 `NO_WALL`） |
| `app/src/main/java/com/spacetraveler/room/adapter/OccluderBatch.kt` | 网格合批, 窗洞, 遮挡, 绘制, 三角形 | 仅将房间深度几何按邻近区域分组，合并位置和索引，保留原锚点引用。 |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomMeshOccluder.kt` | 逐像素, 遮挡体, 网格锚点, 深度, 舷窗挖孔, carvePortholes, 吸附区 | 使用同一份房间快照构建深度网格、局部挖孔，拒绝过期资源。 |
| `app/src/main/java/com/spacetraveler/room/RoomScanStatus.kt` | 四态, 扫描中 就绪 无墙 无权限, 失败理由, 恢复出口, RoomScanOutcome, 状态与几何分开 | 房间扫描的**四态判定**（缺口 #3）：把"为什么没扫到"分别归到无墙 / 无权限，并给出过渡页要不要显示恢复出口 |
| `app/src/main/java/com/spacetraveler/room/DemoRoom.kt` | 演示房间, 程序化 6.0乘5.2乘2.6, demo协议来源, 不读不写存档, 兜底房间 | **演示房间**：程序生成的规则房间（4 墙 + 地板 + 天花板），房间用不了时给玩家一个能看编辑界面的临时平台 |

## `settings` · 系统设置

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/settings/SkyQualitySettings.kt` | 画质, 4k, 8k, 持久化, 唯一写者 | 星空画质档位：唯一写者 + 持久化 |
| `app/src/main/java/com/spacetraveler/settings/UniverseDataSettings.kt` | 开启虚拟天体, 真实天文数据, universe.virtual_bodies, 默认开, 只影响下一段锁定, 唯一写者 | 「开启虚拟天体」开关：关掉后不再用生成的结构补宇宙（星图只锁到群、跃迁窗口按有数据的最高层级开）；切换不追溯已停靠的位置 |
| `app/src/main/java/com/spacetraveler/settings/ImmersiveChartSettings.kt` | 三参数持久化, 立方体边长, 展开边界半径, 挤压进程, 星图模式, 净化, SharedPreferences | 沉浸星图参数与承载方式的玩家设置：三条几何参数 + `IMMERSIVE / TABLETOP` 模式；读写都过 `ImmersiveChartParams.sanitized()`，是唯一写者 |

## `starmap` · 可观测宇宙星图（2026-11-13 起）

| 文件 | 关键词探针 | 一句话 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/starmap/ChartPresentation.kt` | 星图呈现, 单源, 装配了哪套, 实体层就绪, 降级, 已放出等价, hud-4 一致 | 星图"哪一套在画 + HUD 是否已放出"的唯一直相：`ChartPresentationPolicy.resolve` 同时产出 `immersiveVisible` / `tabletopVisible` / `degraded`，`deployed` 恒等于"有且只有一套在画"；装配了沉浸但实体层没建起来 ⇒ 不算放出 + 要求降级（审查 R11） |
| `app/src/test/java/com/spacetraveler/starmap/ChartPresentationPolicyTest.kt` | 互斥, 已放出等价, 降级不假放出, 收起, 8 组合 | 锁住星图呈现的全部组合：两套不可同时可见、`deployed` 与"有一套在画"等价、沉浸实体层未就绪时不算放出且给出桌面沙盘兜底 |
| `app/src/test/java/com/spacetraveler/starmap/ChartPresentationWiringTest.kt` | 结构锁, 初始集合, 默认 false, 走 policy, 禁止手写清单 | 扫源码锁接线：`hudDeployedItems` 从 `HudInitialDeployment.cabin()` 派生、两套宿主可见字段默认 false、星图显隐只走 `ChartPresentationPolicy` |
| `app/src/main/java/com/spacetraveler/starmap/ChartVector.kt` | 双精度, Mpc, 超星系坐标, 点积, 叉积, 零向量 | 星图的 `Double` 三维向量：为什么不能用 Float（10^15 动态范围）、轴序 `X=SGX, Y=SGZ, Z=-SGY` |
| `app/src/main/java/com/spacetraveler/starmap/ChartCamera.kt` | 相机基, 朝向, 半视场, 仰角, 右向量, 眼睛距离 | 星图相机：眼睛在焦点后方 1.65 倍视半径、垂直半视场 32°，`forward/right/up` 三个单位向量 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapView.kt` | 焦点, 视半径, 缩放一格, 平移, 绕焦点转, 复位, 放大倍数 | **唯一**的星图视角状态：瞄准圈钉在中心，圈里是什么只由 `(focus, viewRadius)` 决定；含开局姿势与距离文字 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapScale.kt` | 沙盘坐标变换, 模型边界, 可观测宇宙边界, CMB 不透明, 取景半径, 缩放下限, 最近恒星, 层级分档 | 尺度阶梯与沙盘变换。收到星系尺度时焦点落到最近的恒星，再放大停在该系取景半径 |
| `app/src/main/java/com/spacetraveler/starmap/ChartCatalog.kt` | 星系群表, 超星系坐标, 近邻连线, PGC, 距离模数, 视向速度不是距离 | Cosmicflows-4 星系群表：TSV 解析（Dist 优先、DMav 兜底）、超星系经纬度换算、11 Mpc 近邻连线 |
| `app/src/main/java/com/spacetraveler/starmap/ChartStarField.kt` | 星系光点, 指数盘, 对数旋臂, 核球, 年轻星, 年老盘, 红超巨星 | 星系尺度的 6500 个光点（一个光点 = 一个行星系）；位置仍是解析模型，颜色对齐子项目星族色板 |
| `app/src/main/java/com/spacetraveler/starmap/ChartPlanetarySystem.kt` | 行星系, 轨道, 双星, 三星, AU, 缩略半径, 最外层半径 | 锁定到行星系时按 (PGC, 序号) 确定性展开恒星与行星：单/双/三星、4–6 颗行星、三星不画环 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapLock.kt` | 锁定读取, 瞄准圈, 捕获半径, 星系团区域, 行星系序号, 系内偏移, 空域 | 纯函数锁定：由「焦点 + 视半径」读出圈里咬住的是哪个群 / 哪个行星系，捕获半径随放大倍数增长 |
| `app/src/main/java/com/spacetraveler/starmap/ChartDirection.kt` | 银道, 赤道, 银心, 北银极, 三层旋转, 天球方向, 等距圆柱取样 | 星图坐标 → 超星系 → 银道 → 赤道 J2000 → Stage 的固定旋转；常数与 IAU 定义逐条写明 |
| `app/src/main/java/com/spacetraveler/starmap/ChartLegs.kt` | 航段, 主星系, 船位差, 日心原点, 返航, 虚空, 系内恒星 | 按船位对星表目标做一次双精度相减，提供天球方向与距离，并按目录和位置复用投影。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapTargets.kt` | 目标 id, PGC 路径, PGC 反查, pgcOf, parentId 链条, 位置反查, 可跃迁上限, 母星系原点, 成员数带上, Ngal, memberCount | 星图目标 → `WarpTarget` 的唯一映射：三层 id、`distanceLightYears` 换算、id 反查位置（飞船标记靠它）与反查 PGC（锁定时按需补表靠它）、群的 `Ngal` 带到 `memberCount`（停靠构图靠它）、星表外目标返回 null |
| `app/src/main/java/com/spacetraveler/starmap/StarMapTableShell.kt` | 星图桌抓握壳, 桌面圆盘 + 立柱, 圆柱, 不用胶囊, 桌面上方空气, 外扩1cm, 纯函数 | 星图白桌的**凸体近似壳**（纯函数）：桌面圆盘与立柱各一段圆柱 —— 用胶囊会把"桌面上方 34 cm 的空气"算成抓得到。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapTableShellTest.kt` | 星图桌壳锁, 桌面边缘可抓, 桌面上方不命中, 立柱, 桌底, 外扩1cm | `StarMapTableShell` 的回归锁：桌面边缘 / 立柱 / 桌底都可抓，桌面上方 30 cm 与桌外空气不命中。 |
| `app/src/main/java/com/spacetraveler/starmap/ChartUniverse.kt` | 星表锚点, 分层抽样, 每群十个目标, 距离排序, 目标表预算, 虚拟天体 | 以**星表**为唯一锚点的目标表（2026-11-21 从 `universe` 迁入）：38 053 群按距离分层抽样 800 群，每群展开 1 星系 + 8 行星系 |
| `app/src/main/java/com/spacetraveler/starmap/ChartTracerVolume.kt` | 示踪样本, 类星体点云, 统计延续, 密度格子, 大端, 坐标就是 Mpc, 遮挡带 | Quaia 类星体 + 统计延续密度（25 MB 大端二进制）：**坐标是 Mpc 不许再乘半宽**、>7 Gpc 那段是统计场不是实测、可按需丢掉 16 MB 密度场 |

### 沉浸星图 `starmap/immersive`（2026-12-03 起）

| 文件 | 关键词探针 | 一句话 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveHudDrag.kt` | HUD 拖动, 注视落点, 捏合位移 | 按下时锁定星图控件，随后按手部位移拖动 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveMenuLayout.kt` | 沉浸星图 · 选中圈 · 菜单按钮 · 射线命中 | 让选中圈菜单绘制、实体和视线命中共用同一布局。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveAnchor.kt` | 沉浸星图 · 根实体 · 逆变换 · 局部坐标 | 将眼位、射线和双手变换到星图立方体的局部坐标。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveChartMode.kt` | 承载方式, 沉浸式, 桌面沙盘, 兜底, 模式持久化 | 两套 3D 星图的选择：新的沉浸式立方体星图，或旧的桌面沙盘星图（兜底）。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveChartParams.kt` | 立方体边长, 展开边界半径, 挤压进程, 派生半径, 约束校验, 可调区间 | 沉浸星图的三条几何参数与派生值：立方体默认边长 1.5 m、边界 21 cm、挤压 10 cm；`sanitize` 强制 `边长 > 1 m > 边界 > 挤压 > 5 cm`。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveTier.kt` | 微波背景, 可见宇宙, 星系团, 星系, 行星系, 天体, 内部层, 可点选层 | 层级阶梯与层间关系：哪一层有内部、内容层与可点选层怎么推。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveStructure.kt` | 结构 id, 层级, 中心半径, 光谱开尔文, 可展开, 坐标读数 | 沉浸星图里一个可点选的天文结构（纯领域，不含 SDK 与星表类型）。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGeometry.kt` | 立方体夹取, 六面裁剪, 头显进出, 9 cm, 遮罩渐变, 球面经纬度, 边界圈朝向, 贴面 HUD, 5cm 外移 | 计算立方体内的球心、裁剪与眼位余量，提供外景不透明度、边界圈朝向和 HUD 位姿。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveChartSession.kt` | 三相位, 选中, 展开, 坍缩, 姿态栈, 挤压坍缩, 回弹, 对齐, 重置, 导航禁用 | 沉浸星图状态机：壳 / 选中 / 展开三相位、姿态栈、挤压坍缩与回弹、对齐 / 重置、导航中拒绝操作。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersivePinchGrid.kt` | 星系, 虚空掐捏, 0.5 cm, 5 mm, 格心, 平移边界, 逻辑星表 | 在星系及更大尺度匹配掐捏单元与目标，控制格心亮点时序，排除展开的行星系。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveCellCut.kt` | 格内截断, 六面裁剪, 纹理坐标, UV, 星图挖空 | 按格子六面裁剪星点、星系和雾片，保留格外多边形的纹理坐标。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGesture.kt` | 单手平移, 双手倍率, 中点, 间距比, 挤压进程, 死区, 每帧上限 | 手柄手势 → 平移 / 缩放纯函数：只输出平移与倍率（绝不产生旋转），挤压只累计负向间距。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveFog.kt` | 光谱混色, 黑体色, 紫色基色, 内浓外淡, 每层浓度 | 每一层体积雾的配色：按容器结构光谱混色，可见宇宙固定紫，浓度按层递减。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveWaypoint.kt` | 航点草稿, 黄色, 确认变绿, 吸附 3cm, 高层只能贴表面, 飞船经纬度 | 航点草稿 / 已确认航点 / 飞船贴天体经纬度；草稿生命周期与表面吸附规则。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveHud.kt` | 两页标签, 星图设置, 航线编辑, 选中菜单, 删除规则, 左下角信息 | 立方体外 HUD 与选中菜单的纯模型：两页标签、四个动作、按钮可用性、选中站信息。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveRoute.kt` | 站点四态, 游标, 跃迁红段, 清除, 删除, 重连, 弓形排版 | 「航线编辑」页的数据模型 + 蛇形排版：已飞 / 当前 / 下一站 / 待前往、跃迁目标红段、删除与重连。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveChartScene.kt` | 场景装配, 壳, 选中圈, 光点, 雾, 菜单, HUD, 航线, 飞船标志, 裁剪边长, 交互门 | 渲染前场景装配：把会话状态 / 结构表 / 玩家位姿 / 航线翻译成"这一帧画什么"（壳、圈、光点、雾、菜单、HUD、航线、飞船标志）。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveField.kt` | 弥散星场, 雾片, 装饰星, 近眼渐隐, 六面裁剪, 重投影 | 按结构固定采样雾与微光，计算面片可见半径和重投影条件。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveFocus.kt` | 预览光圈, 视锥裁剪, 双眼余量, 父层遮挡, 切平面 | 计算光圈的前移量与视锥余量，隐藏穿过预览的父层星点和轨道，过滤头部微动。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveDisk.kt` | 倾斜盘, 基向量, 旋臂, 星云结, 相位, 银心, 尘带, 512 | 按星系种子确定盘面与旋臂相位，生成对齐行星系和星云结的发光盘纹理。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveSurface.kt` | 星图球面, 全球图, 海陆, 浓云, 条带, 经线接缝, 预烘明暗, 体固采样, 航点身份 | 按航点经度采样全球图，或按天体类型生成带明暗的球面贴图。飞行天体使用与高清烘焙相同的球面取色器。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveSystem.kt` | 天体身份, 种子, 轨道平面, 径向刻度, 双星, 直接捏球, 空处不吸附 | 统一行星系预览和展开视图的小球与轨道，按缩放后的可见球体判定三维掐捏。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGlow.kt` | 星点亮核, 星芒, 光晕, 旋臂, 纹理 | 生成星点与旋涡星系贴图，独立计算星点的显示尺寸。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveMeshGeometry.kt` | 三角网格, 立方体棱, 方形截面, 边界圈, 公告板片, 虚线, 光点球, 正反绕序, 段数夹取 | 沉浸星图的纯三角网格几何（顶点 + 索引，米）：立方体 12 条棱、正对玩家的细圆环、公告板片、平面虚线、低模球；零 SDK 依赖，供适配层包成 `MeshModel`。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveChartMesh.kt` | 网格装配, 立方体角标, 星点云, 星云, 公告板, 贴片, 航线 | 把星图场景和纯几何转换为平台网格，按眼位旋转和裁剪面片。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveBackdrop.kt` | 六面磨砂, 离屏相机, 外景采样, 深色遮罩 | 轮流采集星图六面外的虚拟场景作为模糊背景，相机不可用时保留遮罩。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveMapTexture.kt` | 球面纹理, 星系盘, 异步烘焙, 目标切换, 缓存, 过期回收 | 为每类纹理保留最近绑定的一张图与一个在途任务，换选或释放后丢弃过期结果。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarCores.kt` | 实心亮核, 八面体, 深度, 双眼视差 | 用六顶点八面体绘制星图亮核，将外围光辉留给加法层。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveSystemMesh.kt` | 轨道管, 三棱截面, 小球, 写深度, 侧视线宽 | 将行星系小球和轨道合为一个写深度的网格，侧视时轨道仍有宽度。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveCloudLayer.kt` | 批量绘制, 网格复用, 透明度, 上传计数 | 管理单个星场批次的实体和材质，按内容或视角变化更新网格。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveChartTextures.kt` | 光点贴图, 雾团贴图, 菜单光栅, HUD 光栅, 微波背景贴图, 全球图解码, 贴图释放 | 管理星图精灵与微波背景，绘制菜单和 HUD，在后台解码选中天体的全球图。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/DiagramProjection.kt` | 沉浸式星图, 轨道示意, 投影, 点选 | 将行星系示意布局投影到星图空间，供图标、轨道与点选共用。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapHost.kt` | 组合根, chart 指令, 立方体摆位, 整块显隐, 每帧装配, 结构刷新, 强制 HUD, 锚点内容空间, 选中圈菜单, 视线截获, 掐捏选取, 眼位已换算, 不二次换算 | 沉浸式立方体星图的组合根：读参数 → 刷新结构表 → 每帧装配场景 → 写实体；执行 `chart ...` 调试指令（含 `place` 摆位）。锚点与眼位都由组合根按**内容空间**给入，这里不再换算。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ChartSearchIme.kt` | 星图搜索, 系统输入法, 拼音, 候选, 选区, 退格 | 在当前 Activity 临时挂载原生编辑器，为沉浸星图的搜索框接入系统输入法 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt` | 实体层, 建件签名, 变换更新, 立方体棱, 微波背景壳, 选中球, 边界圈, 菜单片, HUD 片, 加法混合, 面板闪烁, 光点云, 体积雾, 航线 | 实体层：把一帧 `ImmersiveChartScene` 变成实体；按签名变化才重建网格 / 贴图，每帧只写 `TransformComponent`。HUD 走加法混合实现透明背景，`chart hud blink` 逐帧翻转供取证。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveChartCommand.kt` | 纯解析, chart status, select, expand, collapse, pan, squeeze, params, place, hud 页, 面板闪烁, 航点, 航线 | `chart` 调试指令的纯解析（不碰平台、不碰场景）：状态 / 列表 / 选中 / 相位动作 / 平移 / 缩放 / 挤压 / 参数 / 摆位 / HUD 页与面板开关 / 航点 / 航线。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveStructureSource.kt` | 星表翻译, 星系群, 行星系, 天体, id 形态, id 反查, 排序, 程序化回退 | 把星表 / 程序化宇宙翻译成沉浸星图的结构表（纯领域，零 SDK）：星系群 → 行星系 → 天体三层 id 与坐标。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveHudLayout.kt` | HUD 版式, 标签页矩形, 按钮矩形, 命中区域, UV 归一化, 两页 | 立方体外 HUD 的版式常量与**命中区域表**（纯领域）：把归一化 UV 映射成标签页 / 按钮矩形，射线落点与高光都用这一份，避免"画的位置"和"点的位置"两套。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveHudPointer.kt` | 手柄指向, 射线平面求交, 光标, 悬停高光, 命中目标, 未命中 | 手柄指向 HUD 的纯判定：`ImmersivePickRay` 与面板平面求交 → UV → `regionOf` 命中目标；真机 / 模拟器注入 / 单测共用同一条路径（不读平台手柄位姿）。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGrabRouter.kt` | 握持, 抓取目标, 射线与球, 射线与立方体 | 判断每只手能否开始抓握，以及是否保留选中。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGestureTracker.kt` | 抓握, 单双手切换, 死区累积, 输入源, 松手 | 锁定抓取目标，分别积累平移及手距变化，切换手或输入源时重设基准。 |

## `skin` · 真实天体皮肤数据（2026-11-20 起）

> 唯一的「真实数据」来源：太空圆面、球面代理、未来的 T2/T3 都从这里取色。**禁 SDK**。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/skin/EarthSkin.kt` | 真实地球, 反照率, 高程, 等距圆柱, 经纬度, 双线性, mip, 足迹选级, 花斑, sRGB转线性, 线性反照率, 查表, 海面高光, OceanGlint, 海洋行星, Blinn-Phong, 零分配标量采样, 地形途径供数, 底色供数, withUv | 真实地球皮肤：等距圆柱反照率（sRGB）+ 高程（米）按方向双线性采样，按采样足迹选 mip；`OceanGlint` 给洋面镜面斑；**标量重载 `elevationMetersAt(x,y,z)` 与 `uvOf` 共用 `withUv`，供地形途径热循环零分配采样** |
| `app/src/main/java/com/spacetraveler/skin/EarthDiscBake.kt` | 圆面烘焙, 正交投影, 可见半球, 临边昏暗, 大气蓝边, 圆面中心非洲, 固定足迹, 80km, sRGB编码 | 窗外圆面（T0）的地球反照率**纯函数**：圆面归一化坐标 → 线性色；圆外（归一化半径 ≥ 1）返大气色 |
| `app/src/main/java/com/spacetraveler/skin/EarthIdentity.kt` | 哪颗是地球, 判断地球, 名字判据, 唯一真值, 显示名, 不许各写一遍 | 「哪一颗天体是真实地球」的唯一判据（显示名 `地球`），三处调用点共用 |

## `surface` · 天体表面（S0 起）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/surface/PlanetTextureSampler.kt` | 实时图集, 高清烘焙, 气体风暴, 卷云, 巨涡, 星图, 反照率, 轨道海岸 | 星图、气体代理、实时与高清图共用体固方向取色，按分辨率限制细节频率。 |
| `app/src/main/java/com/spacetraveler/surface/RockyAlbedo.kt` | 岩层, 裂谷, 冰缝, 热窗, 体固坐标, 海岸方格, 大洋, 岛链, 低频海盆, 脊线 | 供代理、星图、CPU 近景与离线贴图取色。轨道海岸限制脊线频率并在球面扰动，贴地按原高度划水线。 |
| `app/src/main/java/com/spacetraveler/surface/AppearanceCap.kt` | 全球图, 球冠覆盖, 回滞, 高度, 体积, 身份校验, 缓存匹配 | 计算球冠覆盖范围，核对高清包的物理半径、完整路径、外观类型和种子。 |
| `app/src/main/java/com/spacetraveler/surface/SmoothLanding.kt` | 平滑降落, 世界生成开关, 物理半角, 圆盘投影 | 控制地表生成并按物理半角调整圆盘摆放 |
| `app/src/test/java/com/spacetraveler/surface/SmoothLandingTest.kt` | 平滑降落, 圆盘半角, 平坦地形, 极限角 | 检查圆盘摆放、角度上限和零起伏地形 |
| `app/src/test/java/com/spacetraveler/surface/GlobalSphereProxyTest.kt` | 球面绕序, 经度接缝, 日照方向 | 检查代理球外向面、纹理接缝及天体与天球坐标分工 |
| `app/src/test/java/com/spacetraveler/surface/adapter/PlanetShaderModeTest.kt` | 材质降级, 真机默认, 模拟器限制 | 验证真机完整材质须显式开启且模拟器禁用完整材质 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceBandBodyFrame.kt` | 跨带体固系, 只看档, 不看天体身份, 不看真实皮肤, T0 圆面, T1 球面代理, T2/T3 本来就是体固系, 换算一次 | 哪一档的画面向量要换算到天体固定系（T0/T1 返映射，T2/T3/T4 返 null 表示「已经是体固系，别换算两次」）；判定只看 `SurfaceBand`，与天体身份 / 是否真实皮肤无关（BUG-0171） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceBandBodyFrameConsistencyTest.kt` | 跨带点积, 0.9999, 同一经纬度四条路径, 程序化天体也要换算, 极区东向一套答案, 76.5 度 | 跨带一致性的回归锁：同一 `(天体, 纬度, 经度)` 在 T0 圆面 / T1 球面代理 / T2 曲壳 / T3 地形求出的方向点积 ≥ 0.9999；`bodyFrameFor` 只在 T0/T1 返映射；极区 `SurfaceGeo` 与相位基的东向必须同向 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceSkyDistanceTest.kt` | 回归锁, 贴地实测覆盖半径, 2922 米, 未报视距退回下限, 单调变远, 40 公里封顶, 不变式失效, 上限除以倍数, BUG-0217 | 锁住 `SurfaceSkyDistance`：`1.5 × 1948 m = 2922 m > 1948 m`（穹顶必须在地形之外）、地形视距还没报出来时退回 10 m 而不是 0、视距变大半径单调变远、顶到 40 km 要报"不变式失效"、上限边界正好是 `40 km / 1.5` |
| `app/src/main/java/com/spacetraveler/surface/SurfaceBand.kt` | 分带, 五带, 张角选带, 回滞, 抖动, 落地高度, 不负责淡化, 换带, band, hysteresis | 五带定义、无回滞选带规则、带回滞的换带选择器（只决定"换不换带"）；T1→T2 交接是内容就绪门控，淡化交给 `CrossBandFade` |
| `app/src/main/java/com/spacetraveler/surface/SurfaceSkyDistance.kt` | 天空层半径, 穹顶推到地形之外, 1.5 倍地形视距, 40 公里上限, 退回 10 米, 不变式失效, 一圈硬边, BUG-0217 | 地表世界**穹顶类几何**（大气穹顶 / 云穹顶 / 云团壳 / 太阳盘）的半径唯一口径：`clamp(1.5 × 地形视距, 10 m, 40 km)` 与越界判定。加法 / 透明天空层必须比地形远，否则它会通过深度测试压在地面上（BUG-0217 的圆环硬边） |
| `app/src/main/java/com/spacetraveler/surface/CrossBandFade.kt` | 跨带淡化, 交叉淡化, 透明度斜坡, 时间斜坡, 0.45 秒, 淡入淡出, 突变, 时钟跳变, 步长上限, crossfade, ramp | 纯状态机：把"换带"从同一帧的硬切摊成 0.45 s 的 alpha 斜坡（单帧步长上限 0.15 s、NaN/倒流夹住）；角度不参与，滞回管换不换、斜坡管换多快 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceHandoverLatch.kt` | t1t2, 接管阈值, 进带锁阈, 阈值漂移, 走动, 回滞, 退出清锁, handover, latch | T1→T2 接管判定的有状态闸：进带那一帧锁定阈值，带内只认锁定值，退出后重新取样（防走动导致的反复硬切） |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/TerrainMeshBudgetProbe.kt` | 地形预算, 顶点预算, replace 耗时, create 耗时, 环网格, 槽位, 预建, s0 探针 | 地形网格的资源预算探针：`create` / `replace` 随顶点数的耗时与 8 环连建 |
| `app/src/main/java/com/spacetraveler/surface/MillimeterTier.kt` | 毫米档, 深度契约, 30 m, 0_5 mm, 量子阶梯, log-log 插值, 反解, 薄壳让位, 掠射 12 倍, 拒绝而不是夹住, 可见特征, 常驻判据 | 毫米档的算术：实测阶梯（10/30/50/100 m … 40 km）、`quantumM` 与反解、薄壳沿视线 / 沿法线让位（超 50 mm 返 null）、`isInTier` 常驻判据、`visibleFeatureM`（纯逻辑） |
| `app/src/main/java/com/spacetraveler/surface/LandformTerrainRelief.kt` | 地貌装饰器, 基础途径加地貌, 米里相加, 不装饰真实高程, 真实 DEM 不叠坑, 只改几何不改反照率, 地貌配方上抛, 气候档决定地貌, 无大气, 干旱, 温带, 浓云, 小天体压小, landformReliefOf, landformRecipes | 把地貌场接到既有 `TerrainRelief` 上（装饰器，不是第五条途径）：`基础 + 地貌`在**米**里相加、比例按基础途径的振幅换算；真实高程途径不装饰（观测事实不许叠"按种子生成的坑"）；并把地貌配方列表上抛给 GPU 端口（供 `landformPortsOf` 装槽） |
| `app/src/main/java/com/spacetraveler/surface/EarthSkinSurfacePainter.kt` | 真实皮肤顶点色, 撒哈拉偏暖, 太平洋偏蓝, 浅海压暗, 海面高光, 类地判据, 只有地球, EarthSkinSuitability | T1 球面代理按真实反照率逐顶点上色（光照仍走 SurfaceColorizer）；EarthSkinSuitability 决定哪颗天体可以用真实皮肤 |
| `app/src/main/java/com/spacetraveler/surface/adapter/AppearanceAssets.kt` | 高清图, v1 包, v2 包, 目录校验, 分辨率, 种子, 后台加载, 星环 | 后台校验并加载内置影像、原用户包与按完整外观种子绑定的高清程序纹理。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/PlanetShaderMode.kt` | 行星材质, 代理球, 模拟器, 质量覆盖 | 按模拟器状态和显式配置选择代理、精简或完整材质 |
| `app/src/main/java/com/spacetraveler/surface/adapter/EarthSkinLoader.kt` | 皮肤加载, PNG解码, assets/earth, mip构建, 关掉不读资产, A/B开关, 内存8MB | 从 APK assets 读 albedo/height 并构造成 EarthSkin；DEBUG_EARTH_REAL_SKIN 关掉时根本不调用 |
| `app/src/main/java/com/spacetraveler/surface/adapter/DeferredSurfaceTexture.kt` | 地球贴图, 串行注册, 逐帧接收, 失效重建, BUG-0399 | 后台依次解码、翻行与创建地球纹理，空间线程每帧最多接收一个新句柄。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/EarthDemTexture.kt` | DEM 贴图, height_2048, 解码一次, 进程内缓存, DemElevationImage_file, DemMapPreview_file, 灰阶斜坡标定, 上传前翻行 | 把 `assets/earth/height_2048.png` 解码成一张可塞进材质采样器的 `TextureResource`（只解一次、进程内缓存），供「物理 uv 高程通道」与「object 空间全图预览」两个端口共用；上传前经 `flipRowsForBottomUpSampler` 翻行；`DEBUG_DEM_RAMP` 打开时改生成 256 列灰阶斜坡，用来标定「源图灰度 → 着色器值」的传递函数 |
| `app/src/main/java/com/spacetraveler/surface/adapter/EarthAlbedoTexture.kt` | 真实反照率贴图, albedo_4096, 解码一次, 进程内缓存, AlbedoImage_file, 采样 2 倍, 上传前翻行, 与高程分开绑 | 把 `assets/earth/albedo_4096.png` 按 `inSampleSize = 2` 解码成一张能写进材质 `AlbedoImage_file` 端口的 `TextureResource`（只解一次、进程内缓存，失败返回 `null` 让材质用占位图）；上传前翻行，否则纬度镜像会采到对跖点 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SurfaceTextureOrientation.kt` | 行序镜像, 上下翻一次, v 等于 0 在末行, 底行起算, 北在上的等距柱状图, 上传前对齐 | 把北在上的等距柱状位图**上下翻一次**再交给 `TextureResource.create`：平台 image 采样按 OpenGL 惯例把 `v = 0` 落在位图**末行**，与本项目 `DemV = 0.5 − lat/π` 相反；翻行是最小的对齐手段，不需要 Editor + `spatialbundle` 回合（BUG-0154 §10.9） |
| `app/src/main/java/com/spacetraveler/surface/GlobalSphereProxy.kt` | 球面代理 · 经度接缝 · 等距圆柱投影 | 着色器不可用时构建使用全局反照率贴图的球面网格。 |
| `app/src/main/java/com/spacetraveler/surface/GroundStandability.kt` | 可站立性, 坡度门槛, 岩石坡 38 度, 净空高度, 水面不站, 冰面放宽, 只回答能不能落 | 一片地表的**可站立性**（纯函数）：坡度按物质放宽（岩石 38° / 冰 45° / 非岩质更严）、水面与过陡坡不站；只回答"脚下能不能站 / 能不能落点"，不算落点坐标 |
| `app/src/main/java/com/spacetraveler/surface/adapter/StageGroundSampler.kt` | Stage 地表实现, 水平坐标查地面, 环形索引, 命中块以外返空, 不持有地形真值 | `locomotion.GroundSampler` 的地表实现：把 Stage 水平坐标交给 `SurfaceWorldRig` 的环形块索引查高度；块还没上屏时返回空，让上层按"不可站"降级 |
| `app/src/main/java/com/spacetraveler/surface/VehicleSummonPlacement.kt` | 行星飞行器, 召唤落点, 正前方 6 米, 车头对着玩家, 抬头看天退化, 纯函数, spawn spot | 行星飞行器召唤 / 收起的**落点纯函数**：按头部前向水平分量取正前方 `6.0 m`，机头 `atan2(fx, fz)` 对着玩家；前向退化（抬头 / 低头）退回 `−Z` 与 yaw 0 |
| `app/src/main/java/com/spacetraveler/surface/adapter/HoverVehicleRig.kt` | 行星飞行器, hover_lowalt_v1, 加载中, 放出, 收起, 出生收起, 贴地摆放, 网格实体 | 行星飞行器的资产装配层：异步加载 `vehicle/hover_lowalt_v1.glb`，加载完按召唤落点贴地摆放；放出 / 收起只改可见性，不重建资产 |
## `tablet` · 平板终端

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/tablet/RouteBook.kt` | 航线存档, 剩余站点, 星图追加 | 保存未完成计划并解析航点目标 |
| `app/src/main/java/com/spacetraveler/tablet/HudHandPlacement.kt` | HUD-4, 默认手, 驾驶组件, 星图, 掌心, 腕部偏航, 再次掐捏 | 共用跟手外框位姿，在默认手有效预览中松开后再次掐捏时确认放置。 |
| `app/src/main/java/com/spacetraveler/tablet/ApproachDemoClock.kt` | 模拟器 · 接近演示 · 墙钟 · 倍速 | 用实际经过的时间和播放倍速推进模拟器接近演示。 |
| `app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt` | 头姿, 位置, 朝向, 采样, 延迟 | 头姿采样源（位置 + 前向），供平板摆放用 |
| `app/src/main/java/com/spacetraveler/tablet/CabinGestureStats.kt` | 手势计数, 响应率, 有效率, 注入认领丢弃, 本帧超龄, 最长捏合, 剑指压制, CABIN-GESTURE | 舱内**手势 → 点击 → 认领**的全链路计数表（纯计数，无 SDK）：手帧 / 系统捏合 vs 判出捏合 / 手势进入次数 / 两个率 / 丢弃分桶，每 5 s 一行 `CABIN-GESTURE:`，`avatar gesture status` 同源 |
| `app/src/main/java/com/spacetraveler/tablet/ContentSpaceInput.kt` | 追踪入点, 内容空间, 射线换算, 眼追样本, 方向, 域标记, 单一口径, 可空接收者, 房间扫描换算, toContentRoomScan, asPointMapper, 点换算句柄, 批量几何 | 舱内 / 地表 Stage 的追踪入点 → 内容空间的便捷换算（方向 / 手柄射线 / 眼追样本 / 整份房间扫描 / 点换算句柄）；接收者可空，锚点未建时原样返回；0 字段、0 可变状态 |
| `app/src/main/java/com/spacetraveler/tablet/PointerProbe.kt` | 拖拽没反应, 指针事件, 起拖门槛, touchSlop, 只读探针 | 只读指针探针：分辨「事件没进 Compose / 没越过起拖门槛 / 轴值算错」三层 |
| `app/src/main/java/com/spacetraveler/tablet/CabinMediaReturn.kt` | 回舱, 沉浸播放, 窗面网格, 舷窗资源 | 每个宿主独立记录媒体回舱状态，离场时取出可交接的舷窗网格。 |
| `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` | 组合根, 帧循环, 装配, 抖动接线, 天图失败改黑底, dropProceduralSkyToBlack, sky fail, 星尘驱动, 钻取, 抵达展示, 空中退出清空, 预加载天体, 开局恒星, 触地悬停, T2 接管, HUD 组合根, 指向光标, hud ray, 导航球装配, 窗外侧注入, nav portal, 视线侧, 背面玻璃, 船头, 世界速度, 注视方向平滑, gazeSmoother, 注视分区灌入, 外周标记, render gaze, 逐窗重烘读数, 眼位可信采样, activityPoseSample, 兜底眼位, 头姿缺失, 锁定按需补表, registerChartGroupForLock, 自动朝向接管日志, AUTO-FACE 接管交回, logWarpState, 虚拟天体开关回执, setVirtualBodiesLine, 停靠构图接线, structureDock, 成员数优先取星表, dockedMemberCountOf, memberCount, 地形途径, terrainReliefFor, 途径缓存键, 途径日志, 地形采样, 地形颜色, 反照率探针, 底色探针, relief 指令, 切后重摆, LandRequest, 落点天顶, 途径缓存键, T3 太阳换系, bodyFrame, sun phase 天顶反算, 锚向赤纬经度日志, 舷窗存档, 先恢复再装默认窗, 变更后 1 s 节流落盘, porthole list, porthole move, porthole attach, porthole delete, porthole save, porthole stack, 叠加回执, porthole clear, 星图快照缓存键带语言, 专名显示名, 准星短名先压缩再译, 场景重建收尾, 旧场景销毁, 旧空间释放, 监听不增长, porthole list 监听数, 舱内门, 借用舷窗共享世界, 舱内门读数, 舱内门 walk, 舱内门 move, 穿门出舱, 无墙态自愈, tickRoomScanSelfHeal, 没有可承载的墙, 伴星距离, 窗面读数, 目标几何 | 舷窗编辑系统的组合根：装配全部模块并驱动帧循环；近域岩质行星的触地判定与 5 m 悬停、T2 接管阈值、HUD 实体（面板 / 球 / 图标 / 光标）与指向链路、导航球的房间侧 + 窗外侧双渲染、舷窗按眼位分侧（房间侧星空 / 背面玻璃）也在这里接线；**判档前先平滑注视方向、判档前一帧灌注视分区设置**，两张标记表分别喂 `PortholeSpace` 与 `StarDustRig`；判档的眼位 / 前向来自**一次**采样并带可信标记，不可信时不喂平滑器（BUG-0054）；`virtual on|off` 走平板设置的同一条写路径并回报"下一段锁定 / 跃迁才生效"；**跃迁演出的模型摆位方向统一走 `WarpModelPlacement`**（逼近 / 停靠乘天球姿态 `R`、疾驰离别取机头反向，BUG-0113）；**重建场景按「旧场景 destroy → 旧 space dispose → 旧面板 detach」收尾**，`dispose()` 同样收尾（缺口 #34）；**`tickRoomScanSelfHeal` 由帧循环驱动**（BUG-0313：`NO_WALL` 时自动重扫，避免玩家在不存在的 UI 里找恢复入口）。窗面及诊断查询共用目标几何入口。 |
| `app/src/main/java/com/spacetraveler/tablet/InstallRetryGate.kt` | 装配重试闸, 冷却, 帧循环限频, 刷屏, 退避, 房间更新复位, 装配失败 | 帧循环里"装配失败下一帧再试"的**节流闸**（`BUG-0312`）：失败后进入固定冷却，冷却中 `canRetry()` 返回 false，房间网格更新或场景重建时 `reset()` 立刻放行。把望远镜 / 驾驶组件的重试从约 90 行/秒压到每 3 s 一行；时钟可注入，纯 JVM 可测 |
| `app/src/main/java/com/spacetraveler/tablet/EgressPadHost.kt` | 传送出口 GLB 加载器, loadSuspend, 主线程协程, 一次停靠只试一次, isCurrent 判旧根, resetForNextLanding 起飞重置, 占位层降级, HostBudget 搬出 | 舱内地面传送出口的 **GLB 异步加载器**：`ensureModel` 每帧调用但只真正加载一次（`attempted` 闩），完成后用 `isCurrent` 判"这还是当前那台吗"，挂上后藏掉占位层；起飞 `resetForNextLanding()`、宿主销毁 `release()`。搬出组合根是为了守住 `HostBudgetTest`（3 个可变字段 → 1 个 `val`） |
| `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHostTuning.kt` | 文件级调参常量, 审查R1, 组合根瘦身, 常量表, internal可见, 节流间隔, 遗留口径, 重试冷却 | 组合根实体的**文件级调参常量**（105 个：101 个 `const val` + 4 个 `val`，2026-12-05 从 `PortholeEditorHost.kt` 末尾机械迁出，-820 行）：日志节流间隔、接近 / 降落 / 停靠的时间与比例阈值、装配失败冷却（`TELESCOPE_RETRY_NANOS` / `COCKPIT_RETRY_NANOS`）。终局是按机制分给 `hud` / `warp` / `surface`；本轮只搬位置，规模由 `HostBudgetRules` 锁住 |
| `app/src/main/java/com/spacetraveler/tablet/AdaptiveFrameHost.kt` | 组合根句柄, 上下文发布, 抵达帧必刷, 不消耗节拍额度, 超预算读数, perf degrade, 位置记忆, 读档后必刷 | 组合根与自适应调度器之间的**唯一句柄**：每帧发布一次上下文（浏览器是否占住视野 / 注视窗数 / 望远镜冻结 / 跃迁中）、回答星图这一帧该不该重投影（换层级是事件，必刷且不消耗节拍额度）、转发超预算读数与调试开关。只持有**一份**状态（上次星图位置），其余全部转发给进程级 `FrameScheduler` |
| `app/src/test/java/com/spacetraveler/tablet/FlightRouteTest.kt` | 航线首站, 换目标, 旧存档, 火星飞越, 末站清空 | 检查航段切换、存档兼容、目标投影和飞越后的瞄准预览。 |
| `app/src/test/java/com/spacetraveler/tablet/HudHandPlacementTest.kt` | 跟手放置 · 指定手 · 跟踪恢复 · 松手确认 | 验证放置时的手部选择、跟踪恢复、预览方向和确认条件。 |
| `app/src/test/java/com/spacetraveler/tablet/AdaptiveFrameHostTest.kt` | 首帧必刷, 换层级必刷, 换层级不问节拍, 没换听节拍, 无会话要刷, reset 后必刷, 上下文按参数发布, 注入假出口 | 组合根句柄的回归锁：抵达 / 读档那一帧必须重投影，且**不许消耗节拍额度**（否则刷完紧接着几帧被自己挡住，看起来像"抵达后星图卡了一下"）；节拍闸与上下文出口用假实现注入，数调用次数即可判 |
| `app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt` | 设置平板, 壳体 GLB, 面板挂载, 两倍缩放补偿, 异步加载, 盒体降级 | 玩家眼前的设置平板实体：程序化 GLB 机身（加载失败降级回盒体）、2 倍渲染补偿、把 Compose 面板挂成它的子实体并留 1 mm 悬浮 |
| `app/src/main/java/com/spacetraveler/tablet/TabletAttachmentProbe.kt` | 探针, 挂载, attachment, 面板 | 验证 Compose 内容能否挂到 Stage 实体上 |
| `app/src/main/java/com/spacetraveler/tablet/TabletDensity.kt` | density, dp, 像素, 修正, 虚胖 | 空间面板内的密度覆盖（1 dp = 1 面板像素 = 0.8 mm） |
| `app/src/main/java/com/spacetraveler/tablet/TabletPanelSurface.kt` | 平板屏幕面, 平台指针让位, 双光标, 射线求交, u v 归一化, 屏幕矩形 60.8x41.6 | 平板屏幕面的纯几何命中：给一条手柄射线，算出它落在平板屏幕上的归一化 `(u, v)`；命中即让 3D 指向光标隐藏，把指针交还平台 |
| `app/src/main/java/com/spacetraveler/tablet/TabletPlacement.kt` | 摆放, 位置, 朝向, 玩家附近, 纯数据 | 平板背板该摆在哪、朝哪 |
| `app/src/main/java/com/spacetraveler/tablet/TabletShell.kt` | 平板外壳, 导航, 路由, 装配, 界面语言, localizedContext, 注入 LocalContext, 切换不重启 | 平板界面装配层：主屏 ⇄ 各应用 |
| `app/src/main/java/com/spacetraveler/tablet/TabletShellState.kt` | 离开工坊清理虚拟窗, 路由, 状态机, 主页, 应用页, 返回 | 平板当前层级（主屏 / 某应用内）的状态机 |
| `app/src/main/java/com/spacetraveler/tablet/TabletTerminalLink.kt` | 跨容器, 请求通道, 打开平板, 刷新位置 | 「打开平板终端」的跨容器请求通道 |
| `app/src/main/java/com/spacetraveler/tablet/settings/SettingsAppScreen.kt` | 设置页, 齿轮, 画质切换, 双语, 语言组, 画质预设, 字号, 操作说明入口 | 系统设置页（齿轮图标） |
| `app/src/main/java/com/spacetraveler/tablet/navigation/NavigationAppScreen.kt` | 导航页, 本系天体列表, 点行锁定, 解除锁定, 指南针图标, 双语, 星图搜索区, 行名随语言 | 平板「导航」页：列本系天体、按 id 锁定 / 解锁；行模型在 `remember` 里带语言键重建 |
| `app/src/main/java/com/spacetraveler/tablet/navigation/RoutePanelText.kt` | 航线区行, 显示序号从一, 移除用草稿下标, 当前, 已跳过, 读数四形态, 有草稿不会自动起飞, 经纬度南北东西, 飞越不给落点, 行名随语言, 专名显示名 | 导航页航线区的**只读**内容：把草稿摊成行（序号 / 动作 / 落点 / 状态）、给出一句话执行读数；界面只负责画；行名过 `texts.displayName`，`bodyLabel` 仍是数据名 |
| `app/src/main/java/com/spacetraveler/tablet/ui/AppIconTile.kt` | 图标, 磁贴, 图案, 网格 | 应用图标磁贴与占位图案 |
| `app/src/main/java/com/spacetraveler/tablet/ui/HomeStatusBar.kt` | 状态条, 电量, wifi, 顶栏 | 主屏顶部状态条（位置身份 + 真实电量 / WiFi） |
| `app/src/main/java/com/spacetraveler/tablet/ui/TabletApps.kt` | 应用清单, 已安装, 应用 id, titleRes, 应用名双语 | 平板上已安装的应用清单 |
| `app/src/main/java/com/spacetraveler/tablet/ui/LocalReadoutTexts.kt` | 读数语言 CompositionLocal, LocalReadoutTexts, 切语言即时生效, 默认中文, 日志不变 | 平板里取当前 `ReadoutTexts` 的唯一入口（`LocalReadoutTexts`）：界面切语言时只换这一处，日志 / 调试回执仍走 `ReadoutTexts.Chinese` |
| `app/src/main/java/com/spacetraveler/tablet/ui/TabletHomeScreen.kt` | 主屏, 桌面, 图标网格, 壁纸 | 平板主屏（壁纸 + 状态条 + 图标网格） |
| `app/src/main/java/com/spacetraveler/tablet/flight/AxisSlider.kt` | 滑块, 外部值, 拖拽, 回中, 一维 | 通用一维滑块（支持外部值驱动） |
| `app/src/main/java/com/spacetraveler/tablet/flight/ControlGeometry.kt` | 像素, 归一化, 控件几何, 死区 | 像素 → 归一化值的换算（可单测） |
| `app/src/main/java/com/spacetraveler/tablet/flight/FlightAppScreen.kt` | 驾驶台, 三列布局, 档位梯, 推力杆, hud, 升档进度, 已抵达, 仅前进提示, 双语, 档位名资源 | 驾驶台界面：轮盘 / 滑块 / 档位梯 / 跃迁面板 / HUD |
| `app/src/main/java/com/spacetraveler/tablet/flight/StickPad.kt` | 轮盘, 摇杆, 指针, 回中动画 | 二维轮盘控件（拖拽 + 回中动画） |
| `app/src/main/java/com/spacetraveler/tablet/flight/ThrottleZoneRail.kt` | 色带, 分区, 越界, 降档, 推力杆 | 推力杆旁边的行程色带（哪一段是后退 / 行程 / 越界） |

## `telescope` · 舱内天文望远镜（2026-12-02 起）

> S1 纯领域：**禁止** `import com.pico.spatial.*`。光学、机械限位、可达判定、标记数量都是纯函数，
> 装配实体（`TelescopeMountRig` / `TelescopeScreenRig`）与像面载体留给 S3–S6。
> 握屏口径见 `docs/changes/2026-12-02-telescope-screen-grip-interaction.md`。

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeScreenGrab.kt` | 握屏, 球关节反解, 连杆长0.2904, 锥角20, 腕角30, clampToCone, 四元数旋转角, 不写位置, 退化保持上一帧, 位置优先, 松手不回位 | 控制屏握持反解（纯函数）：手部位姿 → 连杆 / 腕两个关节旋转；位置由资产拓扑保证，限位只在代码里 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeObservation.kt` | 放大倍率, 虚拟相机前移, 30度到0.01度, 视场档, 衍射极限, 艾里斑, 空放大, 视半角, 画面求值 | 光学链路纯函数：视场档、放大倍率、虚拟距离、艾里半径与三种求值分支 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeMountScale.kt` | 整机缩放, 眼高, 转轴高, 窗心高, 窗半径, 原子重算, 夹取0.79到1.02, 眼高缺失默认1.6 | 按玩家眼高给出整机缩放与联动的镜筒顶 / 转轴 / 窗心 / 孔径几何，整组共用一个 `s` |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeApertureGeometry.kt` | 外凸球冠, 舷窗几何, 弦半径, 矢高, 窗口半径上限0.6, 望远镜专用窗上限1.1, 半径翻倍, 指向半角, 最大指向角反解, 迭代求解 | 球冠舷窗几何：给定指向半角与观察距离解出窗半径 / 矢高 / 球心；编辑器图元上限 0.60 m 与望远镜专用窗上限 1.10 m 分开 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopePointing.kt` | 指向状态机, 死区0.5度, HOLD PUSH SETTLE, 单帧步长上限12度, 空放大冻结, 方位俯仰, 俯仰夹紧负50到70, 时间常数 | 望远镜指向的两级状态机：死区内保持、超限比例推进、静默后慢速对齐；空放大档冻结 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeReach.kt` | 可达层级, 只走下潜, 行星系终点, 星系团认星系, childrenOf, 不直连程序化宇宙, 失败原因 | 望远镜能往哪下潜的判定：只经 `childrenOf` / `isDockingTerminal`，行星系恒为终点 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeBlockedReason.kt` | 望远镜装不上, 放不下, 墙太窄, 舷窗占满, hud-4 页脚, 一面墙都没有, 挪开舷窗, 玩家可读原因 | 望远镜装配失败的**玩家可读原因**（纯函数）：房间只有一面 2.06 m 的墙且已被舷窗占位时，装配永远不成立；这个函数把「为什么点不动 + 下一步」压成一行给 hud-4 页脚。几何口径不放宽（不缩球冠、不悬空、不挤窗，用户 2026-12-08 选择） |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeSystemMarkers.kt` | 行星系标记, 六十四, 一度档点选, 角间距6.81像素, 盘直径61.4, 追加式扩容, 标记上限 | 星系内行星系标记的数量与可点选判定：64 个、1° 档平均间距 6.81 px |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeScreenGrabTest.kt` | 握屏反解锁, 连杆长不变, 1000组随机, 锥角20, 腕角30, 松手不回位, 没有position, 退化保持上一帧 | `TelescopeScreenGrab` 的几何与接口锁：随机 1000 组断言 0.2904 m、超限角恰为 20° / 30°、结果里没有 position |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeBlockedReasonTest.kt` | 装不上文案, 没有墙时先扫墙, 报最宽那面, 两位小数, 必须给下一步 | `telescopeBlockedReason` 的文案锁：永远有话说、报的是**最宽**那面墙（不是最近 / 最小）、必须带「挪舷窗 / 换房间」的下一步 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeGrabShells.kt` | 望远镜抓握壳, 镜筒胶囊, 支架屏OBB, 支架圆柱, 外扩1cm, REACH 0.065, 纯函数 | 望远镜三部分的**凸体近似壳**（纯函数）+ 统一可达阈值 `REACH_M`：镜筒沿光轴胶囊、支架屏有向长方体、支架圆柱；口径与座舱 / 平板同一套。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeGrabShellsTest.kt` | 望远镜壳锁, 胶囊端帽, 屏背面可抓, 支架圆柱, 空气不命中, 外扩1cm | `TelescopeGrabShells` 的回归锁：镜筒端帽 / 侧面、屏正面与背面、支架圆柱顶与侧都可抓，壳外空气不命中。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeObservationTest.kt` | 视场档锁, 30到0.01度, 倍率3000, 虚拟距离, 艾里斑像素, 衍射极限0.1度, 空放大只糊不转, 相机穿进天体 | 放大语义锁：0.1° / 0.01° 两条锚点（0.703″/px、Airy 1.03 / 10.35 px）与三种求值分支 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeMountScaleTest.kt` | 缩放锁, 眼高映射, 0.79到1.02, 原子联动, 转轴高, 窗心高, 孔径半径, 参考几何表C | 整机缩放锁：眼高缺失兜底、缩放区间、四样几何共用同一因子、随眼高单调 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeApertureGeometryTest.kt` | 球冠锁, 矢高, 弦半径, 半径上限0.6, 专用窗上限1.1, 半径翻倍, 指向半角46, 最大指向角, 恒等于hypot, 非法参数拒绝 | 球冠窗几何锁：表 B 逐行复现、`R = hypot(d, r)`、编辑器 0.60 m 与专用窗 1.10 m 两条上限、`θ_max` 反解 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopePointingTest.kt` | 状态机锁, 死区0.5, 十二度单帧上限, 单调收敛, 静默慢对齐, 俯仰夹紧, 空放大冻结, 掉帧十秒 | 指向状态机锁：死区零写入、单调收敛、单帧上限、静默对齐、空放大冻结、俯仰封顶 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeReachTest.kt` | 下潜判定锁, 星系有成员, 行星系终点, 星系团只认星系, 行星不是结构, 异常当没有成员 | 可达判定锁：只有星系 / 星系团能往下，行星系与星体恒为终点，`childrenOf` 抛错按空表处理 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeSystemMarkersTest.kt` | 标记锁, 64, 6.81像素, 128糊, 30度档2像素, 追加扩容, 上限非正空表 | 标记数量锁：64 上限、1° 档 6.81 px / 128 个 4.81 px、截断是前 N 项而非重新抽样 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeAim.kt` | 准星锥, 俯仰夹紧负50到70, 视场阶梯30到0.01, 倍率公式, 目镜接目距离0.35, 采样节流20Hz, 天球方向接口, 退化方向拒绝 | 瞄准与光轴的纯函数：Stage 方向 → 装配根 → 夹进指向锥 → 逻辑视向 θ；视场阶梯 / 倍率 / 采样节流 / 目镜接目半径都写在这一处 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeInstallPlacement.kt` | 安装结果, 装配根位姿, 球冠窗几何, 归一化安装, 装配距离, 指向半角46, 窗径翻倍, 无效面拒绝, clampWallAnchorX, 墙面锚点夹取, 小墙退墙心, 留边 | 一次安装的**结果对象与摆放规则**：装配根位姿 + 球冠窗几何 + 装配距离 `d`；指向半角 2026-12-02 起为 46°；墙面锚点横向位置由 `clampWallAnchorX`（纯函数）夹进墙宽、墙太窄退墙心 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeLock.kt` | 十字准星锁定, 准星锥F/2夹0.02到8, star体优先, bodyId配对不按索引, 上层结构单级锥不兜底, 同一份WarpTarget.id, 指定检索锥, 宽锥兜底, 点准星最近目标, coneHalfAngleDegrees, 非法锥退回视场锥 | 十字准星锁定（纯函数）：准星锥按视场收窄，先窗外本系星体（只认 `bodyId`），再由结构检索入口兜住上层结构；点准星时可由组合根指定更宽的检索锥（画面里没有可导航光点的兜底） |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeSkySampler.kt` | 像面光点, 虚拟相机前移投影, 角径乘倍率, 艾里斑半径, 星等极限6.5加5log, 天体铺满, 指纹挡重建, 光点上限 | 像面求值（纯函数）：θ + F → 一组像面光点（位置 / 角径 / 亮度 / 衍射），指纹相同就不重建 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeMountRig.kt` | 四关节, YawJoint PitchJoint ScreenArmJoint ScreenWristJoint, 关节缺失降级, 目镜锚点挂镜筒, 眼杯世界位置, 光轴世界方向, 原子写缩放 | 整机关节装配：把 `telescope_rigged_v4.glb` 的四个关节接上运行时角度，缺一个就"只能看不能转"并说明是哪个 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeScreenRig.kt` | 握屏接线, Stage到装配根换算, 抓取半径0.16, 丢帧宽限0.15, 松手不回位, 调试握持自管生命周期, 调试移动走真实反解 | 控制屏握持接线：手部位姿 → `TelescopeScreenGrab` → 两个关节；松手停在原处，模拟器靠调试注入驱动 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeImageRig.kt` | 像面盘, 目镜锚点, 网格重建, 顶点上限, 天体铺满整盘, 可见性开关, 释放顺序 | 望远镜像面盘：把一帧 `TelescopeFrame` 变成目镜上方的一块网格（重建耗时与顶点数都进读数） |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeInstallationRig.kt` | 整套安装, 整机加球冠舷窗, 窗框, 窗内宇宙世界, 自适应分段, 墙面留边按实际窗缘, 异步重试, 拆除顺序 | 一套已装好的望远镜：整机 + 球冠舷窗 + 窗框 + 窗内宇宙世界；球冠与窗框共用几何自适应分段，装不上返回 `null` 让组合根下一帧重试 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeAssemblyRig.kt` | 一帧五步, 握屏先于瞄准, 逻辑θ与物理φ两级, 死区只在超限时写, 采样节流, 调试瞄准, 准星天球方向, 锁定入口 | 整机交互装配：握屏 → 瞄准 → 指向 → 求值 → 上屏固定在一条每帧流水线上，调试后门只改输入 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeAimTest.kt` | θ永远在锥内, 俯仰限位, 零锥角, 档位阶梯不越界, 倍率单调, 接目半径常量 | 瞄准判据锁：θ 永远落在指向锥内、俯仰不越机械限位、档位与倍率一一对应 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeInstallPlacementTest.kt` | 摆放不变量, 装配距离, 窗心高, 窗径翻倍1.68, 专用窗上限1.1, 全档眼高遍历, 非法面拒绝 | 摆放判据锁：整机 / 舷窗 / 球冠几何的公共口径同时成立；默认眼高下窗缘直径 ≈1.68 m 且全档不超 1.10 m |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeLockTest.kt` | 准星锥夹0.02到8, 最近星体, 锥外落到结构, 没有bodyId不配对, 方向退化不查表, 回执带id, 宽锥越过视场锥, 二十度外的火星, NaN锥退回, 点准星兜底 | 锁定判据锁：准星锥上下限、锥内取最近、锥外不越级、坏数据宁可不锁；另锁"指定检索锥可越过视场锥"与"非法锥退回视场锥" |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeSkySamplerTest.kt` | 光点位置, 倍率放大角径, 衍射变大变淡, 指纹稳定, 天体铺满, 空表不炸 | 求值判据锁：同一份输入同一指纹、放大后角径按倍率、铺满与空表两条边界 |

## `universe` · 宇宙内容

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/universe/BodyDiscSkinRules.kt` | T0, 圆面图集, 地球专属, 灰度着色, 冰质, 矮行星, 气巨 | 给程序岩质体使用可着色的灰度槽，目录天体和巨行星沿用专属及分类槽。 |
| `app/src/main/java/com/spacetraveler/universe/CelestialDirection.kt` | 赤经, 赤纬, 方向, 天球, 纯 kotlin | 赤道坐标 → 天球单位方向 |
| `app/src/main/java/com/spacetraveler/universe/CelestialSystemSource.kt` | 行星系来源, 来源注册表, 真实数据来源, 程序化兜底, 可替换生成器, 天体种子路径, fnv1a64, ADR-0018 | 行星系的来源接口与注册表（真实数据优先、程序化兜底），以及"天体种子只由路径派生"的规则；换生成算法只改注册表一行 |
| `app/src/main/java/com/spacetraveler/universe/adapter/DiscAtlasHistory.kt` | 地球远景, 半球, 观察基, 滚转, 云层, 换绑, 淘汰 | 按完整观察基和云层领取历史图集，容量超限时移交最旧图退役。 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyCatalog.kt` | 深空, 星表, ngc, abell, 类型, 形态, 表面亮度, 红移, 加载 | 深空星表加载与类型 / 形态分类（OpenNGC + Abell） |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyAtlasFile.kt` | 裸 rgb, DSAT, 10 字节头, 解码, 往返, 无图像库 | 离线烘焙形态图集的文件格式编解码（magic / 版本 / 宽高 + 行优先 RGB），运行时与单测共用 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyGalaxyRecipe.kt` | 星表接配方, 别名, hubble 形态, 角径缩放, 图集格配方, 同 id 同星系 | 星表天体 → 星系配方的唯一接缝：别名折叠、形态映射、角径缩放、图集 26 格配方 |
| `app/src/main/java/com/spacetraveler/universe/adapter/DeepSkyMesh.kt` | 深空渲染, 公告板, 亮度, 星等, 一次 draw call | 把深空天体画成一个 mesh |
| `app/src/main/java/com/spacetraveler/universe/DeepSkySighting.kt` | 视线, 最近天体, 描述, 检索, 目标 | 视线前方最近深空天体的检索与描述 |
| `app/src/main/java/com/spacetraveler/universe/GalacticAim.kt` | 银道, 银经, 银纬, 银心, 坐标变换 | 银道坐标 → Stage 方向；初始船头对准银心 |
| `app/src/main/java/com/spacetraveler/universe/HomeGalaxy.kt` | 开局, 银河系, 母星系, 层级 id, 母星系档自洽 | 开局所在的星系（银河系）的 id 与显示名：让"母星系档"与"我在哪个星系"不再矛盾 |
| `app/src/main/java/com/spacetraveler/universe/adapter/MeshProbe.kt` | 网格探针, sense, 环境网格, 结论 | 空间网格探针：设备给不给环境网格 |
| `app/src/main/java/com/spacetraveler/universe/adapter/PlaneProbe.kt` | 平面探针, 墙面检测, sense | 平面追踪探针 |
| `app/src/main/java/com/spacetraveler/universe/PlanetModel.kt` | 半径反查, 质量, 表面重力, 平衡温度, 雪线, 宜居带, 退化区 | 行星物理量的纯函数：半径 → 质量 → 重力，轨道 → 平衡温度，雪线与宜居带 |
| `app/src/main/java/com/spacetraveler/universe/PlanetOccurrence.kt` | 行星数, 泊松, 周期抽样, 半径档, 反照率, 类型边界 | 行星的统计形状：几颗、周期、半径档、类型与反照率边界 |
| `app/src/main/java/com/spacetraveler/universe/PlanetarySystem.kt` | 行星系, 确定性, 开普勒, 周期抽样, 雪线, 宜居带, 轨道槽位, 卫星种子 | 确定性生成行星和外观身份，再按独立的母星路径生成卫星。 |
| `app/src/main/java/com/spacetraveler/universe/OrbitDiagram.kt` | 轨道示意, 卫星包络, 母行星间距, 图标半径 | 计算每颗行星与卫星组的可见范围，压缩局部轨道并为相邻主轨留出净距。 |
| `app/src/main/java/com/spacetraveler/universe/MoonModel.kt` | 卫星生成, 观测优先, 逐项补值, 光谱, 独立种子, 洛希限, 希尔半径 | 按资料逐项推导卫星参数，缺目录时由母行星类型和可用轨道范围决定卫星族。 |
| `app/src/main/java/com/spacetraveler/universe/MoonDiagram.kt` | 母子布局, 局部轨道, 半径减半, 淡红, 线宽减半 | 给各示意图提供母星身份、卫星相位、分层距离和画圈尺寸。 |
| `app/src/main/java/com/spacetraveler/universe/PlanetLanding.kt` | 行星降落, 表面类别, 最低带, 云顶, 冰巨, AU 半径, 唯一入口, 双种子, 厚云, 高清兼容 | 生成侧行星 → 表面类别 / 天体尺度 / 降落视觉档 / 最低带 AU 半径的唯一映射。沿用旧地形键，随尺度传递分型与外观种子。 |
| `app/src/main/java/com/spacetraveler/universe/PlanetSurfaceRules.kt` | 天文目录, 主星光谱, 稀有度, 固定阈值, 温度, 轨道槽位, 大气保留, 水星, 散射 | 优先按稳定目录键选择外观与散射，其余用行星物理量和主星光谱推断。分型独立于位置种子。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/PortalMaterialProbe.kt` | portal, 材质, 探针, 可达性 | PortalMaterial 可达性探针 |
| `app/src/main/java/com/spacetraveler/universe/PortholeSpec.kt` | 名义尺寸, 窗宽, 窗高, 窗台, 星空球半径 | 舷窗的名义规格常量（选墙与落点用） |
| `app/src/main/java/com/spacetraveler/universe/ProceduralRecipe.kt` | 配方版本, 追加式扩容, 什么时候加一, 不存种子, 同 id 换脸, 可追溯 | 程序化宇宙的配方版本常量与 "+1 判据"：同 id 生成物会不会变，会就 +1 |
| `app/src/main/java/com/spacetraveler/universe/ProceduralUniverse.kt` | 程序化宇宙, 星系团, 锚点, 目标表, 抖动, 天体列表, 追加式扩容, 成员上限可传, 六十四 | 语义宇宙骨架：真实锚点 + 程序化成员 → 跃迁目标表；`systemsOf(galaxy, count)` 只加长度、前 N 项逐字不变 |
| `app/src/main/java/com/spacetraveler/universe/adapter/ResourcePoolProbe.kt` | 资源池, 内存, 贴图, 归还, 探针 | 渲染资源池容量与归还的探针 |
| `app/src/main/java/com/spacetraveler/universe/SkyPanoramaQuality.kt` | 画质档, 4k, 8k, 贴图路径 | 星空全景质量档定义 |
| `app/src/main/java/com/spacetraveler/universe/StarCatalog.kt` | 星表, 恒星, 赤经, 星等, 距离, 光谱型, 加载 | 恒星数据与星表加载（含距离 / 光谱型的解码） |
| `app/src/main/java/com/spacetraveler/universe/adapter/Starfield.kt` | 星空球, 半径, 构造参数, 共用网格, mesh 入参, 所有权, 贴图守卫 | 星空球的构造参数；`createStarfieldEntity` 可传入已建好的球网格（多窗共用一份，所有权归调用方）；建材质时经 `TextureBinding.bindBaseColor` 绑贴图（已关闭的图不绑、不崩） |
| `app/src/main/java/com/spacetraveler/universe/adapter/StarGlareTexture.kt` | 径向衰减, 亮核, 无固定星芒, 散射光, 星点晕圈, 拖尾贴图, 进程级缓存 | 生成并分别缓存主星两层共用的 192² 径向图、64² 背景星晕图与星尘拖尾图。 |
| `app/src/main/java/com/spacetraveler/universe/StarMapTexture.kt` | 星空贴图, 等距圆柱, 4k, 8k, 银河带 | 由真实星表生成等距圆柱星空贴图 |
| `app/src/main/java/com/spacetraveler/universe/adapter/StarPointMesh.kt` | 星点, 几何四边形, 星等, 亮度, 角尺寸, 晕圈, 无星底图 | 绘制独立星核和亮星光晕，按星等控制角尺寸与暗星渐弱 |
| `app/src/main/java/com/spacetraveler/universe/LoadTimeEstimator.kt` | 装载耗时, 加载慢, 实测自适应, 滑动窗口, 先验, 三级独立, 一次样本各半, 估计夹紧 | 按装载阶段（团→星系 / 星系→行星系 / 行星系→抵达）自适应的耗时估计器：最近 5 次实测均值，1 次样本时与先验各半，≥2 次完全由实测决定 |
| `app/src/main/java/com/spacetraveler/universe/StellarModel.kt` | 质量抽样, 初始质量函数, 光度, 有效温度, 光谱标签 | 恒星纯函数链：质量 → 光度 → 半径 → 有效温度 → 光谱标签 |
| `app/src/main/java/com/spacetraveler/universe/WarpTarget.kt` | 跃迁目标, 层级, 地址, 距离, 成员数, memberCount, 星表 Ngal, 停靠构图输入 | 可跃迁目标的层级与数据结构；`memberCount` 只对星系群有值（星表 `Ngal`），供停靠构图决定光点数与雾浓度 |
| `app/src/main/java/com/spacetraveler/universe/adapter/VoidGalaxyMesh.kt` | 成员星系, 四边形, 单次绘制, 图集格, 绕视轴转角, 包围盒原点 | 把虚空档的成员星系画成一个 mesh、一次 draw call 的四边形（转角烘进顶点） |
| `app/src/main/java/com/spacetraveler/universe/adapter/VoidSkyBackdrop.kt` | 纯黑底, 1×1 贴图, 复用, 换绑, 进程级缓存, toGlobal, 天空底贴图 | 虚空档的纯黑天空底：一张 1×1 黑色贴图 |
| `app/src/main/java/com/spacetraveler/universe/VoidSkyLayout.kt` | 团内视角, 14-52度, 半角递减, 方位抖动, 转角, 同团复现 | 虚空档的天图：团成员星系摊在四周的环带上的方向 / 尺寸 / 转角 |

## `warp` · 跃迁

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/warp/LegPacing.kt` | 装载阶段, 降速不降档, 飞行表演, 抵达表演, 时间反推速度, 收尾速度钉下限, 距离误差吸收, 装载未就绪不进表演, 预加载优先, 触发视界 | **装载驱动的航段节奏**（纯函数）：`LOAD（实测装载耗时，本档下限速度）→ FLIGHT（30–120 s，吸收全部距离误差）→ ARRIVE（中转 5–10 s，终点预留 10 s 航程）`；速度由时间倒推，装载未就绪不进抵达表演 |
| `app/src/main/java/com/spacetraveler/warp/WarpTargeting.kt` | 捕获锥, 兜底锥, 确认锥, 层级优先级, 所在层级, 锁定, 恒星系旁, 按类别检索, 按需补表, mergedWith | 目标捕获（8° 瞄准 + 60° 兜底）与飞船所在层级判定；目标表支持运行时并入成员（按 id 去重、不改原实例） |
| `app/src/main/java/com/spacetraveler/warp/WarpDescent.kt` | 分级下潜, 触界降档, 航点, 终点, 查不到成员按终点, 一步锁谁, 重标定 | 跃迁**分级下潜**：抵达上级结构之后，下一步锁谁、降到哪一档、速度怎么变；查不到成员按终点落在结构自身上（不清锁定）。 |
| `app/src/main/java/com/spacetraveler/warp/WarpApproachTimeline.kt` | 张角, 曝光, 过站, 补点, 白闪, 换天 | 按抵达倒计时计算星系群 44° 淡出和目标星系 150° 放大的独立时序。 |
| `app/src/main/java/com/spacetraveler/warp/WarpRedshiftCurtain.kt` | 半径缓存, 逐环取色, 双水幕, 无外圈, 不规则波纹, 边缘拉伸25到69度, 透明度0.7, 中心亮度上限0.4, 高度场渐变, 换档2秒渐变, 贴壁, 降档淡出, 两片交替重建游标, HalfTurn, 半片几何 | 跃迁疾驰档的**前后双水幕**：中心最亮但受**绝对上限 0.40** 约束（加法混合不遮挡，只为不把星系洗白）；沿屏幕半径按余弦半波 `0.5(1+cos πt)` 无级降到边缘全透明（极角用 `atan(t·tan rim)` 反解）；只有主环、**没有泼洒外圈**；边缘极角按档位 25°→69° 拉伸，边缘是**四个非整数倍频率**叠加的不规则波纹（无 6 瓣）；外观抽成 `Tuning` 并由 `approachTuning` 按 2 s 限速推进（相位累加弧度）；降档按 0.45 s 淡出（BUG-0105） |
| `app/src/main/java/com/spacetraveler/warp/WarpTransit.kt` | 时间线, 充能, 退出窗口, 两道门, 距离匹配, 闩住, 相位, 一次性事件, 越过标记, 换瞄准, 等待天体加载 | 跃迁时间线状态机（对齐 / 充能 / 跃迁 / 抵达 / 错过）：目标就绪 + 还欠飞行时间两道门，之后锁存 10 秒退出窗口，窗口内拉杆即抵达 |
| `app/src/main/java/com/spacetraveler/warp/WarpStatus.kt` | 跃迁状态枚举, IDLE, ALIGNING, CHARGING, CHARGED, IN_TRANSIT, ARRIVED, MISSED, 状态不是文案, 日志中文回执 | `WarpTransit` 的对外状态枚举：只表示阶段，**不带任何措辞**；中文一行由 `readout/WarpStatusTexts.kt` 出 |

## `window` · 舷窗系统

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/window/demo/DefaultPortholeLayout.kt` | 默认舷窗, 前左右三扇, 整墙窗, 侧舷窗补齐, 默认布置, 房间几何 | 默认布置：前墙整墙窗（标点几何 → 切角矩形兜底）+ 左 / 右墙各一扇侧舷窗（缺哪侧补哪侧，已有窗不重复装）；后墙不装，调试五向窗只在开关打开时补 |
| `app/src/main/java/com/spacetraveler/window/demo/FlightViewportLayout.kt` | 观察窗, 切角矩形, 兜底, 采样点 | 旧的整墙观察窗布局（采样点不足时兜底） |
| `app/src/main/java/com/spacetraveler/window/demo/MarkedWallViewport.kt` | 整墙, 标点, 凸包, 船头, 视场 | 按墙的实际可用范围撒点取凸包当舷窗轮廓 |
| `app/src/main/java/com/spacetraveler/window/demo/MultiPortholeLayout.kt` | 多窗, 测试布局, 摆放, 五向观察窗, 后墙, 天花板, 地面, 尺寸适中, 六向取证 | 往注册表里摆贴墙舷窗：`installObservationPortholes` 装后 / 左 / 右 / 顶 / 底五扇尺寸适中的观察窗（默认房间布置），`installMultiPortholeLayout` 再补前墙做六向形状对照（调试开关）|
| `app/src/main/java/com/spacetraveler/window/demo/WallMarkerOutline.kt` | 采样规则, 网格撒点, 覆盖率, 凸包, 纯 kotlin | 标点整墙窗的采样规则 |
| `app/src/main/java/com/spacetraveler/window/editing/PortholeEditorState.kt` | 编辑状态, 选中, 预览, 聚合, 选中做动作, 移动步长 5 cm, 换墙轮换, 删除选中, 墙面方位名, 叠加夹取, 放不下提示, 每窗 6 块, AddShapeResult, 脱开监听, detach, 注册表监听成对 | 舷窗编辑器的状态聚合：尺寸 / 形状 / 反馈 + 「选中一扇窗 → 移动 / 换墙 / 删除」的动作入口 + 叠加落点与上限的文案；`detach()` 与 `init` 的订阅成对，重建场景不留下旧面板的监听（缺口 #34） |
| `app/src/main/java/com/spacetraveler/window/editing/PortholeTexts.kt` | 文案, 中文, 页面文字 | 编辑器全部中文文案集中处 |
| `app/src/main/java/com/spacetraveler/window/model/PortholeModel.kt` | 模型, 平面标识, 承载面 | 墙面平面标识与承载面数据模型 |
| `app/src/main/java/com/spacetraveler/window/pages/CopyPage.kt` | 复制窗, 真实窗, 虚拟窗 | 复制真实窗成可编辑的虚拟窗 |
| `app/src/main/java/com/spacetraveler/window/pages/FramePage.kt` | 边框, 粗细, 颜色, 样式 | 边框样式页（粗细三档 × 颜色四选） |
| `app/src/main/java/com/spacetraveler/window/pages/ListPage.kt` | 正面缩略图, 全部舷窗, 列表, 选中, 操作卡, 四向移动, 换墙, 删除 | 全部舷窗列表页：选中一扇后长出移动 / 换墙 / 删除 / 编辑形状的操作卡 |
| `app/src/main/java/com/spacetraveler/window/pages/OverviewPage.kt` | 概览, 卡片, 入口 | 概览页：当前对象 + 五个入口 |
| `app/src/main/java/com/spacetraveler/window/pages/PageFormat.kt` | 格式化, 参数区间, 共用映射, 尺寸区间改读领域常量 | 页面共用的语义映射与参数区间（尺寸区间已移到 `window/model/PortholeShapeLimits`） |
| `app/src/main/java/com/spacetraveler/window/pages/PageScaffold.kt` | 骨架, 预览块, 滑块, 空状态 | 六个页面共用的排版零件 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholeApp.kt` | 页面装配, 分发, 过渡页, 扫描四态 | 舷窗应用的页面装配与分发（含房间扫描过渡页 `PortholeScanGate` 的画法） |
| `app/src/main/java/com/spacetraveler/window/pages/ScanGateCopy.kt` | 过渡页文案, 四态标题, 恢复出口, 重扫在前, 演示房间兜底, 纯函数 | **扫描过渡页的文案与出口**（纯函数）：每一态的标题 / 说明 / 可点按钮；失败态才给「重新扫描 + 演示房间」 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholePage.kt` | 单页, 容器 | 舷窗单个页面的容器 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholePreview.kt` | 预览, 小窗, 缩略 | 页面里的舷窗预览块 |
| `app/src/main/java/com/spacetraveler/window/pages/SavePage.kt` | 保存, 融合, 状态迁移 | 保存与融合页 |
| `app/src/main/java/com/spacetraveler/window/pages/ShapePage.kt` | 标点多边形, 凸包画板, 形状, 图元, 尺寸, 旋转, 新建, 叠加, 正方形, 边长, 250 cm | 形状与尺寸页按图元类型设置滑块范围，正方形显示边长。 |
| `app/src/main/java/com/spacetraveler/window/probe/MeshRebuildProbe.kt` | 网格重建, 开销, 探针, 内存回收 | 反复重建 MeshResource 的代价与旧资源回收探针 |
| `app/src/main/java/com/spacetraveler/window/probe/PortholeRenderProbe.kt` | 渲染探针, 轮廓, 虚拟墙, 真实墙 | 渲染层是否把自定义轮廓画出来的探针 |
| `app/src/main/java/com/spacetraveler/window/render/FrameMaterialPalette.kt` | 窗框材质, 提示色, 金属度 | 舷窗窗面与窗框的材质配色 |
| `app/src/main/java/com/spacetraveler/window/render/PlaneFrame.kt` | 平面坐标, 世界坐标, 换算 | 一面墙的「平面坐标 ↔ Stage 世界坐标」换算器 |
| `app/src/main/java/com/spacetraveler/window/activity/WindowActivityCulling.kt` | 活跃度, 三档, 视锥, R 度, 立体余量, 双眼余量, 迟滞, 窗矩形最近点, 夹角, 注视分区, 平滑方向输入, 锥成员资格复用, 0.4 秒停留, updateConfig, nowSeconds, 眼位可信闸门, 不可信不判档, 分级停用 | 窗活跃度分级的纯函数与判档器：夹角按窗矩形最近点算（正前方射线打中窗面即 0°，再夹到边界、兜底四角），上限 = 半 FOV + R + 双眼余量；C 档进出用 3° 角度余量，A/B 边界**复用 `GazeConeMembership`**（±2° + 0.4 s 停留，每帧推进、休眠也推进）；`shouldEvaluateActivityTiers` 在眼位不可信时整条停用判档（宁可全 A 档）；不认识 SDK 类型 |
| `app/src/main/java/com/spacetraveler/window/activity/WorldContentTier.kt` | 世界内容档, 整层降配, 进 LIGHT 要 1 秒停留, 回 FULL 当帧, 全休眠不降, 时钟回拨兜底, 星点可见性判定, 两套星点不同时可见, 幂等收敛, 轻量层未就绪退回全量 | 世界级内容档的门控与可见性判定（纯逻辑）：六扇窗共用一份星空之后，星点与晕圈只能整层降 —— 无 A 档窗且有 B 档窗连续 1.0 s 才降 `LIGHT`，A 档窗出现当帧回 `FULL`；`skyLayerVisibility` 是三层可见性的**唯一**判定（补建 / 虚空档切换都靠它收敛） |
| `app/src/main/java/com/spacetraveler/window/render/PortholeBuildQueue.kt` | 分帧建窗, 待建队列, 先进先出, 同 id 留最新, 删窗丢弃, 摊到多帧, ANR | 两个阶段按 ID 保留最新快照，已排队的窗面在首次绘制前仍可更新位姿与轮廓（BUG-0049、BUG-0414） |
| `app/src/main/java/com/spacetraveler/window/render/WindowMeshTransfer.kt` | 冷启预留, 独占槽, 回舱网格, 窗面, 窗框, 三角形, 压力回收 | 区分尚未写入真实几何的独占槽和几何精确匹配的回舱网格，释放失效或未被领取的资源。 |
| `app/src/main/java/com/spacetraveler/window/render/InitialWindowMeshes.kt` | 首窗, 窗面, 窗框, 冷启动, 权限焦点, 迟到回收 | 按初始舷窗的真实轮廓在后台创建网格，核对当前请求后把结果交给空间线程。 |
| `app/src/main/java/com/spacetraveler/window/render/WindowMeshWarmup.kt` | 舷窗预热, 独占网格, 冷启, 望远镜, UV, 后台释放 | 冷启时串行预留四个未挂载的网格资源，供舷窗与望远镜写入真实几何。 |
| `app/src/main/java/com/spacetraveler/window/render/PortholeScene.kt` | 场景映射, 实体树, 注册表, 视线侧, 有符号距离, 消抖, 强制侧, 活跃度判档, 休眠窗集合, dormantWindowIds, 分帧建窗, 预算 8ms, 待建数, 两阶段建窗, 先建树后灌窗面, pendingFirstUpdate, 共用世界引用, 注视分区, gazeHalfAngleDeg, 平滑注视方向, peripheralWindowIds, 眼位不可信, 分级停用, 全部 A 档, 未判, eyeTrusted, 订阅成对, detach, destroy 先摘监听 | 把注册表映射成场景实体树；按眼位判每扇窗"从哪一侧看"（2 cm 消抖）；每帧按**平滑后的注视方向**判活跃度档，只在进出档那一帧写 ECS；眼位不可信时整条不判档、全部按 A 档并打降级日志（强制档绕过）；新建 / 重建的窗排队由 `pumpPendingBuilds` 逐帧推进，且**拆成两阶段**（`ensureVisual` 建树 → 下一帧 `updateVisual` 灌窗面），单帧只做一扇的其中一阶段；**休眠判据是 `windowId`（世界共用后不能按实体判）**；删窗时只有最后一扇引用者才移除共用世界实体；`detach()` 摘订阅，`destroy()` 先摘监听再销毁实体（缺口 #34） |
| `app/src/main/java/com/spacetraveler/window/render/PortholeSurface.kt` | 面网格, 原地换形状, 窗面, 只切可见性, 几何不重建, 换材质返回成功, 写入失败可重试 | 可原地换形状的平面网格（含只切可见性、不动几何的开关）；换材质返回是否成功，供调用方决定是否更新缓存键（BUG-0030） |
| `app/src/main/java/com/spacetraveler/window/render/PortholeVisual.kt` | 管理选中琥珀色, 悬浮玻璃, 实体组, 窗面, 首建上传, 窗框, 窗框溢光, 抓起复原, 轮廓线, 控制点, 背面玻璃, 分侧呈现, 单面换材质, Portal 开关, 材质键, 写入成功才记账, toGlobal, 自有材质释放 | 管理舷窗实体与向阳窗框的光谱色溢光；房间侧由 Portal 画星空，背面把同一块窗面换成玻璃材质并关掉 Portal（不另建网格）；材质键只在写入成功后更新，自有材质转 global 并在 destroy 释放（BUG-0030） |
| `app/src/main/java/com/spacetraveler/window/render/RealPortholeUniverse.kt` | 真实舷窗, 场景能力, 注入, 删世界, removeWorld, 更新视口, 窗被缩放, windowId 取键 | 真实舷窗需要的场景能力接口（建世 / 更新窗面视口 / 删世三向，后两者默认空实现以兼容既有实现）；**三向都以 `windowId` 为键**（共用世界后多扇窗拿到同一个 `Entity`） |
| `app/src/main/java/com/spacetraveler/window/render/RoomSurfaceFrames.kt` | 承载面, 方位, 墙, 地板, 天花板 | 能承载舷窗的面的方位 |
| `app/src/main/java/com/spacetraveler/window/render/PortholeApertures.kt` | 舷窗挖孔区, 边框轮廓, 柱体, 只挖吸附窗, 离墙窗不挖, 落面唯一来源, 平面 id 对不上退回默认面 | 把**吸附在墙上的舷窗**翻译成防墙壁遮挡柱体（`PortholeRecord` + `PlaneFrame` → `PortholeAperture`），供房间深度遮挡体挖孔；离墙窗（`host == null`）不产生柱体，落面由 `frameOfPorthole` 决定（与渲染共用同一个答案） |
| `app/src/main/java/com/spacetraveler/window/render/PortholePlaneFrames.kt` | 落面唯一来源, 舷窗在哪面墙, frameOfPorthole, 离墙退回默认面, 渲染共用, 平面 id 对不上退回默认面, 悬浮窗的空中坐标系, 悬浮自愈, 重新吸附回前墙, attachFloatingToFrontWall, attachFloatingToStoredWall, 侧墙窗找回, 存档墙面尺寸, 唯一命中, ambiguousIds, 前墙兜底只认宽度, WallReattach | 一扇舷窗**画在哪面墙**的唯一答案：`host` 那面墙 → 这次扫描没有就退回默认面；离墙窗用空中坐标系 → 默认面。恢复存档时两道自愈：`attachFloatingToStoredWall` 按存档墙面尺寸把失配的侧墙 / 后墙窗找回（唯一命中才吸），`attachFloatingToFrontWall` 只把"坐标属于前墙"的悬浮窗挂回前墙（位置不变）。渲染（`PortholeScene.frameOf`）全量使用；挖孔（`PortholeApertures`）只对**吸附着**的窗问同一个问题 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeAperturesTest.kt` | 舷窗挖孔区, test, 截面用轮廓, 两侧各0.5米, 离墙窗不挖, 平面 id 对不上, 多窗顺序, 退化轮廓 | 舷窗 → 柱体换算的纯函数锁：截面点数 = 轮廓点数、两侧各 0.5 m、窗框带宽进余量、**离墙窗 0 条**、吸附墙没扫到按渲染落面挖默认面、多窗顺序与注册表一致 |
| `app/src/main/java/com/spacetraveler/window/session/MergePlanner.kt` | 融合, 合并, 计划, 消耗, 拒绝, 重心出墙, MergeOutcome, MergeRefusal | 一次「融合保存」的完整计划；`evaluate` 是唯一判定入口，重心出墙返回 `Refused(CENTROID_OUT_OF_WALL)` 而不是产出悬空窗 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeCollision.kt` | 真实舷窗互斥, 体积碰撞, 同墙不许叠, 轮廓相交, 顶点在内, 边相交, 拖动停在合法位, 虚拟窗不参与 | 真实舷窗之间的**体积碰撞**（纯几何）：同面轮廓相交即拒绝落位，拖动停在上一个合法位置；虚拟舷窗不参与互斥 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeEditHistory.kt` | 退出过滤草稿, 撤销, 重做, 快照栈, 容量, 可撤销, 可重做, 快照, 清空重做 | 舷窗编辑的撤销 / 重做栈：`PortholeEditSnapshot(records, editingId)`，容量 50，`onChanged` 驱动界面可用性 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeEditSession.kt` | 编辑会话, 状态机, 确认, 复制, 平移真实窗, 换墙, 删除窗, 重心出墙脱离, 撤销, 重做, mutating, revision, 尺寸夹取, 图元上限, AddShapeResult | 舷窗编辑会话状态机（唯一入口）：新建 / 编辑 / 确认 / 融合 / 复制 / 移动 / 换墙 / 删除 / 撤销 / 重做 + 尺寸夹取与图元上限 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegion.kt` | 区域, 多边形, 占用 | 一扇舷窗占用的区域集合 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegistry.kt` | 注册表, 唯一写者, 增删, 监听计数, listenerCount, 摘监听 | 全部舷窗的唯一写者；`listenerCount` 是"场景重建有没有成对摘监听"的唯一可读数（缺口 #34） |
| `app/src/main/java/com/spacetraveler/window/shape/ConvexHull.kt` | 凸包, 共线, 逆时针 | 点集的严格凸包（不含共线点） |
| `app/src/main/java/com/spacetraveler/window/shape/PlaneGeometry.kt` | 平面点, 二维向量, 容差 | 平面点与几何容差 |
| `app/src/main/java/com/spacetraveler/window/shape/PolygonUnion.kt` | 并集, 外轮廓, 重叠, 退化 | 多边形并集与外轮廓提取 |
| `app/src/main/java/com/spacetraveler/window/shape/PortholeSolid.kt` | 截面扫掠, 圆角, 等腰梯形, 三角形, 实体窗框, 厚度, 三角网格 | 有厚度的实体窗框生成 |
| `app/src/main/java/com/spacetraveler/window/shape/SphericalCapPorthole.kt` | 外凸球冠, 玻璃网格, 窗框环, 朝向沿用PortholeSolid, 弦半径, 矢高, 自适应分段, 弦长0.055, 角步长2.62, 旧口径48段12环 | 球冠（曲面）舷窗的玻璃网格与窗框环：几何来自 `TelescopeApertureGeometry`，这里负责三角化、朝向与按尺寸反解分段 |
| `app/src/main/java/com/spacetraveler/window/shape/Shape2D.kt` | 图元, 正多边形, 圆, 椭圆, 标点 | 可拼叠的二维图元 |
| `app/src/main/java/com/spacetraveler/window/shape/Triangulation.kt` | 三角化, 耳切法 | 简单多边形的耳切三角化 |

## `egress` · 出舱、接引光柱与场景白名单（2026-11-24 起）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/egress/EgressPhase.kt` | 出舱状态机, 四阶段, 单一写者, 过渡锁, 请求拒绝 | 出舱 / 回舱的四阶段状态与迁移：只有一个写者，过渡期拒绝第二次请求 |
| `app/src/main/java/com/spacetraveler/egress/EgressGate.kt` | 出舱闸, 可用性, 请求受理, 拒绝原因, 玩家文案 | 出舱 / 回舱的唯一入口契约：UI 只读可用性，不自己算 |
| `app/src/main/java/com/spacetraveler/egress/EgressPlacement.kt` | 门内判定, 落点投影, 纵向外移, 局部净空不外移, 兜底外移, 世界平移, 回舱半径, 坡度门槛 | 出舱几何纯函数：站进门里、光柱落点、外移（局部净空够就不挪）、世界偏移、回舱半径 |
| `app/src/main/java/com/spacetraveler/egress/EgressScenePolicy.kt` | 舱内不画飞船, 出舱才见整机, 光柱点亮槽位, 场景白名单 | 两个互斥场景的内容白名单：舱内永不画船，地表才见整机与光柱 |
| `app/src/main/java/com/spacetraveler/egress/HatchAnchor.kt` | 三个出舱口, 蓝圈, 局部锚点, 默认中间口, 待视觉校准, 锚点按显示缩放放大, scaledBy | 三个出舱口的飞船局部锚点与单机默认槽位（临时几何值）；`scaledBy` 把模型局部米换算成放大后的世界偏移 |
| `app/src/main/java/com/spacetraveler/egress/LightPillar.kt` | 光柱长度, 中心高度, 顶底世界Y, 最小可见长度, 站进柱里, 加法泛白, 距离衰减, 0.45m, 1.2m | 接引光柱跨度与可见度纯函数：从出舱口打到落点地形接触面；并按相机到柱轴心的水平距离衰减强度（柱内 → 0），避免加法圆柱包住相机把整屏加亮（BUG-0185） |
| `app/src/main/java/com/spacetraveler/egress/SurfaceHandover.kt` | 交接单, 同一座山同一个太阳, 高度场实例, 天体固系, 天球旋转, 恒星温度, 恒星光度, 到主星距离AU, 纯数据零SDK, 不按种子重建 | 舱内 → 地表世界的参数交接单（纯数据、零 SDK）：直接持有舱内正在用的 `TerrainHeightField` 与 `BodyScale` 实例，加上落点方向、接触面高度、`skyToStage` 与**恒星三参数**（色温 / 光度 / 到主星距离），保证出舱后是同一座山、同一颗太阳、同一份光 |
| `app/src/main/java/com/spacetraveler/egress/EgressHandoverLatch.kt` | 交接槽, 进程级, 单写者, 一拍有效, 读一次清空, 留存上一份, 代次, 组合树重建不掉回探针 | 舱内 → 地表 Stage 的交接槽（进程内、单写者、一拍有效）：两棵组合树之间唯一能过的东西是进程内存；保留"上次消费的交接单"，地表组合树被平台重建时不至于掉回三块探针几何 |
| `app/src/main/java/com/spacetraveler/egress/ShipLandingPose.kt` | 原点高度, 地形接触面, 最低点贴地, 不读5米, 显示缩放 | 地形接触面 → 飞船放置高度（乘显示缩放）；驾驶舱 5 m 不参与 |
| `app/src/main/java/com/spacetraveler/egress/adapter/SurfaceShipRig.kt` | 飞船整机, 整机加载, 起落架展开, 接地摆放, 接引光柱, 出舱口光环, 按策略显隐, 显示缩放, 容器实体, 起落架末帧冻结, 播完不再循环, update | 地表场景的飞船整机适配层：加载、Deploy 动画（播完钉末帧）、按显示缩放接地摆放、三根光柱与光环；容器缩放恒 1，整机缩放只写在子实体上 |
| `app/src/main/java/com/spacetraveler/egress/PortalPlacement.kt` | 传送门摆放位, 正前方 1.2m, 零朝向兜底, 门框足迹, 沿射线截短, 侧墙不够宽, 放不下就不摆, fitted, 5cm 边距, 不许夹到身后, 纯函数 | 舱内门在地板上的**摆放位**（米，Stage 坐标）：正前方 `1.2 m`、朝向退化兜底 −Z；约束对象是**门框足迹**（`PairedPortalModel.footprintHalfExtents`）而不是中心点，沿前向射线求可走距离并截短；两条不成立判据 —— 可走距离 < `0.6 m`、门中心落不进内缩矩形（侧墙，R1 不许侧移让位）—— 都给 `fitted=false`，调用方**不摆门**（BUG-0241）。零 SDK、零状态、纯函数 |
| `app/src/main/java/com/spacetraveler/egress/EgressPrompt.kt` | 视野中央弹窗, 出舱还是回舱, 进入0.45退出0.51, 回舱进入0.55退出0.60, 迟滞, 只有确认按钮, 取消靠走出范围, 再进来重新问 | 视野中央 HUD 弹窗要问的那一件事（纯函数状态机）：站在传送出口台里 → 「是否出舱登陆？」，走进飞船后方光圈 → 「是否返回驾驶舱？」；进入 / 离开半径带迟滞（出舱 0.45/0.51 = 台子最大水平半径，回舱 0.55/0.60 = 地面光圈外沿），**没有取消按钮**，走出范围即隐藏、再走进来重新询问 |
| `app/src/main/java/com/spacetraveler/egress/adapter/EgressHatchRig.kt` | 地面传送出口台, teleport_pad_v1, 水平1.00x0.98m, 底面y=0, 占位环降级, padHolder, 起飞清摆位, 玩家附近1.2m | 舱内**地面传送出口台**的实体：异步挂 `portal/teleport_pad_v1.glb`（`padHolder` 一层），加载失败 / 未就绪时退回程序化三层同心环占位层；降落时按 `PortalPlacement.defaultHatchSpot` 摆在玩家附近地板，起飞 `clearPlacement()` |
| `app/src/main/java/com/spacetraveler/egress/adapter/EgressPadGrab.kt` | 传送出口台抓握, 自锁定3s, teleport.pad, 扁圆柱抓握壳, 只管XZ, 放手落回floorYM, 夹回地板带防卡墙 | 传送出口台的**整件搬动**（`FurnitureGrabPort`，部位 `teleport.pad`）：自锁定 3 s，抓握壳是半径 0.50 m 的扁圆柱；拖动只写预览变换，放手把中心夹回可用地板带、高度锁回 `floorYM`（水平放置），放不下就写回原位 |
| `app/src/main/java/com/spacetraveler/egress/adapter/EgressPromptRasterizer.kt` | 弹窗贴图, 512x256, 标题副标题, 只有一个居中确认, Canvas绘制, ARGB_8888 | 出舱 / 回舱确认弹窗的**贴图绘制**（Android Canvas，零 SDK）：标题 + 副标题 + **一个居中「确认」**（2026-12-11 起没有取消按钮），512×256 ARGB |
| `app/src/main/java/com/spacetraveler/egress/adapter/EgressPromptRig.kt` | 头随HUD, 视野中央四边形, 0.90m距离, 0.56x0.28m, tick跟头, lastPose供射线命中, 显隐 | 头随 HUD 弹窗实体：0.90 m 处 0.56 × 0.28 m 的四边形，每帧 `tick()` 跟头并保留 `lastPose`，供 `hud ray` 命中判定 |

## 测试（`app/src/test`）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/test/java/com/spacetraveler/universe/PlanetSurfaceRulesTest.kt` | 稳定种子, 资料优先, 同名碰撞, 逆序, 分布, 贴图复现, 高清缓存, 球冠对齐 | 验证目录优先级、星图与飞行一致性、默认表种子唯一性和按方向复烘结果。 |
| `app/src/test/java/com/spacetraveler/avatar/gesture/HandGestureClassifierTest.kt` | 合成关节回分类, 握拳, 捏合, 手枪两态可分, 拇指竖起不是确认, 掌宽归一化, 尺寸无关, 缺指退化 | `HandGestureClassifier` + `HandGestureSynthesis` 的纯函数锁：同一手势换手大小仍分类一致、图 1 与图 2 必须分开、张开手掌不误判 |
| `app/src/test/java/com/spacetraveler/avatar/HandSampleGuardTest.kt` | 静止长握, 冻结, 极小位移, 非有限数, 注入 | 验证冻结失效、单侧恢复与调试注入豁免。 |
| `app/src/test/java/com/spacetraveler/avatar/gesture/HandGestureTrackerTest.kt` | 进入3帧, 退出2帧, 抖一下不切, 连续保持, 空输入 | `HandGestureTracker` 去抖锁：3 帧进入 / 2 帧退出、单帧抖动不改状态 |
| `app/src/test/java/com/spacetraveler/egress/EgressPromptTest.kt` | 进入0.45, 退出0.60, 回舱0.60, 退出0.75, 迟滞, 取消压住本次, 走出范围重置 | `EgressPrompt` 与 `PortalPlacement.defaultHatchSpot` 的纯函数口径：半径迟滞不闪、取消只压一次、默认圆盖位在正前方 |
| `app/src/test/java/com/spacetraveler/locomotion/GunPointControllerTest.kt` | 瞄准不移动, 确认才锁存, 锁存后拇指松不打滑, 到点世界平移, 冷却, 落点不可站, 重启清空 | `GunPointController` 状态机锁：`AIMING` 移动量恒 0、确认瞬间落点被冻结、到点只产一次平移、冷却期不接新确认 |
| `app/src/test/java/com/spacetraveler/placement/CabinPlacementTest.kt` | 三类放置准入, 望远镜只能贴墙, 星图可贴墙贴地, 舷窗可虚空, 驾驶三件套不重叠, 边界相切算不算, 安全间隙, 星图内部无碰撞但撞墙 | 舱内放置规则与体积碰撞的 JVM 锁：类别准入 + SAT 判相交 + 三件套 0.60 m 偏移后不再重叠 |
| `app/src/test/java/com/spacetraveler/placement/PlacementSolverTest.kt` | 抛物线落点, 地板交点, 前下方, 墙面相交, 星图不许落墙, 望远镜只能贴墙, 望远镜不许落地, 最小射程 0.6, 零方向, 地板抬高, 墙面外接 | `PlacementSolver` 的行为锁（9 例）：抛物线前下方落在地板、地面件撞墙判红、望远镜贴墙合法且朝向房间内侧、望远镜落地判红、`< 0.6 m` 判太近、零方向不崩、地板高度偏移、墙面矩形外不命中 |
| `app/src/test/java/com/spacetraveler/surface/VehicleSummonPlacementTest.kt` | 行星飞行器落点, 四个正方向, 机头对着玩家, 抬头看天退回 −Z, 距离夹紧, 非有限距离 | `VehicleSummonPlacement` 的行为锁：四个正方向的偏移与朝向、前向退化退回 `−Z`、距离非有限 / ≤0 退回 6 m |
| `app/src/test/java/com/spacetraveler/warp/LegPacingPlannerTest.kt` | 装载驱动节奏锁, 降速不降档, 飞行段速度随装载快慢, 飞行时长回到预算, 装载等待上限, 到站门关着, 收尾速度钉下限 | `LegPacingPlanner` 的行为锁：装载段速度 = 本档下限且不降档、装载快慢决定飞行段速度、飞行段时长回到预算、装载等待有上限 |
| `app/src/test/java/com/spacetraveler/universe/LoadTimeEstimatorTest.kt` | 装载估计锁, 无样本用先验, 一次样本各半, 实测主导, 三级独立, 窗口滚动, 估计夹紧 | `LoadTimeEstimator` 的行为锁：先验 → 实测收敛、窗口滚动、异常样本不会把估计带飞 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceShellBasinTest.kt` | 盆地求交锁, 地距等于离地, 平均球面命中为零, 接触面半径, 命中 512 | T2 曲壳带在盆地 / 海沟里的求交球面锁（BUG-0205）：求交球面必须抬到脚下接触面，平均球面是缺陷形态 |
| `app/src/test/java/com/spacetraveler/autopilot/RoutePlanTest.kt` | 航线文本, 编码再解析, 注释行, 西经折算, 段数不对报行号, 未知动作, 越界取点 | 航线文本格式的回归锁：编码/解析成对、失败带行号、西经负值折进 `[0, 360)` |
| `app/src/test/java/com/spacetraveler/autopilot/RouteProgressTest.kt` | 航线游标, 空航线即结束, 前进一格, 走完不越界, 跳过记原因, 最后一个航点 | 航线游标语义的锁：走完幂等、跳过记录带序号与原因、最后一步判定 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteRunnerTest.kt` | 阶段序列, 最后一点不起飞, 未可落不下降, 等落点超时跳过, 导航失败跳过, 降落被拒停在等落点, 接近取消跳过, 起飞超时结束航线, 非起飞阶段忽略, 重复事件不跳点 | `RouteRunner` 的回归锁：两航点完整推进、最后一个 `LAND` 落地即结束、超时 / 导航失败 / 降落被拒 / 接近取消都只跳当前点、起飞超时只结束不跳过、阶段外事件无副作用 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteDirectorTest.kt` | 一帧驱动, 导航只发一次, 超时跳过不可达, 导航被拒, 降落被拒重试, 判定未就绪也能请求, 拒绝后带原因跳过, 下降超时中止, 起飞超时结束, 产品放弃原因原样, 停靠后起飞, 最后一点不飞, 停靠标志接错, 停止后不发意图 | `RouteDirector` 的回归锁：每条阶段分支都走一遍（含 A4 的三个新失败分支），接错宿主 / 接错 `docked` 必须变红 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteDirectorFlybyTest.kt` | 飞越航点, 观察土星环, 八倍半径观测距离, 不请求降落, 不进等落点, 最后一点飞越即结束, 不请求起飞, 假飞船只记意图 | `FLYBY` 航点的回归锁：观测距离交的是 8 R（1.05 R 的接近壳会穿进光环）、到点只报 `FLYBY_PASSED` 就前进、最后一点是飞越时航线直接结束。 |
| `app/src/test/java/com/spacetraveler/autopilot/PathClearanceTest.kt` | 航线遮挡, 谁真的挡在航线上, 不看表观最大, 穿球余量为负, 擦过余量为正, 绕行进入与放行, 滞回不抖, 锁定那一颗不变, 小卫星退出余量按半径, 退化与共线 | `PathClearance` 与 `DepartureCourse` 的几何锁：遮挡按线段到球心距判定（不是表观最大）、绕行状态机的进入 / 退出滞回与"锁定那一颗"都必须钉死。 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteWaypointCheckTest.kt` | 航点校验, 空航线放行, 名字命中, id 命中, 星体表为空, 第一个未知, 别的行星系天体, 母星系星表, BUG-0178 | `RouteWaypointCheck` 的回归锁：空航线 / 名字命中 / id 命中 / 空表 / 返回第一个未知 / 别系天体在母星系表里查不到 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteDraftTest.kt` | 航线草稿, 追加保持顺序, 同一天体两次, 移除中间一行, 越界下标原样返回, 清空后还能加回, 存盘往返, 一行不合法整份回空 | 航线草稿的回归锁：编辑顺序、"再飞回来"不被去重、越界移除无副作用、编解码往返、坏存档整份拒绝 |
| `app/src/test/java/com/spacetraveler/autopilot/RouteRunInfoTest.kt` | 执行快照, 没有执行器默认值, 人读序号从一, 跳过一站记原因与下标, 走完不算运行, 当前下标清掉, 起飞超时带提前结束原因 | 执行读数快照的回归锁：导航页显示的"第几站 / 跳过几次 / 是否结束 / 为什么提前结束"全由它决定 |
| `app/src/test/java/com/spacetraveler/tablet/navigation/RoutePanelTextTest.kt` | 航线区文案, 序号从一, 移除用草稿下标, 只标当前那一行, 已跳过, 飞越不给经纬度, 西经南纬用字母, 空草稿指向下一步, 不会自动起飞, 读数四形态 | 导航页航线区文案的锁：行序号 / 状态标记 / 四种读数形态 / 经纬度写法（负值一律折成方位字母） |
| `app/src/test/java/com/spacetraveler/autopilot/DockedShipOperationsTest.kt` | 契约层停靠, 只放行起飞, 未停靠放行降落, 停靠回已停靠原因, 中止停靠拒绝, 被拒不往下走, 遥测阶段以权威为准 | 停靠闸的契约层回归锁：被拒的意图不能继续调到消费者，停靠态请求降落必须带回具体原因，遥测相位不被采集代码写错 |
| `app/src/test/java/com/spacetraveler/autopilot/DockedFlightInputTest.kt` | 接线判据, 输入过滤, 停靠清零, 未停靠原样, 速度保持不刹停, 两条相反期望 | 契约 → 组合根 → `FlightSession` 的接线锁：把 `docked` 恒接 true / false 都必然失败 |
| `app/src/test/java/com/spacetraveler/autopilot/DockedInputGateTest.kt` | 停靠输入闸, 转动归零, 速度钉住, 禁档位, 禁跃迁, 停靠禁中止, 起飞解锁 | 地表停靠"锁死"的锁：所有转动/平移/绝对目标速度通道都被清，按钮互换，中止接近在停靠态被拒 |
| `app/src/test/java/com/spacetraveler/autopilot/ShipManeuverMixerTest.kt` | 假虚拟摇杆, 杆位下发, 越界夹紧, 优先级, 后注册者优先, 松手回中, 注销回中, 被拒不锁存, 每帧只 poll 一次, 重复 id 抛错 | 操纵混音器的判据：假摇杆走完整条下发链，证明「新增输入源 = 新增一个类 + 注册一行」；松手 / 注销 / 停靠拒绝三种情形都不会把船留在满舵。 |
| `app/src/test/java/com/spacetraveler/autopilot/SurfaceApproachTest.kt` | 地表接近, 全程时序, 二百米摆平, 半秒保持, 扫描转下降, 二十三秒落到五米, 六十秒超时, 起飞二十秒, 落点对准, 横向偏差先横移, 对准后才下降, 无落点读数不变, 低空入口对准 | 状态机全程时序锁：高度按指令摆位跑完整条 `500 m → 200 m → 扫描 → 5 m → 100 m`，断言时长与精确 5.00 m；另锁落点对准四例（保持高度横移 / 容差内才下降 / 无落点读数行为不变 / 低空 `LEVEL` 对准） |
| `app/src/test/java/com/spacetraveler/autopilot/GroundTrackAlignTest.kt` | 大圆弧长, 四分之一周长, 一步不越过, 单调收敛, 超大一步落在目标, 极点反向不出NaN, 非法半径原地不动 | 落点对准几何的回归锁（BUG-0191）：90° 弧长、单步只减不越、200 帧收敛、极点 / 反向不产生 NaN、非法半径不动 |
| `app/src/test/java/com/spacetraveler/autopilot/SurfaceGeometryTest.kt` | 倾角, 横躺九十度, 倒置一百八十度, 退化按摆平, 漂移沿东, 极点不返回NaN | 倾角与扫描漂移方向的锁：0/90/180 度、退化输入、东向分量与极点兜底 |
| `app/src/test/java/com/spacetraveler/autopilot/ApproachSteeringTest.kt` | 正前零轴, 左转右转, 目标在上, 一百八十度, 死区, 零向量, 正上方不给偏航 | 导航转向律（A2）的回归锁：船体局部的目标方向 → 偏航 / 俯仰轴位，含 180° 与"目标正上 / 正下"退化 |
| `app/src/test/java/com/spacetraveler/autopilot/LandingTargetGuardTest.kt` | 同名放行, 气巨挑到岩石天体拒绝, 无导航目标放行, 候选无名放行 | `LandingTargetGuard` 的锁：只有"导航目标 = 降落候选"才放行（BUG-0172） |
| `app/src/test/java/com/spacetraveler/autopilot/LateralSweepLawTest.kt` | 可见地面直径随高度变大, 两百公里一百六十公里每秒, 大残差被压住, 小残差与反应律逐位一致, 低空让位不改变降落剖面, 半径未知退回, 非法几何返回NaN不是零 | 横向扫掠限速的回归锁：必须真的压住极端残差，同时日常情况与反应律逐位一致（否则降落标定被拖慢） |
| `app/src/test/java/com/spacetraveler/autopilot/WaypointAimTest.kt` | 同向不夹, 三十度原样, 对跖夹到八十度, 一百二十度沿大圆弧夹取, 超过九十度硬顶八十九度, 退化输入不出NaN, 极点与对跖安全 | 巡航瞄准落点的回归锁：夹角在安全锥内必须直指落点，超出必须夹住且不穿模 |
| `app/src/test/java/com/spacetraveler/autopilot/WaypointClearanceTest.kt` | 取半角最大者, 船在天体内取九十度, 径向离场向量, 目标天体被排除, 三度余量切向投影, 直线不穿盘面放行, 退化向量, 共线不返回NaN, 遮挡与目标同向, BUG-0192 | 遮挡离场几何的回归锁：降落到目标天体时"自己就是遮挡物"的误判必须被排除；离场向量必须与目标方向无关（否则等于没离场）；余量切向必须落在盘面外 3° |
| `app/src/test/java/com/spacetraveler/autopilot/DetourGatesTest.kt` | 锥内不绕, 一百五十五度一段进锥, 正背面两段进锥, 门半径六倍, 到门角度加高度, 低空误触发被拦, 两门弦不低于两倍壳, 末段只在落点碰壳, 低空爬升不穿壳, 退化输入, 状态机同侧不绕, 到门换段, 进锥清门, 低空放弃, reset清段数, 转向门后继续飞门, 末段到门清门, 承诺 | 绕行航路的回归锁：几何不变式（门处剩余进锥、末段在落点相切、爬升段不穿壳）+ `DetourCourse` 生命周期（保持门不动、到门换段、进锥清门、**转向门之后不再夹取也继续飞门**、段数只增不减） |
| `app/src/test/java/com/spacetraveler/flight/AutoFacingTurnTest.kt` | 首帧加速, 一百八十度经过恒速段, 刹车角四点二度, 短角无恒速段, 收敛到死区不冲过头, 背离目标先刹住再反向, 非法输入命令停止, 轴位夹到正负一 | 四段剖面的回归锁：上限与斜坡不许被越过、长短角转向的段序列、刹车角反解、死区收敛 |
| `app/src/test/java/com/spacetraveler/flight/AutoFacingGuidanceTest.kt` | 五个条件齐备, 缺一不接管, 目标在右正轴, 目标在左负轴, 正上方只给俯仰, 左转中目标在右先刹车, 轴位夹到正负一, 退化不转 | 自动朝向启停与两轴映射的回归锁：五条件缺一必须交回玩家、轴位符号、单帧不超过斜坡、退化输入不出 NaN |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionAutoFacingTest.kt` | 推越界档自动转向, 玩家偏航被闸住, 松杆立刻交回, 跃迁启动后让位, 地表流程占用不接管 | 自动朝向接线的回归锁：会话里真的接管、真的闸住玩家输入、真的在松杆 / 跃迁启动 / 外部占用时交回 |
| `app/src/test/java/com/spacetraveler/landing/LandingReadoutTest.kt` | 降落按钮, 起飞按钮, 停靠后互换, 降落中禁用, 无地形不可点 | 降落/起飞按钮语义锁：停靠后标签变「起飞」且只有它可点 |
| `app/src/test/java/com/spacetraveler/skin/EarthSkinTest.kt` | 珠峰高度, 马里亚纳深度, 撒哈拉偏暖, 太平洋偏蓝, mip选级, 足迹, 经纬度往返, sRGB转线性, 线性反照率采样, 换级一致 | 真实数据解码的定点锁（自写 PNG 解码器直读仓库资产，Android 单测没有 javax.imageio） |
| `app/src/test/java/com/spacetraveler/skin/EarthDiscBakeTest.kt` | 圆面左陆右海, 临边变暗, 大气蓝边, 圆外是大气色, 固定足迹 | 圆面烘焙纯函数的锁：圆面中心是非洲、边缘混大气色、圆外返大气色 |
| `app/src/test/java/com/spacetraveler/skin/TestPngDecoder.kt` | 测试用png解码, 无javax.imageio, 直读仓库资产, 降采样 | 单测用的最小 PNG 解码器（只支持仓库里那几张） |
| `app/src/test/java/com/spacetraveler/surface/EarthSkinSuitabilityTest.kt` | 只有地球放行, 开普勒-22b不放行, 干旱不放行, 无大气不放行, 气巨不放行 | 真实皮肤适用判据的锁：别的温带岩质行星**不许**用同一片非洲 |
| `app/src/test/java/com/spacetraveler/surface/SphereProxyEarthSkinTest.kt` | 撒哈拉顶点色偏暖, 太平洋偏蓝, 有皮肤与程序化不同, T1接线 | 锁住 T1 球面代理真的在读真实皮肤（模拟器 A/B 构图不可控，故锁在 JVM） |
| `app/src/test/java/com/spacetraveler/universe/BodyDiscAtlasTest.kt` | 地球槽顶点色白, 其余天体仍tint, 退化路径保留tint, 双重滤色, 图集uv帧 | 锁圆面图集的槽位与顶点色：地球槽必须纯白（贴图已含反照率），其余天体仍乘生成侧 tint |
| `app/src/test/java/com/spacetraveler/universe/BodyDiscSkinRulesTest.kt` | 地球真实反照率槽, 气巨暖棕条带, 冰巨青蓝条带, 干旱荒漠槽, 温带通用槽, 近处矮行星岩质, 远处矮行星冰质, 分界两侧余量, 卫星荒漠, 两次同槽 | 槽位路由锁：真实太阳系各天体落到的图集槽固定，矮行星冰质 / 荒漠分界两侧各留 ≥20 K 余量 |
| `app/src/test/java/com/spacetraveler/universe/PlanetDiscAtlasSlotsTest.kt` | 每个槽有实体像素, 四类两两可分, 气巨偏暖, 冰巨偏冷, 静态槽逐位复现, 条带比荒漠冰质明显 | 图集内容锁：六槽各自烘出可区分的圆面，气巨 / 冰巨冷暖方向、行星类条带强于荒漠与冰质 |
| `app/src/test/java/com/spacetraveler/flight/FlightDynamicsTest.kt` | 动力学单测, 斜坡, 刹车, 步长一致, 2 秒转角区间 | 飞行动力学：线性斜坡、行程越远越猛、刹车、步长无关、满行程转角在设计窗口内 |
| `app/src/test/java/com/spacetraveler/celestial/CelestialNoiseAndColorTest.kt` | 同种子同噪声, 值域零到一, fbm 稳定, 脊状, 色调映射单调, 黑体色相, 3200K 偏红, 20000K 偏蓝, 域扭曲 | 噪声与色彩管线的确定性锁：子项目 `NoiseAndColorTest` 的逐字迁入 + 黑体色相方向（ADR-0021 阶段 A） |
| `app/src/test/java/com/spacetraveler/celestial/PlanetSurfaceShaderDeterminismTest.kt` | 逐点同色, 换种子变色, 四预置有细节, 气巨比冰质暖, 出现海洋, 负分量, 斐波那契球 | 表面着色公式的确定性锁：替代子项目的整图指纹（光栅器不迁入），锁"同种子同色 + 换种子变 + 气巨偏暖 + 海洋出现" |
| `app/src/test/java/com/spacetraveler/celestial/RingOpticsTest.kt` | 穿环必遮挡, 两次积分一致, 内圈透明, 背向 CLEAR, 卡西尼缝更薄, 预置半径递增, 法线决定高度, LOD 分档 | 星环分布与光学的锁：拦住"法线取反 / 内外半径写反"这类让整条环消失的错误，并锁积分确定性 |
| `app/src/test/java/com/spacetraveler/celestial/terrain/SurfaceTerrainTest.kt` | 地表高度场, 同方向同高度, 换种子不同地形, 标量版一致, 高程有界, 海陆比二十九, 亚米级坡度十二度, LOD 只淡出细节, 湿度零到一, 频带权重 | 迁入高度场的分布锁：海陆比、亚米级坡度（BUG-0004）、LOD 淡出口径与标量/向量逐位一致，防止"顺手调振幅"破坏参考出图 |
| `app/src/test/java/com/spacetraveler/celestial/terrain/TerrainLandformTest.kt` | 地貌回归锁, 空配方精确零, 同种子逐位一致, 足迹淡出为零, 陨石坑坑底坑缘, 峡谷只挖低, 火山顶有火山口, 沙丘沿风向, 强度密度越界被拒, 气候档决定地貌, 小天体压小, 米里相加, 反照率原样 | 四类地貌的数值锁：形状（坑底 / 坑缘 / 只挖低 / 只抬高 / 风向起伏）、确定性、足迹淡出、组合根规则与装饰器的米制相加；每条都写成"改公式必红"的断言 |
| `app/src/test/java/com/spacetraveler/flight/DualFrameTest.kt` | 双帧单测, 不变式, Δ 不变, R 不变, 逃逸夹角, 星尘朝向, 静止亮度 | Δ / R / A 三个旋转的不变式锁（I1–I6）：转向不改 Δ、标定不改 R、星尘参考系是 Δ |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandParserTest.kt` | 指令语法, 拒绝原因, starmap view, 转动星图, 视半径, res 只读与清零 | 调试指令解析的回归锁：越界、缺参数、未知子命令都返回可读拒绝，含 `starmap view` / `starmap orbit` 与 `res` |
| `app/src/test/java/com/spacetraveler/debug/command/DebugChannelOwnershipTest.kt` | 端口归属状态机, 单活跃, 幂等 claim, 排队晋升, 非活跃 release, 先来先得, 同一性比较, 空窗期, R10 | 调试指令端口归属的回归锁（9 例）：把"交接窗口里指令打到旧 Stage"的时序压成纯函数，锁住四条不变式（最多一个活跃 / 排队不重复 / 交还非活跃者不影响活跃者 / 同名不同实例不算同一个） |
| `app/src/test/java/com/spacetraveler/debug/command/CabinAvatarCommandWiringTest.kt` | 舱内 avatar 接线锁, 不属于飞行类, 分流误导, 每条指令都有分支, 清单解析不为空, 回执措辞, 舱内没有出舱形象, BUG-0246 | 舱内宿主 `PortholeEditorHost` 对 11 条 `avatar` 指令的**源码契约锁**：每条都必须在 `executeDebugCommand` 里有显式分支（新增一条忘了接线就红），回执不许再出现「不属于飞行类 / 分流」（BUG-0246 的回归防线，2026-12-05） |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandChannelSingleOwnerTest.kt` | 源码结构锁, 只许 Channel 构造监听器, 两 Stage 都 claim release, 不许恢复绑定重试, R10 | "端口只有一个所有者"的结构锁（3 例）：扫 `main` 源码，除 Channel 外任何文件出现 `DebugCommandServer(` 就红；两个 Stage 必须 claim + release；`DEBUG_SERVER_BIND_ATTEMPTS` 不许回来 |
| `app/src/test/java/com/spacetraveler/debug/command/CloudDebugModeRangeTest.kt` | 云调试档, 档位上限, 0-11, 分层不透明度, 低云, 中云, 高云, 拒绝理由, 静默落进else, 标定读数 | `cloud debug <n>` 的档位边界锁：0–11 全档可发（`9/10/11` = 低/中/高云单独不透明度）、`12` 必拒且理由带上限与新档说明。上限与着色器分支不齐会表现成"换档没反应"或"真档被拒"，这条把它变成红灯 |
| `app/src/test/java/com/spacetraveler/debug/command/CloudEvolutionFreezeParseTest.kt` | 云冻结, cloud freeze, 演化时间, A/B 取证, 锁存当前, 显式秒数, 多余参数, 负数被拒, 两片云, 读数不可比 | `cloud freeze on｜off｜<秒>` 的解析边界锁：`on` = 锁存当前时刻、`off` = 恢复实时、显式秒数（0 合法 / 负数非法）、`cloud freeze on 120` 必须被拒（否则人以为冻结在 120 s，实际仍锁存当前，两张取证图仍是两片云）。对应 [BUG-0220](../../docs/bugs/BUG-0220-cloud-area-readings-not-comparable.md) 复现 #2 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandRouteParseTest.kt` | route 指令, 分号分隔航点, 航线状态, 停止航线, 坏航点整条拒, 行号, 纬度越界 | `route start/status/stop` 的解析锁：分号还原成航点行、校验复用 `RoutePlan.decode`、坏航点整条拒绝并带段号 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandNavigationParseTest.kt` | target find, target lock, target angle, surface where, surface attitude, tier lock, tier hold, tier auto, 缺参数拒绝, 角度越界拒绝 | 本轮新增七条调试指令的解析锁：命令名与参数个数、`surface attitude` 的三轴取值范围、`tier` 三个子命令与档位名大小写 |
| `app/src/test/java/com/spacetraveler/debug/DebugScenePlacementSwitchesTest.kt` | 调试开关, 布置开关, 五向观察舷窗, 多舷窗布置, 悬浮对照窗, 产品包 | 锁住三个会改变产品场景的编译期布置开关（`DEBUG_OBSERVATION_PORTHOLES` / `DEBUG_MULTI_PORTHOLE_LAYOUT` / `DEBUG_FLOATING_GLASS_SAMPLE`）为 false；改回 true 必红（BUG-0086） |
| `app/src/test/java/com/spacetraveler/debug/SurfaceLayerPresetTest.kt` | 地表图层预设, 没设过默认可见, 原样读回, 只列改过的层, 出舱前 A/B, BUG-0344, 缺省不隐藏 | `DebugSwitches.surfaceLayerPreset*` 的 JVM 锁（3 例）：没设过的层读出来必须是 `true`（缺省可见）、写进去的值原样读回、读数只列被改过的层。它是 BUG-0344 逐层 A/B 的唯一可行入口 —— 语义塌成"没设过 = 隐藏"时产品出舱会静默少四个图层 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionTierTest.kt` | 接线单测, 档位, 升档节奏, 全停, 按住进度, 空闲跃迁档, 全停后给杆, BUG-0437 | 档位状态机与飞行会话的接线（含升档节奏窗口）。验证全停跨档换算零点与保留新杆位。 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionWarpTest.kt` | 跃迁接线, 捕获, 充能, 倒计时, 抵达, 停靠, 自动对准, 越过目标, overshoot, 窗口内拉杆, 虚空退出, 到站减速, 距离降档节拍, 拉杆逐档降, 补表下潜 | M3 接线：捕获 → 对齐 → 充能 → 入档 → 倒计时 → 抵达停靠 / 没减速越过 / 拉杆停虚空 |
| `app/src/test/java/com/spacetraveler/flight/PadShapingTest.kt` | 轮盘单测, 死区, 曲线 | 轮盘整形（死区 + 径向曲线） |
| `app/src/test/java/com/spacetraveler/flight/ShakeModelTest.kt` | 抖动单测, 分级, 包络, 波形, 启停边沿 | 座舱抖动模型（分级 / 包络 / 波形 / 状态机） |
| `app/src/test/java/com/spacetraveler/flight/SpeedReadingTest.kt` | 读数单测, 单位, 量级 | 速度读数格式化 |
| `app/src/test/java/com/spacetraveler/flight/SystemCruiseBandTest.kt` | 尺度定标锁, 直径十分钟, 太阳系 112.7c, 黑洞系 3.32c, 伴生算直径, 虚空默认, 十倍兜底, 杆位解释, 升档门槛两向 | 超巡区间按系尺度定标的回归锁（14 例）：`直径 ÷ 600 s` 等式、各系取值、上限/下限夹紧、非法输入、AU 换算口径、杆位给本系上限、升档门槛必须跟着区间（不传就升不出跃迁档） |
| `app/src/test/java/com/spacetraveler/flight/ThrottleTierTest.kt` | 档位单测, 映射, 量程 | 档位定义与档内滑块映射 |
| `app/src/test/java/com/spacetraveler/flight/TierControllerTest.kt` | 状态机单测, 升档条件, 降档, 充能 | 档位迁移规则 |
| `app/src/test/java/com/spacetraveler/flight/TierControlModeTest.kt` | 档位控制形态, 自动降档被挡, 只有 LOCKED 挡自动, HOLD 不挡, AUTO 不挡, 枚举无状态 | 锁住"只有 `LOCKED` 才挡自动升降档"这一条：`HOLD` 与 `AUTO` 的 `automaticTierChangeBlocked` 必须为 false（把 `HOLD` 做成半锁的回归会在这里红） |
| `app/src/test/java/com/spacetraveler/math/Vec3Test.kt` | 向量单测, 点积, 叉乘 | Vec3 基础运算 |
| `app/src/test/java/com/spacetraveler/navigation/LoadingPaceTest.kt` | 加载限速, 解除, 走廊 | 检查接管、反向、超时和远距离保持原约束。 |
| `app/src/test/java/com/spacetraveler/navigation/LoadingForecastTest.kt` | 用图边界, 到达估计, 反向飞行 | 检查指数接近余量、方向边界和无效输入。 |
| `app/src/test/java/com/spacetraveler/platform/ResourceSubmissionsTest.kt` | 后台并发, 提交锁, 中断取消 | 验证 SDK 提交互斥、中断候选和异常后释放。 |
| `app/src/test/java/com/spacetraveler/platform/FrameSectionIsolationTest.kt` | 帧明细, 线程隔离, 计时复用, 重置 | 验证后台采样不改场景帧数据，复用后保持本帧顺序和计数。 |
| `app/src/test/java/com/spacetraveler/navigation/ApproachCorridorTest.kt` | 接近走廊单测, 一帧穿过星球, BUG-0130, 十秒到撞, 4度全速不穿壳, 倒车保号, 多天体取最小, 帧率无关, 非法输入, 瞄准点总步长, 背对瞄准点, 转身瞬移, 三秒背离放大 | BUG-0130 的行为锁（13 例）：全速正面逼近不得单帧穿过天体、4° 全速不得穿出退出壳、背离/横穿必须原样放行、倒车保号且限速、多天体取最紧一档、30/120 fps 同轨迹、NaN/零距离不抛；另 5 例锁 BUG-0193：到瞄准点的总步长（背对 / 侧向 / 上限内放行 / 瞄准点上放行 / 3 s 背离放大 < 1.5 倍） |
| `app/src/test/java/com/spacetraveler/navigation/SkyFlightRigTest.kt` | 天球方向单测, 写反, 抖动, 银心, 初始姿态水平正放, 安装基准, 画面等价 | 天球旋转方向（写反整个飞行体验就是反的）+ 开局姿态水平正放与"窗外正前方仍是银心"的等价性 |
| `app/src/test/java/com/spacetraveler/navigation/SystemBodyOrbitProbeTest.kt` | 轨道探针单测, 在轨道上, 偏离轨道, 多星跳过, 质量比阈值, 残差换算, 中心天体 | 轨道探针的锁：同半径判在轨道上、偏 0.01 AU 判偏离、伴星质量 ≥ 0.25 倍中心时跳过、中心天体跳过、残差 AU↔米换算 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustFieldTest.kt` | 星尘单测, Stage流向, 亮度, 长度档, 回收, 窗裁剪上限 | P1 世界场不变量：流向 / 亮度 / 档位长度 / 前窗裁剪 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRigTest.kt` | 多窗单测, 流向投影, Delta标脏, 侧窗翻滚上下, 残转轴, 烘完残余为零, 条数恒定, 重生聚簇回归 | P1 跨窗：`Δ` 脏刷新 / 侧窗纯滚无前后 / 残转轴 / 烘序与重生分布的回归锁 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustApertureCoherenceTest.kt` | 孔径预算单测, 残移限幅, 残转限幅, 插队重烘, 不连庄, 掉帧星尘消失, BUG-0055 | BUG-0055 的回归锁：任意掉帧时长下残移不得越出孔径预算，且顶到预算的窗要插队重烘 |
| `app/src/test/java/com/spacetraveler/navigation/SkyProfileTest.kt` | 剖面判据, 层级映射, 亮度倍数, 星点开关, 回归锁 | 哪一层该用哪一档窗外剖面的回归锁 |
| `app/src/test/java/com/spacetraveler/navigation/ArrivalApproachTest.kt` | 扑面时间线单测, 单调收敛, 对数中点, 远距保底比值, 落点距退化, 停靠等价 | 「整个行星系扑面」时间线的 JVM 锁（8 例）：进度单调收敛到落点距、几何中点落在对数中点、远/近比不足 2 时补到 2、落点距非法时退到最远、`cruiseAt` 与 `dockedAt` 等价 |
| `app/src/test/java/com/spacetraveler/navigation/FlightReadoutsTest.kt` | 遥测读数双语, 中文逐字复刻, 英文无汉字, 日志恒中文, 跃迁头部, 距离四形态 | `FlightTelemetry` 措辞层的锁：中文与改造前逐字相同、英文读数里不出现汉字、日志通道固定中文 |
| `app/src/test/java/com/spacetraveler/readout/ReadoutTextsTest.kt` | 读数文案单测, 中英对照, 英文无汉字, 距离单位, 英文 SI 前缀, 航线读数双语, 星图 ETA | 读数文案表的锁：每个枚举 / 数量形态中英都有、英文不含汉字、单位与 ETA 口径一致 |
| `app/src/test/java/com/spacetraveler/navigation/SurfaceGeoTest.kt` | 经纬度回归锁, 极点 90, 赤道 0, 本初子午线 0 经度, 经度 0–360, 极点退化, 当地北东天正交 | 表面地理系回归锁：四个基准方向的经纬度、极点处经度不抛异常、ENU 三轴正交且北 × 东 = 天 |
| `app/src/test/java/com/spacetraveler/navigation/SurfaceAttitudeTest.kt` | 航向俯仰翻滚往返锁, basisOf ∘ measure = 恒等, 高俯仰不混进 roll, 纯抬头 roll 不变, 翻滚正负号, 夹角对称 | 表面姿态三元组的可逆性锁：`basisOf(measure(b))` 还原同一组正交基（多组航向 × 俯仰 × 翻滚），并锁住"抬头不改 roll、压坡度不改航向"两条语义 |
| `app/src/test/java/com/spacetraveler/platform/WifiSignalLevelTest.kt` | wifi 单测, 阈值, 格数 | WiFi 信号格数的阈值表 |
| `app/src/test/java/com/spacetraveler/platform/EmulatorRuntimeTest.kt` | 模拟器判定, 回归锁, 误判方向, ranchu, 真机特征 | 模拟器判定只认强信号的回归锁（判错会把"4K 默认"悄悄改掉） |
| `app/src/test/java/com/spacetraveler/room/RoomScanSnapTest.kt` | 吸附单测, 墙, 落点 | 舷窗吸附到墙上的几何 |
| `app/src/test/java/com/spacetraveler/room/adapter/OccluderBatchTest.kt` | 遮挡回归, 绕序, 挖孔隔离, 局部更新 | 校验空间分组、原三角形、分组容量和锚点变动。 |
| `app/src/test/java/com/spacetraveler/room/RoomScanTransformTest.kt` | 房间几何换算, 坐标空间, transformedPoints, 平移, 方向归一化, 正交基, 可逆, 补丁不动 | 房间扫描从 Stage 换到内容空间的回归锁：点/方向分别换、派生轴跟随、尺寸与墙皮补丁不动、正反可逆 |
| `app/src/test/java/com/spacetraveler/tablet/TabletPanelSurfaceTest.kt` | 平板屏幕面单测, 正背侧, 越界拒绝, 法线平行, 原点在背面 | 锁平板屏幕面命中：中心 / 边界内 / 右侧越界 / 顶部 / 背面 / 近平行 / 原点在背后 七形态 |
| `app/src/test/java/com/spacetraveler/tablet/TabletPlacementTest.kt` | 摆放单测, 玩家附近, 朝向 | 平板摆到玩家附近的几何 |
| `app/src/test/java/com/spacetraveler/tablet/TabletShellStateTest.kt` | 路由单测, 状态机, 返回 | 平板导航状态机 |
| `app/src/test/java/com/spacetraveler/tablet/flight/ControlGeometryTest.kt` | 控件几何单测, 像素, 归一化 | 像素 → 归一化值 |
| `app/src/test/java/com/spacetraveler/universe/GalacticAimTest.kt` | 银道单测, 银心, 自检 | 银道坐标换算自检 |
| `app/src/test/java/com/spacetraveler/universe/CenterBodyLandingTest.kt` | 中心天体落点, 光球剖面, 恒星与星表半径一致, 中子星白矮星尺度, 黑洞拒绝落点, 平坦伪高程场, 坡度零, 粗糙度零, READY | 中心天体（恒星 / 中子星 / 白矮星 / 黑洞）接触面口径的锁：非岩质中心天体给平坦伪高程场（高度恒 0、坡度与粗糙度恒 0、判定 READY），黑洞不给接触面（`centerProfileOf` 返 null） |
| `app/src/test/java/com/spacetraveler/universe/PlanetModelTest.kt` | 反查, 退化区, 重力, 温度, 缩放 | 行星物理量的核验（退化区必须拒绝反查） |
| `app/src/test/java/com/spacetraveler/universe/PlanetOccurrenceTest.kt` | 行星数分布, 周期范围, 半径档, 边界 | 行星统计形状的区间断言 |
| `app/src/test/java/com/spacetraveler/universe/PlanetarySystemTest.kt` | 行星系单测, 同种子, 周期, 天体列表 | 行星系生成器与天体列表链路 |
| `app/src/test/java/com/spacetraveler/universe/ProceduralUniverseTest.kt` | 宇宙单测, 锚点, 确定性, 目标表 | 语义宇宙骨架 |
| `app/src/test/java/com/spacetraveler/universe/ProceduralUniverseAppendTest.kt` | 追加扩容单测, 幂等, 前五项逐字段, fnv向量, 配方版本, 下标连续 | 扩容不换脸的锁：同 id 幂等、前五项与默认规模逐字段相同、`fnv1a64` 与标准向量一致 |
| `app/src/test/java/com/spacetraveler/universe/StarGlareShapeTest.kt` | 固定十字, 圆形亮核, 径向衰减, 贴图边界, 星点, 拖尾 | 验证主星在等半径各方向上的光强一致、边缘归零及背景星晕和拖尾的剖面。 |
| `app/src/test/java/com/spacetraveler/universe/adapter/StarGlarePixelsTest.kt` | 进舱预备, 光晕纹素, 主星亮度 | 校验光晕边缘、中心亮度和预备前后的一致性。 |
| `app/src/test/java/com/spacetraveler/universe/SystemCenterProbeTest.kt` | 类型检索, 与生成器逐字一致, 随机流不同步, 400 样本, 致密比例, 搜索命中率, 中英文别名 | `SystemCenterProbe` 的锁：检索与生成器必须逐字一致（防"搜到 A、飞过去看到恒星"），并断言 400 个样本里确实抽到致密天体。 |
| `app/src/test/java/com/spacetraveler/universe/StellarModelTest.kt` | 定标点, 跳变, 单调, 分布占比, 截断 | 恒星质量链的定标点与分布断言 |
| `app/src/test/java/com/spacetraveler/warp/WarpTargetingTest.kt` | 捕获单测, 锥角, 兜底, 层级优先级, 按需补表, mergedWith | 目标捕获（8° 瞄准 / 60° 兜底 / 60° 确认 / 层级） |
| `app/src/test/java/com/spacetraveler/warp/WarpTransitTest.kt` | 时间线单测, 充能, 倒计时 | 跃迁时间线 |
| `app/src/test/java/com/spacetraveler/window/demo/WallMarkerOutlineTest.kt` | 采样单测, 凸包, 覆盖率 | 整墙标点采样与轮廓 |
| `app/src/test/java/com/spacetraveler/window/editing/PortholeEditorStateTest.kt` | 编辑状态单测, 预览, 正方形边长, 存档读回, 切换图元, 撤销可用性, 融合越界提示 | 编辑状态聚合（2026-11-24 起含撤销 / 重做联动与融合拒绝文案） |
| `app/src/test/java/com/spacetraveler/window/editing/PortholeTextsTest.kt` | 文案单测, 完整性 | 中文文案完整性 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeRenderGeometryTest.kt` | 渲染契约单测, 几何, 零 sdk | 渲染层依赖的纯几何契约 |
| `app/src/test/java/com/spacetraveler/window/session/MergePlannerTest.kt` | 融合单测, 计划, 重心出墙, 拒绝, 悬空窗 | 融合规划器（2026-11-24 起重心出墙是拒绝而不是悬空窗） |
| `app/src/test/java/com/spacetraveler/window/session/PortholeEditHistoryTest.kt` | 撤销单测, 重做单测, 快照栈, 容量裁剪, 20 步往返, 空操作不占步, id 不复用 | 撤销 / 重做栈的回归锁（含融合撤销后原班窗回来） |
| `app/src/test/java/com/spacetraveler/window/session/PortholeEditSessionTest.kt` | 编辑会话单测, 状态, 真实窗平移, 换墙落点, 删除, 缺 id 安全 | 编辑会话状态机的回归锁（含 2026-11-23 新增的移动 / 换墙 / 删除 6 例） |
| `app/src/test/java/com/spacetraveler/window/activity/WindowActivityCullingTest.kt` | 活跃度单测, 最近点夹角, 全景窗夹零, 迟滞, 阈值边界, 进锥立刻, 0.4 秒才出, 睡醒不带旧状态, 换参数清历史 | 窗活跃度判档：正前/侧/后、大窗覆盖视野夹到 0°、69° 边界与 3° 迟滞；A/B 边界按 `GazeConeMembership`（进锥立刻、出锥 0.4 s、睡醒不带旧状态、换半角清历史） |
| `app/src/test/java/com/spacetraveler/window/shape/FrameBandTest.kt` | 边框带单测, 三角化 | 边框带与三角化 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionRobustnessTest.kt` | 并集稳健性, 退化, 近相切 | 拖动时近相切构型的回归 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTangencyTest.kt` | 并集相切, 稳健性 | 近似相切构型的回归 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTest.kt` | 并集单测, 外轮廓 | 并集与外轮廓 |
| `app/src/test/java/com/spacetraveler/window/shape/PortholeSolidTest.kt` | 实体窗框单测, 厚度 | 实体窗框几何 |
| `app/src/test/java/com/spacetraveler/window/shape/SphericalCapPortholeTest.kt` | 球冠网格锁, 三条判据, 弦半径与矢高对得上, 朝向, 自适应分段, 旧口径48段12环, 翻倍96段20环, 退化参数拒绝 | 球冠玻璃网格的几何判据（施工图 §5.1 的三条判据在网格层的落地）+ 分段随半径走的锁 |
| `app/src/test/java/com/spacetraveler/window/shape/Shape2DTest.kt` | 图元单测, 正多边形, 椭圆, 凸包 | 三类图元的几何 |
| `app/src/test/java/com/spacetraveler/flight/AccelerationModelTest.kt` | 斜坡 · 精度 · ULP · 浮点 · 重标定 · 减速 · flight | 锁定加速度斜坡的数值精度：超大速度下步长会不会被浮点吞掉、到位是否精确、减速是否用满行程。 |
| `app/src/test/java/com/spacetraveler/navigation/FlightTelemetryTest.kt` | 负读数, 倒退负号, 合速度, HUD 读数 | 驾驶 HUD 读数的符号与文本单测 |
| `app/src/test/java/com/spacetraveler/flight/FlightQuatSlerpTest.kt` | 姿态插值, 最短弧, 自动对准, 四元数, 进度截断 | 对准跃迁目标用的四元数插值（最短弧 / 单位化 / 进度截断） |
| `app/src/main/java/com/spacetraveler/universe/SkyLayerDrawStyle.kt` | 星空图层, 透明混合, 导航线, 小行星带, 加法层, 深度写入, alpha over | 定义银河背景、发光层、天体与轨道的混合和深度策略，轨道与尘带按覆盖率混合。 |
| `app/src/main/java/com/spacetraveler/universe/SkyLayerRadii.kt` | 球半径, 星点层, 晕圈, 深空层, 共面闪烁 | 各星空图层的球半径比例（星点必须在背景球之内） |
| `app/src/test/java/com/spacetraveler/universe/SkyLayerDrawStyleTest.kt` | 交汇叠白, 轨道透明, 深度写入, 银河背景, 星点加法, 天体遮挡 | 验证导航线按覆盖率混合且不写深度，以及背景、星点和天体各自的绘制策略。 |
| `app/src/test/java/com/spacetraveler/universe/SkyLayerVisibilityTest.kt` | 星点可见性回归, 球半径, 星等阈值, 全天覆盖 | 星点层看得见的前置条件（成因之二：几何半径） |
| `app/src/main/java/com/spacetraveler/universe/adapter/BodyImpostorMesh.kt` | 天体网格, 公告板, 四边形, 顶点色, 一次 draw call, 光晕倍数, 包围盒 | 把天体列表建成一个 mesh 的四边形（四边形放大到视半径的 2.6 倍，圆面只占中间） |
| `app/src/main/java/com/spacetraveler/universe/SkyBody.kt` | 天体, 半角, 顶点色, 天体类型, 中心天体, 天球方向 | 窗外几何天体的纯数据（方向 + 半角 + 颜色 + 类型）；`isSystemCenter` 是"能不能走真球与逼近"的唯一判据 |
| `app/src/main/java/com/spacetraveler/universe/SystemSkyLayout.kt` | 角距, 方位角, 半角下限, 排布, 显示约定, 观测距离, 远景中间色, 视觉环境 | 把行星系摊成窗外的天体列表（角位置是显示约定，不是轨道相位）。程序行星按分型色板取远景色。 |
| `app/src/test/java/com/spacetraveler/universe/SystemSkyLayoutTest.kt` | 天体层回归, 主星居中, 角距在窗内, 半角下限, 可复算 | 天体层的回归锁（主星居中 / 角距不出窗 / 角半径不小于下限） |
| `app/src/main/java/com/spacetraveler/universe/GalacticSkyLayout.kt` | 团核心, 成员星系, 核球, 形态三档, 阶段码0到7, 旋涡棒旋椭圆, 成员恒星系, 到站画面 | 把**星系 / 星系团**摊成窗外的天体列表（核心 + 成员，角位置是显示约定；形态与阶段码由 id 派生） |
| `app/src/main/java/com/spacetraveler/universe/SkySpherical.kt` | 切平面基, 偏角, 方位角, 等距分布, 极点退化 | 天球排布的球面小工具（两级布局共用的切基 / 偏角 / 方位 / 等分） |
| `app/src/test/java/com/spacetraveler/universe/GalacticSkyLayoutTest.kt` | 天体层回归, 核心居中, 角距区间, 成员数, 可复算 | 星系 / 星系团天体层的回归锁（核心居中 / 成员不出窗 / 可复算） |
| `app/src/main/java/com/spacetraveler/flight/ArrivalRecord.kt` | 抵达记录, 停靠姿态, 速度归零, 船头余弦, 帧末误读, 空中退出, 清天体层 | 退出跃迁的两条记录：抵达（目标 + 到站那一刻的停靠姿态）与空中退出（没到目标、停在虚空）；两者对窗外的作用相反。 |
| `app/src/main/java/com/spacetraveler/navigation/LocationChain.kt` | 所在层级, 四级链条, 占位符, 恒星名, 缺级显示 | 驾驶台顶部"我在哪"的四级链条（星系团 / 星系 / 行星系 / 星体，缺级写 `-`） |
| `app/src/test/java/com/spacetraveler/navigation/LocationChainTest.kt` | 链条回归, 缺级占位, 恒星命名, 深空全缺 | 四级链条的四种形态回归（齐全 / 缺一级 / 缺两级 / 全缺） |
| `app/src/main/java/com/spacetraveler/universe/SystemBodyTargets.kt` | 星体目标, 卫星, 行星轨道, AU 折算, 与渲染同源, 轨道弧 | 从天空布局构造可锁定的恒星、行星与卫星目标以及导航轨道弧。 |
| `app/src/main/java/com/spacetraveler/warp/SystemBodyTargeting.kt` | 星体锁定, 8度视锥, 不回落宽锥, 转开即解锁 | 系统内星体的锁定：只认 8° 视锥、不回落宽锥（船头转开就能改锁上一级结构） |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionBodyLockTest.kt` | 分层锁定回归, 升档释放, 到站换表, 星体优先 | "锁定目标按速度层级分类"的回归锁（低两档锁星体 / 跃迁档只能锁结构） |
| `app/src/test/java/com/spacetraveler/universe/SystemBodyTargetsTest.kt` | 恒星占位, 行星角距, 轨道半径, AU 转光年 | 星体目标构造的回归锁（恒星居中 / 行星方向 / 轨道半径换算） |
| `app/src/main/java/com/spacetraveler/universe/SystemCenter.kt` | 中心天体类型, 中子星, 黑洞, 光度, 质量光度, 吸积盘, 确定性抽样 | 行星系**中心天体**的类型与物理量（恒星 / 中子星 / 黑洞共用一套半径、温度、光度模型）。 |
| `app/src/main/java/com/spacetraveler/universe/SystemCenterProbe.kt` | 按类型查找, 找黑洞, 找中子星, 找白矮星, 星表里没有这些天体, 程序化生成才有的类型, 与生成器同一条随机流, 搜到 A 飞到 B, 确定性, 按名称查不到就按类型查, 中文英文别名 | 「名字找得到的天体里没有黑洞 / 中子星」这件事的出口：星表最细只到星系群，致密天体只出现在程序生成的行星系里；本类用**与生成器完全相同的随机流**由系统 id 算出中心天体类型，让 `target find 黑洞 / 中子星` 只列真正是这一类的那几个（不存在"搜到 A、飞过去也是 A"的对不上）。 |
| `app/src/main/java/com/spacetraveler/warp/WarpLanding.kt` | 落点解算, 边缘交汇, 外圈成员, 航向夹角, 掠入距离, 引力海绵, 虚空退出, 层级截断 | 退出跃迁的两条路：**抵达**取路径与结构边缘交汇处的行星系（中心天体旁 `0.05–0.3 AU`）；**半路退出**只算虚空层级。 |
| `app/src/test/java/com/spacetraveler/universe/SystemCenterTest.kt` | 中心天体回归, 黑洞视界, 中子星半径, 光度单调, 同种子同结果 | 中心天体类型与物理量的回归锁（视界远小于落点距 / 光度随质量单调 / 可复算）。 |
| `app/src/test/java/com/spacetraveler/warp/WarpLandingTest.kt` | 落点回归, 必在边缘, 必贴天体, 航向敏感, 空中退出, 层级截断 | 落点解算的回归锁（抵达落在边缘圈 / 半路退出不落点 / 层级按档位截断 / 换航向换落点）。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/BodyImpostorTexture.kt` | 天体圆面, 临边昏暗, 外发光, 光晕倍数, 贴图缓存, 实体圆面, 覆盖度, alpha 通道, 抗锯齿, 超采样, 锯齿, 进程级缓存, toGlobal, valid 兜底 | 天体（恒星 / 行星）的**圆面 + 发光**贴图；不能复用星点晕圈那张点状 PSF 贴图，否则到站后只看得见一个亮点。**加法圆面**把亮度写 RGB、alpha 恒 1；**实体圆面**把覆盖度写 alpha（256²、4×4 超采样、过渡带以物理半径为中心），配 alpha over 才不会半透明或切方块 |
| `app/src/test/java/com/spacetraveler/universe/BodyImpostorShapeTest.kt` | 圆面亮度, 光晕衰减, 单调不增, 四边形倍数, 视半径 | 锁住"天体圆面必须占满物理半径"（贴图退化成点状光斑时先失败） |
| `app/src/test/java/com/spacetraveler/universe/CatalogDecodeTest.kt` | 星表解码, 手写字节, 哨兵值, 形态码, 面亮度, 红移, 魔数 | 星表二进制格式（`STC2` / `DSC3`）的字节级解码回归锁（错位不会崩，只会解出假值） |
| `app/src/test/java/com/spacetraveler/surface/BodyScaleTest.kt` | 尺度回归, 张角, 地平距, 球面下垂, 半径档表, 反算高度 | 真实尺度几何事实锁：地球 5 m 看 7.98 km、20 km 处下垂 31 m、四档半径地平距 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceBandSelectorTest.kt` | 分带回归, 回滞, 抖动, 落地高度, 大跳, 边界归属 | 分带与回滞的行为锁（进入/退出不对称、抖动不换带、一次大跳按阈值逐带判定） |
| `app/src/test/java/com/spacetraveler/surface/CrossBandFadeTest.kt` | 跨带淡化回归, 初始不可见, 斜坡时长, 单调, 收敛, 时钟跳变, NaN 夹住, 步长上限, snap, crossfade | 跨带 alpha 斜坡的行为锁（初值 0、0.45 s 走完、目标可达且不越界、单帧步长上限、`snapTo` 立即生效） |
| `app/src/test/java/com/spacetraveler/surface/LandingVisualProfileTest.kt` | 云顶语义, 位移开关, 参考壳, 最低带, 分派 | 降落视觉档的半径 / 云顶 / 位移行为锁 |
| `app/src/test/java/com/spacetraveler/surface/GazeConeLodTest.kt` | 锥判定, 回滞, 最短停留, 退化向量, 重置, 有效半角, 角径放大 | 注视锥判定与成员资格状态机的行为锁（含 BUG-0147 的「大角径天体偏出锥半角仍在锥内」） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceHandoverLatchTest.kt` | 接管阈值, 进带锁阈, 走动, 抖动免疫, 退出回滞, 复位, handover | T1→T2 接管判定状态机的行为锁（锁定 / 抖动 / 退出 / 复位） |
| `app/src/test/java/com/spacetraveler/surface/GazeConeFrameTest.kt` | 锥轴坐标系, 窗法线, 逐窗判定, 船头跨系 | 注视锥锥轴的坐标系回归锁（窗法线随转向变化、船头当轴把偏航角放大一倍） |
| `app/src/test/java/com/spacetraveler/surface/SphereProxyBandShellTest.kt` | 条带壳, 纬度镜像, 极区赤道, 单位球, 光照 | 气巨 T1 条带代理的几何与顶点色回归锁 |
| `app/src/main/java/com/spacetraveler/math/DoubleVec3.kt` | 双精度, 单位向量, 正交系, 米, 坐标系, 判零, 地球半径 ulp | 三维向量（纯 Kotlin 双精度）：地表量级下唯一不会在 1 m 处跳台阶的向量类型 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SphereProxyAdapter.kt` | SDK 适配, MeshModel, MeshResource, UnlitMaterial, 单位球包围盒, 基色白, 透明混合, 逐帧不透明度, 不写深度, 背面剔除, 领域层隔离 | `surface` 域唯一碰 SDK 的地方：把纯数据网格交给平台、建材质与包围盒；球面代理材质是 `TRANSPARENT` + `setOpacity`（供跨带淡入淡出），不写深度、保留背面剔除（否则淡出时后半球透出来像两个球） |
| `app/src/main/java/com/spacetraveler/surface/adapter/TerrainLimbHaloLayer.kt` | 体心临边光晕, A 层, 剪影平面四边形, 加法混合, 1.16 倍, 穹晕交接, terrainRoot 下, 强度为 0 隐藏 | A 层的实体：过球心的相机朝向平面上一张加法圆环，半径由 `LimbHaloGeometry` 给出；与眼心天穹按 `AtmosphereLayerFade` 互补交接（BUG-0360） |
| `app/src/main/java/com/spacetraveler/surface/SphereProxy.kt` | 球面代理, icosphere, 细分级别, 相位基, 皮肤帧, 方向视线太阳一起换系, 角径, sin, 大陆层采样, 换带, 条带壳, celestial 配方, 云顶点色, 面积平均, 角足迹, BUG-0156 | T1 球面代理：单位球几何、相位基、`sin(θ)×距离` 角径换算与带限顶点色（岩质色板 / 气巨配方均来自 `celestial`）；地球这类有真皮肤的，顶点方向与太阳 / 视线**一起经 `skinFrame` 换到天体固定系**再采样，否则贴图与光照各自错半球（BUG-0149）。**云顶点色取顶点角足迹内的面积平均**（`CloudField.Sampler.proxyDensity`，BUG-0156 根因 B） |
| `app/src/main/java/com/spacetraveler/surface/GazeConeLod.kt` | 注视锥, 眼位, 窗口四边, 斜视, 回滞, 最短停留, 有效半角 | 计算视线越出当前窗边的角度，结合天体半角与预热余量判定成员资格。 |
| `app/src/main/java/com/spacetraveler/surface/PlanetAppearanceSource.kt` | 外观映射, 色板, 海平面, 云量, 纹理种子, 气体带宽, 风暴, 旧档回退 | 把分型映射到统一渲染配方，缺少身份时保留旧气候预设。 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceColorizer.kt` | 生物群系, 顶点色, Lambert, 环境光, 距离雾, 天空色, 海陆, 雪线, celestial 色板 | 把光照与大气烘成顶点色：无雾无着色器的平台下唯一的明暗与收边手段；色板与海平面读 `PlanetAppearance` |
| `app/src/test/java/com/spacetraveler/surface/SurfaceSunPhaseTest.kt` | 太阳相位, 仰角覆盖, 纯函数锁, sun phase, 方位角保持, 天顶退化, 零分配, T3锚点优先 | `SurfaceSunPhase` 的纯函数锁：仰角/方位角换算、天顶与天底退化、`zenithOf` 的两级天顶优先（T3 实际锚点 > 放置时天顶）、`null` 不分配、只改主星方向不动 `direction` |
| `app/src/main/java/com/spacetraveler/surface/TerrainChunkKey.kt` | 立方球, 六面, 四叉树, 块地址, 块边长, 子块, 面接缝, 稳定键, 方向反查, containing | 地形块的稳定地址与立方球方向映射：卸载重载得到同一块；`containing` 是 `faceDirection` 的逆映射（脚下是哪块） |
| `app/src/main/java/com/spacetraveler/surface/AtmosphereLayerFade.kt` | 大气两层交接, 天穹, 临边光晕, 60 km, 120 km, smoothstep, 穹加晕等于 1, 纯函数 | 眼心天穹与体心临边的互补权重：60 km 到 120 km 之间一条升一条降，两权重和恒为 1（替掉 100 km 硬切，BUG-0360） |
| `app/src/main/java/com/spacetraveler/surface/LimbHaloGeometry.kt` | 剪影平面, 球体投影, 圆环半径, 1.16 倍, 眼距, 纯函数, 近地面退化 | 体心临边光晕的几何换算：把球体剪影投到过球心的相机朝向平面，给出圆环半径与四边形半宽（`R·d/√(d²−R²) × 1.16`） |
| `app/src/main/java/com/spacetraveler/surface/TerrainHeightField.kt` | 高度函数, 三层频率, 大陆, 山脊, 带限, 解析法线, 法线也带限, detailWeight 短路, 振幅上界, 纯函数, 生成途径注入, relief, 振幅偏好, 海平面覆盖, usesRealElevation, reliefId, 底色转发, albedoInto, 接触面高度, 海面压平, contactHeightM, hasLiquidWater, 停在海面 | 地表高度与法线的唯一来源：同方向同高度、与 LOD 和缓存无关；形状来源由注入的 `TerrainRelief`（生成途径）决定，默认程序化（行为逐位不变）；法线差分走**带限**高度（与画出来的高度同源），`detailWeight ≤ 0` 直接返回球面法线、跳过 36 层噪声 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceFrame.kt` | 锚点系, 局部 ENU, 单精度, 双精度, 锚点重定, 4 km, 极点退化, 右手正交 | T3 真几何地形的锚点系：体坐标(米) → 局部 ENU(米)，让顶点只带几公里量级的单精度坐标（领域层不出 Stage 值） |
| `app/src/main/java/com/spacetraveler/surface/SurfaceDrawDistance.kt` | 可见极限, 三段口径, 太空段 1e12, 地面段 100 km, 地平距, 1_2 余量, canUseTerrainBand, θ_ground 反解, 接管带, 对数插值, smoothstep, 表面角位移, 角差口径, TAKEOVER_EDGE_GAP_DEG, terrainEdgeGapDeg, 俯角, hasAtmosphere, 有大气天体 1_4 km, 无大气仍按距离, 预装配带, 深度可靠线 | R-T3-3 的算术：太空段能力门槛、地面段 `min(1.2·√(2Rh), 100 km)`、由上限反解 `θ_ground`、接管带对数插值（中点 = 几何平均）、`σ = s/R`；2026-12-11 起**有大气天体**的接管门改成"地形外缘与真地平线的俯角差 ≤ 0.05°"（地球 545 m → ≈1 396 m），无大气仍按距离（真空外缘是可见硬边）。纯逻辑 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceContact.kt` | 触地, 悬停, 离地, 位移扫掠, 穿山, 双精度, 落地可达, 飞行地板 100 米, 降落悬停 5 米, 两个方向取较大地形高, 海面落点, 海床不是地面, 接触面高度 | 解析高度场的接触判定：沿本帧位移扫掠取最小离地、按 `max(h(最低点), h(船下)) + 地板` 反算刷回距离（纯函数） |
| `app/src/main/java/com/spacetraveler/surface/SurfaceContactMode.kt` | 飞行模式, 降落模式, 100 米地板, 5 米悬停, 不锁存, 锁存, latchesOnFloor, floorAltitudeM, 模式切换 | 两种贴地模式的唯一来源：飞行 `FLIGHT`（100 m、贴到即重置、不锁存）、降落 `LANDING`（5 m、锁存，未实现）；组合根只选一次 |
| `app/src/main/java/com/spacetraveler/surface/LandingHold.kt` | 着陆锁存, 停不住, 沿地表滑走, 起飞条件, 背对天体, 杆位 0.60, 满杆不动, 状态机 | 着陆保持的纯状态机：触地即锁存、锁存期间前进速度为 0；只有"逃逸锥对齐 + 杆位 ≥ 0.60"才解锁起飞 |
| `app/src/test/java/com/spacetraveler/surface/SphereProxyTest.kt` | 球面回归, 单位球, 顶点数, 绕向朝外, 相位正交, 角径 tan, 带限配色, 弓高 | 球面代理的视觉事实锁：形状是球、朝外可见、角径不缩水、配色不成花斑 |
| `app/src/test/java/com/spacetraveler/surface/PlanetFlybyTest.kt` | 图集跨面, 经度边缘, 圆面缩放, 飞越回归 | 验证三角形不跨图集槽、颜色通道独立及停放尺寸与半径无关。 |
| `app/src/test/java/com/spacetraveler/surface/AtmosphereLayerFadeTest.kt` | 穹晕互补, 和恒为 1, 60 km, 120 km, 单调, 无大气, 非有限输入 | 两层交接曲线的纯函数锁：区间内 `穹+晕==1`、两端各为 0/1、单调、坏输入不炸 |
| `app/src/test/java/com/spacetraveler/surface/LimbHaloGeometryTest.kt` | 剪影半径, tan 公式, 1.16 倍, 眼距小于半径, 400 km 约 2.95 倍, 单调, 非有限输入 | 临边光晕几何的纯函数锁：与 `R·d/√(d²−R²)` 逐位一致、贴地时远大于天体半径、非法输入返回 0 |
| `app/src/test/java/com/spacetraveler/surface/TerrainChunkKeyTest.kt` | 地址回归, 面接缝, 级别表, 块边长, 子块覆盖, 派生种子, 越界拒绝 | 块地址事实锁：跨面接缝方向一致、级别表数值、父子块互逆 |
| `app/src/test/java/com/spacetraveler/surface/TerrainHeightFieldTest.kt` | 高度回归, 可复现, 振幅上界, 不同种子, 法线单位, 极点, 频率恒定 | 高度场纯函数性质锁：同向同高、有界、法线处处有限、与半径无关 |
| `app/src/test/java/com/spacetraveler/surface/MillimeterTierTest.kt` | 毫米档回归, 30 m, 0_5 mm, 2 倍余量, 锚点单调, 平方外推, 反解互逆, 档内 1 mm, 掠射 12 倍, 拒绝不夹, 30 mm 可见特征, 读数 | 毫米档算术锁：7 条不变式（I-1…I-7）+ 外推 / 反解互逆 / 非法输入，锁住薄壳让位与可见性判据的数值 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceDrawDistanceTest.kt` | 视距回归, 10_7 km, 161 m, 100 km 封顶, 545 m, 89_70 度, 85 度不是入口, 接管带单调, 几何平均, 小天体硬切, 1 度弧长, 角差口径, 800 m 角差为零, 1 396 m 上沿, 有大气允许无大气拒绝, 单调包含, 低空两口径一致 | R-T3-3 数值锁 + 2026-12-11 角差口径锁：地球 9 m → 10.71 km、小行星 9 m → 161 m、100 km 上限反解 545 m、85° 不支持、接管带中点几何平均且严格单调、800 m 角差 ≈0、有大气上沿 ≈1 396 m、无大气不被误放开、`canUse ⇒ canKeep ⇒ preload` |
| `app/src/main/java/com/spacetraveler/math/Icosphere.kt` | icosphere, 二十面体细分, 顶点数, 边长弧度, 边中点复用, 裂缝, 共用球, 并发缓存 | 均匀细分球的几何与统计：地形球面代理与星体光球共用一份，顶点数可核预算 |
| `app/src/main/java/com/spacetraveler/math/LinearRgb.kt` | 线性RGB, 颜色, 数乘, 插值, 保持色相, 亮度归一, 雾 | 线性空间颜色类型：乘法调光、插值、按亮度缩放且不偏色，领域层不碰 SDK 颜色 |
| `app/src/main/java/com/spacetraveler/math/SeededNoise.kt` | 值噪声, fBm, ridged, splitmix64, 种子复现, 格点插值, smoothstep | 确定性哈希与三维噪声基元：同种子同宇宙，供高度场、岩层与星面米粒采样 |
| `app/src/main/java/com/spacetraveler/star/adapter/StarAdapter.kt` | 星体适配, MeshModel, 圆盘不透明, 写深度, 加法发光, 圆面贴图, 日冕贴图, 吸积盘贴图, 1024 | 星域唯一碰 SDK 的地方：建圆盘 + 日冕板两层网格与材质，程序化生成圆面 / 日冕 / 吸积盘贴图 |
| `app/src/main/java/com/spacetraveler/star/adapter/StarLayer.kt` | 圆盘, 日冕板, 日珥, 临边散射, 视角曝光, 逼近, 定位眼, 自转, 脉动, 材质释放 | 管理光球、外晕与可选日珥实体，对准眼位并更新逼近、自转和曝光，持续转向时按节拍更新脉动。 |
| `app/src/main/java/com/spacetraveler/star/StarAppearance.kt` | 光谱色, 有效温度, 种子, 米粒, 黑子, 球面噪声, OpenSimplex2S | 提供恒星的线性基色、种子与温度相关活动度，并为球面纹理提供三维噪声和湍流采样。 |
| `app/src/main/java/com/spacetraveler/star/StarAnimationCadence.kt` | 节流, 12hz, 写频, binder, 自转跳步, 边界容差 | 星体自转与脉动写 ECS 的频率判定（12 Hz；只降写频，不改动画速度） |
| `app/src/main/java/com/spacetraveler/star/StarCorona.kt` | 日冕, 亮边, 光球内散射, 宽晕, 窄晕, 指数冕流, 赤道偏置, 极区暗腔 | 计算日冕、盔状冕流和临边细节，将光球内散射过渡到外部光晕。 |
| `app/src/main/java/com/spacetraveler/star/StarLayerLayout.kt` | 层布局, 天球方向, 贴在天空上, 视线法线, tan角径, 恒定半径, 定位眼, 日冕板边长, 前移偏移, 单位圆盘 | 星体各层的几何换算**与放置**：天球方向经船姿态旋转后定位置、圆面与日冕板法线对准摄像机、按眼睛距离算半径（抵达时半径恒定、只有距离变） |
| `app/src/main/java/com/spacetraveler/star/StarBillboardRotation.kt` | 天球上方, 盘面朝向, 滚转, 眼向法线 | 在天球中确定恒星纹理朝向并转回 Stage |
| `app/src/main/java/com/spacetraveler/star/StarPhotosphere.kt` | 光球着色, 临边昏暗, 逐通道两次律, 米粒, 黑子, 光斑, 圆面采样 | 光球着色的共享物理项：逐通道临边两次律、黑子 / 光斑判据，圆面贴图与顶点色两条路径共用 |
| `app/src/main/java/com/spacetraveler/star/StarApproach.kt` | 逼近时间线, 半径恒定, 距离插值, 三次缓出, 起点距离, 远平面封顶, 到站角径 | 抵达逼近的**时间线**：光球半径恒定，只有"眼睛到天体中心的距离"从起点单调收到到站，角径由 `atan(R/d)` 派生 |
| `app/src/main/java/com/spacetraveler/star/StarMesh.kt` | 圆盘网格, 64 段, 黑洞 256 段, 线性 UV, 公告板四边形 | 生成段数可调的圆面和日冕公告板几何。 |
| `app/src/main/java/com/spacetraveler/star/StarSurfaceDisc.kt` | 圆面贴图, 512, 米粒, 绝对折叠, 对比拉伸, 黑子, 光斑, 临边两次律, sRGB, 后台烘焙 | 恒星圆面贴图的程序化配方：角向米粒细网、黑子半影、光斑与临边昏暗逐纹素烘进 512² 贴图（纯函数）；2026-11-26 起改后台线程烘、主线程只剩上传（BUG-0203 / BUG-0204） |
| `app/src/main/java/com/spacetraveler/star/StarExposure.kt` | 曝光自适应, 视半角, 越远越亮, 越近越暗, 对数曲线, 星面增益, 舱内光照, 共用曲线 | 视觉光照自适应的共享曲线：把"视半角"映射成亮度增益（1.0 → 0.55），星面 / 日冕 / 舱内平行光 / 补光全都乘同一条，避免窗外压暗了房间还是满亮 |
| `app/src/main/java/com/spacetraveler/star/adapter/StarSurfaceBakeJob.kt` | 后台烘焙, 占位贴图, 96, 热替换, 先降级后替换, 换星不卡帧, 成品到达 | 恒星贴图的后台烘焙作业：后台线程烘 512² 圆面 / 日冕，主线程先用 96² 占位顶上、成品到达后热替换；换星不再停 1.3 s |
| `app/src/test/java/com/spacetraveler/star/StarCoronaTest.kt` | 日冕剖面, 芯光, 占位图, 连续过渡, 致密天体, 边界归零 | 分开验证日冕剖面与合成光晕，检查恒星占位和成品的芯光、外晕连续性与致密天体例外。 |
| `app/src/test/java/com/spacetraveler/star/StarAnimationCadenceTest.kt` | 节流回归, 写频, 90帧, 时间倒退, 浮点边界, 性能契约 | 星体动画写频不会被改回逐帧的回归锁（视觉上看不出来的退化只能用单测钉住） |
| `app/src/test/java/com/spacetraveler/star/StarLayerLayoutTest.kt` | 布局回归, 角径, tan, 圆盘对齐, 日冕对齐, 单位圆, 同种子 | 星体层几何的回归锁：角径按 tan 算、圆盘与日冕板都正对眼睛、布局可复现 |
| `app/src/test/java/com/spacetraveler/star/StarBillboardRotationTest.kt` | 跟转, 飞船滚转, 两极, 视差法线 | 检查转向后盘面仍朝向眼睛且纹理相对天球稳定 |
| `app/src/test/java/com/spacetraveler/star/StarDiscTest.kt` | 盘面回归, 64 三角形, 逆时针法线, 线性UV无接缝, 圆面采样, 米粒对比, 黑子压暗 | 圆盘网格与圆面贴图配方的回归锁：三角形/顶点数、法线朝 +z、UV 无接缝、纹素落在色域内且米粒有对比 |
| `app/src/test/java/com/spacetraveler/star/StarSeamContinuityTest.kt` | 接缝回归, 黑边, 黑缝, 亮环, 压入量, 视半径, 轮廓外不许黑, 四档角径 | 恒星轮廓接缝的回归锁（BUG-0204）：轮廓 ±1.5% 内最低亮度 ≥ 0.18、1.00–1.04 R 必须存在亮环、日冕内缘视半径严格小于轮廓且压入 1.5%–4% |
| `app/src/test/java/com/spacetraveler/star/StarExposureTest.kt` | 曝光曲线回归, 视半角, 单调递减, 远处满增益, 近处下限, 补光份额 | 曝光自适应曲线的回归锁：增益随视半角单调递减、远处保持 1.0、近处钳在下限、补光份额随视半角从 0 升到上限 |
| `app/src/test/java/com/spacetraveler/star/StarAppearanceActivityTest.kt` | 光谱活跃度锁, 太阳锚点, 温度插值, 米粒幅度, 黑子覆盖, 回归锁 | `温度 → 光球对流活跃度` 的回归锁（太阳 5,772 K 必须逐位等于默认值）。 |
| `app/src/test/java/com/spacetraveler/star/StarApproachTest.kt` | 逼近回归, 逐帧角径一致, 单调下降, 封顶分支, 参数拒绝 | 抵达逼近时间线的回归锁：角径与旧三次缓出逐帧一致（<1e-9）、距离单调、越界夹取不产生 NaN |
| `app/src/test/java/com/spacetraveler/star/StarPhotosphereTest.kt` | 光球回归, 临边半亮, 单调, 逐通道偏橙, 黑子只压暗 | 光球着色共享项的回归锁：临边曲线逐通道单调、边缘降约一半并偏橙、黑子只压暗不提亮 |
| `app/src/test/java/com/spacetraveler/star/StarVisualPreviewTest.kt` | 离线预览, CPU光栅化, PNG, 圆面逐像素, 舷窗视角, 变体A/B, 临时工具 | 无头显时的观感判据：用同一批纯函数在 JVM 上画出舷窗里的恒星（圆盘 + 日冕）并存成 PNG |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyAppearance.kt` | 形态, 表面亮度, 图集格, de Vaucouleurs, 旋臂, 星团颗粒 | 深空天体的**外观规则**：用星表里的形态 / 表面亮度决定"它画成什么样"。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/DeepSkyAtlas.kt` | 图集, 单行32格, 烘焙资产, 回退解析, uv 内缩, 格号, 图集贴图入口, 进程级缓存, toGlobal | 32 格深空形态图集：优先读离线烘焙资产（星系格是真星系渲染），缺失时回退解析函数；含格号 → UV 与贴图共用入口 |
| `app/src/main/java/com/spacetraveler/universe/adapter/SkyBackdropCover.kt` | 闪光壳, 加法球壳, 盖满窗面, 不透明度, 0.92R | 背景切换用的**闪光壳**：一层盖满整个窗外视野的加法球壳。 |
| `app/src/main/java/com/spacetraveler/universe/SkyBackdropTransition.kt` | 五态, 抬盖, 揭盖, 等资产, 超时放弃, 换剖面 | 天空背景「换剖面」的**五态切换机**（纯逻辑，无 SDK 依赖，可单测）。 |
| `app/src/main/java/com/spacetraveler/universe/SkyEyeAnchor.kt` | 球心, 跟眼, 量化, 1cm, 包住判据, 翻转 | 天球「跟眼」策略：把窗外那颗天球的**球心**钉在玩家眼睛上，并且控制写入频率。 |
| `app/src/main/java/com/spacetraveler/universe/StarColor.kt` | 普朗克, CIE1931, 黑体, 色温, 星色 | 恒星颜色的**物理链路**：普朗克黑体谱 × CIE 1931 配色函数 → sRGB。 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAppearanceTest.kt` | 形态格, 表面亮度修正, 单测 | 深空天体外观规则的单元测试。 |
| `app/src/test/java/com/spacetraveler/universe/VoidGalaxyMeshTest.kt` | 顶点数, 朝球心, 图集格, 包围盒原点, 回归锁 | 虚空星系四边形建得对不对的回归锁 |
| `app/src/test/java/com/spacetraveler/universe/VoidSkyLayoutTest.kt` | 角距区间, 半角下限, 确定性, 两两不重叠, 回归锁 | 虚空档天图摊得对不对的回归锁 |
| `app/src/test/java/com/spacetraveler/universe/SkyBackdropTransitionTest.kt` | 盖满才换, 只换一次, 超时放弃, 时长, 回归锁 | 「换天空背景」五态切换机的回归锁（Stage B）。 |
| `app/src/test/java/com/spacetraveler/universe/SkyEyeAnchorTest.kt` | 量化, 1cm, 包住判据, 翻转, 回归锁 | 「天球跟着眼睛走」的数值回归锁（Stage A）。 |
| `app/src/test/java/com/spacetraveler/universe/StarColorTest.kt` | 黑体, CIE, 色温单调, 单测 | 恒星颜色（普朗克 × CIE 1931）的单元测试。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyRadianceSource.kt` | 契约, 换来源, 银道采样, 显示亮度, 子项目积分器, forBake | 天图烘焙只认这一份契约：给银道坐标返回亮度 / 颜色 / 消光，换来源不改出图代码 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkySample.kt` | 契约返回值, 面亮度, 红化通道, 消光, 任意单位 | 一条视线的采样结果（亮度 / 颜色 / A_V），描述契约的返回形状 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyTexture.kt` | 等距柱面, 包络, 分形噪声, 整数插值, 工作区 | 保留全尺寸像素，复用标准噪声和像素数组，2 倍放大用等价整数插值。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyTextureCache.kt` | 后台烘焙, 合并, 忙帧让步, 代际, 位图淘汰, 天图复用 | 后台获取星点权重与精确底图，根据代际发布待注册的完整位图。 |
| `app/src/main/java/com/spacetraveler/universe/NebulaSpectrum.kt` | 发射线, Hα, O III, S II, 高斯展宽, 连续谱, CIE 色度, 星云配色 | 星云的**显示色**：按发射线的波长与相对强度积分出 CIE 色度，而不是按类型手挑一个 tint。 |
| `app/src/test/java/com/spacetraveler/universe/NebulaSpectrumTest.kt` | 粉紫, 青绿, 血红, 蓝白, 色距, 归一化, 缓存, 顶点色, 回归锁 | 星云颜色（发射线谱 → CIE 色度）的回归锁。 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyTileColor.kt` | 烘色, 逐像素色度, 顶点色只给亮度, 共用格不烘色, 星团格, 星系格 | 图集里每一格**该是什么颜色**：把"形状"与"配色"接到同一份规则上。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySpectrum.kt` | 恒星族, 核球偏红, 旋臂偏蓝, HII 结, 4800K, 12000K, 老星, 年轻星, 单位亮度归一化 | 星系的**恒星族配色**：核球偏红、旋臂偏蓝、HII 结偏粉。 |
| `app/src/test/java/com/spacetraveler/testing/PngWriter.kt` | png 导出, 无 awt, 预览图, 共享测试设施, 单测写文件 | 单测共用：写 8 位 RGB PNG（不依赖 AWT），供预览测试导出图片 |
| `app/src/test/java/com/spacetraveler/testing/SurfaceImagePng.kt` | 窗面出图, T2-ARTIFACT, 像素差统计, 通道范围, 白像素遮空, artifacts/t2, 预览测试设施 | 单测共用：把 `SurfaceViewImage` 写成 PNG 并打印读数、算 A/B 逐通道差（编码仍走 `PngWriter`，不另写一份 PNG 实现） |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAtlasPreviewTest.kt` | 图集预览, 导出 png, 32 格, 环境变量开关, 人眼判据 | 把深空形态图集**用产品同一批纯函数**重演成一张 PNG，供人眼判断配色。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxySpectrumTest.kt` | 核球比旋臂红, 团块稀疏, 分项之和, 烘色判定, 椭圆整格同色, 回归锁 | 星系颜色（恒星族 → CIE 色度）的回归锁。 |
| `app/src/main/java/com/spacetraveler/star/AccretionRing.kt` | 吸积盘, 光子环, 阴影内部为零, 多普勒不对称, 板归一化半径, 盘面衰减 | 黑洞的**吸积盘亮环**强度函数：阴影内为 0、光子环压在光球轮廓（0.45）、环外盘面衰减 + 一侧更亮。 |
| `app/src/main/java/com/spacetraveler/universe/CenterBodySurface.kt` | 中心天体表面, 平滑高温面, 纯黑阴影, 圆面贴图配方, 光晕基色, 类型到表面 | 中心天体（恒星 / 中子星 / 黑洞）该画什么表面：光球（1024² 圆面贴图） / 平滑高温面 / 吸积盘阴影，以及光晕色。 |
| `app/src/test/java/com/spacetraveler/star/AccretionRingTest.kt` | 阴影无亮, 环压轮廓, 边界归零, 内亮外暗, 多普勒, 种子可复算, 回归锁 | 吸积盘形状的回归锁：黑洞不能变成"套了呼拉圈的灰盘"。 |
| `app/src/test/java/com/spacetraveler/universe/CenterBodySurfaceTest.kt` | 三类中心天体, 阴影中性, 阴影与盘温无关, 圆面贴图配方, 行星不走真球, 回归锁 | 中心天体表面参数的回归锁：不能画出"长着米粒的黑洞"或"会喷火的中子星"。 |
| `app/src/main/java/com/spacetraveler/navigation/SystemCruiseState.kt` | 超巡, 船位, AU, 积分, 主星 | 行星系内超巡语义船位（相对主星，AU） |
| `app/src/main/java/com/spacetraveler/navigation/SystemDeparture.kt` | 离开行星系, 撤场景门槛, 最外轨道四倍, 100AU 地板, 跃迁档一帧, 非有限读数 | 飞出这个行星系的判据：到主星距离超过 `max(最外轨道 × 4, 100 AU)` 即撤下窗外内容 |
| `app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt` | 船位, 半角, 方向, 黄道, 双精度球心, SkyToBodyFrame, 批量投影基, 相位基换算, 星向基, 体固转天球, 三轴旋转, 极区滚转, 伴星位置, 伴星球心, BUG-0436 | 由船位计算窗外 SkyBody 表与双精度球心；方向与姿态换算共用 `SkyToBodyFrame` 的三轴，避免方位符号和滚转不一致。单颗伴星与批量布局使用相同的双精度位置。 |
| `app/src/main/java/com/spacetraveler/navigation/SystemBodyOrbitProbe.kt` | 轨道探针, 锁定天体位置, 半长轴, 残差, 在轨道上, 偏离轨道, 多星跳过, 质量相当 | 锁定天体轨道探针（纯函数）：把画面用的位置（`SystemSkyFromCruise`）与行星系的半长轴对账，给残差 AU / 米与三档判定；中心天体与质量相当的多星系统跳过判定并说明原因 |
| `app/src/main/java/com/spacetraveler/universe/ArrivalBodyPreload.kt` | 预加载, 后台, 落点, 门控, Ready, 超时提升 Failed, 15 秒上限, 唯一状态出口 | 跃迁抵达前落点天体后台预加载；`Loading` 超 15 s 在 `stateOf()` 里提升为 `Failed` 并放行门 1 |
| `app/src/main/java/com/spacetraveler/warp/WarpExitBeacon.kt` | 信标, 光斑, 像素, 退出窗口 | 跃迁 10 秒窗口期目标信标时间线 |
| `app/src/test/java/com/spacetraveler/navigation/SystemCruiseStateTest.kt` | 超巡, 船位, 积分, 单测 | 系内超巡船位积分回归 |
| `app/src/test/java/com/spacetraveler/navigation/SystemDepartureTest.kt` | 撤场景门槛, 四倍轨道, 100AU 地板, 异常读数, 跃迁档一帧, 超巡一帧不撤 | 「飞出这个行星系」门槛的回归锁：门槛数值、地板、NaN 兜底，以及"跃迁档一帧就过门槛"的量级关系 |
| `app/src/test/java/com/spacetraveler/navigation/SystemSkyFromCruiseTest.kt` | 半角, 靠近, 单调, 行星与卫星, 向阳面, 背阳面, 主星方向 | 验证靠近主星时的半角变化和不同船位、天球朝向下行星与卫星的昼夜相位 |
| `app/src/test/java/com/spacetraveler/universe/ArrivalBodyPreloadTest.kt` | 预加载, 门控, Idle, 单测, 假时钟, 永不执行的线程池, 超时降级, 差 1 ms 不放行 | 后台预加载门控语义：无请求不开门、未超时保持 Loading、超时转 Failed 且放行、边界含上限本身 |
| `app/src/test/java/com/spacetraveler/warp/WarpExitBeaconTest.kt` | 信标, 半角, 亮度, 单测 | 退出信标进度→半角/亮度 |
| `app/src/main/java/com/spacetraveler/warp/WarpSkyHandoff.kt` | 换天, 团内虚空, 同星系, 预烘, 提交 | 选择团或星系目标并在白闪峰值交接对应天空。 |
| `app/src/test/java/com/spacetraveler/warp/WarpSkyHandoffTest.kt` | 换天, 窗口, impostor, 单测 | 天空交接：窗口提交与途中 impostor |
| `app/src/main/java/com/spacetraveler/universe/CelestialDepthCompression.kt` | 径向压缩, 角径保真, 超巡, 对数壳, nearLimit, 语义AU, 眼外钳制, 穿模, 保真上限, 接管阈值 | AU 语义距 → 舷窗渲染距+半径；大半角时钳制半径禁止眼进球内；给出球面代理的保角径上限（T2 接管点） |
| `app/src/test/java/com/spacetraveler/universe/CelestialDepthCompressionTest.kt` | 径向压缩, 角径, C1, 单调, 眼外钳制, 保真上限, 27.7 度, 角径回收, 单测 | 锁定压缩角径保真、近限导数连续与眼外钳制；保角径上限与超限后的角径回收 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceProximity.kt` | 逼停, 刷回, 强制退超巡, 亚光速, 表面间隙, 近域, 全体可降落, 干扰范围, 升档锁, 145 度, 半角, 回滞, 退出壳, 双精度刷回, 触地可达, 跃迁档也退, JUMP_SYSTEM, 逃逸锥, 背对天体, 60 度 | 近域语义球壳：穿模刷回、天体半角 72.5° 强制压到亚光速（任何高于亚光速的档，含跃迁）、退到 60° 才解锁升档；背对天体 60° 全角内放行升档；双精度入口供 5 m 级判定使用 |
| `app/src/main/java/com/spacetraveler/surface/EscapeConeGuide.kt` | 逃逸圈, 虚线圆, 干扰范围, 导航辅助线, 天球圆, 采样 | 干扰范围逃逸圈的纯几何：以背离天体方向为轴、半角 30° 的虚线圆采样（128 段、2 开 2 空） |
| `app/src/test/java/com/spacetraveler/surface/EscapeConeGuideTest.kt` | 逃逸圈, 虚线, 角半径, 采样, 单测 | 虚线圈几何锁：所有采样落在给定角半径上、段数 64、退化轴不抛异常 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceProximityTest.kt` | 逼停, 刷回, 强制退超巡, 表面间隙, 跃迁档也退, 干扰压档, 单测 | 近域逼停 / 强制降档 / 刷回行为锁；干扰时非亚光速档必须压下来 |
| `app/src/main/java/com/spacetraveler/math/MutableLinearRgb.kt` | 可变色, 线性 rgb, 逐纹素输出, 复用容器 | 逐纹素着色循环里的可变线性 RGB 容器（避免每个像素新建对象） |
| `app/src/main/java/com/spacetraveler/math/MutableVec3.kt` | 可变向量, 三个 double, 复用载体, 避免分配 | 热循环里"函数要返回三个 double"时的复用载体（避免每次分配） |
| `app/src/main/java/com/spacetraveler/star/PhotosphereSurfacePainter.kt` | 恒星光球, t2 曲壳, 临边昏暗, 带限米粒, 不画黑子 | T2 曲壳带的恒星光球着色器：贴近恒星时窗外是一整片光球 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SurfaceViewAdapter.kt` | t2 适配层, 单位四边形, 贴图上传, 后台建贴图, Bitmap 与 TextureResource 拆分, 换贴图先挂再关, 逐窗不透明度, 跨带淡入, 显存泄漏 | 把一张 `SurfaceViewImage` 变成场景里的一块四边形（单位网格 + 换贴图）；`slot.setOpacity` 用基色 alpha 做跨带淡入；`surfaceViewBitmapOf` 与 `createSurfaceViewTextureFromBitmap` 分开，后者可在后台线程调（KB C50） |
| `app/src/main/java/com/spacetraveler/surface/GasGiantSurfacePainter.kt` | 气巨冰巨, t2 曲壳, 光谱海, 云墙, 贴身云团, 本地 ENU 基, 涟漪, 距离雾, skyColorInto 恒真, 看天不透明, 零分配, GasGiantSeaSkin, BUG-0175 | T2 曲壳带的气巨 / 冰巨着色器：**画面全部委托** `atmosphere/GasGiantSeaSkin`（光谱海 + 云墙 + 贴身云团），本文件只做「窗面射线 → 本地 ENU 坐标 → 取色」；地平线以上恒不透明，不再用地球蓝天 |
| `app/src/main/java/com/spacetraveler/surface/PlanetSurfaceView.kt` | 表面着色器选择, 岩质, 气巨, 一颗行星 | 一颗行星在 T2 曲壳带里该用哪种表面着色器 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceView.kt` | 窗面位姿, stage 坐标, 米, 中心方向, 天球帧, 天空填充, 地平线以上, 未命中即天空, cosψ, 抗锯齿, 覆盖率羽化, 可见性判据, 行分片, SliceJob, 冻结快照, 分帧推进, 羽化推迟 | 一扇舷窗在 Stage 坐标里的平面位姿（米）、射线–球面求交、"未命中地面就交回着色器填天空"的契约，以及地 / 天边界的两阶段抗锯齿；光栅化可按行**分帧推进**（`SliceJob`，8 片/扇），冻结几何以保拼起来不错位 |
| `app/src/main/java/com/spacetraveler/surface/TerrainSurfacePainter.kt` | 岩质冰质, t2 曲壳, 命中点着色, celestial 色板, FastNoiseLite 近景, AtmosphericSky, 法线权重门槛, 零点一五, 海平面覆盖, seaLevel01Override, 真实底色, 反照率优先, 海面不乘细节, 体积云, cloudScratch, 逐纹素零分配 | T2 岩质/冰质着色：高度场 + 近景 albedo + 太阳盘/散射/云天空；`detailWeight < 0.15` 时不算法线（80° 半角下只差约 1.7° 光照）；**地形途径声明 `seaLevel01Override` 时覆盖色板海平面**（只改颜色分类、不改高度）；云由 `GpuCloudMarch.compositeVolumeInto` 逐纹素行进合成，`cloudScratch` 复用保证零分配 |
| `app/src/main/java/com/spacetraveler/universe/SkyFrameGeometry.kt` | 天球帧换算, 唯一换算处, 天体摆位, 窗面反变换, 转向不自转 | 天球坐标 ↔ Stage 坐标的唯一换算处：天体摆位与 T2 窗面投影都走这里 |
| `app/src/test/java/com/spacetraveler/math/SeededNoiseScalarTest.kt` | 标量重载, 向量重载, 逐位相同, 事实锁, 八角点共享乘法 | 标量重载、向量重载与 `value3` 八角点共享坐标乘法三条路径都必须逐位相同的事实锁 |
| `app/src/test/java/com/spacetraveler/star/PhotosphereSurfacePainterTest.kt` | 临边昏暗, 带限米粒, 边界, 事实锁 | 恒星光球着色器的临边昏暗与带限米粒事实锁 |
| `app/src/test/java/com/spacetraveler/surface/GasGiantSurfacePainterTest.kt` | 逐通道等于 seaColorInto, 远处吃成云墙, 贴近液面仍有色阶, 抬头必填, 无大气保持透明, 可复现, 颜色在范围内, 接线锁 | `GasGiantSurfacePainter` 与 `GasGiantSeaSkin` 的**同源锁**：命中颜色逐通道相等、远处等于云墙色、无大气不填（8 例） |
| `app/src/test/java/com/spacetraveler/surface/GasGiantSkyFillTest.kt` | 气巨看天, 零覆盖整窗不透明, 12 个方向亮度有差, 无大气保持透明, BUG-0175 回归锁 | **气巨 / 冰巨的地平线以上填充锁**（BUG-0175）：0% 覆盖时 32×24 全不透明、12 个方向亮度有差且都不黑、无大气天体必须返回 `false` 保持透明 |
| `app/src/test/java/com/spacetraveler/surface/IceGiantSurfacePainterTest.kt` | 冰巨预设, 青蓝主导, 条带几何, 球面代理更蓝, 云顶禁位移, 事实锁 | 冰巨（天王星/海王星）着色锁：映射 `ICE_GIANT` 预设且仍是 `SurfaceKind.GAS`、色板 `蓝≥绿≥红`、同方向球面代理蓝主导（气巨暖主导方向相反）、视觉档 `CLOUD_DECK` 禁位移 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceRaycastTest.kt` | 射线求交, 平均球面, 屏幕角转地表角, 事实锁 | 射线与平均球面求交、屏幕角 → 地表角换算的几何事实锁 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceContactTest.kt` | 悬停距离, 穿地, 扫掠, 双精度, 1au 抖动, 水平不误报 | 接触判定行为锁：5 m 悬停、下穿可捕获、横向不误报、1 AU 处 6 m 可分辨 |
| `app/src/test/java/com/spacetraveler/surface/FlatPseudoHeightFieldTest.kt` | 平坦伪高度场, 气巨可降落, 流体层顶落点 READY, heightM 恒 0, 接触面半径, 不许有大陆层, 不采 DEM, 悬停高度 1234 m | **平坦伪高度场的事实锁**（P2-B7 / 缺口 #28）：非岩质天体（气巨 / 冰巨 / 恒星 / 黑洞）的接触面 `heightM` / `contactHeightM` / `continentHeightM` 恒 0、落点判定恒 `READY`（倾角 0°、起伏 0 m）、`离地 = 球心距 − 接触面半径`、不声明真实高程与反照率（T3 不许去采不存在的 DEM）；破掉的形态是「气巨航点到站被拒绝降落」或「流体层顶凭空长出山坡」 |
| `app/src/test/java/com/spacetraveler/surface/LandingHoldTest.kt` | 着陆锁存, 停不住, 起飞条件, 背对天体, 杆位门槛, 状态迁移 | 着陆保持状态机的行为锁：触地锁存、锁存期间不动、只有背对 + 杆位过线才解锁 |
| `app/src/test/java/com/spacetraveler/surface/TerrainSkyFillTest.kt` | 地平线以上, 天空填充, 方向性, 无大气透明, 上下半划分 | 贴地窗口地/天划分锁：上半填 AtmosphericSky、无大气透明、太阳方位更亮 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewAllocationTest.kt` | 每帧分配, 字节上限, 光栅化, 性能契约 | T2 光栅化每帧临时分配的上限（字节） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewPreviewTest.kt` | 离线预览, 导出 png, 真实输出, 人眼判据 | T2 窗面投影的离线预览：把光栅化的真实输出写成 PNG |
| `app/src/test/java/com/spacetraveler/surface/LandformPreviewTest.kt` | 地貌出图, 同机位 A/B, 叠不叠地貌, 机位按窗内起伏挑, 阈值梯度, 2500 m 差两级, 300 km 基本看不出, 重复渲染逐像素相同 | 地貌的离线出图 A/B：同一机位只差"叠不叠地貌"，把 2500 m / 300 km 两张图写到 `artifacts/t2/` 并给出阈值梯度读数（T2 不位移几何 ⇒ 只走色带） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewRasterizerTest.kt` | 窗面到射线, 贴图取样, 验收事实锁, 分片逐像素一致, 未完成不收尾, 退化摆位 | 窗面 → 射线 → 贴图像素这条链的验收事实锁；并锁住分片渲染与整幅渲染**逐像素一致**（防止行游标错位 / 漏片 / 羽化读半幅掩码） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewSliceBudgetTest.kt` | 分片截止, 一帧预算上界, 至少一行, 按行判截止, 不传截止画完整幅, 44 ms 尖峰, 6 ms 重标 | 锁"预算是一帧的上界而不是开始下一片的判据"：截止已过时每次只推一行（不可被单片突破、也不会不推进），不传截止时一次画完整幅；只判推进行数不判墙钟 |
| `app/src/test/java/com/spacetraveler/surface/TerrainBandLimitTest.kt` | 带限采样, 纹素高度, 细节层, 不混叠 | 高度场带限采样的契约（按纹素取高、细节层不乱叠） |
| `app/src/test/java/com/spacetraveler/surface/TerrainScalarOverloadTest.kt` | 标量重载, 向量重载, 同一个数, 事实锁 | 高度场标量重载与向量重载必须给出同一个数的事实锁 |
| `app/src/test/java/com/spacetraveler/universe/SkyFrameGeometryTest.kt` | 转向天体移位, 距离角径不变, 窗面反变换, 回归锁 | 天球坐标 ↔ Stage 坐标的行为验收（BDD 场景 + 回归锁） |
| `app/src/test/java/com/spacetraveler/surface/HorizonAntialiasTest.kt` | 抗锯齿, 台阶, 覆盖率, 部分 alpha, 天地分界, 不整体变糊, 直跳 | 抗锯齿行为锁：临边出现覆盖率 alpha、全命中窗口不被改、列内没有 0↔255 直跳 |
| `app/src/main/java/com/spacetraveler/surface/AtmosphericSky.kt` | 太阳盘, Rayleigh, Mie, 卷云, 积云, 曝光 tonemap, opengl_sky, Nishita, 大气剖面, 标高衰减, 尘霾亮度, 逐天体天空 | 贴地天空色：太阳盘 + 方向性散射 + 云层（opengl_sky MIT 移植，CPU）；逐天体参数走 `AtmosphereProfile`（标高 / 光学厚度 / 云量），低仰角的额外尘埃同时**加亮度**与染色 |
| `app/src/test/java/com/spacetraveler/surface/AtmosphericSkyProfileTest.kt` | 地平线冷暖, R−B, 地球偏蓝, 火星奶油色, 60 km 变暗, 无大气不给蓝天, 云顶更亮更黄 | 逐天体大气接进天空后的画面事实锁：地球 `R−B=−0.170` / 火星 `+0.230`、60 km 亮度为地面 1/300、无大气档深空底 |
| `app/src/main/java/com/spacetraveler/surface/NearSurfaceDetail.kt` | FastNoiseLite, 域扭曲, Ridged, albedo 乘数, 带限淡出, 近景纹理 | 近景地表 albedo 调制：只改颜色不改高度（ADR-0002 开源噪声底） |
| `app/src/test/java/com/spacetraveler/surface/AtmosphericSkyTest.kt` | 太阳盘更亮, 地平线更亮, 有限非负, 方向性 | 贴地天空：对准太阳更亮、地平线亮于天顶、无 NaN |
| `app/src/test/java/com/spacetraveler/surface/NearSurfaceDetailTest.kt` | 同种子可复现, 远距淡出, 近距对比, FastNoiseLite | 近景 albedo 事实锁：可复现、远距→1、近距有对比 |
| `app/src/test/java/com/spacetraveler/hud/HudPanelSpecTest.kt` | 右前上方, 水平面方位, 正交基, 正上不出 NaN, 帧率无关阻尼 | 面板摆位与跟随阻尼锁：方位 / 距离 / 正交 / 阻尼与帧率无关 |
| `app/src/test/java/com/spacetraveler/hud/HudSnapshotTest.kt` | 恒 5 行, 缺数据破折号, 告警色, 逃逸锥两态, 停靠读数, 星表距离, 锁定优先 | 面板内容锁：行数不变、缺失写 `—`、干扰转告警色 |
| `app/src/test/java/com/spacetraveler/navigation/NavigationListTest.kt` | 行序照抄, 只按 id 判锁定, 换系统不误锁, 距离文本分档, 已停靠读数 | 导航页行数据锁：顺序 / 锁定判据 / 距离文本 |
| `app/src/test/java/com/spacetraveler/hud/HudPanelGazeTest.kt` | 射线求交, 背对不命中, 贴脸放弃, 停留 0.6s, 抓取 0.3s, 宽限 0.12s | 注视几何与两个停留状态机的单测（锁定 / 滑块抓取） |
| `app/src/test/java/com/spacetraveler/hud/GrabUnlockHintTest.kt` | 解锁提示, 手旁偏移, 视点移动, 面向玩家 | 检查视点移动时解锁文字留在拳头旁并朝向眼睛。 |
| `app/src/test/java/com/spacetraveler/hud/HudInventoryActivationTest.kt` | hud-4, 停留, 点击, 布置模式, 虚影, 免疫窗, 二次翻转, BUG-0267 | 物品行激活判定的 12 例锁：停留只收起、未放出的行停留不动作、点击才进布置、免疫窗挡同帧 / 双击 / 重计 |
| `app/src/test/java/com/spacetraveler/hud/HudPanelLayoutTest.kt` | 恒 5 行, 滑块带 32px, 3 行行星, 边界留白, 命中不越界 | 面板排版（基础行 / 滑块 / 行星区）与命中判定的单测 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckContentTest.kt` | 类型化页面, 位置页码, 蛇形航线, 每行 5 格, 缺级横线, 锁定按钮, 物品清单, 语境切换 | 四页内容的锁：占位符、蛇形航线格位、锁定按钮矩形、物品清单随语境切换 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckInputTest.kt` | 抓球停留, 拖动幂等, 每槽位 5 秒, 单屏展开, 点击语义, 偏移进命中, 光标角直径, 落点换回世界点 | 抓球 / 每槽位展开与 5 s 收起 / 点击语义 / 光标摆位 / 仰角偏移命中的状态机锁 |
| `app/src/test/java/com/spacetraveler/hud/HudAutoOrientTest.kt` | 自动朝向锁, 边界内不动, 1 秒闸门, 90 度每秒, 追平即停, 再次触发, 手动不写, 跨正负 180 度 | 自动朝向状态机的回归锁：闸门、角速度、追平判据、重新触发与手动模式不写值 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckSpecTest.kt` | 槽位角度, 中央净空, 贴图比例派生, 球角直径, 球跟整组, 拖动仰角上限, 折回 ±180° | 四面板几何锁：角度、净空、贴图比例派生、球尺寸与球跟整组 / 拖动摆位、角度折回 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckPortalTest.kt` | 收起飞入, 伸出先亮线, 收起无光效, 左右镜像, 外缘钉门框, UV 窗口, 重复触发不重置, 反向连续, 13 例 | 传送门动画锁：阶段时间轴、裁剪几何、竖线颜色、光效只属伸出、重复触发幂等、中途反向不跳变（BUG-0028） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereMesh.kt` | 球面条带, 单位球顶点, 顶点色当亮度, 不碰材质, 索引缓冲 | 导航球的网格生成：球面条带与单位球包围盒（只产 `MeshModel`，不碰实体；标定物已改走 GLB 实体，这里不再生成） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereRig.kt` | 三个实体, 准星跟 Δ, 圈按 R, 加色混合, 缩放吃半径, 可见性门, 锚点 GLB 异步加载 | 导航球面 + 锚点模型的实体层（碰 SDK 的地方之一，另一个是 `ShipAnchorModel`）；准星 / 模型写 `modelAttitude`，逃逸圈写 `skyRotation`；锚点模型在 `attach` 时异步加载、`close` 时释放 |
| `app/src/main/java/com/spacetraveler/navsphere/NavAnchorPose.kt` | 飞船锚点, 标定, 6DoF 拖动, 径向距离, 最小旋转, 松手门限 | 飞船锚点（标定物）的位姿与抓握状态机（纯逻辑，可单测） |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereGeometry.kt` | 准星顶点, 虚线圆采样, 中空夹角, 船头在锥内, 三轴角度换算, NaN 兜底, 虚线占空比, 每周期开 2 空 2 | 导航球面上线条的纯几何：准星、逃逸圈（虚实节奏与天球一致）、姿态读数与对齐判定 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereSpec.kt` | 角宽不变, 单位球弦长, 半径钳位, 抓握容差, 球面字号换算, 默认 5 米, 准星 0.15 度 | 第三层虚拟数据的尺寸参数与"角径 ↔ 物理尺寸"换算 |
| `app/src/main/java/com/spacetraveler/settings/NavSphereSettings.kt` | 球半径持久化, 0.5–6 米, 步长吸附, 标定物显隐, 与平板同一条写路径, 默认值版本迁移 | 导航球面的玩家设置：球半径与标定物可见性；默认值变更靠版本键落地，旧安装的旧半径不会顶掉新默认值 |
| `app/src/test/java/com/spacetraveler/navsphere/NavAnchorPoseTest.kt` | 松手后不抓回, 指针离开才重抓, 径向距离不变, 刚体旋转, 追丢不松手, 12 例 | 抓握状态机锁：抓取判据、松手门限、拖动律与刚体性 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereGeometryTest.kt` | 四条臂, 中空夹角, 角宽守恒, 圈落点, 退化轴不 NaN, 角度互逆, 默认 5 米, 准星收细, 占空比, 14 例 | 导航球面几何锁：准星形状、角宽与半径无关、逃逸圈与姿态换算、默认半径、准星尺寸、每周期开段数（BUG-0029） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSpherePortalLayer.kt` | 窗外侧, 每扇窗一份, 球心减窗心, 共用网格材质, 窗挪就跟着挪, 可见性去重, 圈按 R | 导航球在每扇舷窗 Portal 世界里的那一份：让超出房间的球面线条透过舷窗可见，共用房间侧的网格与材质；逃逸圈同样按 `skyRotation` 摆 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereRenderState.kt` | 一帧的态, 半径, 舱室标定, 天球旋转, 圈轴, 圈在锥内, 线条总开关, 两端同源, 两类信息两个旋转 | 一帧导航球要画成什么样（只含渲染需要的东西，不含"谁写它"）：准星用 `modelAttitude`（Δ），世界标记用 `skyRotation`（R）；房间侧与窗外侧读同一份 |
| `app/src/main/java/com/spacetraveler/universe/adapter/UniverseWorldDecorator.kt` | 舷窗世界建好就回调, 挂实体, 注销, undecorate, 不反向依赖, 后建的世界补挂 | 「宇宙世界的附加层」：每建好一个舷窗 Portal 世界就往里挂一次实体、世界被删时对称注销，让舷窗模块不认识具体功能层（BUG-0027） |
| `app/src/test/java/com/spacetraveler/window/render/PortholeFaceSideTest.kt` | 视线侧, 消抖 2 cm, 抖动序列, 边界归属, 房间侧, 背面玻璃, 5 例 | 舷窗"从哪一侧看"的判定契约（纯函数）：按法线符号分侧、窗面附近抖动不换侧、越过消抖带必须换、回程对称 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeBuildQueueTest.kt` | 分帧建窗单测, 先进先出, 同 id 最新, 只留存活, 删窗不再建, 快速换墙 | 7 条队列回归，含首次绘制前移动与失效记录淘汰（BUG-0049、BUG-0414） |
| `app/src/test/java/com/spacetraveler/window/render/WindowMeshTransferTest.kt` | 回舱网格单测, 几何变动, 绕序, 通道, 写入失败, 压力回收 | 验证几何快照、通道匹配、独占交接、写入失败与迟到资源只释放一次。 |
| `app/src/test/java/com/spacetraveler/window/render/InitialWindowMeshesTest.kt` | 首窗单测, 连续轮询, 样式变更, 锚点, 销毁, 半成品回收 | 检查未完成时轮询不会等待，过期任务与部分创建失败会释放资源，接收时使用完整几何。 |
| `app/src/test/java/com/spacetraveler/porthole/DynamicSkyMeshTest.kt` | 遮罩色序, 颜色打包, RGBA8 | 校验红移和蓝移的通道顺序与不透明度。 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeFaceMaterialKeyTest.kt` | 材质键, 缓存键, 星空键, 玻璃键, 背面, 离墙, 虚拟, 回程不恢复, 休眠键, 4 例 | 窗面材质键的映射锁（纯函数）：房间侧与背面必须算出不同键、背面与离墙共用玻璃键、离墙键与观察侧无关、休眠键等于玻璃键且不等于活跃键（BUG-0030） |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereLayerVisibilityTest.kt` | hud hide, 锚点模型, 可见性, 门控, reticle, escapeRing, 圈的四元数等于天球旋转 | 导航球三层可见性门控的锁（BUG-0025）：`hud hide` 不能藏锚点模型；圈必须按 `skyRotation` 摆（BUG-0034） |
| `app/src/test/java/com/spacetraveler/navigation/StarDustLengthTableTest.kt` | 长度档, 五档等距, 三分之一, 升档加一阶, 概率单调, 分位比例, 档内对数, 非法输入 | 星尘长度阶梯表的锁：亚光速 5 档必须 0.30 m、每升一档 +0.30 m、1 档是星点、概率随速度单调且不退化、分位抽样比例误差 <1% |
| `app/src/test/java/com/spacetraveler/navigation/StarDustDirectionSenseTest.kt` | 方向感锁, L1, L2, L3, 残转轴, 同轴同号, BUG-0039 | 复现 #3 强制锁：叉积符号 / 残转轴=`−Δω̂` / 星尘与星空同向 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustForwardVisibilityTest.kt` | 纯前进, 光条数, 裁剪球, BUG-0040 | 纯前进 ≥2 s 前窗光条不得塌缩 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRealRoomForwardVisibilityTest.kt` | 真实房间, 窗距, 走廊远端, BUG-0041, 视锥, 每条都在孔径内 | 真实房间尺度：整墙窗条数 ≥ 预算、4.58 m 外 0.5 m 舷窗拿到下限 40、每条头端都在孔径视锥内 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustAperture.kt` | 孔径视锥, 立体角, 球面度, 条数预算, 密度, Van Oosterom, 眼到窗面, 矩形近似, 视锥内重生, 贴玻璃, 离眼半径上限, 深度带, 斜视放大, `depthBandM`, `maxRadiusM` | 一扇舷窗对当前眼睛张开的四棱锥：立体角解析式 → 条数预算 → 视锥判定（深度带 + 离眼半径上限）→ 视锥内均匀采样 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustApertureTest.kt` | 立体角, 解析解对表, 距离平方, 偏轴, 贴脸, 背面, 预算单调, 上下限, 视锥判据, 重生点活锁 | 孔径与预算的纯函数锁：Ω 对解析解、1/d²、偏轴衰减、预算夹紧与单调、只收穿孔射线、重生点必在自身视锥内 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustObliqueApertureTest.kt` | 斜视, 贴墙, 小舷窗, 小角度, 看不到星尘, 半径上限, 包围盒越界, 绕窗移动, BUG-0042 | 斜视小舷窗的结构性回归锁：49 眼位不空、头部在孔径视锥内、离眼 ≤ 8.5 m、包围盒半跨不发散、正视风挡预算不变、远窗硬边界 |
| `app/src/main/java/com/spacetraveler/navsphere/NavTargetMarking.kt` | 目标标记, 权重, 角度项, 距离项, 对数归一, 强锁 21, 六档亮度, 并列按 id, 可见区不画箭头, 正后方指正上方, 光点距离档 | 目标标记的**纯逻辑**：天球方向 → 船体方向，角距 / 方位角，三项权重与分档，光点距离亮度档（不 import SDK，可直接单测） |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereTargetGeometry.kt` | 指向箭头三角, 球面弧长反解方位, 光圈加内盘, 顶点色当亮度, 可见范围预览圆, 单位球占位细带, 半宽除 sin 仍是度 | 目标标记的**几何**：箭头（船体坐标、环带）、光点（天球坐标、光圈 + 内盘）、可见范围预览圆（绕船头的圆），全部带顶点色 |
| `app/src/main/java/com/spacetraveler/tablet/settings/SettingSlider.kt` | 面板滑块, 连续量, 步长吸附, 按下即预览, 松手结束, 自绘轨道与把手, 绕开系统 slop | 设置页的滑条：按值域与步长吸附，`onDragStateChange` 让调用方在"按住"期间显示预览 |
| `app/src/test/java/com/spacetraveler/navsphere/NavTargetMarkingTest.kt` | 权重三项, 并列同档, 前五档凑满, 第六档 3/5, 可见半角边界, 正后方 178 度, 光点六档, 20 例 | 目标标记逻辑锁：权重公式、`1,2,2,2,3` 分档例子、可见范围判定、正后方退化、光点距离档 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereTargetGeometryTest.kt` | 箭头在环带内, 尖端朝外, 宽窄与方位无关, 第六档缩 0.6, 光点外径贴合准星中空, 第六档无内盘, 预览圆极角等于半角, 14 例 | 目标标记几何锁：箭头落在 3.2–5.2° 环带、尺寸档位、光点外圈与内盘半径、预览圆半径等于可见半角 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereTargetReadout.kt` | 锁定读数, 简名, 剩余距离, 只有锁定才显示, 目标自身那一级, 准星右侧 | 锁定读数的**纯逻辑**：由当前锁定目标组装两行内容（简名 / 距离），并决定"没有锁定就没有读数" |
| `app/src/test/java/com/spacetraveler/navsphere/NavTargetReadoutTest.kt` | 未锁定不显示, 简名是叶子, 距离换行, 名字闸, 准星始终显示, 7 例 | 锁定读数逻辑锁：可见性只认"有锁定目标 + 层总开关"、简名不带父级路径、距离独立成行 |
| `app/src/test/java/com/spacetraveler/navsphere/NavWarpHintTest.kt` | 准备只在圈外, 进圈就不提示, 充能剩余向上取整, 两态互斥, 对齐不提示, 跃迁过程隐藏, 无锁定隐藏, 停靠隐藏, 地表接近隐藏, 覆层隐藏, 12 例 | 准星下方提示两态判定的锁：出现条件、`x` 的口径（充能剩余）、五类不显示情况、参数注入可测 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavTargetReadoutQuad.kt` | 锁定读数面片, 准星同一父根, 异步换贴图, 名字闸, 不测深度, 角宽守恒 | 锁定读数的**实体层**：面片挂在准星同一父根下，贴图后台建好再换绑，名字对不上就先不显示 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavTargetReadoutRasterizer.kt` | 两行光栅化, 缩字号放得下, 尾部省略, 同色相压暗, 512x160 | 把锁定读数画成一张贴图（Android 图形，只在后台线程调用，不碰 ECS） |
| `app/src/main/java/com/spacetraveler/navsphere/NavWarpHint.kt` | 跃迁准备, 跃迁升级, 充能剩余秒, 准星圈五点二度, 两态互斥, 跃迁过程隐藏, 停靠与地表接近隐藏, 纯函数 | 准星下方提示的**两态判定**：有锁定 + 巡航档 + 目标在 5.2° 圈外 → `跃迁准备`；充能 3 s 中 → `跃迁升级 x 秒`（`x` = 充能剩余，向上取整）；`TRANSIT` / 对齐 / 无锁定 / 停靠都隐藏 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavWarpHintQuad.kt` | 准星下方, 上边缘二点六度, 角宽五度, 角高一点四度, 异步贴图, 先建后绑, 不测深度, 可见性门 | 提示块的实体层：面片挂在准星同一父根下、局部基在单位球上算一次，贴图后台建好再换绑 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavWarpHintRasterizer.kt` | 单行居中, 常量色, 黑底贴图, 512x144, 不碰 ECS | 把提示文字画成一张贴图（Android 图形，只在后台线程调用） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/VisibilityGate.kt` | 幂等可见性, 值没变不碰 ECS, 写整棵子树, 显隐去重 | 实体可见性的幂等写入：准星 / 逃逸圈 / 目标标记 / 锁定读数共用，避免每帧重绑渲染资源 |
| `app/src/main/java/com/spacetraveler/navsphere/RibbonRefreshPolicy.kt` | 换页判定, 空集只隐藏, 不换网格, 方位与已烘值比, 0.75 度, 最短差值, 接缝, 光点距离档 | 球面细带网格的**换页判定**（箭头 / 光点 / 可见范围预览圆共用）：空集只 `HIDE`、方位与"已烘进网格的真实值"比、±180° 按最短差值归一（BUG-0047） |
| `app/src/test/java/com/spacetraveler/navsphere/RibbonRefreshPolicyTest.kt` | 空集零重建, 抖动不重建, 0.74 度, 接缝取最短, 距离档变化, 18 例 | 换页判定的锁（BUG-0047）：空集永不产生网格替换、0.74° 抖动不重建、接缝两侧按最短差值、光点只在距离档变时重建 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/ShipAnchorModel.kt` | 异步加载, loadSuspend, asset 协议, 等比缩放, 子树显隐, glTF 网格在子节点, 释放 destroy, 降级不抛 | 锚点模型的 **GLB 资源层**：`loadSuspend` 异步加载、缩放 / 位姿写入、整棵子树显隐、销毁释放（失败只打日志，球面照旧） |
| `app/src/main/java/com/spacetraveler/navsphere/ShipAnchorModelSpec.kt` | 长度轴 +X, 机头在哪端, 右乘 Ry90, 等比 0.095, 9.5 cm 口径, 减半即体积 1/8, 资产事实要重量 | 锚点模型（`assets/starship/shipfly.glb`）的**尺度与朝向**规格：资产 `+X` 机头 → 船体 `−Z` 的修正角、1 m → 9.5 cm 的等比缩放，纯数学不碰 SDK |
| `app/src/test/java/com/spacetraveler/navsphere/ShipAnchorModelSpecTest.kt` | 机头朝前, +Y 不变, 任意复合姿态同源, 缩放后 9.5 cm, 减半体积 1/8, 6 例 | 锚点模型朝向与尺度的锁：`Δ·Ry·(+X)` 必须等于 `Δ·(−Z)`、复合同态、缩放后全长 9.5 cm、体积按 scale³ 走 |
| `app/src/main/java/com/spacetraveler/settings/FoveationSettings.kt` | 注视分区开关, 注视区半角 5–30 度, 步长 0.5, 默认关, 先吸附再钳制, 眼动 15↔12 度, 与调试同一条写路径, 持久化 | 分级渲染的玩家设置：注视分区开关（默认关）与注视区半角 P/2；眼动可用时只把"仍是 15° 默认值"的降到 12° |
| `app/src/main/java/com/spacetraveler/window/activity/GazeDirectionSmoother.kt` | 注视方向, 一阶低通, 200 毫秒, 按角度插值, 角速度均匀, 帧卡顿吸附, 坏输入不污染历史 | 注视方向平滑器（纯逻辑）：`α = 1 − e^(−dt/τ)`，按 slerp 转 `α × 夹角`，`α ≥ 0.99` 直接吸附 |
| `app/src/test/java/com/spacetraveler/settings/FoveationSettingsTest.kt` | 半角吸附, 0.5 度网格, 5–30 钳制, 非有限值兜底, 纯函数 | 注视区半角吸附与钳制的锁（`FoveationSettings` 里唯一能脱离 Android 测的部分） |
| `app/src/test/java/com/spacetraveler/window/activity/GazeDirectionSmootherTest.kt` | 200 毫秒走完 63, 按角度均匀, 帧卡顿吸附, 首帧吸附, 抖动抑制, 退化向量 | 注视方向平滑器的锁：阶跃响应与 `1−e^(−t/τ)` 一致、nlerp 那版走不到 63% 的回归、退化输入不被放大 |
| `app/src/test/java/com/spacetraveler/window/activity/WorldContentTierGateTest.kt` | 停留 1 秒才降, A 档当帧回 FULL, 重新数停留, 时钟回拨, 全休眠不降, 无外周不降, 无 A 无 B 也不降 | 世界内容档的门控锁：降档要连续 1.0 s、恢复是当帧、停留计时被打断要重数、坏时钟不降档 |
| `app/src/test/java/com/spacetraveler/universe/StarPointMagnitudeLimitTest.kt` | 星等限额 4.0, 顶点数更少, 全量与轻量不相等, 亮度不丢 | 星点限额的锁：限额 4.0 的顶点数必须严格少于 5.0（降档真的少画了东西，不是换了个空网格） |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRigWindowIdentityTest.kt` | 逐窗状态按 id 对齐, 删窗后计数串窗, 同下标换窗, 新窗立刻标脏, 顺序不变不重置 | 星尘逐窗状态的归属锁：删掉中间那扇窗 / 同下标换窗 / 列表顺序不变三种情况下，时钟、脏标记与烘焙计数必须跟着 `windowId` 走 |
| `app/src/test/java/com/spacetraveler/universe/SurfaceRasterThrottleTest.kt` | 曲壳带抽帧判据, 休眠整扇跳过, 首帧必画, 外周双判据, 注视 200 毫秒 | 曲壳带窗面逐窗判据的锁：C 档整扇不画、没贴图必画、外周时间与隔帧并联、注视档按最小间隔 |
| `app/src/test/java/com/spacetraveler/window/activity/WorldContentTierVisibilityTest.kt` | 星点可见性判定, 两套星点不同时可见, 限额层未就绪, 虚空档三层全关, 幂等收敛 | 世界内容档的可见性锁：四档组合（FULL / LIGHT 就绪 / LIGHT 未就绪 / 虚空）＋「两套星点永远不同时可见」的全组合断言 |
| `app/src/test/java/com/spacetraveler/window/activity/WindowActivityEyeTrustTest.kt` | 眼位不可信, 兜底眼位, 零值占位, 不判档, 全 A 档, 默认可信, gazeCount 等于窗数 | 眼位可信闸门的锁：不可信时必须整条停用判档（宁可全 A 档也不关 Portal）；`WindowActivitySummary` 不传该字段时仍视为可信；不可信时 `gazeCount` = 窗数（世界内容档当帧回 FULL） |
| `app/src/main/java/com/spacetraveler/window/activity/EyeTrustGate.kt` | 恢复防抖 0.4 秒, 下降沿立即, 三态, 单帧毛刺, 时钟回拨重数, 零分配纯逻辑 | 判档前的眼位可信闸门：不可信立即停判，恢复判档要连续可信满 0.4 s（中途一帧不可信就重新数满）；初值保守，首次可信也要数满 |
| `app/src/test/java/com/spacetraveler/window/activity/EyeTrustGateTest.kt` | 首帧可信也数满, 下降沿不等, 毛刺重数, 稳态不掉档, 时钟回拨, NaN 时钟, 复位, 时长可注入 | 眼位闸门不对称防抖的锁：两个方向的延迟必须相反（下降沿 0 延迟、上升沿数满），写反了不会崩只会偶发闪一下，所以两个方向都单独钉住 |
| `app/src/main/java/com/spacetraveler/navigation/OrbitRingRefresh.kt` | 轨道线重建, 相对位移千分之零点五, 锁定行星变化, 绝对阈值不成立, 逐条账本, 每帧八条太贵, 帧数下限四帧, 低帧率不再每帧重建 | 轨道线**要不要重建**的唯一判据：船位相对位移超过一个像素对应的比例**且**距上次重建满 4 帧（换锁定绕开帧门控），才重建；时间/位移判据在低帧率下会恒真，必须并联帧数下限（BUG-0065）；判定与记账在同一方法里，调用方不许提前记账 |
| `app/src/main/java/com/spacetraveler/navigation/SolarSystemOpening.kt` | 开局位置, 轨道外侧, 黄道面上方七十AU, 水平半径七十AU, 船头朝太阳, 绕太阳的椭圆, 海王星外侧, 确定性相位 | 开局摆位：太阳系里、水平半径 70 AU（海王星轨道外侧）、黄道面上方 70 AU、船头朝太阳。八条轨道从这里看是绕太阳的闭合曲线，并且穿过各自的行星 |
| `app/src/main/java/com/spacetraveler/navigation/SystemOrbitRings.kt` | 实景, 行星轨道, 卫星轨道, 母星中心, 半宽, 锁定色, 尘带 | 投影闭合轨道和共面尘带，卫星使用母星中心及与行星同色的半宽轨道。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/OrbitRingMesh.kt` | 轨道线, 接点共享, 切向偏移, 常量角宽, 锁定, 六组, 动态顶点缓冲, 空组收起, 尘带, 半透明, 视界线 | 将轨道相邻段连成共享顶点的细线，保留锁定线宽和断口。有带时末组连接径向采样行，限制颜色和透明度。另提供闭合视界线。 |
| `app/src/test/java/com/spacetraveler/universe/ClosedSkyLineMeshTest.kt` | 闭合细线单测, 最后一段接上, 角偏移等于半角, 与球半径无关, 顶点色恒一, 丢段阈值六十段, 重复方向, 退化输入 | 世界视界线（闭合细线）的网格锁：段数 = 方向数（漏闭合会少一段）、每颗顶点的角偏移恒等于线宽半角且与天球半径无关、顶点色无渐隐、少于 60 段整圈会被 6° 丢段阈值吃掉、退化输入返回空网格 |
| `app/src/test/java/com/spacetraveler/universe/OrbitDiagramTest.kt` | 行星轨道, 卫星轨道, 相邻净距, 太阳系, 种子 | 回归验证行星和卫星布局的间距、半径及程序化行星系。 |
| `app/src/test/java/com/spacetraveler/universe/OrbitRingBufferTest.kt` | 轨道流, 拓扑变化, 尘带透明度, 数组复用, 绕序 | 对照轨道动态流与完整模型的位置、索引、颜色及 UV，覆盖断口与缩短。 |
| `app/src/main/java/com/spacetraveler/universe/SolarSystem.kt` | 太阳系目录, 行星, 矮行星, 月球, 主要卫星, 稳定目录键 | 构造太阳系主星及十三颗行星和矮行星，关联主要卫星目录与指定外观。 |
| `app/src/main/java/com/spacetraveler/universe/SolarMoonCatalog.kt` | 太阳系, 主要卫星, 空目录, 半长轴, 观测值, 目录键 | 按母行星登记太阳系主要卫星的物理与轨道资料，明确标出无卫星的母星。 |
| `app/src/test/java/com/spacetraveler/navigation/SystemOrbitRingsTest.kt` | 首尾闭合, 穿过自己的行星, 绕太阳的闭合曲线, 外侧视点, 锁定零点一八度, 贴轨亮度归零, 重合归一, 门控两种触发, 帧数下限四帧 | 轨道线投影的回归锁：闭合 / 穿球 / 开局外侧时绕太阳成圈 / 常量角宽 / 贴轨归零 / 内侧重合归一 / 门控只在位移或锁定变化时放行 / 低帧率下连续大位移也要等满 4 帧 |
| `app/src/test/java/com/spacetraveler/navigation/OuterSolarView.kt` | 黄道外, 远景, 轨道线, 小行星带, 观测位置 | 为轨道和小行星带测试提供独立于出生点的固定观察条件。 |
| `app/src/test/java/com/spacetraveler/universe/CelestialSystemSourceTest.kt` | 真实来源认领, 地球 1 AU, 不随种子变, 程序化兜底, 同 id 同种子, 换种子, 跨语言种子, 未认领返回空 | 来源注册表与天体种子派生的数值锁：真实天体不被生成器覆盖、确定性、种子可跨语言复算 |
| `app/src/test/java/com/spacetraveler/universe/SolarSystemTest.kt` | 八行星, 半长轴递增, 地球第三, 观测值容差, 派生量, 太阳称号, 宇宙里查得到 | 太阳系样本的数值锁：数值必须符合观测值，否则"以太阳系为样本"这句话就不成立 |
| `app/src/main/java/com/spacetraveler/universe/StarGlare.kt` | 恒星光斑, 视觉适应, 光通量, 最小半亮角, 接近变暗, 交接, 色温 | 按物理半角和显示下限求眩光尺寸，按面积反比和接近阶段衰减基础亮度，并在低亮度时隐藏。 |
| `app/src/main/java/com/spacetraveler/universe/StarGlareOptics.kt` | 点扩散, 主星光晕, 视野中心, 偏轴散射, 切平面, 亮核, 日冕曝光 | 在天球坐标中根据观察夹角求亮核、散射层偏移及长短轴，分别调节近景光球和日冕增益。 |
| `app/src/test/java/com/spacetraveler/universe/StarGlareModelTest.kt` | 静止转头, 左右对称, 穿过星心, 亮度上下限, 近景曝光, 光通量, 色温 | 验证视角变化下的偏轴散射、亮核与日冕亮度，以及距离衰减和光谱色。 |
| `app/src/main/java/com/spacetraveler/lighting/SystemLightModel.kt` | 舱内平行光, 光度, 饱和曲线, 黑体归一, 向阳窗框, 入射角, 溢光 | 按主星光度、距离和色温换算舱内光照，按窗面入射角和实际光强计算浅色溢光。 |
| `app/src/main/java/com/spacetraveler/lighting/adapter/SystemLightRig.kt` | 平行光实体, 照射轴负Z, 实体四元数, 关灯不摘实体, 写入节流, 不随房间重建 | 把中央恒星落成 Stage 世界里的一盏平行光：实体建在内容容器根上（不随舷窗场景重建），方向写实体四元数、亮度按阈值节流写入 |
| `app/src/main/java/com/spacetraveler/universe/PlanetPhase.kt` | 昼夜相位, 晨昏线, 半球法线拟合, 夜面环境底, 光晕不出亮环, 纯函数 | 行星圆面的昼夜相位：按"球面法线 · 恒星方向"算每个顶点的亮度，夜面留 6% 环境底，光晕顶点钳到单位圆防止夜面亮环 |
| `app/src/test/java/com/spacetraveler/lighting/SystemLightModelTest.kt` | 朝阳窗框, 背光, 溢光上限, 一天文单位, 色温归一, 退化输入 | 检查迎光与背光窗框、舱灯随距离的亮度范围、颜色归一化和异常输入。 |
| `app/src/test/java/com/spacetraveler/universe/PlanetPhaseTest.kt` | 满相位中心亮, 背光全暗, 半相位二分, 光晕连续, 圆盘顶点数 | 锁住昼夜相位：满相位 / 背光 / 半相位晨昏线 / 光晕连续，以及大行星换极坐标圆盘、小行星仍是四边形 |
| `app/src/test/java/com/spacetraveler/universe/MoonBodyTest.kt` | 卫星, 月球, 黄道面方位, bodyId 不错位, 绕母行星千公里, 振幅三公里, 远距并成一条 | 锁住月球的四条契约：位置（母行星 + 确定性方位、落在黄道面）、锁定（按 `bodyId` 认领而不是下标）、可着陆（种子来自路径哈希、无大气、卫星档振幅）、HUD 读数（绕母行星千公里而不是 0.00 AU） |
| `app/src/test/java/com/spacetraveler/universe/MoonModelTest.kt` | 天文目录, 空表, 缺项, 种子稳定, 卫星分布, 地貌 | 检查观测字段优先级、母星独立生成、卫星分布和轨道范围。 |
| `app/src/test/java/com/spacetraveler/universe/MoonViewsTest.kt` | 实景轨道, 星图比例, HUD, 驾驶台, 收藏卡, 点击命中 | 对照真实目标表检查卫星在星图和各类示意图的母子关系、尺寸与命中范围。 |
| `app/src/test/java/com/spacetraveler/universe/OrbitRingGroupChangedTest.kt` | 角变化阈值, 分组重传, 锁宽变化, 采样探针, 条数变化 | 锁住轨道线分组重建判据：方位角变化超过 0.1° 才重传；条数 / 锁宽 / 采样数变化也必须重传，避免超巡每 4 帧全量换网格（BUG-0065 §12、§13） |
| `app/src/test/java/com/spacetraveler/universe/OrbitRingGroupVisibilityTest.kt` | 单行星系只显示第 0 组, 八颗换一颗收起五组, 空系全收, 内到外顺序, 旧轨道残留 | 锁住轨道线**分组显隐**：1 条线只显示第 0 组、8→1 时其余 5 组必须收起、空列表全收、分组保持内→外顺序、单条线落进第 0 组（BUG-0278：换到行星更少的系，旧系的同心圆不能留在天上） |
| `app/src/main/java/com/spacetraveler/universe/SkyBodyImpostorGate.kt` | 门控, 方位角容差, 半角百分比, 相位太阳方向, 跳过重传 | 天体 impostor 网格的重建门控：方向 / 半角 / 颜色 / 相位太阳方向 / 条数 / 天球半径任一明显变化才重传，超巡平飞时挡掉约 96% 的帧（BUG-0065 §14） |
| `app/src/test/java/com/spacetraveler/universe/SkyBodyImpostorGateTest.kt` | 该跳过的跳过, 该重建的重建, 阈值边界, reset, 失败重试 | 锁住门控两个方向：阈值内必须跳过（不然性能回归没人发现）、阈值外必须重建（不然天体停在旧方位）；含相位门限与 reset 语义，共 11 条（BUG-0065 §14） |
| `app/src/test/java/com/spacetraveler/universe/SkyBodyIdentityTest.kt` | 身份键, bodyId, label, 虚拟代号, 曲壳带认领, 显示名不等于行星名 | 锁住 `SkyBody.matchesBodyName` 的口径：有 `bodyId` 只认它、老快照才退回 `label`（BUG-0117 —— T2 曲壳带曾用 `label` 配对行星，生成宇宙里永不匹配） |
| `app/src/test/java/com/spacetraveler/navigation/SystemOrbitRingsAdaptiveSamplesTest.kt` | 内圈多边形, 弦高误差, 采样边界, 顶点预算, 侧视, 闭环 | 校验太阳系远景内圈误差、侧视与极远处的顶点预算、首尾闭合及角步长。 |
| `app/src/test/java/com/spacetraveler/universe/StarDustStableBoundsTest.kt` | 包围盒, 量化, 稳定化, 星尘, 格内微动, 不膨胀 | `stableStarDustBounds` 的回归测试（BUG-0065 §16）。 |
| `app/src/test/java/com/spacetraveler/starmap/ChartCatalogTest.kt` | 解析, 距离模数兜底, 超星系北极, 连线间距, 空表抛错, 真表三万八千 | 锁住表解析：Dist/DMav 两条距离路径、l=90° 落在 −Z、连线不超过 11 Mpc、空表必须抛错、仓库真表 38053 行且最远 ≈773 Mpc |
| `app/src/test/java/com/spacetraveler/starmap/ChartDirectionTest.kt` | 银心, 北银极, 往返不变, 单位向量, 零向量不是 NaN | 用两条**独立天文事实**（银心 RA 266.405/Dec −28.936、北银极 RA 192.859/Dec +27.128）锁三层旋转，防「整体转了 180° 却不抛异常」 |
| `app/src/test/java/com/spacetraveler/starmap/ChartLegsTest.kt` | 往返, 下潜, 偏航, 重合中心, 非首成员, 反向, 盘内位移 | 检查跨星系位置、连续的观测点和斜向抵达，覆盖固连姿态、太阳系返航和无目录的回退。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapScaleTest.kt` | 壳不透明, 平移变半透明, 装不下隐藏, 缩放钳位, 边界内外, 空洞不锁, 星场确定性 | 锁住可见行为：开局壳全不透明、平移变 0.5、放大后壳消失、边界上算里面、空洞里锁不上、同一 PGC 光点逐位相同 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapTargetsTest.kt` | 三层链条, id 反查, PGC 反查, 母星系原点, 非星图目标没有位置, 原点群, 射程上限 | 锁住 id 方案：parentId 串成团→星系→行星系、三种 id 回到星表同一个点、Abell/星体目标返回 null、原点群不生成目标 |
| `app/src/test/java/com/spacetraveler/starmap/ChartTracerVolumeTest.kt` | 坐标就是 Mpc, 大端, 不带密度场, 魔数版本截断, 真样本字段 | 锁住 25 MB 二进制的字节序与单位：乘错半宽会放大 14600 倍、小端读成 NaN；真文件断言 75.6 万点 / 160³ / 半宽 14600 / 1 Gpc 内有点 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/ChartCatalogLoader.kt` | 后台读表, 资产路径, 失败返回空, IO 线程 | 在 IO 线程上把 Cosmicflows-4 星系群表从 APK 资产读出来（失败不抛，返回 null 让人看日志） |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapPanelRegistration.kt` | 面板 key, 认领实体, 后背板, 挂载点, 控制面板文案语言日志 | 星图控制面板在平台侧的 key：`attachments.entity(key)` 认领实体、把 Compose 面板挂到后背板上；语言变动由宿主的 `panelTexts` 传进面板（登记 lambda 不会重跑） |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapRig.kt` | 圆柱桌, 光点云, 上传分档, 朝向重算, 拖动节流, CMB 壳, 微波背景, 后台注册, 瞄准圈, 飞船标记, 行星系取景, 透明光点, 体积雾, 示踪抽样 | 沙盘的实体层：桌子 / 点云 / 壳 / 圈 / 标记 / 体积雾。光点和雾分两档上传，头动不重传；拖转超过 3° 重算光点朝向 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapSandboxHost.kt` | 组合根, 星表后台读, 帧驱动, 调试视半径, 转动星图, 拆除回收, panelTexts, 状态结构化, StarMapMessage, 面板语言 | 星图的组合根：后台读表、逐帧推进沙盘，并执行 `starmap view` / `starmap orbit`；`status` 是结构化 `StarMapMessage`，`panelTexts` 把当前语言送进桌边面板 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapSandboxMesh.kt` | 纯几何, 四边形, 眼睛法线, 光晕, 顶点色, UV, 圆环, 轨道色带 | 沙盘用到的全部程序化网格：光点是朝向眼睛的发光四边形，行星轨道是贴图中心采样的色带 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapTabletPanel.kt` | 桌边触摸屏, 按钮, 触摸盘, 锁定后禁缩放, Compose, 面板双语, panelTexts, 状态行随语言 | 桌子侧边那块小触摸屏：缩放 / 平移 / 旋转 / 锁定 / 定位飞船 / 复位；文案与状态行读 `host.panelTexts`（不靠 `CompositionLocal`） |
| `app/src/main/java/com/spacetraveler/starmap/StarMapControls.kt` | 交互状态机, 触摸盘, 锁定禁缩放, 调试视半径, 纯函数, notice 结构化, 不拼中文 | 星图的交互状态机：按钮与触摸盘改视角，锁定后玩家不能缩放，调试视半径不受锁定限制；结果以 `StarMapMessage` 回，措辞在 `ReadoutTexts` |
| `app/src/main/java/com/spacetraveler/starmap/StarMapPointCloud.kt` | 光点, 连线, 沙盘米, 预算裁点, 色相, 覆盖度, 类星体, 统计延续, 行星轨道, 固定点径 | 沙盘上的一团光点。放大只改间距，光点半径停在 1.5 px。取景时画行星系天体和圆轨道 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapSandbox.kt` | 桌子尺寸, 桌面高度, 摆位, 瞄准圈半径, 线宽, 标记样式, 坐标变换, 光点缩放, 内容旋转, 朝向过期 | 沙盘的几何与姿态：瞄准圈直径 16 mm、线宽 1.6 mm。光点实体缩放恒为 1，放大只改顶点间距；`rotationStale` 判朝向要不要重算 |
| `app/src/main/java/com/spacetraveler/universe/HomeGalaxyPanorama.kt` | 母星系天球, 资产解码, 失败返回空, HOME-SKY | 母星系窗外那张**烘好的天球贴图**的加载器：解码失败返回 null（上层降级到 2K），日志前缀 `HOME-SKY` |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionAutoLockTest.kt` | 自动锁定, 手动优先, 只在 IDLE, 不覆盖已锁 | 锁住"推满油门没锁目标就补一次自动锁定"：与按钮同一判据、手动锁不被覆盖、非 IDLE 相位不改主意 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapSandboxTest.kt` | 坐标变换, 点云预算, 边界剔除, 飞船标记, 交互状态机 | 沙盘的纯逻辑：世界→沙盘变换、点云预算与剔除、标记样式切换、锁定态下的越权操作 |
| `app/src/test/java/com/spacetraveler/warp/ChartArrivalLandingTest.kt` | 星表目标落地, 层级链条, 边缘行星系, 无成员兜底 | 锁住 `chart:group/...` **能不能真的落地**：链条解析出成员、落点是行星系而不是群中心、没有成员时走兜底 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapBuildPacer.kt` | 建件闸门, 创建间隔, 2.5 秒, 上传分档, 主线程预算, ANR | 沙盘网格的时间闸门：创建和替换都要隔开，光点与体积雾不同帧上传。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapBuildPacerTest.kt` | 时间闸门, 首次放行, 间隔未到, 先光点后雾, 队列让路 | 锁住建件间隔，以及光点和体积雾不能同一档上传。 |
| `app/src/test/java/com/spacetraveler/window/demo/MultiPortholeLayoutTest.kt` | 地面舷窗, 让位, 桌半径, 不重叠下限, 窗心左移 | 观察舷窗布置与常驻展件**不重叠**的几何契约（纯常量，零 SDK）。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapMaterialLatch.kt` | 绑定时序 · 材质 · 贴图 · 白球 · 微波背景 · 可见性判据 | 把「材质先到 / 贴图先到」两种顺序都接受的一次性配对器；壳只有 `isBound` 为真才允许显示。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapMaterialLatchTest.kt` | 回归锁 · 到达顺序 · 绑定重试 · 不重复绑 · BUG-0075 | 锁住壳材质与 CMB 贴图的配对顺序、失败重试与「只绑一次」语义。 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapTableModel.kt` | star · map · table · model · 尺度与摆位 · 星图桌 | 星图桌（Tripo 生成的 GLB）的**尺度与摆位**换算，全部集中在这里。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapRadarFace.kt` | star · map · radar · face · 像素配方 · 桌面雷达屏 | 桌面雷达屏的**像素配方**（纯 Kotlin，不碰 `android.graphics`，可在 JVM 上锁）。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapRadarFaceTest.kt` | star · map · radar · face · test · starmap | 雷达屏像素配方的回归锁。 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapConsoleMount.kt` | 控制面板, 桌沿, 凸出量, 上仰, 朝向玩家, 支臂, 面板尺寸 | 桌沿外那块**承载虚拟操作面板的凸台**（含托住它的支臂）：面板尺寸、上仰角、凸出桌沿多少、以及"两者都挂 `rigRoot` 随桌子搬"的约定。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapPointCloudTest.kt` | 色度比, 最高通道, 覆盖度, 点径, 淡紫, 外圈, 行星轨道, 三星不画环 | 锁住光点色相，以及取景时单星有轨道、三星没有环、天体不跟着瞄准圈走 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapDotSprite.kt` | 亮核, 光晕, 平方衰减, 边缘透明, 白点, 覆盖度 | 光点四边形用的小贴图：中心一小块不透明，外面按平方淡出，色相留给顶点色 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapObservableFill.kt` | 类星体, 统计延续, 稳定抽样, 直角分块, 密度门槛, x 最快 | 从示踪体积抽出类星体，以及按直角网格分块留下的絮状格心 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapFogSprite.kt` | 软边, 雾贴图, 无实心核, 白点, 覆盖度 | 体积雾模拟器版的贴图：中心就开始淡，紫色留给顶点色 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapVolumeFog.kt` | 体积雾, 模拟器软团, 视线步进, 覆盖度, 最近800团, 路径切换 | 体积雾的两版入口。模拟器软团最多 800 个，离焦点最近；真机步进在着色器未绑上时退回 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapVolumeFogTest.kt` | 体积雾, 星系尺度, 连线更浓, 视线步进, 退回模拟器 | 锁住雾只在星系以上出现、覆盖度不超过 0.40、未绑定着色器时不走真机版 |
| `app/src/main/java/com/spacetraveler/universe/adapter/ParticleProbe.kt` | 粒子 · 探针 · 点云 · 6.2 · 复验 · 发射器 | 一次性探针：验证 6.2 粒子组件在模拟器上能否绘制（开关默认关，见 KB 06 §4.0.1） |
| `app/src/main/java/com/spacetraveler/starmap/GalaxyIntegratedLight.kt` | 星族 · 形态 · 成员数 · 亮度 · 光谱 · starmap | 按星系形态给出光点颜色，按成员数给出亮度。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapDotSize.kt` | 1 像素, 尺寸上限, 眼距, 质量档, 屏幕尺寸 | 行星系以上光点的像素尺寸：缩小到 1 像素后消失，放大到质量上限后停；眼距用来保持屏幕大小。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapDensityField.kt` | 淡底, 尖峰, 对比度, 体积雾, 直角格子, 成员数, 统计延续 | 把星系质量和统计延续沉积成直角密度格。有密度处留淡底，密处更亮，均匀场压在淡底上。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyAppearanceTransferTest.kt` | 外观, 年龄序, 棒前缘尘带, 环不另加光 | 外观模型的结构关系：年龄序、棒前缘尘带、环不另加一层光。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyArmDrawingTest.kt` | 旋臂画法, 螺距, 拖尾宽度, 壳层弧 | 旋臂画法的几何关系（螺距、拖尾宽度、壳层弧）。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyCloudTest.kt` | 点云, 同种子复算, 点数, 按光度降序, kpc 量纲, 尘埃不透明度 | 点云契约的回归锁：可复算、点数受控、量纲是 kpc、尘埃不透明度在范围内。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyFeatureModelTest.kt` | 宏观结构, 密度模型, 环, 臂刺, 翘曲 | 宏观结构在连续密度模型里的可见效果。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyGenomeTest.kt` | 基因串, 解析, 规范化, 往返, 非法输入 | 基因串的解析 / 规范化 / 往返 / 非法输入。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyModelDiagnosticsTest.kt` | 诊断, 过曝, 分项贡献, 半径扫描 | 临时诊断：打印各分量在不同半径上的贡献，用来定位过曝来源。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyModelTest.kt` | 密度模型, 盘, 旋臂, 核球, 结构自检 | 密度模型的结构自检（盘 / 旋臂 / 核球的关系）。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxySamplerTest.kt` | 采样, 旋臂更密, 尘埃独立, 拒绝采样 | 旋臂里的星必然比臂间密，且尘埃采样不挪动星点。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyPointLodTest.kt` | 分层不丢点, 光度守恒, 最亮层, 淡入窗口, 边缘合并, 团块半径 | 星系点云分层与边缘合并的回归锁：分层只切分不改点、淡入窗口不重叠、合并降点数而光度守恒。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxySeedsTest.kt` | 种子, 唯一性, 可复现, 大小写 | 星系 seed 的唯一性与可复现性。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyStructureTest.kt` | 宏观结构, 环, 臂刺, 确定性, 实测优先 | 主旋臂之外宏观结构的生成规则自检。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyBakeTest.kt` | 确定性, 非空白, 峰值255, 四角黑, 轴比压扁, 26格 | `GalaxyBake` 的验收：确定性、遵守图集像素约定、26 格都能烘出内容 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyBakeTimingTest.kt` | 耗时曲线, 边长平方, 超采样, 离线烘依据, 环境变量 | 量烘焙耗时随边长的增长（`GALAXY_BAKE_TIMING` 设置时才跑），给 P2 的贴片尺寸预算 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyCameraTest.kt` | 正交基, 投影, 盘面坐标, 每 kpc 像素 | `GalaxyCamera` 的验收：基向量正交、投影与分辨率自洽 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAtlasAssetTest.kt` | 入库资产, 尺寸, 每格峰值, 格均值, 极差, 白斑 | 校验入库图集：能解码、32 格都有内容、星系格不被 ACES 压成白斑且彼此齐平 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAtlasFileTest.kt` | 往返, 魔数, 版本, 坏文件拒绝, 越界取像素 | 图集文件格式契约：编码→解码像素不变，坏文件返回空而不抛 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyGalaxyRecipeTest.kt` | 别名, 形态映射, 同 id 同配方, seed 分布, 26 格配方 | 星表 → 配方映射的验收：别名、形态、可复现、图集格配方 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyAtlasBakeTest.kt` | 离线烘, 26 星系格, 亮度标定, 写 bin, 环境变量 | 离线烘形态图集并写成入库资产（`DEEPSKY_BAKE_DIR` 指向 assets 时运行） |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyApproachCloud.kt` | 远盘, 近云, 星系尘埃, 发光, 消光, 纹素密度 | 把星系旋臂与多层气尘的光影预烘到远近两张贴图，给航向中心分配更多纹素。 |
| `app/src/main/java/com/spacetraveler/galaxy/ClusterEmission.kt` | 星系团, 弥散光, 星云, 气尘, 过站 | 对团内四个深度切片预积分，生成独立于成员贴片的弥散光。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyModelAtlas.kt` | 图集, 星系盘面, 云层, PSF, UV | 把整盘、可选的近景云和星点光斑排进同一图集，返回各自纹理坐标。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyDistanceChart.kt` | galaxy · chart · 距离测试图 · 等张角纯色板 · 远平面 · 加法探针 | P0 探针：把 1–6 块**等张角**纯色板按距离铺在窗外同一视线上，一次截图读出「哪几档画得出来」 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyDistanceChartTest.kt` | galaxy · chart · test · 距离测试图 · 包围盒 · 距离表 | 「距离测试图」的几何回归锁：顶点/索引比例、每块板在自己的距离平面上、等张角、包围盒覆盖、距离表布局与读数。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyModelMesh.kt` | 星点, 星系盘面, 近云, 透镜, 拖迹 | 组装星点和盘面网格，统一星点与云层投影，限制独立星点的大小。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyModelProbe.kt` | galaxy · model · probe · 一次性视觉探针 · universe | P2 的一次性视觉探针：把 [GalaxyModelRig] 建出来的星系 3D 模型摆在眼睛正前方。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyModelRig.kt` | 星系, 资源上传, 分帧装配, 视差, 加法混合 | 共享星点模型配方与资源上传，区分离场单层和逼近多层的实体装配。 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyDiskProperties.kt` | galaxy · disk · properties · 15 个 float 端口 · 配方归一化 · 端口顺序 | 把星系配方折成 `galaxyDisk(...)` 的 15 个 float 端口值；端口顺序必须与 `.usda` / GLSL 形参一致，写错一位不报错、只画错盘 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyDiskShader.kt` | galaxy · disk · shader · ShaderGraphMaterial · 吸附 · 加法混合 · debugMode · 单位四边形 | 星系底盘改由片元着色器现画的那一层：`AssetBundle` → `ShaderGraphMaterial` → 单位四边形实体，把配方写成材质参数，并按 `ADD` 混合 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyModelView.kt` | 离场, 调试, 着色器, 盘面, 回退 | 协调离场和调试模型的星点与底盘，在场景线程完成材质与实体绑定。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyDiskPropertiesTest.kt` | galaxy · disk · properties · test · 端口顺序 · 归一化 · 轴比 | 端口映射的回归锁：15 个量都落在合法区间、同一配方稳定、`axisRatio` 与星点网格共用同一个值 |
| `app/src/main/java/com/spacetraveler/universe/GalaxyModelRecipe.kt` | 配方, 稳定 id, 同 id 同星系, 生成参数, 纯函数 | 星系稳定 id → **星系配方**（`GalaxyBake` / `GalaxyCloudBuilder` 的输入） |
| `app/src/main/java/com/spacetraveler/universe/adapter/WarpApproachRig.kt` | 逼近, 星系, 星系团, 停靠, 分帧, 换目标 | 在后台准备逼近资源，分帧装配，再用抵达时钟控制窗外各层并清理过期资源。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalaxyModelAtlasTest.kt` | galaxy · model · atlas · test · 星系模型图集 · 底盘 | 「星系模型图集（底盘 + PSF 拼一张）」的回归锁。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyModelAlignmentTest.kt` | 对准, 倾角, 符号, 相关系数, 星点, 亮带 | 点云投影与底盘烘焙的对准锁：星点必须落在底盘亮带上，倾角符号写反就掉出去（皮尔逊 r）。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyModelMeshTest.kt` | 细星, 云图, 中心补点, 贴图边界, 投影, 顶点预算 | 验证星系网格投影、云图边界、星点大小和层数预算。 |
| `app/src/test/java/com/spacetraveler/warp/WarpDescentTest.kt` | warp · descent · test · 跃迁分级下潜 · 回归锁 · 查不到成员按终点 | 「跃迁分级下潜」的回归锁（`galaxy-model-and-approach.md` §4）。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyModelRecipeTest.kt` | 配方, 同 id 同星系, 参数范围, 回归锁 | 星系 id → 配方（贴脸模型的输入）的回归锁。 |
| `app/src/test/java/com/spacetraveler/warp/WarpApproachTimelineTest.kt` | 群过站, 白闪, 天空交接, 六段边界, 角度距离互逆 | 验证群过站淡出、星系六段逼近和换天时钟。 |
| `app/src/test/java/com/spacetraveler/galaxy/InteriorGalaxySkyTest.kt` | 银道互换, 极轴反解, 带极倍率, R4 实测, 尘埃 | 内部天图积分器的形状锁：坐标互逆、中心最亮、沿盘面明显亮于极区、有尘更暗；并记录 Leinert 偏差实测值 |
| `app/src/test/java/com/spacetraveler/galaxy/InteriorSkyRadianceTest.kt` | Leinert 锚点, 底光标定, 带极对比度, 显示亮度, 单调, 可复现 | 可出图内部天图的回归锁：北银极落在 23.83 锚点、极区压暗到能看出带（带 : 极 ≥ 3）、颜色与消光有限 |
| `app/src/main/java/com/spacetraveler/warp/WarpApproachPlanner.kt` | 逼近调度, 减速剖面, 线性降速, 触发视界, 越界档上限, 时间预算, 降档候选 | **逼近节奏的唯一纯函数**：`v = 2·D/T` 闭环（`p = 2` ⇒ 速度线性降到 0，`p = 1` 是永不变速的中性解）、`T_transit` 10–100 s / `T_perf` 5–10 s 按种子可复现、触发视界 `v_cap × 总预算 ÷ p`（接管瞬间速度连续）、越界档上限取"本段距离允许的最高速"、降档候选只限跃迁档 |
| `app/src/test/java/com/spacetraveler/warp/WarpApproachPlannerTest.kt` | 预算区间, 线性减速, 视界连续, 降档序列, 顶档远航, 速度掉到一成, 种子复现 | 逼近调度的纯函数锁：预算种子可复现、`p = 2` 下线速度递减到 0、接管瞬间要求速度正好等于上限、降档序列逐档下降且只在跃迁档之间、顶档远航段必须真的降到一成以下（BUG-0106 的回归锁） |
| `app/src/main/java/com/spacetraveler/galaxy/GalacticOdometry.kt` | 盘内位移, 边界, 原始半径, 夹紧, 旋涡阈值, 环绕 | 共用盘内积分和采样距离，独立保留原始位置及出界半径。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyBakeOrder.kt` | 订单, 采样格点, 方位, 烘焙键 | 把相同采样格点的键和实际积分参数绑定。 |
| `app/src/main/java/com/spacetraveler/universe/SkyFollow.kt` | 天球跟随, 偏航, 折返, 迟到, 补单, 太阳附近 | 按已绑订单判定半径、高度与方位变化，只在任务丢失时超时重排。 |
| `app/src/main/java/com/spacetraveler/tablet/GalaxyFlightTrack.kt` | 星系边界, 里程, 航段, 落点, 读档, 预览 | 连接飞行地址和盘内积分，跨星系时隔离里程与预览。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyPlacement.kt` | 星图盘面, 银极, 太阳系, 恒星系偏移, 赤道基 | 以星图法线建立盘面基并把恒星系落点转换成观察点。 |
| `app/src/main/java/com/spacetraveler/universe/SkyTextureHistory.kt` | 纹理驻留, 回访, 所有权, 淘汰, 关闭 | 管理换下的两张天空纹理，回访转移所有权，超限或拆台时释放。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyFlightTrackTest.kt` | 读档, 盘内航段, 太阳系, 舷窗, 极轴 | 校验落点、航段、归家和星点与天球的旋转顺序。 |
| `app/src/test/java/com/spacetraveler/universe/SkyBakeQualityTest.kt` | 整图对照, 亮度差, 暖机, 缓存, 环缝 | 测量完整像素路径并逐像素验证插值，检查历史纹理的释放次数。 |
| `app/src/test/java/com/spacetraveler/universe/SkyDetailCacheTest.kt` | 逐像素, 星点权重, 位置键, 备份, 重启 | 比较原图和复访结果，检查工作区独立性与星点选格。 |
| `app/src/test/java/com/spacetraveler/galaxy/GalacticOdometryTest.kt` | 原始半径, 非零方位, 夹紧, 环绕, 边界 | 覆盖位移积分、采样阈值、穿盘与盘外边界。 |
| `app/src/test/java/com/spacetraveler/universe/SkyFollowTest.kt` | 折返, 停船, 同键淘汰, 慢烘焙, 四分之一圈 | 锁定迟到补单、连续绕行、超时与绑定后去重。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyDepartureRig.kt` | 星系离场, 离别, 后台上传, 过期回收 | 按目标异步准备星系点云、网格和纹理，控制船尾模型退远与隐藏。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyModelBake.kt` | 星系烘焙, 透镜, 星点预算, 轴心, 拖迹 | 按同一星系配方为逼近准备分层网格和云图，为离别和调试准备盘面与点云。 |
| `app/src/main/java/com/spacetraveler/warp/GalaxyDepartureTimeline.kt` | galaxy · departure · timeline · 纯数据 · 渲染层照着摆 · warp | 星系离别时间线（纯函数）：距离**等比**增长（每秒 ×3.73，14 m / 24.2° → 10.1 km / 0.034°），输出距离 / 角径 / 像素 / 可见性；不进飞行状态 |
| `app/src/test/java/com/spacetraveler/warp/GalaxyDepartureTimelineTest.kt` | galaxy · departure · timeline · test · 远离 · 缩小 | 星系离别时间线的锁（需求 1b：远离 → 缩小 → 像素点大小消失）。 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionGalaxyBoundaryTest.kt` | flight · session · galaxy · boundary · test · 盘外边界 | 「盘外边界」的会话层锁（需求 1b 的第二条产品触发条件）：越界只掉星系一级（团保留、恒星系清空）、清锁定 / 落点 / 抵达目标、重置跃迁与里程，重复调用幂等，不在星系内返回 false |
| `app/src/main/java/com/spacetraveler/warp/WarpShearVision.kt` | 疾驰档, 判据, APPROACH 不退, PERFORMANCE 才退, 色层色表, 船尾倍率 | 「跃迁疾驰档」的判据与三张参数表（R1–R4）：`tier ≥ JUMP_SECTOR` + `TRANSIT` + 逼近相位 ≠ `PERFORMANCE`；色层恒 0.08、色相逐档外推。 |
| `app/src/test/java/com/spacetraveler/warp/WarpShearVisionTest.kt` | 疾驰档单测, 门槛档, 逼近不退, 表演退出, 不透明度恒定, 色相单调, 光束变长 | 疾驰档判据与参数表的单测（切片 1：R1–R4）：门槛、`APPROACH` 不退 / `PERFORMANCE` 退、色层不透明度恒定、色相逐档外推、光束逐档变长。 |
| `app/src/main/java/com/spacetraveler/warp/WarpLens.kt` | 梭形透镜, 椭球归一化半径, 轴上最直, 越靠壁越压, 贴壁钳制, 眼睛为原点, 船头基向量 | 跃迁疾驰档的**梭形透镜**（R5/R6）：横向半径 `r' = r·s`、`s = 1 − (1 − ratio)·t²`（`t` = 相对该 z 的梭壁半径）⇒ 中轴几乎不动、越靠壁压得越多，梭外横向钳到 `梭壁 × 0.97` 贴壁滑行；纵向只按 0.25 权重轻压；纯函数，每帧建一次 `Frame` 复用基向量 |
| `app/src/test/java/com/spacetraveler/warp/WarpLensTest.kt` | 梭形透镜单测, 档位越细, 轴上一比一, 越靠壁越压, 贴壁钳制, 边界连续, 基向量不退化 | 梭形透镜（R5/R6）的纯函数锁：档位越高越细、轴上点横向系数 ≈ 1、同一 `z` 上越靠外压得越多、梭外横向半径钳在 `梭壁 × 0.97`、沿轴出梭只做最低压缩、基向量退化返回 null |
| `app/src/test/java/com/spacetraveler/warp/WarpRedshiftCurtainTest.kt` | 逐字节色值对照, 水幕单测, 无泼洒外圈, 不规则无瓣, 中心亮度上限, 高度场无台阶渐变, 边缘25到69度, 亮度降三成, 换档2秒渐变, 降档淡出, 贴壁不外扩, 两片交替游标, 后片补齐, 退场复位 | 双水幕（需求 2 / 4 / 2026-11-16 两轮改动）的纯函数锁：只有主环顶点、边缘外不许更亮、亮度单调降、峰值 ×0.7、中心有绝对上限（顶档 0.40、首档不压）、边缘是多频不规则波纹（最强分量不是 6、能量占比 < 62%、相邻扇区起伏不相等）、径向无台阶、边缘极角 25°–69° 且逐档单调、换档单帧不跳完且 2 秒到位、降档 0.45 s 淡出、顶点不越出梭形外壁 |
| `app/src/main/java/com/spacetraveler/universe/adapter/VoidGalaxyImpostor.kt` | 单位四边形, 实体缩放, 材质基色, 占位, tan, 角径, 零重建, 形态图集 | 跃迁逼近时的**单颗**目的地星系占位：单位四边形 + "角径走实体缩放、亮度走材质基色"，整段逼近零网格重建（BUG-0104 的修法）。 |
| `app/src/test/java/com/spacetraveler/universe/VoidGalaxyImpostorScaleTest.kt` | 角径缩放锁, tan 而非线性, 反算角度, 单调, 退化返零, 上限夹住 | 目的地占位"角径 → 实体缩放"的纯函数锁（5 条），守住 BUG-0104 的修法不被改回烘顶点。 |
| `app/src/main/java/com/spacetraveler/warp/WarpDistanceDescent.kt` | 距离降档, 5 秒节拍, 触界降档后重新计时, 一次一档, 恒星际地板, 纯函数 | 触界降档之后的**距离降档阶梯**：每 5 s 判一次"剩余距离装不装进下一档的 60 s 行程"，成立就降一档，地板是恒星际跃迁。 |
| `app/src/test/java/com/spacetraveler/warp/WarpDistanceDescentTest.kt` | 距离降档, 5 秒, 只降一档, 地板, 恒星际, 档位阶梯 | 距离降档阶梯的单测：节拍间隔、一次一档、恒星际地板（规则来源：负责人 2026-11-16）。 |
| `app/src/main/java/com/spacetraveler/starmap/OrbitStability.kt` | 轨道可绘制性 · 环双星 · 周期比 · 分离度 · 多星 | 逐天体判断多星系统里哪条行星轨道站得住；站不住的只画天体、不画轨道线。 |
| `app/src/test/java/com/spacetraveler/starmap/OrbitStabilityTest.kt` | 轨道 · 双星 · 三星 · 判据 · 单测 | 锁住 2.8 倍环双星门槛、层级周期比与三星系统的"部分轨道"。 |
| `app/src/main/java/com/spacetraveler/universe/VirtualDesignation.kt` | (虚拟) · 未知天体 · J2000 坐标段 · 赤经赤纬整秒 · 五位校验码 · Crockford Base32 · 无天文资料 | 没有观测数据的天体 / 结构怎么命名（`(虚拟)未知<类型>-<分区>-J<HHMMSS><±DDMMSS>-<校验>`）：方位按船头 −Z 折成赤经、仰角折成赤纬、FNV-1a 低 25 位出校验码；同系统共用坐标段 |
| `app/src/main/java/com/spacetraveler/universe/ClusterDockLayout.kt` | 停靠团, 60 度构图, 核心光点, 近邻星系, 星系光点, 可辨与不可辨, 转角, 团光谱, 富团偏暖, 弥漫光, 雾团72片, 稀薄, 柔边格, 反射星云晕, 消掉团块, 外缘不越包络, 雾随包络缩, 小包络 | 停靠在星系团 / 群旁时那 60° 里画什么：核心光点 + 4–7 片可辨星系 + 320–900 个光点 + 72 片稀薄的柔边雾——雾取反射星云晕与椭圆 E2 按 3:1 混（星系格的核球会让雾变成一堆褐色云团）；四层**都**按包络半角等比缩放（写死绝对角径会让结构缩成点时窗外还留一圈光晕，BUG-0109），全部由团 id 确定性派生 |
| `app/src/main/java/com/spacetraveler/universe/DockingSweep.kt` | 刹车滑行, 白光散去, 50 到 60, 4 秒, easeOut, 停稳角径, 端点锁 | 停靠表演的唯一一条角径曲线：白光散去那一帧 25° 半角（全角 50°）→ 4 s 涨到 30°（全角 60°），常量全部取自 `SystemSkyLayout` |
| `app/src/test/java/com/spacetraveler/universe/ClusterDockLayoutTest.kt` | 可辨星系数 · 光点下限 · 核心在前 · 外边缘不越包络 · 光点比近邻暗 · 转角四象限 · 同 id 逐位相同 · 色温两档 · 稀薄的雾 · 雾片更大更软 · 只许柔边格 · 小包络时雾跟着缩 | 停靠构图的回归锁：分层数量、包络、可达可辨尺寸、转角与确定性、雾的片数 / 角径 / 不透明度 / 贴图格，以及包络被压到 1° 时四层（尤其雾）必须一起缩进包络 |
| `app/src/test/java/com/spacetraveler/universe/DockingSweepTest.kt` | 端点 25→30 · 单调 · NaN 兜底 · 4 秒结束 | 刹车滑行时间线的回归锁：端点、单调性、非法输入兜底与结束判据 |
| `app/src/test/java/com/spacetraveler/universe/VirtualDesignationTest.kt` | 虚拟命名 · 格式锁 · 坐标整秒 · 缩放不变 · 校验码稳定 · 行星字母 · 卫星罗马数字 · 真实系统不虚拟 | 虚拟天体命名规则的回归锁：格式、方向只取整秒、同方向缩放不变名、校验码确定性、行星 / 卫星后缀、太阳系保留正式名 |
| `app/src/main/java/com/spacetraveler/warp/StructureApproachGate.kt` | 挡路闸门, 全角60, 半角30, 释放33, 迟滞3度, 锁了目标放行, 只封跃迁, 当前目标无法继续靠近 | 停靠结构挡路闸门：停在星系 / 星系团旁之后，朝着它（半角 30° 内）的无目标跃迁被挡住，转开到 33° 才松开；手动锁定任意目标即放行（§4.3 穿过光点体积雾）。纯函数，不碰飞行状态 |
| `app/src/test/java/com/spacetraveler/warp/StructureApproachGateTest.kt` | 档门单测, 0度29度31度34度, 迟滞, 锁定目标放行, 退化向量, 尺度无关 | 挡路闸门的回归锁：锥内挡 / 锥外放、30→33 迟滞、锁了目标放行、零向量按不挡、方向长度不影响判据 |
| `app/src/main/java/com/spacetraveler/universe/StructureDockScale.kt` | 特征直径, 停靠距, 根号三 R, 角径反算, 位移占直径, 百分之零点八七, 亚光速太慢, 超巡八百七十年, 团跃迁零点二五秒, 成员数插值, 二十百万光年 | 停靠结构的**特征尺度**与"飞多远才看得出角径变了"这条判据：星系 100 kly / 富团 14–20 Mly（按成员数插值），停靠距 `d₀ = √3 R`，变 0.25° 需要位移 **0.87% 直径** —— 由此推出亚光速 / 超巡下角径不可能变、团跃迁 0.25 s 就变（纯函数，JVM 可锁） |
| `app/src/test/java/com/spacetraveler/universe/StructureDockScaleTest.kt` | 直径随成员数, 停靠距等于根号三, 半角反算, 单调钳位, 超巡一分钟看不见, 团跃迁零点三秒, 结构比飞船大 | 纯函数回归锁：直径插值与上限、停靠距几何、半角反算与钳位、"亚光速 / 超巡不可见、团跃迁秒级可见"这条第一性原理结论，以及越界输入 |
| `app/src/test/java/com/spacetraveler/navigation/WarpProgressReadoutTest.kt` | warp · progress · readout · test · 唯一那条进度条 · 跃迁面板 | 跃迁面板**唯一那条进度条**的读数锁（BUG-0110）。 |
| `app/src/test/java/com/spacetraveler/starmap/ChartStarFieldTest.kt` | chart · star · field · test · 一致性 · 星场前缀 | 星场前缀（[ChartStarField.headStars]）与整张星场的**一致性**锁。 |
| `app/src/main/java/com/spacetraveler/warp/WarpModelPlacement.kt` | 摆位方向, 天球转 Stage, 乘 R, 船尾方向, 机头反向, 贴脸星系, 停靠摆位, 疾驰离别 | 跃迁演出里 3D 模型实体的摆向：逼近 / 停靠走"天球方向 × `R`"，疾驰离别走"机头反向"（现算姿态，不读取证缓存） |
| `app/src/test/java/com/spacetraveler/warp/WarpModelPlacementTest.kt` | 摆位方向锁, 转九十度落点必变, 单位向量, 零向量不出 NaN, 船尾与机头反向 | 锁住"天球方向必须过 `R`"与"船尾 = 机头反向"两条不变式（BUG-0113 的回归锁） |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/SurfaceShaderProbe.kt` | 探针, 着色器图, 参数, 步进, 轮播, 帧间隔, 地表 | 一次性探针**：验证"地表改由 GPU 片元着色器生成"这条路在模拟器上是否真能跑 —— 加载 `editor-asset.bundle` 里的两个 `Custom Function` 材质、`setParameter` 逐档喂参、量帧间隔、四档轮播出图供截图判读。结论已回写知识库（KB §4.0.4.1 / C70），开关默认关。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt` | GPU 版 T2 窗面, 天球圆面, 圆面接管, 着色器图材质, 材质按需刷新, 写入失败重试, 异步纹理, 亮面滞后, 调试模式, 材质加载失败降级, 卸载释放, 单块四边形 | `surface` 域的 **GPU 窗面载体**：T2 四边形与外部视角的**天球圆面**（`SurfaceCarrier.SKY_DISC`）共用同一份端口映射；材质加载失败降级并记日志，卸载时释放材质 |
| `app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipe.kt` | 种子拆四个十六位, 色板补五段, 足迹六十四米下界, 眼睛在球外, 海平面米, 纯数据零平台类型, 天体三轴, 晨昏线, 光照方向, 圆面刷新, usesRealElevation, GPU 路径关闭 | 行星表面着色器的**全部参数**（纯数据、零平台类型）：种子拆 4 个 16 位端口、色板一律补到 5 段，按球心方向、天体三轴和主星方向判断圆面姿态变化，并给出 GPU 路径的硬边界（`usesRealElevation` 为真时恒不走 GPU，因为 GLSL 里是程序化公式） |
| `app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceShaderRequest.kt` | 配方请求, 与坐标系无关, 组合根交给窗面, 外观与天体尺度 | 组合根交给窗面模块的「这一天体用什么配方画」，只含与坐标系无关的那一半（坐标系相关的部分由窗面自己算） |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/PlanetSurfaceGpuProbe.kt` | 探针, 眼睛正前方一块大四边形, 模拟器取证, 调试模式逐档, 默认关 | GPU 行星表面探针：把 `planetSurface.glsl` 画出的表面摆到眼睛正前方，用来在模拟器上给某个调试模式取一张图；开关默认关 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/ShaderCompileLadder.kt` | 着色器编译阶梯, 分区探针, 法线内联份数, 冷编译, Adreno 缓存, 后台线程, 原生堆, `surface ladder` | `PlanetSurface` 着色器的**真机编译阶梯**：在后台线程逐档 `loadFromAssetBundle` 一份变体材质、只记"编译 + 管线落地"的耗时与原生堆，用来把 40 s 的编译代价定位到具体分区（结论见 KB `C101` / `C102`）；调试指令 `surface ladder`，不是产品路径 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipeTest.kt` | 种子端口, 负种子无符号, 色板补齐, 足迹六十四米翻档, 球外约束, 振幅与高度场同源, 等距绕行, 翻滚, 夜面滞留, 微小抖动 | `PlanetSurfaceRecipe` 的性质锁：端口拆分、色板补齐与顺序、足迹下界"只差一档就翻"、球外约束、振幅与 CPU 高度场同源、圆面随姿态刷新 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceShaderParityTest.kt` | 两份镜像, 常量同名同值, 法线相对球心, 米制水深, 调试分支一到九 | 真机版与模拟器版着色器的**镜像锁**：观感常量同名同值、法线按天体中心相对、水深按米、1–9 号调试分支两边齐全（BUG-0120 / BUG-0121 的回归锁） |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/DepthPrecisionChart.kt` | 深度探针, 三格红蓝对照, 共面对照, 后退份额, 抬头锚点, 换宿主 A/B, 显隐不释放 | V3 深度探针的**画出来那一半**：把一个距离上的三格「共面红蓝对照」摆进舷窗的宇宙世界（可切房间宿主做对照），1e-4 m 抬头锚点防整件被剔 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/DepthPrecisionModel.kt` | 三种编码对照, 量子反演, z 平方律, 近平面拟合, 间隔可覆盖, 抬头锚点, 判据四倍余量, 毫米级档, 反解距离 | V3 深度探针的**算术那一半**：三种深度编码的分辨率公式、卡面布局、判据余量，以及实测结论（标准缓冲 / `q ∝ z²` / `n≈0.05–0.14 m` / 毫米级 ≤ 30 m）的落笔处；`distanceForDepthResolutionM` 反算"哪一档够 X 毫米" |
| `app/src/test/java/com/spacetraveler/debug/probe/surface/DepthPrecisionChartTest.kt` | 后退份额, 共面零间隔, 间隔覆盖三格同值, 列间距下限, 抬头锚点零面积 | 「深度精度图卡」的几何回归锁：后退量怎么算、共面怎么允许、覆盖间隔怎么三格同值 |
| `app/src/test/java/com/spacetraveler/debug/probe/surface/DepthPrecisionModelTest.kt` | 定点与浮点同量级, 反向 Z 毫米级, 要多少位, 四档距离, 间隔判据 | V3 深度探针的算术锁：三种编码的数值、`z²` 标度、"要多少位才够" |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/TerrainChunkShaderProbe.kt` | 顶点法线通道, ND_normal_vector3, 立方体六面六色, 法线方向, 一次性探针, 默认开 | 切片 F1 的一次性探针：验证 `ND_normal_vector3` 能否编译进 Custom Function 且方向正确——立方体 6 面各一色（按世界法线分量着 RGB），摆到眼前取证；探针走完即收，默认开 |
| `app/src/main/java/com/spacetraveler/surface/gpu/TerrainChunkDetailFrame.kt` | terrain · chunk · detail · frame · 反照率细节 / 微法线 · 地形块 | T3 地形块**反照率细节 / 微法线**所使用的「绝对整数格坐标」基准（每块一份，纯数据）。 |
| `app/src/test/java/com/spacetraveler/surface/gpu/TerrainChunkDetailFrameTest.kt` | terrain · chunk · detail · frame · test · 性质锁 | `TerrainChunkDetailFrame` 的性质锁（切片 F2 的"跨块连续"那一半）。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/AtmosphereDomeMesh.kt` | atmosphere · dome · mesh · 穹顶网格 · 地面天空 · 切片 | 地面天空的**穹顶网格**（切片 H，`t3-terrain-implementation-plan.md` §6.7… |
| `app/src/main/java/com/spacetraveler/surface/AtmosphereSky.kt` | atmosphere · sky · 切片 · 领域一半 · surface · 天顶份额 · 单通道上限 · 蔚蓝发亮 · 渐变带宽 | 地面天空的颜色与亮度**（切片 H 的领域一半，`t3-terrain-implementation-plan.md`… |
| `app/src/main/java/com/spacetraveler/surface/GroundSkyOrientation.kt` | 地表天空朝向, 表面角位移, σ 积分, 三层旋转, slerp 接管带, 极区退化, 贴地摆位姿态, 天顶送到正上方, 上下颠倒 | 地表世界天空朝向的**纯逻辑**（切片 H）：`σ = s/R` 表面角位移、`StageFromENU ∘ ENUFromBody ∘ BodyFromSky` 三层复合、与可见极限同一个 `t` 的接管带插值；外加贴地摆位要的船体姿态 `leveledShipAttitude`（`aligning(+Y → 当地天顶)`，写反就是整幕上下颠倒） |
| `app/src/main/java/com/spacetraveler/universe/adapter/SkyDome.kt` | sky · dome · 穹顶实体 · 地面天空 · 切片 · universe | 地面天空的**穹顶实体**（切片 H，`t3-terrain-implementation-plan.md` §6.7… |
| `app/src/test/java/com/spacetraveler/surface/AtmosphereSkyTest.kt` | atmosphere · sky · test · 纯函数锁 · 地面天空 · 切片 | 地面天空（切片 H）的**纯函数锁**。 |
| `app/src/test/java/com/spacetraveler/surface/GroundSkyOrientationTest.kt` | 角位移锁, 旋转复合, 接管带单调, 极区, 单位化 | 天空朝向的**纯函数锁**：`σ` 走向、三层复合与`slERp` 接管带的连续性与端点 |
| `app/src/test/java/com/spacetraveler/surface/LeveledShipAttitudeTest.kt` | 贴地摆位姿态, 天顶到正上方, 取逆判失败, 四个落点, 太平洋落点, 赤道不差一百八十度 | 贴地摆位姿态的回归锁（BUG-0148 第 2 次复现）：`R·当地天顶 = Stage +Y` 在四个落点成立、取逆写法必须被判失败、子点方向与 `SurfaceFrame.up` 同向 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceColorizerHazeTest.kt` | surface · colorizer · haze · test · 纯函数锁 · 距离雾曲线 | 距离雾曲线的**纯函数锁**（BUG-0123 复现 #3 的回归锁）。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/CloudDomeMesh.kt` | 云穹顶, 云密度烘焙, 顶点色, 透明混合, 覆盖度, 地面天空, 阶段 1.3, 模拟器版, 远云带, 仰角偏置, 地平线加密, domeVertexElevationRad, 份额随仰角, P2 | 地面天空的**云穹顶网格**：把 `CloudDomeShading` 的不透明度与相对亮度烘进整球顶点色，配透明混合叠到天空穹顶之上；2026-11-28 起仰角按地平线偏置分布（0–8° 行数 4→17）、底图份额随仰角从 1.0 退到 0.2。 |
| `app/src/main/java/com/spacetraveler/surface/CloudLayer.kt` | 体积云, 云密度, 覆盖度, 包络带, ENU 换基, 云基色, 视线步进, 真机版, 模拟器版, gpu-dual-path, compositeVolumeInto, SlabSpan, Scratch, 零分配, 三档步数, 昼夜因子, 地面遮挡, W2受光模型, 多散射 | 体积云的**领域层**：T3 云穹顶的覆盖度改读 `CloudField` 包络带并支持 ENU→天体坐标系换基，云量取 `PlanetAppearance.cloudCoverage`；`GpuCloudMarch.compositeVolumeInto` 是 CPU 光栅档的视线积分（5 步 / 0 步自阴影、`Scratch` 逐纹素复用零分配、撞行星本体即截断、夜侧只留遮挡），GPU 两档由 `planetSurface.glsl` / `planetSurfaceLite.glsl` 同参镜像 |
| `app/src/test/java/com/spacetraveler/surface/CloudFieldParityTest.kt` | 壳表一致, 频带一致, 阈值逐条, 穹顶天顶, 只改一侧就红, 密度比包络, 压出晴空, 细节链贡献, 145米, 2311米, 不许放大过1, 实心云核, 轨道足迹, 云量不变 | `CloudField` 与 `planetSurface.glsl` / `planetSurfaceLite.glsl` 的**逐条一致性锁**：4 壳高度、不透明度、亮度、5 档频率、13 个阈值，云穹顶天顶 = 站点法线，以及**行为锁**「包络有云方向上 `density/envelope` 的 p05 ≤ 0.5、p50 ∈ [0.40,0.85]、p95 ≤ 1.00」；足迹档位 100–1748 m **加** 145 m / 2311 m 两档（覆盖 60 km / 20 km 舷窗），51 px 以下的格子仍不在用例内（BUG-0136 §7） |
| `app/src/test/java/com/spacetraveler/surface/cloud/CloudShadowProjectionHarnessTest.kt` | 云影, 太阳方向偏移, 垂直投影, 同形IoU, 偏移量, 定量对照台, 灰度PNG, 低日角, 光程 | 云影投影几何的**定量对照台**（不是产品断言）：用同一个 `CloudField.Sampler.deckDensity` 在 120 km 地块上画「现实现（径向单点）」与「太阳方向偏移」两版影子，打印同形 IoU 与逐像素均差（2026-11-28 01:44 运行：60° = 0.729、20° = 0.583、10° = 0.475；径向实现恒为 1.000），并把灰度图写进 `build/cloud-shadow-projection/`；方案与落地见 `docs/plans/2026-11-28-cloud-shadow-option-analysis.md` |
| `app/src/test/java/com/spacetraveler/surface/CloudWarpMeasure.kt` | 云量测量, 晴实中, 实心比例, 足迹档, 糊斑, 拉对比试算, 18 482米, 77 802米, WARP_STRENGTH | 云浓淡的**统计量尺**（不是断言）：在 145 / 1 081 / 2 311 / 18 482 / 77 802 m 五档足迹上采样整球，打出「晴 / 实（>0.95）/ 中（0.05–0.95）/ 均值 / 梯度分位」；用于判「调节云参数到底动了哪一端」，实测基线见 BUG-0166。用 WARP_STRENGTH / OCTAVES 两档对照验证域扭曲强度对云块形态的影响 |
| `app/src/test/java/com/spacetraveler/surface/CloudLayerTest.kt` | 体积云, 覆盖度封顶, 种子确定, 云基色, 昼夜起落, 视线步进, 云带, 纯函数锁 | 体积云的**纯函数锁**：2D 覆盖度只在中高仰角出现且依赖种子确定、云基色随昼夜起落、真机视线步进只进云带且覆盖度封顶 |
| `app/src/main/java/com/spacetraveler/surface/SunDisk.kt` | 太阳盘, 半角, 角直径, 仰角亮度, 平滑阶跃, 地平线熄灭, 地面天空 | 地面天空的**太阳盘领域层**（Phase 2.2）：1 AU 处太阳盘半角 0.267°、按太阳仰角做平滑阶跃的亮度淡出（地平线以下熄灭）的唯一来源（纯函数，JVM 可测） |
| `app/src/test/java/com/spacetraveler/surface/SunDiskTest.kt` | 太阳盘, 地平线下零, 昼侧满亮, 平滑阶跃单调, 半角, 角直径, 纯函数锁 | 太阳盘的**纯函数锁**：地平线以下亮度为零、越过淡出带满亮、平滑阶跃单调、1 AU 半角 0.267° |
| `app/src/main/java/com/spacetraveler/surface/adapter/RingProxyAdapter.kt` | 星环代理, 透明尘层, UnlitMaterial, TRANSPARENT, 平台侧, RingProxyAdapter | `RingProxy` 的 **SDK 适配层**：把纯数据的星环网格（扁平环面 + 顶点色）建成一个透明尘层实体（`UnlitMaterial(TRANSPARENT)`），与球面代理同一套生命周期 |
| `app/src/main/java/com/spacetraveler/surface/RingProxy.kt` | 星环代理, 扁平环面, 径向剖面, sunLight, 行星影, 顶点色 RGBA, 径向64角向96 | T1 带的**星环代理**网格（纯函数）：扁平环面按 `RingSampler` 径向剖面烘顶点、把受光与行星影写进顶点 RGBA，径向 64 × 角向 96（阶段 2.4） |
| `app/src/main/java/com/spacetraveler/universe/AsteroidBelt.kt` | 小行星带, 主带, 2.1 到 3.3 AU, 24 行, 径向密度, 软边, 灰褐色 | 定义尘带的半径、径向密度和色调，按系统 ID 查找配置。当前只有太阳系配置主带。 |
| `app/src/main/java/com/spacetraveler/universe/BlackHoleTestSystem.kt` | 黑洞测试行星系, authored, 黑洞中心, 中子星, 白矮星, 伴生天体, 阶段3 | 阶段 3 的 authored 黑洞测试床：黑洞中心（10 M☉ 母星 → 3 M☉ 残骸）+ 中子星 0.5 AU + 白矮星 2.0 AU 两颗伴生天体绕转，只由 debug `bh` 直达、不进星图 |
| `app/src/main/java/com/spacetraveler/universe/PlanetRings.kt` | 有环行星, 土星环, 天王星环, RingPresets, 窄暗环, 其余无环 | 太阳系**有环行星**的星环来源（阶段 2.4）：土星 = `RingPresets("saturn")`、天王星 = 内联窄暗环 1.72–2.03 R，其余行星无环 |
| `app/src/test/java/com/spacetraveler/navigation/SystemAsteroidBeltTest.kt` | 尘带, 半透明, 亮度上限, 软边, 共面薄带, 跨星系, 退化输入 | 验证不同带宽和配色服从相同上限，远处保留软边，贴近带面时退化为单条薄带。 |
| `app/src/test/java/com/spacetraveler/surface/RingProxyTest.kt` | 星环代理, 径向范围, 卡西尼缝透明, 行星影, 垂直受光, 视觉事实锁 | `RingProxy` 的**视觉事实锁**（阶段 2.4）：规模 / 径向范围 / 卡西尼缝透明 / 行星影 / 垂直受光五条，锁住"法线取反 / 内外半径写反"这类让整条环消失的错误 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceClimateTest.kt` | 火星判干旱, 地球温和, 金星厚云, 色板无绿地, 远景色调红最大, 外观配方锁 | 气候档 → 外观配方的回归锁：四档判定、火星预置 = MARTIAN、`seaLevel = 0`、色板每段 R ≥ G、T0 色调 R > G > B |
| `app/src/test/java/com/spacetraveler/universe/AsteroidBeltTest.kt` | 主带规格, 内外缘, 圈数, 径向密度软边, 界外零, 只有太阳系, 线宽 | `AsteroidBelt` / `AsteroidBelts` 的**主带规格锁**（阶段 2.4）：内外缘/圈数、径向密度软边（内升外降、中间恒 1、界外 0）、只有太阳系有带、线宽 ≤ 轨道线半宽 |
| `app/src/test/java/com/spacetraveler/universe/BlackHoleTestSystemTest.kt` | 黑洞测试行星系, 伴生天体自发光, 无昼夜相位, 可锁定不可着陆, 白矮星映射, bh 命名 | 阶段 3 `BlackHoleTestSystem` 的单测：黑洞中心残留 3 M☉、伴生天体按序为中子星/白矮星、窗外伴生是自发光点且不被抵近距离放大、可锁定不可着陆、伴生命名走 B/C 惯例 |
| `app/src/test/java/com/spacetraveler/universe/PlanetRingsTest.kt` | 有环行星映射, 土星环, 天王星环, 其余无环, 映射锁 | `PlanetRings` 的**有环行星映射锁**（阶段 2.4）：土星 / 天王星有环、其余行星无环、环规格只对太阳系生效 |
| `app/src/test/java/com/spacetraveler/universe/BodyPositionContractTest.kt` | 运行时中心, 半长轴, 黄道面, 贴地量纲, 卫星中心, 伴星方位 | 检查行星与伴星的运行时位置、全部目录卫星中心的数量及月球贴地高度。 |
| `app/src/main/java/com/spacetraveler/surface/GroundSkyPalette.kt` | 白昼色, 气候档, 雾气同源, 线性光, 穹顶色, 临边雾, 天体大气色 | 地面雾、天空穹顶和临边散射共用线性光白昼色，优先取天体的散射参数。 |
| `app/src/test/java/com/spacetraveler/surface/GroundSkyPaletteTest.kt` | 气候档, 白昼色, 暖冷序, 火星尘色, 线性光 | 锁"地面天空色按气候档取"的纯函数：火星偏暖、类地偏冷、无大气近黑，并防 2026-11-18 那次"火星地面被染青绿"的回归。 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceSky.kt` | 窗面天空, 高度衰减, 标高8500, Rayleigh, Mie, 斜程, 地平线亮带, 尘霾偏色, 指数光学厚度, 太空黑, 与GLSL逐值镜像, BUG-0137 | GPU 窗面天空模型（`planetSurface.glsl` / `planetSurfaceLite.glsl` 的 `psSky` v2）的 Kotlin 镜像：辐亮度 ∝ `exp(−h/8500)` × 斜程 `1/max(cosθ,0.03)`，Rayleigh + Henyey-Greenstein 相位，`1−exp(−L)` 曝光；常量与两份 GLSL 的 `PS_SKY_*` **逐值相同**（只改一侧测试立刻红） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceSkyTest.kt` | 常量镜像锁, 行为锁, 60公里太空黑, 单调下降, 地平线比天顶亮, 昼夜, 火星偏暖, 恒亮占位不许回来, BUG-0137 | [SurfaceSky]（GPU 窗面天空 v2）的**常量镜像锁**与**行为锁**：解析两份 GLSL 的 `PS_SKY_*` 与 Kotlin 逐值比对，并锁住「60 km 天顶 < 0.02」「地面 ≥5×20 km」「0–60 km 单调」「地面天顶蓝>绿>红」「地平线 > 天顶」「夜间 0.005–0.05」「尘霾把天空染暖」；结构锁要求两份着色器都收 `eyeAltitudeM`、三处调用都传、v1 的 `mix(vec3(0.62,…))` 不许回来 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceStars.kt` | 夜空星点, 地平线气辉, 立方体面投影, 32位哈希, 高斯星核, 白昼不出星, 60公里无气辉, 与GLSL逐值镜像, BUG-0137 | GPU 窗面夜空星点与气辉的 Kotlin 镜像：视线落 6 面 × 60² 格网、哈希决定是否有星与星等、高斯核 `exp(−d²·4000)`、气辉随眼高密度在 60 km 之上消失；常量与两份 GLSL 逐值相同（只改一侧 `SurfaceStarsTest` 立刻红） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceStarsTest.kt` | 常量镜像锁, 函数体逐字, 夜面数得出星, 白昼不出星, 同方向稳定, 气辉贴地平线, 哈希范围 | [SurfaceStars] 的回归锁：解析两份 GLSL 比对 `PS_STAR_*` / `PS_AIRGLOW_*` 与函数体，并锁住「夜面能数出星」「白昼与地平线消光不出星」「同一天体方向永远同一颗星」「气辉只贴地平线且 60 km 之上没有」 |
| `app/src/main/java/com/spacetraveler/horizon/WorldHorizon.kt` | 天体世界视界, 大气包络, 标高, 1.2倍大气, 视界圈半径, 视界梯度限速, 强制退巡航, 无大气全透明, **视界球轮廓**, 贴临边外侧, 半径比 1.0166, 壳内不画, 眼在壳外, 轮廓圆 asin, 本体临边角差, 最小角半径 0.5度, 细线采样方向 | 天体世界视界：围绕每颗天体的大气包络球面（半径 = 地表 + 1.2×大气高度），以及它的三条产品推论（圈半径 / 限速上限 / 强制退巡航边界）；圈是**这颗球的轮廓**（球面切锥与球面的接触圆，角半径 `asin(R_h/d)`），与天体临边同轴、半径比恒为 `R_h/R` ⇒ 永远在临边外侧；`d ≤ R_h`（眼在壳内）不画。 |
| `app/src/main/java/com/spacetraveler/landing/LandingDescent.kt` | 自动降落, 下沉速度, 200米起, 5米悬停, 反应时间限速, 委托ReactionSpeedLaw, 不越底, 纯函数 | 自动降落的下沉速度剖面（纯函数）：委托 [ReactionSpeedLaw]，速度上限 max(h/5, 1 m/s)，5 m 为悬停底，逐帧积分不越底。 |
| `app/src/main/java/com/spacetraveler/landing/LandingDiskGeometry.kt` | 全息地形盘, 网格几何, 径向条, 同心圈, 起伏归一化, 7.5厘米, 纯函数 | 全息地形盘的网格几何（纯函数）：径向 + 同心条带拼成线框，局部起伏压到盘面 14% 以内。 |
| `app/src/main/java/com/spacetraveler/landing/LandingFootprint.kt` | 降落足迹, 起落架, 三点外接圆, 4.0221米, 实测几何, 足迹半径 | 降落足迹：三个起落架接地点构成三角形的外接圆（半径 4.0221 m 由 `ShipLandingGear` 实测值现算；旧 3.333 m / 站立高度 5 m / 14.4 倍已删）。 |
| `app/src/main/java/com/spacetraveler/landing/ShipLandingGear.kt` | 三接地点, 净空0.6646, 局部净空2.4283, 出舱口站立, 舱口邻域, 足迹4.0221, 最低局部Y, 原点高度, 显示缩放1.25, 放大飞船, hatchClearanceM, hullHalfWidthM | 起落架放下姿态的实测几何单一数值源：三点接触、机腹净空（全船）、出舱口局部净空（站立判据）、足迹半径、按显示缩放派生的原点高度 / 净空 / 包围盒半尺寸。 | |
| `app/src/main/java/com/spacetraveler/landing/LandingReadout.kt` | 降落读数, 按钮文案, 状态解释, 坡度, 起伏, 离地, 已格式化 | 驾驶台「降落」那一块的读数：判定档、坡度、起伏、离地高度、按钮可用性与文案，界面只负责画。 |
| `app/src/main/java/com/spacetraveler/landing/LandingSite.kt` | 降落判定, 船正下方一块, 37点采样, 最小二乘拟合, 30度坡度, 3米残差, 太陡, 太崎岖, 平面拟合, 洋面可降落, 海面足迹, 接触面高度 | 能不能在这里降落：对船正下方足迹内的 37 点做最小二乘平面拟合，判坡度 ≤30°、起伏 ≤3 m、离地 ≤200 m。 |
| `app/src/main/java/com/spacetraveler/landing/ReactionSpeedLaw.kt` | 反应时间限速, 距离除五, 一秒每米下限, 降落与起飞共用, 指数段, 解析时长, 不穿模 | 反应时间限速（降落末段与起飞共用一条律）：速度上限 = max(h / 5 s, 1 m/s)，并给出解析时长与逐帧推进。 |
| `app/src/main/java/com/spacetraveler/platform/CabinLayoutStore.kt` | 舱内装置, 摆位持久化, 重启沿用, SharedPreferences, 合理性夹取, 设置平板, 星图桌, 布局口径版本, 旧存档作废, 坐标空间 | 舱内装置（设置平板 / 全息星图桌 / 座舱三件套）的摆位持久化：跨会话存取位姿，读回时做量程合理性校验，并按**坐标口径版本**丢弃旧口径的存档。 |
| `app/src/test/java/com/spacetraveler/platform/CabinLayoutStoreVersionTest.kt` | 布局口径版本, 旧存档作废, 无版本按0, 抬版本, 坐标空间迁移, 26厘米 | 锁：只有当前坐标口径写下的舱内布局存档才允许放回场景；无版本键的老存档（按 0 处理）与将来抬版本的旧数一律拒绝。 |
| `app/src/test/java/com/spacetraveler/horizon/WorldHorizonTest.kt` | 世界视界, 包络数值, 圈角半径, 轮廓 asin, 圈恒在临边外, 2Rh 三十度, 壳内不画, eyeOutsideHorizonShell, 单调收缩, 0.5度画线闸, 滞回, 限速梯度, 退巡航边界, 无大气下限, BUG-0144, BUG-0146 | 世界视界三条推论的锁：包络半径、**圈角半径（视界球轮廓 `asin(R_h/d)`，`d = 2R_h` 时 30.00° vs 本体 29.46°）**、眼在壳内不画（`d ≤ R_h`）、随距离单调收缩、0.5° 画线下限、限速梯度单调与退巡航边界。 |
| `app/src/test/java/com/spacetraveler/universe/SkyRingAxisTest.kt` | 环轴单测, 飞行域乘一次, 贴地域天顶, 贴地域天底, 无天顶退回飞行域, 退化输入, 零向量, BUG-0145 | 辅助环（逃逸圈 / 视界线）取世界轴的唯一入口：飞行域只乘一次天球旋转、贴地域用当地 ENU 天顶并彻底脱离姿态、退化输入不产生 NaN 或零向量。 |
| `app/src/test/java/com/spacetraveler/landing/LandingSiteTest.kt` | 降落判定, 平坦地面, 20度可落, 29.5度可落, 40度太陡, 巨石太崎岖, 超200米, 外接圆半径, 共线退化, 下沉速度 | 降落判据的回归锁：坡度 / 起伏 / 高度三档判定、外接圆半径、共线退化、自动降落剖面单调减速。 |
| `app/src/test/java/com/spacetraveler/landing/LandingDescentTest.kt` | 下沉下界, 盆地落点, 5米悬停, 一步不越底, 单调剖面, 收敛步数, 每帧夹零 | 自动下降剖面的回归锁：**地形高度不影响能不能降到 5 m**（盆地 −3 686 m 落点也收敛）、单帧不许穿到悬停高度以下、速度随剩余高度单调且落在贴地/起步区间、收敛步数不超过 4 800。 |
| `app/src/test/java/com/spacetraveler/landing/ReactionSpeedLawTest.kt` | 限速律, 下限接管, 起飞二十秒, 两百米二十三点四秒, 解析与逐帧一致, 非法帧长 | 限速律的回归锁：速度上限、1 m/s 下限接管区间、起飞 5→100 m ≈ 20 s、200 m 降落 ≈ 23.4 s、解析时长与逐帧推进一致。 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/VertexStageProbe.kt` | 顶点阶段, Geometry Modifier, spatial:vertex, 顶点色插值, Geom Color, 逐顶点hash, 合成判定, 片元格子 | 顶点着色器阶段探针：验证 Custom Function 能否驱 Geometry Modifier、结果能否经顶点色插值到片元的 Geom Color 读回，并用逐顶点 hash 的 Gouraud 形态区分顶点阶段与片元阶段。 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/VertexTextureProbe.kt` | 顶点采样, 贴图采样, image 节点, position 造UV, 品红基准, 纯色vs渐变, 64×64下限, 路径C | 顶点阶段贴图采样探针：三个立方体（品红基准/片元采样/顶点采样）用同一张四色图，以"硬边纯色 vs 连续渐变"判定采样发生在哪个阶段。 |
| `app/src/main/java/com/spacetraveler/surface/TerrainRelief.kt` | relief · 生成途径 · 真实高程 · DEM · 基座 · 细节 · 混合 · 海平面覆盖 · 振幅偏好 · 反照率 · albedoInto · 底色契约 · 权重归一化 · realElevationShare | 将球面方向映射为相对振幅的归一化高程，向渲染提供程序化、真实高程或混合途径的 DEM 权重。 |
| `app/src/test/java/com/spacetraveler/surface/TerrainReliefContractTest.kt` | relief · 契约锁 · 南北镜像 · 陆海反转 · 足迹截止 · 频带过渡 · 混合权重 · 非法标识 · 底色契约 · 无颜色成员 · 不压暗 | 校验高度场途径、南北纬样点和频带过渡与地形契约一致。 |
| `app/src/main/java/com/spacetraveler/math/PhaseBasis.kt` | 相位基, 观察者方向, 东-北-外, 右手正交, 贴图朝向, 过期相位不烘, 气巨条带, 地球真皮肤 | 相位基**：把「天体固定系里哪个方向正对观察者」表达成东 / 北 / 外三个右手正交轴；T0 圆面烘哪半球、T1 球面代理采哪块皮肤都读它，两处必须同一份 |
| `app/src/main/java/com/spacetraveler/math/SkyToBodyFrame.kt` | 天球系, 天体固定系, 抵近方向, 经度镜像一百八十度, 换系唯一入口, 相位基一起换, 非洲错成太平洋, BUG-0149 | 天球系（Stage 窗面朝向）↔ 天体固定系（贴图 / 地形 / 太阳所在的球坐标）的**唯一**正交映射：`toBody` / `toSky` / `basisToBody`；方向与相位基都从这里换，不许各处自己叉乘 |
| `app/src/main/java/com/spacetraveler/universe/adapter/EarthDiscRefresher.kt` | 按观察者重烘, 地球圆面, 角度阈值, 在途去重, 烘完应用, 丢掉过期请求, 重烘缓存键, 换半球 | 地球圆面（T0）按**观察者相位基**重烘的调度器与判据（BUG-0149 方案 A）：只有相位转够角度才重烘、在途不叠任务、烘完只应用最新一次；`EarthDiscRefreshPolicy` 是它的纯函数判据 |
| `app/src/test/java/com/spacetraveler/math/PhaseBasisTest.kt` | 相位基自检, 正交右手, 观察者正对, 极点退化, 三轴顺序 | 相位基的回归锁：三轴正交右手、观察者方向落在 outward、退化输入不崩 |
| `app/src/test/java/com/spacetraveler/math/SkyToBodyFrameTest.kt` | 换系往返恒等, 抵近方向不变, 经度镜像, 相位基同号, 撒哈拉不落到太平洋, BUG-0149 | 天球系 ↔ 天体固定系的回归锁：往返恒等、抵近方向在两个系里指同一处、相位基换系后仍正交、$23°N 10°E$ 不会被映到西半球 |
| `app/src/test/java/com/spacetraveler/universe/EarthDiscRefreshPolicyTest.kt` | 重烘阈值, 小角度不重烘, 转够才重烘, 退化相位, 重烘判据 | 圆面重烘时机判据的回归锁：转得不够不烘、转够必烘、病态输入返回不烘 |
| `app/src/test/java/com/spacetraveler/universe/DiscAtlasHistoryTest.kt` | 图集回归, 云量变化, 旋转, 纹素容差, 领取, 释放 | 验证匹配精度、最近使用顺序与清理时的所有权。 |
| `app/src/test/java/com/spacetraveler/surface/CloudFieldVolumeTest.kt` | 体积云, 垂直剖面, 云带上下沿为零, 跨层连续, 体积密度只在云带内, 三档步数浓淡一致, 面积平均, 顶点插值偏差 p99, 面积平均不改云量, 云带区间零长度, BUG-0156 | 体积云与顶点面积平均的纯函数锁：剖面在 2 / 13 km 为 0 且逐层连续、密度只在云带内非零、5 / 8 / 16 三档步进的不透明度差 < 0.12、顶点色面积平均把插值偏差 p99 压到 0.10（判据 < 0.20 且 < 旧值一半）且不改变整体云量 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/SurfaceSunPhase.kt` | 太阳相位, 当地天顶, 仰角覆盖, 方位不动, 贴地取证, T3锚点优先, zenithOf, 投影扣天顶 | 贴地取证的**太阳相位覆盖**：把主星方向相对**当地天顶**的仰角换成给定值、方位角保持不变；`zenithOf(t3Anchor, placement)` 让 **T3 实际锚点方向**优先于调试摆位写入的天顶（BUG-0150 复发），缺省退回旧常量 `(0,0,−1)` |
| `app/src/main/java/com/spacetraveler/math/AstronomicalUnit.kt` | astronomical · unit · 定义值 · math | 天文单位的换算常数（IAU 2012 定义值）。 |
| `app/src/main/java/com/spacetraveler/math/WindowViewport.kt` | window · viewport · Stage 坐标 · 一扇舷窗 · 坐标 · math | 一扇舷窗在 **Stage 坐标**里的平面位姿（米）。 |
| `app/src/main/java/com/spacetraveler/planet/BodyScale.kt` | 尺度, 半径, 重力, 气候, 旧地形种子, 外观身份, 图集缓存键 | 传递真实天体尺度和地形参数，分开提供外观采样种子与原有资产键。 |
| `app/src/main/java/com/spacetraveler/planet/LandingVisualProfile.kt` | landing · visual · profile · 降落近域 · 一个天体 · 阶段 | 一个天体在**降落近域**里按哪套规则被对待（阶段 L0）。 |
| `app/src/main/java/com/spacetraveler/planet/LandingPermission.kt` | 登陆许可, 天体类别, 主分支只开放类地行星, 代码常量, 用户不可见, BODY_NOT_PERMITTED, lab 分支 | 天体**登陆许可**：这一版允许降落并进入近域的天体类别集合（唯一开关，代码常量）。 |
| `app/src/test/java/com/spacetraveler/planet/LandingPermissionTest.kt` | 登陆许可锁, 只开放类地行星, 四类拒绝, 类别映射, 读数 | 登陆许可的**产品口径锁**：主分支必须只有类地行星，关闭集与类别映射逐项断言。 |
| `app/src/main/java/com/spacetraveler/planet/PlanetSurfaceKind.kt` | planet · surface · kind · 表面类别 · 有没有固体地表 · 有没有云顶 | 一颗行星用哪种**表面类别**：有没有固体地表、有没有云顶。 |
| `app/src/main/java/com/spacetraveler/planet/SurfaceClimate.kt` | 气候, 海平面, 大气, 临边散射, LimbScattering, 云量, 薄霾, 色调 | 表面气候决定海平面与云层，另列九种可见大气散射参数。 |
| `app/src/main/java/com/spacetraveler/planet/SurfaceStyle.kt` | 外观身份, 目录来源, 推断, 冰面, 熔岩, 28 类, 五段色板, 纹理种子 | 定义视觉环境和 28 类行星色板，按完整路径计算 64 位外观种子并保留原资产键。 |
| `app/src/main/java/com/spacetraveler/planet/AtmosphereProfile.kt` | 大气剖面, 理想气体, 标高, H = RT/μg, 光学厚度, Rayleigh, 尘霾, Mie, 云壳高度, 按重力插值, 地球 火星 金星, 来源可追溯 | 逐天体大气剖面（`P2-B6`，领域层纯数据）：成分 / 温度 / 重力 / 标高 / `τR(G/B)` / `τM` / `mieG` / 云壳上下沿 / 云量 / 来源；`of(body)` 按气候档取原型再按**该天体重力**缩放标高与光学厚度、按 `H` 缩放云壳 |
| `app/src/test/java/com/spacetraveler/planet/AtmosphereProfileTest.kt` | 标高对公开值, 地球 8.4 km, 火星 10.8 km, 金星 16 km, 重力反比, 云壳按 H 缩放, 无大气为零, 来源非空 | 大气剖面的纯函数事实锁（7 例）：三个原型的标高与公开值差 ≤ 5%，`H ∝ 1/g`、`τ ∝ 1/g`、云壳 ∝ `H`，来源字段可追溯 |
| `app/src/main/java/com/spacetraveler/porthole/ProxyBodies.kt` | 行星代理, 网格缓存, 跨窗共用, 淡入淡出, 换带, icosphere, 代理来源 | 行星球面代理（T1）的网格缓存与跨带淡入淡出状态：同一颗天体的 icosphere 在所有窗之间共用一份 GPU 资源。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyLayerPreload.kt` | 异步天空层, 星点, 晕圈, 深空, 网格交接, 延迟挂载 | 串行生成五类独占网格，按星系或亮度淘汰过期结果。 |
| `app/src/main/java/com/spacetraveler/porthole/ArrivalRingPreload.kt` | 跃迁预取, 黑洞, 吸积环, 落点种子, 超时 | 在落点装载期准备过渡吸积环并按种子交给星体层。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyLayers.kt` | 天穹, 环, 环轴, 朝向量化, 包围盒, 分层姿态, 提交节流, 重试 | 天穹 / 环这些**分层**要素的姿态与透明度：环轴基、朝向量化键、天穹包围盒、逐层展示参数、补建重试。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyRig.kt` | 每窗天球, 宇宙世界, 共享星空, 圆面实体表, 挂载, 拆卸, 窗位姿 | 一扇窗自己的**天球装配**（`SkyRig`）与跨窗共用的宇宙世界（`SharedUniverseWorld`）；世界状态里存每天体的天球圆面实体。 |
| `app/src/main/java/com/spacetraveler/porthole/SurfaceWindowRaster.kt` | 窗面, 曲壳带, 光栅任务, 待取回, 节流, 外周窗, 出图判据 | 一扇窗的 T2 曲壳带实体、光栅任务队列与外周窗节流判据。 |
| `app/src/main/java/com/spacetraveler/tablet/ActivityPoseSample.kt` | activity · pose · sample · tablet | 一帧判档用的头姿采样（`PortholeEditorHost.activityPoseSample`）。 |
| `app/src/main/java/com/spacetraveler/tablet/flightdemo/FlightDemoScript.kt` | flight · demo · script · 演示脚本 · 组合根 · 自动演示 | 组合根的**演示脚本**：自动演示 / 档位钻取 / 跃迁钻取三张时间表与它们的段类型。 |
| `app/src/main/java/com/spacetraveler/tablet/NavPortalDecorator.kt` | nav · portal · decorator · 窗外侧导航球 · 宇宙世界附加层 · tablet | 窗外侧导航球的"宇宙世界附加层"：建世界时挂一份镜像，拆世界时把引用丢掉。 |
| `app/src/main/java/com/spacetraveler/tablet/StarPortholeUniverse.kt` | star · porthole · universe · 实现 · tablet | `RealPortholeUniverse` 的实现：把 `porthole` 的星空能力接到渲染层。 |
| `app/src/main/java/com/spacetraveler/tablet/surface/SurfaceBandAssembly.kt` | 曲壳带, 地面, 几何装配, 着色请求, 画家, 太阳方向, 天穹模型, 云穹模型, 伴星距心, 稳定标识, 外法线, BUG-0436 | T2 曲壳带 / T3 地面的**几何与外观装配**：几何、着色请求、画家、太阳方向、两个穹顶模型缓存。按目标身份匹配伴星，使用自身球心和接触半径。 |
| `app/src/main/java/com/spacetraveler/tablet/SurfaceBandGeometry.kt` | 近域分带, 眼到天体距离, 物理半角, 生效带 | 当前生效的**近域分带几何**：眼到天体的距离、方向、物理半角。 |
| `app/src/main/java/com/spacetraveler/tablet/TelemetryText.kt` | 纯文本格式化, 驾驶台, 调试日志, 标量输入输出 | 驾驶台 / 调试日志用的**纯文本格式化**：不读任何状态，输入输出都是标量。 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereLinesVisibilityTest.kt` | 线条开关, hud hide, nav lines, 读数口径, auto 跟随, BUG-0162 | 球面线条总开关的锁（BUG-0162）：强制开 / 强制关 / auto 跟随 HUD / 读数文本一处口径。 |
| `app/src/test/java/com/spacetraveler/universe/EarthDiscCloudTest.kt` | T0 圆面, 带不带云, 混入比例上限, LOW_RES_CLOUD_ALPHA, proxyDensity, 边缘退场, 云量为0 | T0 圆面云的回归锁：远看地球必须有云、混入比例与 T1 同值、逐点等于同一份 CloudField、圆盘边缘云退场 |
| `app/src/main/java/com/spacetraveler/surface/T2TakeoverGate.kt` | 换带, 接管门, 交接, 空窗, 黑帧, 逐窗就绪, 连续确认帧, 休眠窗, 夜面余弦, 退回代理, 接管可回收, 防抖 | T1 球面代理什么时候可以交给 T2 窗面、什么时候必须收回：逐窗三态就绪 + 连续 2 帧确认挡住"代理已淡走、窗面还没画"，接管后连续 3 帧缺内容则退回代理挡住"接管粘住不回收"（BUG-0157 根因 D 及其镜像情形）。 |
| `app/src/test/java/com/spacetraveler/surface/T2TakeoverGateTest.kt` | 回归锁, 三扇窗缺一, 连续确认, 中途丢内容, 休眠窗豁免, 帧数封顶, 夜面判据, 退回代理, 抖动防抖 | 接管门的时序锁：内容缺一扇 / 确认不够 / 中途丢失 / 休眠窗 / 接管后失内容退回 都必须是可失败的断言。 |
| `app/src/test/java/com/spacetraveler/universe/SkyLayerBoundsTest.kt` | 星点球壳, 晕圈同盒, 深空层, 轨道环, 天体代理, 星系盘四边形, 盒心必须在原点, 包住每个顶点, BUG-0164, 整层不画, fragPos 随盒心偏移 | [BUG-0164 §12] 回归锁：星点核心 / 晕圈 / 深空层 / 轨道环 / 天体代理 / 星系盘四边形的 `BoundingBox` 盒心必须是 `Vector3.ZERO`，且新盒严格包住原有全部顶点；星点两层必须共用 `starShellBoundingBox` |
| `app/src/test/java/com/spacetraveler/surface/PlanetQuadBoundsTest.kt` | 窗面四边形, 行星地表, 盒心必须在原点, 关于原点对称, 包住单位四边形, 深度半尺寸为正, BUG-0118, fragPos, 对象空间原点 | [BUG-0164 §12] 回归锁：行星窗面四边形的盒心必须是 `Vector3.ZERO`；盒心参与对象空间原点（`fragPos`），非对称盒会让地表采样整体偏移 |
| `app/src/test/java/com/spacetraveler/porthole/AtmosphereDomeBoundsTest.kt` | 天穹包围盒, 盒心必须在原点, 包住每个顶点, 云穹顶共用盒函数, 退化盒, BUG-0164, 旋转后整层消失 | [BUG-0164] 回归锁：`BoundingBox(中心, 半尺寸)` 的盒心必须是 `Vector3.ZERO`（只查「盒包住原点」会漏判，错盒边界恰好穿过原点），并锁住天穹 / 云穹顶的每个顶点都被包住 |
| `app/src/test/java/com/spacetraveler/porthole/ProxyBodyClaimTest.kt` | 天体认领回归锁, 母星系认同名, 生成行星系按 bodyId, 旧口径必落空, 没有这一颗, 老快照退回比名, BUG-0180 | `proxyBodyClaimOf` 的回归锁：先断言"只比 label 必落空"再断言新口径成功，修前必红 |
| `app/src/test/java/com/spacetraveler/porthole/CruiseBodyCacheTest.kt` | 同名换系, 重置计时, 取消锁定, 忙时重试, 预取优先级 | 验证实例失效与锁定预取的时序。 |
| `app/src/test/java/com/spacetraveler/porthole/PlanetProxyPreparationTest.kt` | 慢采样, 在途合并, 换系, 旧结果, 锥外, 同档光照, 细分隔离 | 核对预取不提前显示，同档光向或体固朝向改变也不接收旧采样。 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceQuadCoverage.kt` | 覆盖角, 窗角, 圆面铺满, 假天空, 接管角, 偏心 | 判定逐像素窗面四边形能否安全接管远处天体：圆面铺满整窗才接管，否则窗角会糊掉星空 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceQuadCoverageTest.kt` | 覆盖角, 窗角, 铺满, 退化, 偏心 | 锁住覆盖判据的几何边界，含眼贴窗面这类退化输入 |
| `app/src/main/java/com/spacetraveler/surface/adapter/PlanetLimbHalo.kt` | 临边光晕, 大气外圈, 剪影以外, 加法圆环, 向阳侧, 散射强度, 贴图, 圆面附属件, 显隐去重 | 使用 256² 渐变贴图模拟受光侧较亮的临边散射，强度和颜色由天体提供，圆面负责摆位和显隐。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SkyDiscPreload.kt` | 行星圆面, 临边光晕, 环纹理, 预加载, 世界隔离 | 在后台按世界准备可共享的只读几何与环纹理，首显未就绪时保留逐件创建路径。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/DiscSpan.kt` | 圆面停放, 临边光晕, 隐藏缩放, 飞越残影 | 隐藏时把圆面与光晕缩到毫米级，显示时恢复直径。 |
| `app/src/test/java/com/spacetraveler/surface/adapter/PlanetLimbHaloTest.kt` | 径向分布, 剪影以内不发光, 贴边满强度, 外径归零, 单调不增, 中点 0.5, 内侧羽化, NaN | [PlanetLimbHalo] 的纯函数锁：`limbHaloGlow` 在剪影内 0、贴边 1、1.16 R 处 0、跨剪影连续 |
| `app/src/main/java/com/spacetraveler/surface/SkyOptics.kt` | 天空光学修正, 臭氧吸收, Chappuis, airMass 夹取, 多次散射补偿, 阴天压暗, 去饱和, 云量耦合, 上限26%38%12%, W7 | 天空的**光学修正项**（纯函数）：臭氧透射 `exp(−τ·airMass)`、多次散射增益（1 + 12% 封顶、三通道同乘不改色相）、阴天压暗与去饱和（26% / 38%，只由云量驱动）；不改散射模型本身，只乘在 `AtmosphericSky` 的结果上 |
| `app/src/main/java/com/spacetraveler/surface/CloudDomeShading.kt` | 云穹顶, 顶点色, 不透明度, 相对亮度, 自阴影, 云底暗, 多次散射, 足迹, 晴空早退, 透明混合, 远云带, ElevationBand, 仰角封顶, farBandOpacityCap, domeAlphaShare, 白墙, 空气透视 | 逐顶点算「这条视线被云挡住多少 + 云自身有多亮」，供云穹顶网格烘进顶点色的 alpha 与 RGB；2026-11-28 起仰角开门拆两档（远带 1.2°→3.0° + alpha 封顶 0.36→1.0；近带 8°→22° 不动），底图份额随仰角从 1.0 退到中高天的 0.2。 |
| `app/src/main/java/com/spacetraveler/surface/SunDirectionChange.kt` | 太阳方向, 换日, 点积阈值, 不重建, 端口重写, 跨帧比较 | 判「太阳方向这一帧变了没有」：同一个方向必须判成没变，否则每帧重写全部槽位端口 / 重建网格（BUG-0169）。 |
| `app/src/test/java/com/spacetraveler/surface/CloudDomeShadingTest.kt` | 云底比云顶暗, 地平线不写, 无云量不写, 不越界, 天顶即法线, 方位换基, 足迹方向性, 远云带上限单调, 地平线不饱和, 条带 p50, 份额随仰角, 粒子层不吃3到8度 | 云穹顶顶点色的回归锁：云必须有明暗层次、晴空与地平线下必须不写颜色、ENU 换基正确、足迹随仰角变大；2026-11-28 起另锁远云带（上限单调 / 地平线不饱和 / 0–8° 条带 alpha p50 ∈ [0.15,0.55] / 份额单调下降 / 近带门槛不动）。 |
| `app/src/test/java/com/spacetraveler/surface/SunDirectionChangeTest.kt` | 同向判不变, 小角变不触发, 阈值, 非单位向量, NaN | 锁住 BUG-0169 的判据：同一个太阳方向必须判成没变，位移超过阈值才判变。 |
| `app/src/test/java/com/spacetraveler/surface/CloudDomeSkyCoverageTest.kt` | 晴空格子, 0 顶点合法, 钉点, 60S 30E, 整片有云, 整片晴空, 云场最低频, 2715km, 盆地锚点, 海面锚点, 同片云 | 锁住「云团 0 顶点不等于通道坏」：同一云量下必须**同时**存在整片晴空与整片有云的落点（钉点 60°S/30°E 必须有云、顶点数为 12 的倍数），并锁住海面与盆地锚点给出同一片云（BUG-0167 §17/§25）。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/CloudPuffMesh.kt` | 云团粒子, 软边椭圆, 12 边扇形, 四圈 49 顶点, 幂律尺寸, 竖塔, 片内上下明暗, 白点拉伸, 对比度, 盘心透明度, 顶点 alpha, 朝观察者, 不绑贴图, 58.8k 顶点, 对比度重标定, 白点086, 仰角上限80度, 中位17度, 避开极点, deck 传参, 边缘半透明, 逐顶点细节密度, 薄厚, alpha 上限094, 径向单调不增 | 生成「穹顶 + 粒子」里粒子那一半：上千片朝向观察者的软边扇形椭圆（alpha 从盘心 0.94 降到边缘 0，软边用几何做、不绑贴图），补掉底云顶点色插值出来的直线边；半角幂律抽样、厚云沿竖直叠成 2–3 节塔、片内按竖直位置给 ±22% 亮度，片间亮度绕白点拉伸（不是整体乘倍数，避免被钳位压平）；2026-11-28 起四圈 + 逐顶点细节密度，云内有薄厚、边缘半透明。 |
| `app/src/test/java/com/spacetraveler/surface/adapter/CloudPuffMeshTest.kt` | 幂律尺寸, 上缘比下缘亮, 明暗跨度, 钳位占比, 盘心盖得住, 盘心最实, 外圈归零, 壳半径在界内, 同种子同云, 云量单调, 零云量不出片, 不带 UV, 径向单调不增, 内部薄厚, 实心与半透明份额, 完全不透明上限 | `cloudPuffMeshModel` 的 13 条纯函数锁：扇形结构、逐半径 alpha 单调不增 + 盘心最实 + 外圈 alpha = 0、尺寸幂律与离散度、片内上亮下暗、片间明暗跨度与钳位占比、盘心 alpha 下限、片内薄厚（同一圈 12 点拉得开）、alpha 分布（实心 / 半透明 / 归零）、单顶点上限 0.94、壳半径不越界、确定性、云量单调、晴空不出片。 |
| `app/src/test/java/com/spacetraveler/surface/SkyCloudRayVisibilityTest.kt` | 天空视线, 过云区, 晴空站点, 逐站点分得开, 15N, 23N, 二十度仰角一圈, 288 条 | `GpuCloudMarch.compositeVolumeInto` 在**天空射线**上的站点点锁：15°N 0°E（过云区）平均不透明度必须 > 0.40、23°N 10°E（副热带干旱带）必须 < 0.05、两者差 > 0.30。它绿而设备天空像素仍为 0 ⇒ 缺陷在 GLSL 侧（BUG-0167 §23）；它红 ⇒ 先在 Kotlin 侧修。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandShipOpsParseTest.kt` | 验闸入口, 经契约请求, 停靠闸探针, 裸指令即 status, 档位名校验, 未知子指令拒绝, 不走后门 | `shipops` 指令解析的回归锁：裸指令等价 status、`tier` 必须带合法档位、`abort` 被接受、未知子指令整条拒绝。 |
| `app/src/main/java/com/spacetraveler/flight/PassedByRecord.kt` | 飞越, 不是错过, 不换天, 清目标, 保档保速, 死路兜底, 缺口 #7, DEAD_END 不可达 | 一次**飞越**的记录：到了这一级但无处可落 —— 不停靠、不降档、不换天，只放开锁定继续飞；与「错过（`MISSED`，充能没完成）」分开记账 |
| `app/src/main/java/com/spacetraveler/universe/ArrivalPreloadTimeout.kt` | 预加载超时, 15 秒, 门 1 永不开, 缺口 #22, 放行到站, 纯函数, 7.9 秒依据 | 落点天体预加载的**超时判据**：超过 15 s 一律转 `Failed` 放行门 1，避免后台任务卡住时飞船一直飞 |
| `app/src/main/java/com/spacetraveler/universe/ArrivalTierPin.kt` | 抵达帧定档, 定档一次, 扑面终点角径, 解档, 到期兜底, 白闪满盖, 幂等, BUG-0208 | 抵达帧定档状态机（`ArrivalTierPin`）：到站帧按**扑面终点**角径定档一次、整段扑面不再换档、扑面结束 / 出系 / 到期三路解档，输出 `ASSEMBLY: 定档` / `解档` 行 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionPassedByTest.kt` | 正常到站不误记飞越, 孤立行星系, drainPassedBy 空表, 一次消费, 兜底路径 | 飞越记录的回归锁：正常到站（`TERMINAL`）**不许**留下飞越记录，队列取出即清空。飞越分支本身现网不可达，只锁"不该记"这一侧 |
| `app/src/main/java/com/spacetraveler/universe/ProceduralSkyFallback.kt` | 烘不出来, 改黑底, 不保留旧天, 三态, 注册两次失败, 缺口 #22, 纯函数 | 程序化天图**烘不出来 / 绑不上去**时窗外该拿什么当底图：三态（`READY` / `BAKING` / `FAILED`）映射到换图 / 保留 / 黑底，杜绝"上一颗星系的天继续挂着" |
| `app/src/test/java/com/spacetraveler/universe/ProceduralSkyFallbackTest.kt` | 三态映射, 失败改黑底, 烘焙中保留, 就绪换图 | `ProceduralSkyFallback` 的回归锁：三种阶段各自的底图做法不许串档（缺口 #22 后半） |
| `app/src/main/java/com/spacetraveler/flight/FlightSave.kt` | flight · save · 飞行存档 · 缺口 · 滚转 · 上方向 · upDirection | 飞行存档**：重启后把飞船放回原处所需的最小状态（缺口 #9）。 |
| `app/src/main/java/com/spacetraveler/flight/FlightSaveCodec.kt` | flight · save · codec · 文本编解码 · 纯函数 · v2 · v1 兼容 · 滚转 | [FlightSave] 的文本编解码（纯函数，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/math/AngularSize.kt` | angular · size · 角半径 · 唯一算法 · math | 天体在窗外的**角半径**（度）的唯一算法。 |
| `app/src/main/java/com/spacetraveler/math/AstronomicalScale.kt` | astronomical · scale · 全项目唯一一份 · 光年 · 秒差距 · math | 光年 / 秒差距 / 天文单位之间的换算常数（**全项目唯一一份**）。 |
| `app/src/main/java/com/spacetraveler/math/UniversalPosition.kt` | universal · position · 全局语义位置 · 飞船 · 任意天体 · 单位光年 | 飞船（或任意天体）的**全局语义位置**，单位光年，原点 = 星图原点（银河系中心）。 |
| `app/src/main/java/com/spacetraveler/flight/FlightSaveStore.kt` | 飞行存档, 开场勾选, 已见课程, 冷启动, 清档 | 保存航行进度，分别读写开场偏好和已展示的教程主题，清档时重置。 |
| `app/src/main/java/com/spacetraveler/starmap/HomeReturnTargets.kt` | home · return · targets · 返航目标 · 离开母星系 · 银河系 | 返航目标**：离开母星系之后，把「银河系 → 太阳系」这一对目标算成可跃迁目标。 |
| `app/src/main/java/com/spacetraveler/universe/BodyAddress.kt` | body · address · 天体地址 · 分层 · 小版 · 链条指名 | 分层的**天体地址**（ADR-0003 §2.1.1 的最小版）：用 id 链条指名"宇宙里的哪一层"。 |
| `app/src/main/java/com/spacetraveler/warp/WarpAddress.kt` | warp · address · 唯一换系出口 | `WarpLocation` ⇄ [BodyAddress] 的**唯一换系出口**。 |
| `app/src/test/java/com/spacetraveler/flight/FlightSaveCodecTest.kt` | flight · save · codec · test · 缺口 · 滚转 · v1 兼容 | 飞行存档编解码的回归锁（P1-A7，缺口 #9）。 |
| `app/src/test/java/com/spacetraveler/math/AstronomicalScaleTest.kt` | astronomical · scale · test · 缺口 · math | 天文换算常数与角径算法的回归锁（缺口 #33）。 |
| `app/src/test/java/com/spacetraveler/starmap/HomeReturnTargetsTest.kt` | home · return · targets · test · 缺口 · starmap | 返航目标的回归锁（P1-A7，缺口 #8）。 |
| `app/src/test/java/com/spacetraveler/warp/HomeReturnTargetingTest.kt` | home · return · targeting · test · 能不能真的被锁到 · 返航目标 | 返航目标**能不能真的被锁到**的接线锁（P1-A7，缺口 #8）。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapTierMarks.kt` | 四角括号, 六边形环, 三角环, 8 段, 6 段, 3 段, 锁定优先于层级, 缺口 #21b, 纯函数 | 星图三层结构的**形态标记**：星系团 / 星系 / 行星系用三种不同的几何（8 / 6 / 3 段），不靠文字；形状判定只认一个入口 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapTierMarksTest.kt` | 段数 8 与 6 与 3 两两不同, 端点不出包围盒, 括号共用角点, 缺口 #21b | 星图三层形态标记的事实锁：段数两两不同 ⇒「形状可区分」成为可断言性质 |
| `app/src/test/java/com/spacetraveler/surface/BandPaletteHomologyTest.kt` | 底色通道差 1e-4, 30 km 足迹, 同源外观, 缺口 #10 屏侧, 缺口 #18 | T1 / T2 **底色同源**的事实锁：同 `(φ,λ)`、同 30 km 采样尺度下两带底色差 ≤ 1e-4 |
| `app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceLandformPorts.kt` | 五槽, 地貌端口, 盐认领, 强度特征尺度密度, 精确性, 槽装不下, landformPortsOf, exact | 把地貌配方装进着色器的**五个固定槽**（大坑 / 中坑 / 峡谷 / 火山 / 沙丘）：按盐认领、溢出与未知盐判为不精确；`exact == false` 是 `supportsGpuPath` 唯一残留的地貌判据 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceLandformParityTest.kt` | 地貌镜像锁, 两份着色器逐字节, 常量对照, 盐与种子, 槽位顺序, 端口号, 自足前缀 | 地貌公式的**同源锁**：两份 `.glsl` 的 `[LANDFORM-BLOCK]` 逐字节相同、34 个常量 / 3 个盐 / 种子与 Kotlin 逐位相等、五槽顺序与端口号一致 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceLandformPortsTest.kt` | 槽位认领, 空配方, 无大气档, 干旱档, 第二份同类, 未知盐, 分量顺序 | `landformPortsOf` 的**槽位认领锁**：哪条配方进哪一槽、槽装不下 / 盐不认识时 `exact` 变 false、端口分量按强度尺度密度排列 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeStore.kt` | 舷窗存档, 单键, 整份布置, 坏存档回默认, porthole_layout, 空布置不落盘, R7 适配器跟着数据走 | 舷窗布置的持久化 IO：把整份 `PortholeSnapshot` 写进 `SharedPreferences("porthole_layout")` 单键，读不出来时返回 `null` 让调用方回默认。住在 `window/session` 而不是 `platform`（R7）。 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegistryCodec.kt` | 存档编解码, 版本 v1, 整份拒绝, nextId 单调, 宿主重建, 重心出墙容差, 5 cm 抖动 | 舷窗快照的文本编解码（纯函数）：版本 / 截断 / NaN / 重复 id 一律整份作废，恢复时按当前扫描重建宿主 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeWallOptions.kt` | 换墙轮换, 前 后 左 右 地板 天花板, 夹进墙, 5 cm 边距, 方位名 | 可承载舷窗的墙面候选与换墙坐标处理：按固定顺序轮换、把落点夹进目标墙并留边距 |
| `app/src/test/java/com/spacetraveler/window/session/PortholeRegistryCodecTest.kt` | 编解码往返, 版本不认识, 截断拒绝, 重复 id, NaN, 边界松弛, 平面消失转悬浮, 缺口 #1 | 舷窗布置存档的回归锁：往返一致 + 六类坏文件整份拒绝 + 恢复时宿主重建四条规则 |
| `app/src/test/java/com/spacetraveler/room/DemoRoomTest.kt` | 前墙法线正Z, 6.0乘5.2乘2.6, 六面承载面, 同尺寸四面墙选前墙, 两次结果逐字段一致, demo来源 | 演示房间的几何锁（缺口 #3 兜底）：尺寸、六面法线方向、`noseWall()` 选前墙、确定性 |
| `app/src/test/java/com/spacetraveler/room/RoomScanStatusTest.kt` | 四态判定, 零墙进无墙态, 权限被拒带来源, 就绪只给一态, 有墙无窗可容纳, readout 字段 | 房间扫描四态的判定锁（缺口 #3）：什么输入落到哪一态、理由文本带墙数与窗尺寸 |
| `app/src/test/java/com/spacetraveler/window/pages/ScanGateCopyTest.kt` | 失败态两个出口, 扫描中不给按钮, 就绪不给按钮, 重扫排第一, 理由进副标题, 空理由兜底 | 过渡页文案与出口的锁（缺口 #3）：失败态必有「重新扫描 + 演示房间」且顺序固定，扫描中 / 就绪无出口 |
| `app/src/test/java/com/spacetraveler/porthole/SkyDiscSkipLogCategoryTest.kt` | 去重键, 括号前类别, 逐帧数字不进键, 类别不同各打一行, 多括号取第一个, 日志洪水 | 「圆面没接管」日志去重键的回归锁：数值不进键、类别换了要打一行（BUG-0183） |
| `app/src/main/java/com/spacetraveler/hud/HudRouteReadout.kt` | 航线读数, 跳过原因, 阶段, 草稿站数, 提前结束, 面板告警 | 航线（自动驾驶）在四面板上的只读读数与四种形态的文案。 |
| `app/src/test/java/com/spacetraveler/hud/HudRouteReadoutTest.kt` | 航线读数测试, 跳过原因上屏, 占位行删除, 全站跳过, 阶段重画 | 航线读数与 HUD 行分配的回归锁（缺口 #16）。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapNavRows.kt` | 搜索候选行, 书签行, 最近访问行, PGC 标签, 空查询, 命中上限, 行名随语言, 专名显示名 | 星图搜索区三种列表的**行模型与成型函数**：命中 / 书签 / 最近访问先变成已格式化文本，Compose 只负责画；标签过 `texts.displayName`（`星系群` → `cluster`），命中 id 不变 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapNavStore.kt` | 书签 32, 历史 16, starmap_nav, 只存目标 id, 坏存档回空, commit | 书签与最近访问的落盘 IO：两键、容量上限、只存 id（不存锁定或航段状态），读不出来就回空列表 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapSearch.kt` | 全量星表, 精确 PGC, PGC 前缀, PGC 包含, 完整 id, 群展开行星系, 空表不猜, 排序, 列表标签回填, 层级后缀, 只回那一条 | 星图搜索的唯一入口：查询解析 + 排序 + 全表命中（38 053 群），锁定后按 PGC 按需补目标表；接受 `· 星系` / `· 行星系 #4` / `· galaxy` / `· planetary system #4` 这类列表标签后缀 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapTargetList.kt` | 去重移前, 容量丢末尾, v=1 编码, 任一条不合法整份作废, 空表, 删除不存在原样返回 | 书签 / 最近访问的**纯数据列表**：有序、去重、有上限，整份文本编解码 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapTargetReadouts.kt` | 距离复用量级词, ETA 起跳开销, 13.6 秒, 档位最高速, 星体不给 ETA, 格式化 | 星图目标行的**距离 / ETA 读数**：距离与 HUD 同源，ETA 只对可跃迁目标给 |
| `app/src/main/java/com/spacetraveler/tablet/navigation/StarMapNavSection.kt` | 数字键盘, 退格清空, 候选锁定, 收藏星标, 最近访问, 反馈行, 面板不弹输入法 | 平板导航页的「星图搜索」区：用面板自绘键盘解决 3D 面板无 IME 的问题 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapNavRowsTest.kt` | 候选行文本, 书签去重, 历史上限, 空查询不列行, PGC 标签 | 星图搜索区行模型的回归锁：文本形态与上限 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapSearchTest.kt` | 全表可搜, 抽样池之外, 精确 PGC 十条, 前缀只列群, 完整 id, 非法 id 空表 | 星图搜索的回归锁：含"用真实星表搜到抽样目标表之外的群" |
| `app/src/test/java/com/spacetraveler/starmap/StarMapTargetListTest.kt` | 去重移前, 容量丢末尾, 删除不存在原样返回, 往返一致, 坏文本整份拒绝 | 书签 / 最近访问列表规则的回归锁 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapTargetReadoutsTest.kt` | 距离文本, ETA 公式, 档位分界, 星体空读数, 浮点精度 | 距离 / ETA 读数的回归锁 |
| `app/src/main/java/com/spacetraveler/settings/GraphicsPreset.kt` | graphics · preset · 画质预设 · 流畅 · 标准 · 精细 · 自定义 · 反向推导 · 注视分区 · 星空贴图 | 画质预设：把「星空贴图 + 注视分区」两项收成一条玩家语言，当前档由这两项反推（不另存状态）。 |
| `app/src/main/java/com/spacetraveler/settings/TabletTextScaleSettings.kt` | tablet · text · scale · settings · 平板字号 · 三档缩放 · 小 · 标准 · 大 · fontScale · 夹两端 | 平板字号三档（0.90 / 1.00 / 1.15）与落盘，只喂 `Density.fontScale`。 |
| `app/src/main/java/com/spacetraveler/settings/WorldHorizonRingSettings.kt` | world · horizon · ring · settings · 天体世界视界圈 · 显示开关 · ring_visible · 只关画线 | 天体世界视界圈是否画出来（不影响限速与强制退档）。 |
| `app/src/main/java/com/spacetraveler/settings/OperationGuideSettings.kt` | 开启操作引导, 引导慢闪, 总开关, ui.operation_guide_enabled, 默认开, 只关闪不改判定 | 中央仪表台屏「起降按钮 / 标签慢闪」这类引导提示的总开关（关掉仍可起降、按钮仍变绿）。 |
| `app/src/main/java/com/spacetraveler/tablet/help/HelpAppScreen.kt` | help · app · screen · 操作说明 · 帮助页 · 六段 · 平板 · 驾驶台 · 导航 · 舷窗 · HUD | 「操作说明」页：只写现在真的能做的操作，按载体分六段。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandSettingsParseTest.kt` | debug · command · settings · parse · test · textscale · preset · ring horizon · tablet help · 解析锁 | 设置类调试指令的解析锁：字号 / 预设 / 视界圈 / 操作说明四条。 |
| `app/src/test/java/com/spacetraveler/settings/GraphicsPresetTest.kt` | graphics · preset · test · 纯函数 · 档位 · 反向推导 · 自定义 · 模拟器降级 | 画质预设的规则锁（纯函数）：档位 → 两项设置值的映射与反向推导。 |
| `app/src/test/java/com/spacetraveler/settings/TabletTextScaleTest.kt` | tablet · text · scale · test · 纯函数 · 三档 · 夹两端 · 往返 | 平板字号三档的规则锁（纯函数，从 `TabletTextScaleSettings` 里脱离 Android 可测的部分）。 |
| `app/src/main/java/com/spacetraveler/settings/BirdNameSettings.kt` | 蜂鸟名称, 唤醒词, 恢复默认, 偏好存储 | 平板与语音共享已保存的唤醒名 |
| `app/src/main/java/com/spacetraveler/settings/AppLanguageSettings.kt` | app · language · settings · 界面语言 · 中文 · English · app.language · localizedContext · 不跟随系统 · 日志不随语言变 | 界面语言设置与本地化 Context 工厂：只两档、落盘枚举名、切换只换这一份 Context。 |
| `app/src/main/java/com/spacetraveler/tablet/ui/UiStrings.kt` | tablet · string · tabletString · 本地化取字 · LocalContext · 不用 stringResource · 重组取新译文 | 平板界面取字的唯一入口：向注入的 `LocalContext` 要字符串，切语言时跟着重组。 |
| `app/src/main/java/com/spacetraveler/tablet/settings/SettingsLabels.kt` | settings · labels · titleRes · 枚举映射资源 · 中文名给日志 · 穷尽 when | 设置页枚举 → 字符串资源的映射（领域层不依赖 `R`）。 |
| `app/src/main/java/com/spacetraveler/tablet/flight/FlightLabels.kt` | flight · labels · titleRes · labelRes · 档位名 · 跃迁相位 · 中文名给日志 | 驾驶台档位 / 跃迁相位 → 字符串资源的映射（日志仍用中文名）。 |
| `app/src/test/java/com/spacetraveler/settings/AppLanguageTest.kt` | app · language · test · 默认中文 · BCP-47 · zh-Hans · en · 坏存档回退 · 往返 · logName | 界面语言规则的回归锁：默认值、标签、坏存档回退与固定的日志名。 |
| `app/src/main/java/com/spacetraveler/window/model/PortholeShapeLimits.kt` | porthole · shape · limits · 外接半径 · 尺寸区间 · 正方形边长 · 2.5 m · 0.10 · 0.60 · 每窗 6 块 · 数量上限 · clampedToSizeRange · 等比夹取 · 凸包豁免 · 预算判据 | 统一规定正方形边长上限 2.5 m、其他图元半径上限 0.60 m 和每窗最多 6 块图元。 |
| `app/src/main/java/com/spacetraveler/window/session/StackPlacement.kt` | stack · placement · 叠加落点 · 错开 0.18 m · 夹进墙面 · 5 cm 边距 · 整块在图内 · 放不下返回 null · 悬浮窗不夹 | 叠加图元落点的纯函数：沿 x 错开并按墙面边界夹取，放不下时明确拒绝。 |
| `app/src/test/java/com/spacetraveler/window/model/PortholeShapeLimitsTest.kt` | porthole · shape · limits · test · 外接半径 · 正方形边长 · 夹取不改重心 · 边数与旋转保持 · 凸包不夹 | 图元尺寸区间的规则锁（缺口 #31 上半）。 |
| `app/src/test/java/com/spacetraveler/window/session/StackPlacementTest.kt` | stack · placement · test · 步进 0.18 · 窄墙夹取 · 重合返回 null · 悬浮不夹 | 叠加落点与墙面夹取的规则锁（缺口 #31 下半：「叠到上限时不越界」）。 |
| `app/src/main/java/com/spacetraveler/room/HostSurfaceRules.kt` | 承载面准入, 门不当墙, 窗不当墙, 坡面阈值, 45度, 桌面不承载, 床面不承载, 地板基准, 最低地板, 天花板净高, 方位分档, 拒绝原因 | 承载面准入的唯一判定源：语义白名单、45° 倾角分界、高度相对最低地板，门 / 窗 / 坡面 / 桌面床面各给出拒绝原因（纯函数，零 SDK） |
| `app/src/main/java/com/spacetraveler/room/StableRoom.kt` | 房间, 稳定性, 瞬时变化, 墙面 | 独立筛选各观测对象的稳定状态，防止瞬时变化造成墙面误删。 |
| `app/src/main/java/com/spacetraveler/room/RoomMeshRefresh.kt` | 网格版本, 复核, 过期, 持窗, 待确认 | 以通知版本和真实读取时间判定是否允许复用房间网格快照。 |
| `app/src/test/java/com/spacetraveler/room/HostSurfaceRulesTest.kt` | 准入回归, 门窗拒绝, 坡面拒绝, 桌面拒绝, 床面拒绝, 台阶准入, 矮天花板, 只有一块地板, 方位分档, 对齐度 | 承载面准入的行为锁：语义拒绝、44° 与 45° 两侧、家具高度拒绝、无地板兜底与"只有一块地板"的已知边界 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegistrySubscription.kt` | 订阅成对, 摘监听, detach 幂等, 换表先摘旧, 回调只一个, 场景重建不叠监听, 缺口 34 | 注册表订阅的**成对**持有者：`subscribe` 幂等、换注册表先摘旧的、`detach` 幂等；`PortholeScene` 与面板状态都用它，保证"重建 N 次只有一个监听"（缺口 #34） |
| `app/src/main/java/com/spacetraveler/window/session/PortholePlacement.kt` | 舷窗摆放, 临时平面, 墙面投影, 避让 | 恢复舷窗位置，区分临时平面与真实墙面并处理投影和避让。 |
| `app/src/main/java/com/spacetraveler/window/session/RecoveryWallFrames.kt` | 模拟器冷启动, 原墙坐标系, 墙面编号, 贴墙恢复 | 已确认原房间后按墙面法线、中心和尺寸复核贴墙窗，保留原面内坐标并拒绝有歧义的候选。 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeWallResnap.kt` | 舷窗吸附, 墙面, 重叠挤出 | 批量就近吸附几何算法，系统回正不调用。 |
| `app/src/test/java/com/spacetraveler/window/session/PortholeRegistrySubscriptionTest.kt` | 监听计数, listenerCount, 重建 10 次恒 1, 脱开无回调, 换表, 幂等 | 注册表订阅成对性的 JVM 判据（缺口 #34）：订阅一次 / 同表重复订阅不叠 / 换表先摘旧 / detach 幂等 / 脱开后无回调 / 10 次重建后恒 1 |
| `app/src/test/java/com/spacetraveler/egress/EgressPhaseTest.kt` | 状态迁移, 单一写者, 过渡锁, 拒绝回执, 四阶段 | 出舱状态机的回归锁：合法迁移、过渡期拒绝第二次请求、回执原因不被吞 |
| `app/src/test/java/com/spacetraveler/egress/EgressPlacementTest.kt` | 站立判定, 落点投影, 纵向外移, 世界偏移, 回舱半径, 35度 | 出舱几何的回归锁：0.45 m 门内、外移 1 m 用尽、Δ = 玩家脚下 − 光柱落点、0.6 m 回舱 |
| `app/src/test/java/com/spacetraveler/egress/EgressScenePolicyTest.kt` | 舱内无船, 地表有船, 单机一根光柱, 阶段门 | 场景白名单的回归锁：舱内 `shipHull` 恒 false、地表只在 ON_SURFACE / BOARDING 为 true |
| `app/src/test/java/com/spacetraveler/egress/LightPillarTest.kt` | 光柱长度, 斜坡变短, 退化隐藏, 最小可见长度, 日志行 | 接引光柱跨度的回归锁：长度 = 顶 − 底、斜坡按差值缩短、地形高于出舱口时不出柱 |
| `app/src/test/java/com/spacetraveler/egress/ShipLandingPoseTest.kt` | 5米不参与, 最低点贴地, 偏航零, 原点高度 | 飞船摆放的回归锁：驾驶舱 5 m 不参与运算、只让最低接地点贴地 |
| `app/src/test/java/com/spacetraveler/landing/ShipLandingGearTest.kt` | 三接地点, 净空0.6646, 足迹4.0221, 实测值锁 | 起落架实测几何的数值锁：三点坐标、净空、足迹半径与原点高度改了就必须变红 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandSurfaceWorldParseTest.kt` | surface world, 分层显隐语法, ship off, terrain off, sky off, sun off, env off, env exponent 只对环境光, 非法子指令当场拒绝, 帮助文本 | `surface world` 指令解析的回归锁：分层名只认 ship / terrain / sky / fog / sun / all、写错当场拒绝、帮助文本与子指令表一致 |
| `app/src/test/java/com/spacetraveler/egress/SurfaceHandoverTest.kt` | 地形对象同一份, 高度场实例, 太阳方向, 天球旋转, 落点高度, 空壳拒绝 | 交接单的回归锁：同一 `TerrainHeightField` / `BodyScale` **实例**被传过去（不是按种子重建）、`skyToStage` 原样带到地表、缺场或非岩质时给出拒绝原因 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandAvatarParseTest.kt` | avatar指令解析, aim距离, aim clear, stick推杆量, travel距离上限, 缺参数当场拒绝, 多余参数拒绝, 未知子指令, 帮助文本 | `avatar` 指令解析的回归锁：`avatar aim <米>` / `aim clear` / `stick <0…1> [yaw°]` / `travel <米> [yaw°]`、缺参 / 多参 / 越界 / 未知子指令当场拒绝并给帮助 |
| `app/src/test/java/com/spacetraveler/egress/PortalPlacementTest.kt` | 正前方1.2m, 零朝向兜底, 夹进地板, 侧墙越界, 5cm边距, 纯函数 | 传送门默认摆放位的回归锁：正前方 1.2 m、退化朝向兜底、贴墙沿前向截短、侧墙不够宽判放不下、圆盘遗留的 5 cm 边距 |
| `app/src/test/java/com/spacetraveler/locomotion/HoloportDriverTest.kt` | 三阶段, 指点瞬移, 瞄准原地不动, 一次性世界平移, 松手才 SETTLE, 落地吸附, 拒绝不可站, 状态不自己写世界 | `HoloportDriver` 的回归锁：`IDLE → AIM → SETTLE` 迁移、瞄准段速度恒 0 玩家原地不动、松杆 / 确认那一帧只给一次世界平移、不可站时拒绝 |
| `app/src/test/java/com/spacetraveler/locomotion/HoloportIndicatorPoseTest.kt` | 弧起点, 落点, 高差, 不可站标记, 纯几何 | `HoloportIndicatorPose` 的回归锁：把一次瞄准结果翻成"弧从哪开始、落点在哪、高差多少" |
| `app/src/test/java/com/spacetraveler/locomotion/HoloportTest.kt` | 落点解算, 死区0.35, 最远8m, 坡度夹取, 方位换算, 米与度, 视角相对还是世界 | `Holoport` 的回归锁：射线求交、死区、最远距离、可站立性夹取、方位换算 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceSunLight.kt` | 太阳平行光, 恒星方向, ENU 投影, 色温到RGB, 距离平方衰减, 晨昏截止, 不含 SDK 类型 | 地表 Stage 的**太阳平行光**参数：把交接来的恒星方向投影到落点 ENU 再转 Stage、按色温与 1 AU=2000 lx 算颜色与强度、仰角低于 −5.7° 时归零（纯函数，JVM 可测） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceSunLightTest.kt` | 2000 lx 基准, 色温归一, 晨昏平滑, 方向不随船转, 天顶缺失兜底 | 地表太阳平行光换算的回归锁：方向 / 色 / 强度 / 晨昏截止的数值口径 |
| `app/src/main/java/com/spacetraveler/math/SrgbEncode.kt` | sRGB 编码, 线性到字节, 传输函数, 分段折线, IEC 61966-2-1, 圆面烘焙共用 | 线性光分量 → 8 位 sRGB 字节（IEC 61966-2-1 传输函数）：`EarthDiscBake` 与地表环境光贴图共用同一份编码，避免两处各写一遍 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SurfaceAmbientRig.kt` | 环境光适配, IBL, 等距柱状 PNG, cubemap 生成, 强度指数, 签名节流, 失败降级, 重开重建 | 把地表环境光模型落成 `StageEnvironmentLightingComponent`：等距柱状图写盘 → `TextureResource.load` 生成 cubemap → 挂组件；按量化签名 + 2 s 节流重建，失败只降级不抛；摘掉后重开必须重建（同实例重挂无效） |
| `app/src/main/java/com/spacetraveler/surface/SurfaceAmbientLight.kt` | 地表环境光, 天空半球辐照, 地面反弹, 地形反照率定色相, 份额定亮度, 有效反弹份额, 直射份额衰减, 夜面关掉反弹, 等距柱状像素, 天顶压暗, 可见阈值, 强度指数标定, 份额0点15, 产品份额区间, 改回0点40会失败 | 地表 Stage 的**环境光**参数（域数据，不含 SDK 类型）：地平线辐照 → 上半球按穹顶同一曲线压到天顶、下半球**亮度**按份额 × 直射份额（夜面 / 暮光自动衰减到 0）、**色相**取落点地形底色（归一到同亮度，底色缺失/过暗退回天空色），输出等距柱状 ARGB；强度指数与反弹份额都是实测标定的引擎/模型参数 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceAmbientLightTest.kt` | 地面反弹份额, 天顶比地平线暗, 等距柱状行序, 上下翻转, 可见阈值, 夜面关闭 | 地表环境光纯函数的回归锁：两段辐照、贴图行方向、翻转开关与可见阈值 |
| `app/src/main/java/com/spacetraveler/locomotion/adapter/ThumbstickInput.kt` | 右手柄摇杆, 摇杆轴, thumbstick, ControllerTrackingProvider, 真输入, 符号未验证, 不超时清零, 唯一适配层 | 右手柄**摇杆轴**的适配层（唯一 import `com.pico.spatial.tracking.controller.*` 的地方）：只交出最新一次回调的原始 `(x,y)`，死区与解算全在纯函数里；真机读数 / 符号 / 频率都 `未验证` |
| `app/src/main/java/com/spacetraveler/locomotion/ThumbstickSteering.kt` | 摇杆解算, 推杆量, 死区, 头部偏航, 前后符号, 纯函数, 右手柄, VRChat | 右手柄**推杆向量**的解算（纯函数，JVM 可测）：原始 `(x,y)` + 头部偏航 → 推杆量（0…1）与方位角；前后符号只在 `FORWARD_SIGN` 一处 |
| `app/src/test/java/com/spacetraveler/locomotion/ThumbstickSteeringTest.kt` | 摇杆回归锁, 死区, 推杆量, 偏航换算, 前后符号, 方向解到世界 | [ThumbstickSteering] 的回归锁：摇杆方向如何解到世界里。 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceAmbientBySunTest.kt` | 环境光随太阳仰角, 昼夜端点, 单调不回抬, 地平线中点, 天顶判据, 正午背阴坡仍满光, 无主星不衰减, GLSL常量一致, 0点30, 0点06 | 「环境光随太阳仰角衰减」的**纯函数锁**：满昼 `0.30`/`0.22`、夜面地板 `0.06`/`0.03`、`sunUp` 单调、地平线取中点，并逐值比对 GLSL 常量防止 CPU / GPU 两条路径漂移 |
| `app/src/test/java/com/spacetraveler/galaxy/SkyBandCenterlineTest.kt` | 暗槽回归锁, 银道面中线, 中心线比, 8条银经, 修前0点28, 内景视线积分 | [BUG-0189](../../docs/bugs/BUG-0189-galaxy-band-centerline-dark-trench.md) 的回归锁：内景天图在 8 条银经上 `min(亮度, |b| ≤ 0.5°) / max(亮度, |b| ≤ 8°)` 必须 ≥ 0.80（修前 `l = 0°` 只有 0.28） |
| `app/src/main/java/com/spacetraveler/blackhole/AccretionDiskLight.kt` | 吸积盘辐射, 温度剖面, 四次方频移, 黑体色温, 开普勒速度, 引力红移, 多普勒, 湍流条纹, 内外半径, 3到8点5Rs | 吸积盘的**辐射模型**（纯函数）：由半径给出 Novikov–Thorne 温度、开普勒切向速度 `β`、总频移 `g`（引力 + 多普勒）、盘面湍流条纹；`I ∝ g⁴`、`T_obs = g·T_emit` 在这里定死，烘焙与将来的片元着色器共用这一份真值 |
| `app/src/main/java/com/spacetraveler/blackhole/adapter/BlackHoleLensBakeJob.kt` | 透镜, 后台烘焙, 动画, 逐张注册, 种子, 取消 | 守护线程计算几何和着色，逐张预建透镜贴图，空间线程收齐整批再切换。 |
| `app/src/main/java/com/spacetraveler/blackhole/adapter/BlackHoleLensTexture.kt` | 上载贴图, setPixels, ARGB8888, 独占位图, 颜色烘进RGB, alpha恒255, 位图回收 | 在资源线程把一张已着色的透镜帧注册为 TextureResource，终止时释放位图。 |
| `app/src/main/java/com/spacetraveler/blackhole/BlackHoleGlowPaths.kt` | 两条通道, 模拟器烘焙, 真机片元着色器, 组合根选择, 不散落if, 单图512, 六帧640, 固定倾角72度 | 黑洞吸积盘的**两条渲染通道**（`EMULATOR_BAKED` / `DEVICE_GPU`）与共用常量（`BAKED_TEXTURE_SIZE_PX = 512`、倾角 72°、边缘比例 0.28）；模式只在组合根选一次，着色器没绑上就退回烘焙版 |
| `app/src/main/java/com/spacetraveler/blackhole/BlackHoleImage.kt` | 像平面映射, 碰撞参数, 60倍Rs观察者, 正交投影, 阴影比例0点28, 色调映射, sRGB编码, 两条通道共用 | 黑洞贴图的**逐像素成像**：像平面像素 → 碰撞参数 `b` → 零测地线 → 盘面辐射度；同时定死曝光与 sRGB 编码。是模拟器烘焙与真机着色器**共用的算法定义** |
| `app/src/main/java/com/spacetraveler/blackhole/BlackHoleLensPixels.kt` | 纯函数烘焙, ARGB数组, 可取消, 逐行检查, 光子环抗锯齿, 局部超采样, 同种子可复算, 最小128像素 | 黑洞贴图的**逐像素烘焙**（纯函数、零平台依赖）：`radianceAt` → 曝光 + sRGB → ARGB 数组；每行检查取消，供后台作业与 JVM 预览出图共用 |
| `app/src/main/java/com/spacetraveler/blackhole/HdrRgb.kt` | HDR线性色, 可变实例, 复用避免GC, 分量可大于1 | 烘焙循环里**复用的可变 HDR 颜色**：三分量可大于 1（线性辐射度），逐像素新建对象会在 26 万次循环里制造几十万个短命对象 |
| `app/src/main/java/com/spacetraveler/blackhole/SchwarzschildLens.kt` | 零测地线, Binet方程, RK4, 碰撞参数, 临界2点598, 视界捕获, 出射截断, 扫过角度, 盘面首个命中 | 史瓦西时空中**零测地线**（光线）的数值积分：给定碰撞参数返回是否落入视界、扫过角度、逃逸方向；盘面命中按"第一个有效交点"停（光学厚薄盘），出射后越过盘外径即提前结束以加速烘焙 |
| `app/src/test/java/com/spacetraveler/blackhole/AccretionDiskLightTest.kt` | 温度剖面锁, 频移公式锁, 四次方增亮, 内外半径端点, 湍流确定 | 吸积盘辐射模型的回归锁：温度随半径下降、频移两侧不对称、`g⁴` 增亮、盘内外径端点、湍流同种子可复算 |
| `app/src/test/java/com/spacetraveler/blackhole/BlackHoleImageTest.kt` | 阴影纯黑, 光子环亮圈, 倾角开合, 曝光单调, sRGB端点 | 黑洞贴图成像的回归锁：阴影中心为 0、阴影外有亮环、倾角变化时盘的开合、曝光单调、sRGB 端点 |
| `app/src/test/java/com/spacetraveler/blackhole/BlackHoleLensPixelsTest.kt` | 阴影纯黑, 有亮环, 同种子逐像素相同, 换种子变条纹, 取消返回null, ARGB | [BlackHoleLensPixels] 的行为锁：阴影够黑、盘面够亮、同种子逐像素可复算、换种子变条纹、取消返回 `null` |
| `app/src/test/java/com/spacetraveler/blackhole/BlackHoleVisualPreviewTest.kt` | 预览出图, PNG, 系统属性开关, 不设就跳过, 倾角列表, 420像素 | **临时工具**：在 JVM 上用产品同一个纯函数把黑洞贴图烘成 PNG（倾角可传），供没有头显时判观感；`blackhole.preview.dir` 未设置时直接跳过 |
| `app/src/test/java/com/spacetraveler/blackhole/SchwarzschildLensTest.kt` | 物理正确性锁, 临界碰撞参数, 弱场偏折角, 视界捕获, 早期截断不变 | 黑洞引力透镜的**物理正确性锁**：二分复核 `b_crit = 2.598 Rₛ`、大碰撞参数的弱场偏折角趋近 `2Rₛ/b`、`b < b_crit` 必落视界、早期出射截断不改变结果 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereProbe.kt` | 探针 · 光点 · 准星 · 球心夹角 · 眼位夹角 · 视差 | 导航球目标光点与准星的球面坐标、球心夹角与眼位视差（纯几何，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/trace/FlightTrace.kt` | 追踪 · 会话时钟 · 通道 · 日志开关 · 闸门节流 | 飞行追踪日志的唯一开关与出口（编译期 / 运行时 / 会话三层）；闸门行可用 `gateThrottled` 按键节流（逐帧闸门不加就会刷屏，见 BUG-0196）。 |
| `app/src/main/java/com/spacetraveler/trace/TraceCounters.kt` | 计数 · 键表 · 汇总 | 飞行追踪日志里会被计数的事件键与汇总标签。 |
| `app/src/main/java/com/spacetraveler/trace/FlowStage.kt` | 全流程阶段, 稳定令牌, 跃迁, 抵达, 降落, 起飞, 阶段顺序 | 「跃迁 → 抵达 → 降落 → 起飞」的 15 个标准阶段令牌与顺序号；英文大写 token 是 `flow-check.ps1` 的唯一判据，改令牌等于让脚本静默失效 |
| `app/src/main/java/com/spacetraveler/trace/FlowWatchdog.kt` | 卡滞看门狗, 停留上限, 只报一次, 动作令牌计时, 无界令牌, END 静默, WAIT_LOAD, WAIT_MATCH, 默认上限表 | 某一段停留超过正常上限时写一行 `FLOW step=STALL`（只观察不干预）；计时按**当前动作令牌**算（同令牌重复不重置、令牌变化重置、换段重新计时），每段最多报一次；`END` / `WAIT_LOAD` / `WAIT_MATCH` 三个无界令牌不判卡滞 |
| `app/src/test/java/com/spacetraveler/trace/FlowWatchdogTest.kt` | 卡滞锁, 只报一次, 换段重新计时, 令牌变化重置, 无界令牌不报, 非有限时刻, 默认表齐全, 令牌稳定 | 锁住看门狗的几种错误：漏报（真卡住不报）、多报（每帧刷屏）、误报（合法等待与终态被当成卡死）、令牌漂移（脚本匹配不到）；同时锁默认上限表覆盖全流程 10 段、`WARP_WINDOW` ≥ 80 s、无界令牌表口径 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereProbeTest.kt` | 坐标口径 · 原点 · 视差 · 死区 | 锁住探针口径：准星为球面原点、对准零视差、眼位视差随离轴角增大。 |
| `app/src/test/java/com/spacetraveler/trace/FlightTraceThrottleTest.kt` | 节流锁, 窗口内只放行一次, 越过窗口重放, 键隔离, 零窗口不节流 | 锁住闸门节流判据：同一键 1 s 内只放行一次、越过窗口重新放行、不同键互不吃游标、窗口 ≤ 0 即每帧放行（BUG-0196 的回归锁） |
| `app/src/main/java/com/spacetraveler/blackhole/LensedStars.kt` | 星心偏折, 切向拉长, 径向压缩, 渐隐弧端, 弧段预算 | 沿等角距小圆生成星弧，复用每层的坐标颜色缓冲。 |
| `app/src/test/java/com/spacetraveler/blackhole/LensedStarsTest.kt` | 星点穿帮, 曲率, 预算耗尽, 清除残影, 光子环抗锯齿 | 验证星弧形状、容量、可逆性与边缘采样。 |
| `app/src/main/java/com/spacetraveler/blackhole/GravitationalLens.kt` | 引力透镜, 主像, 爱因斯坦环, 放大率, 阴影半角, 银河弯曲, 顶点半径 | 计算点源主像与放大率，并对连续背景网格进行平滑偏折，保留天球半径和背面。 |
| `app/src/main/java/com/spacetraveler/celestial/appearance/CloudLatitudeBands.kt` | 云带, 纬度带, 纬向分区, ITCZ, 副热带干旱, 中纬风暴带, 云量增益, 切比雪夫 | 云的**纬度带**：把"整颗行星到处一样密"改成地球那种**纬向分区**的云量。 |
| `app/src/test/java/com/spacetraveler/blackhole/GravitationalLensTest.kt` | 黑洞背景, 网格折返, 画面撕裂, 爱因斯坦环, 放大率上限, 单调性 | 校验天球半径、背面和邻近顶点次序，覆盖点源主像与放大率边界。 |
| `app/src/test/java/com/spacetraveler/celestial/CloudLatitudeBandsTest.kt` | 云带锁, 纬度增益, ITCZ 赤道, 副热带偏干, 半个周期对称, 纯函数判据 | 云的**纬度带**（`CloudLatitudeBands`）的纯函数判据。 |
| `app/src/test/java/com/spacetraveler/universe/StarPointMeshLensTest.kt` | 星点透镜锁, 顶点偏折, 亮度增益, 远景不变, 回归锁 | 星点网格接上引力透镜的锁（`StarPointMesh` × `GravitationalLens`）。 |
| `app/src/main/java/com/spacetraveler/universe/LoadPipeline.kt` | 分级装载 · 入场级别 · 建件预算 · 失败降级 · 闲置释放 · 主目标优先 · 次目标封顶 | 分级装载流水线：按渲染层级排队，抵达只要入场级别就位、其余在装配窗口热替换；失败立刻降档、离开视野只取消排队（纯 Kotlin） |
| `app/src/main/java/com/spacetraveler/universe/RenderTargetClassifier.kt` | 渲染目标 · 主目标 · 次目标 · 显著目标 · 预判入视 · 视野夹角 · 预判窗 · 活跃窗视角 · 天体边缘 · 纯函数 | 渲染目标分类：主 / 次 / 显著 / 背景四种角色，1° 全角与 0.5° 物理半角两条门槛，按朝向预判入场（纯函数，可喂任意射线单测） |
| `app/src/main/java/com/spacetraveler/universe/RenderTiers.kt` | 七档层级 · 物理半角 · 类型上限 · 角色上限 · 预算上限 · 贴地带 · 滞回 · 40km | 七档画法层级与四条上限取严（角径 / 天体类型 / 角色 / 帧预算），含 3 s 预算滞回与 40 km 贴地高度上限（纯 Kotlin） |
| `app/src/test/java/com/spacetraveler/universe/LoadPipelineTest.kt` | 装载锁 · 主目标优先 · 次目标封顶 · 失败降级 · 取消保留 · 闲置释放 · 帧预算 | 分级装载流水线的锁：主目标优先、次目标封顶 PLATE、失败立刻降级且不重试、取消保留已就位级别、闲置 20 s 释放、与建件合计 ≤ 10 ms |
| `app/src/test/java/com/spacetraveler/universe/RenderPrefetchNoCycleTest.kt` | 无环锁 · 纯函数 · 预判窗 · 角色不回灌 · 上一帧估计 | 锁住评审 R3：预判窗不得读取本帧角色（同一输入两次分类逐字相同，窗口只改变预判候选是否入选） |
| `app/src/test/java/com/spacetraveler/universe/RenderPrefetchTest.kt` | 预判公式 · 入视时间 · 角径增长 · 12度停用 · 窗口夹紧 | 预判公式的锁：`tEnter` / `tGrow` / 预判窗 `clamp(1.5×估计+2, 3, 45)`，含 δ<1° 与 12° 两条停用判据 |
| `app/src/test/java/com/spacetraveler/universe/RenderTargetClassifyTest.kt` | 分类锁 · 主目标唯一 · 导航优先 · 显著目标 · 次目标上限 · 视野外沿 · 假目标 | 渲染目标分类的锁：主目标唯一且导航优先、显著目标上限 PROXY、次目标 ≤ 6、显示下限抬出的假目标不算 |
| `app/src/test/java/com/spacetraveler/universe/RenderTierBudgetCeilingTest.kt` | 预算上限锁 · 主目标豁免 · 贴地带豁免 · 只降不升 · 3秒滞回 | 锁住评审 R2：预算只压非主目标、贴地带完全豁免、只降不升，3 s 滞回窗口（含恢复） |
| `app/src/test/java/com/spacetraveler/universe/RenderTierPhysicalAngleTest.kt` | 物理半角锁 · 显示半角截断 · 70度曲壳 · 89度世界 · 贴地带 | 锁住评审 R1：层级必须用不截断的物理半角判，显示半角只到 60° 会让 WORLD 永不可达 |
| `app/src/test/java/com/spacetraveler/universe/RenderTierShellHeightTest.kt` | 贴地高度锁 · 40km上限 · 退球面代理 · 高度未知 · 一毫米 | 锁住评审 R16：离地 > 40 km 时 SHELL/WORLD 退 PROXY（不是退贴片），40 km 本身仍可用 |
| `app/src/test/java/com/spacetraveler/universe/RenderTierTest.kt` | 阈值边界 · 滞回 · 停留时间 · 抖动 · 取严 | 七档阈值边界与滞回的锁：0.05/0.5/2/12/60/85° 逐条对齐，升档 0.5 s、降档 1.0 s，0.03–0.07° 抖动不换档 |
| `app/src/test/java/com/spacetraveler/universe/RenderTierTypeCeilingTest.kt` | 类型上限锁 · 恒星封顶 · 气巨 · 岩质 · 角色硬上限 | 锁住评审 R5：恒星/黑洞到不了 SHELL、气巨到不了 WORLD、只有岩质可 WORLD，角色上限是硬上限 |
| `app/src/main/java/com/spacetraveler/universe/RenderTierPump.kt` | 分级泵, 编排, 滞回, 预算上限, 就位事件, 探针去重, 迁移开关 | 每帧把分类、层级、分级队列与探针串成一次动作的纯 Kotlin 编排器。 |
| `app/src/main/java/com/spacetraveler/warp/PaceTraceGate.kt` | 节奏探针, 节流闸门, 语义签名, 心跳五秒, 变化即记, 刷屏 | 把「变化才记」探针的判据从整串文本换成语义签名 + 心跳：签名一变立刻放行，否则每 5 s 补一行，离开接管只放行一次（纯状态机，BUG-0206）。 |
| `app/src/test/java/com/spacetraveler/universe/RenderTierPumpTest.kt` | 分级泵, 主目标, 封顶, 预算不压主, 迁移开关, 就位, 切换探针, 定档覆盖伴星 | 锁渲染分级泵的五条行为：角色、流水线封顶、预算只压非主目标、OFF 空表、就位只认真实建件；另锁定档期间伴星不换档。 |
| `app/src/test/java/com/spacetraveler/universe/ArrivalPinPlannerTest.kt` | 定档名单, 伴星跨档, 终态角色, AMBIENT 不钉, 上限六个, 起点角径未知 | 锁抵达定档的选人规则：中心天体恒钉、不跨档与终态不可见的伴星不钉、起点角径缺失按跨档、超额按终点角径保留且上限 6。 |
| `app/src/test/java/com/spacetraveler/warp/LegPacingArrivalPriorityTest.kt` | 抵达不可压, 超时压飞行, 速度上限, 降级, 放弃装载, 三段优先级 | 锁「抵达表演不可压缩、装载超时只压飞行段」的三段优先级行为。 |
| `app/src/test/java/com/spacetraveler/warp/LegPacingLoadFloorTest.kt` | 装载等待上限, 夹紧, 下限速度, 提前让渡, 距离不够 | 锁装载段的等待上限夹紧、下限速度与「距离不够就提前进飞行段」。 |
| `app/src/test/java/com/spacetraveler/warp/ThrottleTierFromBudgetTest.kt` | 预算反推档, 平均速度, 最低容纳, 单调性, 非法距离 | 锁「按 `v_avg` 选最低能容纳的跃迁档」与它的单调性。 |
| `app/src/test/java/com/spacetraveler/warp/PaceTraceGateTest.kt` | 闸门锁, 心跳内全拦, 状态变即放行, 离开只一次, 从未接管不打, 重新接管 | 锁住 `PACE` 节流闸门的六条行为（BUG-0206 的回归锁）：首帧放行、心跳内 240 帧 0 行、签名变化立刻放行、离开接管只放行一次、从未接管不打、结束后重新接管立刻放行。 |
| `app/src/main/java/com/spacetraveler/compact/CompactStructure.kt` | 致密天体, 结构尺度, 两极射流, 脊柱恒粗, 六条羽丝, 一百四十四倍半径, 结构包络, 构图半角, 近域不归零, 蛇形中心线, 方位绕行, 亮度结, 末端羽化 | 致密天体"看得见的结构有多大"与射流形状的纯函数：包络半径即构图半径（三者同源）、脊柱恒粗与羽丝中心 / 半径 / 亮度、沿长度亮度（中段恒定 → 亮结 → 衰减 → 羽化）、45° 后停在近域档不归零。 |
| `app/src/main/java/com/spacetraveler/star/adapter/JetLayer.kt` | 射流实体, 脊柱加羽, 两份网格, 加法混合, 基色亮度, 磁轴朝向, 天体半径缩放 | 中子星两极射流的 ECS 实体：脊柱（`UniverseJetSpine`）与羽（`UniverseJetPlume`）各一份网格挂同一中心，亮度只改基色。 |
| `app/src/main/java/com/spacetraveler/star/JetMesh.kt` | 脊柱网格, 恒粗圆管, 根部收口, 两极镜像, 顶点色衰减, 单位星体半径 | 按 `CompactStructure` 的脊柱公式建两极细管网格（纯数据、单位 = 星体半径），半径全程恒定、只在根部喷口收口。 |
| `app/src/main/java/com/spacetraveler/star/JetPlumeMesh.kt` | 射流羽, 六条细丝, 绕轴交织, 相位错开, 合并成一份网格, 单次绘制, 单位星体半径 | 中子星射流的**羽**：六条绕轴交织并逐步外扩的细丝合并成**一份**网格（1 个实体 / 1 次绘制），顶点色按各自末端亮度衰减。 |
| `app/src/test/java/com/spacetraveler/compact/CompactStructureTest.kt` | 回归锁, 包络覆盖网格, 脊柱恒粗, 羽丝外扩上限, 四十五度近域档, 亮度结, 羽化归零, 同种子复现 | 锁住射流尺度与构图口径：包络能包住脊柱与羽且不虚胖、脊柱半径恒定、羽丝不越包络、亮度随长度单调形态、45° 后不归零。 |
| `app/src/test/java/com/spacetraveler/star/JetMeshTest.kt` | 回归锁, 脊柱恒粗, 根部收口, 两极顶点数, 内端贴光球, 羽丝包围盒, 包络不越界 | 锁住脊柱与羽的网格比例：顶点 / 三角数、半径恒定与根部收口、六条羽丝的包围盒、同参数逐位相同、不超出结构包络。 |
| `app/src/main/java/com/spacetraveler/star/StarLimbStructures.kt` | 日珥, 针状体, 耀斑, 星面柔光, 活动区, 光球同步自转 | 在同一张贴图上生成圆面外日珥和针状体，可选叠加盘内活动区散射光。 |
| `app/src/test/java/com/spacetraveler/star/StarLimbStructuresTest.kt` | 日珥高度, 针状体, 活动区柔光, 致密残骸, 种子复现 | 检查圆面外结构的范围与复现性，确保只有启用光晕的恒星图层获得盘内活动区散射。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapFraming.kt` | 取景半径, 结构边界, 离瞄准点最远, 团半径立方根, 成员数反推, 档位不串, 偏心目标 | 联动"放大到这一层结构刚好占满画面"的视半径纯函数：团按 `Ngal^(1/3)` 反推边界、星系按实际光点取最远点、行星系按最外层轨道，各自夹在档内。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapGesture.kt` | 握持手势, 单手拖拽, 手腕扭转, 双手捏合, 画面轴投影, 旋转死区, 单帧倍率夹紧, 物体跟着手走 | 手柄握持手势 → 星图平移 / 旋转 / 缩放的纯函数（星图当可抓住的三维物体）。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapLinkage.kt` | 联动动画, 平滑渐变, 对数插值, smoothstep, 时长按变化量, 精确落终点, 朝向不被动 | 程序驱动的平移 / 放大动画：进行中状态 + 时间曲线（视半径对数插值、焦点线性、两端速度为 0）。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapWaypoints.kt` | 航点链, 下一站, 折叠展开度, 光点合并, 虚线裁剪, 模型边界截断, 瞄准替换, 起点段, 折叠半径按结构 | 锁定目标 → 星图航点层：团 / 星系 / 行星系下潜链、按视半径连续折叠与裂开、连线按边界球截断、每个结构各自的折叠半径、飞船起点段。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapFlightFeed.kt` | 飞行快照, 不可变, 只读镜像, 飞船位置, 在途, 航线在跑, 每帧组装, 不含协程 | 飞行侧 → 星图的一帧只读快照：星图不持有 `FlightSession`，新增一类数据只加字段 + 组合根填一行。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapLinkagePlanner.kt` | 公共父结构, 三档分叉, 百分之二容差, 缩小半径, 跨团取景, 段序列, 跳过与合并, 每段现算 | 联动序列的唯一决策处（纯函数）：LCA 判要不要先缩小、缩小 / 取景半径、段列表与每段运动；不持有播放状态。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapFramingTest.kt` | 回归锁, 团半径立方根, 偏心取景, 档位不串, 稀疏团, 退化输入 | 锁住取景判据：离瞄准点最远点、团半径立方根与上下限、三个档位互不串档、查不到结构返回空。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapGestureTest.kt` | 回归锁, 焦点反向让位, 画面轴投影, 旋转死区, 捏合倍率, 握持数变化, 双手数据不全 | 锁住手势语义：物体跟着手走（位移取反）、转 90° 后仍按画面轴、死区抑制噪声、倍率夹紧、数据不全不硬算。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapLinkageTest.kt` | 回归锁, 缓动端点, 对数插值, 时长夹紧, 走完精确落点, 保留朝向, 非法输入 | 锁住时间曲线：smoothstep 两端精确 0/1、视半径按几何中值推进、时长夹在上下限、终点精确、途中保留玩家朝向。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapWaypointsTest.kt` | 回归锁, 链长三站, 下一站, 折叠成一点, 星系档裂开, 出界不画点, 连线截断, 起点段同源, 按结构折叠半径 | 锁住航点层：链长随锁定层级、下一站判据、团档折叠成一个点、星系档裂成两个、出界点隐藏但连线截到边界、起点段颜色与标记同源。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapLinkagePlannerTest.kt` | 回归锁, 三档父结构, 降级链, 百分之二容差, 跨团比例, 段跳过, 并进取景, 段运动 | 锁住联动决策：LCA 三档与降级链、缩小容差、跨团取景比例、段跳过与合并、缩小时只改视半径。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapBuildTicket.kt` | 后台建网格, 单飞, 票据, 过期结果, 已应用, 放弃, 跨档重帧 | 后台生成网格的票据簿记：能不能再发一张、回来的结果还算不算数、这张有没有换上。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapBuildTicketTest.kt` | 单飞, 过期票据, 结账, 放弃不清账, 不重复应用 | 锁住票据的四条不变式：单飞、只认当前、过期不清账、放弃不伪造已应用。 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapRebuildGate.kt` | 取景签名, 创建与替换共用, 缩放漂移, 焦点漂移, 空云, 层级切换, 示踪版本 | 光点层"要不要重建"的唯一判据：一份顶点对应哪份取景 / 哪版示踪，创建与替换共用，空网格也算一次记账（BUG-0210）。 |
| `app/src/test/java/com/spacetraveler/starmap/StarMapRebuildGateTest.kt` | 空网格必重建, 缩放四倍, 焦点一成二, 层级切换, 示踪版本, 不重复生成 | 锁住光点层重建判据的两个方向：没有网格 / 取景明显变了必须重建，同一取景不得反复发起生成。 |
| `app/src/test/java/com/spacetraveler/surface/CloudDeckTest.kt` | 云带高度表, 地球档逐值不变, 火星 15到25, 金星 45到70, 二倍重力 1到6.5, 无大气降级, 剖面连续无台阶, 层中心有云, 厚度比例缩放 | 云带高度表（`CloudDeck`）的纯函数锁：「云到底在多高」的唯一判据 —— 地球档与 `SHELL_ALTITUDES_M` 逐值相同、各气候档的海拔区间、剖面 1 m 步长无台阶、按厚度比例缩放的半宽仍能在层心取到云 |
| `app/src/test/java/com/spacetraveler/surface/SkyOpticsTest.kt` | 天空光学修正, 云量零逐位不变, 亮度单调下降, 去饱和单调, 臭氧红小于蓝, airMass 越大越暗, 多散射增益 1到1.12, 穹顶地平线变暗 | 天空光学修正项（`SkyOptics`）的纯函数锁 —— W7 的判据在这里，不在截图上：云量为零时逐位不变、阴天压暗 / 去饱和单调、臭氧透射 R<G<B、多散射增益封顶 |
| `app/src/main/java/com/spacetraveler/debug/probe/scene/SceneObjectInventory.kt` | 分类优先级, 八方位扇, 仰角跨度, 可见计数, 最近距离, 只列已实例化, 纯函数 | 场景物体探针的分类与聚合口径（不 import 平台 SDK）：一个实体算哪一类、按方位扇与仰角怎么分桶、`logLine` 只列已出现的类别。 |
| `app/src/main/java/com/spacetraveler/debug/probe/scene/SceneObjectProbe.kt` | 遍历根实体, 深度上限, 数量上限, 组件名集合, 不抛异常, 眼睛位置 | 把当前 `SpatialViewContent` 的实体树读成一份快照：有界递归、缺组件不炸、位置缺 `TransformComponent` 时不参与最近距离。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandSceneParseTest.kt` | 回归锁, 子指令分流, 间隔夹取, 非法参数拒绝, 缺省两秒 | 锁住 `scene objects` / `scene objects log` 的解析：子指令分流、秒数夹在 1–60、非数字拒绝、省略参数取默认。 |
| `app/src/test/java/com/spacetraveler/debug/probe/scene/SceneObjectInventoryTest.kt` | 回归锁, 分类优先级, 方位扇掩码, 仰角, 缺变换, 名字排序, 只列已实例化 | 锁住场景物体探针：组件优先级、八扇分布、仰角、无位置实体、Top 名字、日志只列已出现的类别。 |
| `app/src/test/java/com/spacetraveler/surface/GlslReservedWordTest.kt` | GLSL 保留字, 去注释后整词扫, 识别符约束, 编译静默失败, 检查器自检, 变量改名 | GLSL ES 保留字守卫：先剔注释、再按整词查保留字，把「着色器编译静默失败」提前到 JVM 上失败；自带一条检查器自检，检测器退化时测试直接红。 |
| `app/src/test/java/com/spacetraveler/tablet/surface/SurfaceBandSunFacingTest.kt` | 光向视线符号, 太阳天顶读日面, 天底读夜面, 地平线零, 负零格式, 分档与接管门不同, 缺数据 | 锁住 `surface gpu status` 的昼夜读数：太阳在正上方必须读 `+1.00(日面)`、正下方 `-1.00(夜面)`，并说明它为何曾被误判成"反号"（2026-11-27 晚 V6 结案）。 |
| `app/src/test/java/com/spacetraveler/tablet/surface/SurfaceBandBodyAxesTest.kt` | 天体固定系三轴, bodyAxesOf, toBodyX, 太阳方向同源, 昼夜点乘为正, 180 度偏航, 单位阵基判成夜面, 缺船头一起退化 | 锁住 §24（BUG-0167 根因 E）：`sunDirectionBody` 与 `toBodyX/Y/Z` 必须来自同一个 `SkyToBodyFrame` —— 太阳在眼位天顶方向时着色器点乘恒为 +1；用单位阵基则读成 −1（旧实现形态）。 |
| `app/src/test/java/com/spacetraveler/universe/SunAngularSizeTest.kt` | 回归锁, 1 AU 0.26644, 跨带一致, 下限生效边界, 1.78 AU, 贴脸夹到 90, 光度温度反解, GLSL 外晕对拍, 火星 0.175 度 | 锁住太阳角径口径（V7 / BUG-0168）：1 AU 半角、米/AU/比值三个入口同值、0.15° 下限在 1.78 AU 两侧的取舍、`asin` 越界夹取、Stefan–Boltzmann 正反变换、T2 片元日盘与 T1 外晕同一条 `psSunDiscIntensity` 曲线 |
| `app/src/main/java/com/spacetraveler/universe/adapter/SunDiskMesh.kt` | 太阳盘, 扇面, 顶点色, 不用贴图, 径向衰减, 临边昏暗, 外晕, BUG-0216 | 地面太阳盘的径向扇面网格：169 顶点、圆面+亮边+外晕全由顶点色承担（贴图路线会被平台丢实体） |
| `app/src/test/java/com/spacetraveler/universe/SunDiskMeshTest.kt` | 太阳盘, 顶点数, 物理半角, 边界强度, 半径单调, 形状自检 | 太阳盘网格的形状自检：顶点/索引数、圆面边界落点、强度随半径单调 |
| `app/src/test/java/com/spacetraveler/surface/adapter/CloudDomeMeshTest.kt` | 仰角分布, 地平线偏置, 单调递增, 两端闭合, 第 48 行水平线, 0–8° 加密到四倍, 间距比八分之一, 最宽四度, 两段直线映射 | `domeVertexElevationRad` 的 5 条纯函数锁：仰角随纬线严格递增且端点 ±90°、第 48 条恰在水平线、0–8° 行数 ≥ 旧均匀分布的 4 倍、地平线间距 ≤ 天顶间距的 1/4、任何相邻两行间距 ≤ 4°。不建网格（建一次要几十秒），毫秒级锁住整条链路上最容易算错的几何部分。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/AirDomeMesh.kt` | 空气透视层, 云前空气, 恒等性质, 同剖分, 份额乘地平线色, 消光 alpha, 半径份额 0.25, 层排序, 云端之内地形之外, ENU, 3185 顶点, 不建 uv0 | 空气透视层的整球网格：顶点色 = 天空份额 RGB + 消光 alpha，剖分与天穹逐段相同（恒等的前提），半径份额 0.25 由实体缩放承担。 |
| `app/src/main/java/com/spacetraveler/surface/AerialPerspective.kt` | 空气透视, 指数大气, 柱积分, 等效柱数, 到云带中面, 消光亮度, Rec.709, 臭氧计入, 不透明度上限 0.62, 水平极限, 标高, 纯函数 | 算"眼到云带中面"那段大气的消光比例：柱积分、到云距离、alpha 曲线与亮度折算，纯函数、JVM 可测。 |
| `app/src/test/java/com/spacetraveler/surface/adapter/AirDomeMeshTest.kt` | 剖分与天穹一致, 顶点色逐值相等, 地平线封顶 0.62, 天顶变薄, 地平线下相等, 真空零 alpha, 高空变薄, 半径单调 | 锁住空气透视层网格：49×65 剖分、顶点色逐值等于天穹份额、alpha 上限与随仰角的衰变。 |
| `app/src/test/java/com/spacetraveler/surface/AerialPerspectiveTest.kt` | 路径柱积分, 水平极限, 天顶只到中面, 高空变薄, 消光亮度, 臭氧计入, 恒等式, 上限夹取 | 锁住空气透视的四个纯函数：柱积分、到云带距离、alpha 曲线、消光亮度。 |
| `app/src/main/java/com/spacetraveler/planet/SunPathOptics.kt` | 太阳方向光学厚度, 空气质量, Kasten-Young, 天顶角, 地平线 37.9, 相对透过率, 白昼恒一, 多次散射折算, 暮光下限, 臭氧计入, 纯函数, GLSL 同源 | 候选 A：太阳越低、它走的气柱越长 ⇒ 逐通道算"短波先被吃掉多少"。闭合式空气质量（天顶 1 / 地平线 37.90）+ Rayleigh/Mie/臭氧垂直厚度，只输出**相对**透过率（天顶恒 1，白昼逐值不变）。 |
| `app/src/test/java/com/spacetraveler/planet/SunPathOpticsTest.kt` | 天顶为一, 地平线 37.9, 三十度约二, 随仰角单调, 白昼恒一, 贴地红移, 通道比 6.5, 真空恒一, 火星中性, 不归零 | 锁住太阳方向的光学厚度：空气质量曲线的四个锚点、相对透过率白昼恒 1、贴地 R>G>B、真空与火星档的退化行为。 |
| `app/src/main/java/com/spacetraveler/surface/cloud/CloudLayerSpec.kt` | 云层规格, 云底云顶, 覆盖度, 光学厚度, 多次散射, 8 步, 层数 | 一层体积云的**物理与形态参数**（`design/tellux-visual-alignment.md` §1.1 … |
| `app/src/main/java/com/spacetraveler/surface/cloud/CloudProfile.kt` | 云量配方, 噪声阈值, 密度到反照率, 同种子同云, 纯函数 | 体积云的**纯函数配方**（`design/tellux-visual-alignment.md` §1.1 / §1… |
| `app/src/main/java/com/spacetraveler/surface/cloud/CloudDomeParams.kt` | 云穹顶端口, ENU 坐标, 眼高海拔, 曲率系数, 噪声锚点, 日照色, 环境色, 云量, 演化秒, 调试档, 端口顺序 | `GPU 云穹顶 / 合成天空`的**参数打包**（ENU 单位向量、海拔米、`1/(2(R+h))`、噪声锚点、日照 / 环境散射色、云量与演化时间）：把散落的标量收成一个不可变数据类，端口顺序与 GLSL 形参一一对应（改顺序 = 静默失效）。 |
| `app/src/main/java/com/spacetraveler/surface/cloud/SurfaceSkyDomeParams.kt` | 合成天空端口, 地平线淡色, 天顶份额, 渐变带, 天空×透射率, 与 GLSL 同源 | `surfaceSky`（天空 × 云透射率 + 散射，一趟画完）的参数包：从云参数与 `GroundSkyLook` 反算地平线 / 天顶两端色与渐变带，**与 `cloudDome.glsl`、`AtmosphereSky` 同常量**（单测锁）。 |
| `app/src/main/java/com/spacetraveler/surface/cloud/CloudDomeGpuSteps.kt` | 步进预算, 16+12+4, T3-CLOUD 步数读数, 降档顺序, Kotlin 侧唯一副本, 与 GLSL 逐项比对 | GPU 云穹顶着色器的步进预算在 Kotlin 侧的**唯一副本**：`T3-CLOUD 步=` 读它，`CloudDomeShaderParityTest` 与 `cloudDome.glsl` 的 `CD_*_STEPS` 逐项比对（改一边不改另一边必红）。 |
| `app/src/main/java/com/spacetraveler/surface/cloud/CloudStatusText.kt` | 云状态读数, 图层开关, 云量覆盖, 三种看不见云的原因, 恢复指令, cloud status | `cloud status` 里「为什么看不见云」的两项原始读数（`图层=on/off（恢复指令）` 与 `覆盖=行星/0.xx`）：有效云量是 `图层 && 有大气 ? 覆盖 ?? 行星 : 0`，三种原因都会得到一个 `0.00`，所以必须分开印（BUG-0226）。 |
| `app/src/test/java/com/spacetraveler/surface/cloud/CloudProfileTest.kt` | 云配方锁, 同种子同云, 覆盖度单调, 层高不穿 | [CloudLayerSpec] / [CloudProfile] 的纯函数锁（`SURF-13` 判据 C0）。 |
| `app/src/test/java/com/spacetraveler/surface/cloud/CloudDomeParamsTest.kt` | 端口打包锁, 曲率系数, 极端夹取, NaN 退化, 眼高非负, 云量夹 0到1 | [CloudDomeParams] 的纯函数锁：曲率系数公式、云量 / 眼高 / 时间的合法域夹取、NaN 输入不产生非有限端口值。 |
| `app/src/test/java/com/spacetraveler/surface/cloud/CloudDomeShaderParityTest.kt` | 着色器镜像锁, 云穹顶常量, 层高一致, 步数一致, 只改一侧就红, 离线面积模型, `cloud_layer_area_model.py`, GLSL 与 Python 逐项同值, 覆盖度指数漂移, 三层七字段 | `cloudDome.glsl` 与 Kotlin 侧云参数（层底 / 厚度 / 密度 / 步数 / 阈值）以及 Python 离线面积模型的**逐值镜像锁**，防止只改一侧。 |
| `app/src/test/java/com/spacetraveler/surface/cloud/CloudStatusTextTest.kt` | 云状态读数锁, 图层关, 覆盖度零, 三种原因必须不同, 恢复指令, BUG-0226 | `CloudStatusText` 的纯函数锁：三种「看不见云」的原因（图层关 / 覆盖度 0 / 用行星云量）必须产生**三个不同字串**，图层关着时必须自带恢复指令 —— 修复前它们都显示成 `云量=0.00`。 |
| `app/src/test/java/com/spacetraveler/surface/cloud/SurfaceSkyShaderParityTest.kt` | 合成天空镜像锁, 渐变带宽 45 度, 地平线端色, 天顶份额, 只改一侧就红 | `surfaceSky` 与 `AtmosphereSky` / `SurfaceSkyDomeParams` 的**逐值镜像锁**：渐变带宽（45° = 0.7853982 rad）、地平线 / 天顶两端色、份额换算。 |
| `app/src/test/java/com/spacetraveler/surface/TerrainMesoMaterialShaderTest.kt` | 地貌带, 材质族, 曲率遮蔽, 拉普拉斯, 凹凸方向, 互补不叠乘, 零新增采样, 斑块降档 | 近景中尺度材质两件套（T-A1 24 m 地貌带 / T-A2 真实曲率遮蔽）的结构性锁：阈值四段有序、不许新增噪声采样、远场关闭、曲率符号（凹处更暗）与 `out` 初值、近场曲率与远处伪 AO 权重互补 |
| `app/src/test/java/com/spacetraveler/surface/TerrainProvinceShaderTest.kt` | 地貌省, 台地, 沙原, 坡积, 层理, 绝对高度切带, 合成z的1σ, 细节分支之外, 掩码补集 | 大尺度地貌省（T-A3 = 1–10 km 材质省 + 9 m 层理条带）的结构性锁：三段阈值有序、`TC_PROVINCE_SIGMA` 必须等于 `0.15·√(a²+b²)`、省在细节分支之外算、层理按绝对高度切且只在陡壁露出、沙原压低细节与砾石斑块 |
| `app/src/test/java/com/spacetraveler/surface/TerrainNearContrastShaderTest.kt` | 近场门, 足迹, 距离门已删, 格宽收缩, 脊沟砾石, 风纹, 冷灰色相, 石缝对称 | 锁住地形近场材质的结构判据：门禁按像素足迹而非距离、八度格宽的近场收缩、脊沟/风纹的形态与门控、冷灰色相与明暗对称（改坏了会红的那些不变量）。 |
| `app/src/test/java/com/spacetraveler/surface/TerrainReliefParallaxShaderTest.kt` | 视差遮挡, 视线步进, 切平面分量, 掠射下限, 位移截断, 方向自阴影, 只乘直射, 采样点替换, 运行期倍率, 零倍率早退, 端口31 | 近景视差遮挡（R1）的结构性锁：步进沿 −v 的切平面分量、`vz` 下限与位移物理截断、自阴影只乘直射项、命中点替换全部高频采样、倍率 0–2 夹取与零倍率早退、`CustomFunction_Default_30` 端口名与 USDA 端口 31 对应 |
| `app/src/main/java/com/spacetraveler/surface/adapter/GroundDetailTextures.kt` | 照片细节贴图, 砾石, 1.5米平铺, 反照率, 切线法线, 均值亮度, 异步装贴图, 打包进APK | 随 APK 打包的**照片地表细节贴图**（T4，2026-11-29）：1.5 m 见方的 CC0 砾石 + 土反照率与切线法线，并提供平铺尺寸与基准均值亮度供地形着色器做乘法归一。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/GroundShadowDisc.kt` | 矩形采样网格, 逐点覆盖度, 骨架子集剪影, 探针染色, 不测深度, 盒心归零 | 贴地剪影影子的 ECS 适配层：把纯函数给的胶囊并集按**矩形网格**采样成顶点色（每点乘覆盖度 × 浓度，RGB 恒 0 靠透明混合压暗），`UnlitMaterial(TRANSPARENT)`、不写深度也不测深度（否则大格距网格被地形深度咬掉）、包围盒盒心 `ZERO`，另有 `tint probe` 探针色口用于取证。 |
| `app/src/main/java/com/spacetraveler/surface/GroundShadow.kt` | 骨架投影, 胶囊并集, 翼展剪影, 半影平滑, 背太阳平移, 上限封顶, 只投影飞船 | 贴地剪影影子的**纯函数**：把飞船的骨架线段按各自高度 `min(40, (h+y)/tan(仰角))` 沿背太阳方向平移到地面，得 2D 胶囊并集（取 max 即并集，翼间与机身之间自动留缺口），覆盖度按点到线段距离 + `smoothstep(半径, 半径+半影)`，浓度 `0.62 × smoothstep(2°,20°)`，退化输入返回 `null`。 |
| `app/src/test/java/com/spacetraveler/surface/GroundShadowTest.kt` | 天顶不位移, 背太阳方向, 低太阳拉长, 地平截断, 覆盖度并集, 翼展剪影, 浓度单调 | 影子剪影的性质锁：天顶影子落在脚底、45° 位移等于高度且朝背太阳、低太阳长度 >3 倍天顶、仰角过低下不画、胶囊内覆盖 1.0 / 半影 smoothstep / 外部 0、翼尖被覆盖而翼外 2.6 m 为 0、浓度随太阳升高单调不减、重建节流。 |
| `app/src/main/java/com/spacetraveler/starmap/AuthoredSystemPositions.kt` | authored · system · positions · 光年 · 原点 · 星图原点 | 手写行星系的全局位置**（光年，原点 = 星图原点 = 银河系中心）。 |
| `app/src/main/java/com/spacetraveler/universe/CompactRemnantCatalog.kt` | compact · remnant · catalog · 具名致密天体目录 · 子星 · universe | 具名致密天体目录**：把天文学里有专名的黑洞 / 中子星 / 白矮星登记成可搜索、可跃迁的目标。 |
| `app/src/test/java/com/spacetraveler/starmap/AuthoredSystemPositionsTest.kt` | 光年原点, 手写坐标, 与星表一致, 不可双写, 单测 | 手写行星系位置的单测：**坐标必须压在星表同一颗星上**，防止"手写一套、星表一套"两个真值来源。 |
| `app/src/test/java/com/spacetraveler/universe/CompactRemnantCatalogTest.kt` | 名字能搜到, 类别对得上, 飞过去是同一个系统, 黑洞, 中子星, 白矮星 | 具名致密天体目录的单测：**名字能搜到、类别对得上、飞过去是同一个系统**。 |
| `app/src/main/java/com/spacetraveler/universe/SystemBodyTable.kt` | 天体几何表, 主星, 行星, 卫星, 按显示名查, 穷举, 航点几何, 遮挡判定 | 当前行星系的**天体几何表**：主星 + 行星 + 卫星，一份数据源（导航瞄的 / 判遮挡的 / 画出来的同源）。 |
| `app/src/test/java/com/spacetraveler/universe/SystemBodyTableTest.kt` | 穷举, 主星排第一, 打错名返回 null, 可锁定天体, 天体几何表 | 天体几何表（[SystemBodyTable]）的单测：**按天体类型穷举**，不是按目前有哪些算例。 |
| `app/src/main/java/com/spacetraveler/autopilot/DescentProfileProbe.kt` | 垂直段剖面, 实测速度, 律速, 偏慢, 不动, 长帧, 无法判定, BUG-0207 | 自动降落**垂直段**的每秒剖面读数（[DescentProfileProbe] 的输入）。 |
| `app/src/test/java/com/spacetraveler/autopilot/DescentProfileProbeTest.kt` | 垂直段剖面探针, 0_34 m_s, 长帧伪影, 末段不误报, 判定阈值, BUG-0207 | 垂直段剖面探针（BUG-0207 取证设施）的锁。 |

| `app/src/test/java/com/spacetraveler/surface/GasGiantDetailProbeTest.kt` | 气巨细节探针, 涟漪可辨, 云团轮廓, 结构对比度, p95-p50, 相邻差, 眼高自适应, 离线光栅, B9 判据, artifacts-t2, 木星 11R, 海王星 3.9R | `P2-B9` 的离线判据：用同一套 CPU 光栅烘 144×108 窗面（11 R⊕ 与 3.9 R⊕ × 5 m / 100 m / 20 km），输出 Rec.709 亮度分位数与相邻差，PNG 落 `artifacts/t2/` 供人眼 A/B |
| `app/src/test/java/com/spacetraveler/surface/GasGiantSeaSkinParityTest.kt` | 常量一致性, Kotlin 对 GLSL, 两份着色器, 气巨常量表, PS_GAS_*, 漂移锁, 换色风险 | `GasGiantSeaSkin` 与 `planetSurface.glsl` / `planetSurfaceLite.glsl` 的**常量同值锁**（36 个 float + 1 个 int）；类注释长期声称存在这条测试，2026-11-30 才补上 |
| `app/src/main/java/com/spacetraveler/atmosphere/GasGiantDescent.kt` | 气巨下降, 云顶之上, 云层里, 云层之下, 白化, 深度压暗, 蓝通道偏暖, 高程区间, 海面雾距随眼高, seaFogDistanceM, 4500 m 到 900 m | 气巨 / 冰巨的**下降场景**：把"眼在高程轴上的位置"换算成三个看得见的量（白化 / 压暗 / 偏暖），外加海面距离雾的特征距离 `seaFogDistanceM`（2026-11-30 起随眼高从 4 500 m 收到 900 m）。 |
| `app/src/main/java/com/spacetraveler/blackhole/HorizonSky.kt` | 事件视界, 逃逸锥, 光子环, 临界碰撞参数, 透镜天穹, 锥外纯黑, 眼高钳位 | 站在**事件视界**上时头顶那片天空的模型（`P2-B11`，2026-11-30 负责人拍板）。 |
| `app/src/main/java/com/spacetraveler/blackhole/HorizonSurfacePainter.kt` | 视界窗面, 纯黑地面, 逃逸锥天穹, 恒不透明, 眼高钳位, T2 | 黑洞**事件视界**的 T2 窗面着色器（`P2-B11`，2026-11-30）。 |
| `app/src/main/java/com/spacetraveler/platform/PendingResource.kt` | 异步准备, 空间线程, 同键合并, 过期回收, 所有权移交 | 按目标键保存一份在途结果，轮询领取，清理时回收晚到对象。 |
| `app/src/main/java/com/spacetraveler/platform/CurtainExchange.kt` | 非阻塞渲染, 颜色过期, 双片交接, 单任务 | 持有一对备用网格，丢弃迟到颜色，控制预热、补帧与撤销。 |
| `app/src/main/java/com/spacetraveler/platform/StagedResourceBatch.kt` | 分批注册, 资源准备, 交接, 回收 | 每次轮询至多接收一件，整批交付或失败回收。 |
| `app/src/test/java/com/spacetraveler/platform/PendingResourceTest.kt` | 异步准备, 重复请求, 晚到, 作废, 失败回归 | 验证排队取消、完成后清理、异常交接与单次领取。 |
| `app/src/test/java/com/spacetraveler/platform/CurtainExchangeTest.kt` | 红移, 过期, 撤销, 备用网格 | 验证单任务、预热不可见、连续迟到后恢复与失败回收。 |
| `app/src/test/java/com/spacetraveler/platform/StagedResourceBatchTest.kt` | 资源批次, 逐帧领取, 取消, 无效句柄 | 验证整批交接、同步执行器、晚到、创建及接收失败的释放。 |
| `app/src/main/java/com/spacetraveler/platform/TextureBinding.kt` | 贴图入口, UnlitMaterial, 有效性守卫, 空引用防护, 唯一适配 | 把贴图交给 `UnlitMaterial` 的**唯一入口**（带有效性守卫）。 |
| `app/src/main/java/com/spacetraveler/surface/GasGiantSeaFloor.kt` | 光谱海面, 气巨地表, 平坦伪高度场, 云墙天色, 色板同源 | 站在**光谱海面**上的气巨 / 冰巨地表外观（P2-B10 第二阶段，2026-11-30）。 |
| `app/src/test/java/com/spacetraveler/atmosphere/GasGiantDescentTest.kt` | 下降剖面锁, 白化端点, 深度增益, 蓝增益, 区间边界, 单调, 海面雾距, 贴地雾占比 | 气巨**下降剖面**的纯函数锁（P2-B10，2026-11-30）：白化 / 压暗 / 偏暖三支 + 雾距随眼高单调不增、3 km 与 20 km 的取值区间、贴地 5 m 雾 < 1%。 |
| `app/src/test/java/com/spacetraveler/blackhole/HorizonSkyTest.kt` | 逃逸锥公式锁, 半角端值, 光子环峰值, 锥外为零, 眼高钳位, 窗口占比 | 事件视界上的天穹**（`P2-B11`，2026-11-30 负责人拍板「透镜天穹 + 纯黑地面」）的事实锁。 |
| `app/src/test/java/com/spacetraveler/blackhole/HorizonSurfacePreviewTest.kt` | 离线光栅, 全黑判据, 天顶亮锥, 中心亮于四角, 出图 artifacts | 黑洞**事件视界**窗面的离线预览（`artifacts/t2/horizon-bh-*.png`）。 |
| `app/src/test/java/com/spacetraveler/surface/GasGiantSeaFloorTest.kt` | 光谱海口径锁, 海面判据, 平坦场, 色板一致, 非岩质 | 气巨光谱海地表外观的口径锁（P2-B10 第二阶段）。 |
| `app/src/test/java/com/spacetraveler/tablet/surface/SurfaceBandCenterBodyTest.kt` | 中心天体贴地, 曲壳带几何, 米制退化判据, 黑洞五米, 恒星五米, BUG-0232, 伴星距离, 名称回退, 白矮星外法线, BUG-0436 | 覆盖黑洞和恒星近表面的米制判据（BUG-0232）。验证主星及伴星贴近表面时的几何、旧布局名称兼容与标识冲突。 |
| `app/src/main/java/com/spacetraveler/portal/adapter/PortalDoorRig.kt` | 舱外门, 门框 GLB, 窗面挂 Portal, 分侧呈现, 遮罩板, 绕序朝 −Z, 材质换回 global, 借用世界不写世界级状态, 移动锁 R9, ownsWorld | 一扇立式矩形门的装配：门框（`portal_frame_slim_v1.glb`）+ 窗面（洞）+ 遮罩板，含 `PASSTHROUGH` 挂载与"按观察侧换 `enable` + 换材质" |
| `app/src/main/java/com/spacetraveler/portal/PairedPortalModel.kt` | 立式矩形门, 位姿纯函数, A1/B2 正面, 偏航, 消抖换侧, A2 净空, 净开口换算, 门框足迹, DoorFootprint, footprintHalfExtents, 轴对齐半尺寸 | 门位姿与分侧的**纯几何**：舱内 / 舱外门位姿、观察侧判定（带 0.02 m 消抖）、A2 可达性、门框足迹在给定朝向下的轴对齐半尺寸（摆放夹取用），零 SDK |
| `app/src/main/java/com/spacetraveler/portal/PortalWindowOcclusion.kt` | 遮罩曲线, w(d), d_far, 房间深度现算, 硬切, 兜底来源, 磨砂板 | 舱外门遮罩 `w(d)`：`d_far` 由房间深度现算并夹在 1.6–8.0 m，`fade = 0` 即阶跃（R11） |
| `app/src/main/java/com/spacetraveler/portal/PortalTraversal.kt` | 穿门判定, 跨过门平面, 净开口矩形, 绕过门框, THROUGH/AROUND, 消抖, 插值跨越点, 纯函数 | "有没有穿过这扇门"的纯判定：眼相对门的三个标量 → `NONE/THROUGH/AROUND`，跨越点用插值，消抖与观察侧共用 `0.02 m`（BUG-0235） |
| `app/src/test/java/com/spacetraveler/portal/PairedPortalModelTest.kt` | 朝向锁, A1/B2 不互换, 偏航 180, 消抖 0.02, A2 净空, 资产尺寸 | 门位姿 / 分侧 / A2 可达性的断言（`A1`/`B1` 写反在截图上极难归因，必须 JVM 卡住） |
| `app/src/test/java/com/spacetraveler/portal/PortalWindowOcclusionTest.kt` | 遮罩端点锁, 单调, 阶跃, smoothstep 中点, 上下夹, 兜底来源, describe 格式 | `w(d)` 的数值锁（P5-1）：端点 / 单调 / `fade=0` 是阶跃 / 夹值 / 兜底来源 / 日志格式 |
| `app/src/test/java/com/spacetraveler/portal/PortalTraversalTest.kt` | 抖动不算穿越, 慢速走过, 带内漏判, 横偏绕过, 高度绕过, 插值跨越点, 非有限头姿, describe 格式 | 穿门判定的回归锁：该传的必须传、旁绕的必须不传、眼停平面上抖动不得传送 |
| `app/src/main/java/com/spacetraveler/portal/adapter/CabinPortalRig.kt` | 舱内门, 借用共享世界, 穿门回调, 显隐, 移动锁, 切 Stage | 舱内矩形门的生命周期：建 / 摆 / 每帧判穿行；世界是借来的，绝不写世界级状态，也不销毁它。 |
| `app/src/main/java/com/spacetraveler/portal/PortalDoorTick.kt` | 一帧判定, 采样, 穿行, 观察侧, 消抖, 两扇门共用, 锚点, 基准采样不前移, `DoorTickResult.anchor` | 两扇门共用的每帧判定纯函数：采样 / 穿行 / 观察侧一次给出，避免舱内与舱外各判一套。`anchor` 只在采样离开 `±2 cm` 消抖带时前移，避免走路每帧 ~2 cm 必然落带内而吞掉跨越（BUG-0240）。 |
| `app/src/main/java/com/spacetraveler/portal/PortalDoorWalk.kt` | 假设眼位, 走门调试, 步长, 帧数, 最小距离, 正面偏移 | `door walk` 的假设眼位轨迹（纯数据推进）：两扇门共用一份，防止步长与帧数漂成两套。 |
| `app/src/test/java/com/spacetraveler/portal/PortalDoorTickTest.kt` | 穿行判定, 消抖, 反向不触发, 绕行, NaN, 两扇门共用 | 共用判定链的回归锁：正向跨平面才触发、反向与绕行不触发、抖动被消抖压住。 |
| `app/src/main/java/com/spacetraveler/portal/PortalDoorAnchor.kt` | 锚点持有者, 传送不作废会假穿越, 一帧被搬过门平面, 走路与传送同形, `invalidate`, 世界平移, BUG-0284 | 跨门锚点的**有效期规则**：走路（逐帧小位移）必须保留锚点，传送 / 重摆 / 假设眼位收尾必须显式 `invalidate()`；判据由调用方声明，不按步长猜。 |
| `app/src/main/java/com/spacetraveler/portal/PortalFrameShell.kt` | 门框抓握壳, 2 立柱 + 1 横梁, 门洞是空的, 空气能抓, 外扩1cm, 纯函数 | 传送门门框的**凸体近似壳**（纯函数）：两根立柱 + 一根横梁，门洞内不留体积 —— 修掉"站在门洞正中不动也能把门搬走"。 |
| `app/src/test/java/com/spacetraveler/portal/PortalFrameShellTest.kt` | 门框壳锁, 立柱可抓, 门洞不可抓, 横梁, 外扩1cm, 背面 | `PortalFrameShell` 的回归锁：立柱 / 横梁贴到算抓、门洞正中与门后空气不算、外扩 1 cm 边界、正反两面都可达。 |
| `app/src/test/java/com/spacetraveler/portal/PortalDoorAnchorTest.kt` | 传送不回舱, 三米平移判穿门, 二十五米, 不补假跨越, 两厘米走路仍判一次, BUG-0284, BUG-0240 不回归 | `PortalDoorAnchor` 的回归锁：不作废时复现假穿门、作废后 NONE、传送后不补一帧、走路仍只判一次 THROUGH |
| `app/src/test/java/com/spacetraveler/portal/PortalDoorWalkTrajectoryTest.kt` | 轨迹锁, 段数, 最少帧, 非法距离, 反向, 往返取证 | `door walk` 轨迹的边界锁：段数与采样点、短距离最少帧、非法距离返回 null、负距离反向。 |
| `app/src/test/java/com/spacetraveler/portal/PortalTraversalGateTest.kt` | 受理, 重复请求, 失败复位, 超时复位, 回调丢失, 不回退 | 穿行锁的回归锁（BUG-0236）：失败必须回 `IDLE`、超时必须解锁、`COMMITTED` 不得被后续失败打开 |
| `app/src/main/java/com/spacetraveler/portal/PortalTraversalGate.kt` | 穿行锁, 失败复位, 超时兜底, 一次性提交, 回调丢失, BUG-0236 | 一次穿行请求的三段状态机（`IDLE` → `PENDING` → `COMMITTED`）：`PENDING` 只有两条出口——失败回调与 3.0 s 超时；`COMMITTED` 不回退（U9）。纯逻辑，零 SDK |
| `app/src/main/java/com/spacetraveler/surface/TerrainPlacementViewpoint.kt` | 摆位视点, 窗心水平, 接触面竖直, 离地口径, 视差, 门里地面, BUG-0238 | 地形摆位的视点合成：水平取窗心（Portal 裁切）、竖直取船体接触面（飞行 `离地` 口径），纯函数零 SDK |
| `app/src/test/java/com/spacetraveler/surface/TerrainPlacementViewpointTest.kt` | 竖直接触面, 窗心 y 不许进摆位, 无窗回退, 地面在 −离地, 回归锁 | 摆位视点竖直基准的回归锁：窗心 / 眼睛的高度都不得进竖直分量，地面必须画在 −离地 处 |
| `app/src/main/java/com/spacetraveler/portal/PairedPortalAvailability.kt` | 产品门控, 停靠且舱内, 停靠且地表, 两扇互斥, 取代调试开关, 删开关不影响编译 | 成对矩形传送门的**产品门控**：舱内门 = 舱内 Stage 且已停靠、舱外门 = 地表 Stage 且已停靠；两扇门在同一时刻互斥存在，取代原来的 `DEBUG_PAIRED_PORTAL_DOOR` |
| `app/src/main/java/com/spacetraveler/portal/PairedPortalPairing.kt` | 配对不变式, 有符号距离, 横向零偏, 落点在正面, 容差1e-5, 夹取不误报, 一扇门一份判据 | 一扇门与"穿过去之后你站在哪"之间的**可断言关系**（R1）：门在落点正前方 `d` 米、正面朝落点、横向不偏；只量关系，不复制门位姿公式 |
| `app/src/main/java/com/spacetraveler/portal/PortalLoadingCurtain.kt` | 紫幕纯曲线, 呼吸, 就绪淡出, 30秒超时, 同一份内容不重亮, 只盖正面, 事件驱动不是计时, 就绪门槛, 接管门同一门槛 | 紫色光幕（需求 R10）的**纯曲线**：内容没装配好时把洞口盖成一块紫色（`0.62/0.40/1.00`、`±0.16` 呼吸、`0.8 s` 淡出、`30.0 s` 超时兜底），可不可见由调用方按"正面 × 未就绪 × 不在移动"决定。「就绪」不在本文件定义，由调用方喂 V3 CDLOD 的 `CdlodSurfaceRig.isVisible()`（与接管门同一条门槛，BUG-0239） |
| `app/src/main/java/com/spacetraveler/surface/SurfaceGatePlacement.kt` | 舱外门边界, 1.2到8米, 正负60度, 水面拒绝, 足迹四角高差, 判定顺序固定, 正角是左舷, 纯函数注入采样 | 舱外门的**空间边界**（R8）：距离 / 朝向 / 地形缺失 / 水面 / 足迹高差五条，拒绝必带原因；采样注入，所以 JVM 能穷举边界 |
| `app/src/test/java/com/spacetraveler/portal/PairedPortalAvailabilityTest.kt` | 停靠且舱内才建, 停靠且地表才建, 未停靠不建, 两个 Stage 互斥, 开关删除后仍建 | 产品门控的回归锁（S8）：只有"停靠 + 对应 Stage"才建门，两个 Stage 下不会同时有门 |
| `app/src/test/java/com/spacetraveler/portal/PairedPortalPairingTest.kt` | 随机200组, 距离等于约定值, 落点在正面, 变异检查, 门转180度不成立, 挪10厘米不成立, 横向1厘米不成立, 拿错落点 | R1 配对不变式的回归锁：随机位姿恒成立；转 180° / 挪 10 cm / 横偏 1 cm 三种变异必须被判不成立 |
| `app/src/test/java/com/spacetraveler/portal/PortalLoadingCurtainTest.kt` | 加载呼吸, 就绪瞬间连续, 超时自动淡出, 淡出归零, 中点一半, 时钟倒退按0 | 紫幕纯曲线的回归锁（R10）：就绪与超时两条出口都要淡出、淡出终点精确 0、负时间不改变相位 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceGatePlacementTest.kt` | 距离上下限, 朝向正负60, 正角是左舷, 水面拒绝, 足迹高差, 坡面不影响正面朝向, 判定顺序 | 舱外门空间边界（R8）的回归锁：四条边界各有接受 / 拒绝用例，且"判定不受坡面朝向影响" |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopePanelRig.kt` | telescope · panel · rig · 数字画面 · 望远镜控制屏 · 三条刻度带 · 星空常显 · 不随眼距隐藏 · paused 已移除 · 支架屏画面 | 望远镜控制屏上的**数字画面**：三条刻度带 + 星空缩略图 + 三个指示块；星空**常显**（只有求值结果为空才隐藏，不跟眼距联动）+ 准星 + 落点光标。 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeTubeGripRig.kt` | telescope · tube · grip · rig · 握持接线 · 镜筒 | 镜筒的**握持接线**：把手柄位姿喂给 [TelescopeTubeGrip]，返回本帧该摆到的角度。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeEyepieceView.kt` | 目镜接近显隐, 全可见 0.75 m, 冻结 1.20 m, 淡出 2.20 m, 无眼位按可见, 判据比边界更紧 | 目镜观察孔的**接近显隐**：玩家眼睛离眼杯越近，孔内的像面越亮；离开就淡出。三段阈值必须满足 `FULLY_VISIBLE < FREEZE < FADED_OUT`，否则会出现"已经看不见但还在算"；拿不到眼位一律按可见（取证优先） |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeVisibility.kt` | 工作档, 眼距, 冻结迟滞 0.3 秒, 走近立刻恢复, 无眼位不冻, 时钟不可用不冻, 盖板档, 隐藏档 | 望远镜在**当前眼距**下的工作档（`ACTIVE` / `COVERED` / `HIDDEN`）：超过 `FREEZE_M` 持续 0.3 s 才停采样（走远不抖），走近一帧就恢复；距离或时钟未知时一律 `ACTIVE`，不许因为拿不到眼位就把画面藏掉 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeVisibilityGateTest.kt` | 贴目镜全速, 隔一步不冻, 走出冻结距离, 隐藏档, 0.3 秒迟滞, 走近立刻恢复, 无眼位不冻, reset 回全速 | 望远镜工作档判定的回归锁：冻得太早（隔 1 m 就看不见）与冻得太晚（隔着舱门还在做星表采样）两种错法都要红；两条永远成立的边界是"距离未知不冻"与"走近一帧都不等" |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeEyepiecePlane.kt` | telescope · eyepiece · plane · 像面跟随 · 跟随间隙 · 近裁剪面 · 筒底夹紧 · 侧向门槛 · 头显中点 · 两眼中点 · IPD 半宽 · 单眼贴目镜 · 轴向下限 · 孔口上方 2.5mm | 目镜像面盘的**位置**（锚点局部 `+Y`）：眼在筒外停在孔口上方 2.5 mm，贴进筒内恒定让出 `EYE_GAP_M`（30 mm，避开近裁剪面），最深夹到筒底上方 1 mm；跟随门槛按**头显中点**取 50 mm，另加轴向下限挡住"站在轴线下方的头"（纯函数，JVM 可测）。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeEyepiecePlaneTest.kt` | telescope · eyepiece · plane · test · 跟随 · 触底 · 侧向 · IPD 半宽 · 单眼 · 轴向下限 · 间隙可调 | [TelescopeEyepiecePlane]：像面跟随的 12 个分支锁（静止 / 进带 / 跟随 / 触底 / 侧向 / IPD 半宽 31·35 mm / 轴向下限 / 间隙夹取 / NaN）。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopePanelControl.kt` | 刻度拖动, 绝对映射, 倍率冻结, 下条优先 | 三条刻度的拖动换算：抓取瞬间记起点，之后按绝对映射改指向或倍率。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopePanelGeometry.kt` | 面板布局, 刻度间距, 射线求交, 三分区, 满行程, 每格角度 | 控制屏的显示区几何、左/下/右分区判定、射线求交与刻度↔角度换算（纯函数）。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeTubeGrip.kt` | 握筒, 筒轴距离, 相对旋转, 指向锥夹紧 | 直接握持镜筒转向：手到筒轴线段距离判可抓、相对旋转换成新指向并夹进指向锥。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeZoom.kt` | 连续倍率, 对数刻度, 倍率刻度, 视场反解 | 望远镜的连续倍率：右侧刻度归一化位置 ↔ 倍率 ↔ 视场（1×…3000× / 30°…0.01°）。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeEyepieceViewTest.kt` | telescope · eyepiece · view · test | [TelescopeEyepieceView]：目镜接近显隐的纯函数锁。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopePanelControlTest.kt` | telescope · panel · control · test | [TelescopePanelControl]：三块刻度的拖动换算锁。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopePanelGeometryTest.kt` | telescope · panel · geometry · test | [TelescopePanelLayout]：控制屏面几何与刻度换算的纯函数锁。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeTubeGripTest.kt` | telescope · tube · grip · test | [TelescopeTubeGrip]：直接握持镜筒的纯函数锁。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeZoomTest.kt` | telescope · zoom · test | [TelescopeZoom]：连续对数倍率的纯函数锁。 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeNamePlate.kt` | telescope · name · plate · 名字条 · 光栅化 · 异步贴图 · LRU 缓存 · 加法混合 | 支架屏准星旁的**目标名字条**（一块贴了文字的加法混合面片，光栅化在后台执行器上、按字符串缓存）。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeCrosshair.kt` | telescope · crosshair · 瞄准半径 · 锁定候选 · 跳过不可锁定光点 · 铺满视场 · 星等标签 | 支架屏中央准星的**两种取法**：瞄准（视场 10% 内最近光点，只读）与锁定（整幅画面里最近的有 `bodyId` 光点）。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeCrosshairLink.kt` | telescope · crosshair · link · 单向通知 + 结果反馈 · 导航改锁 · 回黄 · 不跟随新目标 · 状态锁 | 与导航系统联动的**单向通知 + 结果反馈**状态机（只读 `warpTarget().id`，不存角度 ⇒ 结构上无法驱动望远镜）。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeCrosshairLinkTest.kt` | telescope · crosshair · link · test · 单向通知 · 状态锁 | [TelescopeCrosshairLink]：望远镜准星与导航系统"单向通知 + 结果反馈"的状态锁。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeCrosshairTest.kt` | telescope · crosshair · test · 准星 · 瞄准谁 · 点谁锁定 | [TelescopeCrosshair]：准星"瞄准谁"与"点谁锁定"的纯函数锁。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeImageStyle.kt` | 观测画面, 核心软边, 光晕, 十字星芒, 视场光阑, 亮度排名, 径向衰减 | 目镜与支架屏**共用的一份显示画法**：光点分层（核心 / 光晕 / 星芒）、星芒按本帧亮度排名取前几、以及铺满视场时的径向暗角。 |
| `app/src/test/java/com/spacetraveler/telescope/TelescopeImageStyleTest.kt` | 观测画面, 星芒排名, 光晕门槛, 径向衰减, test | [TelescopeImageStyle]：观测画面画法的纯函数锁（分层、星芒排名、暗角单调）。 |
| `app/src/main/java/com/spacetraveler/cockpit/TargetLabelFacing.kt` | 目标标签, 眼位, 朝向去抖 | 显示期间按间隔采样方向并过滤轻微抖动 |
| `app/src/main/java/com/spacetraveler/cockpit/ThrottleTravel.kt` | 匀速跟手, 后段2秒, 前段4秒, 跨零 | 把手位换成普通行程内每帧可达的杆位 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/ThrottleScale.kt` | 内侧刻度, 滑架指针, O/D, DN | 按两段手推时间在右槽旁绘制贴面刻度，指针随滑架移动 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/ThrottleFeedbackRig.kt` | 推杆, 档位声, 指示灯 | 连接推杆状态、档位声效和空间指示灯 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitAssemblyRig.kt` | cockpit · assembly · rig · 座舱操作三件套 · 央仪表台 · 速度推杆 · rootShiftM · 装配根平移 | 座舱操作三件套**（中央仪表台 + 速度推杆 + 飞行摇杆）的装配根与每帧驱动。位置常量是 Stage 口径，`rootShiftM` 把三个根的水平位置换到内容空间（y 由 `floorY` 管）。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitConsoleTrays.kt` | cockpit · console · trays · 两个托盘上的显示件 · 央仪表台 · 地形六边形 | 中央仪表台**两个托盘上的显示件**（左：地形六边形，右：黄色线框小飞船）。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitFixtureGrab.kt` | cockpit · fixture · grab · 锚定抓握 | 锚定抓握**（用户 2026-12-03 的第 2 类）在座舱三件套上的适配层。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitOcclusionRig.kt` | cockpit · occlusion · rig · 房间遮挡 · 九点采样 · 全挡才藏 · 4Hz · 抓握豁免 | 座舱三件套的**房间遮挡适配**：九点采样全被墙挡才隐藏，抓在手上的件豁免。 |
| `app/src/main/java/com/spacetraveler/cockpit/FlightGrip.kt` | 双手, 同杆互斥, 握拳 | 根据双手抓取快照与占用决定当前手能否持杆 |
| `app/src/main/java/com/spacetraveler/cockpit/ThrottleFeedback.kt` | 推杆, 档位, 亮度, 衰减 | 计算档位灯条、闪烁亮度与距离增益 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitGrabEnvelope.kt` | cockpit · grab · envelope · 抓握包络 · 近似壳 · 胶囊 · 有向长方体 · 外扩 1cm | 座舱三件套的**抓握包络表**：5 个部位逐件登记「模型外扩 1 cm」的近似壳（杆身=胶囊、底座与仪表台=有向长方体），是 `CockpitFixtureGrab` 手重叠判据的唯一来源。 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitLayout.kt` | cockpit · layout · 摆位口径 · 座舱操作三件套 · 坐标 · 正前方 · 托盘抬升 · 显示件抬起 · 60mm | 座舱操作三件套的**摆位口径**（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）；含托盘显示件的法向抬升量（当前 60 mm） |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitMotion.kt` | cockpit · motion · 模型动作 · 速度推杆 · 杆位 · 局部 | 速度推杆的**模型动作**：杆位 → `ThrottleSlide` 的局部 Z 平移。 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitShipShell.kt` | cockpit · ship · shell · 半透明壳 · 托盘小飞船 · 实体壳 · 假光照 | 托盘小飞船的**半透明实体壳资产**（由 `tools/asset/build_ship_shell.py` 生成）。 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitShipWire.kt` | cockpit · ship · wire · 线框资产 · 托盘小飞船 · 生成 · 姿态符号 · 偏航取负 · 翻滚取负 · 姿态指示 | 托盘小飞船的**线框资产**（由 `tools/asset/build_ship_wireframe.py` 生成）；`CockpitShipPose` 的显示姿态（符号与 `FlightDynamics` 同号）。 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitTerrainHex.kt` | cockpit · terrain · hex · 左托盘 · 央仪表台 · 地形六边形 | 中央仪表台**左托盘**上的地形六边形（用户 2026-12-03 要求）。 |
| `app/src/main/java/com/spacetraveler/debug/probe/cockpit/CockpitOcclusionProbe.kt` | cockpit · occlusion · probe · debug · 探针 · 遮挡 | 遮挡取证的**一次性探针**（已断开，留作复测）。 |
| `app/src/main/java/com/spacetraveler/debug/probe/cockpit/CockpitTranslationProbe.kt` | cockpit · translation · probe · debug · 探针 · 平移关节 | 平移关节出画取证的**一次性探针**（已断开，留作复测）。 |
| `app/src/main/java/com/spacetraveler/room/occlusion/RoomOcclusion.kt` | room · occlusion · 矩形遮挡面 · 一块 · 坐标 | 一块**矩形遮挡面**（米，Stage 坐标）：一段墙或一块水平面的近似。 |
| `app/src/main/java/com/spacetraveler/room/occlusion/RoomOccluderPolicy.kt` | room · occlusion · 遮挡体 · 承重面 · 家具 · 纯函数 | **哪些网格锚点当深度遮挡体**：默认收家具、剔承重面（与舷窗共面会闪）。 |
| `app/src/main/java/com/spacetraveler/room/occlusion/PortholeAperture.kt` | room · occlusion · 防墙壁遮挡区间 · 柱体 · 边框轮廓截面 · 两侧各0.5m · 轮廓膨胀 · 墙面三角形相交 · 只吸附窗 | 一扇**吸附在墙上的舷窗**的防墙壁遮挡柱体：截面 = 边框轮廓外扩（窗框带宽 + 余量），沿墙法线两侧各 0.5 m；判断哪些墙面三角形该从深度遮挡体里挖掉（凸面球冠窗与普通平面窗共用） |
| `app/src/test/java/com/spacetraveler/cockpit/ThrottleResponseTest.kt` | 退档急刹, 倒车, 速度迟滞, 自动回中 | 从手位到飞行积分验证速度范围、追杆时间和制动方向 |
| `app/src/test/java/com/spacetraveler/cockpit/ThrottleTravelTest.kt` | 手推计时, 中线对齐, 卡位, 净空 | 验证手推速度、换向、刻度位置与特殊档边界 |
| `app/src/test/java/com/spacetraveler/cockpit/FlightGripTest.kt` | 双手, 抓握, 占用 | 验证双手飞控选择和占用规则 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitGrabEnvelopeTest.kt` | cockpit · grab · envelope · test · 仪表台端部 · 杆身全长 · 壳外空气 · 随根旋转 | 抓握包络表的**纯函数锁**：仪表台端点（0.50 m）能抓而旧球判据抓不到、杆沿全长可抓、壳外空气不抓、搬走与旋转后壳跟着走。 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitShipShellTest.kt` | cockpit · shell · test · 资产面数 · 假光照 · 包围盒 · 内切圆 | 半透明壳资产与几何的**纯函数**判据（面数 / 缩放基准 / 亮度区间 / 俯视内切圆）。 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitDomainTest.kt` | cockpit · domain · test · 纯函数 · 座舱操作三件套 · 判据 | 座舱操作三件套的**纯函数**判据。 |
| `app/src/test/java/com/spacetraveler/room/occlusion/RoomOcclusionTest.kt` | room · occlusion · test | 房间遮挡判定的纯函数锁（`RoomOcclusion`）。 |
| `app/src/test/java/com/spacetraveler/room/occlusion/RoomOccluderPolicyTest.kt` | room · occlusion · test · 遮挡体 · 承重面 · 家具 | 遮挡体准入的回归锁：家具必须收、承重面默认必须剔。 |
| `app/src/test/java/com/spacetraveler/room/occlusion/PortholeApertureTest.kt` | room · occlusion · test · 防遮挡柱体 · 轮廓内挖 · 矩形四角保留 · 两侧各0.5m · 长条横跨 · 圆形窗缘采样 · 退化轮廓 | 防墙壁遮挡柱体的回归锁：轮廓内命中、矩形四角（外接圆内但轮廓外）保留、±0.30 m 挖 / ±0.60 m 不挖、垂直面不挖、侧墙换基、24 边形圆窗缘、退化轮廓不挖。 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitSupportSurface.kt` | 承载面 · 家具顶面 · 足迹重叠 · 眼高 · 净空 · 摆位高度 · 足迹平移 · shiftedBy · 与承载面同域 | 座舱三件套该站在什么高度上（纯函数，JVM 可测）。`Footprint.shiftedBy` 让足迹与承载面同时换到内容空间，重叠判据才不偏一个房间向量。 |
| `app/src/main/java/com/spacetraveler/debug/probe/cockpit/CockpitTrayProbe.kt` | 托盘探针 · 圆心标记 · 圆环 · 盘沿比对 · 机头朝向 · 取证件 | 托盘定位探针：把"程序以为的托盘"画出来（圆心 + 一圈圆环 + 机头指示）。 |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomSupportSlabs.kt` | 网格锚点 · 主导语义 · 家具顶面 · 俯视盒 · 承载面 · 坐标空间换算 · 两对角点 | 从空间网格锚点里提取可承载面（家具顶面）的俯视盒，供摆位使用；`load(mapPoint)` 把盒子换到内容空间（只换两个对角点，不逐顶点） |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomMonitor.kt` | 房间感知, 串行轮询, 网格通知, 快照复用, 跟踪中断, 位姿复核 | 订阅网格更新，按需全量复核并独立读取平面，保留已确认结构并拦截旧时段回包。 |
| `app/src/main/java/com/spacetraveler/room/occlusion/SupportSlab.kt` | 俯视矩形 · 顶面高度 · 重叠面积 · 承载 · 值类型 | 一块可以托住物体的水平面：世界俯视矩形 + 顶面高度（米，Stage 坐标）。 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitSupportSurfaceTest.kt` | 摆位高度 · 床面 · 地板兜底 · 眼高过滤 · 重叠门槛 · 足迹平移 · 两边同挪重叠不变 | 座舱三件套摆位高度的判据（纯函数）：床 / 地板 / 眼高 / 重叠门槛，以及足迹换域后重叠结论不变。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandHudPlacementParseTest.kt` | 落点体检, probe 三参, 缺参拒绝, 多参拒绝, 角度必须是有限数, 物品 id 小写, probe 不是物品, 旧单参形式 | `hud place probe <id> <方位> <仰角>` 的解析锁：参数缺一 / 多一个 / `NaN` 全部拒绝（不许退化成"默认角度解算"），id 统一小写，且 `probe` 是新分支而不是新物品 id（`hud place star_map` 仍走布置模式） |
| `app/src/main/java/com/spacetraveler/hud/HudSurfacePages.kt` | 天体表面四屏, 层级链兜底, 第四级是脚下天体, 米每秒, 步行, 已登陆天体页, 表面清单 | 天体表面 Stage 的四屏内容装配（纯函数，零 SDK）：交接单的层级链 + 脚下经纬度 + 步速 + 飞行器状态 → hud-1..4 页；与舱内共用同一批页面类型与 hud-4 清单，差异只在"填什么数" |
| `app/src/test/java/com/spacetraveler/hud/HudSurfacePagesTest.kt` | 第四级兜底, 缺级不顶替, 目标四级短横, 天体页名称, 气巨条带, 卫星标签, 步行载具, 米每秒格式, 表面清单三件, 已放出状态 | 地表四屏口径锁：层级链第 4 级恒为脚下天体、缺级写 `-`、地表无瞄准目标 / 航线、气巨按细分类型画条带、无载具写"步行"、速度用 `m/s`、hud-4 是天体表面三件清单 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveHudDragTest.kt` | 星图摇盘, 径向命中, 斜向限速 | 检查各面摇盘的命中范围和拖动速度 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ChartRouteTest.kt` | 星图航点, 拖动, 拾取 | 验证拖动落点、航线分页和拾取 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveSearchTest.kt` | 星图搜索 · 归一化 · 稳定排序 · 排名前列 | 比较只保留前几名和全量稳定排序的结果。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveMenuLayoutTest.kt` | 星图菜单 · 双按钮 · 三按钮 · 禁用 · 捏合 | 检查不同按钮数量下的菜单命中与空白、禁用区域的捏合处理。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveChartParamsTest.kt` | 约束, 净化, 派生半径, 可调区间, 默认值 | 沉浸星图三条几何参数的回归锁：`边长 > 1 m > 边界 > 挤压 > 5 cm`、越界夹取、`被选中半径 = 边界 − 1 cm`、绑定相对顺序。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveChartSessionTest.kt` | 选中, 展开, 坍缩栈, 挤压, 回弹, 对齐, 重置, 导航禁用, 无数据置灰 | 沉浸星图状态机的回归锁：壳 → 选中 → 展开 → 坍缩、姿态栈回退、挤压阈值与回弹、对齐 / 重置、导航中拒绝操作。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveSystemTest.kt` | 星图回归, 轨道对齐, 双星, 空白捏合, 火星, 金星, 裁剪, 经线, 六面出入 | 验证轨道与掐捏选取、放大后的天体类型、贴图方向、接缝和裁剪显隐。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveGestureTest.kt` | 单手平移, 双手倍率, 挤压只算负, 死区, 每帧上限, 平移夹取 | 沉浸星图手势的回归锁：只输出平移 / 倍率 / 间距增量（无旋转）、中点平移、倍率夹取、挤压进程只累计负向、死区。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveWaypointTest.kt` | 草稿生命周期, 表面吸附, 层级限制, 飞船贴天体, 经纬度 | 航点草稿与飞船标志的回归锁：黄球 → 确认变绿、3 cm 吸附、高层只能贴表面、微波背景不可建点、飞船贴天体经纬度。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveRouteTest.kt` | 站点四态, 跃迁红段, 删除规则, 清除, 弓形排版 | 「航线编辑」页的回归锁：已飞 / 当前 / 下一站 / 待前往、跃迁目标红段、正在跃迁的站不可删、删除后重连、弓形下行排版。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveFogTest.kt` | 光谱混色, 紫色基色, 浓度, 内外深浅 | 每层体积雾配色的回归锁：黑体色主导混色、可见宇宙固定紫、浓度按层递减、内浓外淡。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveGeometryTest.kt` | 立方体夹取, 经纬度往返, 圈朝向, 贴面 HUD, 退化输入 | 沉浸星图纯几何的回归锁：球心逐轴夹取、经纬度往返、边界圈正对玩家、贴面 HUD 5 cm 外移与横向夹取、退化输入不产生 NaN。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveChartSceneTest.kt` | 壳单选, 圈正对玩家, 菜单按钮, 雾, 置灰, 航点, 飞船贴地, 贴面 HUD, 导航门, 弓形图 | 场景装配的回归锁：壳与选中不重复画、边界圈朝向、菜单按钮可用性（无展开 / 创建航点 / 确定航点）、雾配色、立方体外 HUD、导航中禁用、航线仪表四态。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveFieldTest.kt` | 雾片边界, 光晕衰减, 近眼裁剪, 星场缓存 | 验证粒子预算、光晕、投影阈值及平移时的星场复用。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersivePinchGridTest.kt` | 虚空掐捏, 逻辑网格, 放大动画, 空白选中, 平移失效, 星芒, 纹理裁剪 | 验证网格边界、结构归属、空白处选中、裁剪面积及亮点过渡。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveHudPointerTest.kt` | 射线平面求交, 光标落点, 命中按钮, 命中标签页, 背面不命中, 超出面板不命中, 平行不命中 | 手柄指向的回归锁：正视 / 斜视落点与 UV、两页的标签页与按钮命中、从背面打不中、面板外与平行射线返回未命中。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveMeshGeometryTest.kt` | 棱线不出界, 圈在正对平面, 虚线十段, 球面半径, 段数上限, 退化输入 | 纯网格图元的回归锁：12 条棱不出立方体加自身粗细、环点全在朝向平面且半径落在内外半径之间、1 m 虚线 10 段、球面点距离等于半径、极值段数被夹取、退化输入返回空网格。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveChartCommandTest.kt` | 指令解析锁, 拒绝非法值, 参数三键, 摆位偏移, hud 页, 未知子命令 | `chart ...` 解析的回归锁：每个子指令的合法形态、缺参 / 非数字一律拒绝、`params` 与 `place` 的三键与三偏移。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveStructureSourceTest.kt` | 结构表, id 形态, 层级, 坐标不越界, 色温反推, 名称 | 结构表的回归锁：id 分段可反查、层级链正确、点都在立方体内、星场色反推色温、名字不含类型 toString。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveGrabRouterTest.kt` | 抓取目标, 正对命中, 擦边命中, 未命中, 射线背后, 起点在球内, 非选中相位, 退化输入 | 握持仲裁的回归锁：正对 / 擦边 / 背后 / 起点在球内四种几何判定、非 `SELECTED` 一律空处、空射线与 NaN 中心 / 半径回落到空处。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveGestureTrackerTest.kt` | 开局锁目标, 只问一次, 松手一次, 空输入复位, 未握持不动作, 双手缩放下发, 复位后可重开 | 握持会话的回归锁：目标只在按下那一帧求值、拖动中不重算、全松手只发一次 `released`、空输入立即复位、没有握持能力时不产生任何动作。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveChartModeTest.kt` | 模式持久化, 默认沉浸式, 认不出回默认, 存档名往返, 兜底桌面沙盘 | `ImmersiveChartMode` 的存档往返与兜底回归锁（4 例，零 SDK）：默认 `IMMERSIVE`、认不出的名字回默认、两种模式存档名往返、兜底是 `TABLETOP`。 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudCelestialModelRig.kt` | hud-2 · 三维 · 星系盘 · 黄道轨道 · 天体球 · 不透明 | hud-2 面板前方叠的不透明实体模型：星系螺旋盘 / 黄道轨道行星系 / 天体球，文字仍走平面贴图。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveFogVolume.kt` | 体积雾 · 光谱配色 · 夹进球内 · 选中雾 · 黄道薄雾 | 每一层星图的体积雾形态：光谱混色、CMB 球内夹取、选中目标自带雾（`fitInside`）、黄道面薄雾。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersivePreview.kt` | 选中预览, 星系盘, 倾斜轨道, 天体球, 加载完成 | 为光圈组装星系盘点云、行星系轨道与天体球的外观数据。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveSearch.kt` | 模糊搜索 · 前缀 · 子序列 · 结果行 · 定位 | 星图 HUD「搜索」页的模糊匹配：包含 / 前缀 / 子序列三档，最多 5 行结果，供「查看」定位选中。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveShellVisibility.kt` | 球壳显隐 · 放大淡出 · 家位 · 选中限位 · 展开进度 · 不透明度阈值 | 微波背景球壳的显隐口径：家位不透明、放大线性淡出、到限位整块不画；纯函数，渲染层只读结果。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveShellVisibilityTest.kt` | 球壳显隐 · 淡出曲线 · 展开进度 · 阈值判定 · 退化输入 | 锁住 `ImmersiveShellVisibility` 的分段曲线：家位 1.0、半程 0.5、限位 0.0、展开 0.55 起淡出、低 alpha 直接隐藏。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitConsoleScreenRig.kt` | 附着屏, 中间屏, 贴图, 后台光栅, 子实体 | 把仪表台中间屏的附着屏建在仪表台根下，并在内容变化时后台重画贴图。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsoleScreenLayout.kt` | 屏幕几何, 射线求交, 标签栏, 星球命中, 按钮命中 | 提供中间屏的屏幕平面、UV 换算与点击命中判定（纯函数）。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsoleScreenPage.kt` | 标签页, 信息, 定位, 自动驾驶, 瞄准预览, 轨道比例 | 定义中间屏三个标签页的不可变内容模型与轨道显示比例。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsoleNavigationBodies.kt` | 中间屏, 定位, 母行星, 卫星, 锁定目标 | 用本系的行星和卫星装配驾驶台定位图，保留天体身份和母子关系。 |
| `app/src/test/java/com/spacetraveler/cockpit/ConsoleScreenLayoutTest.kt` | 屏幕求交, 背面拒绝, 标签命中, 星球命中, 按钮状态 | 锁住中间屏几何、命中与轨道比例的纯函数行为。 |
| `app/src/main/java/com/spacetraveler/pointer/PointerCursorBitmap.kt` | 64² 贴图, 环 + 心点, 径向渐变, 白色蒙版, 加法混合, 亮度缩放 | 把统一样式画成一张贴图：85% 亮的环 + 0 → 满亮 → 0.55 r → 90% → 1.0 r 黑的心点渐变，可传蒙版色供已有颜色管线的屏复用。 |
| `app/src/main/java/com/spacetraveler/pointer/PointerCursorStyle.kt` | 指向光标, 0.7° 角直径, 环半径比, 环线宽比, 心点半径比, 琥珀 #FFD84A, 距离换算, 唯一权威 | 全项目「手柄指向点」的唯一视觉权威：角直径与比例常量、眼距 → 四边形边长 / 环半径 / 环宽 / 心点半径 / 衬边宽度的换算。纯 Kotlin，无 SDK 依赖。 |
| `app/src/test/java/com/spacetraveler/pointer/PointerCursorStyleTest.kt` | 线性换算锁, 零距离不出 NaN, 心点在环内, 环宽不填实, 颜色一致性, 贴图 64² | 统一指向点的纯函数锁：两倍距离两倍边长、负距离归零、心点半径 < 环半径、描边小于半环、浮点颜色与打包 ARGB 同色。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/ConsolePanelRegistration.kt` | 面板登记, 面板 key, 认领实体, 超采样尺寸 | 在 `attachments` 作用域里登记中间屏的平台面板（930×796 dp + Compose 内容）。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsolePanelActions.kt` | 面板契约, 页面状态, 点击回传, 屏幕 UV | 面板与宿主之间的两件事：读当前页、回传点击 UV（与调试通道同一条命中判定）。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsolePanelSpec.kt` | 超采样, 承载缩放, 2.5px每毫米, 毫米换算 | 平台面板的尺寸口径：2 倍 dp + 承载实体 0.5 缩放拉回真实尺寸（纯数字，可 JVM 测）。 |
| `app/src/main/java/com/spacetraveler/cockpit/ConsoleScreenPanel.kt` | Compose 版面, 标签栏, 轨道图, 公交站, 航点列表, 瞄准预览, density 重置 | 中间屏的面板内容（三页 Compose 版面，字号按物理毫米给）。 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeRestoreAttachmentTest.kt` | 悬浮自愈, 重新吸附, 前墙轮廓, 存档恢复, 离墙窗, 贴边容差, 出墙不吸附, 侧墙窗不被前墙兜底吸走, 宽度匹配, 高度变化仍兜底 | 恢复存档时把"坐标属于前墙"的离墙窗吸附回前墙的纯函数契约（10 例，零 SDK） |
| `app/src/test/java/com/spacetraveler/window/render/PortholeRestoreWallMatchTest.kt` | 侧墙自愈, 按存档尺寸找回, 唯一命中, 尺寸相同不猜, ambiguousIds, 轮廓出墙不吸, 原本悬浮不参与, 两道自愈都不吸 | 侧墙 / 后墙窗失配后按存档墙面尺寸找唯一同一面墙的纯函数契约（9 例，含与前墙兜底的组合锁） |
| `app/src/test/java/com/spacetraveler/room/FrontWallChoiceTest.kt` | 前墙选择, chooseFrontWall, 船头墙优先, 矮墙兜底, 1.76米墙, 全不可承载返回null | 「前墙 = 船头墙，取不到才退回最近的墙」的纯函数契约（4 例）；`bestWall` 兜底在模拟器不可构造，这是唯一验收手段 |
| `app/src/test/java/com/spacetraveler/room/StableRoomTest.kt` | 房间, 稳定性, 网格通知, 墙面保留, 复核期限 | 验证对象筛选、持窗强制读取、缺失保护、版本竞争和快照复核期限。 |
| `app/src/test/java/com/spacetraveler/architecture/LayeringRules.kt` | 分层规则数据表, 禁止边, 冻结债务, 只许减少, 叶子包, 受限包, 零SDK包, adapter例外, 每条带理由, 审查R13, 审查R17 | 分层契约的**唯一规则表**：16 条禁止边 / 2 条冻结边 / 5 个叶子包 / 1 个受限包 / 18 个零 SDK 包 / **17 个 adapter 例外包（2026-12-05 起含 `universe`）**，每条都写清理由与依据文档。`universe` 的 20 个 SDK 文件搬进 `adapter/` 后，原 `frozenSdk` 债务表**已删除**（R17） |
| `app/src/test/java/com/spacetraveler/architecture/LayeringAudit.kt` | 源码扫描, 一级包, import别名, adapter例外, 零SDK, 只读文本, 审查R13 | 分层规则扫描器（**只读源码文本**、不编译）：按路径推一级包、解析 `import com.spacetraveler.<pkg>.`（含 `as` 别名）、按 `adapter/` 过滤 SDK import |
| `app/src/test/java/com/spacetraveler/architecture/LayeringAuditTest.kt` | 护栏自测, 临时源码树, 子包归属, 别名识别, adapter跳过, 规则表不许重复, 审查R13 | 护栏自己的回归锁：用 `createTempDirectory` 造最小源码树，验扫描器的子包归属 / 别名 / `adapter/` 例外，并断言规则表同一方向不许登记两次、每条必须写理由 |
| `app/src/test/java/com/spacetraveler/architecture/LayeringContractTest.kt` | 分层契约, 禁止边, 冻结债务只许减少, 叶子包零依赖, 受限包白名单, 零SDK, 反向探针, 读源码不碰SDK, 审查R9, 审查R13 | 消费 `LayeringRules` / `LayeringAudit` 的 8 条断言：禁止边出现即红；冻结边新增会红、修好不销账也红；叶子包 / 受限包 / SDK 边界；最后一条是反向探针（`universe` 必须至少有一条 `celestial` import） |
| `app/src/test/java/com/spacetraveler/architecture/HostBudgetRules.kt` | 结构预算, 棘轮, 只许下降, 涨跌双向红, 组合根, 巨类, 审查R1, 审查R3, 下一刀 | 组合根 / 巨类的**结构规模预算表**：`tablet/PortholeEditorHost.kt` 与 `porthole/PortholeSpace.kt` 各登记 import 行 / 可变字段 / 函数 / 一级包四个上限，带 `reason`（为什么允许这么大）与 `nextSlice`（下一刀摘哪块）。行数不锁，只进失败信息 |
| `app/src/test/java/com/spacetraveler/architecture/TapLandingRules.kt` | 静态闸, 落点链不许读悬停, 悬停兜底只许点空, 只读文本不编译, BUG-0307 | 落点链的静态闸：`interaction/TapLanding` / `SpatialClickRouter` / `SpatialTapSource` / `HudDeckSurface` 里不许出现悬停类型与悬停状态名 |
| `app/src/test/java/com/spacetraveler/architecture/TapLandingRulesTest.kt` | 隔离闸, 落点不读悬停, 拒绝清单逐条打印, 工作目录是 app | 消费 `TapLandingRules` 的断言：命中即红，并把违规文件逐条列出来 |
| `app/src/test/java/com/spacetraveler/architecture/HostBudgetTest.kt` | 规模棘轮, 涨也红, 跌也红, 债务表不许过期, 读源码不编译, 审查R1, 审查R3 | 消费 `HostBudgetRules` 的断言：超出预算报「搬出去，或显式上调并写理由」，低于预算报「改成实测值」；两个方向都用负向注入实测会红 |
| `app/src/test/java/com/spacetraveler/math/AngularSizeTest.kt` | 角径唯一公式, 弧度与度一致, 比值入口同值, 90度上限, 贴地不被夹错, NaN退化, asin不是atan, 三处委托一致, 审查R12 | 锁住"角径只有一份公式"：`asin(ratio.coerceAtMost(1.0))` 能到 90°、`SunAngularSize` 与 `CelestialDepthCompression` 与 `math.AngularSize` 逐值同源（7 例） |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionIntergalacticVoidTest.kt` | 越界带锚点, 全局光年坐标, 团内虚空不是团外, 回星系让位星图, 读档装回锚点, 重复越界幂等, 同帧全停, 越界顺序, BUG-0437 | 团外深空坐标状态的契约（BUG-0198、BUG-0437）：越界取锚点、逐帧积分、团内虚空不得冒充团外、读档装回后立刻可读。覆盖越界与全停的两种先后顺序。 |
| `app/src/test/java/com/spacetraveler/galaxy/IntergalacticAnchorTest.kt` | 锚点半径等于越界半径, 按半径缩回, 原点按航向补, 零向量原样返回, 非有限分量, 高度比例不丢 | 越界锚点折算的纯函数契约（BUG-0198，8 例）：半径缩放保持方向、母星系在原点时用航向兜底、坏输入原样返回 |
| `app/src/test/java/com/spacetraveler/math/IntergalacticOffsetTest.kt` | 同向累加等价标量, 先前后右是折线, 负里程不推进, 零点加回锚点, 远距离分辨率, 方向不必归一化 | 团外深空位移向量的纯函数契约（BUG-0198，6 例）：转向保留路径、不丢一帧位移、不推进坏输入 |
| `app/src/main/java/com/spacetraveler/starmap/StarMapStarGlareSprite.kt` | star · map · glare · sprite · 星光贴图 · 光晕 | 星光贴图**：亮星的十字星芒 + 光晕（白色，色相由顶点色给）。 |
| `app/src/main/java/com/spacetraveler/universe/SkyNebula.kt` | sky · nebula · 星云 · 程序化天球 · 域扭曲分形噪声 · 密度 | 程序化天球上的**星云**：域扭曲分形噪声 → 密度 → 按发射线色度分层的颜色。 |
| `app/src/main/java/com/spacetraveler/universe/NebulaVolume.kt` | 异星系, 尘埃, 体积消光, 透射率, 天图烘焙 | 沿视线积分异星系的发光气体与尘埃并烘入天图。 |
| `app/src/main/java/com/spacetraveler/universe/SkyNebulaOverlay.kt` | 星云, 512×256 网格, 透射率, 同种子缓存, 远景消光 | 缓存程序化天图的发光和透射率网格，合成盘面并保留母星系加法路径。 |
| `app/src/main/java/com/spacetraveler/universe/SkyNebulaBand.kt` | 银道带朝向, 盘面法向, 核球方向, 赤道系贴图, 薄盘高斯, 内侧集中, 极区下限 | 星云**能长在哪**：按星系自己的盘面法向与核球方向算银纬 / 银经权重（母星系全景是赤道系朝向，银河带斜穿贴图），不再按贴图 `v` 值均匀撒。 |
| `app/src/main/java/com/spacetraveler/universe/SkyStarSpeckle.kt` | 星点 · 银河带采样 · 亚像素 · 不透明核心 · 亮星淡晕 · 幂律亮度 | 程序化天图里的**星点**：位置跟银河带聚（读 `SkyStarPlacement`），星心纹素必须不透明。 |
| `app/src/main/java/com/spacetraveler/warp/RelativisticDoppler.kt` | relativistic · doppler · 光谱位移后的颜色 · 速度档 · warp | 相对论多普勒：速度档 → `β` → 多普勒因子 `D` → **光谱位移后的颜色**。 |
| `app/src/main/java/com/spacetraveler/warp/WarpExteriorLight.kt` | warp · exterior · light · 窗外光线补偿 · 跃迁 · 接到 | 跃迁时的**窗外光线补偿**：把 [RelativisticDoppler.exteriorLightGain] 接到… |
| `app/src/test/java/com/spacetraveler/starmap/StarMapSpriteTest.kt` | star · map · sprite · test · 两个贴图 · starmap | 星光贴图与絮状雾片（沉浸星图需求 3b 的两个贴图）。 |
| `app/src/test/java/com/spacetraveler/universe/SkyNebulaOverlayTest.kt` | sky · nebula · overlay · test · 只由星系 id 决定 · 口径锁 | [SkyNebulaOverlay] 的口径锁：星云**只由星系 id 决定**、只增不减、且有界。 |
| `app/src/test/java/com/spacetraveler/universe/SkyNebulaTest.kt` | sky · nebula · test · 生成口径 · 窗外星云 · 纯函数 | `SkyNebula`：窗外星云的**生成口径**（纯函数）。 |
| `app/src/test/java/com/spacetraveler/universe/NebulaVolumeTest.kt` | 异星系, 透射率, 经度接缝, 云团覆盖, 暗空 | 验证星云覆盖、背景消光和参考全景的适用范围。 |
| `app/src/test/java/com/spacetraveler/universe/SkyStarSpeckleTest.kt` | sky · star · speckle · test · 纯函数 · universe | `SkyStarSpeckle`：程序化天图里的星点（纯函数）。 |
| `app/src/test/java/com/spacetraveler/warp/RelativisticDopplerTest.kt` | relativistic · doppler · test · 纯函数锁 · warp | 相对论多普勒（2026-12-06 需求 3a 重做）的纯函数锁。 |
| `app/src/test/java/com/spacetraveler/warp/WarpExteriorLightTest.kt` | warp · exterior · light · test · 接入口径 · 窗外光线补偿 | `WarpExteriorLight`：窗外光线补偿的**接入口径**（纯函数）。 |
| `app/src/main/java/com/spacetraveler/universe/SkyStarPlacement.kt` | 生产锁, 缓存锁, 星点位置 · 银河带 · 逆 CDF · 权重表 · 格面积 · 按星系缓存 | 程序化天图里**星点该落在哪片天**的权重表：读星系模型的视线积分亮度，而不是球面均匀撒。 |
| `app/src/main/java/com/spacetraveler/universe/SkyDetailCache.kt` | 观察点桶, 无损缓存, 整数合成, 插值, 配方键 | 按订单和生成参数命中或生成天图中间层，再按原算法放大。 |
| `app/src/test/java/com/spacetraveler/universe/SkyLookPreviewTest.kt` | 预览 · 星云 · 星点 · PPM · 非回归锁 | 临时预览工具（不作为回归锁）：把星云 / 星点按天图口径渲成 PPM，供人眼与统计比对。 |
| `app/src/test/java/com/spacetraveler/universe/SkyStarPlacementTest.kt` | 星点聚集 · 带极比 · 均匀退化 · 确定性 · 前缀和 | `SkyStarPlacement` + `SkyStarSpeckle` 的**带内聚集**（纯函数 / 场景用例）。 |
| `app/src/test/java/com/spacetraveler/universe/ProceduralStarPointsTest.kt` | 几何星点, 四边形, 方格, 像素锐度, 程序化档, 星点层, 顶点预算, 强度曲线 | 程序化档**几何星点层**的锁（每星 4 顶点 / 6 索引、顶点落球面、暗星过滤、亮度单调、方向正交）。 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionDebugPlacementTest.kt` | 调试摆位, 坏层级修正, 太阳系拉回银河系, 清团 id, 停靠状态清空, 唯一写者 | 调试摆位写层级时的自洽性锁：`forceLocationForDebug` 收到不可能组合必须修正，且不凭空补出别的层级（BUG-0290，4 例）。 |
| `app/src/test/java/com/spacetraveler/flight/WarpHierarchyTest.kt` | 层级自洽, 现场坏存档, 只撒谎团 id, 自洽返回同一实例, 程序化星系不动, 不凭空补 systemId, 链条与定位页一致 | `WarpHierarchy.coherent` 的纯函数锁：现场那份 `PGC 166084 / 未知星系 / Sol` 必须被拉回银河系，自洽输入原样返回（BUG-0290，6 例）。 |
| `app/src/test/java/com/spacetraveler/universe/HomeNebulaOverlayAssetTest.kt` | 母星系叠加层, 按算法重烘对账, 盘面内亮度占比, 改了参数忘了重烘必红, 无 javax.imageio | 母星系档星云叠加层资产 `stars/nebula_home_equirect_1024.png` 的对账锁：按当前算法重烘后与仓库像素一致（`HOME_NEBULA_BAKE=1` 时才写盘）。 |
| `app/src/test/java/com/spacetraveler/universe/SkyNebulaBandTest.kt` | 银纬权重, 薄盘高斯, 极区下限, 内侧集中, 赤道系贴图朝向, 带外不该亮, 两档坐标系 | 星云"长在哪"的权重锁：银道带内权重高、极区只剩下限、母星系档按赤道系盘面而非贴图 `v` 中线（与 `inspect_band_orientation.py` 同源）。 |
| `app/src/test/java/com/spacetraveler/universe/SkyNebulaColorTest.kt` | 电离氢区占多数, 反射星云绿高, 核心才掺 OIII, Hα 主导, 红蓝不可当判据 | 星云**色度**的回归锁：颜色由谱线（`NebulaSpectrum`）决定，Hα 粉与 12000 K 蓝白必须可分辨，青绿只许出现在致密核心。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaControlBar.kt` | 控制条, 播放暂停, 进度条, 音量, 投影切换, 进沉浸, 隐藏, 关闭, 三秒自动收起 | 显示屏下方的**播放控制条**：播放 / 进度 / 音量 / 投影 / 沉浸 / 隐藏 / 关闭；显隐由共用的 `MediaBarState` 决定（播放中 3 s 无人理自动收起） |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaImmersivePage.kt` | 沉浸页, Stage 内容, 球面装配, 播放器 sink, 浮动控制条, 捏合点击, 窗口最小化, 头姿换算, 射线换算, 眼位换算Δ, 容器绑定换算器 | 沉浸 Stage 的内容页：把与窗口共用的播放器贴到球 / 半球内壁；进沉浸**最小化播放窗口**、退出按 tag 还原，并用扳机 / 捏合唤出浮动控制条。头姿 / 手柄射线 / 眼球射线都在这里按 `StageToContentFrame` 换进内容空间。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaImmersiveRig.kt` | 全景球, 半球, 整球, 球心 12m, 剔正面, 非全景投影守卫 | 沉浸 Stage 里的**全景球 / 半球**：180° 用半球、360° 用整球；收到平面投影时保持现状而不建空网格。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaPlaybackSession.kt` | 一个播放器, 两个 sink, 换源重绑, 进程级持有 | 一次多媒体会话的**进程级持有者**：让系统显示屏与沉浸 Stage 共用同一个 `CypressMediaPlayer`。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaPlayerRig.kt` | 播放器唯一持有者, 换源, 主线程回调, 定位回读, 暂停恢复, prepare, 释放, 错误态 | 管理播放器生命周期，校验回调归属并向会话回灌播放位置。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaVideoOutput.kt` | 视频输出, 共享表面, 沉浸切换, 解码器, 首帧 | 让窗口和沉浸球面共享同一片源的视频输出，管理绑定和释放。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaPlayerSink.kt` | sink, 换源重绑, detach, attach | 播放器换源时**跟着重建渲染载体**的接收者契约。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaScreenPage.kt` | 系统显示屏, 窗口内容, 平面预览, 控制条自动收起, 唤回小块, 沉浸让位 | 系统显示屏的内容：上半是平面视频面，下方一条可收起的控制条 + 角落唤回小块；进沉浸时主动最小化窗口且**不暂停播放** |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaScreenRig.kt` | 平面视频面, createVideoPanel, 换网格, 宽高比 | 系统显示屏窗口里的**平面视频面**：一块 `createVideoPanel` 网格，按帧宽高比换网格。 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaStageTransition.kt` | Stage 切换, 单写者, 重试, 回退舱内, 沉浸真值 | 沉浸播放的 **Stage 切换执行者**（进程级、单写者、串行，失败回退舱内 Stage）。 |
| `app/src/main/java/com/spacetraveler/media/MediaDebugPort.kt` | 调试端口, 动作队列, 下发, 回执 | 多媒体播放控制的调试端口：把调试指令转成播放动作，投给正在跑的播放页。 |
| `app/src/main/java/com/spacetraveler/media/MediaPanelSpec.kt` | 面板尺寸, 圆角, 球半径 12, 沉浸 Stage id | 多媒体显示屏与全景球的**几何与容器常量**。 |
| `app/src/main/java/com/spacetraveler/media/MediaProjection.kt` | 投影形态, 六种画法, 半经度, 打包方式, 窗口预览映射, 面板宽高比 | 多媒体的**投影形态**：同一段视频的六种画法及其眼别 / UV / 面板推导。 |
| `app/src/main/java/com/spacetraveler/media/MediaSessionState.kt` | 播放阶段, 续播位置, 快照, 错误文案, 读数 | 播放阶段机：阶段 / 进度 / 音量 / 帧尺寸 / 错误，以及调试读数一行。 |
| `app/src/main/java/com/spacetraveler/media/MediaSource.kt` | 样例片源, assets 路径, 直链, 源清单 | 可直接播放的**内置样例片源**（APK assets 里的相对路径）与选择规则。 |
| `app/src/main/java/com/spacetraveler/media/PanoMesh.kt` | 全景网格, 部分球内壁, 等距柱状 UV, 半经度, 绕序, 纯几何 | 全景网格的**纯几何**：部分球内壁 + 等距柱状 UV，JVM 可测。 |
| `app/src/test/java/com/spacetraveler/media/MediaProjectionTest.kt` | 投影锁, 命名口径, 循环顺序, 打包方式, 窗口预览, 宽高比 | 投影形态的锁：命名口径、循环顺序、打包方式、窗口预览映射与面板宽高比。 |
| `app/src/test/java/com/spacetraveler/media/MediaSessionStateTest.kt` | 状态机锁, 隐藏保留, 关闭清空, 播完再播, 拖动进度 | 播放会话状态机的锁：隐藏保留 / 关闭清空、播完再播、拖动进度。 |
| `app/src/test/java/com/spacetraveler/media/PanoMeshTest.kt` | 网格几何锁, 朝向, UV, 绕序, 规模 | 全景网格的几何锁：朝向、UV、绕序与规模。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/SmbDiscovery.kt` | SMB · 设备发现 · Windows · 局域网 · 共享 | 汇集局域网计算机和服务发现返回的共享设备。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/ShareNdr.kt` | SMB, 共享目录, NDR, 目录备注, 分页 | 编解码共享目录列表的请求与响应，返回目录信息和下一页标记。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/SmbShareEnumerator.kt` | SMB, 共享目录, 网络浏览, 分页, 共享列表 | 读取指定服务器的共享文件夹列表，合并各页结果。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/RemoteFailure.kt` | 远程文件 · WebDAV · SMB · 失败提示 · 共享列表 | 将远程文件访问异常转换为用户可读的错误提示。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserChrome.kt` | 导航条, 地址栏, 后退, 前进, 刷新, 标签行, 流媒体播放, 第一个标签, 快捷卡片 | 浏览器窗口顶部的**导航条 + 标签行**。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserDebugHandle.kt` | 调试后门, media open, media nav, media status, media webplay, media pixels, 脚本导航 | 浏览器窗口的**调试后门**：让脚本能导航、读状态、发起接管。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserEngineHost.kt` | 应用级单例, GeckoRuntime, 启动一次, 软件渲染偏好, 模拟器分支 | `GeckoRuntime` 的**应用级单例**（进程内只有一份）。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserHomeContent.kt` | 首页, 搜索框, 标签栏, 快捷卡片网格, 一行大字 | 浏览器**首页**：一行大字 + 搜索框 + 标签栏 + 快捷卡片网格。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserHostPage.kt` | 内容根, 系统显示屏窗口, 浏览器与播放器共用, 返回浏览 | 系统显示屏窗口的**内容根**：浏览器与播放器共用同一个窗口。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt` | 流媒体播放, 本机视频, 网络磁盘, SMB, WebDAV, 添加磁盘, 视频列表 | 「流媒体播放」内置页：本机视频 + 网络磁盘（SMB / WebDAV）。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserInputBridge.kt` | 手指事件, MotionEvent, 触摸转发, 滚动, 焦点 | 把窗口里的**手指事件**转成网页引擎认的 `MotionEvent`。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserPageLayer.kt` | 页面层, 3D 面, 透明输入层, 指针, 窗口里贴一张 | 浏览器窗口的**页面层**：一张 GeckoView 画出来的 3D 面 + 接手指的透明输入层。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserQuadRig.kt` | 一块面, SurfaceRenderTexture, 矩形网格, 无光照材质, 窗口里的页面 | 网页在窗口里的**那一块面**：一张贴着 `SurfaceRenderTexture` 的矩形网格。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserVideoBridge.kt` | 内置扩展, 视频探测, 装配处, sendNativeMessage, 接管按钮, 消息派发 | 内置视频探测扩展的**装配处**：装扩展、接原生消息、把消息派给当前引擎。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserWindowOwner.kt` | 进程级所有者, 会话状态, 活过 Stage 重建, 60 秒回收, 唯一写者 | 浏览器窗口的**进程级所有者**：会话状态 + 网页引擎，活过窗口的重建。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/GeckoBrowserEngine.kt` | 网页引擎, GeckoSession, SurfaceRenderTexture, surfaceChanged, loadIfNeeded, 同地址同代跳过, detachSurface | 网页引擎的**唯一持有者**：一个 `GeckoSession` + 一张渲染目标。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/GeckoProfilePrefs.kt` | 启动期偏好, user.js, profiles.ini, 软件 WebRender, 关 WebGL, 模拟器崩溃规避 | Gecko **启动期偏好**：必须在 `GeckoRuntime.create` 之前落进 profile 的 `u… |
| `app/src/main/java/com/spacetraveler/browser/adapter/LocalVideoLibrary.kt` | 本机视频, MediaStore, 列表项, 时长, 缩略图 | 本机视频库里的一项。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/MediaPermission.kt` | 读媒体权限, 运行时权限, Android 13, 免权限不成立 | 读本机视频所需的运行时权限（`MediaStore.Video` 在 Android 13+ 不是"免权限"）。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/RemoteDriveStore.kt` | 网络磁盘配置, SharedPreferences, JSON, 密码, 增删磁盘 | 网络磁盘的**本机配置存储**（`SharedPreferences` + JSON）。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/RemoteMediaClient.kt` | 只读接口, 列目录, 读字节, 偏移, 网络磁盘 | 网络磁盘的**只读访问**接口（列目录 + 按偏移读字节）。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/RemoteMediaProxy.kt` | 本机代理, 127.0.0.1, Range, 网络磁盘播放, 端口 | 本机 HTTP 代理**：把"网络磁盘上的一个文件"变成一个播放器能直接用的 `http://127.0.0.1` 地… |
| `app/src/main/java/com/spacetraveler/browser/adapter/SmbClient.kt` | SMB2, smbj, Windows 共享, NAS, 域账号 | SMB2/3 客户端（`smbj`，Apache-2.0）：Windows 共享与 NAS 的默认共享形态。 |
| `app/src/main/java/com/spacetraveler/browser/adapter/WebDavClient.kt` | WebDAV, PROPFIND, Range, 目录列举, 基本认证 | WebDAV 客户端：目录列举用 `PROPFIND`，字节读取用带 `Range` 的 `GET`。 |
| `app/src/main/java/com/spacetraveler/browser/BrowserAddress.kt` | 地址栏解析, 网址, 搜索, 主机名, 内置页, 空白 | 地址栏输入解析后的**落点**：要么打开一个网址，要么去搜索。 |
| `app/src/main/java/com/spacetraveler/browser/BrowserHistory.kt` | 前进后退栈, 不可变, 地址序列, 退栈 | 浏览器前进 / 后退栈（不可变值对象）。 |
| `app/src/main/java/com/spacetraveler/browser/BrowserHomeTiles.kt` | 首页标签, 快捷卡片, 去向, 流媒体播放固定第一位 | 首页一个标签 / 快捷卡片的**去向**。 |
| `app/src/main/java/com/spacetraveler/browser/BrowserSessionState.kt` | 当前显示哪一页, 网页, 首页, 流媒体, 沉浸播放, 返回浏览 | 浏览器窗口当前显示的是**哪一页**。 |
| `app/src/main/java/com/spacetraveler/browser/BrowserVideoReport.kt` | 探测结果, currentSrc, 宽高, 时长, 丢弃规则, 可 JVM 断言 | 内置扩展上报的**一帧探测结果**（纯数据，可 JVM 断言）。 |
| `app/src/main/java/com/spacetraveler/browser/RemoteDrive.kt` | 网络磁盘, 协议类型, SMB, WebDAV, 展示名 | 网络磁盘的**协议类型**。 |
| `app/src/main/java/com/spacetraveler/browser/WebVideoOffer.kt` | 能否接管, 拒绝原因, 默认投影, 3D, 180, 全景, 地址判定 | 网页里检测到的一段视频**能不能被我们接管**，以及不能时的原因。 |
| `app/src/test/java/com/spacetraveler/browser/RemoteFailureTest.kt` | 远程文件 · WebDAV · SMB · 嵌套异常 | 验证 WebDAV 错误和嵌套 SMB 异常对应的提示。 |
| `app/src/test/java/com/spacetraveler/browser/DriveImportTest.kt` | 共享地址, SMB, WebDAV | 校验网络存储地址导入和规范化 |
| `app/src/test/java/com/spacetraveler/browser/BrowserAddressTest.kt` | 地址解析锁, 网址, 主机名, 搜索, 内置页, 空白 | 地址栏解析的锁：网址 / 主机名 / 搜索 / 内置页 / 空白。 |
| `app/src/test/java/com/spacetraveler/browser/BrowserHomeTilesTest.kt` | 固定第一位, 流媒体播放, 删不掉, 换不掉 | 首页标签行的锁：**「流媒体播放」永远在第 1 位，删不掉也换不掉**。 |
| `app/src/test/java/com/spacetraveler/browser/BrowserPlaybackReturnTest.kt` | 返回浏览, 回到点视频的那一页, 不丢状态 | 「返回浏览」必须回到**点视频的那一页**。 |
| `app/src/test/java/com/spacetraveler/browser/BrowserVideoReportTest.kt` | 消息解析, 什么时候丢掉, 探测上报 | 扩展上报的锁：**消息怎么解析、什么时候该丢掉**。 |
| `app/src/test/java/com/spacetraveler/browser/WebVideoOfferTest.kt` | 什么地址能接管, 什么不能, 默认投影 | 网页视频接管的锁：**什么地址能接管、什么不能、默认选哪个投影**。 |
| `app/src/test/java/com/spacetraveler/debug/perf/SectionMeterTest.kt` | 分母是总帧数, 出现时均值, 窗口 p95, 样本过期, 清空 | 逐组件统计的三个口径锁：均摊/帧的分母必须是总帧数、出现时均值的分母只数它真跑过的帧、p95 只取最近 300 帧 |
| `app/src/test/java/com/spacetraveler/debug/perf/PerformanceMonitorTest.kt` | 帧间隔配对, 慢帧过期, 缺失值, 下载上限, 只读鉴权 | 验证帧率统计、计数器缺失、日志清理边界及只读服务的鉴权与连接关闭 |
| `app/src/test/java/com/spacetraveler/debug/perf/PerfModuleTest.kt` | 模块键唯一, 切片单归属, 不可关的原因, 开关幂等, 显隐成对 | 模块表的结构锁：键不重复、一条切片只归一个模块、不可关的必须写原因、开关成对且幂等 |
| `app/src/test/java/com/spacetraveler/debug/perf/PerfReportTest.kt` | 模块相加, 降序, 未归属单列, 占比, 已关标注, 条数上限, 帧序表 | 报告排版的纯函数锁：同一模块的切片相加成一行、未归属切片不许被吞、关掉的模块要标出来、帧序表没跑过的阶段给 `—` |
| `app/src/test/java/com/spacetraveler/debug/perf/FrameBudgetTailTest.kt` | 低帧率, 慢帧, 帧间隔 | 验证最慢帧间隔先求平均再取倒数 |
| `app/src/test/java/com/spacetraveler/debug/perf/ProcessChildrenReportTest.kt` | 兄弟进程, 本进程合计, Gecko 子进程, :media, PERF-CHILD 前缀, 没有子进程也要说清 | `perf children` 的格式化锁：子进程逐条列出并计入合计（否则"浏览器卡"会被读成"我们不忙"）、没有子进程时明说 0 而不是省略行 |
| `app/src/test/java/com/spacetraveler/frame/FramePressureRecoveryTest.kt` | 尖峰回落, 无效间隔不清零, 持平不清零, 原始档与迟滞档, 静置不卡高压 | 压力档的**恢复**回归锁：掉帧之后必须降得回来 —— 长帧顶到 CRITICAL 后静置 0.4 s 要回到 NORMAL、应用暂停/首帧那种无效间隔既不算样本也不能把降档计时清零、持平帧不许重置倒计时（2026-12-07 实测踩到"原始=NORMAL 却永远 TIGHT"） |
| `app/src/main/java/com/spacetraveler/avatar/gesture/SwordFingerSwipe.kt` | 剑指滑动, 掌心轨迹, 0.9秒窗口, 128点环形缓冲, 0.12米, tan35, 冷却0.25秒, 宽限0.12秒, 时间由调用方传入, 起点是最早一点, 抑制点击, 一次滑动一次事件 | **剑指竖直滑动判定器**（纯 Kotlin、无 SDK、时间轴可注入）：维护最近 0.9 s 掌心轨迹，按窗口位移判下滑（召唤）/ 上滑（收起），产出 `SwipeDown/SwipeUp` 事件与"本次手势禁止点击"的互斥信号 |
| `app/src/main/java/com/spacetraveler/browser/BrowserPalette.kt` | 纸感底色, F6F4EE, 墨色 1F2124, 强调色 2D67F5, 次要文字, 分隔线, WCAG 对比度 | 浏览器界面的**配色权威**（纯数值、零 Compose 依赖）：暖白纸底 + 墨色文字 + 强调色，改色值先过 `BrowserPaletteTest` 的对比度判据 |
| `app/src/main/java/com/spacetraveler/browser/adapter/BrowserTheme.kt` | 设计语言, 工具栏64dp, 标签行52dp, 圆角10, 字号, 亮度分层 | 浏览器窗口的 **Compose 设计语言**：把调色板转成 `Color`，并把工具栏 / 标签行高度、留白、圆角、字号集中到一处 |
| `app/src/main/java/com/spacetraveler/design/ContrastMath.kt` | WCAG, 相对亮度, 对比度, sRGB 线性化, 通道提取, 纯数学 | WCAG 2.1 对比度的**纯数学工具**（零 Android）：sRGB 线性化、相对亮度、两色对比度，供浏览器调色板的测试与设计取值 |
| `app/src/main/java/com/spacetraveler/egress/EgressPromptAffordance.kt` | 出舱弹窗, 悬停, 按下, 0.12秒保持, 视觉状态, 不延迟动作, 不重算命中 | 出舱 / 返舱弹窗按钮的**悬停 / 按下反馈状态**（纯逻辑、时间可注入）：按住高亮 0.12 s，命中判据仍只认 `EgressPrompt.buttonAt` |
| `app/src/main/java/com/spacetraveler/hud/HudLaunchDefaults.kt` | 启动默认, 一次性请求, HUD显示, 自动跟随, 跨组合树, 消费即清 | 「启动游戏」留下的**一次性默认值请求**：舱内首帧消费一次，把 HUD 强制设为显示 + 朝向自动跟随，覆盖上一次持久化的手动设置 |
| `app/src/main/java/com/spacetraveler/media/MediaOriginBookkeeper.kt` | 来源Stage, 从地表进就回地表, 从舱内进就回舱内, 缺省舱内, 兜底, 日志 | 沉浸播放**来源 Stage 的账本**（纯 Kotlin）：记"本次进沉浸之前玩家在哪个 Stage"，退出 / 失败兜底都按它恢复，堵住"地表播 180° 后退化回房间" |
| `app/src/main/java/com/spacetraveler/media/MediaPanelFit.kt` | 等比收进可用区, 面板宽高, 视频区, 不溢出, 遮挡根因, 退化返回零 | 视频面板的**适配数学**：在可用宽高内按画面比例做 contain 拟合，返 `PanelFit(width, height)`；这是 R5「平面视频被一层盖住」的直接修复点 |
| `app/src/main/java/com/spacetraveler/tablet/CabinSwordGesture.kt` | 舱内剑指, 单调时钟累加, 稳定手势去抖, 边沿日志, 抑制点击, 单一语义 | 舱内**剑指滑动的采样状态**：给判定器提供单调递增时钟与稳定手势，剑指期间抑制点击 / 抓取，只在进入 / 退出剑指时打一行日志 |
| `app/src/test/java/com/spacetraveler/avatar/gesture/SwordFingerSwipeTest.kt` | 0.12米0.3秒触发, 0.10米不触发, 横向挥手不触发, 冷却期不重复, 剑指丢失0.1秒仍触发, 轨迹清空, 停1.2秒再滑只触发一次, 时间注入重放 | 剑指滑动的**无头验收锁**：验收要求的六条边界 + "摆好剑指停 1.2 s 再滑 16 cm 恰好触发一次"，全部按合成掌心轨迹逐帧重放 |
| `app/src/test/java/com/spacetraveler/avatar/HandPalmPositionTest.kt` | 掌心, 五掌骨平均, 少于三根退化, 腕不算, 分类器同源 | 掌心位置的纯函数锁（BUG-0305：分类器与四个抓握适配器必须是同一个掌心口径）。 |
| `app/src/test/java/com/spacetraveler/browser/BrowserPaletteTest.kt` | WCAG AA, WCAG AAA, 正文字号对比度, 次要文字4.5, 强调色压白字, 纸底不是暗蓝 | 浏览器配色的**可读性锁**：正文 ≥ 7:1、次要 / 提示 ≥ 4.5:1、白字压强调色 ≥ 4.5:1，且纸底必须与旧暗蓝明显不同 |
| `app/src/test/java/com/spacetraveler/egress/EgressPromptAffordanceTest.kt` | 悬停切换, 按下保持0.12秒, 熄灭, 点击不延迟动作, 空白清零, 状态相等不去重 | 弹窗按钮反馈的锁：悬停跟手、按下保持 0.12 s 后熄灭、动作不被延迟、状态相等时贴图不重画 |
| `app/src/test/java/com/spacetraveler/media/MediaOriginBookkeeperTest.kt` | 地表来源, 舱内来源, 缺省舱内, 记一次, 恢复目标, 日志一行 | 来源账本的锁：从地表进就回地表、从舱内进就回舱内、没记账时兜底舱内，且日志能读出记了什么 |
| `app/src/test/java/com/spacetraveler/media/MediaPanelFitTest.kt` | 浏览器嵌入598dp, 面板不超出, 比例保持, 任意区域, 退化输入, 遮挡回归 | 面板适配的**遮挡回归锁**：浏览器嵌入后 1280×598 的可用区里，面板高必须 ≤ 598 且比例不变；任意区域与退化输入都不得返回超界尺寸 |
| `app/src/test/java/com/spacetraveler/media/MediaPanelSpecTest.kt` | 视频底色, 舞台黑, 文字对比度, 不是纸色 | 播放舞台底色的锁：视频区必须是近黑（`#141414`），文字压在其上满足可读性，避免"亮底把画面衬成被盖住" |
| `app/src/main/java/com/spacetraveler/window/probe/WindowLayerDepthProbe.kt` | 共面, 深度争用, 栅格, 十毫米前偏, 层数只有一, z0 关掉画面, 运行时 A/B, media probe | 窗口内 **3D 内容面与窗口自身表面共面**的探针：登记每个面（名字 / 种类 / 物理尺寸 / 贴图尺寸 / 当前偏置），报告层数与偏置，`media probe z<mm>` 现场调偏置做 A/B（BUG-0298 的定位与验收工具） |
| `app/src/test/java/com/spacetraveler/window/probe/WindowLayerDepthProbeTest.kt` | 默认十毫米, 偏置上下夹紧, 登记与注销回调, 重复登记不再加回调, 零尺寸告警, 命令参数解析 | 偏置探针的回归锁：默认值、上限夹紧、登记 / 注销成对、重复登记只留一个回调、零尺寸检测、`z<mm>` 与非法参数 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaBarEntity.kt` | 条面四边形, 贴图槽, 摆位应用, 显隐, 悬停提亮 | 播放控制条**在场景里的那块面**：一块实心四边形 + 一张贴图槽，按 `MediaBarPose` 摆位、按状态改显隐与底色 |
| `app/src/main/java/com/spacetraveler/media/adapter/MediaImmersiveBarRig.kt` | 点击召唤, 空处收起, 射线命中, 悬停, 按下, 自动收起, 朝向跟头 | 沉浸播放的**控制条装配者**：建面 / 贴图、每帧跟头摆位、射线命中与点击语义（条内执行 / 空处收起 / 收起态点任意处召唤），并把"该不该显示"交给 `MediaBarState` |
| `app/src/main/java/com/spacetraveler/media/MediaBarRasterizer.kt` | 控制条贴图, 按钮格, 图标, 三态着色, 进度条高亮 | 控制条的**贴图内容**（纯数据）：按 `MediaBarSpec` 的同一组矩形画按钮与进度，三态换色，产出可交给场景实体的一整张位图 |
| `app/src/main/java/com/spacetraveler/media/MediaBarSpec.kt` | 1.4 米, 下垂 0.35 米, 0.92 乘 0.16, 抓取容差, 按钮落点, 投影几何, 命中判定 | 控制条的**规格与纯几何**：距离 / 下垂 / 尺寸 / 张角、按钮归一化矩形、由头姿算出的位姿、射线 → 动作（含进度比例），JVM 可测 |
| `app/src/main/java/com/spacetraveler/media/MediaBarState.kt` | 显隐状态机, 首次提示 2.5 秒, 播放中 4 秒收起, 窗口 3 秒收起, 悬停保活 | 控制条的**显隐状态机**（纯逻辑）：进沉浸先亮一次、播放中静止超时收起、暂停时不收、悬停 / 拖动保活，窗口与沉浸共用同一套转移 |
| `app/src/test/java/com/spacetraveler/media/MediaBarStateTest.kt` | 首次亮一次, 静止超时, 暂停不收起, 悬停保活, 召唤重置, 窗口时限 | 显隐状态机的锁：首次提示只亮一次、播放中静止到点收起、暂停 / 悬停 / 拖动不收、召唤重置倒计时、窗口形态用 3 s 而沉浸用 4 s |
| `app/src/main/java/com/spacetraveler/interaction/adapter/SpatialInputHub.kt` | 空间输入句柄, 注册可点面, 悬停分发, 优先级路由, 面 id 重复, 调试探针 | 一个 Stage 的空间输入句柄**：注册面 + 悬停分发 + 点击路由。 |
| `app/src/main/java/com/spacetraveler/interaction/adapter/SpatialTapSource.kt` | 平台手势, 眼手协同, 直接捏合, 指尖戳, 手柄射线, 落点流, 一个检测器一块 | 把**平台的空间点击**接成一条 `SpatialClick` 流（Compose `Modifier` 扩展）。 |
| `app/src/main/java/com/spacetraveler/interaction/adapter/StageToContentFrame.kt` | Stage, 房间, 换算锚点, convertPositionFrom, 25.6cm, space frame | 单位探针测内容偏置，舱内以房间根换算头显、手和射线。 |
| `app/src/main/java/com/spacetraveler/interaction/InteractiveSurfaceCatalog.kt` | 迁移账本, 已迁移, 欠账, 平台托管, 欠账上限, 面 id 唯一 | 一块可点面在**迁移账本**里的状态。 |
| `app/src/main/java/com/spacetraveler/interaction/SpatialClick.kt` | 空间点击, 输入种类, 来源通道, 世界落点, 平台镜像, 面契约 | 一次空间点击的**输入种类**（纯 Kotlin 镜像，不带任何 SDK 类型）。 |
| `app/src/main/java/com/spacetraveler/interaction/SpatialClickRouter.kt` | 优先级路由, 先注册先认领, 不穿透, 命中计数, 一行读数 | 一次点击被路由之后的结果。 |
| `app/src/main/java/com/spacetraveler/interaction/SurfaceProjection.kt` | 面内归一化, 厚度带, 容差, 射线求交, 顶部为 v 零, 命中与高亮同源 | 面内归一化落点。 |
| `app/src/main/java/com/spacetraveler/platform/InteractableSurface.kt` | 可命中体积, 碰撞盒, 可交互组件, 局部半尺寸, 可见性联动, 隐藏不抢点 | 给一块自绘 UI 面挂上**平台能命中的体积**（碰撞体 + 可交互组件）。 |
| `app/src/test/java/com/spacetraveler/architecture/SpatialInputRules.kt` | 准入闸, 已迁移必须挂载, 欠账必须可搜, 手搓组件禁止, 平台面板不重复接 | 标准空间输入的准入闸**（2026-12-07 建立）。 |
| `app/src/test/java/com/spacetraveler/architecture/SpatialInputRulesTest.kt` | 准入闸执行体, 两个方向都红, 目录粒度, 单文件粒度 | 标准空间输入准入闸的**执行体**（规则见 [SpatialInputRules]）。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandSpatialProbeParseTest.kt` | 探针解析, 三个分量齐全, 缺分量拒绝, 未知动作拒绝, 裸发读数 | `spatial` 空间交互探针的解析锁。 |
| `app/src/test/java/com/spacetraveler/interaction/SpatialClickRouterTest.kt` | 单一认领, 优先级顺序, 没处理让位, 注销后不认领, 空表读数 | 空间点击路由的**单一认领**语义（规则见 `docs/design/interaction-standard.md`… |
| `app/src/test/java/com/spacetraveler/interaction/SpatialInputHubTest.kt` | 注册与注销, 悬停只喂落点面, 同 id 拒绝, 探针走产品路由, 真空不假装成功 | `SpatialInputHub` 的行为锁：注册 / 悬停分发 / 点击路由。 |
| `app/src/test/java/com/spacetraveler/interaction/SurfaceProjectionTest.kt` | 面内点, 面外点, 厚度容差, 侧看归一化, 射线平行, 交点在身后 | `projectOnSurface` / `rayPointOnPlane` 的边界（依据见 * `docs/desi… |
| `app/src/test/java/com/spacetraveler/media/MediaBarPointHitTest.kt` | 控制条落点, 按钮分段, 缝不算, 条外不算, 进度比例 | 沉浸控制条的**落点命中**（平台点击 / 调试注入走的那一条）。 |
| `app/src/main/java/com/spacetraveler/cockpit/GrabAim.kt` | grab · aim · 手与可抓握部位的几何重叠 · 抓握命中判据 · 球体近似 · cockpit | 抓握命中判据：**手与可抓握部位的几何重叠**（球体近似）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabCatalog.kt` | grab · catalog · 一个抓握部位 · 一件可抓握物体 · interaction | 一件可抓握物体上的**一个抓握部位**。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabHold.kt` | 抓握状态机, 自锁定, 蓄力, 剩余秒数, 握拳位置 | 根据持续命中时间区分蓄力和已抓住，用同一份进度计算手旁解锁倒计时。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabMode.kt` | grab · mode · 两种语义 · 抓握 · interaction | 抓握的**两种语义**（用户 2026-12-07 补充需求）。 |
| `app/src/main/java/com/spacetraveler/tablet/TabletGrab.kt` | tablet · grab · 即时抓握 · 平板 · 握拳 · 重叠 · 跟手 · 摆位 | 平板本体的**即时抓握**：手球与板面长方体的重叠判据 + 跟手平移（不写朝向）。 |
| `app/src/test/java/com/spacetraveler/tablet/TabletGrabTest.kt` | tablet · grab · 单测 · 握拳 · 重叠 · 跟手 · 松手落位 | 平板即时抓握的纯函数锁（10 例：当帧抓住 / 松手停位 / 板面外侧一个手半径）。 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudDeckSurface.kt` | hud · deck · surface · 平台可点面 · 四屏 | 四屏 HUD 的**平台可点面**（`surfaceId = "hud.deck.panel"`）。 |
| `app/src/main/java/com/spacetraveler/interaction/FurnitureGrabPort.kt` | furniture · grab · port · 整件搬动的家具 · 一件 · 适配口 · acceptsYaw · 偏航 · 只改位置 | 一件**整件搬动的家具**的适配口（用户 2026-12-07 R5.6：3 s 自锁定抓握，整件跟手；`acceptsYaw=false` 的件只改位置、姿态恒平放）。 |
| `app/src/main/java/com/spacetraveler/interaction/GripKeySemantics.kt` | grip · key · semantics · 抓握规范 · 统一口径 · interaction | 抓握键的唯一判据（用户 2026-12-07 抓握规范，R5.2 的统一口径）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabProbe.kt` | grab · probe · 未命中心跳 · 一秒限频 · 懒构造 · 抓握取证 | 抓握**未命中心跳**探针（BUG-0305：命中日志为 0 时也要能读出"手在哪、离部位多远"）。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabProbeTest.kt` | grab · probe · test · 限频 · 未命中 · 不分配 | 抓握探针的回归锁（1 s 限频、未命中必打、热路径不分配）。 |
| `app/src/main/java/com/spacetraveler/portal/adapter/PortalFrameGrab.kt` | portal · frame · grab · 门框 · 传送门 · 整件搬动 | 传送门**门框**的整件搬动（用户 2026-12-07 R5.6：3 s 自锁定，整门平移 + 旋转）。 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/StarMapTableGrab.kt` | star · map · table · grab · 下方白桌 · 三维星图 | 三维星图**下方白桌**的整件搬动（用户 2026-12-07 R5.6：3 s 自锁定，整桌平移 / 旋转）。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinFistKeys.kt` | 舱内握拳, 掐捏冲突, 控制手, 丢手 | 处理左右手状态、控制权交接和短时续握，唱片松手取原手。 |
| `app/src/test/java/com/spacetraveler/tablet/InstallRetryGateTest.kt` | install · retry · gate · test · 冷却 · 复位 · 时钟注入 | 装配重试闸的纯函数锁（`BUG-0312`）：首次放行、失败后 3 s 内拒绝、到点放行、房间更新立即放行、`describe()` 冷却读数；时钟用可注入的假表，不依赖真实等待。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinFurnitureGrab.kt` | cabin · furniture · grab · 自锁定抓握 · 星图白桌 · 传送门框 | 整件搬动的家具的 3 s 自锁定抓握（用户 2026-12-07 R5.6：星图白桌 / 传送门框）。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinHudTap.kt` | cabin · hud · tap · 平台点击句柄 · 舱内四屏 · tablet | 舱内四屏 HUD 的**平台点击句柄**（BUG-0303，2026-12-08）。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinPortholeGrab.kt` | 舷窗, 注视双捏, 预备手势, 同手同窗, 1 秒 | 玻璃二次掐捏沿墙平移，外框长捏取下，近场握拳照旧。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinTelescopeGrab.kt` | cabin · telescope · grab · 支架 · 天文望远镜 · 自锁定抓握 | 天文望远镜支架的自锁定抓握（用户 2026-12-07 R5.3：自锁 3 s，拖动预览，松手重解球冠窗 + 挖孔 + 窗内宇宙）。 |
| `app/src/main/java/com/spacetraveler/telescope/adapter/TelescopeRelocation.kt` | telescope · relocation · 重解 · 换到哪面墙 | 松手后的一次**重解**：换到哪面墙、锚点在哪、以及重解出来的整套安装。 |
| `app/src/main/java/com/spacetraveler/telescope/TelescopeStandPort.kt` | telescope · stand · port · 自锁定抓握 · 望远镜支架 · 搬动 | 望远镜支架被**自锁定抓握**搬动时，抓握层需要的那一组能力（用户 2026-12-07 R5.3）。 |
| `app/src/main/java/com/spacetraveler/window/render/PortholeGrabGeometry.kt` | 舷窗, 近场握拳, 视线射线, 轮廓, 玻璃, 边框, 最近命中 | 提供近场抓握壳，按视线与窗轮廓交点区分玻璃及边框并选出最近的可抓窗。 |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandFurnitureParseTest.kt` | debug · command · furniture · parse · test | `furniture` 家具整件抓握调试口的解析锁（用户 2026-12-07 R5.6）。 |
| `app/src/test/java/com/spacetraveler/hud/adapter/HudDeckSurfaceTest.kt` | hud · deck · surface · test · 四屏 | 四屏 HUD 平台可点面的命中几何（BUG-0303）。 |
| `app/src/test/java/com/spacetraveler/interaction/GripKeySemanticsTest.kt` | grip · key · semantics · test · 统一口径 · interaction | 抓握键判据的回归锁（R5.2 统一口径）。 |
| `app/src/test/java/com/spacetraveler/tablet/CabinFurnitureGrabTest.kt` | cabin · furniture · grab · test · 自锁定抓握 · 整件搬动家具 | 整件搬动家具的**自锁定抓握**纯函数锁（用户 2026-12-07 R5.6：星图白桌 / 传送门框）。 |
| `app/src/test/java/com/spacetraveler/tablet/CabinPortholeGrabTest.kt` | cabin · porthole · grab · test · 整段行为 · 舷窗抓握 | 舷窗抓握的**整段行为**用例（用户 2026-12-07 R5.4）。 |
| `app/src/test/java/com/spacetraveler/tablet/CabinTelescopeGrabTest.kt` | cabin · telescope · grab · test · 整段行为 · 整段行 | 望远镜支架自锁定抓握的**整段行为**用例（用户 2026-12-07 R5.3）。 |
| `app/src/test/java/com/spacetraveler/telescope/adapter/TelescopeRelocationTest.kt` | telescope · relocation · test · 落墙 · 望远镜松手 | 望远镜松手**落墙**判定的纯函数用例（用户 2026-12-07 R5.3）。 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeGrabGeometryTest.kt` | porthole · grab · geometry · test · 两条抓握语义 · window | 舷窗抓握几何的纯函数用例（用户 2026-12-07 的两条抓握语义）。 |
| `app/src/main/java/com/spacetraveler/tablet/RoomScanSelfHeal.kt` | 无墙态自愈, 自动重扫, 退避, 6s, 12s, 18s, 次数上限, READY 清零, 自扫不清零, 时钟可注入 | 房间相位停在 `NO_WALL` 时的**重扫节拍器**（BUG-0313）：纯状态机，按 6 / 12 / 18 s 退避最多触发 3 次重扫，`READY` 才清零计数（自身触发的 `SCANNING` 不清零，免得一次扫描吃掉整个预算）；不碰 SDK、不碰组合根，JVM 可测 |
| `app/src/test/java/com/spacetraveler/tablet/RoomScanSelfHealTest.kt` | 自愈节拍, 首次只排期, READY 清零, 扫描中不清零, 预算用完, 无权限不扫, 退避封顶 | `RoomScanSelfHeal` 的行为锁：排期不立即触发、`READY` 清零、自身 `SCANNING` 不吃预算、3 次后停手、`NO_PERMISSION` 永不重扫、退避封顶 30 s |
| `app/src/main/java/com/spacetraveler/hud/HudRowEntities.kt` | hud · row · entities · 行实体 · 物品清单 · 纯函数 | hud-4（物品清单）**行实体**的命名与归属（BUG-0307 H8 前半，纯函数，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabShell.kt` | grab · shell · 手球半径 · 成人手掌半宽 · 同一口径 · interaction | 手球半径（米）：成人手掌半宽，与 `cockpit/GrabAim.HAND_RADIUS_M` 同一口径。 |
| `app/src/main/java/com/spacetraveler/interaction/HandOwnership.kt` | hand · ownership · 控制手 · 抓握 · interaction | 抓握**控制手**的仲裁结果。 |
| `app/src/main/java/com/spacetraveler/interaction/InputSourceSwitch.kt` | input · source · switch · 交互源 · interaction | 一个**交互源**：平台可能派发的输入方式，加上我们自建的一条。 |
| `app/src/main/java/com/spacetraveler/interaction/TapLanding.kt` | tap · landing · 可点面板 · 一块 · 点面板 · 几何 | 一块**可点面板**的几何（纯值，米）。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveSceneCache.kt` | immersive · scene · cache · 基场景缓存 · 沉浸星图 · 重投影按节拍 | 沉浸星图**基场景缓存**：重投影按节拍，指向每帧（BUG-0314 R15）。 |
| `app/src/test/java/com/spacetraveler/hud/HudRowAttributionTest.kt` | hud · row · attribution · test · 行实体归属 | hud-4 **行实体归属**的 JVM 锁（BUG-0307 H8 前半）。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabShellTest.kt` | grab · shell · test · 凸体近似 · 抓握 · 交接 | 抓握**凸体近似**的 JVM 锁（交接 §3.3，建议 1–3）。 |
| `app/src/test/java/com/spacetraveler/interaction/HandOwnershipTest.kt` | hand · ownership · test · 抓握控制手仲裁 · 交接 · interaction | 抓握控制手仲裁的 JVM 锁（交接 §3.4「单手只能抓一件」）。 |
| `app/src/test/java/com/spacetraveler/interaction/InputSourceSwitchTest.kt` | input · source · switch · test · interaction | 交互源开关的行为锁（`docs/design/interaction-standard.md` §2.4）。 |
| `app/src/test/java/com/spacetraveler/interaction/TapLandingTest.kt` | tap · landing · test · 唯一入口 · 落点解析 · 第二条纯函数锁 | 落点解析的**唯一入口**（BUG-0307 的第二条纯函数锁）。 |
| `app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveSceneCacheTest.kt` | immersive · scene · cache · test · 沉浸星图节拍拆分 · 交接 | 沉浸星图节拍拆分的 JVM 锁（BUG-0314 R15 / 交接 §3.5）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabRotation.kt` | 增量 · 量化 · 步进 · 双重覆盖 · 零四元数 · 跟手 | 抓握时的旋转跟随：手腕姿态增量 → 整件姿态，按 1° 步进量化。 |
| `app/src/main/java/com/spacetraveler/navsphere/NavAnchorHandGrab.kt` | 自锁定 · 三秒 · 掌心球 · 不可见 · 跟手 · 跟转 | 锚点模型的手抓握：握拳 3 s 自锁定、跟手腕转，不可见即不可操作。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinHandProbe.kt` | 调试手 · 掌心 · 腕姿态 · 握拳 · 合成输入 | 舱内调试手：合成指定掌心位置 / 腕姿态 / 手势的右手，只替换输入。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabRotationTest.kt` | 转角 · 转轴 · 四舍五入 · 短弧 · 缺失数据 | 抓握旋转数学的纯函数锁：增量、1° 量化、误差与退化。 |
| `app/src/test/java/com/spacetraveler/navsphere/NavAnchorHandGrabTest.kt` | 计时 · 重新计时 · 隐藏 · 重新显示 · 松开锁定 | 锚点模型手抓握的纯函数锁：3 s 门槛、不可见、跟手与跟转。 |
| `app/src/main/java/com/spacetraveler/placement/PlacementRule.kt` | 放置权威表 · 凌空 · 跟手 · 抛物线 · 贴墙 · 包络半尺寸 · 谁放得到哪 | 放置的**唯一真值表**：每件物品的放置方式、允许面、包络半尺寸与来源。 |
| `app/src/test/java/com/spacetraveler/placement/PlacementRuleTest.kt` | R14 · 凌空 · 贴墙 · 贴地 · 并集包络 · 一件一行 | 放置权威表的纯函数锁：R14 四件分工、逐件登记、包络重算与拒解。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/BodyVisual.kt` | 唱片 · 全息 · 视差 · 网格 · 纹理绑定 · 资源释放 · musicbox | 创建、绑定并统一释放收藏球的颜色纹理和位移网格。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/BodySurfaceBaker.kt` | 天体收藏, 全球图, 外观包, 球冠, 4K 降采样, 内置环图, 旧唱片, 高清程序包, 高清文件键 | 按天体类型烘焙色图及高度，读取外观包或内置星环，给旧档补环。分开查找 v1 原图和 v2 程序全球图。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxAssets.kt` | music · box · assets · 资产、尺度与最小网格工厂 · 资产 · musicbox | 天体音乐盒用到的**资产、尺度与最小网格工厂**。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxSystem.kt` | music · box · system · 组合根 · 召唤 · 放上轨 · 公转推进 · 放置缓入 · 显隐 · musicbox | 天体音乐盒的**组合根**：召唤 / 收起唱片机、按松手半径放到最近空轨（0.7 s 缓入）、推进公转与自转相位、播放与乐器切换、整机显隐与调试读数（`music info` / `rings` / `orbits`），并对外暴露「唱片机是否在响」。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxTurntableRig.kt` | music · box · turntable · rig · 中心乐器 · 轨道环 · 共面 · 缩略唱片 · 放大唱片 · 纬度带 · musicbox | 唱片机的 ECS 装配：中心乐器（钢琴 / 琵琶后仰 12°）、12 条**随天体平面法线旋转**的轨道环（只画有唱片的槽）、缩略与放大唱片实体、10 条纬度带、铃铛；另含 `music orbits` 的平台回读与轨道线调试配色。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyRelief.kt` | 高度图 · R8 · 球面位移 · 20 cm · 视差 · 缩略分档 · 经度接缝 · musicbox | 按显示直径选择贴图与网格分辨率，重投影球冠并将高度写入球面顶点。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyBake.kt` | 程序采样 · 反照率 · 高度 · 正交投影 · 封面 · musicbox | 同步采样程序天体的颜色和起伏，从色图投影列表图标和唱片封面。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyDescriptor.kt` | body · descriptor · 自包含档案 · 存形态 · musicbox, 外观分型, 旧图像键 | 天体唱片里那份**自包含档案**的内存形态。分别保存外观种子、原资产键和可选分型。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyDescriptorCodec.kt` | body.json, 天体档案, seed64, 恒星温度, 环带, ringArgb, assetSeed64, 外观分型 | 编解码自包含档案，校验环图、几何和外观字段并兼容旧数值种子。兼容读取缺少分型和独立文件键的旧唱片。 |
| `app/src/main/java/com/spacetraveler/musicbox/CollectedBody.kt` | 天体收藏, 默认地球, 唱片关联, 轨道标识, 备注 | 记录附近收藏或预设天体的身份、名称、外观和关联唱片。 |
| `app/src/main/java/com/spacetraveler/musicbox/JsonValue.kt` | json · value · 手写，不引第三方 · 一个够 · 手写 · 不引第三方 | 一个够用的 JSON 值模型与编解码（**手写，不引第三方**）。 |
| `app/src/main/java/com/spacetraveler/musicbox/MusicBoxFeature.kt` | music · box · feature · 宏开关 · 天体音乐盒 · musicbox | 天体音乐盒的**宏开关**（整个功能唯一的开关）。 |
| `app/src/main/java/com/spacetraveler/musicbox/orbit/CenterFollower.kt` | center · follower · 延迟跟随 · 心模型 · 先加速 · 匀速 | 中心模型的**延迟跟随**：天体与轨道晚 1 秒才动，且先加速、后匀速、再减速。 |
| `app/src/main/java/com/spacetraveler/musicbox/orbit/OrbitKinematics.kt` | orbit · kinematics · 纯函数 · musicbox | 轨道运动与自转的相位推进（纯函数，便于断言"同一时刻位置一致"）。 |
| `app/src/main/java/com/spacetraveler/musicbox/orbit/OrbitQuantizer.kt` | orbit · quantizer · 轨道平面 · 法线 · 半径 · 起始相位 | 一条已解出的**轨道平面**：法线、半径、起始相位、公转方向。 |
| `app/src/main/java/com/spacetraveler/musicbox/orbit/OrbitSlots.kt` | orbit · slots · 放哪一轨 · 求解 · musicbox | 唱片机的轨道几何常量与"放哪一轨"的求解。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/PlaybackArbiter.kt` | playback · arbiter · 同一时间只有一张唱片在发声 · 全局播放仲裁 · 求第 · musicbox | 全局播放仲裁：**同一时间只有一张唱片在发声**（需求第 7、9 条）。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/PlaybackBell.kt` | playback · bell · 放上哪条带 · 哪开始播 · 换算 · 纯函数 | 铃铛的几何与"放上哪条带、从哪开始播"的换算（纯函数）。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/PlaybackSession.kt` | playback · session · 纯逻辑 · 不碰实体 · 不碰音频控制器 · musicbox | 一张唱片在唱片机里的状态机（纯逻辑；不碰实体、不碰音频控制器）。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/RecordScrub.kt` | 天体唱片, 掐捏, 捏停, 搓碟, 水平行程, 25 厘米, 端点限位 | 以捏下时的水平右向换算行程和进度，端点外行程不计入反向拖动。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/TrackSequencer.kt` | track · sequencer · 曲目顺序求解 · 求第 · 播放模式 · musicbox | 曲目顺序求解（需求第 6 条的"播放模式"）。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordSurface.kt` | 唱片保存, height.r8, albedo.png, 星环, SHA-256, 尺寸校验 | 将色图、高度和可选环图写入档案，校验回读的表面数据。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordContainer.kt` | record · container · 布局与 footer 编解码 · 天体唱片容器 · 布局 · 编解码 | 天体唱片容器的**布局与 footer 编解码**（纯函数）。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordImportGuard.kt` | 唱片导入, 容器边界, 内容哈希, 特殊天体, BAD_BODY | 按偏移读取并校验容器、清单、档案及贴图，拒绝中子星和黑洞唱片。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordLimits.kt` | record · limits · 体积 · 命名约束 · 求第 · musicbox | 唱片的数量 / 体积 / 命名约束（需求第 4 条）。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordManifest.kt` | record · manifest · 唱片清单 · 曲目条目 · 播放模式 · 唯一编号 · musicbox | 唱片清单（`manifest.json` 的内存形态）：唯一唱片 id、天体档案引用、曲目条目（offset / length / 标题）、播放模式与当前状态。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordManifestCodec.kt` | record · manifest · codec · 编解码 · musicbox | `manifest.json` 的编解码。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxInteractionTest.kt` | 唱片机, 抓取, 播放, 轨道 | 校验唱片机交互和播放状态转换 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxBodyTest.kt` | music · box · body · test · 天体档案 · 往返 | 天体档案：JSON 往返 + 纯函数烘焙。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxOrbitTest.kt` | music · box · orbit · test · 槽位半径 · 量化 | 轨道与铃铛几何：槽位半径、1° 量化、跟随运动学、纬度带与经度比例。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxPlaybackTest.kt` | music · box · playback · test · 播放状态机 · 曲序 | 播放状态机、曲序（含折返）、仲裁。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxRecordTest.kt` | music · box · record · test · 唱片容器 · 编解码 | 唱片容器：footer 编解码、CRC、条目越界、外来文件门禁。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodySizeTier.kt` | body · size · tier · 档位 · 对数锚点 · 种子分档 · 放大20cm · musicbox | 天体在唱片机上**缩略显示时的直径档位**（1 cm – 6 cm，共 11 档）：按半径量级定档、无资料时按指纹种子分档、以及"放大恒 20 cm"的唯一判据。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxBodyCache.kt` | 收藏库 · 天体档案 · 快照 · 色图 · 高度图 · 曲目草稿 · musicbox | 读写收藏库、档案和曲目草稿，先写两张贴图再替换带校验值的档案。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxHologramRig.kt` | hologram · rig · 全息预览 · 光束锥 · 全息球 · 天体已拾取 · 世界实体 · 交还旧贴图 · musicbox | 平板全息预览的**表现层**：光束锥 + 全息球 + 「天体已拾取」文字牌 + 被拿走后的世界实体；换天体时把旧贴图**交还**调用方而不是自己关。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxPanelAdapter.kt` | panel · adapter · 平板行 · 只读快照 · 版本号 · 眼睛图标 · 播放模式切换 · musicbox | `MusicBoxPanel` 的适配层：把 `MusicBoxSystem` 的实体 / 文件 / 播放状态翻成平板页面要的只读行（按版本号缓存，避免每帧读盘）。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxRecordStore.kt` | 唱片生成, 内嵌贴图, 旧版兼容, 音轨, JPEG, 随包唱片, 播放模式 | 流式生成私有唱片，读取本机及随包唱片，恢复内嵌外观、音轨和本地播放模式。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/LocalAudioLibrary.kt` | 本机音乐 · MediaStore.Audio · 应用内选歌 · IS_MUSIC · 列表上限 · 缺权限返回0行 · musicbox | 读设备上的音乐清单（`MediaStore.Audio`）：应用内选歌用，绝不拉系统「选文件」界面（那会把 Stage 打没，见 BUG-0319）。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/MusicAudioAccess.kt` | 读音乐权限 · READ_MEDIA_AUDIO · 运行时权限 · 请求码转发 · LaunchActivity · 不许拉外部Activity · musicbox | 读本机音乐所需的运行时权限（`MEDIA_AUDIO` / 12 及以下 `READ_EXTERNAL_STORAGE`），并解释为什么音乐盒不能借系统选文件界面。 |
| `app/src/main/java/com/spacetraveler/musicbox/CelestialLibraryCodec.kt` | celestial · library · codec · library.json · 纯函数 · 身份 · 展示名 · 档位 · musicbox | 收藏库的持久化编解码（`library.json`，纯函数）：只存身份 + 展示名 + 缩略档位 + 唱片 id。 |
| `app/src/main/java/com/spacetraveler/musicbox/hologram/HologramGeometry.kt` | hologram · geometry · 全息槽位 · 屏前40cm · 直径20cm · 拖离5cm · 放回12cm · 纯函数 | 平板全息预览的**几何与判定**（纯函数）：槽位中心、槽位半径、拖离阈值与放回判定。 |
| `app/src/main/java/com/spacetraveler/musicbox/grab/HeldRecord.kt` | 唱片球心, 跟手, 松手, 30 cm, 轨道 | 保留手到球心偏移和速度，松手时先判平板，再判唱片机。 |
| `app/src/main/java/com/spacetraveler/musicbox/grab/InstrumentGrab.kt` | instrument · grab · 即时抓握 · 核心球 · 1.2m 夹取 · 1° 量化 · 跟手腕 · 纯状态机 | 中心乐器的**即时抓握状态机**（纯函数）：贴核心球当帧抓住、跟掌心带偏移、1.2 m 球面夹取、手腕旋转量化跟随、松手停在原位。 |
| `app/src/test/java/com/spacetraveler/musicbox/grab/InstrumentGrabTest.kt` | instrument · grab · test · 命中半径 · 夹取 · 量化 · 松手保持 | 中心乐器抓握的回归锁：命中 / 不握拳不抓 / 跟手偏移 / 1.2 m 夹取 / 松手保持 / 90° 手腕跟转 / 无腕姿态只平移。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordLayout.kt` | record · layout · 打包输入 · 只带长度 · 流式写 · 500MiB · musicbox | 打包一张唱片所需的**全部输入**（只带长度，内容由适配层流式写，避免把 500 MiB 读进内存）。 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordPlaybackState.kt` | record · playback · playback.json · 播放状态进唱片 · 可赠送 · 跨玩家 · musicbox | `playback.json`：唱片自带的**播放状态**（随唱片一起赠送，接收方看到相近状态）。 |
| `app/src/main/java/com/spacetraveler/musicbox/track/TrackCandidate.kt` | track · candidate · 待打包音乐 · 来源地址 · 元数据 · 草稿 · musicbox | 一首**待打包的音乐**：已选中、元数据已读出、还没进唱片（带来源地址而不是文件内容）。 |
| `app/src/main/java/com/spacetraveler/musicbox/track/TrackDraftCodec.kt` | track · draft · codec · 草稿落盘 · drafts · 指纹 · musicbox | 「已选中、还没打包」曲目列表的持久化编解码（`drafts/<fingerprint>.json`）。 |
| `app/src/main/java/com/spacetraveler/musicbox/ui/MusicBoxAppScreen.kt` | music · box · app · 平板界面 · 左列表右编辑 · 图标烘焙 · 眼睛按钮 · 播放模式 · musicbox | 平板音乐盒 app 的 Compose 界面：左侧收藏列表（烘焙图标 / 改名 / 眼睛），右侧曲目与唱片编辑。 |
| `app/src/main/java/com/spacetraveler/musicbox/ui/MusicBoxPanel.kt` | music · box · panel · 平板页契约 · 只读行 · 曲目行 · 回调 · musicbox | 平板「音乐盒」页的契约与只读行类型（页面只认这些行与回调，不认实体）。 |
| `app/src/test/java/com/spacetraveler/musicbox/hologram/MusicBoxHologramGeometryTest.kt` | music · box · hologram · test · 槽位几何 · 拖离5cm · 放回12cm · 纯函数 | 全息预览几何判定的回归锁：槽位中心 / 拖离阈值 / 放回判定。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxRecordBuildTest.kt` | 打包, 解包, 容器, 图标, 音轨, 星环回读, 特殊天体拒绝导入 | 检查唱片往返一致性、环图与封面缓存、异常数据和制片资格。 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxSizeTierTest.kt` | music · box · size · tier · test · 等差 · 单调 · 种子覆盖 · 夹取 | 缩略尺寸档位（1–6 cm，共 11 档）的**纯函数**判据：11 档等差、真实天体落档、半径单调、非法半径兜底、放大恒 20 cm。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionSpec.kt` | companion · spec · 蜂鸟 · 小蜂 · 资产路径 · hummingbird_aa_v2 · 模型偏航180° · 悬停偏移 · 头部禁区0.30m · 限速1.8 · 微动频率 · 淡入0.45s · 栖杆尺寸0.197 · 杆顶0.065 | 蜂鸟代理体「小蜂」的**唯一定值来源**：资产路径、模型朝向补偿、悬停 / 待机 / 引导偏移、弹簧（ω=6、ζ=1）、限速 1.8 m/s 与 8 m/s²、头部禁飞球 0.30 m、悬停微动、淡入淡出时长、栖杆实物尺寸（0.052×0.065×0.197 m）与杆顶 0.065 m；改手感只改这一个文件 |
| `app/src/main/java/com/spacetraveler/companion/CompanionMode.kt` | companion · mode · hover · follow · lead · perch · off · 悬停 跟随 引导 栖停 待机 | 蜂鸟行为模式的枚举（悬停 / 跟随 / 引导 / 栖停 / 待机），带调试线名与中文名，支持按两种名字解析（给 `bird` 调试指令用） |
| `app/src/main/java/com/spacetraveler/companion/CompanionFlight.kt` | companion · flight · 临界阻尼弹簧 · 限速 · 限加速度 · 最短弧 · 头部禁区 · 平滑跟头 · 悬停微动 · 纯函数 | 蜂鸟**运动学**（纯 Kotlin、零 SDK）：临界阻尼弹簧推进、速度 / 加速度限幅、头部禁飞球推出、偏航最短弧夹取、指数平滑跟头、无整数比正弦微动；JVM 可跑 60 Hz 循环 |
| `app/src/main/java/com/spacetraveler/companion/CompanionClip.kt` | companion · clip · 片段映射 · 01_Hover_Idle_Loop · 02_Forward_Flight_Loop · 03_Perched_Idle_Loop · 速率随速度 · 停稳才收翅 | 状态 → 动画片段的映射（纯函数）：栖停停稳才播收翅、速度门槛决定悬停 / 前飞、振翅速率随速度 1.0–1.6 倍；片段名逐字对应当前 GLB 里的 6 段 |
| `app/src/main/java/com/spacetraveler/companion/CompanionPilot.kt` | companion · pilot · 行为编排 · 模式目标点 · 眼位滞后 · 淡入淡出 · 首帧直接就位 · 唯一写者 · CompanionFrame | 蜂鸟**行为编排**（纯 Kotlin）：模式 → 目标点 → 弹簧推进 → 片段与显隐，输出 `CompanionFrame`；持有位置 / 速度 / 偏航 / 滞后眼位，是这些状态的唯一写者 |
| `app/src/main/java/com/spacetraveler/companion/CompanionAirspace.kt` | 蜂鸟, 网格避障, 占用格, 绕飞, 头部, 平板上沿, 星图桌, 舱门横梁 | 将房间三角面标记到格网中，结合墙面和舱内物体筛选通路、绕行点与栖位。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionEscort.kt` | 伴飞, 过来, 动作切换, 转头, 停留点 | 在玩家附近交替选取短程目标，单段飞行期间保持房间坐标稳定。 |
| `app/src/main/java/com/spacetraveler/companion/adapter/HummingbirdRig.kt` | companion · adapter · 蜂鸟实体 · GLB加载 · 容器加模型 · 片段枚举 · 缺片段告警 · 摆位补180° · 每帧写速率 · 子树显隐 · 销毁 | 蜂鸟的**实体适配层**：`Entity.loadSuspend(hummingbird_aa_v2.glb)`、容器承载位置与偏航（补 180°）、按名播片段并每帧重设速率、整棵子树显隐、销毁实体；加载失败降级为"不召唤"而不崩 |
| `app/src/test/java/com/spacetraveler/companion/CompanionFlightTest.kt` | companion · flight · test · 不越位 · 限速 · 限加速度 · 最短弧 · 到位判据 · 微动有界 · 跟头帧率无关 | 运动学回归锁：临界阻尼不过冲、速度 / 加速度不超上限、头部禁区推出、转角最短弧、到位判据双侧成立、微动有界且连续、平滑与帧率无关 |
| `app/src/main/java/com/spacetraveler/companion/CompanionPropShapes.kt` | companion · prop · shapes · 抓握壳 · 栖杆 · 天星花蜜 · 几何中心锚点 · 偏航转轴 · 纯函数 | 两件可抓放道具的**抓握几何**（纯函数）：锚点取实物几何中心（不是底面）、栖杆的长方体壳吃偏航（转 90° 后长边横在 X 上）、花盆轴对齐、半尺寸取实测包围盒的一半 |
| `app/src/main/java/com/spacetraveler/companion/adapter/CompanionPropGrab.kt` | 栖杆, 自锁定, 松手保位, 花盆, 即时抓握, 拖动预览 | 栖杆保留释放位置和朝向，天星花蜜保留平放与吸附规则。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionClipsTest.kt` | companion · clip · test · 栖停收翅 · 停稳判据 · 速率随速度 · NaN 兜底 · 片段名与资产一致 | 片段映射回归锁：栖停必须停稳才收翅、速度决定片段与速率、NaN 兜底、映射表引用的片段名与资产一致 |
| `app/src/test/java/com/spacetraveler/companion/CompanionPilotTest.kt` | companion · pilot · test · 待机不可见 · 唤醒淡入 · 首帧就位 · 引导更靠前 · 栖停收翅 · 跟头滞后 · 收起淡出 | 行为编排回归锁：待机不可见、唤醒淡入且首帧不在脚下、悬停 / 引导 / 栖停各自的落点关系、跟头滞后、收起先淡出、暂停帧不推进 |
| `app/src/test/java/com/spacetraveler/companion/CompanionPropShapesTest.kt` | companion · prop · shapes · test · 锚点在几何中心 · 偏航转轴 · 轴对齐 · 半长等于实物半长 | 道具抓握几何回归锁：锚点 = 底座 + 半高、栖杆偏航 90° 后 `+X→−Z` 与 `+Z→+X`、花盆壳轴对齐、壳半长等于实物半长（杆端外 30 cm 的空气不算贴住） |
| `app/src/test/java/com/spacetraveler/architecture/ClickSourceDeclarationRules.kt` | architecture · click · 静态闸 · 申报交互源 · DIRECT_PINCH · 不许写死 RAY_PINCH · BUG-0325 · 只读文本 | BUG-0325 的静态闸：手部捏合注入点必须申报 `ClickKind.DIRECT_PINCH`、消费侧不许把类型写死成 `RAY_PINCH`；只读源码文本、毫秒级跑完，把"真机上什么都没发生"这类错法钉在编译前 |
| `app/src/test/java/com/spacetraveler/architecture/ClickSourceDeclarationRulesTest.kt` | architecture · click · test · 静态闸 · 缺失申报会失败 · 写死类型会失败 · 合规通过 | 点击源申报静态闸的回归锁：缺申报 / 写死 `RAY_PINCH` 两种错法都必须判失败，合规写法放行 |
| `app/src/test/java/com/spacetraveler/hud/adapter/TriggerClickLifetimeTest.kt` | trigger · click · lifetime · test · 纯函数锁 · 点击寿命判定 · 重帧 | 点击寿命判定的**纯函数锁**（BUG-0326）：本帧注入 + 2 s 必须 `LATE_ACCEPT`、上一帧注入必须 `EXPIRE`、真实扳机 0.1 s 收 / 0.3 s 弃 |
| `app/src/test/java/com/spacetraveler/tablet/CabinGestureStatsTest.kt` | cabin · gesture · stats · test · 纯函数锁 · 手势计数表 | 手势计数表的**纯函数锁**（2026-12-09，用户要求采集手势数量与响应率）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabArbiter.kt` | grab · arbiter · 单一token · 连续性优先 · 迟滞 · 模糊帧 · 帧序赢家 · 不排序 · 平局确定性 | 跨模块抓握的**唯一裁决处**（纯函数）：持有者仍够得到就不比较；否则按壳间隙一次 argmax 取最近；5 mm 内保持上一帧赢家；标出模糊帧与"帧序赢家"供影子探针算偏离 |
| `app/src/main/java/com/spacetraveler/interaction/GrabOffer.kt` | grab · offer · 候选 · 仲裁输入 · 壳间隙 · 够得到 · 模块标识 | 一件可抓握部位在本帧的**候选**：只带部位 id / 模块 / 壳间隙 / 是否够得到，把"判命中"与"推状态机"分开，跨模块才能公平比较 |
| `app/src/main/java/com/spacetraveler/tablet/GrabArbitrationProbe.kt` | grab · arbitration · probe · 影子探针 · 顺序偏离率 · 模糊帧 · 换手 · 意图采纳率 · 持有失效帧 · 闪断 · 限频读数 · grab status | 抓握仲裁的**影子探针**：每帧把 6 个模块的候选交给 `GrabArbiter`，只统计"按距离该抓谁 vs 按帧序会抓谁"的偏离率、模糊占比、换手次数、意图采纳率与持有者失效/闪断；10 s 一行，不改任何行为 |
| `app/src/main/java/com/spacetraveler/tablet/GrabArbitrationHost.kt` | grab · arbitration · host · 宿主句柄 · 候选收集 · 6 模块快照 · deltaSeconds · grab status 转发 | 抓握仲裁的**宿主句柄**：把"收集 6 个模块候选 → 交给影子探针"搬出组合根（组合根只留一个 `val` 与一行调用，守住 `HostBudgetTest`）；只读、不改任何状态机 |
| `app/src/main/java/com/spacetraveler/interaction/GrabIntentWindow.kt` | grab · intent · window · 意图窗口 · 指数衰减 · 0.12 秒 · 抹平合拢抖动 · 有界 24 条 · 只在空手累积 | **意图窗口**（纯数学）：空手时按 `exp(-dt/0.12)` 累积各候选接近度，起抓瞬间用它区分"玩家一直伸向的那件"与手部追踪抖动；持有期间不累积，且只在与最近者 ≤8 mm 时被仲裁采纳 |
| `app/src/test/java/com/spacetraveler/interaction/GrabIntentWindowTest.kt` | grab · intent · test · 抖动稳定 · 改主意让位 · 暂停只衰减 · 重帧截断 · 重置 | 意图窗口回归锁：无候选 / 够不到不累积 / 贴得近的累积快 / 抖动时赢家稳定 / 改主意 0.3 s 让位 / 暂停帧只衰减 / 单帧步长截断 / 重置 |
| `app/src/test/java/com/spacetraveler/interaction/GrabArbiterTest.kt` | grab · arbiter · test · 连续性优先 · 迟滞 · 模糊 · 同间隙确定性 · 帧序赢家 · 意图窗口 · 不翻越更近者 | 仲裁决策表回归锁：空候选 / 够不到排除 / 距离 / 连续性不让位 / 5 mm 迟滞 / 换手 / 模糊阈值 / 同间隙按清单顺序 / 帧序赢家 / 意图只能赢近并列（≤8 mm）/ 明显更近者不被意图翻越 / 持有期间意图无权改判 / 意图赢家够不到时退回距离 |
| `app/src/test/java/com/spacetraveler/tablet/GrabArbitrationProbeTest.kt` | grab · probe · test · 顺序偏离率 · 连续性帧不入分母 · 换手计数 · 清零 · 闪断 · 长失效不算闪断 | 影子统计回归锁：偏离只在自由帧计入分母、距离赢家等于帧序赢家时不记偏离、持有者帧不算自由帧、换手计数、清零与空候选、连续 ≤3 帧失效记闪断、连续 8 帧失效不算闪断 |
| `app/src/main/java/com/spacetraveler/interaction/GrabVolumeShape.kt` | 抓握区域, 判定壳, 盒, 球, 圆柱, 胶囊, 蓄力状态 | 把抓握判定壳分解成可渲染的图元，随部位传递当前蓄力状态。 |
| `app/src/main/java/com/spacetraveler/tablet/GrabVolumeHost.kt` | 抓握反馈, 泛光, 解锁倒计时, 抓握区域, grab volume | 汇总当前正在蓄力或已经抓住的部位，同步更新区域泛光和手边文字，松手后收起。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabVolumeShapeTest.kt` | grab · volume · shape · test · 换算逐项对上 · 盒 · 球 · 圆柱 · 胶囊 · 复合 | 抓握壳 → 可视化图元的 JVM 锁：中心 / 半尺寸 / 半径 / 轴线逐项对上，防止"看到的体积"与"判定的体积"裂成两条实现 |
| `app/src/test/java/com/spacetraveler/interaction/GrabVolumeLifetimeTest.kt` | grab · volume · lifetime · test · 点亮一帧 · 固定时长自动消失 · 持续抓握不续命 · 松手淡出 | 抓握体积层点亮 / 淡出的 JVM 锁（用户 2026-12-09 三条规则）：判中即亮、固定时长后自动消失（持续抓握不续命）、松手立刻进入淡出 |
| `app/src/main/java/com/spacetraveler/interaction/GrabVolumeLifetime.kt` | grab · volume · lifetime · 剩余点亮秒数 · 边沿点亮 · 不因持续抓握重置 · 松手淡出 · 主线程 | 抓握区可视化层的**点亮 / 淡出计时**（纯逻辑）：只在激活边沿写满剩余秒数、之后每帧递减，因此"一直抓着也会到点熄灭"；松手进淡出。主线程调用，不持锁不做 IO |
| `app/src/main/java/com/spacetraveler/interaction/adapter/GrabVolumeRig.kt` | 抓握体积, 黄色蓄力, 绿色抓住, 复用网格, UnlitMaterial | 复用预热的网格绘制半透明抓握区域。自锁定蓄力时显示黄色，解锁后和即时抓握一样显示绿色。 |
| `app/src/main/java/com/spacetraveler/cockpit/GrabLeverAxis.kt` | grab · lever · axis · 即时抓握 · 座舱 · 输入投影 | 座舱**即时抓握**的输入投影（纯函数，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabPartPriority.kt` | 物体重叠, 抓握优先级, 即时部位 | 先按物体优先级选择，再比较同一物体的握把和底座。 |
| `app/src/test/java/com/spacetraveler/avatar/HandGrabPointTest.kt` | hand · grab · point · test · 抓握判定点是真实掌心 · 口径锁 | `HandFrame.grabPointM` 的口径锁：**抓握判定点是真实掌心**（BUG-0328 根因 A）。 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitGrabShellMotionTest.kt` | cockpit · grab · shell · motion · test · 资产几何 | 杆身抓握壳必须与**资产几何**对齐，并且跟着关节走（BUG-0332 / BUG-0335）。 |
| `app/src/test/java/com/spacetraveler/cockpit/GrabLeverAxisTest.kt` | grab · lever · axis · test · 推杆满行程 · 同量级 | 推杆满行程（米）：与 `CockpitThrottleMotion.TRAVEL_M` 同量级，用例不依赖它必须相等。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabPartPriorityTest.kt` | grab · part · priority · test · 即时优先 · 自锁定让位 · 口径锁 | 同一帧多部位重叠时的选择顺序锁：即时抓握优先于自锁定抓握 |
| `app/src/test/java/com/spacetraveler/tablet/CabinFistKeysTest.kt` | cabin · fist · keys · test · 控制手 · 抓握键 | 抓握键的**控制手**口径锁（BUG-0330 / BUG-0328 候选 A）。 |
| `app/src/main/java/com/spacetraveler/interaction/GrabCalibration.kt` | 校准握持, 房间平移, 八个顶点, 食指手势, 两厘米, 不跟偏航 | 标点的纯计算：八个顶点、食指手势确认、偏差收成一个不随偏航转的房间平移 |
| `app/src/main/java/com/spacetraveler/tablet/GrabCalibrationHost.kt` | 设置页, 单选, 黄点, 绿点, 偏好存档, 天体唱片机 | 把标点接到设置页、物体位姿和各处抓握判定，并按部位记住平移 |
| `app/src/main/java/com/spacetraveler/tablet/GrabCalibrationMarkers.kt` | 黄点, 绿点, 当前更大, 关深度测试, 单位球 | 在场景里画出八个标点，当前这个更大，手势确认后变绿 |
| `app/src/test/java/com/spacetraveler/interaction/GrabCalibrationTest.kt` | 望远镜不在名单, 唱片机即时, 不看距离, 两厘米, 平移不转, 标定口径版本, 旧标定作废 | 锁住标点名单、手势确认不看距离、房间平移不跟姿态变、以及旧坐标口径的握持标定必须作废 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/BodyBakeCache.kt` | body · bake · cache · 磁盘缓存 · 反照率PNG · 封面JPEG · 配方键复用 · 32个上限 · 坏文件自愈 · musicbox | 唱片贴图的磁盘缓存：反照率 PNG 与封面 JPEG 按配方键复用，命中只读字节、不重烘不编码 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyBakeKey.kt` | 封面缓存 · 色图哈希 · 外观 JSON · 配方版本 · 尺寸 · musicbox | 以实际色图哈希、外观参数、配方版本和尺寸构造封面缓存键。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/BodyRing.kt` | 星环, 环缝, 弧段, 径向采样, 周向采样, 透明度, 封面 | 编解码 256 × 16 环图，从环带配方恢复缺图的星环并合成图标。 |
| `app/src/main/java/com/spacetraveler/musicbox/body/StellarBake.kt` | 恒星, 白矮星, 中子星, 黑洞, 光谱, 自发光, 全球图 | 复用舷窗光谱和球面采样生成收藏色图，避免把视向明暗烘入球面。 |
| `app/src/main/java/com/spacetraveler/musicbox/MusicBoxInstrument.kt` | instrument · 中心乐器 · piano · pipa · 归一化 · 未知值回落钢琴 · musicbox | 中心乐器的取值与归一化：只认 piano / pipa，其它输入一律回落钢琴 |
| `app/src/main/java/com/spacetraveler/musicbox/record/RecordBuildStage.kt` | record · build · stage · 生成阶段 · 进度回报 · 烘焙表面 · 读源 · 校验 · musicbox | 生成唱片的阶段枚举：声明顺序即时间顺序，只用于进度回报 |
| `app/src/main/java/com/spacetraveler/settings/MusicBoxSettings.kt` | settings · 中心乐器 · musicbox.instrument · SharedPreferences · 唯一写者 · Store 后端 · JVM 可注入 | 中心乐器的偏好读写（唯一写者）：默认钢琴、切换写穿、可注入后端供单测 |
| `app/src/test/java/com/spacetraveler/musicbox/adapter/BodyBakeCacheTest.kt` | body · bake · cache · test · 命中不重烘 · 坏文件自愈 · 32个上限 · 失败不落盘 | 缓存判据：命中不重烘、封面与反照率分开、空文件自愈、超限淘汰 |
| `app/src/test/java/com/spacetraveler/musicbox/body/BodyReliefTest.kt` | 视差 · 直径档位 · 经纬方向 · 接缝 · 两极 · 球冠 · musicbox | 验证各直径的贴图预算、位移方向、球面闭合和局部影像覆盖范围。 |
| `app/src/test/java/com/spacetraveler/musicbox/body/BodyBakeKeyTest.kt` | body · bake · key · test · 同配方同键 · 换种子换键 · 配方版本 · 64位hex | 缓存键判据：同配方同键、确定性、任一输入变化即换键 |
| `app/src/test/java/com/spacetraveler/musicbox/MusicBoxInstrumentTest.kt` | instrument · test · 归一化 · 大小写 · 空格 · 未知值回落钢琴 | 中心乐器归一化的回归锁 |
| `app/src/test/java/com/spacetraveler/settings/MusicBoxSettingsTest.kt` | settings · test · 默认钢琴 · 坏值回落 · 写穿 · 重构保留 | 中心乐器持久化的回归锁（内存后端） |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/NearbyCollectTarget.kt` | 中心天体, 伴星, 行星, 卫星, 天体指纹, 稳定标识, 跨系失效, 外观种子, 资产种子 | 按本系身份装配附近天体和商店收藏卡共用的档案。采集时保留原高清文件键和新配方。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/BodyAttachment.kt` | 星环, 吸积盘, 射流, 全息球, 手持球, 轨道, 子模型 | 创建随收藏球缩放的附属模型，换图或撤下时释放资源。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/EarthRecord.kt` | 默认收藏, 太阳系, 地球, 预设唱片, 旧库, 改名 | 用实际的太阳系地球配方制片并按身份查重，保留已有地球和删除唱片后的收藏。 |
| `app/src/main/java/com/spacetraveler/musicbox/adapter/RecordInput.kt` | 随包唱片, APK, 偏移读取, 清单校验, 音轨解包 | 从只读资源或私有文件按偏移读取条目，核验清单并流式解包音轨。 |
| `app/src/main/java/com/spacetraveler/musicbox/CollectRules.kt` | 可收藏, 离地上限, 二十倍半径, 0.0005 AU, 制片资格, 中子星, 黑洞 | 分别按离地高度判定附近收藏、按天体类别判定能否制片。 |
| `app/src/main/java/com/spacetraveler/musicbox/NearbyBodyText.kt` | 离地文本, 米档, 公里小数档, 千分位, 负高度, 一百米不显示成零公里 | 「附近天体」离地高度的唯一格式化入口：<1 km 用米、<1000 km 一位小数、再大加千分位，负值照实显示 |
| `app/src/main/java/com/spacetraveler/tablet/EscapeRingAxisMemo.kt` | 逃逸圈, 上一帧轴向, 舷窗舞台轴, 导航球天空轴, 宿主字段瘦身 | 两条逃逸圈各自上一帧的轴向缓存：装进一个对象，免得宿主再多两个可变字段（BUG-0145 第 3 次复现） |
| `app/src/test/java/com/spacetraveler/musicbox/adapter/NearbyCollectSourceTest.kt` | 中心天体, 伴星, 白矮星, 中子星, 黑洞, 星环, 改名, 种子, 外观归档, 独立资产键 | 验证收藏身份与制片资格、重载后的轨道键和无外观包时的星环。核验外观种子与高清资产键各自往返。 |
| `app/src/test/java/com/spacetraveler/musicbox/adapter/EarthRecordTest.kt` | 默认收藏, 预设唱片, 地球改名, 删除重启, 哈希, 署名, 短跳读, 种子兼容, 721619 | 回读实际构建的唱片并核对原曲和许可，验证旧库跳过、删除后保留地球和偏移读取。同时校验地球外观种子和原图文件名。 |
| `app/src/test/java/com/spacetraveler/musicbox/CollectRulesTest.kt` | 附近收藏, 20 倍半径, 离地阈值, 边界值, 无效读数 | 检查不同半径的距离上限、阈值相等、负离地和无效输入。 |
| `app/src/test/java/com/spacetraveler/musicbox/NearbyBodyTextTest.kt` | 米档, 公里小数, 千分位, 负高度, 非有限值 | 离地高度文本分档的回归锁（用户报「100 m 显示成 0 km」） |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereEscapeAxisTest.kt` | 天空轴, 共轭旋转, 往返一致, 退化向量, 零向量兜底 | 导航球逃逸圈顶点轴的回归锁：舞台轴经共轭旋转回到天空系，来回一趟要还原 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereSkyRotationTest.kt` | 贴地覆盖, 天空旋转, 横滚剥离, 与舷窗同轴, 抬头不翻面 | 导航球「宇宙方位」层用哪个旋转的回归锁：贴地时用地面系，抬头不能让逃逸圈翻到地平线以下 |
| `app/src/main/java/com/spacetraveler/audio/synth/DockedGrand.kt` | 停靠音乐, 加法合成, 次低音, 铺底和弦, 高八度光晕, 主奏, 合唱, 星风, 星尘, 无缝循环 | 停靠段落背景音乐的生成器（从 `pre_dev_navigator_voice` 原样搬入）：一个 seed 渲出 48 kHz 立体声，八层叠加 + Freeverb + 母带 |
| `app/src/main/java/com/spacetraveler/audio/synth/DockedMusicRender.kt` | 渲染入口, 30 秒循环, 16 位量化, 小端交织, 后台线程 | 把 `DockedGrand` 的 30 s 无缝循环渲成可直接喂给平台音频流的 16 位交错 PCM |
| `app/src/main/java/com/spacetraveler/audio/synth/Dsp.kt` | 确定性随机, 种子哈希, 噪声色, 状态变量滤波器, 双二阶, 延迟线, 合唱, freeverb, fft | 合成器的数值基元：种子抽样一律走整数哈希（不用 `Random`，否则既有 seed 全部变味） |
| `app/src/main/java/com/spacetraveler/audio/synth/Dynamics.kt` | 前瞻限幅, 低频单声道化, 磁带抖动, 模态敲击, 峰均比 | 动态处理与装饰性调制（母带链要用到，限幅必须前瞻否则削出咔嗒） |
| `app/src/main/java/com/spacetraveler/audio/synth/LabModel.kt` | 素材类型, 四个旋钮, 渲染计划, 时长夹取 | 生成器的输入契约：素材类型 / 四个宏观旋钮 / 渲染计划（时长与循环开关） |
| `app/src/main/java/com/spacetraveler/audio/synth/Melody.kt` | 旋律音, 调式级数, 四音轮廓, 句末拖长, 范围夹取 | 旋律与主奏的音高规划：按级数写、按音域夹取，不写死音名 |
| `app/src/main/java/com/spacetraveler/audio/synth/Mix.kt` | 立体声总线, 混响发送, 母带, 频段能量, 频谱重心, 起音检测 | 立体声混音总线与母带收尾（去直流 / 低频单声道 / 饱和 / 压缩 / 归一） |
| `app/src/main/java/com/spacetraveler/audio/synth/Timbre.kt` | 音色基调, 七种调色板, 波表, 失谐音分 | 音色底色：七种调色板 × 2048 点单周期表，seed 决定选哪一种 |
| `app/src/main/java/com/spacetraveler/audio/synth/Vocal.kt` | 共振峰女声, 玻璃音色, 元音, 颤音渐入, 合唱声部 | 模拟主奏的两种音色：共振峰女声（F1–F4 并联带通）与不谐波玻璃音 |
| `app/src/main/java/com/spacetraveler/sound/BodyMusic.kt` | 到站音乐, 距离衰减, 唱片压低 | 按实际抵达事件和天体距离控制音乐 |
| `app/src/main/java/com/spacetraveler/sound/adapter/CuePlayer.kt` | 全局音效播放器, SoundPool, 预加载, 循环播放, 按cue停, 低延迟 | 把 `SoundCue` 映射到 `res/raw/` 素材，用 `SoundPool` 走设备扬声器（无距离衰减）；按 cue 记流 id，一次性音效也能按窗口切掉 |
| `app/src/main/java/com/spacetraveler/sound/adapter/StarMusicRig.kt` | 空间音频, 中央天体发声, 音频流回调, 2 米发射点, 朝向更新, 生命周期, 唱片机压低 | 中央天体的背景音乐：世界工作线程预渲染 + 平台 PCM 流 + 跟着天体的空间音源；抵达到场 120 s 生命周期（60 s 起降）与唱片机半音 → 30 s 消失，音量每帧合成 |
| `app/src/main/java/com/spacetraveler/sound/adapter/LaunchMusic.kt` | 启动音乐, 随机播放, 揭幕, 十秒渐隐, 交叉淡入淡出 | 随机播放启动曲，随前后台切换暂停或继续，在揭幕后与地球开场曲共用音量过渡时间。 |
| `app/src/main/java/com/spacetraveler/sound/adapter/EarthOpeningMusic.kt` | 开场音乐, 地心, 空间音源, MP3, 首次进舱, Age of Wonder, BUG-0401 | 播放新档地球开场曲，将音源保持在眼位沿地心方向 2 米处，结束时释放。 |
| `app/src/main/java/com/spacetraveler/sound/SoundCue.kt` | 飞行音效清单, 循环标记, 素材映射 | 八条飞行音效的清单（key / 是否循环），音频素材与领域判定的唯一对照表 |
| `app/src/main/java/com/spacetraveler/sound/SoundDirector.kt` | 飞行音效状态机, 边沿触发, 到站优先, 启停边沿, 2秒窗口 | 把一帧飞行状态翻成「这一帧播 / 停哪条音效」的纯判定（零平台依赖）；启停音与 `CA` 抖动共用同一条边沿与 2.0 s 窗口 |
| `app/src/main/java/com/spacetraveler/sound/SystemMusicSeed.kt` | 星系 id, 背景音乐种子, fnv1a, 域盐, 跨次稳定 | 行星系 id → 64 位音乐种子的换算（同一天体永远同一首） |
| `app/src/main/java/com/spacetraveler/tablet/FlightSoundHost.kt` | 飞行音频宿主, 组合根句柄, 预生成, 降级不抛 | 组合根唯一接触的音频句柄：状态机 + 音效播放器 + 空间音乐，任何一路失败都只记日志 |
| `app/src/test/java/com/spacetraveler/audio/synth/DockedMusicDeterminismTest.kt` | 逐字节一致, sha256, 搬家验收, 同种子复现 | 与源仓库 `dock-48231-30s-loop.wav` 载荷逐字节一致的验收锁 |
| `app/src/test/java/com/spacetraveler/audio/synth/DockedMusicRenderTest.kt` | pcm 布局, 静音, 量化, 长度, 截断 | 「渲染 → 16 位交错 PCM」这一层的回归锁 |
| `app/src/test/java/com/spacetraveler/sound/BodyMusicTest.kt` | 音乐衰减, 到站触发, 唱片 | 检查起播条件和音量变化 |
| `app/src/test/java/com/spacetraveler/sound/SoundDirectorTest.kt` | 起飞两段, 起降互斥, 升档, 降档, 到站独占, 启动冷却 | 飞行音效状态机的回归锁：每条触发与抑制规则各一条用例 |
| `app/src/test/java/com/spacetraveler/sound/SystemMusicSeedTest.kt` | fnv1a 金值, 域盐, 同输入同输出, 不同星系不同种子 | 星系 → 背景音乐 seed 换算的回归锁 |
| `app/src/main/java/com/spacetraveler/sound/adapter/CueResources.kt` | 素材表, 唯一来源, 资源 id, 文件后缀, 全局与地表共用 | 音效 → `res/raw` 素材的唯一对照表：全局 `SoundPool` 与地表空间音频都读这一份，改素材只改一处 |
| `app/src/main/java/com/spacetraveler/sound/adapter/ShipSpatialCues.kt` | 地表起降声, 飞船位置, 空间音频, 联机兜底, 距离衰减, 资源载入, 不双响 | 地表 Stage 的飞船空间音效：起降声从船体中心发出（`AudioResource` + `ObjectAudioComponent`），失败只降级不抛 |
| `app/src/main/java/com/spacetraveler/sound/ShipCueRoute.kt` | 归属裁决, 舱内全局, 地表空间, 单值出口, 不双响, 飞船本体声 | 同一条飞行音效在哪个 Stage 走哪条通道的唯一裁决（纯函数，保证"只会有一处播放"） |
| `app/src/test/java/com/spacetraveler/sound/ShipCueRouteTest.kt` | 排他性, 舱内全全局, 地表三条, 静音不回退, 循环唯一 | 归属裁决的回归锁：同一条音效不可能同时从两处响，地表也不许回退到全局 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitHandSampler.kt` | cockpit · hand · sampler · 双手样本 · 手部追踪 · 组合根唯一转换点 | 把手部追踪 / 手柄位姿翻译成座舱抓握层的**双手样本**（组合根唯一转换点）。 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/panel/CockpitControlButtonsRasterizer.kt` | 按钮面贴图, 三枚速度按钮, 模式按钮文案, 置灰对比, 悬停底色, 按下高亮, 768乘224, 384乘224, 零SDK | 座舱按钮面的**贴图绘制**（Android Canvas，零 SDK）：三枚速度按钮 + 一枚摇杆模式按钮，按 `CockpitControlVisual` 画可用 / 置灰 / 悬停 / 按下四态 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/panel/CockpitControlPanelEntity.kt` | 一块发光四边形, 底座根子实体, 加法混合, 可命中体积, setSurfaceInteractive, hud4收起撤掉, 贴图上传, 姿态写局部 | 座舱按钮面板在场景里的**一块发光四边形**（底座根的子实体）：加法混合材质 + 贴图上传 + 平台可命中体积开关 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/panel/CockpitControlPanelRig.kt` | 两块按钮面板, 异步栅格化, 姿态跟随, 射线命中, 单面可见, 背面剔除, hud4收起, 建件当帧挂命中体积, 点击排队, 悬停喂高亮 | 座舱两块按钮面板的**实体 + 贴图 + 命中几何**：建件、异步栅格化（不堵帧）、姿态缓存、射线命中与点击排队 |
| `app/src/main/java/com/spacetraveler/cockpit/adapter/panel/CockpitControlSurface.kt` | 平台可点面, 眼手协同, 捏合落点, 点击只排队, 输入线程, SpatialSurface, 每块面板一个, 路由id | 座舱按钮面的**平台可点面**（每块面板一个，id 见 `CockpitControlSurfaceId`）：把平台落点翻译成"落在哪枚按钮上"，只排队不执行（动作留给帧循环） |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitButtonAffordance.kt` | 悬停哪枚, 按下高亮, 连发抑制, 0.12秒, 手抖双击, 纯函数, 时间可注入, 视觉状态 | 座舱按钮的**悬停 / 按下反馈**状态机（纯函数）：悬停切换、按下高亮与连发抑制窗口 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitControlDeck.kt` | 输入编排, 推杆卡位闸, 速度按钮命令, 摇杆模式, 按钮视觉, 手抓优先, 外部杆位同步, 松手写零, 双手同时, 一帧一步 | 座舱操作件的**输入编排**：把"手抓推杆 / 按钮命令 / 平板改动"合成一条杆位过卡位闸，并把摇杆两路输入按模式接到飞行通道 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitControlLayout.kt` | 面板几何, 45度上仰, 芯片矩形, 按钮文案, 可用集合, 置灰判据, 270乘78.75, 135乘78.75, 绘制命中同源, 底座后沿, 近边净距, 5厘米, 按底座反解中心z, 面板高度贴近底座, 下沿与甲板顶面齐平 | 座舱两件操作件后方 HUD 按钮的**几何与文案**（纯函数）：面板尺寸 / 倾斜、按钮芯片矩形、按档位算可用集合 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitControlPanelPose.kt` | 世界姿态, 法线与up轴, 45度, 落点换uv, 单面射线求交, 背面剔除, 米, Stage坐标, 纯值 | 一块座舱按钮面板的**世界姿态**（纯值，米，Stage 坐标）：法线 / up 轴、落点 → 归一化 uv、射线单面求交 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitControlSurfaceId.kt` | 路由id, cockpit.throttle.buttons, cockpit.stick.button, 稳定字符串, 领域层, 迁移账本, 适配层共用 | 座舱按钮面板在**空间点击路由**里的稳定 id（领域层）：`spatial status` / 探针 / 迁移账本与适配层共用同一串 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitControlVisual.kt` | 视觉状态, 悬停按钮, 按下按钮, 可用集合, 当前模式, 纯数据, 重绘判据 | 座舱按钮面本帧的**视觉状态**（纯数据）：悬停 / 按下哪枚、本档可用的按钮集合、摇杆模式文案（相同即不重传贴图） |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitHandSample.kt` | 一只手样本, 手侧, 掌心点, 是否握拳, 纯数据, 不含SDK, 双手各一份, 组合根转换产物 | 抓握层的一只手样本（纯数据）：哪只手、掌心抓握点、是否握拳；不含 SDK 类型，便于 JVM 构造与测试 |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitSpeedCommand.kt` | 速度按钮命令, 滑向目标, 0.9行程每秒, 零速抖动, 2赫兹, 超巡地板, 跃迁置灰, 手抓撤销, 纯函数 | 推杆底座后方三个速度按钮的**命令状态**（纯函数）：目标杆位、逐帧滑行、超巡零速抖动与"手抓即撤销" |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitStickMode.kt` | 摇杆三模式, 转向模式, 滚转模式, 横移模式, 循环切换, 两路通道映射, 滚动与俯仰可耦合, 纯枚举 | 飞行摇杆的**操作模式**与"两路物理输入 → 飞行通道"的唯一映射（转向 / 滚转 / 横移，循环切换） |
| `app/src/main/java/com/spacetraveler/cockpit/CockpitThrottleShaker.kt` | 推杆震动, 震幅, 局部平移, 与卡位解耦, 纯函数, 时间可注入, 写回关节 | 速度推杆的**模型震动**（纯函数）：按卡位闸给的强度产出局部平移偏移，由装配根写回推杆关节 |
| `app/src/main/java/com/spacetraveler/cockpit/ThrottleLeverGate.kt` | 机械卡位闸, 越界档入口1秒, 越界档出口0.5秒, 退档入口1秒, 退档保持震动, 低速档退档不可用, 自动回零0.50, 卡住边界滑动, 时间可注入 | 速度推杆的**机械卡位闸**（纯函数）：两端卡顿、退档档位可用性、降档后自动滑回速度 0 —— 只回答"这一帧杆位实际能到哪"与"该不该震" |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitControlDeckTest.kt` | 帧编排锁, 模式切一次, 连发抑制, 置灰不生效, 手抓撤销命令, 松手写零, 通道跟模式, 双手同帧, 复位清干净 | 座舱操作件一帧编排的回归锁：模式循环、连发抑制、置灰不生效、手抓优先、松手写零、**双手同帧互不抢占** |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitControlPanelPoseTest.kt` | 45度姿态, 法线朝上, up轴朝前, 落点换uv, 边缘不命中, 背面不命中, 超距不命中, 近边净距5厘米, 满行程握把不碰板, 面板下沿贴甲板 | 倾斜 45° 按钮面板**几何与命中**的回归锁：姿态换算、落点 → uv、背面 / 超距 / 面板外一律不命中 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitSpeedCommandTest.kt` | 滑不是瞬移, 滑到0.03, 滑到0.50, 滑到0.96, 超巡抖动, 零速回中, 跃迁置灰, 手抓即撤销 | 三个速度按钮命令状态的回归锁：逐帧滑行（不瞬移）、目标值、超巡抖动、跃迁档拒绝、手抓撤销 |
| `app/src/test/java/com/spacetraveler/cockpit/CockpitStickModeTest.kt` | 三模式循环, 俯仰恒是前后, 滚转耦合, 横移不转向, 前推向下, 回拉向上, 输入夹紧 | 摇杆三模式映射的回归锁：循环顺序、俯仰恒接"船头上下"、滚转与俯仰同帧耦合、横移四方向 |
| `app/src/test/java/com/spacetraveler/cockpit/ThrottleLeverGateTest.kt` | 卡位时长锁, 越界进1秒, 越界出0.5秒, 退档进1秒, 退档保持震动, 低速档顶住, 自动回0.50, 松手重计时, 时长可注入 | 推杆机械卡位闸的回归锁：三处卡顿的确切时长、退档保持震动、亚光速档顶在边界、降档后自动回零 |
| `app/src/test/java/com/spacetraveler/architecture/StageSpaceRules.kt` | 追踪入点白名单, Stage坐标, 第16处入点, 适配层, 换算责任, 改名报警, 只读文本 | 平台追踪数据的入点白名单（静态闸）：除 6 个适配层文件外，任何文件 import 追踪模块即报错，防"新入点漏换算"（审查 2026-12-09 A/B/C 类） |
| `app/src/test/java/com/spacetraveler/architecture/StageSpaceRulesTest.kt` | 闸能变红, 名单外被拦, 登记项消失报警, 源码零违规 | 入点白名单的三条回归锁：真实源码通过 / 名单外新入点被拦 / 白名单文件改名后报警（防闸静默放宽） |
| `app/src/main/java/com/spacetraveler/tablet/CockpitStickAxes.kt` | cockpit · stick · axes · 唯一写入者 · 实体摇杆五轴 · 审查 | 实体摇杆五轴的**唯一写入者**（2026-12-09 审查 R1 / R2）。 |
| `app/src/test/java/com/spacetraveler/flight/FlightAxisArbiterTest.kt` | flight · axis · arbiter · test · 来源仲裁 · 模拟轴 | 模拟轴**来源仲裁**的口径锁（2026-12-09 审查 R1 / R2 的结构性修复）。 |
| `app/src/test/java/com/spacetraveler/tablet/CockpitStickAxesTest.kt` | cockpit · stick · axes · test · 写入 / 让出 · 实体摇杆五轴 | 实体摇杆五轴的**写入 / 让出**口径锁（2026-12-09 审查 R1）。 |
| `app/src/main/java/com/spacetraveler/tablet/CockpitShakeHost.kt` | 抖动, 事件边沿, 相位, 启停, 换挡, 保持型, SHAKE日志 | 座舱抖动**事件判定**：逐帧边沿比较产出「该抖什么」，并把事件映射到配方与 `SHAKE:` 日志。 |
| `app/src/test/java/com/spacetraveler/tablet/CockpitShakeHostTest.kt` | 抖动事件, 相位边沿, 起飞两段, 贴脸结束, 配方映射 | 座舱抖动事件判定的 JVM 单测：事件成对、每次迁移只抖一次、事件→配方一一对应。 |
| `app/src/main/java/com/spacetraveler/debug/perf/PerfLiveReporter.kt` | 自报节拍, 5秒一条, PERF-LIVE, logcat, 戴头显取证, perf on | `perf on` 期间的自报节拍器：每 5 秒把一份紧凑读数写进 logcat，不敲调试指令也能在真机上采数 |
| `app/src/main/java/com/spacetraveler/debug/perf/ProbeMeter.kt` | 帧外耗时, 音频渲染线程, 音频回调, 独立帧循环, 循环节拍, 不混入主帧均值 | 主 Stage 循环**之外**的耗时统计：后台渲染线程、音频拉取回调、独立 Compose 帧循环各记各的账 |
| `app/src/test/java/com/spacetraveler/debug/perf/ProbeMeterTest.kt` | 帧外口径锁, 循环间隔, 快照排序, 重置清空, 纯函数 | ProbeMeter 的 JVM 口径锁：每帧/命中/最慢的算法、循环间隔归一、重置清空 |
| `app/src/main/java/com/spacetraveler/window/demo/SideWallViewport.kt` | 侧舷窗, 左墙右墙各一扇, 圆形观察窗, 不要后墙, 不定义船头, 半径上下限, 记录可恢复 | 「侧舷窗」：默认布置里给左墙 / 右墙各开一扇圆形观察窗；前方仍归整墙风挡，舷窗不定义船头 |
| `app/src/test/java/com/spacetraveler/architecture/TestCodeTagRules.kt` | 测试代码标签, T-TEST, ForTest接缝, 产品路径引用, debug变体, 例外登记, 只读文本 | 测试代码标签闸：main 里 `*ForTest` 声明必须带 `T-TEST` 三要素、产品代码不得引用它、`src/debug` 源文件自带标签 |
| `app/src/test/java/com/spacetraveler/architecture/TestCodeTagRulesTest.kt` | 闸能变红, 无标签被拦, 带标签通过, 产品引用被拦, 变体未标被拦 | 测试代码标签闸的五条回归锁：真实源码通过 / 无标签接缝被拦 / 带标签通过 / 产品路径引用接缝被拦 / debug 变体源文件必须带标签 |
| `app/src/test/java/com/spacetraveler/window/demo/SideWallViewportTest.kt` | 零SDK契约, 只认左右墙, 窗心在墙内, 半径上下限, 记录恢复重铺, 不要后墙 | 「侧舷窗」的纯函数契约锁：只认左墙 / 右墙、窗心必须在墙内、半径有上下限、记录能恢复重铺 |
| `app/src/test/java/com/spacetraveler/universe/BodyDiscAtlasPlaceholderTest.kt` | 占位图集, 槽都有核心, 槽与槽相同, 槽角透明, 圆面不缩成点 | 占位圆面图集的槽位契约锁（[BUG-0342] 回归锁）：主线程只建占位图集时必须每槽都有不透明核心、槽与槽逐位相同、槽角透明、圆面不缩成点 |
| `app/src/main/java/com/spacetraveler/surface/gpu/SurfaceWarmupApproachLaw.kt` | surface · warmup · approach · law · 接近段限速的时间常数 · 翻译成 | 把"剩余预热时间"翻译成**接近段限速的时间常数**（纯函数，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/surface/gpu/SurfaceWarmupTrigger.kt` | surface · warmup · trigger · 准心 · 行星系 · 双目标 · 夹角 | 判定"该不该现在预热行星表面 GPU 材质"的**纯函数**：行星系内 + 天体可承载表面 + 准心离目标 ≤5.2°，双目标按朝向与距离排序。 |
| `app/src/main/java/com/spacetraveler/tablet/SurfaceWarmupHost.kt` | surface · warmup · host · 预热触发宿主 · 行星表面 · 材质 | 行星表面 GPU 材质的**预热触发宿主**：把每帧的会话状态翻译成"起不起一次编译"。 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceShadingFootprintTest.kt` | planet · surface · shading · footprint · test · 数值锁 | 足迹口径拆分的**数值锁**（`fix_split`，用户 2026-12-10 选）。 |
| `app/src/test/java/com/spacetraveler/surface/gpu/SurfaceWarmupApproachLawTest.kt` | surface · warmup · approach · law · test · 算术锁 | `SurfaceWarmupApproachLaw` 的**算术锁**。 |
| `app/src/test/java/com/spacetraveler/surface/gpu/SurfaceWarmupTriggerTest.kt` | surface · warmup · trigger · test · 规则锁 | `SurfaceWarmupTrigger` 的**规则锁**。 |
| `app/src/main/java/com/spacetraveler/frame/FrameBudgetGate.kt` | 忙帧让步, 预算闸, 节流失效, 单次耗时反推间隔, 三倍退避, 首帧放行, 帧时间累加, 强制到期 | 「重活」的预算闸：同时约束频率（最小间隔）与幅度（单次耗时 × 3 反推间隔），让"越慢越要重建"的自锁在机制上不可能发生（BUG-0349 / BUG-0355 同形态） |
| `app/src/main/java/com/spacetraveler/warp/DopplerColorTable.kt` | 多普勒色相, 一维查表, log D 等分, 513 节点, 近黑阈值不插值, 帧外预建, 等价于光谱积分 | 多普勒色相的 1 维查表（`log D` 等分 513 节点、存线性 rgb + 相对亮度）：把逐顶点 81 波段光谱积分换成表插值，`D < D*` 不跨阈值插值仍退兜底深红 |
| `app/src/test/java/com/spacetraveler/frame/FrameBudgetGateTest.kt` | 连续繁忙, 预算闸回归锁, 三倍退避, 自锁不可能, 非法帧时间, 强制到期, 重置 | 预算闸的纯状态机锁：首帧必放行、按帧时间到期、`3×` 成本退避、"171 ms × 10 帧最多执行 4 次"、非法成本/帧时间被忽略 |
| `app/src/test/java/com/spacetraveler/warp/DopplerColorTableTest.kt` | 色表等价性锁, 窄带外两级, 拐点窄带五级, 跨阈值不插值, 无位移逐位相同, 逐通道单调 | 1 维色表与现场积分的等价性锁（BUG-0355 的结构性修复）：全域对拍偏差、近黑阈值两侧各自取色、`D = 1` 逐位相同、超范围夹端点 |
| `app/src/main/java/com/spacetraveler/surface/ShipLamp.kt` | 载具灯, 照度, 船灯, 距离衰减, 背坡保底, 增益夹取, 夜间地形, 黑色剪影 | 载具照明灯（船体照向地表的灯）的照度模型：纯函数、无 SDK 类型 —— `1/(1+(d/600m)²)` 距离衰减 × `0.25+0.75·n·toLamp` 朝向系数 × 夹取后的增益；权威在 Kotlin，GLSL `tcShipLampAt` 是同公式第二份 |
| `app/src/test/java/com/spacetraveler/surface/ShipLampTest.kt` | 载具灯锁, 照度公式, 距离衰减, 背坡保底, 增益上限, NaN 防护 | 载具照明灯的公式锁 + 与 GLSL 常量的结构锁（600 m 衰减、0.25 背坡保底、0.45 产品增益、1.5 上限、非有限值按 0） |
| `app/src/main/java/com/spacetraveler/companion/adapter/CompanionAudio.kt` | 空间音源, 背部振翅, 头部鸟鸣, 头部教程语音, 距离衰减, FIXED 衰减模式, 距离增益写入, 静音模式, 素材 | 蜂鸟「啾啾」的空间音源：背部振翅循环（飞行时响、停歇时停，音量由 `CompanionVoice.wingHumVolume` 逐帧写入，平台衰减固定 `FIXED`，1 m 外由自己算成 0）+ 头部房间级鸟鸣（六条素材，静音模式下抑制） |
| `app/src/main/java/com/spacetraveler/companion/adapter/CompanionBubble.kt` | companion · bubble · 文本气泡 · 尖角朝鸟头 · 面朝玩家 · 秒后自动关 | 啾啾说话时的那块**文本气泡**（尖角朝鸟头、面朝玩家、10 秒后自动关）。 |
| `app/src/main/java/com/spacetraveler/companion/adapter/CompanionSystem.kt` | 逐帧推进, 召唤收起, 栖杆, 花, 手势落手, 绕指, 采食结算, 航点巡视, 耳到鸟背距离, 清手势窗, 回杆, 两声疑惑, 全局语音, 教程播放, 天文卡片静默展示 | 蜂鸟的**世界装配与逐帧推进**：召唤 / 收起、栖杆与花实体、落手 / 绕指、采食结算、航点巡视、每帧按"耳到鸟背"距离给振翅声定音量 |
| `app/src/main/java/com/spacetraveler/companion/adapter/CompanionRoom.kt` | 蜂鸟, RoomMesh, 房间扫描, 标定, 后台建图, 取消旧快照 | 在后台把最新房间扫描转换为避障格网，丢弃过期任务的结果。 |
| `app/src/main/java/com/spacetraveler/companion/adapter/PerchRig.kt` | 栖杆, 道具实体, 底座, 贴面, 抓握, 默认休息位, 杆顶 0.065 m | 停歇横杆的道具实体（啾啾的默认休息位）：加载 `props_perch_v1.glb`（重抽后实物 0.052×0.065×0.197 m，杆顶 y=0.065）、底座贴面与随抓握移动 |
| `app/src/main/java/com/spacetraveler/companion/adapter/StarNectarRig.kt` | 天星花蜜, 花实体, 花瓣花蕊, 凋谢, 底面吸附, 采空 | 天星花蜜的花实体：按给定底面生成，采空时只隐花瓣与花蕊（只剩茎与花托） |
| `app/src/main/java/com/spacetraveler/companion/CompanionBubbleText.kt` | companion · bubble · text · 文本气泡 · 啾啾 | 啾啾的**文本气泡**：内容排版与挂点（纯 Kotlin，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/companion/AstronomyCard.kt` | 天体资料, 锁定目标, 天文别名, 属性问句, 知识卡 | 整句匹配名称或锁定目标 |
| `app/src/main/java/com/spacetraveler/companion/AstronomyArchive.kt` | NASA, 国内备选, 北京天文馆, 国家天文台, 离线缓存 | 来源摘要获取与本机保存 |
| `app/src/main/java/com/spacetraveler/companion/adapter/LocalAstronomy.kt` | SQLite, knowledge.db, 离线天文文本包, 别名索引, SHA-256, 内置快照 | 后台只读查询本机资料包，歧义拒选，缺包走内置目录 |
| `app/src/main/java/com/spacetraveler/companion/adapter/AstronomyWindow.kt` | 天文卡片, 关闭, 多媒体浏览器, 本地署名 | 系统资料窗口、来源链接、离线提示 |
| `app/src/test/java/com/spacetraveler/companion/AstronomyArchiveTest.kt` | 天文来源, 超时, 主备切换 | 模拟请求验证缓存保留与来源顺序 |
| `app/src/main/java/com/spacetraveler/companion/IntentIndex.kt` | 稀疏向量, 倒排索引, 余弦相似度, 分差 | 按共享字符片段累加样本分数并拒绝歧义 |
| `app/src/main/java/com/spacetraveler/companion/CompanionTask.kt` | 过来, 20 秒, 伴飞, 手势切换, 指令续时 | 管理蜂鸟任务阶段及计时，伴飞、落手和绕指共享互动时间。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionGuide.kt` | 蜂鸟, 日常对话, 教程问答, 星图用法, 收起唱片, 否定句 | 分开匹配完整日常短句与教程问题，处理同义问法、否定和指令歧义。 |
| `app/src/main/java/com/spacetraveler/companion/ObjectQuestion.kt` | 蜂鸟, 指代问句, 眼前的东西, 锁定对象, 未命中 | 区分完整的指代提问与明确的天文查询，选择眼前物体或回退答复。 |
| `app/src/test/java/com/spacetraveler/companion/BirdInteractionTest.kt` | 唤醒名, 改名, 续时, 回杆 | 校验重复动作、时钟隔离与改名后的语音路由 |
| `app/src/test/java/com/spacetraveler/companion/LocalIntentTest.kt` | 口语改写, 否定, 冲突, 动作门控 | 校验五类动作与日常、教程和方向问答 |
| `app/src/test/java/com/spacetraveler/companion/CompanionGuideTest.kt` | 蜂鸟教程, 物体问法, 唱片关联, 练习提示, 预录音频, 收起门控, 日常对话, 未知问题 | 校验问题、语音文件和动作分流 |
| `app/src/main/java/com/spacetraveler/companion/SkyQuestion.kt` | 蜂鸟, 实时天文问答, 当前星系, 位置, 最近天体, 头显方向 | 解析完整问句并用飞船距离和视线选择资料卡 |
| `app/src/test/java/com/spacetraveler/companion/SkyQuestionTest.kt` | 蜂鸟, 最近行星, 方位问答 | 测试叫名、层级、四向、空目标与类别过滤 |
| `app/src/main/java/com/spacetraveler/companion/FlightAnnouncements.kt` | 飞行播报, 跃迁倒数, 到达停靠, 退入亚光速, 退入巡航 | 抵达后按实际退档播报一次，区分捕获、虚空退出与普通换档。 |
| `app/src/main/java/com/spacetraveler/companion/adapter/FlightVoice.kt` | 飞行语音, 全局播报, SoundPool, 数字 | 预载系统短音频并按事件切换单路播放 |
| `app/src/test/java/com/spacetraveler/companion/FlightAnnouncementsTest.kt` | 系统播报, 中继航点, 提前退出, 倒数 | 校验锁定、档位与跃迁时钟联动 |
| `app/src/main/java/com/spacetraveler/companion/CompanionCommand.kt` | companion · command · 意图 · 玩家 · 啾啾 · 自定义名拼音 · 同音变体 · 句首判据 · 只叫名字 · 回来 · 收起门控 · 完整请求 · 解析成 | 玩家对「啾啾」说的一句话，解析成**意图**（纯函数，零 SDK，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionHand.kt` | 绕指, 指尖跟随, 掌心朝上, 手背朝上, 落手 | 识别伸食指与手部摊平动作并计算蜂鸟绕行和落手目标。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionHunger.kt` | companion · hunger · 纯函数状态机 · 蜂鸟 · 啾啾 · 饥饿值 | 蜂鸟「啾啾」的饥饿值（**纯函数状态机**，零 SDK，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionOutcome.kt` | companion · outcome · 世界动作 · 一次 · 召唤 · 收起 | 一次**世界动作**的结果（召唤 / 收起 / 放花）。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionRoam.kt` | 巡视, 高度变化, 随机航点, 避障, 无地板回退 | 从房间几何或眼位附近选出可达航点，排除过近及重复目标。 |
| `app/src/main/java/com/spacetraveler/companion/CompanionVoice.kt` | companion · voice · 声音清单, 领域层, 零 SDK, 振翅距离门控, 1 米静音, 音量 0.16, smoothstep, 定时鸟鸣 | 蜂鸟能发出的声音清单（领域层，零 SDK）+ 振翅声的距离门控纯函数：耳到鸟背 0.45 m 内满量程、1.00 m 起一律 0（smoothstep 过渡），音量基数 0.16 |
| `app/src/main/java/com/spacetraveler/companion/CompanionUtterance.kt` | companion · utterance · 鸟的语言, 气泡台词, 有文本必有鸟叫, 拟声开头, 不回显玩家指令, 静音期不说话 | 啾啾**自己说的话**（脚本驱动的"鸟的语言"，纯 Kotlin）：11 句，`sound` 构造必填且拒绝振翅声 ⇒ "有文本必有鸟叫"由类型保证；反方向（鸟叫没有文本）成立 |
| `app/src/main/java/com/spacetraveler/companion/CompanionSpeech.kt` | companion · speech · 语音输入契约 · 零 SDK · 领域层接口 · 鸟在场才开麦 · 事件回调 · 落在 CompanionSystem.say | 语音输入的**领域层契约**（零 SDK，JVM 可测）：只认识"文本 / 错误 / 状态"事件，不认识 `SpeechRecognizer` / PPS；场景绑定开麦，释放停麦，收起保留教程，最终统一落到 `CompanionSystem.say(text)`，与 `bird say` 同一条解析器 |
| `app/src/main/java/com/spacetraveler/companion/adapter/MicrophoneAccess.kt` | companion · adapter · 麦克风权限 · 唯一入口 · RECORD_AUDIO · 请求码 · 先查再申请 · 不重复弹窗 | 麦克风权限的**唯一入口**（PPS 与系统两条 STT 通道共用）：先查 `granted` 再申请、单一请求码、弹窗结果不回本类只能轮询 —— 收成一个对象是为了不让两条通道各抄一份口径 |
| `app/src/main/java/com/spacetraveler/companion/adapter/PpsSpeechInput.kt` | companion · adapter · STT · PICO 平台服务 · platform-service-speech · 默认通道 · 真机实测 · pvr.app.id | **默认 STT 通道**：走 PICO PPS 语音识别（引擎在系统 Matrix 里），把麦克风语音变成文本；换掉系统 `SpeechRecognizer` 的依据是 2026-12-14 真机实测（系统通道在这台设备上 `ERROR_SERVER` 循环、停麦） |
| `app/src/main/java/com/spacetraveler/companion/adapter/SpeechEngineSwitch.kt` | companion · adapter · STT 通道切换 · 默认 PPS · 备选 SYSTEM · 组合根选实现 | STT 通道的**唯一选择点**：`SpeechEngine.PPS`（默认）/ `SYSTEM`（备选）；保留切换的理由是"换一台系统自带合格识别服务的设备时能直接切"，不让上层出现 `if (engine)` |
| `app/src/main/java/com/spacetraveler/companion/adapter/SystemSpeechInput.kt` | companion · adapter · android.speech · SpeechRecognizer · 非主路径 · ASRModuleForDSP · INVALID · 真机取证 | 用系统 `RecognitionService`（`android.speech.SpeechRecognizer`）做 STT 的**备选实现**；类注释记录 2026-12-14 真机取证：Qualcomm 的 `ASRModuleForDSP` 要 DSP 模型文件、标准 intent 拿不到 ⇒ `ServiceSpecificException: INVALID`，故它不是主路径 |
| `app/src/test/java/com/spacetraveler/companion/CompanionSpeechPolicyTest.kt` | companion · speech · test · 半句话不进解析器 · 同一句不执行两次 · 标点归一 · 真机与注入同一张词表 | 语音链的 JVM 锁：局部结果不驱动行为、同一句重报必须被策略层丢掉（否则"啾啾，过来"会让鸟飞两趟）、识别器原文带标点也能落到词表上 |
| `app/src/main/java/com/spacetraveler/store/adapter/StoreRepository.kt` | store · repository · 装配层 · 商城状态 · 装载 · 落盘 | 商城状态的**装配层**：装载 / 落盘 / 变更通知（本包唯一碰 Android 的地方）。 |
| `app/src/main/java/com/spacetraveler/store/StoreCardDiagram.kt` | 天体收藏卡, 母星, 卫星, 局部轨道, 点击范围 | 为商城行星系结构图和点选提供统一的行星与卫星几何。 |
| `app/src/main/java/com/spacetraveler/store/StoreCatalog.kt` | store · catalog · 两大类 · 商城商品 | 商城商品的**两大类**（需求 2026-12-11 第 1 条）。 |
| `app/src/main/java/com/spacetraveler/store/StoreContracts.kt` | store · contracts · 可收藏天体 · 收藏天体 | 商城里的一颗**可收藏天体**（天体收藏卡的系统显示屏）。 |
| `app/src/main/java/com/spacetraveler/store/StoreState.kt` | store · state · 买了什么、装了什么 · 唯一写者 | 玩家的商城持有状态：**买了什么、装了什么**（唯一写者）。 |
| `app/src/main/java/com/spacetraveler/store/StoreStateCodec.kt` | store · state · codec · 纯函数, 版本行, owned 行, equipped 行, 坏条丢弃 | 商城持有状态的落盘编解码（纯函数，`v1` + `owned=` / `equipped=` 按行文本，坏条目只丢那一条） |
| `app/src/main/java/com/spacetraveler/store/ui/StoreAppScreen.kt` | store · app · screen · 平板 · 商城 | 平板「商城」页（需求 2026-12-11 第 1–8 条）。 |
| `app/src/main/java/com/spacetraveler/tablet/StoreHost.kt` | store · host · 世界接线 · 商城 · 取出 · 收起 | 商城的**世界接线**（取出 / 收起 / 使用；需求 2026-12-11）。 |
| `app/src/main/java/com/spacetraveler/tablet/TabletDeployFrameHost.kt` | 平板摆放帧, 召唤物落点, 商城取出, 现读不缓存, 背板实体 | 读平板**摆放帧**（中心 + 朝玩家方向）的宿主句柄：召唤物落在平板旁边而不是地板上（2026-12-11 口径）；每次现读，不缓存位置与朝向。 |
| `app/src/main/java/com/spacetraveler/placement/StoreDeployAnchor.kt` | 平板两侧, 商城, 召唤物, 栖杆, 唱片机 | 平板水平局部轴，左唱片机、右栖杆，花与栖杆前后错开。 |
| `app/src/main/java/com/spacetraveler/placement/CabinPoseArchive.kt` | 头显相对位姿, 飞控召回, 存档, 收起 | 冻结最后一次摆放相对位姿，重复召回不作为编辑。 |
| `app/src/test/java/com/spacetraveler/placement/StoreDeployAnchorTest.kt` | 平板旁边落点, 同高度, 不重叠, 横向槽位, 前拉, 朝向水平化 | `StoreDeployLayout.anchorOf` 的 JVM 锁：三格互不重叠、与平板同高、平板拧歪时不跟着倾斜。 |
| `app/src/test/java/com/spacetraveler/placement/CabinPoseArchiveTest.kt` | 座舱, 相对位姿, 存档恢复, 收起 | 验证保存与恢复相对位姿时能区分已收起和无存档的物品。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionBubbleTextTest.kt` | companion · bubble · text · test | 文本气泡的排版与挂点（`CompanionBubbleText` / `CompanionBubblePlacemen… |
| `app/src/test/java/com/spacetraveler/companion/CompanionHandTest.kt` | companion · hand · test | 蜂鸟的两种玩家手势（`CompanionHand.kt`）。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionHungerTest.kt` | companion · hunger · test | 饥饿值与花蜜池的口径锁（需求 2026-12-11 第 b / 8 条）。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionRoamTest.kt` | companion · roam · test · 房间水平面几何 | 房间水平面几何（`CompanionRoam`）的 JVM 用例。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionAirspaceTest.kt` | 蜂鸟, 网格避障测试, 飞行路径, 伴飞, 巡视高度, 船内栖点 | 校验网格阻挡、绕飞、无网格回退、巡视变化及三种船内落点。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionVoiceTest.kt` | companion · voice · test · 蜂鸟发声规 | 蜂鸟发声规则的 JVM 锁（`CompanionVoice`）。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionUtteranceTest.kt` | companion · utterance · test · 有文本必有鸟叫, 不是玩家指令 | 「鸟的语言」的 JVM 锁（`CompanionUtterance`）：每条必有非振翅伴音、以「啾」开头、不被气泡截断、不会被 `CompanionCommand` 解析成玩家指令 |
| `app/src/test/java/com/spacetraveler/store/StoreCardDiagramTest.kt` | 收藏卡, 结构图, 中心命中, 像素映射, 最近目标 | 检查中心天体与轨道目标的坐标和点选命中。 |
| `app/src/test/java/com/spacetraveler/store/StoreStateCodecTest.kt` | store · state · codec · test | 商城状态的落盘格式（`store.txt`）。 |
| `app/src/test/java/com/spacetraveler/store/StoreStateTest.kt` | store · state · test | 商城持有状态的规则（需求 2026-12-11 第 4、5、6 条）。 |
| `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyClusterMesh.kt` | 星系团, 过站, 成员贴片, 角径补偿 | 构建团成员的贴片网格，按过站角径补偿成员尺寸。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxyClusterApproachLayout.kt` | 星系团, 光点, 星系贴片, 5 度全角锥, 终态角径, 四层成员 | 团的成员布局：四层光点 + 只有前方 5 度全角锥内的小星系贴片，尺寸按终态角径反推。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyClusterApproachLayoutTest.kt` | 布局锁, 终态角径, 5 度锥, 光点压倒贴片, 天文尺度 | 星系团整团放大与天文尺度的布局锁：角径、5 度视锥、光点数量、半径带。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxyClusterMeshTest.kt` | 网格锁, 四边形, UV 图集格, 转角, 包围盒 | 星系团成员贴片网格的回归锁：每片四顶点六索引、正方形不被转角拉歪、UV 落在图集格内。 |
| `app/src/main/java/com/spacetraveler/musicbox/geometry/UnitSphereGeometry.kt` | 单位球, 绕序, 朝外, 逆时针, UV 极点, 纯函数, 可 JVM 测, 缩略与放大共用 | 单位 UV 球的顶点 / 三角形索引生成（纯函数）：绕序按"几何法线朝球外"推导，KDoc 写明 `PortholeSpace` 的反证与 UV 极点约定。 |
| `app/src/main/java/com/spacetraveler/musicbox/grab/RecordPick.kt` | 点选, 命中半径, 最近者, 排除焦点, 掐捏, 握拳搬移 | 计算缩略球的命中范围和最近目标，按制片资格给出接受的手势。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/PlaybackSpin.kt` | 自转相位, 起始角, 音频进度, 选中冻结, 空闲自转 | 按曲目起始相位和进度求出绝对自转角，处理待机与冻结。 |
| `app/src/test/java/com/spacetraveler/musicbox/geometry/UnitSphereGeometryTest.kt` | 绕序锁, 法线与质心同向, 索引越界, UV 极点, 看见内壁 | 单位球绕序的回归锁（BUG-0363「天体模型看见内壁」）：逐三角形判正面朝外。 |
| `app/src/test/java/com/spacetraveler/musicbox/grab/RecordPickTest.kt` | 球心命中, 掐捏选片, 握拳搬移, 排除焦点, 半径下限 | 对比普通唱片和特殊天体的手势分配，验证最近目标与命中边界。 |
| `app/src/test/java/com/spacetraveler/musicbox/playback/PlaybackSpinTest.kt` | 自转锁, 空闲推进, 音频驱动, 没出声退回空闲, 被抓与武装暂停 | 自转决策的回归锁（设计 `docs/design/celestial-music-box.md` §8.5）：六种输入组合各一条断言。 |
| `app/src/main/java/com/spacetraveler/musicbox/geometry/SphericalBandGeometry.kt` | 球面带, 极角区间, 表面抬升, 绕序朝外, 2厘米弧宽转角宽, 平面环反证 | 球面带的顶点 / 三角形生成（纯函数）：按两条边界纬线生成，位置乘表面抬升系数，法线与绕序与单位球一致；KDoc 写明"平面环在极区必然斜切"的反证。 |
| `app/src/test/java/com/spacetraveler/musicbox/geometry/SphericalBandGeometryTest.kt` | 顶点半径恒为1.004, 不嵌进球体, 三角形朝外, 带宽角宽, UV 北到南 | 球面带回归锁：任一顶点半径恒等于表面抬升系数、三角形朝外、带宽与请求角宽一致、UV 从北缘到南缘。 |
| `app/src/main/java/com/spacetraveler/gesture/GestureKind.kt` | 手势种类, 一只手一种状态, 掐捏优先于握拳, 能力表, 张掌不分配 | 会被分配到物体的手势种类 + 一只手唯一状态的解析（优先级：掐捏 > 指向 > 握拳）。 |
| `app/src/main/java/com/spacetraveler/gesture/GestureRouting.kt` | 手势分配, 目标能力过滤, 广相位不开方, 单遍最近, 锁存连续性, 评估计数 | 手势 → 目标的唯一分配器：能力过滤 → 广相位（平方距离）→ 单遍最近，并回报评估 / 跳过计数。 |
| `app/src/main/java/com/spacetraveler/gesture/HandGestureLatch.kt` | 目标锁存, 手势变化才换目标, 失效不改抓, 掐捏后抑制握拳, 每手一份 | 单手手势 / 目标锁存状态机：手势不变时目标不变，目标失效就放掉且本手势内不再抓第二件。 |
| `app/src/main/java/com/spacetraveler/gesture/HandPinchSignal.kt` | 捏合信号, 平台pinchValue, 指尖几何, 掌宽归一化, 手柄握持不当捏合 | 把平台捏合强度与几何（指尖距 / 掌宽）收进一个不可变快照，判定层不必到处区分来源。 |
| `app/src/main/java/com/spacetraveler/gesture/PinchHold.kt` | 双阈值滞回, 0.80进0.60出, 几何0.45和0.62, 丢帧容忍200和300毫秒, 只在翻转时产生边沿 | 捏合的持续状态（每只手一份）：进入与释放用两档阈值，跟踪短暂丢失时保留持有，避免手指抖动逐帧掉。 |
| `app/src/test/java/com/spacetraveler/gesture/GestureKindTest.kt` | 单手唯一状态, 掐捏优先, 张掌不分配, 剑指不分配, 手势映射 | 口径锁：一只手同一时刻只有一种状态，优先级「掐捏 > 指向 > 握拳」。 |
| `app/src/test/java/com/spacetraveler/gesture/GestureRoutingTest.kt` | 最近者, 能力过滤, 锁存连续性, 广相位剔除, 同间隙按 id, 评估数不随物体数增长 | 分配层决策表：能力过滤 / 锁存优先 / 广相位跳过 / +200 个远处目标时评估数仍为 2。 |
| `app/src/test/java/com/spacetraveler/gesture/HandGestureLatchTest.kt` | 锁存, 手势变化才换目标, 失效不改抓, 掐捏后抑制握拳, 两只手互不影响 | 单手状态机口径锁：手势不变时目标不变、放掉后本手势内不再抓第二件、掐捏后 0.25 s 抑制握拳。 |
| `app/src/test/java/com/spacetraveler/gesture/PinchHoldTest.kt` | 双阈值, 滞回不抖, 丢帧容忍, 未持有200毫秒, 已持有300毫秒, 平局保持 | 捏合持续状态的回归锁：进入 / 释放两档阈值、跟踪丢失宽限、只在翻转时产生边沿。 |
| `app/src/main/java/com/spacetraveler/gaze/adapter/EyeTrackingSource.kt` | eye · tracking · source · 眼球注视射线 · 适配层 · 包里唯一 | 眼球注视射线**的适配层（`gaze` 包里唯一 import `com.pico.spatial.tracking.… |
| `app/src/main/java/com/spacetraveler/gaze/EyeGaze.kt` | eye · gaze · 带平台时间戳 · 一次眼追样本 | 一次眼追样本（**带平台时间戳**）。 |
| `app/src/main/java/com/spacetraveler/gaze/GazePipeline.kt` | gaze · pipeline · 整条合成链 · 眼追 · 指向射线 · 稳定器 | 眼追 → 指向射线的**整条合成链**（稳定器 + 起点选择 + 退化边沿）。 |
| `app/src/main/java/com/spacetraveler/gaze/GazeStability.kt` | gaze · stability · 射线起点选择 · 纯函数 | 眼追方向的稳定器**与**射线起点选择**（纯函数，零 SDK，JVM 可测）。 |
| `app/src/main/java/com/spacetraveler/gesture/GripHold.kt` | 握拳, 过渡手形, 丢帧宽限, 防掉抓 | 强拳形刷新保持时间，短时半拳续握，持续非拳或持续缺帧自动退出。 |
| `app/src/main/java/com/spacetraveler/hud/HudEyeTrace.kt` | hud · eye · trace · 节流器 · 眼手协同读数 | 眼手协同读数的**节流器**（H1）。 |
| `app/src/main/java/com/spacetraveler/interaction/InteractionFrame.kt` | interaction · frame | 本帧指向射线来自哪一路输入。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SkinLibrary.kt` | 程序贴图, 开场清理, 备用内存 | 进程级仓库，连接锁定位置、图集配方、压力通知与低优先级备份线程。 |
| `app/src/main/java/com/spacetraveler/surface/adapter/BodySkinAtlasAdapter.kt` | body · skin · atlas · adapter · 按天体缓存 · 平台贴图 · 后台烘焙 · ST-BodySkin · 图集版本号 · versionOf · 主线程零烘 · cachedTextureOf · cachedEquirectOf · BUG-0377 | [BodySkinAtlas] → 平台贴图，并**按天体缓存**；主线程只取已烘好的，未命中排后台烘焙并返回 null（真机单张 19 170 ms，BUG-0377） |
| `app/src/main/java/com/spacetraveler/surface/SkinPixelStore.kt` | 热度表, 内存常驻, 磁盘备份, 重建成本, 低热淘汰, 母星系 | 先交付再异步备份，按热度和替换成本管理像素仓与启动清理。 |
| `app/src/main/java/com/spacetraveler/surface/PixelCacheBudget.kt` | 内存压力, 像素, VmSwap, 驻留上限 | 根据托管堆与换出量收缩已备份像素的驻留上限，持续低压后逐级恢复。 |
| `app/src/main/java/com/spacetraveler/surface/SkinHeatSnapshot.kt` | 热度快照, 分钟备份, CRC | 校验并原子替换热度快照，磁盘成员由实际文件恢复。 |
| `app/src/main/java/com/spacetraveler/surface/BodySkinAtlas.kt` | body · skin · atlas · 远景皮肤图集 · 一颗天体 · 像素, 体固采样, 高清对齐, 原点正Z | 一颗天体的**远景皮肤图集**：立方球六面横向拼接的 ARGB 像素。v2 经纬图与高清球冠及着色器坐标对齐。 |
| `app/src/main/java/com/spacetraveler/surface/CubeSphereAtlas.kt` | cube · sphere · atlas · 六面图集 · 立方球 · 坐标换算 | 立方球**六面图集**的坐标换算（纯函数，不 import 平台 SDK）。 |
| `app/src/test/java/com/spacetraveler/debug/command/BodySkinAtlasParseTest.kt` | body · skin · atlas · parse · test · 解析 | `skin atlas on|off|status` 的解析（P1 原型，2026-12-11）。 |
| `app/src/test/java/com/spacetraveler/gaze/EyeRaySourceTest.kt` | eye · ray · source · test · gaze · 局部到世界 | 眼追射线的**方向约定锁**：`EyePose.rotation` 是"局部 → 世界"，注视方向取局部 **−Z**（写反了画面不报错，只是高亮跑到身后）。 |
| `app/src/test/java/com/spacetraveler/gaze/EyeRayUsableTest.kt` | eye · ray · usable · test · gaze · 占位零值 · 可用性 | 眼追位姿的**可用判据锁**：全零占位位姿 / 零向量 / NaN 拒绝，正常位姿放行，容差毫米级（站在 Stage 原点附近不能被误杀）。 |
| `app/src/test/java/com/spacetraveler/gaze/GazeStabilityTest.kt` | gaze · stability · test · 中值窗口 · 扫视 · 退化 | 眼追方向稳定器的纯函数锁：单帧尖峰压掉、连续两帧同向跟扫视、每帧交替判退化退回朝向、恢复不抖。 |
| `app/src/test/java/com/spacetraveler/gesture/GripHoldTest.kt` | grip · hold · test · 口径锁 · 同一套双阈值滞回 · 丢帧容忍 | [GripHold] 的口径锁：**与 [PinchHold] 同一套双阈值滞回 + 丢帧容忍**。 |
| `app/src/test/java/com/spacetraveler/surface/SkinPixelStoreTest.kt` | 先用后存, 满盘, 断电恢复, 程序行星 | 覆盖磁盘阻塞、内存回收、冷热竞争、分钟恢复和逐像素回读。 |
| `app/src/test/java/com/spacetraveler/surface/BodySkinAtlasBakeTest.kt` | body · skin · atlas · bake · test · 原型 | 天体远景图集的烘焙（P1 原型，2026-12-11）。 |
| `app/src/test/java/com/spacetraveler/surface/CubeSphereAtlasTest.kt` | cube · sphere · atlas · test · 原型 · surface | 立方球六面图集的坐标换算（P1 原型，2026-12-11）。 |
| `app/src/main/java/com/spacetraveler/musicbox/playback/PlayheadMath.kt` | 铃铛, 固定起点, 正向自转, 绿色进度弧, 经度环绕 | 用铃铛落点和音频进度算弧段两端，前沿沿天体自转方向延伸。 |
| `app/src/main/java/com/spacetraveler/tablet/GrabOwnerSnapshot.kt` | 抓握 · 唯一持有者 · 帧首快照 · ownerPartId · 单手一件 · BUG-0329 | 本帧跨模块唯一抓握持有者的固定快照：帧首写一次、六个抓握模块帧内共读，实现"已有持有者时只许保持、不许起抓"。 |
| `app/src/test/java/com/spacetraveler/interaction/GrabHoldTest.kt` | 抓握锁 · ownerPartId · 单手一件 · 句柄保持 · 快速拖动不掉 · BUG-0329 · BUG-0370 | 抓握互斥与句柄保持的回归锁：他人持有时不得起抓、蓄力被撤销、几何丢失不释放、自己持有不阻塞自己。 |
| `app/src/test/java/com/spacetraveler/musicbox/playback/PlayheadMathTest.kt` | 铃铛, 进度条, 拖动比例, 正反向限位, 固定起点 | 验证绿色弧段绕零点的方向、水平拖动投影及两端限位。 |
| `app/src/test/java/com/spacetraveler/musicbox/playback/PlaybackSessionTest.kt` | 状态机锁 · 放上带两秒起播 · 捏起取消起播 · 取消切歌 · 自动切歌移铃铛 · 回北极 | 播放状态机的回归锁（需求 2026-12-12 §4/§6）：只锁状态迁移，落盘副作用在宿主。 |
| `app/src/main/java/com/spacetraveler/porthole/SkyLayerScale.kt` | 天空层缩放 · 天球 · 泡在地形里 · 轨道线穿过地面 · 等比缩放 · 迟建实体 | 把顶点烘在半径上的全部天空层（银河带 / 星点 / 深空 / 圆面 / 逃逸圈 / 视界线 / 轨道线组 / 闪光壳）等比缩放到天球半径，贴地时推到地形之外；迟建实体在挂上那一刻补缩放。 |
| `app/src/main/java/com/spacetraveler/navigation/HeadingFrameBridge.kt` | 船头换算, 姿态口径, SKY, BODY, 系内局部, 天体固定系, 天球系, 正对天体却远离, BUG-0375 | 统一局部船头与姿态双向换基；`inFrame` 保持同一物理朝向、模型标定、速度和位置。 |
| `app/src/main/java/com/spacetraveler/tablet/SurfaceHeadingFrameHost.kt` | 航向口径宿主, 体固姿态, 天球姿态, NAV-FRAME, 船头·外法线, 画面船头, 旧停靠档, 天地倒置 | 按同帧姿态和主星方向换基，对账积分与画面；仅在停靠读档时根据摆平约束判别旧体固轴。 |
| `app/src/test/java/com/spacetraveler/navigation/HeadingFrameBridgeTest.kt` | 地形态直通, 飞行态等值, 真机向量重放, CDLOD 反号, 正反推, 极向到站, 标定滚转, 旧停靠档, 歧义保留 SKY, 零向量兜底 | 验证画面与积分方向一致，换系、旧停靠档读取及再次保存保持三轴和船位连续。 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/CdlodShaderBench.kt` | cdlod · shader · bench · 冷编 + 帧时 · 取证 · 顶点噪声 | R0 取证 V3+V4：CDLOD 顶点噪声（18 octave）与片元 dFdx 法线的**冷编 + 帧时**探针（`surface cdlod cold|frame|off`）。 |
| `app/src/main/java/com/spacetraveler/debug/probe/surface/InstanceCustomDataProbe.kt` | R0 · 实例位移 · 红绿蓝方块 · 彩块遮挡 · 顶点着色器 · instancecustomdata | 默认关闭的对照探针，验证顶点着色器可读取逐实例数据并驱动几何偏移。 |
| `app/src/main/java/com/spacetraveler/celestial/noise/TcHashU32.kt` | hash · u32 · Float32 位对位 · 位整数哈希 · 三线性值噪声 · 脊状噪声 | 32 位整数哈希 + 三线性值噪声 + 3-octave fBm / 脊状噪声（**Float32 位对位**，纯函数… |
| `app/src/main/java/com/spacetraveler/surface/cdlod/adapter/CdlodSurfaceRig.kt` | CDLOD · 9×9 共享网格 · 浮动原点 · 格点折叠 · 地貌端口 · 地球 DEM · 实例增删 · 接管失败 · 参数帧 · 共享材质重绑 · terrain draw | 按需提交实例、材质和根变换，分开控制画面交接与调试显隐。 |
| `app/src/main/java/com/spacetraveler/surface/cdlod/CdlodHeight.kt` | CDLOD · CdlodView · 选级相机 · 离地高度 · 显示压缩 · 地平距 · 轨道线穿地 · CPU 参考 | 提供顶点高度的 CPU 参考、物理选级相机和独立显示比例。 |
| `app/src/main/java/com/spacetraveler/surface/cdlod/CdlodInstanceStreamer.kt` | CDLOD · 体固相机 · 选级 · 实例描述 · 驻留 · 静止复用 · 停靠尾差 · 提交失败重试 | 将四叉树叶转换为实例描述，仅在提交成功后记住可复用的位置。 |
| `app/src/main/java/com/spacetraveler/surface/cdlod/CdlodNodeSelector.kt` | CDLOD · 四叉树 · 节点选择 · 天底 · 块内最近点 · 贴地细分 | 按视点到球面块的距离选择活动叶节点，天底落在块内时计入内部最近点。 |
| `app/src/main/java/com/spacetraveler/surface/cdlod/CdlodSharedGrid.kt` | cdlod · shared · grid · 共享网格 · 纯函数 · 平台 | CDLOD **共享网格**（纯函数，不 import 平台 SDK，JVM 可测）。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodHeightTest.kt` | cdlod · height · test · 顶点段高度函数 · 参考 · 测试 | CDLOD 顶点段高度函数的 CPU 参考（[CdlodHeight]）测试（R2 的 JVM 侧）。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodInstanceCountProbeTest.kt` | cdlod · instance · count · probe · test · 调参 | 临时探针（R1-E 调参用）：量化各高度下 CDLOD 选出的实例数，对照设计目标 ~150。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodInstanceStreamerTest.kt` | cdlod · instance · streamer · test · 单一树 · surface | CDLOD 单一树 runner 纯逻辑的测试（R1-D）。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodResidencyTest.kt` | 停靠帧率 · 静止重选 · 浮点尾差 · 起飞解锁 · 跨面 · 部分提交 · 海岸线 · 坡度采样 | 验证静止复用、移动重选、失败重试和水面跳过邻点的前提。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodNodeSelectorTest.kt` | CDLOD · 选级 · 高山 · 干盆地 · 天底 · 贴地最细层 · 深度排序 · morph | 检验不同接触面高度下的细分、过渡和显示距离。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodSharedGridTest.kt` | cdlod · shared · grid · test · 共享网格 · surface | 共享网格与 morph 投影的纯函数测试。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodVertexShaderParityTest.kt` | CDLOD · 着色器 · 位对位 · 振幅频率 · 混洗常量 · DEM 行序 · 地貌 · 海面接触 · 高空透星 · 格号精度 | 对照 CPU 高程契约和着色器源码，检查逐频带参数、海陆位移、地貌公式与共享格点的坐标往返。 |
| `app/src/main/java/com/spacetraveler/debug/immersive/ImmersiveCaptureRig.kt` | omni · 全沉浸 · 取证 · 球形穹顶 · portal · 宇宙世界 · 忽略房间 | 全沉浸取证穹顶：包住玩家的球形 Portal 窗面，窗内渲染宇宙世界，一条指令忽略房间环境（真机截图取证用） |
| `app/src/main/java/com/spacetraveler/debug/immersive/OmniCaptureHost.kt` | omni · 全沉浸 · 取证 · 生命周期 · 回调注入 · 房间环境 · 句柄 | 全沉浸取证的状态编排句柄：`setEnabled(on/off)` 建 / 拆球形 Portal 穹顶，房间环境（遮挡体 + 三件套）收起 / 恢复以 `onEnter` / `onExit` 回调注入，不反向依赖 `tablet` 包 |
| `app/src/main/java/com/spacetraveler/surface/cdlod/CdlodBandBudget.kt` | CDLOD · 频带预算 · maxBand · 奈奎斯特 · 顶点间距 · 距离决定 octave · 混叠 · 跨块接缝 | 按逐顶点球面距离给出几何频带上限的 CPU 参考，避免同一共享边因节点层级不同而产生高度差。 |
| `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodBandBudgetTest.kt` | cdlod · band · budget · test · maxBand · 奈奎斯特 · 单调 · L18 · 频带预算 | [CdlodBandBudget] 的 JVM 测试：锁范围 ∈[0,11]、level 单调不减、奈奎斯特判据逐位一致、最粗 L0 只留大陆段、最细 L18 裁掉亚奈奎斯特土埂段（9×9 网格后 maxBand=9）。 |
| `app/src/main/java/com/spacetraveler/navsphere/NavDetourReadout.kt` | 虚拟目标 · 虚线圆环 · 绕行 · 出现消失日志 · nav status · P12 探针 · 只打变化 | 虚拟目标的**读数与日志宿主**：`note` 只在标签变化时打"出现 / 消失"一行，`statusText` 给 `nav status` 末尾那段，`probeLine` 给 P12 探针；三者读同一份"上一帧交给渲染的"数据，避免日志与读数各说各话。`navDetourWaypointOf` 定死优先级（出航绕行 > 背面落点门） |
| `app/src/main/java/com/spacetraveler/navsphere/NavDetourSources.kt` | 绕行方向 · 数据源 · 出航绕行 · 背面落点门 · 优先级 · 清空 | 本帧两处绕行方向的持有者（自动驾驶写、导航球读）：`departureDirectionSky` / `waypointDirectionSky` 与 `waypoint()` 的取舍规则，把组合根原来的两个 `private var` 收成一个句柄 |
| `app/src/test/java/com/spacetraveler/navsphere/NavDetourReadoutTest.kt` | 优先级 · 只打变化 · 同源读数 · 角距 · 无真目标 · 破折号 | 锁三条判据：两路都有时出航优先、同一段绕行只打一行日志、状态行与探针都读上一帧那份且角距按几何给 |
| `app/src/main/java/com/spacetraveler/companion/adapter/PpsLogBridge.kt` | PPS 日志桥, IMatrixSdkLogBridge, enableLog, getConfig onFailure 不回调, pvr.app.id 读数, 诊断构建才装 | PPS SDK **自带日志的接线**：SDK 向 Matrix 要 asr 配置失败时**只写自己的 MLog、不回调上层**，而 MLog 两处落点默认都关 ⇒ 装上日志桥后失败原因才会以 `PPS-SDK:` 行出现在项目日志串里；顺带每次进程启动打一行清单 `pvr.app.id` 读数 |
| `app/src/main/java/com/spacetraveler/tablet/HudUploadOrder.kt` | HUD 贴图换绑, 每帧一张, 展开中的优先, 收起态也要有机会, 纯函数 | HUD 面板贴图换绑的**排队顺序**：一帧只有一张换绑额度（四张同帧 320 ms），这一张先给正在展开的面板，收起态的预烘焙图排在后面但不许丢 |
| `app/src/main/java/com/spacetraveler/tablet/CabinLayoutSession.kt` | 舱内布局, 房间存档, 飞控三件套, gearOffsets | 恢复固定物件的房间坐标并按新头姿还原驾驶组件。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinLessons.kt` | 进舱, 发现式教程, 首用, 重听, 语音打断, 存档 | 接收座舱中的实际使用事件，调度讲解和问答并记录展示过的课程。 |
| `app/src/main/java/com/spacetraveler/tablet/CabinObjectFocus.kt` | 眼追, 头向回退, 物体识别, 四屏, 近处遮挡 | 在提问帧收集已显示物体的真实范围，选择稳定视线首先碰到的教学对象。 |
| `app/src/test/java/com/spacetraveler/tablet/HudUploadOrderTest.kt` | 展开优先, 不丢收起态, 每槽一次, 无优先级不重排 | 换绑顺序的 JVM 锁：锁的是「展开优先 + 不许丢候选」这条设计口径，不是某次实测数值 |
| `app/src/test/java/com/spacetraveler/tablet/ViewRecenterResetTest.kt` | 长按 Home, 回正, 视线, 锚点 | 验证半米偏移、视线归一化和零向量退化。 |
| `app/src/test/java/com/spacetraveler/companion/CompanionCommandTest.kt` | 同音容错, 名字变体, 句首判据, 回去, 只叫名字, 两声疑惑, 词表锁 | 「同音容错 + 回去 + 只叫名字」的 JVM 锁：名字每个变体都能驱动「过来」、真机误识别句（舅舅，过来！）可解析、指令近音词命中、名字嵌句中不执行（需求 2026-12-14） |
| `app/src/main/java/com/spacetraveler/musicbox/orbit/OrbitSnapshot.kt` | 唱片上轨, 轨道存档, 相位 | 编解码相对乐器的已放置唱片轨道 |
| `app/src/main/java/com/spacetraveler/window/render/SnapGuides.kt` | 舷窗吸附, 网格线, 扫描面 | 生成吸附网格并在抓握时更新引导面 |
| `app/src/test/java/com/spacetraveler/browser/BrowserNavigationUiTest.kt` | 浏览器, 历史记录, 末次地址 | 验证浏览导航使用引擎历史并保留末次位置 |
| `app/src/test/java/com/spacetraveler/surface/AppearanceCapTest.kt` | 覆盖角, 滞回, 接缝 | 验证地表覆盖范围、轴对齐和环形纹理接缝 |
| `app/src/test/java/com/spacetraveler/window/session/EditPlaneTest.kt` | 舷窗编辑, 联动, 吸附引导 | 验证多窗编辑事务、冲突检查和抓握释放 |
| `app/src/test/java/com/spacetraveler/window/session/PortholePlacementTest.kt` | 舷窗恢复, 临时平面, 墙面投影, 避让 | 验证恢复时的舷窗投影和避让，并排除把临时平面当墙面的情况。 |
| `app/src/test/java/com/spacetraveler/window/session/PortholeWallResnapTest.kt` | 舷窗吸附, 边距, 重叠挤出 | 测试独立吸附算法和分离距离。 |
| `app/src/test/java/com/spacetraveler/browser/SmbShareEnumeratorTest.kt` | SMB, 共享列表, 分页, 解析校验 | 验证共享目录列表的读取、分页与无效响应处理。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ChartFlightMap.kt` | 星图, 飞行目标, 父链, 行星系, 轨道, 天体类型, 颜色, 着陆气候, 原始槽位, 外观种子 | 将星图路径映射到飞行目标，按所属行星系和天体 ID 取位置与外观。传递飞行目标的天体尺度和外观身份。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/ChartRoute.kt` | chart · route · starmap | 组合根提供只读快照和编辑意图，星图不持有可独立演进的航线。 |
| `app/src/main/java/com/spacetraveler/tablet/FlightRoute.kt` | flight · route · 航线首站 · 准星 · 瞄准预览 · 星系间航段 · 终点停车 | 区分驾驶页航点和瞄准预览，生成启动航线，管理跨星系航段的锁定、推力与终点停车。 |
| `app/src/main/java/com/spacetraveler/tablet/TargetProjection.kt` | target · projection · tablet | 距离文本与模型共用身份。 |
| `app/src/main/java/com/spacetraveler/starmap/adapter/SkySearchController.kt` | 星图, 搜索框, 查询, 选中状态 | 两个星图入口共用查询和选中状态，输入或数据变化后更新结果。 |
| `app/src/main/java/com/spacetraveler/starmap/SkyPositions.kt` | 天体方位, 距离, 宿主, 系外行星 | 读取天体观测方向与航行距离，系外行星沿用宿主系统入口。 |
| `app/src/main/java/com/spacetraveler/starmap/SkySearchIndex.kt` | 资料 UID, 飞控 ID, 搜索, 天体编号 | 搜索资料卡并核对飞行目标，区分显示序号与路径编号。 |
| `app/src/test/java/com/spacetraveler/browser/SmbBrowseLocationTest.kt` | SMB, 共享目录, 主机根目录, 导航测试 | 验证从主机根目录进入共享目录及固定根目录的路径保持。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ChartSearchPage.kt` | 星图搜索, HUD, 命中对象, 资料摘要 | 汇集当前帧的查询、搜索结果、锁定目标和反馈。 |
| `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/panel/ChartInputStrip.kt` | 星图搜索输入框, 长条面板, 平台文本框, 中文组合, 键盘连接 | 星图 HUD 的搜索输入条：通过 AttachmentPanelComponent 挂载平台文本框，托管文字、光标、中文组合与键盘连接，并把查询和提交交给 SkySearchController。 |
| `app/src/main/java/com/spacetraveler/tablet/help/HelpManual.kt` | 操作说明, manual.json, 帮助页, 速查表, 插图按需解码 | 从 assets/help/manual.json 解码「操作说明」页的章节、手势、步骤与链接数据，并按需加载插图供平板帮助页展示。 |
| `app/src/main/java/com/spacetraveler/tablet/ViewRecenterReset.kt` | 长按 Home, 回正, 视线, 锚点 | 飞船锚点模型放在头显正前方半米。 |
| `app/src/main/java/com/spacetraveler/hud/HudPointerSelection.kt` | 眼追优先级, HUD射线, 手柄来源 | 命中、光标和诊断共用同一次输入来源选择。 |
| `app/src/main/java/com/spacetraveler/platform/PermissionQueue.kt` | 权限申请, 主线程队列, 取消回调 | 管理权限请求入队、取出和完成。 |
| `app/src/main/java/com/spacetraveler/platform/PanelMediaRequest.kt` | 媒体读取权限, 面板请求, 无启动宿主 | 在启动宿主缺失时，从用户实际点击的面板申请媒体读取权限。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialCabin.kt` | 教学输入, 手部采样, 眼动, 实际扫描, 存档隔离 | 从正式舱内采样取得练习手势和环境数据，不持有物品栏写入口。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialHand.kt` | 骨骼手模, 握拳, 捏合, 剑指下划, Godot XR Tools | 将蒙皮手的片段与抓握点、指尖位置和讲解同步。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialHud.kt` | 四屏格位, 位置与航线, 天体, 飞行, 物品栏, 注视问答 | 将实际 HUD 屏位映射到对应的发现主题、蜂鸟答复和插图位置。 |
| `app/src/main/java/com/spacetraveler/tutorial/DiscoveryLesson.kt` | 首次教学, 主题键, 自动触发, 冷启动, 排队, 中断恢复 | 定义十三个发现主题，分别管理每次启动与存档中的已见状态和问答插播。 |
| `app/src/main/java/com/spacetraveler/tutorial/LessonIllustration.kt` | 教学插图, 手势轨迹, 四屏格位, 唱片归还, 星图放置 | 在教学卡上按语音片段绘制操作物体、手势和移动方向的动画。 |
| `app/src/main/java/com/spacetraveler/tutorial/LessonPanel.kt` | 教学卡, 字幕, 再听一遍, 快进, 跳过本段 | 显示座舱讲解的字幕、示意动画、进度和播放控制。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialCarrier.kt` | 教学面板, 空间实体, 隐藏四屏, 点击隔离 | 承载独立于 HUD 的讲解卡，在显示时拦截落在卡片内的点击。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialLesson.kt` | 开场五课, 抓握, 掐捏, 舷窗, 搬动, 锚点, 手眼操作 | 按五个场景和十六段语音推进开场，等待玩家练习或完整示范并支持跳过。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialMotion.kt` | 手模, 握把, 摇杆转轴, 台沿, 吸附网格, 自锁 | 用统一时间线计算双手、滑架、教学物体和锁定提示的相对姿态。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialRay.kt` | 稳定视线, 有向包围盒, 球体, 最近相交 | 计算内容空间视线与球体及有向包围盒的正向交点，选取最近目标。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialPanel.kt` | 教学字幕, 再听一遍, 移到面前, 下一项 | 在空间面板显示章节、操作提示和教程控制。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialPractice.kt` | 舷窗边框, 握拳三秒, 远程捏合, 变绿吸附, 转向 | 在内容空间处理同手抓握、微移动吸附、锚点转腕与松手。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialProps.kt` | 教学物件, 舷窗网格, 控制台, 锚点, 手模 | 组织五个开场场景的物件、姿态联动和资源回收。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialScene.kt` | 教程场景, 蜂鸟摆位, 教学节奏, 暂停恢复 | 同步语音、提示、实体、玩家练习与重新定位。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialTablet.kt` | 教学平板, 系统主屏, 设备状态 | 在隔离附件上复用平板系统主屏，不改正式导航状态。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialVoice.kt` | 教程语音, 蜂鸟, 空间音频, 字幕同步 | 缓存和播放教学语音，音源不可用时按时长显示字幕。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialWindow.kt` | 教学舷窗, 玻璃, 临时墙, 星空Portal | 复用正式舷窗与星空世界，独立装配和回收。 |
| `app/src/test/java/com/spacetraveler/hud/HudPointerSelectionTest.kt` | 射线选择回归, 眼追, 手柄 | 验证 HUD 指向来源选择与回退。 |
| `app/src/test/java/com/spacetraveler/platform/PermissionQueueTest.kt` | 权限排队回归, 取消请求 | 验证排队、完成及取消时的状态变化。 |
| `app/src/test/java/com/spacetraveler/tutorial/TutorialLessonTest.kt` | 开场五课, 勾选记忆, 输入隔离, 真实握点, 演示回退 | 验证教程选择、章节和录音，检查真实练习门槛、手模位置及无输入时的演示。 |
| `app/src/test/java/com/spacetraveler/tutorial/TutorialRayTest.kt` | 指代, 距离排序, 旋转盒, 视线背后 | 验证观察射线对球体和旋转物体的命中距离与前后次序。 |
| `app/src/test/java/com/spacetraveler/tutorial/TutorialScheduleTest.kt` | 首用存档, 重开, 取消排队, 问答插播, 重听 | 验证分段教学首次记录、再次启动、取消和打断恢复的边界。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialConsole.kt` | 教学仪表台, 中央屏, 只读 | 复用仪表台屏幕，讲解时拒绝飞行命令。 |
| `app/src/main/java/com/spacetraveler/tutorial/TutorialInteraction.kt` | 练习隔离, 舷窗吸附, 转腕, 松开, 手势门槛 | 只在舷窗与锚点的指定练习阶段接纳新起手的输入。 |
| `app/src/main/java/com/spacetraveler/room/WallMeshRetention.kt` | 贴窗区域 · 补丁消失 · 20 秒 | 仅保留已贴真窗轮廓下暂时失去的网格，移窗时解除保护。 |
| `app/src/main/java/com/spacetraveler/room/WallSamples.kt` | 网格顶点 · 三角形采样 · 支撑点 | 保留实测顶点，粗网格只在真实三角形内部补采样。 |
| `app/src/main/java/com/spacetraveler/window/render/MeshSupport.kt` | 三点吸附 · 轮廓 · 缺口 · 窗心 | 在窗形内寻找不共线的支撑点，选择近似承载面。 |
| `app/src/test/java/com/spacetraveler/window/render/MeshSupportTest.kt` | 舷窗 · 三点吸附 · 残缺墙面 · 重载 | 检查碎片合并、误吸、抓握中刷新、释放与原墙恢复。 |
| `app/src/main/java/com/spacetraveler/platform/RoomWorldRoot.kt` | 空间根, RoomWorldRoot, 实体挂载, 父变换 | 舱内实体共用一个房间根，应用绝对位姿，其他视图保持平台层级。 |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomMesh.kt` | MeshAnchor, 局部几何, 缩放, 快照 | 拷贝并校验顶点、索引、语义和位姿，按房间坐标采样。 |
| `app/src/main/java/com/spacetraveler/room/RoomCalibration.kt` | 房间校准, 六自由度, 回正, 多数一致, epoch | 分开判定头姿运动、定位漂移与视野重置，稳定提交后仅消费一次飞控召回。 |
| `app/src/main/java/com/spacetraveler/tablet/RoomCalibrationSession.kt` | WorldTrackingManager, 空间锚点, UUID, Home, 重戴, 重新校准空间 | 订阅并读取原房间参考，分开跟踪房间根与 Stage 坐标，提交后按需召回飞控。 |
| `app/src/test/java/com/spacetraveler/room/RoomCalibrationTest.kt` | 重定位, 移动转向, 飞控误召回, 射线, 遮挡, 重复回正, 失效样本 | 验证移动转向不触发召回、物理参考重置只召回一次、SDK 偏置、射线挖孔与存档。 |
| `app/src/main/java/com/spacetraveler/room/RoomReferenceSet.kt` | 结构参考, 失锚, 重启恢复, 几何签名 | 持久锚点绑定的墙地顶参考、冷启分块投票及模拟器标识刷新校验。 |
| `app/src/main/java/com/spacetraveler/warp/WarpScenery.kt` | 跃迁, 后掠, 高速拖影, 球面拉伸 | 按飞船航向偏折远景球和星点，限制星云延展并衰减星尾亮度。 |
| `app/src/main/java/com/spacetraveler/warp/WarpStretch.kt` | 换挡, 拉伸, 连续档位, 音效, 过站 | 按升降档音效时长插值天球与星尘共用的视觉档位。 |
| `app/src/test/java/com/spacetraveler/warp/WarpSceneryTest.kt` | 跃迁, 后掠, 极点, 重复变形 | 检验球面深度、侧向拉伸、淡出、非法参数和重复计算。 |
| `app/src/test/java/com/spacetraveler/warp/WarpStretchTest.kt` | 跃迁, 拉伸, 过站, 红移, 光条, 透镜 | 验证升降档的视觉过渡和过站期间红移、拉伸的连续性。 |
| `app/src/main/java/com/spacetraveler/frame/SceneCommitBudget.kt` | 帧预算, 发布轮候, 长帧, 防饥饿 | 按回调压力、交接次数与实际耗时限制本帧追加，给最早等待者预留下一次机会。 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavGeometry.kt` | 导航球, 轨迹, 方向箭头, 镜像 | 在备用网格准备导航图形，核对目标后同步更新主实体、镜像与已显示参数。 |
| `app/src/main/java/com/spacetraveler/platform/SceneMeshSlot.kt` | 非阻塞渲染, 备用网格, 代际取消, 句柄释放 | 合并几何快照，后台只写未挂载网格，空间线程批量换绑后再复用原件。 |
| `app/src/main/java/com/spacetraveler/porthole/OrbitPreparation.kt` | 轨道环, 后台投影, 分组写入, 顶点流 | 使用最新航行视点计算轨道，分组复用对应网格的独立索引与写入缓冲。 |
| `app/src/test/java/com/spacetraveler/frame/SceneCommitBudgetTest.kt` | 交接限额, 公平性, 过期取消, 备用回收 | 验证耗时超额、轮候、撤销与未开工备用句柄仅归还一次。 |
