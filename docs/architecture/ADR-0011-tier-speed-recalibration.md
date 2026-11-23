# ADR-0011：档位换算时的速度重标定 —— 跨档速度不能靠斜坡追

- 状态：**已采纳（2026-11-01）**；档位**划分依据**已被 2026-11-15 的
  [距离分级改版](../changes/2026-11-15-distance-governed-warp-tiers.md) 取代（本文仍有效的部分：
  降档 1 s 过渡、`travelledLightYears` 按真实速度累加、退出路径返回新状态）
- 决策者：项目负责人（降档语义与 1 s 过渡）、Agent（数值与实现）
- 影响范围：`flight/`（`FlightVelocity`、`AccelerationModel`、`TierController`、`FlightSession`）、HUD 速度读数、跃迁里程
- 上位约束：[`ADR-0003`](ADR-0003-space-scale-and-coordinates.md)（语义双精度 / 渲染单精度）、[`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) M2 验收项
- 实测环境：PICO 模拟器 `swan_oversea_x86_64`（Android 16 / `emulator-5554`）

---

## 1. 问题：降档后"巡航速度无法下降到低速"

负责人在模拟器上把推力杆推到底升到星系团跃迁，再拉到底降档，档位确实回到了亚光速，
但速度停在 `1.2006630911332529×10²⁰ km/s`（≈ 1.27×10⁷ Mly/s）**再也不动**。

现场日志（同一进程，`FLIGHT-TIER` / `FLIGHT-INPUT`）：

```
15:46:01.481  FLIGHT-TIER: JUMP_CLUSTER → JUMP_GALAXY  杆位=0.017  判定速度=1.201e+20 km/s
15:46:01.509  FLIGHT-TIER: JUMP_GALAXY  → JUMP_SYSTEM  杆位=0.000  判定速度=1.201e+20 km/s
15:46:01.520  FLIGHT-TIER: JUMP_SYSTEM  → SUPERCRUISE  杆位=0.000  判定速度=1.201e+20 km/s
15:46:01.536  FLIGHT-TIER: SUPERCRUISE  → SUBLIGHT     杆位=0.000  判定速度=1.201e+20 km/s

15:46:02.005  FLIGHT-INPUT: 档位=SUBLIGHT 杆位=0.000 ... 速度=120066309113325290000.000 km/s
...
15:46:26.954  FLIGHT-INPUT: 档位=SUBLIGHT 杆位=0.500 ... 速度=120066309113325290000.000 km/s
```

三个可读出的事实：

1. 四档在 **55 ms** 内连跳（逐帧降一档），玩家看不到过程；
2. 每次迁移的**判定速度完全一样** —— 降档不碰速度；
3. 之后 25 s、200 多帧，速度**一个数字都没变**（不是慢，是冻结）。

## 2. 根因

### 2.1 主因：降档不重标定速度

档位只是"换一把尺子"：`ThrottleLever` 用同一个杆位在新档里算出新目标。
降档后目标是新档量级（亚光速 0–2998 km/s），但**当前速度还带着旧档量级**（1.2×10²⁰ km/s）。

`AccelerationModel` 的加速度上限取**新档**量程：

```
a_max = 新档量程 ÷ FULL_RAMP_SECONDS = 2997.9 ÷ 2.6 = 1153 km/s²
从 1.2×10²⁰ km/s 降到 0 需要 1.04×10¹⁷ 秒（≈ 33 亿年）
```

所以"让斜坡把它降下来"在物理上就不可能。

### 2.2 放大器：浮点分辨率吃掉了步长

| 存储类型 | 1.2×10²⁰ 处的 ULP | 亚光速档每帧步长（0.1 s） | 结果 |
| --- | --- | --- | --- |
| `Float` | 8.8×10¹² km/s | ≈ 115 km/s | `current + step` 逐位等于 `current` |
| `Double` | 16384 km/s | ≈ 115 km/s | 同样吞掉 |

**这条结论与直觉相反，必须写下来**：改成 `Double` 并不能修复本缺陷。
`Double` 的价值是把可表示余量放大 5.4×10⁸ 倍（符合 ADR-0003 与 M2 的"语义双精度"要求），
但只要速度**仍处在旧档量级**，任何新档量级的步长都会被舍入掉。

### 2.3 附带损害

- `travelledLightYears` 按 `1.2×10²⁰ km/s` 累加 → 每秒涨 1.27×10⁷ 光年，目标进度与剩余时间全错；
- 降档 55 ms 连跳四档，与设计文档「降档档位（1 s 过渡）」不符。

## 3. 决策

### 3.1 降档那一帧把前进速度**重标定**到新档（不是让斜坡追）

降档的语义是"回到安全态"，杆位就是"现在要多少速"。换尺子之后读数立刻按新尺子解释：

```
降档后 forwardKmPerSecond := 新档 + 当前杆位 算出的目标速度
```

升档方向**不**重标定 —— 那是设计意图（杆位重解释 ⇒ 立刻更快），由斜坡在
`FULL_RAMP_SECONDS` 内冲上去。这样"升档有过程、降档立即生效"不对称是故意的。

实现落点：`FlightSession.rescaleSpeedToTier`，由三条路径共用：

| 路径 | 调用点 |
| --- | --- |
| 状态机降档 | `advanceBy` 的 ⑥ 步（判档之后、积分之前） |
| 退出跃迁落回超巡 | `abortWarpToSupercruise`（抵达 / 错过 / 主动取消） |
| 调试 / 落点强制换档 | `FlightSession.setTier` |

### 3.2 降档逐级、每档按住 1 秒

`TierController.DOWNSHIFT_STEP_SECONDS = 1f`，与升档的
`OVERDRIVE_DWELL_SECONDS = 1.8f` 对称但更短（降档是回到安全态，允许更快）。
离开降档档位即清零，所以要连续按住。容差 `HOLD_TIME_EPSILON_SECONDS = 1e-3f`
用来吸收 60 fps 逐帧累加 `1/60f` 的浮点误差（否则要白等一帧）。

### 3.3 速度分量改 `Double`

落实 M2 验收项「用 `Double` 存语义速度」。`worldVelocityKmPerSecond()` /
`velocityInBodyKmPerSecond()` 在出口转回 `Float`（`Vec3` 仍是单精度，
位置在跃迁档本来就没有可信物理意义，见 ADR-0003 §4）。

## 4. 影响与代价

| 项 | 变化 |
| --- | --- |
| 降档手感 | 从"几乎不变 / 卡死"变成"1 秒降一档，落档瞬间速度按新尺子" |
| 升档手感 | 不变（仍由斜坡冲上去） |
| 内存 | 每个 `FlightVelocity` 多 12 字节，无关紧要 |
| 已知取舍 | 降档是**瞬时**减速，不播放减速过程；如果要可视化的"减速动画"，那是表现层的事，不要改回斜坡追速 |

## 5. 验证

- 单测（`./gradlew :app:testDebugUnitTest`，全套 390 条通过）：
  - `AccelerationModelTest`：锁住"Double 也吞步长"与"本档量级内斜坡真的在动"；
  - `TierControllerTest`：降档必须按住一秒、离开即重置；
  - `FlightSessionTierTest`：`降档后前进速度必须落回新档量级`（从 1e20 降到 ≤ 2998）、
    `降档逐级进行，不会一帧连降到底`。
- 模拟器：见本文 §1 的日志；修复后待负责人复测确认。

> 档位标注：单测为**已验证**；模拟器日志为**模拟器已验证**；
> 真机（Space Pro）尚未验证。

---

## 6. 修订（2026-11-01 傍晚）：降档归零、减速行程、负读数

负责人复测后给了三条更明确的语义，其中一条**推翻** §3.1 的降档取值方式：

| 规则 | 原（§3.1） | 现 |
| --- | --- | --- |
| 降档瞬间速度 | 重标定成"新档 + 当前杆位"的目标速度 | **直接归 0**，之后按杆位重新加速 / 减速 |
| 杆停在降档档位 | 按目标速度 0 处理（会一路刹到 0） | **保持当前速度不变**（`FlightInput.holdsForwardSpeed`） |
| 减速加速度 | 一律满行程（`BRAKE_AUTHORITY = 1`） | 按**杆从远端拉回多少**等比缩放（`ThrottleLever.brakeFraction`） |
| 后退时的 HUD 读数 | 合速度（永远非负） | **负值**（`FlightTelemetry.displaySpeedKmPerSecond`） |

### 6.1 为什么"归 0"比"落目标"更对

跨档时杆还在越界档附近 → 旧算法给出的"新档目标速度"是新档**满速**，
玩家读起来像"降档反而加速"。归 0 才是"回到这一档重新起步"。

§2.2 的结论仍然成立且是这条修订的前提：跨档量级差太大，**不能交给斜坡**，
必须当场改值（归 0 也是一种当场改值）。

### 6.2 两条路径仍然分开

| 事件 | 速度 | 实现 |
| --- | --- | --- |
| 降档（玩家拉杆 / 强制落档） | 归 0 | `FlightSession.resetForwardSpeedOnDownshift` |
| 抵达目标 | 归 0（**停靠**：船头正对目标） | `FlightSession.dockAtTarget` |
| 错过 / 主动取消 | 落到超巡档杆位的目标速度 | `FlightSession.rescaleSpeedToTier` |

跃迁"到站"有两种收尾：**抵达**（有目的地，停下来）与**错过 / 取消**（没有到站，
继续在超巡里飞）。取消时把速度清成 0 会让玩家以为掉进静止，所以取消/错过仍走重标定；
降档是"换尺子重新起步"，同样归 0。三条都是**当场改值**，区别只在改成什么。

> 修订（同日）：抵达原本也走"重标定到超巡目标速度"，与负责人要求的
> "跃迁跳出时停靠到恒星附近"冲突 —— 到站却还带着超巡满速往前冲。改为归 0。

### 6.3 减速行程的映射与安全底线

```
brakeFraction = (TRAVEL_ZONE_END − 杆位) ÷ (TRAVEL_ZONE_END − 零速点)   ，夹到 0..1
越界档（> 0.96）→ 1；降档档位 → 1；刚好 0.96 → 0（微调）；零速点 → 1
```

- 安全底线 `BRAKE_AUTHORITY_MIN = 1e-4`：行程算成 0 时速度仍会下降，不会冻在半路；
- "松手必须能停"改由**全停按钮收回杆位**保证（`FlightInputState.releaseAll`），
  不再依赖减速行程大小 —— 这是行为变化，写进 `design/flight-controls.md` §2.1。

### 6.4 验证（2026-11-01）

单测 409 条全绿，本轮新增/改写的用例：

| 用例 | 守的是什么 |
| --- | --- |
| `FlightSessionTierTest.降档那一帧前进速度直接归零` | 归 0 发生在降档那一帧 |
| `FlightSessionTierTest.杆停在降档档位时保持速度不变` | 降档档位不是"刹到 0" |
| `FlightSessionTierTest.降档后按杆位重新加速（不是停在零）` | 归 0 之后能重新起步 |
| `ThrottleTierTest.减速行程随杆拉回变大` | 刹车映射与单调性 |
| `ThrottleTierTest.降档档位覆盖整段最低行程` | 降档档位边界 |
| `AccelerationModelTest.减速步长按杆拉回的行程等比缩小` | 减速加速度真的受行程影响 |
| `AccelerationModelTest.减速行程为 0 也不许把加速度变成 0` | 安全底线 |
| `FlightTelemetryTest.后退时读数带负号` | HUD 负读数 |
| `StarDustFieldTest.巡航速度下拖尾必须看得见` · `天量级速度不会把拖尾算成零长度或 NaN` | 星尘轨迹反复消失的回归项 |
| `FlightSessionWarpTest.抵达后停靠在恒星附近并面向主星` | 抵达归 0 + 面向主星 |
| `FlightSessionWarpTest.充能前船头会自动转到目标方向` | 0.6 s 自动对准 |
| `WarpTargetingTest.瞄准锥边界在 8 度` · `兜底锥里取最近的可捕获目标` | 8° 瞄准 + 60° 兜底 |
| `FlightQuatSlerpTest.*`（6 条） | 对准用的姿态插值 |

### 6.5 附带修掉的真 bug：帧中间写 `state` 会被帧末积分覆盖

`advanceBy` 的顺序是"跃迁时间线 → 档位 → 积分 → 写回 `state`"。
旧实现里"退出跃迁要重标定速度"直接改 `mutableState.value`，
但帧末 `FlightDynamics.step(current, …)` 用的是**局部 `current`**，
随后 `mutableState.value = next` 把它盖回去 ——
于是 `rescaleSpeedToTier` 从未真正生效，跃迁档的 1e20 km/s 会被原样带进超巡档，
数值上再也降不下来（`Double` ULP 大于每帧步长）。

修法：退出路径改成**返回新状态**的纯函数（`exitWarpToSupercruise(state)`），
由 `advanceBy` 把它接在 `current` 上。**帧中间不许写 `mutableState.value`**，
这一条写进 `modular-decoupling.mdc` 的"单一所有者"精神里：帧内的真值是 `current`。


