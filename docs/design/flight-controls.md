# 驾驶操作接口与第一版飞行

- 状态：**已实现**（6 自由度，常规速度）
- 记录时间：2026-11-01
- 上位设计：[`navigation.md`](navigation.md)（运动模型 "房间不动、宇宙动" 见其 §0.1）
- 坐标分层：[`ADR-0003`](../architecture/ADR-0003-space-scale-and-coordinates.md)
- 依赖方向：[`ADR-0008`](../architecture/ADR-0008-domain-sdk-boundary.md)

> 本文写的是**代码里已经成立的事实**：接口契约、动力学参数、渲染换算、验证结论。
> 玩法设想（超巡 / 跃迁 / 分级星图）仍在 `navigation.md`，本文不重复。

> ⚠️ **2026-11-01 起的操作面已被重新设计并实现**（两个轮盘 + 两个滑块 + 推力档位机），
> 本文 §1 / §6 的"离散按钮 + 油门倍率"是第一版实现，**已于 M1 被替换**：
> 驾驶台现在是 `StickPad`（平移 / 转向）+ `AxisSlider`（翻滚回中 / 推力不回中）。
> 契约新增 `FlightControl.setThrottleLever` / `throttleLever` / `tier`，
> 详见 [`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md)。
> **动力学与坐标换算（§2 起）仍然有效**，只是"目标速度"改由档位给出。

---

## 0. 一句话结构

```
平板驾驶台 ─┐
手柄 / 脚本 ─┼─▶ FlightControl（契约）─▶ FlightSession ─▶ FlightDynamics（纯函数）
未来操作台 ─┘                                                │
                                                             ▼
                                                  SkyFlightRig ─▶ PortholeSpace（天球旋转）
```

`flight/` 包**不认识** PICO SDK、不认识渲染、不认识界面。
所以 27 条动力学与姿态单测能在 2 秒内用 JVM 跑完（`./gradlew :app:testDebugUnitTest`）。

---

## 1. 对外契约（给模拟驾驶操作台用）

文件：[`flight/FlightControl.kt`](../../app/src/main/java/com/spacetraveler/flight/FlightControl.kt)

### 1.1 离散操作 `FlightOperation`

| 操作 | 玩家看到的效果 |
| --- | --- |
| `FORWARD` / `BACKWARD` | 沿船头方向前进 / 后退 |
| `STRAFE_LEFT` / `STRAFE_RIGHT` | 横移（不改船头朝向） |
| `STRAFE_UP` / `STRAFE_DOWN` | 升降（垂直方向的平移） |
| `YAW_LEFT` / `YAW_RIGHT` | 左转 / 右转 |
| `PITCH_UP` / `PITCH_DOWN` | 抬头 / 低头 |
| `ROLL_LEFT` / `ROLL_RIGHT` | 左翻滚 / 右翻滚（绕船头轴） |
| `STOP` | 全停清空输入并**把推力杆收回行程零点**，**油门倍率不变**。显式全停在下一有效帧退出跃迁或普通超巡，回到亚光速并清除前进速度。亚光速下沿用原减速过程。只把杆拨到中位仍按当前档位运行，超巡有最低速度。 |

命名一律是"玩家看到的效果"，不是"绕哪个轴转多少度"—— 装配操作台时按语义接线，
以后换一套轴定义也不会接错。

#### 越界时的全停

全停请求由[飞行会话](../../app/src/main/java/com/spacetraveler/flight/FlightSession.kt)在下一次 `deltaSeconds > 0` 时消费。越过星系边界可能先清空航段。此时若仍在跃迁档，按全停前的实际档位退回亚光速。只有推杆还在跃迁零点（0.03）时才换算为亚光速零点（0.50）。若玩家已重新推杆，保留新输入。活动航段仍按原有取消流程清空输入。

回归时分别执行先全停和先越界，确认零速、油门倍率与返航检索。存档和目标登记沿用原有条件。见 [BUG-0437](../bugs/BUG-0437-idle-jump-stop.md)。

### 1.2 连续轴 `FlightAxis`（`-1..1`，油门 `0..1`）

`YAW`(+1 右) / `PITCH`(+1 抬) / `ROLL`(+1 右翻) /
`STRAFE_HORIZONTAL`(+1 右) / `STRAFE_VERTICAL`(+1 上) /
`LONGITUDINAL`(+1 前) / `THROTTLE`。

### 1.3 五个方法与轴来源

```kotlin
interface FlightControl {
    fun press(operation: FlightOperation)   // 幂等
    fun release(operation: FlightOperation) // 幂等
    fun releaseAll()                        // 清输入 + 推力杆收回行程零点（油门倍率不动）
    fun setAxis(axis: FlightAxis, value: Float)                     // 不分来源，按 MANUAL 写（旧签名保留）
    fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) // 越界自动夹紧
    fun releaseAxis(source: FlightAxisSource, axis: FlightAxis)     // 让出这一轴
    fun releaseSource(source: FlightAxisSource)                     // 让出这个来源的全部轴
    fun setThrottle(fraction: Float)
    fun snapshot(): FlightInput             // 本帧合并结果
}
```

**合并规则**（唯一实现在 `FlightInputState`）：离散操作 → `±1`，与模拟轴
**相加后夹紧**；正反操作同时按下互相抵消为 0。相加而不是覆盖，是因为真实操作台可能
同时有"按钮点动"和"摇杆模拟"两路。

**模拟轴不是一块共享内存**：每条轴分 5 个来源槽，见 §1.6。写 `0f` 是一次
"我要这一轴停在 0"的意图，**不是**"我松手了"。

### 1.4 接一个实体操作台要做的三件事

1. 读到拨杆/按钮事件后调 `press` / `release` / `setAxis`；
2. **不要**在操作台侧做任何姿态积分或限速 —— 那是 `FlightDynamics` 的事；
3. 按下与抬起必须成对。参考平板端的坑：手势式写法在"手指滑出按钮 / 面板被遮挡"时
   不会触发 release，飞船会一直转下去，所以 `HoldButton` 用
   `collectIsPressedAsState` + `DisposableEffect` 兜底（见
   [`tablet/flight/FlightAppScreen.kt`](../../app/src/main/java/com/spacetraveler/tablet/flight/FlightAppScreen.kt)）。

### 1.5 座舱实体操作件（2026-12-09）

座舱里的推杆与摇杆是**同一套 `FlightControl` 契约的另一个生产者**：它们只调
`setThrottle` / `setAxis`，动力学与限速一条都不绕过。

| 件 | 行为口径 | 唯一权威 |
| --- | --- | --- |
| 速度推杆（左手） | 行程 **140 mm**（±70 mm），杆位 `0` = 拉到最后（退档档位）、`1` = 推到最前（越界档）；两端各留一小段作为机械卡位：进越界档卡 **1.0 s**、出越界档卡 **0.5 s**、进退档档位卡 **1.0 s**，卡住期间推杆模型整体震动 | `ThrottleLeverGate` + `CockpitThrottleMotion`（见 [`flight-controls-model-motion.md`](flight-controls-model-motion.md)） |
| 亚光速档的退档闸 | 亚光速档下杆位不许低于 `0.03`：顶住不放 → 一直卡住 + 持续震动；松手即解；降档到亚光速后推杆自动滑回 `0.50`（零速位） | `ThrottleLeverGate` |
| 底座后 3 枚按钮 | 「速度Min」滑到 `0.03`（退档档位之前，亚光速 / 超巡下即最大倒车）、「速度0」滑到 `0.50`（超巡下在 0 附近 2 Hz 抖动，跃迁档置灰）、「速度Max」滑到 `0.96`（越界档之前） | `CockpitSpeedCommand` + `CockpitControlLayout` |
| 摇杆底座后 1 枚按钮 | 循环「转向 → 滚转 → 横移」 | `CockpitStickMode.next()` |
| 按钮面板摆位（2026-12-09 第三轮） | 两块都斜向上 45°、中心高 **`0.075 m`**（下沿 `0.047` 与甲板顶面齐平，上沿 `0.103`）；**近边（上沿）到各自底座后沿 50 mm**。中心 z 按底座深度反解：推杆 `+0.212 m`（后沿 `+0.134`）、摇杆 `+0.176 m`（后沿 `+0.098`）——两块底座深度不同，不能共用同一个局部 z。推杆面板不能再近也不能再低：满行程握把后沿在 `z = +0.145`、竖直 `0.058…0.176`，面板本体到握把后下角仍留 59 mm | `CockpitControlLayout.panelCenterZ(panel)` / `PANEL_CENTER_Y_M`（绘制与命中同源） |
| 摇杆三模式 | 转向 = 前后俯仰 + 左右偏航；滚转 = 前后俯仰 + 左右滚转（两轴可耦合同时给）；横移 = 前后 → 垂直上下、左右 → 水平左右，不转向 | `CockpitStickMapping.channels` |
| 平板转向轮盘（2026-12-09 晚） | 轮盘**始终保留俯仰**；左右轴按实体杆当前模式接：转向 / 横移模式接偏航，滚转模式接**滚转**（标签随之变成「滚转 / 俯仰」）。切模式那一帧把 `YAW` / `ROLL` **让出**（`releaseAxes`，不是写 0），避免旧轴停在非零值上自己转，也不堵住其它来源 | `CockpitStickMapping.rotatePadChannels` + `PortholeEditorHost.cockpitStickMode` |
| 实体杆模型的偏折 | 杆永远只有前后 / 左右**两个自由度**，模式只改"左右接给哪个飞行轴"；画面偏折按模式**回读通道**（转向 → pitch + yaw、滚转 → pitch + roll、横移 → strafeUp + strafeRight），不直接拿 `yawInput` | `CockpitStickMapping.visualDeflection`（[BUG-0336](../bugs/BUG-0336-cockpit-stick-roll-strafe-mode-dead.md)） |
| 双手同时操作 | 推杆与摇杆各占一只手，同帧互不抢占，也不因抓到一件就把另一件松手写零 | `CockpitControlDeck.step` + `CockpitFixtureGrab.instantGrabs` |

### 1.6 轴所有权：来源仲裁 + 显式让出（2026-12-09）

**为什么需要**：五条模拟轴有五个生产者（实体杆、平板轮盘、平板滑条、自动驾驶、调试指令）。
旧的写法是谁后写谁生效，由此出两类缺陷：

- **轴锁死**：手推着杆去收起驾驶组件（或关 `perf` 闸 / 组件加载中），帧编排早退，
  最后写入的值留在轴里，船一直按那个杆位转（[BUG-0339](../bugs/BUG-0339-stick-axes-locked-after-cockpit-stow.md)）。
- **互踩**：自动驾驶写 `yaw`，手一动就被覆盖；手不动时自动驾驶又把手写进去的值当成自己的。

**口径**：

| 概念 | 定义 |
| --- | --- |
| 来源 | `FlightAxisSource`：`MANUAL`(50) / `TABLET_PAD`(40) / `TABLET_SLIDER`(30) / `AUTOPILOT`(20) / `DEBUG`(10) |
| 意图 | 某来源在某轴上的值（`-1..1`），或**空**（`Float.NaN`，表示这一来源没有意见） |
| 读轴 | 按优先级从高到低找第一个非空意图；全空则 0 |
| 让出 | `releaseAxis` / `releaseSource` 把槽清空。**不是写 0** |

**为什么"写 0"不能当"松手"**：写 0 是一条有效的意图（"我要它停在 0"），
它会按优先级压住更低的来源。手写 0 会让平板与自动驾驶完全失效；
自动驾驶写 0 会盖住调试通道。松手的语义是"我没有意见"，只能用让出表达。

**优先级依据**：

| 关系 | 谁赢 | 为什么 |
| --- | --- | --- |
| 手 vs 平板 | 手 | 同轴冲突时物理握杆更即时、更可能是有意操作 |
| 轮盘 vs 滑条 | 轮盘 | 轮盘是两轴连续量，一动说明在做连续机动；滑条是单轴设定 |
| 平板 vs 自动驾驶 | 平板 | 自动驾驶是玩家操作的替代者，玩家一碰就让位（`noteManualInput` 让航线退出自动驾驶） |
| 自动驾驶 vs 调试 | 自动驾驶 | 调试是后门，只在没人在飞时生效 |

**每帧纪律**：

- 实体杆：`CockpitStickAxes.write(control, channels)`，手不在杆上（含早退路径）调 `release`，
  重复让出幂等。
- 自动驾驶：`releaseSource(AUTOPILOT)` 每帧一次，航线段结束用 `releaseAxis`，
  这样"这一帧没写"就等于"这一帧没有自动驾驶意图"。
  **释放点必须排在「消费之后、写者之前」**：唯一消费者是 `FlightSession.advanceBy`
  （`FlightDynamics.step` 读仲裁后的快照），唯一写者是 `advanceSystemCruise`
  及其内部的 `advanceWaypointApproach`。三者帧内顺序固定为

  ```
  消费（advanceBy） → 释放（releaseSource(AUTOPILOT)） → 写（航线段 setAxis） → 下一帧消费
  ```

  放在消费之前会让航线刚写下的轴在被读到之前清空，动力学永远看到 0
  （2026-12-10 实测：`FLIGHT-INPUT` 打出偏航 -0.35 / 俯仰 -1.00，姿态零变化，见 BUG-0348）。
  代价是脚本轴比状态晚一帧被消费（≤1 帧），比例控制下可忽略。
  **不要**为了消掉这一帧延迟把航线写者挪到消费之前 —— 航线要读本帧状态。
- 手 / 平板 / 轮盘源**不参与**每帧释放：它们的意图跨帧有效，直到显式 `releaseAxis`。
  因此用高优先级源写 `0` 等于"我要它停在 0"，会一直压住自动驾驶（BUG-0347）：
  调试归零必须走 `setAxisOrRelease`。

**摇杆零位与死区**：杆位移相对**起抓点** `grab.startHandM`（不是杆的静态转轴），
死区 `STICK_DEAD_ZONE = 0.03`（3 % × 62 mm ≈ 1.9 mm）内恒为 0，死区外按
`(|x| − dz) / (1 − dz)` 重标定，推到底仍是 ±1（[BUG-0340](../bugs/BUG-0340-joystick-grab-jumps-without-deadzone.md)）。
代价是**松手再抓会重新定零**，与真实弹簧杆"松手回中"的观感一致。

**切模式的交叉渐变**：模式只改"左右那一路接到哪个飞行轴"，所以满杆点模式按钮时
`YAW` 会从满舵瞬间掉到 0、`ROLL` 从 0 跳到满舵 —— 船的姿态角速度是一次**硬切**。
现在按下那一帧记下旧模式，之后 `MODE_BLEND_SECONDS = 0.25 s` 内按 smoothstep 把
**新旧两套通道加权平均**（不是相加，任何时刻都不会超过满舵）：

| 时刻 | `yaw` | `roll` | 说明 |
| --- | --- | --- | --- |
| 按下那一帧 | 1.0 | 0.0 | 还是旧映射，船没有跳变 |
| +0.125 s | 0.5 | 0.5 | 两个轴各给一半，观众看得出"在换" |
| +0.25 s | 0.0 | 1.0 | 新映射完全接管 |

杆**模型**的偏折按同一比例混合（`visualDeflection(mode, channels, fromMode, blendAmount)`）：
只混合飞行轴的话，模型会在切换那一帧先回正再倒向新方向，那是画面硬切。
过渡只在**手在杆上**时产生通道；手离开时通道为 `null`，过渡按时间自然走完，不会留到下一次抓杆。
平板的转向轮盘不参与混合 —— 它在切模式那一帧直接让出 `TABLET_PAD` 的 `YAW` / `ROLL`
（`FlightAppScreen`），下一次拖动就是新映射，不存在残留（审查 R5 的边界）。

---

## 2. 动力学（街机 6 自由度，不是牛顿航天器）

文件：[`flight/FlightDynamics.kt`](../../app/src/main/java/com/spacetraveler/flight/FlightDynamics.kt)
（纯函数 `(状态, 输入, dt) → 新状态`）

| 项 | 做法 | 参数 |
| --- | --- | --- |
| 转向 | 船体**局部轴**角速度，**线性加速度斜坡** | 偏航 0.293 rad/s（16.8°/s）、俯仰 0.233（13.4°/s）、翻滚 0.527（30.2°/s）（2026-12-09 起 = 原值的 2/3） |
| 转向响应 | `AccelerationModel.rampToward`：`a = 上限 × 杆行程`，满行程 0.6 s 到速 | 任意帧率下走过的时间一致（线性积分是精确的） |
| 平移 | 沿船体当前轴，同一个斜坡模型 | 巡航 100 km/s，平移取 0.35 倍 |
| 速度响应 | **加速度式**：杆位 = 速度上限 + 加速度大小 | 满行程 2.6 s 走完整个本档量程，到目标那一帧加速度归 0 |
| 阻尼 | 松手目标速度 0；减速行程由 `ThrottleLever.brakeFraction` 给出（越靠近零速区越大） | 按钮式操作必须能停；不做太空滑行模拟 |
| 单步 dt 上限 | 0.1 s | 切后台 / 掉帧后 dt 可能是几秒，截断比补算安全（补算会瞬时转过 180°） |
| 位置 | 世界坐标累加（半隐式：先更新姿态再积分） | 只给 HUD 与目标距离用，星空在无穷远不参与 |

**为什么用局部轴**：抬头永远是"驾驶员抬头方向"，滚成什么样都不会错轴。
世界轴写法在翻滚 90° 后会把"抬头"变成"横移"。

**符号约定**（改之前先读代码注释）：绕 +Y **正**转 = 左转，所以右转取负；
抬头绕 +X 正转；右翻滚绕 +Z 取负。

### 2.1 为什么是"加速度 + 上限"而不是"一阶逼近"

负责人 2026-11-01 的原话：**「操纵杆拉向哪个位置，速度就立即跟上」太跟手**。

旧实现（`1 − exp(−dt/τ)`）是**误差反馈**：误差越大加速度越大，所以杆一推船就"窜"，
而且永远追不到目标（渐近收敛，永远差一点）。新模型把两件事拆开
（[`flight/AccelerationModel.kt`](../../app/src/main/java/com/spacetraveler/flight/AccelerationModel.kt)）：

```
加速度上限 = 参照量程 ÷ FULL_RAMP_SECONDS      ← 每档一个常数
行程等效   = 杆离零速点多远（0..1）             ← 加速时
           = 杆从远端拉回多少（0..1）           ← 减速时（2026-11-01 改，见下）
实际加速度 = 加速度上限 × 行程等效
```

- 行程一半 ⇒ **上限一半的速度 + 一半的加速度**（"行程越远加速度越大"）；
- **减速方向看"拉回多少"**（负责人 2026-11-01）：
  「减速的加速度以油门距离远端的行程来计算（即距离 0 速度区越近，减速的加速度越大）」。
  `ThrottleLever.brakeFraction` 给出 `(0.96 − 杆位) ÷ (0.96 − 零速点)`：
  刚离开越界档下沿几乎不减速（微调），拉到零速点 / 降档档位是满行程刹车。
  越界档本身按满行程算（杆在最高处却"刹不住"读起来像控件失灵）。
  下限 `BRAKE_AUTHORITY_MIN = 1e-4` 防止行程算成 0 时速度冻在半路。
- 杆停在**降档档位**时不是速度指令：`FlightInput.holdsForwardSpeed` 让速度保持不变
  （这一段的语义是"我要降档"；已是亚光速时就是"别动"，不能读成"刹到 0 并停死"）；
- 到达目标的那一帧加速度**瞬间归 0**，速度精确停在目标上，不越过、也不拖渐近尾巴；
- 减速用满行程（`BRAKE_AUTHORITY = 1`）：否则"杆收回正中 = 加速度 0 = 永远停不下来"。

参照量程按**档**取（`FlightInput.forwardSpeedRangeKmPerSecond`），因为亚光速 2998 km/s
与星系团跃迁约 1.7×10²² km/s 差 19 个数量级，同一个 km/s² 常数会让高挡"一帧到位"。

### 2.2 自动朝向的转向剖面（2026-11-25 实现）

`跃迁准备`流程的自动朝向**不能**沿用比例控制（`ApproachSteering`，角速度 ∝ 误差角），
也不能沿用跃迁对准的 `slerp` 位置控制 —— 两者都读不出"船有重量"。要求四段：

| 段 | 判据 | 观感 |
| --- | --- | --- |
| ① 加速转向 | 角速度从当前值按 `ROTATION_RAMP` 爬升 | 船"开始动起来"有延迟，像舵面受力 |
| ② 恒速转向 | 角速度**钉在**本轴上限（偏航 0.293 / 俯仰 0.233 rad/s） | 主体过程，观众能读出"在转" |
| ③ 减速转向 | 剩余角进入刹车段，角速度按同一斜坡回落 | 船"刹住"，不是突然停 |
| ④ 锁定 | 剩余角 ≤ 死区（建议沿用 1.0°）且角速度 ≈ 0 | 姿态稳定，不再微抖 |

- ②**可以不存在**：剩余角小到爬不到上限就进 ③（短角转向是"加速→减速"两段）。
- 上限**必须存在**：否则 180° 时比例控制会把角速度推到任意大，一帧转过去就是跳变
  （原则 2：逐帧渐变）。
- 刹车段的角度阈值应当由"以当前角速度按斜坡减到 0 所转过的角度"反解，
  不要拍一个固定角度 —— 否则不同剩余角下会出现"刹过头"或"停不住"两种观感。
- 落地形态：纯函数 `(剩余角, 当前角速度, 本轴上限, dt) → 下帧角速度`，JVM 可测；
  姿态积分仍由 `FlightDynamics` 做，自动朝向只**发轴位**（与 `ApproachSteering` 同一条路）。
- 玩家输入在自动朝向期间被闸住（见 [`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md) §6.3.1）。

**已实现（文件与分工）**：

| 文件 | 职责 |
| --- | --- |
| [`flight/AutoFacingTurn.kt`](../../app/src/main/java/com/spacetraveler/flight/AutoFacingTurn.kt) | 单轴四段剖面：刹车角 `v²/(2a)` 反解、单帧变化夹在 `a·dt` |
| [`flight/AutoFacingGuidance.kt`](../../app/src/main/java/com/spacetraveler/flight/AutoFacingGuidance.kt) | 启停五条件 + 目标方向（船体局部）→ 两轴轴位（**符号转换只在这里做一次**） |
| `flight/FlightSession.kt` | 积分前一步替换姿态轴；跃迁时间线启动后让位 `applyWarpAlignment` |

- 死区唯一来源：[`FlightDynamics.ATTITUDE_DEADBAND_RADIANS`](../../app/src/main/java/com/spacetraveler/flight/FlightDynamics.kt)（1.0°），
  自动朝向与 `ApproachSteering` 共用，避免"判据说到了、剖面还在转"。
- 为什么放在 `flight` 包而不是 `autopilot`：`FlightSession` 要用它，而 `autopilot` 已经 import
  `flight`（`ApproachSteering` → `FlightDynamics.ATTITUDE_DEADBAND_RADIANS`）。放在 `autopilot`
  会形成 `flight ⇄ autopilot` 包级环（与 `TierController` 注释里刻意避开的 `warp → drive → flight` 同类）。
- 验证：`AutoFacingTurnTest`（11 例）、`AutoFacingGuidanceTest`（9 例）、
  `FlightSessionAutoFacingTest`（5 例），JVM 已验证；**真机 / 模拟器画面观感未取证**。
- 日志：接管 / 交回各打一行 `AUTO-FACE: 接管 目标=… 偏航段=… 俯仰段=… 偏航轴=… 俯仰轴=…`
  / `AUTO-FACE: 交回（档位=… 相位=…）`（`PortholeEditorHost.logWarpState`，只在边沿触发）。
  模拟器上"按了没反应"时，先看这两行判断姿态是谁在写。

---

## 3. 三个旋转：`Δ`（标定）/ `R`（天球）/ `A`（船在天球里的姿态）

文件：[`flight/FlightState.kt`](../../app/src/main/java/com/spacetraveler/flight/FlightState.kt)
· [`navigation/adapter/SkyFlightRig.kt`](../../app/src/main/java/com/spacetraveler/navigation/adapter/SkyFlightRig.kt)

| 符号 | 字段 | 含义 | 谁写 |
| --- | --- | --- | --- |
| `Δ` | `modelAttitude` | 船体 → 舱室（Stage）。锚点模型就摆在这个姿态上 | **只有**抓握标定 / `nav anchor rot` / `setModelAttitude` |
| `R` | `skyRotation` | 天球 → 舱室（Stage）。直接喂给 `PortholeSpace.applySkyOrientation` | **只有**飞行积分 / 跃迁对准 / `turn` / `resetShipAttitude` |
| `A` | `shipAttitude`（只读） | 船体 → 天球，`= (R⁻¹ · Δ).normalized()` | **没人写**（存了就一定会有人写它） |

**为什么拆（一句话）**：`attitude` 一个 3 自由度变量装不下三件事（船↔天球 / 船↔舱 / 天球↔舱），
拆之前拖动标定会覆写航向（[BUG-0035](../bugs/BUG-0035-anchor-drag-writes-calibration-into-flight-attitude.md)）、
导航球的逃逸圈漏乘 `R`（[BUG-0034](../bugs/BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md)）、
星尘的参考系取错成 `A` 时在纯旋转下会抵消（[BUG-0026](../bugs/BUG-0026-star-dust-orientation-frozen-on-turn.md)）。
完整代数与迁移见 [ADR-0015](../architecture/ADR-0015-delta-sky-rotation-split.md)。

### 3.1 不变式（可断言）

| # | 不变式 | 锁 |
| --- | --- | --- |
| I1 | `R = (Δ · A⁻¹).normalized()` | `DualFrameTest.初始状态满足 R = Δ·A⁻¹` |
| I2 | 转向（飞行积分）不改 `Δ` | `DualFrameTest.轮盘转向保持 Δ 逐分量不变` |
| I3 | 抓握标定不改 `R`（窗外不跳） | `DualFrameTest.抓握标定保持 R 逐分量不变` |
| I4 | `A` 永远由 `R`、`Δ` 导出，没有独立赋值点 | 字段是 `get()`，不存 |
| I6 | `dot(A·(−Z), c) ≡ dot(Δ·(−Z), R·c)`（天球系与房间系算同一个夹角） | `DualFrameTest.逃逸夹角在天球系与房间系算出来相同` |

### 3.2 开局：三个量的初值

[近地轨道开局](navigation-hud.md#41-行星轨道线ed-主视觉)同时满足两个方向要求。模型船头对准实际窗心，地心的俯角相对玩家的水平线测量。即使前墙不正对玩家，或窗心因墙面边界而挪动，两个基准也能分别成立。

| 量 | 普通新档初值 | 作用 |
| --- | --- | --- |
| `Δ₀` | `navAnchorAttitude` | 首窗安装成功时，模型从锚点朝向窗心 |
| `R₀` | `SolarSystemOpening.skyRotation(forward)` | 锚点已定位且有窗时取模型船头的水平分量，否则取玩家的水平前向。用地心与太阳构成的基确定天空朝向 |
| `A₀` | `R₀⁻¹ · Δ₀` | 反求飞船的天球姿态，仍满足 `R = Δ · A⁻¹` |

[继续游戏](../architecture/ADR-0003-space-scale-and-coordinates.md#64-飞船位姿的保存与恢复)使用存档姿态。调试瞄准入口仍按指定目标定向。

### 3.3 `cabinFrame` 与 `skyMount` 已删除

| 旧参数 | 现在 | 为什么删 |
| --- | --- | --- |
| `cabinFrame`（舱室在 Stage 的安装朝向，恒为单位阵） | 删。Stage 坐标就是舱室坐标 | 恒为单位阵的参数只会让人再从"墙"推朝向；将来房间整体倾斜时，在**组合根**对 `R`、`Δ` 同时左乘一个 `roomMount` 即可 |
| `skyMount`（天球零位对应的天区） | 删。原银心方案将朝向写入 `A₀`，现行初值见 §3.2 | 它让"窗外画面对"与"`headingDirection()` 对"变成两件事，差 150° |

### 3.4 抖动：只叠在 `R` 上

2026-12-27 复核。按 ADR-0015 保持天球根右乘的视觉偏移，不把抖动写回飞行姿态或星尘。对准中央天体使用飞船当前位置看到的中心视线。星表基只规定系内坐标轴。蜂鸟判断眼前的天体、定位空间声源时，天体方向乘实际生效的天空旋转，贴地时沿用地面覆盖。导航准星继续使用船头与目标的物理夹角。

头部四元数先归一再导出前向。媒体与舱外各用自己的舞台变换，点、朝向、方向同时换入内容空间。回舱弹窗调试射线与舱外 HUD 共用同一方向换算。


```
R_shake = R · S      S = 抖动的三轴小角度旋转（yaw / pitch / roll，单位度）
```

抖动只作用于**天球层**（无穷远）。星尘（近处层）挂的是 `Δ`，不跟着一起摆：
星尘属于"船外的近处物体"，而抖动表达的是"船体结构在震"，让近处尘埃一起晃
反而是"尘埃跟着船抖"的错误观感（2026-11-04 起不再给星尘叠抖动）。

### 3.5 这一步最容易写反

写成 `A · R` 或 `R · A` 会得到"右转时星空往右跑"，转 180° 后左右完全颠倒。
所以单测钉了三条方向断言
（[`SkyFlightRigTest`](../../app/src/test/java/com/spacetraveler/navigation/SkyFlightRigTest.kt)）：

- 右转 → 星空向玩家**左侧**移动；
- 抬头 → 星空向**下方**移动；
- 在银心瞄准测试中，银心落在**船头轴**（Stage 的 −Z）上。

**瞄准类入口**（`DEBUG_START_IN_FRONT_OF_*` / `DEBUG_WARP_AIM_TARGET`）用
`withShipAttitude(aligning(FORWARD, 目标方向))` 写 `R`：`R = Δ · A⁻¹`，
而 `A = aligning(FORWARD, 目标方向)` ⇒ `A · (−Z)` 就是目标方向，目标自动落在窗外正中。
**不要**再手算一个"天球安装偏移"。

> 时间线：2026-11-04 之前初始姿态本身是"船头对准银心"，模拟器实测开局姿态
> `方位=-152.5° 俯仰=-33.8° 滚转=176.7°`，锚点模型看起来是翻过来的；
> 负责人要求「锚点模型水平正放，朝向房间的大舷窗」之后改为模型水平、船头朝窗的方案。现行近地轨道开局见 §3.2。
> 见 [`changes/2026-11-04-level-initial-attitude-facing-front-wall.md`](../changes/2026-11-04-level-initial-attitude-facing-front-wall.md)
> 与 [`changes/2026-11-04-delta-sky-rotation-split.md`](../changes/2026-11-04-delta-sky-rotation-split.md)。

**为什么不做位移**：玩家身体在真实房间里不能动（会穿墙、会晕，`navigation.md` §0.1）。
星空在无穷远，所以转向就让整片天球反向转，位置只在 HUD 里累加。

---

## 4. 整墙舷窗（只是视野放大了的观察口，**不定义船头**）

文件：[`window/demo/MarkedWallViewport.kt`](../../app/src/main/java/com/spacetraveler/window/demo/MarkedWallViewport.kt)
（旧的切角矩形 [`window/demo/FlightViewportLayout.kt`](../../app/src/main/java/com/spacetraveler/window/demo/FlightViewportLayout.kt) 仍保留，作为采样点不足时的兜底）

- **形状：标点几何（凸包）**。在墙面范围按 7 × 5 网格撒点，丢掉"没有墙皮"的采样点
  （用 `WallPlane.patches` 判定），再取凸包（ADR-0006 D3）。
  - 满墙有墙皮时凸包就是矩形 —— 真正"覆盖一整面墙"；
  - 缺角（门洞 / 立柱 / 家具打断）时那个角的点被丢掉，凸包沿缺口斜切，不会盖到不存在的墙皮。
  - 只做凸包：凹缺口会被填平，这是 D3「全部图元为凸」的已知代价。
  - 采样规则是纯几何 [`WallMarkerOutline.kt`](../../app/src/main/java/com/spacetraveler/window/demo/WallMarkerOutline.kt)，
    单测 `WallMarkerOutlineTest`。
- **边距**：四周留 5 cm + 边框带宽，与吸附规则的边距一致（贴边时边框带会有一半伸到墙外）。
- **铺在哪面墙**：**一律**用 `RoomScan.chooseFrontWall(...)`（唯一出口 = `noseWall()` 取不到才退回 `bestWall`）。
  `noseWall` 判据 = **面积最大 + 朝向玩家 + 前方 75° 内**，不是装小窗用的 `bestWall`（最近的墙）。
  实测模拟器场景：最近墙 1.37 × 3.05 m，最大墙 6.05 × 3.21 m —— 宽度差 4.4 倍，做风挡完全是两种观感。
  - 2026-12-05 修正：此前只在"注册表为空"时用 `noseWall`，有窗之后的重扫改用 `bestWall`
    ⇒ `SurfaceKind.FRONT`（也是望远镜的安装面与离墙窗的默认落面）会换成 0.66 m 外的一段墙。
    现在不再按注册表状态分叉，前墙只由几何决定（[BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)）。
  - 兜底代价：`bestWall` 可能挑到刚够承载窗、但比望远镜球冠窄的小墙，锚点会被夹到墙心
    （`TelescopeInstallPlacement.clampWallAnchorX`）。模拟器构造不出这种房间，只有 JVM 用例；
    判据看 `TELESCOPE-INSTALL: 墙=… 锚点x=…` 是否被夹到 0。
- **一旦有窗就不再自动装**：玩家画过窗（哪怕删掉）不覆盖，避免把已有布置顶掉。

实测日志（模拟器，2026-11-01 换场景后）：

```
MARKED-VIEWPORT: 整墙标点窗 id=1 顶点=6 采样点=13 窗范围 x∈[-3.31, 3.31] y∈[-1.41, 1.41] m
                 墙半尺寸=3.43x1.53 m 内缩=0.12 m 面=FRONT#15338934 ... 6.86x3.06 m
```

> 采样点 13/35 说明这面墙的网格补丁是稀疏的（有家具 / 扫描缺口），
> 但窗范围仍然铺满可用区域（±3.31 × ±1.41 m）—— 凸包只切掉了没有墙皮的角。
> **未测**：真机上网格更完整时顶点数是否变化（应当更接近矩形 4 顶点）。

---

## 5. 星空画质 2K / 4K / 8K

| 档位 | 资产 | 尺寸 | 解码内存 | 默认环境 |
| --- | --- | --- | --- | --- |
| `COMPACT_2K` | `stars/home_galaxy_equirect_2048.jpg` | 2048×1024 | ≈ 8 MB | **模拟器默认** |
| `STANDARD_4K`（**真机默认**） | `stars/home_galaxy_equirect_4096.jpg` | 4096×2048 | ≈ 33 MB | 真机默认；模拟器可手动选 |
| `ULTRA_8K` | `stars/home_galaxy_equirect_8192.jpg` | 8192×4096 | ≈ 134 MB | **仅真机**（模拟器可能被 lowmemorykiller 杀掉，属预期行为） |

三档都是**程序化渲染的母星系天球**（2026-11-13 起，见 [ADR-0019](../architecture/ADR-0019-star-map-as-universe.md)）：
同一张图的不同分辨率，由 `pre_dev_sky_lab` 渲染后经 `tools/sky/bake_home_sky.py` 朝向对齐导出。
换天前那三张 ESO 照片（`milkyway_equirect_*.jpg`）已从 `assets/` 删除。

**默认档按运行环境决定**（2026-11-02 起）：模拟器 → `COMPACT_2K`，真机 → `STANDARD_4K`。
理由：4K 解码 33 MB，模拟器的空间渲染资源池曾被吃到只剩 2 MB（ADR-0009 / KB C30），
随后 `TextureResource.create` 抛 `NO_MEMORY`。玩家显式选过一次就以偏好为准，不再按环境覆盖。

**加载失败会自动降一级**：请求 4K / 8K 时，解码或 GPU 注册失败会用同一套逻辑再加载 `COMPACT_2K`，
而不是直接退回程序化星空（以前的行为）。降级会在设置页显示原因，不会静默。

- 档位定义 [`universe/SkyPanoramaQuality.kt`](../../app/src/main/java/com/spacetraveler/universe/SkyPanoramaQuality.kt)；
  持久化与"已选中 / 已生效"两态 [`settings/SkyQualitySettings.kt`](../../app/src/main/java/com/spacetraveler/settings/SkyQualitySettings.kt)；
  环境判定 [`platform/EmulatorRuntime.kt`](../../app/src/main/java/com/spacetraveler/platform/EmulatorRuntime.kt)。
- 切换是**热换贴图**：只调 `UnlitMaterial.setBaseColorTexture`，重建次数为 0，
  不重解 mesh、不重建星点层。解码走 `Dispatchers.IO`（4K 约 33 MB、8K 约 134 MB，
  主线程解码会卡帧甚至被 watchdog 打死）。
- 界面：平板主屏的**齿轮图标 → 设置**。设置页同时显示"已选中"与"已生效"，
  失败时显示原因（否则玩家会看到"选了 8K 但画面还是 4K"却没有任何解释）。

---

## 6. 星尘：平移时的速度感

文件：[`navigation/StarDustField.kt`](../../app/src/main/java/com/spacetraveler/navigation/StarDustField.kt)（模型）、
[`porthole/StarDustMesh.kt`](../../app/src/main/java/com/spacetraveler/porthole/StarDustMesh.kt)（几何）。

### 6.1 为什么需要这一层

「房间不动、宇宙动」（[`navigation.md`](navigation.md) §0.1）决定了**平移时窗外画面几乎不变**：
恒星在无穷远，真正的物理就是"纯平移时星星不动"。于是"在飞"这件事没有视觉证据。
星尘补的就是这一点：**近处**的尘埃相对飞船流动，而且只有这一层流动。

| 层 | 参考系 | 平移时 | 转向时 |
| --- | --- | --- | --- |
| 天球（银河带 / 星点 / 深空） | 天球方向 | **不动**（无穷远，物理正确） | 整片一起转（`SkyFlightRig`，`R`） |
| 星尘 | **流动局部坐标**（`−Z` = 流向），几何以**锚点**为中心 | 实体沿流向平移（相位推进） | 整团随 `Δ` 重摆 + **瞬时**气流偏斜（`turnTilt`，`ω` 归零即消失） |

**星尘的朝向由两部分相乘**：`Δ · (turnTilt · A_align)`。
`A_align` 把几何的 `−Z` 对齐到船体坐标下的流速方向；`turnTilt` 是**当前**角速度造成的气流偏斜
（观感项，满舵 ≈17.6°，纯滚转时为 0），最后整体由**舱室标定 `Δ`** 摆到 Stage
（星尘挂在房间里，参考系是船↔舱，**不是**船↔天球）。
于是"拖尾往哪个方向扫"只由船头在房间里的朝向决定：
前进时 `船头 · 拖尾 = −1`（严格反向）。舷窗开在哪面墙、开几扇、甚至一扇都不开，都不影响它。

> ⚠️ **参考系是二元组 `(位置, 姿态)`**：纯转向（位置不变）时姿态也必须重摆，
> 不能按"场心没变"早退 —— 那是 [BUG-0026](../bugs/BUG-0026-star-dust-orientation-frozen-on-turn.md) 的根因之一。
> **更关键的是别拿 `A` 当星尘的参考系**：`A` 每帧被积分成 `A·δ`，两者相乘在纯旋转下会是常量 ⇒ 画面纹丝不动。
> **也别把"累积转向角"乘进朝向**：它只增不减，松手后光条永久歪着
> （[BUG-0038](../bugs/BUG-0038-star-dust-trail-keeps-turn-tilt.md)；模拟器实测残留 22.69°）。

### 6.2 速度 → 拖尾的关系（**2026-11-05 最新**）

| 量 | 关系 | 依据 |
| --- | --- | --- |
| 拖尾长度 | **速度档 × 5 档离散值**（`StarDustLengthTable`）：1 档 = 0.006 m，每升一档 **+0.30 m**；同一档内按速度给各档出现概率，最低档只画星点 | 2026-11-05 负责人要求；静态几何无法逐帧改长度，所以离散成 5 份预烘 |
| 出现时间 | `柱体轴向长度 ÷ 视觉流速` | 穿过同一个柱体，越快停留越短（**自动成立，不另设曲线**） |
| 亮度 | `0.16 + 0.50 × 活动度`（活动度 < 0.02 时为 **0**） | 太快时若不同时提亮，光条会变成看不清的暗线；也是"速度感"的主要来源 |
| 相位推进速率 | `视觉流速`（0.6 → 9.0 m/s） | 决定"多快掠过"，满速穿过一个周期 10 m 用 1.11 s |

**两条旧结论都已作废**：
- 「拖尾长度 = 视觉流速 × 0.05 s」（无符号的连续量）→ 作废；
- 「拖尾长度固定 1.2 m」（2026-11-04 临时方案）→ 作废，被 5 档离散取代。

> 现在没有"曝光时间"这个旋钮。速度感交给**档位离散长度 + 相位速率 + 亮度**三者。
> 参数与档位表见 [`star-dust-tuning.md`](star-dust-tuning.md) §2、[`glossary.md`](../glossary.md) §11。

**不能用真实的 100 km/s**：100 km/s × 16 ms = 1600 m/帧，而柱体只有 10 m 深，
一颗尘埃会在一帧里穿越上百次，模型直接退化。所以这里用**视觉代理速度**
（0.6–9.0 m/s，按 0–100% 油门线性映射）：它是显示约定，不是飞行读数的换算。

活动度取 `max(归一化速度, 归一化角速度)`，所以**纯转向也让尘埃掠过**（近处尘埃按 `−ω × p` 掠过，
这部分由实体的累积旋转 `exp(−ωt)` 精确表达）。方向、相位速率、亮度全部由活动度三个量驱动，
调手感只改 `StarDustField` 顶部的常数表。

**逐个参数的调参表见 [`star-dust-tuning.md`](star-dust-tuning.md)**（每个常量改完影响哪个观感、
以及派生量的换算公式）。手感定稿前不要散着改，那张表就是唯一入口。

### 6.3 几何与性能（**2026-11-04 重构**）

核心变更：**几何烘一次，流动靠实体变换**。

```
p(t) = R(t)·p₀ + T(t)     R(t) = exp(−ω·t)     T(t) = −∫flow dt
```

这是尘埃速度场 `v(p) = −flow − ω × p` 的精确解：`−flow` 是全场公共平移，
`−ω × p` 是绕船的刚体旋转。所以稳态下**零顶点上传**。

| 项 | 值 | 理由 |
| --- | --- | --- |
| 粒子数 | 1400 | 柱体 ≈846 m³，密度约 1.65 颗/m³；**不再进入每帧预算**，只影响首建与重烘 |
| 尘埃体积 | 沿流向 10 m × 横向 ±4.6 m（`CYLINDER_LENGTH_M` / `HALF_SPAN_M`） | 轴向 = 相位回绕周期；横向 4.6 m 让四面墙 / 地面 / 天花板的舷窗都有 1.3 m 以上纵深 |
| 每颗几何 | 1 个四边形（4 顶点 / 2 三角形），梯形宽度按两端到原点距离各算 | 1.2 m 的光条两端距离差可达 20%，用头部宽度会让近端明显变细 |
| 网格更新 | **稳态 0 次**；只有眼睛相对锚点挪动 > 0.6 m 才重烘一次（53–64 ms） | 旧实现 40 Hz 全量替换，实测 53–64 ms / 次，超帧预算 8 倍（[BUG-0032](../bugs/BUG-0032-star-dust-pulsing-rebuild-stall.md)） |
| 实体数 | 每扇窗 **2 个**（共用 1 网格 + 1 材质），相距一个周期 | 相位回绕那一下单副本会露空，两个副本正好接上 |
| 停稳后 | 相位不推进、亮度按 `0.25 s` 淡到**精确 0**（[BUG-0036](../bugs/BUG-0036-star-dust-visible-when-stationary.md)） | 星尘画的是相对运动，没有相对运动就不可见；光条几何还在，只是亮度 0 |
| 宽度 | 距离 × 0.0026 rad | **角宽恒定**，远近尘埃在屏幕上一样粗；全宽约 0.30° ≈ 整墙视场下 7 屏幕像素 |
| 亮度写哪里 | 共享材质的 `setBaseColor`（变化 < 0.01 不写） | 亮度每帧都变，烤进顶点色就等于每帧重传全部顶点 |
| 混合 | `BlendingMode.ADD` | 尘埃是光源、彼此叠亮，且加法与绘制顺序无关，不用排序 |


### 6.4 接线（三层各管一件事）

```
StarDustField（纯 Kotlin：相位推进、累积旋转、亮度）      ← 可 JVM 单测，不碰 SDK
      ↓ StarDustFrame（流向 / travelMeters / turnTilt / 亮度）
StarDustMesh（一次性顶点生成；眼睛挪远时才重烘）           ← 只认几何，不认飞行参数
      ↓ 一份共享 MeshResource + 一份共享 UnlitMaterial
PortholeSpace.applyDustField（每扇窗 2 个实体：平移 + 旋转）  ← 只写 TransformComponent
```

`PortholeEditorHost.advanceFlight` 是唯一驱动点：**每帧都调 `applyDustField`**（不再有"模型返回 true
才更新"的门），因为平移与旋转是廉价的实体变换；只有 `advance()` 返回 true（眼睛挪远）才重烘几何。

**星尘实体不参与 `applySkyOrientation`**：它的旋转由 `Δ · (spin · align)` 给出，
而天球挂的是 `R`。两者混在一起会变成"转两次"。

> 近处层挂 `Δ`（船↔舱）、无穷远处挂 `R`（天球↔舱）—— 这是**刻意**的两套量：
> 天球那一层表达"船在宇宙里转向，房间不动"（视觉上宇宙在转），
> 星尘这一层表达"尘埃在船外、随船头方向掠过"。
> 玩家读到的信息是"星空在转 + 拖尾顺着船头扫"，这正是需求要的。
> 唯一不能碰的是：天球只许由 `R`、星尘只许由 `Δ` 决定，**不许掺进任何舷窗的位姿**。

### 6.5 换挡抖动（用相对运动模拟"船在震"）

文件：[`flight/ShakeModel.kt`](../../app/src/main/java/com/spacetraveler/flight/ShakeModel.kt)
（纯 Kotlin，可 JVM 单测）+ [`tablet/CockpitShakeHost.kt`](../../app/src/main/java/com/spacetraveler/tablet/CockpitShakeHost.kt)
（边沿判定 + 事件分派 + `SHAKE:` 日志，纯 JVM）+ [`navigation/adapter/SkyFlightRig.kt`](../../app/src/main/java/com/spacetraveler/navigation/adapter/SkyFlightRig.kt)

**房间不能晃**（`navigation.md` §0.1：玩家身体与房间是真实的，晃房间会晕、会穿墙）。
所以抖动做在**窗外的宇宙**上：整片天球按一个几度以内的小角度来回摆，
玩家的等效感受是"船在震，窗外的星空跟着抖"。渲染上就是把抖动串进姿态：

```
R_shake = R · S      S = 抖动的三轴小角度旋转（yaw / pitch / roll，单位度）
```

抖动只作用于**天球层**（无穷远）。星尘（近处层）挂的是 `Δ`，
不跟着一起摆：星尘属于"船外的近处物体"，而抖动表达的是"船体结构在震"，
让近处尘埃一起晃反而是"尘埃跟着船抖"的错误观感（2026-11-04 起不再给星尘叠抖动）。

#### 幅频分级 ABCDEF（两个字母一套配方）

字母越靠后 = 幅度越大 / 频率越高，两套分级互相独立，所以一个配方是一对字母：

| 字母 | 幅度（°, 天球最大偏摆） | 频率（Hz） | 观感 |
| --- | --- | --- | --- |
| A | 0.12 | 1.5 | 几乎察觉不到，慢摇 |
| B | 0.30 | 2.3 | 轻微抖动 |
| C | 0.75 | 3.6 | 明显晃动（大型机械启停） |
| D | 1.90 | 5.6 | 剧烈 |
| E | 4.70 | 8.6 | 猛烈（预留：撞击 / 受损） |
| F | 11.70 | 13.4 | 极端（预留：坠毁） |

幅度按约 2.5 倍一档、频率按约 1.55 倍一档递增。幅度跨度之所以只有 0.12°–11.7°：
整墙视场只有几十度，1° 已经占满约 1.5% 屏幕，再大就从"震"变成"翻跟头"了。

#### 配方表（每个都对齐一条音频窗口，需求 2026-12-10 第 1–4 条）

| 场景 | 幅频 | 时长 | 包络 | 触发条件 | 对齐的音频 |
| --- | --- | --- | --- | --- | --- |
| 0 ↔ 低速（引擎启停） | `CA` | 2.0 s | 慢起 0.5 s / 慢收 0.8 s | 前进速度跨越 `START_STOP_SPEED_THRESHOLD_KM_PER_SECOND`（1 km/s）的**那一帧**，且相位为 `IDLE` | `shipStart`（同帧起播，**2.0 s 处停**） |
| 其它升 / 降档 | `BD` | 1.0 s | 快起 0.06 s / 快收 0.45 s | `FlightSession.lastTierTransition()` 出现新的迁移对象 | 无（降档声是独立一次性音效） |
| 天体降落 | `AA` | 6.024 s | 慢起 0.35 s / 慢收 1.2 s | 相位进入 `DOCKED`（非 `TAKEOFF` 来） | `landing`（6.024 s 素材，同帧起播） |
| 起飞前半段 | `AA` | **保持型**（松开后 0.6 s 收振） | 慢起 0.4 s | 相位进入 `TAKEOFF`；离开该相位时松开 | `takeoffLoop` 循环（同帧起、同帧停） |
| 起飞完成 | `CB` | 1.70 s | 快起 0.2 s / 慢收 0.6 s | 相位离开 `TAKEOFF` 且不是退回 `DOCKED` | `takeoffEnd`（RMS 峰值在 1.70 s） |
| 抵达贴脸表演结束 | `BC` | 3.0 s | 慢起 0.25 s / 慢收 0.9 s | `advanceArrivalApproach` 进度到 1 的那一帧 | `warpArrival` 剩余 3.0 s（总 8.0 s − 扑面 5.0 s） |
| **跃迁退出抵达** | `AC` | 2.0 s | 快起 0.2 s / 慢收 0.9 s | `WarpTransit` 抵达（窗口内拉杆或窗口到期）的那一帧，与目标天体"光点暴涨"动画**同时**开始 | 无 |

「引擎启停」用 **C 幅 + A 频**：大幅、低频、2 s 缓慢 —— 大型机械起转的观感。
「换挡」用 **B 幅 + D 频**：小幅、高频、1 s 短促 —— 高速切换的一记顿挫。
**「跃迁退出」用 A 幅 + C 频**（负责人 2026-11-02 原话"AC 幅频震动"）：幅度必须**小**，
因为同一时刻窗外有一颗天体正从光点涨到 30° 半角（60° 全角）；抖动一大，玩家就只剩晕眩，
读不出"天体在快速靠近"这个主叙事（见 `universe-visuals.md` §6.13）。
这两个数字是需求原文给的（"CA 幅频" / "BD 幅频"），改分级表等于改全部抖动的手感。

#### 三条实现约束

1. **包络用 smoothstep 不用线性**：线性起振在 t=0 有导数尖角，观感像"被撞了一下"。
2. **波形叠两个频率**（基频 + 1.7 倍附近，固定相位）：单频正弦像"有人匀速摇镜头"，
   不像机器震；固定相位保证同样的时间点永远得到同样的偏移，单测可以逐帧断言。
3. **后触发的覆盖前一个**：抖动是"顿挫"，不是持续力。两次叠在一起会得到一个
   既不短促也不缓慢的中间态，反而说不清是哪次换挡。

验证只能看日志：模拟器 Stage 帧循环在头姿静止时约 1 Hz（KB C31），2 s 的抖动只落到两帧上，
肉眼与截图都看不出波形。所以每次触发都恒打一行 `SHAKE:`（幅频 / 幅度 / 频率 / 时长）——
打日志的是 `CockpitShakeHost.applyEvents`（事件→配方→日志一处收口），不是组合根。

接线方式是**事件流**：`CockpitShakeHost.update(...)` 返回 `List<ShakeEvent>`
（`Landing` / `TakeoffLoopStart` / `TakeoffLoopRelease` / `TakeoffFinish` / `ArrivalTouchdown` /
`WarpExit` / `EngineStartStop` / `TierShift`），组合根把这一批事件交给 `applyEvents` 落到
`CockpitShake` 上。新增一种抖动 = 新增一个事件 + 一处 `when` 分支，不改渲染侧。

---

## 7. 平板驾驶台

文件：[`tablet/flight/FlightAppScreen.kt`](../../app/src/main/java/com/spacetraveler/tablet/flight/FlightAppScreen.kt)
（主屏图标：舵轮）

- 按住 = 持续操作，松开 / 取消 = 停；另有"全停"单独一颗（同时把推力杆收回行程零点）。
- HUD 卡片显示：**当前档位**、按档位换算的速度、航程、运动状态、**船头附近的深空天体**
  （`M31 Andromeda Galaxy（星系）偏 3.4°`）。档位与杆位都从 `FlightTelemetry` 取，
  界面不再自己算一份（会话是唯一真值来源）。
- HUD 每 100 ms 重算一次（10 Hz）：`StateFlow` 60 Hz 重组会让文字抖动，
  而 10 Hz 读数人眼完全够用。
- HUD **定高（66 dp）+ 固定速度列宽（160 dp）+ 每行单行截断**：读数变长不能改变布局，
否则下面的控件（正在拖的轮盘）会被挤得重新排布、"跑掉"。
航程用两位有效数字 + 量级词（`1.2 万 km` / `3.4 ly`），15 个数量级上都不超过约 10 个字符。
- **跃迁面板只有一条进度条**（2026-11-16，见
  [修改报告](../changes/2026-11-16-warp-progress-bar-merge.md)）：类型由颜色 + 右侧标签区分 ——
  `充能 45%` 橙（`TabletColors.warning`）/ `跳出窗口 6.4 s` 青（`TabletColors.stateEditing`），
  同一时刻只有一种有意义（窗口期以窗口优先）。槽位**定高 12 dp**（条 6 dp + 标签 9 sp），
  固定在状态行之上；没有进度时也占位，状态切换不让面板上下跳。
  面板自身的可用高度只有约 104 dp（档位阶梯 10 行 × 22 dp 先吃掉中列），所以
  **可变高度文字（抵达小节等）先吃剩余高度并被裁切，永不裁进度条** —— 反过来的排法会让
  进度条被压成 0 高且不报错（[BUG-0110](../bugs/BUG-0110-warp-progress-bar-pushed-out-of-panel.md)）。

---

## 8. 验证结论（分档）

| 结论 | 档位 | 依据 |
| --- | --- | --- |
| 动力学 / 姿态 / 换算数学正确 | **JVM 单测** | `FlightDynamicsTest` 30 条（含 3 条方向断言、1 条 2 s 转角区间）· `DualFrameTest` 12 条（三个旋转的不变式 I1–I6） |
| 2068 个深空天体加载、8 类以上类型计数正确 | **模拟器已验证** | `DEEP-SKY:` 日志 |
| 整墙舷窗落在最大墙（5.82 × 2.96 m） | **模拟器已验证** | `FLIGHT-VIEWPORT:` 日志 |
| 姿态 → 天球旋转这条链路通 | **模拟器已验证** | `SKY-FLIGHT: 首帧姿态=… rotation=…` + 自动演示 `FLIGHT-AUTOPILOT:` 走完 7 段 |
| 平板四条路线（舷窗 / 设置 / 驾驶 / 返回）接通 | **模拟器已验证** | 巡检日志逐条打出 `route=` |
| 星尘层挂进每扇窗的宇宙世界 | **模拟器已验证** | `PORTHOLE-SPACE: 新建宇宙世界 … 星尘=true` |
| 星尘模型数学（方向 / 越界 / 确定性 / 相位 / 旋转 / 静止不可见） | **JVM 单测** | `StarDustFieldTest` 24 条（含「几何永远是同一份」：300 帧 0 次重建；`静止时亮度必须为零`） |
| **星尘实体真的跟着 `Δ` 重摆了** | **JVM 单测（模型层）+ 模拟器日志待读** | `DualFrameTest.原地转向时星尘实体朝向必须改变`；模拟器判据读 `STAR-DUST 实体朝向:` 第三行（原地转向时必须变） |
| **`STAR-DUST 方向: 船头·流动 = −1.00`** | **不能当判据（同源恒等式）** | 两个向量都由 `Δ` 推出，它只证明模型符号约定，不证明渲染侧实体跟着转了。真正的判据是上一条 |
| 加速度式操控（线性斜坡 / 行程越远越猛 / 刹车满行程 / 到目标精确归零） | **JVM 单测** | `FlightDynamicsTest` 30 条 |
| 抖动幅频分级（越靠后越大、包络、六配方、启停边沿、保持型松开） | **JVM 单测** | `ShakeModelTest`（含 `保持型抖动松开后按收振段归零` / `起飞两段配方分别对齐循环音与最大幅度点`） |
| 抖动确实被触发（`CA` 启停 / `BD` 换挡各一次） | **模拟器已验证** | `SHAKE:` 日志，见下 |
| 降落 / 起飞 / 贴脸结束三条抖动与音频同窗口 | **降落 / 起飞：模拟器已验证（2026-12-10）；贴脸结束：仅接好量与边沿（端到端未验证）** | 判据 = `SHAKE: 触发 降落到位 幅频=AA 时长=6.024s` + `SOUND: play cue=landing`；`SHAKE: 开始保持 起飞前半段 幅频=AA` / `SHAKE: 松开保持` 与 `takeoffLoop` 的 play / stop，`SHAKE: 触发 起飞完成 幅频=CB 时长=1.7s` 与 `play cue=takeoffEnd` 同帧；`SHAKE: 触发 贴脸表演结束 幅频=BC 时长=3.0s` 紧跟 `ARRIVAL-APPROACH: 扑面结束`（`arrival` 调试直达不触发扑面，需真实跃迁窗口） |
| 抖动的**观感**（够不够"震"、会不会晕） | **未验证** | 与星尘同理：模拟器截不到空间层（KB C20），**必须真机看一眼** |
| 星尘"相位持续推进、停住不推进、光条数恒定" | **模拟器已验证（量化）** | `STAR-DUST:` 日志见下 |
| 星尘相位**回绕**时不重建几何（双副本接续） | **模拟器已验证** | 相位 9.716 → 1.516（越过 10.000）而 `换网格` 仍为 2 |
| 星尘的真实观感（5 档长度够不够长、最短路只画星点是否自然） | **未验证** | 模拟器 `screencap` 只拿到 2D 层（KB C20），**必须真机看一眼** |
| 长时间飞行（>10 min）内存与重烘频次 | **未验证** | 重构后稳态 0 次上传，只剩"眼睛挪远"触发的重烘；长时压测留真机 |
| 按钮点得动（空间面板指针事件） | **未验证** | 模拟器收不到可靠指针事件（KB C13），留真机 |
| 档位状态机（五档升降、97% 才升档、跃迁间不重复充能、拉到底逐档降） | **JVM 单测 + 模拟器已验证** | `TierControllerTest` 14 + `FlightSessionTierTest` 7；`FLIGHT-TIER:` 日志逐条对得上（见 `throttle-tiers-and-warp.md` §10.0） |
| 推力杆拖到底 / 松手回弹的手势链路 | **未验证** | 同上，模拟器只能人工拖（KB C13） |
| 8K 档真机帧率与内存 | **未验证** | 需求明确留真机 |

星尘的量化证据（`DEBUG_STAR_DUST_LOG` + `DEBUG_FLIGHT_AUTOPILOT`，**2026-11-04 重构后重测**）：

| 自动演示段 | 活动度 | 亮度 | 相位推进 | 换网格 |
| --- | --- | --- | --- | --- |
| 前进（`FORWARD`） | 1.00 | 0.66 | 0 → 7.349 m / 10.000 m（约 3 s） | **1 → 2**（2 s 起首建，之后不动） |
| 前进持续 10 s | 1.00 | 0.66 | 9.716 → **1.516**（越过 10.000 回绕） | **仍为 2**（回绕不重建） |
| 停车（`STOP`） | 0.00 | **0.00**（0.25 s 淡到 0） | 停止推进 | **不增长** |

同一帧里 `实体=2` 说明两扇窗各挂了两个副本。

**关键判据：「换网格」必须 ≤ 3。** 旧实现同期约 800 次（每 25 ms 一次），
这正是"一阵一阵"的根因（[BUG-0032](../bugs/BUG-0032-star-dust-pulsing-rebuild-stall.md)）。

**旧数据（作废，留作对照）**：重构前 `FORWARD` 段最长拖尾 0.159 m、2 s 内回收 138 颗、
`STRAFE_LEFT` 段 333 颗 —— 那些数字随"每帧重算粒子"一起消失，不再有意义。

**方向也一并量化了**（2026-11-04 追加的 `STAR-DUST 方向:` 行，与"相位"同一条日志节拍）：

```
# 前进中（油门 100%，未转向）
STAR-DUST 方向: 船头(Stage)=(-0.01, -0.51, 0.86) 流动(Stage)=(0.01, 0.51, -0.86) 船头·流动=-1.00
# 同一帧链路里执行 `turn 90 0` 之后
STAR-DUST 方向: 船头(Stage)=(-1.00, 0.03, 0.01) 流动(Stage)=(1.00, -0.03, -0.01) 船头·流动=-1.00
```

两行同时证明了三件事：① 流向严格沿船头轴的反向；② 船头轴在 Stage 里的方向由**舱室标定 `Δ`** 给出
（`turn 90` 后从 `(−0.01,−0.51,0.86)` 变成 `(−1.00,0.03,0.01)`）；③ 流向跟着一起转，
**没有任何一扇窗参与**（`nav anchor rot` 改模型姿态时同样成立）。

> ⚠️ 这两行是**同源恒等式**（两个向量都由 `Δ` 推出），只能证明模型层符号约定；
> 要证明渲染侧实体真的转了，读同一条日志的第三行 **`STAR-DUST 实体朝向:`**
> ——那是真正写进 ECS 的四元数，原地转向时必须变。

换挡抖动的证据（同一次钻取，`SHAKE:` 行）：

```
SHAKE: 触发 引擎启停 幅频=CA 幅度=0.75° 频率=1.5Hz 时长=2.0s
SHAKE: 触发 档位切换 亚光速→行星系超巡 幅频=BD 幅度=0.3° 频率=5.6Hz 时长=1.0s
SHAKE: 触发 档位切换 行星系超巡→行星系跃迁 幅频=BD 幅度=0.3° 频率=5.6Hz 时长=1.0s
```

`CA` 只在"速度离开 0"的那一帧触发一次（不是每帧），`BD` 只在真的换了档的那一帧触发一次
（用"上一个迁移对象"去重）。

### 复现命令

```powershell
# 装包 + 直接进 Stage（免鼠标找按钮）
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true
adb logcat -d -v brief | Select-String -Pattern "FLIGHT|SKY-FLIGHT|DEEP-SKY|VIEWPORT"
```

自动演示开关在 [`debug/DebugSwitches.kt`](../../app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt)：
`DEBUG_FLIGHT_AUTOPILOT`（6 自由度时间表）、`DEBUG_TIER_DRILL`（档位钻取：按时间表摆推力杆，
跑一遍五档升降，日志 `FLIGHT-DRILL` / `FLIGHT-TIER`）、`DEBUG_TABLET_UI_TOUR`（平板巡检）、
`DEBUG_STAR_DUST_LOG`（星尘量化日志，每 2 s 一行）。**默认 false，验证完必须置回。**

> `DEBUG_TIER_DRILL` 会把一帧切成 30 个 0.1 s 子步（模拟时间放大 3 倍）：
> 模拟器 Stage 在头姿静止时帧循环只有约 1 Hz，按真实时间"爬满一档"要 20 s 以上（KB C31）。

星尘的量化复现（**这是验证"稳态不再重建几何"的唯一可靠手段**）：

```powershell
# 1) 把 DEBUG_FLIGHT_AUTOPILOT 与 DEBUG_STAR_DUST_LOG 打开，重装
adb logcat -d -v brief | Select-String -Pattern "STAR-DUST|FLIGHT-AUTOPILOT"
```

截图判读：`python tools/debug/describe_porthole_shot.py <png>` 把画面切成 6×4 网格，
输出每格的平均亮度 / 亮像素占比 / 颜色数 —— 比"肉眼看缩略图"更容易判断
"窗外是星空还是墙皮"。判断"有没有东西在动"用
`python tools/debug/burst_motion.py <目录>`（连拍帧逐对求差：静止的天球应该几乎不动，
只有星尘在变）。注意 KB C20：2026-11-01 这一轮模拟器的 `screencap` **只拿到 2D 层**
（连拍 8 张、帧间差为 0），所以空间层的观感一律留真机。

---

## 9. 怎么扩展（按 `modular-decoupling.mdc`）

| 想加的东西 | 改哪里 |
| --- | --- |
| 新操作（例如"定速巡航"） | `FlightOperation` 加一项 + `FlightDynamics.step` 里消费它；界面按需加按钮 |
| 摇杆 / 实体操作台 | 只调 `press` / `release` / `setAxis`，不碰动力学 |
| 实体操作件的**模型动作**（推杆前推后拉、摇杆偏折） | 见 [`flight-controls-model-motion.md`](flight-controls-model-motion.md)：只写关节节点的局部变换，不碰动力学 |
| 座舱底座后加一枚按钮 / 改文案 | `CockpitControlLayout` 加一项 `Button`（几何与可点集合同源，可点的面自动跟着长）+ `CockpitControlDeck.press` 加一个分支；不用动渲染与遮挡 |
| 摇杆加一种模式 | `CockpitStickMode` 加一项 + `CockpitStickMapping.channels` 加一个映射分支（唯一权威，别在 rig 里写 `if`） |
| 换手感（更快 / 更重） | 只改 `FlightDynamics` 顶部常数表 |
| 换承载模型（相机飞行代替天球旋转） | 只改 `SkyFlightRig`，其余模块不动 |
| 新画质档 | `SkyPanoramaQuality` 加一项 + 生成资产 + 想清"哪类环境默认用它"（`SkyQualitySettings` 的默认参数） |
| 星尘光条更长 / 更密 / 更亮 | 只改 `StarDustField` 顶部常数（`WORLD_PARTICLE_COUNT` / `MAX_STREAKS_PER_WINDOW` / `INTENSITY_*`）与 `StarDustLengthTable`，对照表见 [`star-dust-tuning.md`](star-dust-tuning.md) |
| 星尘换画法（例如拖尾换成粒子系统） | 只改 `StarDustMesh`，模型层不动 |

---

## 10. 明确不做（本版）

- ❌ 滚转引起的世界倾斜（玩家身体不动，只转天球，无晕动）
- ❌ 太空滑行（松手必须能停）
- ❌ 超巡 / 跃迁 / 分级星图（`navigation.md` 的设计，尚未实现）
- ❌ 燃料、受损、战斗

### 航程与近距离读数（2026-12-27）

驾驶台与 HUD 的本局位移以米输入。英中文共用每光年的米数，超过 0.1 光年时用光年及其量级，中文另有亿公里一级，覆盖系内飞行。星图的航段距离直接以光年计算。两项在单段直飞时应数量级吻合。中途转向后，当前位置相对本局起点的位移可以小于全部航段之和。飞行积分、存档和导航目标保持物理量，不从舍入后的文本反算。

中心天体读观测距离，行星与卫星读轨道半径。近于 0.01 AU 的非零距离按公里或米展示。只有类型为卫星的目标才显示「绕母行星」。观测距离精确到千米以下，不能因 AU 精度显示成零。依据 [BUG-0434](../bugs/BUG-0434-distance-labels.md)。
