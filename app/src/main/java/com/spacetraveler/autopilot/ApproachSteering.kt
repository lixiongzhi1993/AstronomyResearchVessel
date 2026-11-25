package com.spacetraveler.autopilot

import com.spacetraveler.math.Vec3
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 一帧的**转向意图**（两个操作台轴位，`-1..1`）。
 *
 * 只表达"往哪转多少"，不含任何角度积分：真正的角速度与姿态积分在
 * `flight/FlightDynamics`（唯一所有者）。与 [ShipManeuverControl] 的杆位口径一致。
 *
 * @param yawAxis 偏航轴 `-1..1`（+1 = 右转）
 * @param pitchAxis 俯仰轴 `-1..1`（+1 = 抬头）
 */
data class SteeringCommand(
    val yawAxis: Float,
    val pitchAxis: Float,
) {

    /** 两个轴都在死区内 = 已经对准（不需要再转）。 */
    val isAligned: Boolean get() = yawAxis == 0f && pitchAxis == 0f
}

/**
 * 把"目标在某条方位上"翻译成偏航 / 俯仰轴位（纯函数，JVM 可测）。
 *
 * ## 为什么用比例控制而不是"直接算姿态"
 *
 * 自动驾驶不允许写姿态（见 [`first-principles.mdc`](../../../../../../../.cursor/rules/first-principles.mdc) §四），
 * 只能发杆位。杆位 → 角速度这条链是飞行动力学的事，所以这里只做
 * "误差角 → 轴位"的映射，剩下交给飞控。
 *
 * ## 为什么是比例控制而不是 PD
 *
 * 飞控把轴位映射成**有上限的角速度**（`FlightDynamics.YAW_RATE_RAD_PER_SECOND ≈ 0.44 rad/s`），
 * 而"角速度 ∝ 误差角"本身是一阶收敛系统：误差按 `e^(-t/τ)` 衰减，不会像二阶系统那样来回超调。
 * 加微分项需要知道当前角速度的符号约定，多一处可能与飞控反号的地方，收益不值。
 *
 * ## 坐标系
 *
 * 输入是**船体局部**方向（`+X` 右、`+Y` 上、`-Z` 前），与 `FlightAxis` 的正方向同源。
 * 世界方向 → 船体局部由调用方做（`FlightQuat.conjugate().rotate(…)`）。
 */
object ApproachSteering {

    /**
     * 死区（弧度，约 1.0°）：与自动朝向剖面共用
     * [`com.spacetraveler.flight.FlightDynamics.ATTITUDE_DEADBAND_RADIANS`] 这一个值。
     *
     * 没有死区时轴位会在 0 附近逐帧抖动，杆位读数与日志都会被噪声填满；
     * 1° 在 0.01 AU 处约 260 km 横向误差，但真正的到达判据是球心距（不是朝向），
     * 所以这 1° 不影响命中。
     */
    const val DEADBAND_RADIANS: Double =
        com.spacetraveler.flight.FlightDynamics.ATTITUDE_DEADBAND_RADIANS

    /**
     * 误差角达到这个值时轴位给满（弧度，约 28.6°）。
     *
     * 取值依据：飞控偏航上限 0.44 rad/s、俯仰 0.35 rad/s。满杆转完 28.6° 约 1.1 s，
     * 而航线观察到的到达过程是几十秒量级 —— 这个比例既不会"慢慢蹭"，
     * 也不会在接近时把船甩过头。
     */
    const val FULL_AXIS_RADIANS: Double = 0.5

    /**
     * 目标方向（**船体局部**）→ 偏航 / 俯仰轴位。
     *
     * @param bearingLocal 目标方向（船体局部，不必单位化；长度 < 1e-6 时视为非法 → 不转）
     * @return 两个轴位；误差在死区内时该轴为 `0`
     */
    fun steeringCommandFor(bearingLocal: Vec3): SteeringCommand {
        val x = bearingLocal.x.toDouble()
        val y = bearingLocal.y.toDouble()
        val z = bearingLocal.z.toDouble()
        val length = sqrt(x * x + y * y + z * z)
        if (!(length > 1e-6)) return SteeringCommand(0f, 0f)
        val right = x / length
        // 船头是局部 −Z：目标在前方时 forward 为正
        val forward = -z / length
        val up = y / length
        // 水平投影长度：目标在正上 / 正下时 pitch 为 ±π/2，偏航方向没有定义
        val horizontal = sqrt(right * right + forward * forward)
        // 正上 / 正下时 `atan2(0.0, -0.0)` 会得 π（符号位导致的），这里显式取 0：
        // 竖直目标的朝向由俯仰决定，先抬头 / 低头之后偏航才有意义。
        val yawError = if (horizontal < 1e-6) 0.0 else atan2(right, forward)
        val pitchError = atan2(up, horizontal)
        return SteeringCommand(axisOf(yawError), axisOf(pitchError))
    }

    /** 误差角 → 轴位：死区内 0，[FULL_AXIS_RADIANS] 处打满。 */
    private fun axisOf(errorRadians: Double): Float {
        if (!errorRadians.isFinite()) return 0f
        if (kotlin.math.abs(errorRadians) <= DEADBAND_RADIANS) return 0f
        val normalized = errorRadians / FULL_AXIS_RADIANS
        return normalized.coerceIn(-1.0, 1.0).toFloat()
    }
}
