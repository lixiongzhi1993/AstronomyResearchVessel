package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleStroke
import com.spacetraveler.drive.SpeedBand
import com.spacetraveler.drive.TierController

/**
 * 飞船驾驶的**离散操作**。
 *
 * ## 这是要绑定到模拟驾驶操作台的对外契约
 *
 * 后期把实体操作台接上来时，只需把摇杆 / 按钮 / 拨杆映射到这些操作上，
 * 不需要认识飞行动力学、渲染或平板界面。反过来，飞行动力学也不认识"谁按的"。
 *
 * 命名一律用"玩家看到的效果"，不是"绕哪个轴转多少度"：
 * 操作台装配时按语义接线，换一套轴定义也不会接错。
 */
enum class FlightOperation {

    /** 前进（沿船头方向加速）。 */
    FORWARD,

    /** 后退（沿船头反方向）。 */
    BACKWARD,

    /** 左平移（不改变船头朝向）。 */
    STRAFE_LEFT,

    /** 右平移。 */
    STRAFE_RIGHT,

    /** 上平移（垂直向上，与船体朝向无关的"升"）。 */
    STRAFE_UP,

    /** 下平移。 */
    STRAFE_DOWN,

    /** 左转向（偏航，船头向左）。 */
    YAW_LEFT,

    /** 右转向。 */
    YAW_RIGHT,

    /** 上转向（俯仰，船头抬起）。 */
    PITCH_UP,

    /** 下转向。 */
    PITCH_DOWN,

    /** 左翻滚（绕船头轴逆时针）。 */
    ROLL_LEFT,

    /** 右翻滚。 */
    ROLL_RIGHT,

    /** 全停：清掉所有输入，速度按惯性衰减到 0（油门不变）。 */
    STOP,
}

/**
 * 连续轴。给**模拟量**输入用（摇杆、扳机、拨杆）。
 *
 * 离散的 [FlightOperation] 最终也会被折算成这些轴；两种输入共存，
 * 所以操作台可以一部分用按钮、一部分用摇杆，不需要改动力学。
 *
 * 取值范围一律 `-1..1`（[FlightAxis.THROTTLE] 为 `0..1`），正方向见各常量注释。
 */
enum class FlightAxis {

    /** 偏航：+1 = 右转。 */
    YAW,

    /** 俯仰：+1 = 抬头。 */
    PITCH,

    /** 翻滚：+1 = 右翻滚。 */
    ROLL,

    /** 左右平移：+1 = 右。 */
    STRAFE_HORIZONTAL,

    /** 升降平移：+1 = 上。 */
    STRAFE_VERTICAL,

    /** 前后：+1 = 前进。 */
    LONGITUDINAL,

    /** 油门：0 = 停，1 = 常规速度满推。 */
    THROTTLE,
}

/**
 * 模拟轴的**来源**。同一条轴可能有多个来源同时想要，[priority] 大的生效。
 *
 * ## 为什么需要它
 *
 * 实体摇杆、平板轮盘 / 滑条、自动驾驶（航线 / 出航绕行 / 跃迁对准）、调试摆位
 * 都会写 [FlightAxis]。以前是"谁最后写谁赢"，于是手握着杆时另一路写同一轴，
 * 杆模型会在手下跳走（2026-12-09 审查 R2）。
 *
 * ## 优先级（数值大者胜）
 *
 * | 来源 | 说明 |
 * | --- | --- |
 * | [MANUAL] | 玩家亲手：实体摇杆、未来的操作台、调试 `cockpit move`（走同一档） |
 * | [TABLET_PAD] | 平板两个轮盘 |
 * | [TABLET_SLIDER] | 平板横向翻滚滑条（与轮盘分开一格：滚转模式下两者都写 `ROLL`） |
 * | [AUTOPILOT] | 航线 / 出航绕行 / 接近对准。每帧开头先清，只在本帧写过才生效 |
 * | [DEBUG] | 调试摆位 `cockpit stick`。优先级最低：航线在跑时先 `route stop` |
 *
 * ## 让出 ≠ 写 0
 *
 * 写 0 是"我要这一轴停在 0"，会压住优先级更低的来源；[FlightControl.releaseAxis]
 * 是"我不要这一轴了"。**手松开必须让出**，否则自动控制永远接不上（审查 R1）。
 *
 * @property priority 数值越大优先级越高；枚举声明顺序就是优先级从高到低
 */
enum class FlightAxisSource(val priority: Int) {
    /** 玩家亲手：实体摇杆 / 操作台 / 调试 `cockpit move`。 */
    MANUAL(50),

    /** 平板转向 / 平移轮盘。 */
    TABLET_PAD(40),

    /** 平板横向翻滚滑条。 */
    TABLET_SLIDER(30),

    /** 自动驾驶：航线、出航绕行、接近对准。 */
    AUTOPILOT(20),

    /** 调试摆位（`cockpit stick`）。 */
    DEBUG(10),
    ;

    companion object {
        /**
         * 按优先级从高到低排列的来源（读 [FlightInputState.axisValue] 用）。
         *
         * 用 `lazy` 而不是常量初始化器：枚举的 `entries` 在类初始化期间不保证可用。
         */
        val byPriority: List<FlightAxisSource> by lazy { entries.sortedByDescending { it.priority } }
    }
}

/**
 * 一帧的驾驶输入（不可变快照，`-1..1`）。
 *
 * 由 [FlightInputState] 把离散操作与模拟轴合并出来；[FlightDynamics.step] 只读它。
 * 这样"输入从哪来"与"怎么积分"是分开的：单测可以直接构造任意输入。
 *
 * @param yaw 偏航，+1 = 右转
 * @param pitch 俯仰，+1 = 抬头
 * @param roll 翻滚，+1 = 右翻滚
 * @param strafeRight 右平移，+1 = 右
 * @param strafeUp 上平移，+1 = 上
 * @param longitudinal 前后，+1 = 前进
 * @param throttle 油门 0..1
 * @param targetForwardSpeedKmPerSecond **目标前进速度**（km/s，带符号）。
 *   `null` = 用 `longitudinal × 巡航速度` 的旧语义（纯按钮驱动）；
 *   非 `null` = 推力滑块已经给出了绝对速度，[longitudinal] 只作为按钮微调叠加在上面。
 *   这个字段是档位化飞行的接口：档位知道"0.5 行程 = 300 km/s"，动力学不需要知道。
 * @param forwardAccelerationFraction 前进轴的**操控行程**（`0..1`）：决定加速度大小，
 *   与 [targetForwardSpeedKmPerSecond] 是两件事（行程 1 = 满加速度）。
 *   `null` = 由 [longitudinal] / 是否给了绝对目标速度推断（按钮驱动时的默认）。
 * @param forwardSpeedRangeKmPerSecond 本档的前进速度参照量程（km/s，正数）：
 *   加速度上限 = 它 ÷ `AccelerationModel.FULL_RAMP_SECONDS`。
 *   默认 0 = 动力学用 [FlightDynamics.CRUISE_SPEED_KM_PER_SECOND]。
 * @param brakeFraction 减速行程（`0..1`）：杆**从远端往回拉了多少**，决定减速加速度。
 *   见 [ThrottleLever.brakeFraction]。`null` = 用满行程（旧行为）。
 * @param holdsForwardSpeed 是否**保持当前前进速度不变**。
 *   杆停在降档档位时由 [FlightInputState] 置 true：那一段是"要不要降档"的表达，
 *   不是"要多快"的表达；已在最低档时不能再把它读成"刹到 0"
 *   （否则降档后杆还停在原地，飞机会一路停死，玩家会以为杆坏了）。
 */
data class FlightInput(
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val roll: Float = 0f,
    val strafeRight: Float = 0f,
    val strafeUp: Float = 0f,
    val longitudinal: Float = 0f,
    val throttle: Float = 1f,
    val targetForwardSpeedKmPerSecond: Float? = null,
    val forwardAccelerationFraction: Float? = null,
    val forwardSpeedRangeKmPerSecond: Float = 0f,
    val brakeFraction: Float? = null,
    val holdsForwardSpeed: Boolean = false,
    /** 实体推杆用刻度行程控制实际速度，其他输入仍用原加速度模型。 */
    val throttleStroke: ThrottleStroke? = null,
) {
    companion object {
        /** 无输入、油门满档的静止状态。 */
        val NONE = FlightInput()
    }
}

/**
 * 把离散操作 / 模拟轴合并成 [FlightInput] 的**唯一状态机**。
 *
 * ## 为什么合成放这里
 *
 * 平板按钮与未来的操作台都只调 [press] / [release] / [setAxis]；
 * 合并规则（同一轴的正反操作互相抵消、[FlightOperation.STOP] 清场）只有一份。
 * 如果每个输入源自己算，会出现"按钮按下时摇杆被忽略"这类只在真机上复现的怪现象。
 */
class FlightInputState {

    /** 当前按下的操作。用枚举集合，天然幂等：重复 press 不会叠加。 */
    private val pressedOperations = mutableSetOf<FlightOperation>()

    /** 模拟轴的**来源意图**：[FlightAxis] → 每个来源一格（按 [FlightAxisSource.ordinal] 索引）。 */
    private val axisIntents = HashMap<FlightAxis, FloatArray>()

    /** 油门（0..1），默认 1（常规速度满推）。 */
    private var throttleFraction: Float = 1f

    /**
     * 推力滑块的位置（`0..1`，含降档 / 后退 / 行程 / 越界四段）。
     *
     * 默认停在[ThrottleLever.ZERO_SPEED_POSITION]（杆的正中 = 零速），
     * 与"刚进驾驶台时飞船静止"一致。**它不回弹**，是操作台上独立的一根杆。
     */
    private var throttleLeverPosition: Float = ThrottleLever.ZERO_SPEED_POSITION
    private var cockpitSpeedLever: Float? = null

    /**
     * 计算前后输入时使用的档位。
     *
     * 由 `FlightSession` 的 [TierController] 在每次升档 / 降档时调 [setTier] 写入。
     * 这里保留一份而不是每次去问控制器，是因为 [snapshot] 要能被独立调用（单测、日志），
     * 不应该依赖"控制器刚好已经推进过这一帧"。
     */
    private var tier: ThrottleTier = ThrottleTier.SUBLIGHT

    /**
     * 行星系超巡的**实际速度区间**（按当前所在行星系尺度定标，见 `SystemCruiseBand`）。
     *
     * 默认 = 虚空区间（`0.001c … 200.1c`）。抵达行星系时由组合根写入该系的区间，
     * 离开后写回 [SystemCruiseBand.DEFAULT]。
     *
     * ## 为什么存在输入层而不是档位枚举里
     *
     * 档位枚举是**无状态的常量表**，而"这个小系能开多快"是**场景状态**。
     * 把它塞进枚举就得让枚举读会话，或者做成全局可变单例 —— 前者破坏"档位只描述档位"，
     * 后者谁都改、无法定位谁写坏的（见 `modular-decoupling.mdc`）。
     * 输入层本来就是"档位 + 杆位"的解释者，放这里最自然：一处写、一处读。
     */
    private var supercruiseBand: SpeedBand = SystemCruiseBand.DEFAULT

    /**
     * 写入行星系超巡区间。
     *
     * 幂等：值没变就什么都不做（组合根每帧都会同步一次，见 `updateSupercruiseBand`）。
     * **只影响超巡**，其他档位的区间仍是静态表里的值。
     *
     * @param band 新区间（km/s）；`max <= min` 这类非法值被忽略（保留旧值）
     */
    fun setSupercruiseBand(band: SpeedBand) {
        if (!(band.max > band.min) || !band.max.isFinite() || !band.min.isFinite()) return
        if (band == supercruiseBand) return
        supercruiseBand = band
    }

    /** 当前超巡区间（km/s）。界面显示"本档上限"与单测用。 */
    fun supercruiseBand(): SpeedBand = supercruiseBand

    /**
     * 某一档**当前生效**的速度区间。
     *
     * 只有 [ThrottleTier.SUPERCRUISE] 会被替换成按系定标的那一份；其余档位直接读枚举表。
     * 所有"杆位 → 速度"的换算都必须走这里，否则小系里仍会按 200c 解释杆位。
     *
     * @param tier 档位
     * @return 速度区间（km/s）
     */
    fun bandOf(tier: ThrottleTier): SpeedBand =
        if (tier == ThrottleTier.SUPERCRUISE) supercruiseBand else tier.speedBandKmPerSecond()

    /** 按下一个离散操作。 */
    fun press(operation: FlightOperation) {
        if (operation == FlightOperation.STOP) {
            releaseAll()
            return
        }
        pressedOperations += operation
    }

    /** 松开一个离散操作。 */
    fun release(operation: FlightOperation) {
        pressedOperations -= operation
    }

    /**
     * 清掉全部输入，并**把推力杆收回行程零点**。
     *
     * ## 为什么推力杆也要收回
     *
     * 推力杆不回弹，所以"只清按钮"是停不下来的：杆停在 0.5 就意味着目标速度
     * 仍是本档的一半，玩家按了红色的「全停」，飞船却继续加速 —— 这是最危险的一类
     * 交互缺陷（玩家以为已经停了）。所以全停 = 松手 **+ 收油**。
     *
     * ## 不动什么
     *
     * 不动油门倍率（[setThrottle]）：那是操作台上独立的旋钮，全停不表示"关引擎"。
     * 输入层不动档位。显式全停由 FlightSession 在帧线程退出跃迁或超巡。
     */
    fun releaseAll() {
        pressedOperations.clear()
        axisIntents.clear()
        stopThrottleLever()
    }

    /**
     * 把推力杆收到行程零点（本档 0 速度 / 超巡 0.001c）。
     *
     * 与 [releaseAll] 分开是为了让"复位"与"松手"可以分别调用：
     * 跃迁落点、异常恢复会用 [releaseAll]，而单独归零杆位只在 UI 的"回到怠速"用。
     */
    fun stopThrottleLever() {
        setThrottleLever(resetLeverPosition(tier))
    }

    /**
     * 设置一个模拟轴（默认来源 [FlightAxisSource.MANUAL]）。
     *
     * 保留两参版本是因为测试替身与调试脚本只需要"给个值"；产品代码应写清来源。
     *
     * @param value `-1..1`；超出范围会被夹紧（防止操作台给出越界值把姿态积分炸掉）
     */
    fun setAxis(axis: FlightAxis, value: Float) = setAxis(FlightAxisSource.MANUAL, axis, value)

    /**
     * 按**来源**设置一个模拟轴。
     *
     * 同一条轴可以同时被多个来源持有，[snapshot] 取优先级最高的一份；
     * 来源之间不互相清除 —— 让出走 [releaseAxis] / [releaseSource]。
     *
     * @param source 来源（优先级见 [FlightAxisSource]）
     * @param axis 轴；[FlightAxis.THROTTLE] 会转给 [setThrottle]（油门不是"来源意图"，
     *   只有一个值，平板推力杆是唯一写者）
     * @param value `-1..1`；超出会被夹紧
     */
    fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) {
        if (axis == FlightAxis.THROTTLE) {
            setThrottle(value)
            return
        }
        val slots = axisIntents.getOrPut(axis) { emptySlots() }
        slots[source.ordinal] = value.coerceIn(-1f, 1f)
    }

    /**
     * 一个来源让出某一条轴。
     *
     * 让出后该轴落到下一个持有它的来源；都没有就是 0。**幂等**：没持有过也安全。
     *
     * @param source 让出的来源
     * @param axis 轴
     */
    fun releaseAxis(source: FlightAxisSource, axis: FlightAxis) {
        axisIntents[axis]?.set(source.ordinal, NO_INTENT)
    }

    /**
     * 一个来源让出它持有的**全部**轴。
     *
     * 用在"手松开 / 收起驾驶组件 / 平板回中 / 一帧结束"这些"不再控制"的时刻。
     * **不要**用写 0 代替它：写 0 会压住优先级更低的来源。
     *
     * @param source 让出的来源
     */
    fun releaseSource(source: FlightAxisSource) {
        for (slots in axisIntents.values) slots[source.ordinal] = NO_INTENT
    }

    /** 让出一个来源的若干条轴（等价于逐条 [releaseAxis]）。 */
    fun releaseAxes(source: FlightAxisSource, vararg axes: FlightAxis) {
        for (axis in axes) releaseAxis(source, axis)
    }

    /** 一条轴的来源槽位，全部为空。 */
    private fun emptySlots(): FloatArray = FloatArray(FlightAxisSource.entries.size) { NO_INTENT }

    /**
     * 读取一个模拟轴**当前生效**的值（`-1..1`）。
     *
     * 与 [snapshot] 读的是同一份来源表（优先级最高者），所以显示件（座舱实体摇杆、
     * 仪表台托盘）看到的和动力学用的一致。**它参与动力学** —— 需要"只看显示件自己"
     * 的值时不要用它，直接读部件状态（2026-12-09 审查 R7：旧注释写成"不参与动力学"，
     * 与实现相反）。
     */
    fun axis(axis: FlightAxis): Float = axisValue(axis)

    /** 设置油门（0..1）。 */
    fun setThrottle(fraction: Float) {
        throttleFraction = fraction.coerceIn(0f, 1f)
    }

    /**
     * 设置推力滑块位置（0..1）。
     *
     * 与 [setThrottle] 是**两个不同的东西**，别合并：
     * - [setThrottle] 是"油门倍率"，一个系数；
     * - 本方法是"推力杆推到哪"，四段分区（降档 / 后退 / 行程 / 越界）里的具体含义
     *   由 `ThrottleLever` 解释。合并会让"零位置"同时意味着"没油门"与"要降档"。
     *
     * @param position `0..1`；超出会被夹紧
     */
    fun setThrottleLever(position: Float, speedLever: Float? = null) {
        throttleLeverPosition = position.coerceIn(0f, 1f)
        cockpitSpeedLever = speedLever
    }

    /** 当前推力滑块位置（0..1）。HUD 与调试日志用。 */
    fun throttleLever(): Float = throttleLeverPosition

    /**
     * 换档。
     *
     * 换档时**滑块位置不变**（杆还是那根杆），但它代表的速度会按新档位重新解释
     * ——这是"升档后立刻更快"的来源。正常流程由 [TierController] 决定何时调它，
     * 界面与落点逻辑不要自己算档位。
     *
     * @param newTier 新档位
     */
    fun setTier(newTier: ThrottleTier) {
        tier = newTier
    }

    /** 当前用于解释滑块位置的档位。 */
    fun tier(): ThrottleTier = tier

    /**
     * 该档位的"推力杆行程零点"位置。
     *
     * 亚光速 / 超巡是 [ThrottleLever.ZERO_SPEED_POSITION]（杆的正中 = 0 速度；
     * 超巡因为 `v_min > 0`，正中是其最低速 0.001c）；跃迁档没有后退区，
     * 零点落到降档档位边界（Min）。
     *
     * @param tier 档位
     */
    private fun resetLeverPosition(tier: ThrottleTier): Float = ThrottleLever.zeroPosition(tier)

    /** 当前油门（0..1）。 */
    fun throttle(): Float = throttleFraction

    /**
     * 合并出当前帧输入。
     *
     * 合并规则：**离散操作与模拟轴相加后夹紧**，正反操作同时按下时互相抵消。
     * 相加而不是取代，是因为真实操作台可能同时有"按钮点动"和"摇杆模拟"两路：
     * 两者同向时应该更用力，反向时互相抵消；正反两个按钮卡住也不会变成"一直向右"。
     *
     * ## 跃迁档「只能向前」（负责人 2026-11-01）
     *
     * > 低速和行星系内巡航可以转向 / 倒退 / 平移，但跃迁状态只能向前。
     *
     * 所以跃迁档把转向 / 平移 / 翻滚**在输入层归零**，而不是靠上层每处去判档：
     *
     * | 自由度 | 跃迁档 | 归零在哪 |
     * | --- | --- | --- |
     * | 前进 | 唯一可用 | —— |
     * | 后退 | 无（`reverseSpeedKmPerSecond` 恒 0） | `ThrottleLever.hasReverseSpeed` |
     * | 转向 / 翻滚 | 无（姿态由自动对准独占） | 本函数 |
     * | 平移 | 无（跃迁尺度上等于 0） | 本函数 |
     *
     * 只归零输入、**不禁止按键**：`press` / `signedBy` 的状态照旧累积，
     * 这样退出跃迁（落回超巡）的那一帧玩家手里的操作立刻恢复生效，
     * 不会出现"松手重按才动"。
     */
    fun snapshot(): FlightInput {
        val maneuverLocked = tier.isJump
        // 跃迁档的姿态由 `FlightSession.applyWarpAlignment` 独占：
        // 玩家的转向输入若还留着，会与自动对准抢同一个自由度（表现为船头抖动）
        val yaw =
            if (maneuverLocked) {
                0f
            } else {
                axisValue(FlightAxis.YAW) + signedBy(FlightOperation.YAW_RIGHT, FlightOperation.YAW_LEFT)
            }
        val pitch =
            if (maneuverLocked) {
                0f
            } else {
                axisValue(FlightAxis.PITCH) + signedBy(FlightOperation.PITCH_UP, FlightOperation.PITCH_DOWN)
            }
        val roll =
            if (maneuverLocked) {
                0f
            } else {
                axisValue(FlightAxis.ROLL) + signedBy(FlightOperation.ROLL_RIGHT, FlightOperation.ROLL_LEFT)
            }
        // 平移量程固定在 100 km/s 量级（`FlightDynamics.STRAFE_SPEED_RATIO`），
        // 相对跃迁档 1e16–1e22 km/s 的前进速度等于 0；给输入只会让窗外画面莫名横移
        val strafeRight =
            if (maneuverLocked) {
                0f
            } else {
                axisValue(FlightAxis.STRAFE_HORIZONTAL) +
                    signedBy(FlightOperation.STRAFE_RIGHT, FlightOperation.STRAFE_LEFT)
            }
        val strafeUp =
            if (maneuverLocked) {
                0f
            } else {
                axisValue(FlightAxis.STRAFE_VERTICAL) +
                    signedBy(FlightOperation.STRAFE_UP, FlightOperation.STRAFE_DOWN)
            }
        // 前后有两个来源，语义不同、必须分开给动力学：
        // - `longitudinal`：按钮点动，留给未来的实体操作台，单位是"满巡航速度的比例"；
        // - `targetForwardSpeedKmPerSecond`：推力滑块给出的**绝对速度**（档内量程由档位决定）。
        // 动力学把前者叠加到后者上；若只给后者，滑块就是唯一的速度来源。
        // 跃迁档没有后退（`ThrottleLever.hasReverseSpeed` 为 false），按钮点动也要跟着只许正向：
        // 否则"按一下后退键"会绕过速度区间直接给出负的前进速度。
        val longitudinalRaw =
            axisValue(FlightAxis.LONGITUDINAL) + signedBy(FlightOperation.FORWARD, FlightOperation.BACKWARD)
        val longitudinal = if (maneuverLocked) longitudinalRaw.coerceAtLeast(0f) else longitudinalRaw
        val band = bandOf(tier)
        val stroke = cockpitSpeedLever?.let { ThrottleStroke(tier, band, it) }
        val speedPosition = stroke?.target ?: throttleLeverPosition
        val leverForward = ThrottleLever.forwardSpeedKmPerSecond(tier, speedPosition, band)
        val leverReverse = ThrottleLever.reverseSpeedKmPerSecond(tier, speedPosition, band)
        // 降档档位不是速度指令：杆停在那里表示"我要降档"（或已在最低档时"别动"）。
        // 把它读成目标速度会让"降档后杆还停在原处"变成"刹到零并停死"。
        val inDownshiftZone = ThrottleLever.isInDownshiftZone(throttleLeverPosition)
        return FlightInput(
            yaw = yaw.coerceIn(-1f, 1f),
            pitch = pitch.coerceIn(-1f, 1f),
            roll = roll.coerceIn(-1f, 1f),
            strafeRight = strafeRight.coerceIn(-1f, 1f),
            strafeUp = strafeUp.coerceIn(-1f, 1f),
            longitudinal = longitudinal.coerceIn(-1f, 1f),
            throttle = throttleFraction,
            targetForwardSpeedKmPerSecond = (leverForward + leverReverse).toFloat(),
            // 加速度由**杆离零速点多远**决定：推到哪儿 = 多快到位，这是"加速度式操控"的核心
            forwardAccelerationFraction = ThrottleLever.travelFraction(tier, throttleLeverPosition),
            // 减速由**杆拉回多少**决定：越靠近零速区，刹车越狠（`brakeFraction` 注释有推导）
            brakeFraction = ThrottleLever.brakeFraction(tier, throttleLeverPosition),
            // 本档的参照量程：加速度上限 = 它 ÷ 斜坡时间（见 `AccelerationModel`）
            forwardSpeedRangeKmPerSecond = band.max.toFloat(),
            holdsForwardSpeed = inDownshiftZone,
            throttleStroke = stroke,
        )
    }

    /**
     * 一对相反离散操作的净输入：正方向按下 +1，负方向按下 −1，同时按下 0。
     *
     * @param positive 正方向操作（例如 [FlightOperation.FORWARD]）
     * @param negative 反方向操作（例如 [FlightOperation.BACKWARD]）
     */
    private fun signedBy(positive: FlightOperation, negative: FlightOperation): Float =
        (if (positive in pressedOperations) 1f else 0f) - (if (negative in pressedOperations) 1f else 0f)

    /**
     * 某条轴**当前生效**的值：优先级最高的持有者那份，没人持有就是 0。
     *
     * @param axis 轴
     * @return `-1..1`
     */
    private fun axisValue(axis: FlightAxis): Float {
        val slots = axisIntents[axis] ?: return 0f
        for (source in FlightAxisSource.byPriority) {
            val value = slots[source.ordinal]
            if (!value.isNaN()) return value
        }
        return 0f
    }

    private companion object {
        /**
         * "这个来源不持有这一轴"。
         *
         * 用 `NaN` 而不是 -2 之类的哨兵：杆位合法域是闭区间 `-1..1`，
         * `NaN` 不可能是一个真实输入，读漏判时也不会被当成 0 而静默改变优先级。
         */
        const val NO_INTENT: Float = Float.NaN
    }
}

/**
 * 驾驶操作接口：**上层唯一允许碰的入口**。
 *
 * 平板驾驶台、调试脚本、未来的模拟驾驶操作台都实现/调用这一组方法。
 * 它不暴露任何飞行动力学的内部状态，所以换积分算法、加辅助阻尼都不会影响接线。
 */
interface FlightControl {

    /** 按下操作（幂等）。 */
    fun press(operation: FlightOperation)

    /** 松开操作（幂等）。 */
    fun release(operation: FlightOperation)

    /**
     * 清掉所有输入，并把推力杆收回行程零点（不含油门倍率）。
     *
     * 收回杆位的原因见 `FlightControl.releaseAll`：杆不回弹，只清按钮是停不下来的。
     */
    fun releaseAll()

    /**
     * 设置模拟轴。
     *
     * @param axis 轴
     * @param value `-1..1`（[FlightAxis.THROTTLE] 为 `0..1`）
     */
    fun setAxis(axis: FlightAxis, value: Float)

    /**
     * 按**来源**写一条模拟轴（优先级见 [FlightAxisSource]）。
     *
     * 同一条轴可以由多个来源同时持有：手 > 平板轮盘 > 平板滑条 > 自动驾驶 > 调试。
     * 默认实现退化成 [setAxis]（当成 [FlightAxisSource.MANUAL]），测试替身不必重写。
     *
     * @param source 来源
     * @param axis 轴
     * @param value `-1..1`（[FlightAxis.THROTTLE] 为 `0..1`）
     */
    fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) = setAxis(axis, value)

    /** 让出一个来源在某一条轴上的持有（幂等）。默认空实现。 */
    fun releaseAxis(source: FlightAxisSource, axis: FlightAxis) {}

    /**
     * 「归零 = 让出」的写轴入口：`value == 0` 时调 [releaseAxis]，否则调 [setAxis]。
     *
     * 为什么需要它：轴值 `0f` 是**合法意图**（"这条轴就停在 0"），不是让出。高优先级来源
     * （手 / 平板轮盘 / 平板滑条）写一次 `0` 会永久压住低优先级的 [FlightAxisSource.AUTOPILOT]
     * —— 玩家看到的正是"自动驾驶算了转向、船却不动"（BUG-0347）。所以任何"把某条轴归零"
     * 的用户入口都必须走这里，不能直接 `setAxis(source, axis, 0f)`。
     *
     * @return 是否写下了意图：`true` = 已写（[setAxis]）；`false` = 已让出（[releaseAxis]）
     */
    fun setAxisOrRelease(source: FlightAxisSource, axis: FlightAxis, value: Float): Boolean {
        // 用 `== 0f` 而不是 `< 1e-6f`：要拦的正是"显式归零"这一种意图，微小非零仍是动作
        if (value == 0f) {
            releaseAxis(source, axis)
            return false
        }
        setAxis(source, axis, value)
        return true
    }

    /** 让出一个来源持有的**全部**轴（幂等）。松手 / 收起 / 一帧结束用。 */
    fun releaseSource(source: FlightAxisSource) {}

    /** 让出一个来源的若干条轴（等价于逐条 [releaseAxis]）。 */
    fun releaseAxes(source: FlightAxisSource, vararg axes: FlightAxis) {
        for (axis in axes) releaseAxis(source, axis)
    }

    /** 设置油门（0..1）。 */
    fun setThrottle(fraction: Float)

    /**
     * 设置推力滑块位置（0..1）。
     *
     * 与 [setThrottle] 不同：这是操作台上那根**不回弹的推力杆**，
     * 四段分区（降档 / 后退 / 行程 / 越界）的含义见 `ThrottleLever`。
     *
     * @param position `0..1`；超出会被夹紧
     */
    fun setThrottleLever(position: Float)

    /**
     * 读取一条模拟轴**当前生效**的值（`-1..1`）。
     *
     * 与 [snapshot] 同源（优先级最高的来源），显示件用它与动力学保持一致。
     * 默认实现返回 0，没有实现这条能力的飞行控制也能被显示层安全读取。
     *
     * @param axis 轴
     * @return 当前轴值；没有来源持有时为 0
     */
    fun axis(axis: FlightAxis): Float = 0f

    /** 当前推力滑块位置（0..1）。HUD 与调试日志用，不参与动力学。 */
    fun throttleLever(): Float

    /** 当前档位。HUD 与调试日志用；换档由 `FlightSession.setTier` 负责。 */
    fun tier(): ThrottleTier

    /**
     * 标记"这是玩家亲手输入"（不是自动驾驶 / 调试航线写的）。
     *
     * **玩家输入的入口**都要调它：平板轮盘 / 滑条 / 推力杆 / 全停，以及实体摇杆开始驱动的那一刻。
     * 自动驾驶的 `ShipOperations` 与调试摆位不调，于是组合根可以据此判
     * "航线运行中玩家动了操纵 ⇒ 退出自动驾驶"。
     *
     * 默认空实现：不关心这件事的实现（测试替身、调试脚本）不必重写。
     */
    fun noteManualInput() {}

    /** 玩家接管速度时保留新杆位。自动驾驶的杆位回读不调用此入口。 */
    fun noteManualThrottleInput() = noteManualInput()
}

