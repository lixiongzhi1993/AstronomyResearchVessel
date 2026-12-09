package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.exp

/**
 * 速度推杆的**模型动作**：杆位 → `ThrottleSlide` 的局部 Z 平移。
 *
 * 口径来自 [`design/flight-controls-model-motion.md`](../../../../../docs/design/flight-controls-model-motion.md) §3：
 * `z = +0.070 − 0.140 × 杆位`（米）。**z 为负 = 前推**，因为 Stage 的正前方是 −Z。
 *
 * 这里只做换算、不夹「杆位该不该在这个值」——杆位的权威限位在 `ThrottleLever` /
 * `FlightInputState`，模型层只做防 NaN 的兜底（见模型动作文档 §3.5）。
 *
 * ## 为什么行程是 140 mm（2026-12-09 用户定）
 *
 * 旧值 70 mm 的手感被用户读成"推到底还没走满底座"。140 mm 是**滑块仍在槽内**的
 * 上限：滑块沿 Z 长 78 mm，槽半长 117 mm，滑架中心到 ±70 mm 时滑块外沿在 ±109 mm，
 * 还剩 8 mm 净空。握把（150 mm）会探出底板 11 mm，但握把底面比甲板顶高 12 mm，
 * 不会与槽端挡块相撞 —— 用户明确要求"底座不改"。
 *
 * 资产侧的 `THROTTLE_TRAVEL_M` 同步改成 0.140（`tools/asset/build_flight_controls.py`），
 * 只影响行程自检报告，不改网格。
 */
object CockpitThrottleMotion {

    /** 总行程（米）：资产侧 `THROTTLE_TRAVEL_M` 的同源常量，改行程只改这一处。 */
    const val TRAVEL_M: Float = 0.140f

    /** 半行程（米）：杆位 0.5 时滑架正好在资产静止位置。 */
    const val HALF_TRAVEL_M: Float = TRAVEL_M * 0.5f

    /**
     * 杆位换算成滑架相对静止位置的局部 Z 偏移（米）。
     *
     * @param lever 杆位 `0..1`（正中 0.5 = 零速）；越界被夹紧，非有限值当作静止（0）
     * @return `+0.070`（拉到底）… `−0.070`（推到最前）
     */
    fun slideOffsetM(lever: Float): Float {
        if (!lever.isFinite()) return 0f
        return HALF_TRAVEL_M - TRAVEL_M * lever.coerceIn(0f, 1f)
    }

    /** 由滑架偏移反算杆位（调试回读用）。 */
    fun leverOf(offsetM: Float): Float {
        if (!offsetM.isFinite()) return 0.5f
        return ((HALF_TRAVEL_M - offsetM) / TRAVEL_M).coerceIn(0f, 1f)
    }
}

/**
 * 飞行摇杆的**模型动作**：两个输入轴 → `StickPivot` 的旋转。
 *
 * ## 两轴接哪两个自由度（2026-12-03 用户定）
 *
 * 摇杆映射的是平板「转向轮盘」（上下左右），所以：
 *
 * | 输入 | 轴 | 画面 |
 * | --- | --- | --- |
 * | `FlightAxis.PITCH` | 绕本地 X | 杆顶前后倒（正 = 向后倒 = 抬头） |
 * | `FlightAxis.YAW` | 绕本地 Z | 杆顶左右倒（正 = 向左倒 = 左转） |
 *
 * **左右与偏航反号**：`+yaw` 是右转，而绕 +Z 的正角把杆顶推向 −X（左）。
 * 不反号的话画面会读成"往右推、杆往左倒"——这种错位只有真机握杆时才看得出来。
 *
 * ## 为什么不是「一个任意方向的锥」
 *
 * 机械事实是每轴 ±18° 的独立限位；`clampedToMaxAngle` 那种单锥夹紧会把对角行程
 * 从 25.46° 砍回 18°（少 30%），与资产不符（模型动作文档 §4.1）。
 *
 * ## 为什么 `qX · qZ` 而不是 `qZ · qX`
 *
 * 与真实二轴万向节一致（内环跟着外环走），对角位姿只差一个约 5.6° 的自转；
 * 换顺序握把会"自己扭"（模型动作文档 §4.2）。顺序不是纯数学等价。
 */
object CockpitStickMotion {

    /** 每轴最大偏折（弧度）：18°，与资产的几何限位同源。 */
    const val MAX_DEFLECTION_RADIANS: Double = 18.0 * Math.PI / 180.0

    /** 输入 → 俯仰角（弧度，先夹紧）。`+1` = 抬头。 */
    fun pitchRadians(input: Float): Double = clamp(input) * MAX_DEFLECTION_RADIANS

    /** 输入 → 左右偏折角（弧度，先夹紧）。`+1` = 右转 ⇒ 杆顶应向 +X 倒。 */
    fun lateralTiltRadians(input: Float): Double = -clamp(input) * MAX_DEFLECTION_RADIANS

    /**
     * 合成四元数 `q = qX(pitch) · qZ(lateral)`。
     *
     * 每帧从两个角重算，**不累乘**（累乘会因浮点误差与夹紧而漂移，松手回正后杆歪着）。
     *
     * @param pitchRadians 俯仰角（弧度，调用方已夹紧；这里只做防 NaN）
     * @param lateralRadians 左右偏折角（弧度）
     */
    fun rotation(pitchRadians: Double, lateralRadians: Double): DoubleQuat {
        val pitch = if (pitchRadians.isFinite()) pitchRadians else 0.0
        val lateral = if (lateralRadians.isFinite()) lateralRadians else 0.0
        return (DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, pitch) *
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Z, lateral)).normalized()
    }

    /** 便捷入口：两个输入轴直接给四元数（内部各自夹到 ±1 再换算）。 */
    fun rotationForInputs(pitchInput: Float, yawInput: Float): DoubleQuat =
        rotation(pitchRadians(pitchInput), lateralTiltRadians(yawInput))

    private fun clamp(value: Float): Double {
        if (!value.isFinite()) return 0.0
        return value.coerceIn(-1f, 1f).toDouble()
    }
}

/**
 * 右侧托盘里**小飞船的姿态指示**：跟随转向输入仰俯 / 左右偏转，松手回正中。
 *
 * 这是「姿态指示」而不是「飞船真实姿态」：真实姿态包含持续转向后的累积航向，
 * 而玩家要看的是"我现在往哪边在转、转了多少"。所以输入归零后模型必须**回到正前方**
 * （用户 2026-12-03 原话："停止转向后恢复正前方姿态"）。
 *
 * 有状态：一阶低通。回中比跟随慢（[RETURN_SECONDS] > [FOLLOW_SECONDS]），
 * 让"松手 → 回正"看得见过程；反过来会让模型在输入抖动时抖。
 *
 * 纯函数 + 时间参数注入：单测直接给 `deltaSeconds`，不需要等真实时间。
 *
 * @param followSeconds 跟随输入的时间常数（秒）：越小越"跟手"
 * @param returnSeconds 输入归零后回正的时间常数（秒）：越大回得越慢
 */
class CockpitAttitudeDisplay(
    private val followSeconds: Double = 0.10,
    private val returnSeconds: Double = 0.45,
) {

    /** 三个显示角（度）。`0` = 正前方。 */
    data class Angles(
        val pitchDegrees: Float = 0f,
        val yawDegrees: Float = 0f,
        val rollDegrees: Float = 0f,
    )

    private var pitchDegrees: Float = 0f
    private var yawDegrees: Float = 0f
    private var rollDegrees: Float = 0f

    /**
     * 推进一帧。
     *
     * @param pitchInput 俯仰输入 `-1..1`（+1 = 抬头）
     * @param yawInput 偏航输入 `-1..1`（+1 = 右转）
     * @param rollInput 翻滚输入 `-1..1`（+1 = 右翻滚）
     * @param deltaSeconds 帧间隔（秒）；`<= 0` / 非有限值时不推进（返回上一帧结果）
     */
    fun update(pitchInput: Float, yawInput: Float, rollInput: Float, deltaSeconds: Float): Angles {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) return current()
        pitchDegrees = approach(pitchDegrees, target(pitchInput, MAX_PITCH_DEGREES), pitchInput, deltaSeconds)
        yawDegrees = approach(yawDegrees, target(yawInput, MAX_YAW_DEGREES), yawInput, deltaSeconds)
        rollDegrees = approach(rollDegrees, target(rollInput, MAX_ROLL_DEGREES), rollInput, deltaSeconds)
        return current()
    }

    /** 当前角（不推进）。 */
    fun current(): Angles = Angles(pitchDegrees, yawDegrees, rollDegrees)

    /** 复位到正中（切 Stage / 重新摆位时用）。 */
    fun reset() {
        pitchDegrees = 0f
        yawDegrees = 0f
        rollDegrees = 0f
    }

    private fun target(input: Float, maxDegrees: Float): Float {
        if (!input.isFinite()) return 0f
        return input.coerceIn(-1f, 1f) * maxDegrees
    }

    /**
     * 一阶低通：`value += (target − value) · (1 − e^(−dt/τ))`。
     *
     * 输入为 0 时用回正时间常数（慢），否则用跟随时间常数（快）。
     */
    private fun approach(value: Float, target: Float, input: Float, deltaSeconds: Float): Float {
        val tau = if (abs(input) < INPUT_DEAD_ZONE) returnSeconds else followSeconds
        if (tau <= 0.0) return target
        val alpha = (1.0 - exp(-deltaSeconds / tau)).coerceIn(0.0, 1.0)
        return (value + (target - value) * alpha.toFloat()).coerceIn(-MAX_ANGLE_DEGREES, MAX_ANGLE_DEGREES)
    }

    companion object {
        /** 俯仰显示上限（度）：22° 在 10 cm 的模型上约 4 cm 的端点位移，读得清又不夸张。 */
        const val MAX_PITCH_DEGREES: Float = 22f

        /** 偏航显示上限（度）：28° —— 左右转向是玩家最常做的动作，给大一点更醒目。 */
        const val MAX_YAW_DEGREES: Float = 28f

        /** 翻滚显示上限（度）：22°，与俯仰同量级。 */
        const val MAX_ROLL_DEGREES: Float = 22f

        /** 角度总体夹紧（度）：比三个上限都大，只防 NaN 传播。 */
        private const val MAX_ANGLE_DEGREES: Float = 90f

        /** 输入判零阈值：低于它按"松手回正"处理，避免 -0.0001 的抖动走快通道。 */
        private const val INPUT_DEAD_ZONE: Float = 0.01f
    }
}

/**
 * 起落架收放显示：布尔状态 → `0..1` 的展开比例，按固定时间线性推进。
 *
 * 为什么不用 `delay` / 协程：关节与姿态都在 Stage 的每帧 tick 里写；
 * 用定时器会出现"帧率变化时动画比画面快 / 慢"（`first-principles` 与模型动作文档都禁止）。
 *
 * @param transitionSeconds 从全收到全放（或反过来）的时间（秒）
 */
class CockpitGearDisplay(private val transitionSeconds: Double = 1.1) {

    private var fraction: Float = 1f

    /** 当前展开比例（`0` = 收起 / `1` = 放下）。 */
    fun current(): Float = fraction

    /**
     * 推进一帧。
     *
     * @param deployed 目标状态：`true` = 放下（停靠 / 降落中），`false` = 收起
     * @param deltaSeconds 帧间隔（秒）
     * @return 本帧的展开比例
     */
    fun update(deployed: Boolean, deltaSeconds: Float): Float {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) return fraction
        val target = if (deployed) 1f else 0f
        if (transitionSeconds <= 0.0) {
            fraction = target
            return fraction
        }
        val step = (deltaSeconds.toDouble() / transitionSeconds).toFloat().coerceIn(0f, 1f)
        fraction =
            when {
                fraction < target -> (fraction + step).coerceAtMost(target)
                fraction > target -> (fraction - step).coerceAtLeast(target)
                else -> fraction
            }
        return fraction
    }

    /** 直接设到某个比例（重建装配时用，不做动画）。 */
    fun snapTo(fraction: Float) {
        this.fraction = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
    }
}
