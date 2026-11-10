# ADR-0015：舱室标定 Δ 与天球旋转 R 的拆分（飞船姿态 A 由两者导出）

- 状态：**已决定 · 已实施 S1–S6**（2026-11-04 出方案并当日落地；JVM 全绿，模拟器人眼待跑）
- 决策者：项目负责人（四个实体的关系、"转向不改模型"、本方案的边界）、Agent（代数与迁移步骤）
- 影响范围：`flight/`（`FlightState` / `FlightDynamics` / `FlightSession`）、
  `navigation/`（`SkyFlightRig` / `StarDustField`）、`navsphere/`（渲染态与两个渲染端）、
  `universe/`（星尘 / 天球 / 天体方向）、`tablet/PortholeEditorHost`（组合根与调试指令）、
  JVM 单测
- 上位约束：[`ADR-0003`](ADR-0003-space-scale-and-coordinates.md)（坐标与量纲）、
  [`ADR-0008`](ADR-0008-domain-sdk-boundary.md)（领域层不得 import SDK）、
  [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)（纯函数可单测）
- 关联缺陷：[BUG-0026](../bugs/BUG-0026-star-dust-orientation-frozen-on-turn.md)（复现）、
  [BUG-0033](../bugs/BUG-0033-anchor-model-rotates-with-wheel.md)、
  [BUG-0034](../bugs/BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md)、
  [BUG-0035](../bugs/BUG-0035-anchor-drag-writes-calibration-into-flight-attitude.md)、
  [BUG-0036](../bugs/BUG-0036-star-dust-visible-when-stationary.md)（静止时星尘仍在，§5.4 第 12 条）、
  [BUG-0037](../bugs/BUG-0037-turn-rate-too-fast-unlocated.md)（转向过快，**已量数字**：0.81 rad 在设计窗口内，见 §9 第 3 条）

---

## 0. 一句话

现在 `FlightState.attitude` 一个量同时承担「飞船在天球里的姿态」「飞船相对舱室的标定」
「天球相对舱室的朝向」三种互不相干的含义；它的自由度只有 3，而这三件事合起来是 6。
本 ADR 把它们拆成：

```
R   天球 → 舱室      （skyRotation，飞行操作唯一改它）
Δ   船体 → 舱室      （modelAttitude，只有抓握标定改它）
A = R⁻¹ · Δ  船体 → 天球（shipAttitude，只读导出）
```

**R 与 Δ 各只有一个写入者，A 永远由它们算出来、不允许被单独赋值。**
这样「推杆转向」与「抓握标定」在类型上就是两件不同的事，不会再互相覆写。

---

## 1. 为什么要拆

### 1.1 四个实体与三条关系（负责人 2026-11-04 的定义）

| 实体 | 定义 | 与谁刚性绑定 |
| --- | --- | --- |
| **飞船模型 / 飞船本体** | 玩家驾驶的那艘船 | 与锚点模型互为一体 |
| **锚点模型** | 飞船位姿在舱内的**替身**，用于静止时重新标定 | **位姿刚性绑定飞船本体** |
| **舱室（房间）** | 真实房间，设定上是飞船内部（异空间舱室） | 不标定时**与飞船刚性绑定** |
| **导航球** | 以锚点为球心的球面读数层 | 位姿刚性绑定锚点模型 |

关键结论（拆分的全部理由都在这一行）：

> 不抓握标定时，**飞船与舱室的相对位姿不变**。推杆转向改变的是「飞船在天球里的朝向」，
> 因为舱室跟着飞船走、而舱室本身在 Stage 里不能转，所以**视觉上是整片天球在转**。

导航球上的信息分两类，**不要混成一套姿态**：

| 信息 | 例子 | 与谁绑定 | 用哪个旋转 |
| --- | --- | --- | --- |
| 固定（飞船自身位姿） | 正前方十字准星、上下左右短臂 | 锚点模型 | `Δ` |
| 动态（宇宙方位） | 逃逸圈、后续的球面导航箭头 | 宇宙方位 | `R`（轴本身在天球坐标里） |

### 1.2 现状：一个 `attitude` 被当成三样东西

| 调用点 | 现在读 | 它实际想要 | 结果 |
| --- | --- | --- | --- |
| `FlightDynamics.step` | 改 `attitude` | 飞船在**天球**里转 | 对，但只有这一个量可写 |
| `NavSphereRig` 准星 | `NavSphereRenderState.attitude` | 模型在**房间**里的姿态 `Δ` | 对（因为 `Δ = A` 被当成公理） |
| `NavSphereRig` 逃逸圈 | `Quat.identity()` | 天球在**房间**里的朝向 `R` | **错**（[BUG-0034]） |
| 锚点拖动写回 | `session.resetAttitude(dragged.attitude)` | 只改 `Δ` | **错**（[BUG-0035]）：把 `A` 覆盖成 `δ·Δ`，丢掉轮盘累积的航向 |
| 星尘实体朝向 | `shipFrame = state.attitude` | 船体在**房间**里的姿态 `Δ` | **错**（[BUG-0026] 复现）：`A` 在纯旋转下与累积旋转抵消；后来累积旋转本身也成了 [BUG-0038] |
| `navStatusLine` 的「与飞船差」 | `Δ` 与 `A` 的夹角 | —— | **误导**：这个夹角就是 `R` 的转角，不是"两者分离"的证据 |

### 1.3 为什么只靠一个 `A` 一定写不对

设 `Δ`（船↔舱）与 `R`（天球↔舱）是两份独立数据，一共 6 个自由度。
把 `Δ` 强行规定为 `A`，就等于把 `R` 规定成常量（`R = Δ·A⁻¹ = I`）——
于是"开局窗外是银心"只能靠一个**内容偏移** `skyMount` 硬塞进去。

而 `skyMount` 不参与任何坐标运算，它只转天球内容、不转飞船姿态。后果是：

- 开局 `A = I`，`R = M`（≈150°）。窗外正前方是银心，但 `headingDirection() = A·(−Z)`
  指向的是天球坐标系的 −Z，**不是银心**。
- 目标锁定 / 跃迁对准 / 逃逸锥判定都读 `headingDirection()`，于是它们与"玩家在窗里看到的
  正前方"差 150°。调试入口（`DEBUG_START_IN_FRONT_OF_*` / 跃迁瞄准）之所以要求
  `skyMount = I`，正是因为它们必须让这条等式重新成立。

**这不是"再加一个字段就能补"的问题，是"3 个自由度装不下 6 个"的问题。**

### 1.4 拆开之后，这些缺陷自然消失

| 缺陷 | 拆分后为什么不会再发生 |
| --- | --- |
| [BUG-0035] 拖动覆写航向 | 抓握只写 `Δ`；`R` 不动 ⇒ `A` 由 `R⁻¹Δ` 自动变成新值，轮盘累积的航向没有被"写"过 |
| [BUG-0034] 逃逸圈不乘 `R` | 渲染态里就有 `R`，圈没有别的量可写 |
| [BUG-0026] 原地转向星尘不转 | 星尘用 `Δ`；转向时实体朝向由**瞬时** `turnTilt` 重算，不依赖 `A` |
| [BUG-0038] 松手后拖尾残留倾角 | 偏斜是 `ω` 的函数而不是历史积分 ⇒ `ω = 0` 时必然回到流向，没有"忘记回正"的路径 |
| `navStatusLine` 的假"分离"读数 | 一行里分别显示 `Δ`、`A`、`R`，没有"差"可误解 |
| 开局船头与窗外差 150° | `skyMount` 删除；开局 `Δ = I`、`A = 银心方向` ⇒ `R = A⁻¹`，三者自洽 |
| `cabinFrame` / `skyMount` 两个常量 | 只剩一个"舱室安装"概念；当前恒为单位阵，可以整个删掉 |

---

## 2. 定义与不变式

### 2.1 三个坐标系

| 记号 | 名称 | 说明 |
| --- | --- | --- |
| `S` | 船体坐标 | `+X` 右、`+Y` 上、`−Z` 船头。速度、角速度、星尘都在这里定义 |
| `C` | 舱室坐标 | **就是 Stage 坐标**（原点在玩家脚下、`+Y` 上、`−Z` 朝大舷窗）。当前没有"舱室整体倾斜"，所以不引入 `cabinFrame` |
| `U` | 天球坐标 | 星表 / `WarpTarget.direction` / 逃逸轴所在的宇宙方向系 |

四元数一律写成 `q: X → Y`，含义是"把 X 里的方向转成 Y 里的方向"。

### 2.2 三个旋转

| 记号 | 代码字段 | 定义 | 谁写 | 谁读 |
| --- | --- | --- | --- | --- |
| `Δ` | `FlightState.modelAttitude` | `S → C`，飞船（= 锚点模型）在房间里的位姿 | **只有** `FlightSession.setModelAttitude`（抓握拖动、`nav anchor rot`） | 锚点模型、导航球准星、星尘、`nav status` |
| `R` | `FlightState.skyRotation` | `U → C`，整片天球在 Stage 里的朝向 | **只有** 飞行积分 / 跃迁对准 / `turn`（经 `withShipAttitude`） | 天球实体（`PortholeSpace.applySkyOrientation`）、导航球逃逸圈、HUD 窗外箭头、目标方向换算 |
| `A` | `FlightState.shipAttitude`（**只读属性**） | `S → U`，飞船在天球里的姿态 | 不允许直接写；`get() = (R⁻¹ · Δ).normalized()` | 目标锁定、跃迁对准、逃逸锥判定、HUD 的"船头"读数、速度→天球速度 |

线性关系：

```
Δ = R · A          （船体先到天球、再到房间）
A = R⁻¹ · Δ
R = Δ · A⁻¹
```

### 2.3 两条基本操作（谁改谁、另一个为什么不动）

**① 推杆 / `turn` / 跃迁对准：改 `A`，`Δ` 不动。**

```
A' = A · δ            δ = 船体局部增量（yaw/pitch/roll），右乘
Δ' = Δ                （刚性绑定，抓握之外绝不改）
R' = Δ · (A·δ)⁻¹ = Δ · δ⁻¹ · Δ⁻¹ · R
```

注意 `δ⁻¹`：飞船右转，天球相对房间**左**转。这与现有的
`SkyFlightRigTest.右转会让星空向左移动` 是同一条符号约定。

**② 抓握标定：改 `Δ`，`R` 不动。**

```
Δ' = ε · Δ            ε = 房间坐标系里的拖动增量（`NavAnchorPose` 已经这么算）
R' = R
A' = R⁻¹ · ε · Δ = A · (Δ⁻¹ · ε · Δ)
```

`Δ⁻¹·ε·Δ` 就是"把房间里的拖动增量折进船体轴"，所以 `A` 的变化方向与推杆同构，
但**只有抓握这一条路径会走到它**。

### 2.4 不变式（每条都要有单测）

| # | 不变式 | 断言形式 |
| --- | --- | --- |
| I1 | 三者永远满足 `R = Δ · A⁻¹` | 四元数分量差 `< 1e-5` |
| I2 | 推杆转向不写 `Δ` | 转向前后 `modelAttitude` **逐分量相等**（不是"接近"） |
| I3 | 抓握标定不写 `R` | 标定前后 `skyRotation` **逐分量相等** |
| I4 | 三者都是单位四元数 | 长时间积分后 `|q|−1 < 1e-3` |
| I5 | 窗内画面只由 `R` 决定 | 天球实体朝向 = `R · shake`，与 `A`、`Δ` 无直接关系 |
| I6 | 模型在房间里只由 `Δ` 决定 | 模型实体朝向 = `Δ`，与 `R` 无关 |

### 2.5 逃逸角等价式（显示与判定必须用同一件事）

逃逸轴 `c` 在天球坐标里；船头在天球里是 `A·(−Z)`。判据：

```
cos θ = dot( A·(−Z),  c )
```

导航球上画圈时轴要落到房间里：`c_room = R·c`；准星在房间里是 `Δ·(−Z)`。于是

```
dot( A·(−Z), c ) ≡ dot( Δ·(−Z), R·c )      （R 是等距变换）
```

**这条等价式就是"圈的判定与圈的显示不可能各说各话"的证明**，拆开后要有一条单测钉住它。

### 2.6 `cabinFrame` 与 `skyMount` 的去向

| 旧参数 | 处置 | 理由 |
| --- | --- | --- |
| `cabinFrame`（舱室相对 Stage 的安装朝向） | **删除**；若将来房间真的整体倾斜，在组合根对 `R` 与 `Δ` **同时**左乘同一个 `roomMount` | 当前恒为单位阵；留在飞行代数里只会让人以为它与船头有关 |
| `skyMount`（天球零位相对舱室） | **删除**；"开局看银心"改由初始 `A₀ = 银心方向`、`Δ₀ = I` 表达，`R₀ = Δ₀·A₀⁻¹` 与旧值逐位相同 | 它是不参与代数运算的内容偏移，是"3 个自由度装不下 6 个"的产物 |

开局数值对照（**画面完全不变**，只有数据变正确）：

| 量 | 现在 | 拆分后 |
| --- | --- | --- |
| 模型姿态（`Δ`） | `A = I`（模型水平朝 −Z） | `Δ₀ = I`（同） |
| 天球旋转（`R`） | `skyMount = galacticAimAttitude().conjugate()` | `R₀ = I · galacticAimAttitude()⁻¹`（同） |
| 飞船在天球里的朝向（`A`） | `I`（**与窗外差 150°**） | `galacticAimAttitude()`（**与窗外一致**） |

---

## 3. 状态与 API

### 3.1 `FlightState`

```kotlin
data class FlightState(
    /** Δ：船体 → 舱室。飞船（= 锚点模型）在房间里的位姿；只有抓握标定写它。 */
    val modelAttitude: FlightQuat = FlightQuat.IDENTITY,
    /** R：天球 → 舱室。整片天球在 Stage 里的朝向；只有飞行 / 对准写它。 */
    val skyRotation: FlightQuat = FlightQuat.IDENTITY,
    val velocity: FlightVelocity = FlightVelocity.ZERO,
    val positionMeters: Vec3 = Vec3.ZERO,   // 天球坐标（语义层），不是房间坐标
    val throttle: Float = 0f,
    val yawRateRadPerSecond: Float = 0f,
    val pitchRateRadPerSecond: Float = 0f,
    val rollRateRadPerSecond: Float = 0f,
) {
    /** A：船体 → 天球。**只读导出**：R⁻¹ · Δ。 */
    val shipAttitude: FlightQuat
        get() = (skyRotation.conjugate() * modelAttitude).normalized()

    /** 船头在天球里的方向 = A · (−Z)。目标锁定 / 跃迁 / HUD 用它。 */
    fun headingDirection(): Vec3 = shipAttitude.rotate(Vec3.FORWARD)

    /** 船头在房间里的方向 = Δ · (−Z)。导航球准星 / 模型 / 星尘用它。 */
    fun headingInRoom(): Vec3 = modelAttitude.rotate(Vec3.FORWARD)

    /** 保持 Δ 不变、把飞船摆到某个天球姿态：R := Δ · A⁻¹。 */
    fun withShipAttitude(attitude: FlightQuat): FlightState =
        copy(skyRotation = (modelAttitude * attitude.normalized().conjugate()).normalized())

    /** 只改 Δ（抓握标定）：R 原样保留，A 自动跟着变。 */
    fun withModelAttitude(attitude: FlightQuat): FlightState =
        copy(modelAttitude = attitude.normalized())
}
```

**不保留 `attitude` 别名。** 这是本方案的关键纪律：留一个语义模糊的名字，
下一次仍会有人拿它去当天球姿态或模型姿态。删掉之后编译器会把每一处调用点摆到面前，
迫使作者回答"这里到底是 S→U、S→C 还是 U→C"。

### 3.2 `FlightDynamics.step`

积分仍然在 `A` 上做（与现在逐位相同），只是把结果写回 `R`：

```kotlin
val deltaRotation = FlightQuat.fromLocalEuler(yawRate * delta, pitchRate * delta, rollRate * delta)
val nextShip = (state.shipAttitude * deltaRotation).normalized()
val nextSky = (state.modelAttitude * nextShip.conjugate()).normalized()

return FlightState(
    modelAttitude = state.modelAttitude,   // 转向不碰 Δ
    skyRotation = nextSky,
    ...
)
```

`positionMeters` 的积分不变：世界速度 = `A · v_body`（天球坐标）。

### 3.3 `FlightSession`

| 旧 | 新 | 语义 |
| --- | --- | --- |
| `resetAttitude(a)` | `resetShipAttitude(a)` = `withShipAttitude` | 把飞船摆到某个**天球**姿态（跃迁对准、`turn`、`face`、`nav aim` 之外的一切"指向宇宙"） |
| —— | `setModelAttitude(d)` = `withModelAttitude` | 只改标定（抓握拖动、`nav anchor rot`） |

`applyWarpAlignment` 里的 `current.copy(attitude = slerp(...))` 全部改成
`current.withShipAttitude(slerp(...))`；`RelockManeuver.startAttitude` 存 `A`，语义不变。

### 3.4 命名纪律

| 场景 | 必须写 | 禁止写 |
| --- | --- | --- |
| 指向宇宙里的目标 / 天体 / 跃迁方向 | `shipAttitude` / `headingDirection()` | `attitude`（已删除） |
| 房间里的模型、准星、星尘、窗口方向 | `modelAttitude` / `headingInRoom()` | `attitude` |
| 天球实体、逃逸圈、窗外箭头 | `skyRotation` | `attitude`、`cabinFrame` |

---

## 4. 模块改造清单

### 4.1 `flight/`

| 文件 | 改什么 | 备注 |
| --- | --- | --- |
| `FlightState.kt` | 字段换成 `modelAttitude` + `skyRotation`；加 `shipAttitude` / `headingInRoom` / `withShipAttitude` / `withModelAttitude`；删 `attitude` | `headingDirection()` 语义不变（仍是天球里的 A·(−Z)） |
| `FlightDynamics.kt` | `step` 里按 §3.2 写回 `skyRotation`；位置积分不变 | 常数、斜坡、截断全部不动 |
| `FlightSession.kt` | `resetAttitude` → `resetShipAttitude`；新增 `setModelAttitude`；`applyWarpAlignment` / `relock` 改用 `withShipAttitude` | 4 处 `copy(attitude=…)` |
| `ArrivalRecord.kt` | 只改注释：`dockedState` 是**天球**姿态 + 速度 | 无逻辑改动 |

### 4.2 `navigation/`

| 文件 | 改什么 | 备注 |
| --- | --- | --- |
| `SkyFlightRig.kt` | 删 `cabinFrame` / `skyMount` / `skyMountFrame()`；`skyRotation(state, shake)` = `state.skyRotation * shakeRotation(shake)`；`initialFlightAttitude()` 拆成 `initialModelAttitude()`（= `I`）与 `initialShipAttitude()`（= `galacticAimAttitude()`） | 首帧日志改为同时打 `Δ` 与 `R` |
| `StarDustField.kt` | 不改模型；只改调用方喂进来的 `shipFrame` 语义（改 `Δ`） | 转向偏斜后来改为瞬时量 `turnTilt`（[BUG-0038]），见该记录 |
| `SystemSkyFromCruise.kt` | 入参 / 返回值统一写"天球方向"，不写 "Stage 方向" | 现在两者混淆只因为 `R` 被当成常量 |

### 4.3 `navsphere/`

| 文件 | 改什么 | 备注 |
| --- | --- | --- |
| `NavSphereRenderState.kt` | `attitude` → `modelAttitude`（`Δ`）；新增 `skyRotation`（`R`）；`escapeAxisStageDirection` → `escapeAxisUniverseDirection` | 一场两旋，一个对象里都放得下 |
| `adapter/NavSphereRig.kt` | 准星用 `modelAttitude`；逃逸圈用 **`skyRotation`**（修 BUG-0034） | 圈几何本来就建在天球方向 |
| `adapter/NavSpherePortalLayer.kt` | 同上 | 两端必须同一份数据 |
| `NavSphereGeometry.kt` | `shipEulerDegrees` → `modelEulerDegrees`（只改名 + 注释） | 纯函数，几何不动 |
| `NavAnchorPose.kt` | 不改 | 它算的本来就是房间里的 `Δ` |

### 4.4 `universe/`

| 文件 | 改什么 | 备注 |
| --- | --- | --- |
| `PortholeSpace.kt` | `applyDustField(shipFrame=…)` → `shipToRoom`（传 `Δ`）；`applySkyOrientation` 入参注释写 `R` | 每帧无条件写朝向的判据（BUG-0026 的修法）保留 |
| `SkyBody.direction` / `SystemSkyLayout.bodiesOf` | 注释明确：`direction` 是**天球方向**，不是 Stage 方向 | 现在靠调用方"恰好传对" |

### 4.5 `tablet/PortholeEditorHost.kt`（组合根，改动最多）

| 位置 | 现在 | 改成 |
| --- | --- | --- |
| 开局（约 2474–2500） | `initialAttitude` + `skyMount` 两个变量 | `modelAttitude = I`；`shipAttitude = aimingStart ? I : aimAttitude ?: initialShipAttitude()`；`skyRotation = modelAttitude · shipAttitude⁻¹`；`SkyFlightRig(space)` |
| `navAnchorAttitude`（约 2794） | 初值 `initialFlightAttitude()` | 改名 `navAnchorModelAttitude`，初值 `initialModelAttitude()` |
| `updateNavSphere`（约 3199–3260） | 拖动后 `resetAttitude(dragged.attitude)` | `setModelAttitude(dragged.attitude)`（修 BUG-0035） |
| `NavSphereRenderState(...)`（约 4502 附近） | `attitude = navAnchorAttitude` | `modelAttitude = navAnchorModelAttitude`、`skyRotation = state.skyRotation` |
| 星尘（2523、4882） | `shipFrame = state.attitude` | `shipFrame = state.modelAttitude`（修 BUG-0026 复现） |
| `updateHudArrows`（4043） | `skyRotation(state.attitude)` | `state.skyRotation`（无抖动） |
| `navStatusLine`（3280） | `模型姿态` + `与飞船差` | `模型(Δ)=…` · `船头(宇宙)=…` · `窗口中心=房间 −Z` · `模型偏离窗口=…°` · `天球 R`（四元数或转角） |
| `turn`（1702） | `resetAttitude(A·δ)` | `resetShipAttitude(A·δ)`（语义不变） |
| `nav anchor rot`（4282） | 写 `A` | 写 **`Δ`**（模型转、天球不动）；回执里说明"窗外星空不随本指令转" |
| `face`（1810） | 写 `A` | `resetShipAttitude`（语义不变） |
| `aimNavReticleAt`（4353） | 写 `A` 并读 `A` 复核 | 写 **`Δ`**；复核读 `modelAttitude` / `headingInRoom()` |
| `grabNavAnchor`（4498） | `attitude = navAnchorAttitude` | `modelAttitude = navAnchorModelAttitude` |
| 首帧日志 / `FLIGHT-INPUT` | 只打 `A` | 每秒一行不变式读数：`|R − Δ·A⁻¹|`（`DEBUG_FLIGHT_INPUT_LOG` 内） |

### 4.6 调试指令语义（拆分后必须成对存在）

| 指令 | 改什么 | 观察到的现象 |
| --- | --- | --- |
| `turn <yaw> <pitch> <roll>` | `A`（= 推杆） | 窗外星空转、模型在房间里不动 |
| `nav anchor rot <az> <el> <roll>` | `Δ`（= 抓握） | 模型转、窗外星空**不动** |
| `nav anchor grab/release` | 只写 `Δ` | 同上，且不覆盖航向 |
| `face <target>` | `A` | 船头指向目标（目标在窗外正中还取决于 `Δ`） |
| `nav aim window` | `Δ` | 准星落在窗心；星空不动 |

这五条正好覆盖 I2 / I3 / I5 / I6 四条不变式，是模拟器上唯一能"一次只动一个旋转"的入口。

### 4.7 文档与词汇表

| 文档 | 改什么 |
| --- | --- |
| [`design/flight-controls.md`](../design/flight-controls.md) §3 | `R = Δ · A⁻¹`；删 `cabinFrame` / `skyMount` |
| [`design/nav-sphere.md`](../design/nav-sphere.md) §2 / §5 / §6 | 准星用 `Δ`、圈用 `R`；补 §2.5 的等价式 |
| [`glossary.md`](../glossary.md) §2 / §3 | 「天球旋转」公式更新；删「天球安装基准」；「重标定」改为"只写 Δ" |
| [`design/universe-visuals.md`](../design/universe-visuals.md) §6.18 | 天球方向 = `U`，不是 Stage |

---

## 5. 单测适配

### 5.1 `FlightDynamicsTest`（**实际 29 条**，不是 28）

判断标准：这条测试断言的是"飞船在**天球**里的行为"还是"某个状态字段"？

- 断言 `headingDirection()` / 位移 / 速度 / 角速度的 → **A 层行为，拆分后逐位不变**，不改也能过；
- 直接构造 / 读 `attitude` 字段的 → 必须改；
- 应该补一条"另一个旋转没被碰过"的 → 保留原断言 + 追加。

| # | 测试（行号） | 现在断言 | 拆分后 | 处置 |
| --- | --- | --- | --- | --- |
| 1 | 初始姿态的船头是 -Z（32） | `A·(−Z) = −Z` | 默认 `Δ=R=I` ⇒ 同；**追加** `headingInRoom() = −Z` | 保留 + 补 |
| 2 | 四元数绕 Y 轴正转 90 度（40） | 纯数学 | 不变 | 不改 |
| 3 | 四元数保持长度并且乘法是局部旋转（48） | 纯数学 | 不变 | 不改 |
| 4 | 右转把船头转向 +X（60） | `A` 右偏 | 同；**追加** `Δ` 逐分量不变 | 保留 + 补 |
| 5 | 左转把船头转向 -X（67） | `A` 左偏 | 同；追加 `Δ` 不变 | 保留 + 补 |
| 6 | 抬头把船头抬向 +Y（73） | `A` 上仰 | 同；追加 `Δ` 不变 | 保留 + 补 |
| 7 | 右翻滚让右舷下沉（79） | `A·UP` | 同；追加 `Δ` 不变 | 保留 + 补 |
| 8 | 前进沿船头位移（86） | `A` 与位移 | 不变（`Δ=R=I`） | 不改 |
| 9 | **标定物给的姿态决定飞行方向（100）** | 构造 `FlightState(attitude=X)` | 构造 `FlightState(modelAttitude=X)`：语义变成真正的"标定决定航向" | **改写** |
| 10 | 后退是负的前向速度（123） | 速度/位移 | 不变 | 不改 |
| 11 | 平移速度是巡航速度的比例（130） | 速度/位移 | 不变 | 不改 |
| 12 | 上平移沿船体上方（138） | `A·UP` | 不变（抬头时 `R` 变、`Δ` 不变，结论相同） | 不改 |
| 13 | 全停之后速度衰减到零（149） | 速度 | 不变 | 不改 |
| 14 | 油门为零时推不动（156） | 速度 | 不变 | 不改 |
| 15 | 单帧 dt 过大被截断（162） | 速度 | 不变 | 不改 |
| 16 | 姿态多步与一步近似一致（174） | `A` | 同；追加"两种步长的 `R` 也一致" | 保留 + 补 |
| 17 | 加速是线性斜坡（183） | 速度 | 不变 | 不改 |
| 18 | 杆行程越浅加速度越小（198） | 速度 | 不变 | 不改 |
| 19 | 松手用满行程刹车（219） | 速度 | 不变 | 不改 |
| 20 | 转向也是加速度形式（233） | 角速度 | 同；追加"满速后 `Δ` 仍不变、`R` 已变" | 保留 + 补 |
| 21 | aligning 把起始方向转到目标方向（251） | 纯数学 | 不变 | 不改 |
| 22 | aligning 处理反向与同向（261） | 纯数学 | 不变 | 不改 |
| 23 | facing 让船头对上给定方向（271） | 纯数学 | 不变 | 不改 |
| 24 | 输入状态把正反操作抵消（280） | 输入 | 不变 | 不改 |
| 25 | 全停清掉输入但不改油门（295） | 输入 | 不变 | 不改 |
| 26 | 松开操作后输入归零（307） | 输入 | 不变 | 不改 |
| 27 | 会话按显式 dt 推进并能复位位置（316） | 会话 | 不变（`resetPosition` 不碰姿态） | 不改 |
| 28 | 静止判定在低速时成立（328） | 速度阈值 | 不变 | 不改 |
| 29 | **姿态四元数长时间积分后仍是单位长度（334）** | `state.attitude.length()` | 改查 `modelAttitude` / `skyRotation` / `shipAttitude` 三者长度 + I1 | **改写** |

小结：**20 条一行不改**、**7 条保留原断言并补一条**、**2 条改写**，另**新增 1 条**
（`满行程 2 秒的偏航转角落在设计区间内`，BUG-0037 的量化锁）⇒ 表内 29 条 + 新增 1 条 = **30 条**。
这就是"拆分不是重写动力学"的证据 —— 动力学断言的语义本来就落在 `A` 上。

### 5.2 `SkyFlightRigTest`（7 条 → 8 条）

| 测试 | 处置 |
| --- | --- |
| 不动时正前方的星还在正前方 | 改签名：`skyRotation(FlightQuat.IDENTITY)` |
| 右转会让星空向左移动 | 改用 `FlightState().withShipAttitude(turnedRight).skyRotation` 作为输入 |
| 抬头会让星空向下移动 | 同上 |
| **左墙的舷窗多转 90 度** | **删除**。`cabinFrame` 已删，"舷窗/墙"不再是输入；删掉它本身就是"舷窗不定义船头"的最强证明。改在 §5.4 里用"`R` 只由状态决定"的签名取代 |
| 开局姿态水平正放且窗外正前方仍是银心 | **拆成 3 条**：① `initialModelAttitude() = I` 且 `headingInRoom() = −Z`；② `R₀` 把银心送到 −Z；③ **`initialShipAttitude()·(−Z) = 银心方向`**（新，修复 150° 不一致） |
| 无抖动时抖动不改变天球朝向 | 改签名：`skyRotation(R, NONE)` |
| 抖动把整片天球按角度摆开 | 改签名：`skyRotation(R, shake)` |

### 5.3 其它测试文件

| 文件 | 改动 |
| --- | --- |
| `navsphere/NavSphereLayerVisibilityTest.kt` | 构造渲染态时补 `modelAttitude` + `skyRotation`；**新增**一条"圈的四元数 = `skyRotation`" |
| `navsphere/NavSphereGeometryTest.kt` | 不改（几何是纯函数） |
| `navsphere/NavAnchorPoseTest.kt` | 不改（它只算 `Δ`） |
| `flight/FlightQuatSlerpTest.kt` | 不改 |
| `universe/SkyFrameGeometryTest.kt` | `rotationOf(attitude)` 改成 `FlightState().withShipAttitude(attitude).skyRotation` |
| `surface/GazeConeFrameTest.kt` | 只改注释（它直接构造旋转，不读 `FlightState`） |

### 5.4 新增回归锁 `flight/DualFrameTest.kt`（12 条）

1. `初始状态满足 R = Δ·A⁻¹`
2. `轮盘转向保持 Δ 逐分量不变`
3. `轮盘转向后 R 按 δ⁻¹ 转动`
4. `抓握标定保持 R 逐分量不变`
5. `抓握标定后 A = R⁻¹Δ`
6. `抓握后窗外画面不跳（R 恒定）`
7. `转向后模型在房间里不动（Δ·(−Z) 恒定）`
8. `逃逸夹角在天球系与房间系算出来相同`（I6 等价式）
9. `对准目标时 R·c 与 A·(−Z) 共线`
10. `长时间积分后 Δ / R / A 都是单位长度且 I1 成立`
11. `转向时拖尾偏离流向，松手后必须回到流向`（`turnTilt` 只由当前 `ω` 决定；BUG-0038 后替换了旧的第 11 条）
12. `静止时星尘亮度必须为 0`（与 BUG-0036 一起落地）

第 11 条是把 BUG-0026 的"分析恒等式"换成**真正读实体输入**的断言：
输入是 `(modelAttitude, turnTilt)`，输出是实体四元数。原来的写法是"纯旋转时实体朝向必须随
`spinBody` 改变"——那个 `spinBody` 是**累积**量，`ω` 归零后不消失，于是松手后光条永久歪着
（[BUG-0038](../bugs/BUG-0038-star-dust-trail-keeps-turn-tilt.md)）。新写法同时锁两头：
`ω ≠ 0` 时必须有偏斜，`ω = 0` 时必须精确回到流向。

---

## 6. 迁移步骤（每一步都能单独编译 / 跑测试 / 回退）

| 步 | 做什么 | 通过判据 |
| --- | --- | --- |
| S0 | 本 ADR + 缺陷记录（本轮完成，无代码改动） | 文档评审通过 |
| S1 | `FlightState` 加 `modelAttitude` / `skyRotation` / `shipAttitude`，**暂时保留** `attitude` 作为 `shipAttitude` 的别名；`FlightDynamics` 改为写 `R` | 29 条旧测试全绿（证明逐位等价） |
| S2 | 组合根：开局 `Δ=I`、`A=aim`、`R=A⁻¹`；`SkyFlightRig` 删 `skyMount` / `cabinFrame`；**删 `attitude` 别名** | 编译错误列表 = §4 的调用点清单；逐个按 §4 决定 |
| S3 | 星尘 / 锚点 / 准星改用 `Δ`；`navStatusLine` 改写；`nav anchor rot` / `nav aim window` 改语义 | I2 / I3 / I6；BUG-0026 复现的人眼判据 |
| S4 | 渲染态加 `skyRotation`，两个渲染端修 BUG-0034 | 圈与天空对齐 |
| S5 | 抓握改 `setModelAttitude`（修 BUG-0035）；新增 `DualFrameTest` | 12 条新锁全绿 |
| S6 | 文档 / 词汇表 / 索引结账 | `build_index.py --check` 退出码 0 |

**回退点**：S1 之后任何一步出问题，都可以把 S1 的 `attitude` 别名恢复成"可写字段"退回旧行为；
S2 删掉别名之后就不能局部回退，只能整步回退（这也是把 S2 放在 S1 验证通过之后的原因）。

---

## 7. 风险与不做什么

| 风险 | 说明 | 缓解 |
| --- | --- | --- |
| `A` 开局从 `I` 变成 150° 姿态 | 目标锁定 / 逃逸锥 / 星尘的数值都会变 | 这些"变"正是修正；用 `nav status` 对照"船头"与"窗内正前方"必须一致 |
| 两个渲染端漏改一个 | 圈会一边对齐一边偏 150° | S4 一次改两处，并加"圈的四元数 = `skyRotation`"的单测 |
| 抓握后 `A` 大幅变化导致速度方向突变 | 速度是**船体局部**量，静止时为零；非静止不允许抓 | 抓握门控 `isStationary` 已有（BUG-0033 的修复），不要放宽 |
| 星尘朝向与新 `Δ` 的配合 | 转向时偏斜由**瞬时** `turnTilt` 给，位置/相位不能跳 | 第 11 条锁 + `STAR-DUST 拖尾对齐` 日志读**实体四元数**；`ω = 0` 时必须 0.00°（[BUG-0038](../bugs/BUG-0038-star-dust-trail-keeps-turn-tilt.md)） |
| 位置语义混淆 | `positionMeters` 在天球坐标，不是房间坐标 | 字段注释写明；本次不引入房间位移 |

**不做**：

- 不引入"房间相对飞船位移"，位置重标定仍不写回 `FlightSession`（[nav-sphere.md](../design/nav-sphere.md) §7）
- 不把 `A` 存成字段（存了就一定有人写它，等于回到今天）
- 不为"以后可能要倾斜房间"保留 `cabinFrame`；需要时在组合根加一个 `roomMount`
- 不改动力学常数、速度档位、跃迁时间线

---

## 8. 验收

### 8.1 JVM（每步都跑）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

必须：旧 29 条全绿、`DualFrameTest` 12 条全绿、`SkyFlightRigTest` 8 条全绿。

### 8.2 模拟器（一次只动一个旋转）

| 指令 | 期望日志 / 画面 | 档位 |
| --- | --- | --- |
| 开局 `nav status` | `模型(Δ)=0/0/0`；`船头(宇宙)=银心方位`；`窗口中心=银心`；不变式残差 `0.000000` | `未验证`（代码已落地，待上模拟器） |
| `turn 90 0 0` | `Δ` 逐位不变；`R` 转 −90°；窗外星空扫过 90°；模型不动；星尘整体反向扫过 90° | `未验证` |
| `nav anchor rot 45 0 0` | `Δ` 转 45°；`R` 不变；窗外星空**不动**；准星扫过 45° | `未验证` |
| `nav anchor grab` → `hud ray` | 松手后 `Δ` 留在新值；`R` 不变；再 `turn` 仍在新航向上叠加（修 BUG-0035） | `未验证` |
| 进入干扰范围 | 导航球圈与窗外天空的圈共线（修 BUG-0034） | `未验证` |

**模拟器只验数据与几何**；星尘"看起来在扫"、圈的观感仍需真机人眼。

### 8.3 真机（下一轮）

- 抓握标定后松开手，航向与窗外画面不跳；
- 推杆转向时模型在房间里稳定不动（这条在模拟器上也能看，但真机手更直观）；
- 逃逸圈与窗外目标在转向后仍对齐。

---

## 9. 未决问题（实施后的状态）

1. **`nav anchor rot` 改成写 `Δ`** 会改变调试习惯：旧脚本里用它"转船头看圈"，现在星空不动。
   是否需要额外提供 `nav ship rot`（= `turn` 的别名）以保持脚本可读？
   **实施结论**：未加别名。`nav anchor rot` 现在只改 `Δ`（模型 / 准星扫过，星空不动），
   `turn` 只改 `R`（星空扫过，模型不动）；两者语义互斥，正是拆分的目的。是否再加别名待负责人定。
2. **星尘静止不可见**（BUG-0036）与本次拆分同批做，还是先单独修？
   **实施结论**：同批（S3）。判据不同但同一文件，一次编译验两条逻辑；
   设计变更见 [`changes/2026-11-04-star-dust-idle-invisible.md`](../changes/2026-11-04-star-dust-idle-invisible.md)。
3. **转向过快**（BUG-0037）。拆分不改任何角速度常数。
   **实施结论**：已量数字 —— 满行程 2 s 偏航转角 `0.8101 rad ≈ 46.42°`，落在设计窗口
   `[0.70, 0.82] rad` 内 ⇒ **不是调试残留、不是常数偏大**；常数未改动。
   是否要整体调慢属于手感取舍，待负责人决定（见 BUG-0037 §5）。
4. 开局 `A = 银心方向` 后，`FlightState.positionMeters` 的"世界速度"会指向银心。
   HUD 的"世界速度"文案是否要改成"天球速度"？（纯文案，不影响行为）
   **实施结论**：文案未改，仍等产品决定。

---

## 9.5 实施结果（2026-11-04）

| 步 | 结果 | 证据 |
| --- | --- | --- |
| S1 | `FlightState` 拆成 `modelAttitude` / `skyRotation` + 只读 `shipAttitude`；`FlightDynamics` 写 `R` | 29 条旧测试全绿（逐位等价证明） |
| S2 | 删 `attitude` 别名、`cabinFrame`、`skyMount`；开局 `Δ₀=I` / `A₀=银心` / `R₀=A₀⁻¹` | 编译器把剩余调用点全部报出，逐个按 §4 判定 |
| S3 | 星尘 / 锚点 / 准星改 `Δ`；`navStatusLine` 改写；`nav anchor rot` / `nav aim window` 改语义；修 BUG-0036；删 `TEMP-PROBE` | `StarDustFieldTest` 26 条、`invariantResidual` 日志 |
| S4 | 渲染态加 `skyRotation`；两个渲染端用 `R` 画逃逸圈 | `NavSphereLayerVisibilityTest` 补"圈的四元数 = `skyRotation`" |
| S5 | 抓握写 `setModelAttitude`；新增 `DualFrameTest` 12 条；量 BUG-0037 | 12 条新锁全绿 |
| S6 | 文档 / 修改报告 / 缺陷状态 / 词汇表 / 索引 | `python tools/index/build_index.py --check` |

全量单测：**126 个测试类 / 1261 例 / 0 失败**（`:app:testDebugUnitTest`）。
**模拟器与真机仍未验证** —— §8.2 / §8.3 的每一项都还是 `未验证`。

---

## 10. 与其它文档的分工

| 内容 | 权威位置 |
| --- | --- |
| 本决策与迁移方案 | 本文 |
| 现行飞行设计（拆完之后） | [`design/flight-controls.md`](../design/flight-controls.md) §3 |
| 导航球当前设计 | [`design/nav-sphere.md`](../design/nav-sphere.md) |
| 缺陷现象 / 根因 / 复现次数 | [`docs/bugs/`](../bugs/README.md) |
| 平台事实（模拟器 / SDK） | `docs/knowledge-base\` |
