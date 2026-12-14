package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * 自动朝向一帧的两轴命令。
 *
 * 只表达**轴位**（`-1..1`，与 `FlightControl.setAxis` 同号），不含姿态：
 * 角速度与姿态积分的唯一所有者仍是 [FlightDynamics]。
 *
 * @param yawAxis 偏航轴 `-1..1`（+1 = 右转）
 * @param pitchAxis 俯仰轴 `-1..1`（+1 = 抬头）
 * @param yawSegment 偏航这一帧处于四段剖面的哪一段（HUD / 日志用）
 * @param pitchSegment 俯仰这一帧处于四段剖面的哪一段
 */
data class AutoFacingCommand(
    val yawAxis: Float,
    val pitchAxis: Float,
    val yawSegment: TurnSegment,
    val pitchSegment: TurnSegment,
) {

    /** 两轴都已被死区锁住（船头已对准目标，不需要再发轴位）。 */
    val isAligned: Boolean
        get() = yawSegment == TurnSegment.LOCKED && pitchSegment == TurnSegment.LOCKED

    companion object {

        /** 不转（非法输入、目标方向退化、当前帧没有朝向任务时都用它）。 */
        val NONE: AutoFacingCommand =
            AutoFacingCommand(
                yawAxis = 0f,
                pitchAxis = 0f,
                yawSegment = TurnSegment.LOCKED,
                pitchSegment = TurnSegment.LOCKED,
            )
    }
}

/**
 * **自动朝向**的启停判据与一帧命令（纯函数，JVM 可测）。
 *
 * ## 它负责什么
 *
 * 跃迁准备流程（`throttle-tiers-and-warp.md` §6.3.1）：已锁定目标 + 巡航档时把杆推到底
 * 进入**越界档**，飞船自动把船头转向目标；期间玩家的姿态轴被闸住。
 *
 * 本对象只回答两件事：
 *
 * 1. 这一帧要不要接管姿态（[isActive]）；
 * 2. 接管时两个轴各给多少轴位（[command]）。
 *
 * ## 它不负责什么
 *
 * | 谁 | 负责 |
 * | --- | --- |
 * | [AutoFacingTurn] | 单轴四段剖面（加速 / 恒速 / 减速 / 锁定）的角速度反解 |
 * | [FlightDynamics] | 角速度斜坡与姿态积分（**唯一所有者**） |
 * | [FlightSession] | 调用时机、玩家输入的替换、与 `applyWarpAlignment` 的让位 |
 *
 * ## 坐标与符号（最容易写错的一处）
 *
 * - 输入 `bearingLocal` 是**船体局部**方向：`+X` 右、`+Y` 上、`−Z` 前；
 * - [FlightState.yawRateRadPerSecond] 的符号是"**正 = 左转**"（[FlightDynamics] 的约定），
 *   而 [AutoFacingTurn] 与轴位都用"正 = 朝目标方向转 / 右转"。**转换只在本类做一次**。
 */
object AutoFacingGuidance {

    /**
     * 这一帧是否由自动朝向接管姿态。
     *
     * 六个条件必须同时成立，任一不成立就立刻交回玩家：
     *
     * | 条件 | 为什么 |
     * | --- | --- |
     * | 有锁定目标 | 没有目标就没有"朝向谁" |
     * | 目标是可跃迁结构（非星体） | 星体只能锁定、不可跃迁（`WarpTargetKind.isCelestialBody`）；锁定星体时没有"跃迁准备"，不应接管姿态（BUG-0379） |
     * | 杆在越界档 | 推杆 = 出发意图；松杆 / 降档 = 取消（负责人 2026-11-25） |
     * | 档位还不是跃迁档 | 进入跃迁档之后时间线开始走，姿态归 `applyWarpAlignment` |
     * | 跃迁时间线处于 `IDLE` | 对齐 / 充能 / 跃迁途中不许与 `slerp` 同帧写姿态 |
     * | 姿态未被别的流程占用 | 地表接近 / 起飞 / 停靠由 `SurfaceApproach` 独占 |
     *
     * @param hasLockedTarget 是否有跃迁锁定目标
     * @param targetIsCelestial 锁定目标是否是**星体**（不可跃迁）；锁定星体时本函数恒为 `false`
     * @param leverInOverdrive 推力杆是否在**越界档**（`ThrottleLever.isOverdrive`）
     * @param tierIsJump 当前档位是否已是跃迁档（`ThrottleTier.isJump`）
     * @param warpOwnsAttitude 跃迁时间线是否已接管姿态（相位不是 `IDLE`）
     * @param attitudeOwnedExternally 姿态是否被地表接近 / 停靠等外部流程占用
     * @return `true` = 本帧替换玩家的姿态轴
     */
    fun isActive(
        hasLockedTarget: Boolean,
        targetIsCelestial: Boolean,
        leverInOverdrive: Boolean,
        tierIsJump: Boolean,
        warpOwnsAttitude: Boolean,
        attitudeOwnedExternally: Boolean,
    ): Boolean =
        hasLockedTarget &&
            !targetIsCelestial &&
            leverInOverdrive &&
            !tierIsJump &&
            !warpOwnsAttitude &&
            !attitudeOwnedExternally

    /**
     * 目标方向（船体局部）→ 这一帧的两轴轴位。
     *
     * 两个轴**各自独立**走四段剖面：偏航与俯仰的角速度上限不同（0.44 / 0.35 rad/s），
     * 刹车角也不同；用一个合成角去分配会让俯仰先到位、偏航还在以恒速转。
     *
     * @param bearingLocal 目标方向（船体局部，不必单位化；长度 < 1e-6 视为退化）
     * @param yawRateRadPerSecond 当前**实际**偏航角速度（rad/s，`+ = 左转`，取 [FlightState]）
     * @param pitchRateRadPerSecond 当前**实际**俯仰角速度（rad/s，`+ = 抬头`）
     * @param deltaSeconds 本帧秒数；`<= 0` 或非有限时返回 [AutoFacingCommand.NONE]
     * @param yawCapRadPerSecond 偏航上限（rad/s），默认 [FlightDynamics.YAW_RATE_RAD_PER_SECOND]
     * @param pitchCapRadPerSecond 俯仰上限（rad/s），默认 [FlightDynamics.PITCH_RATE_RAD_PER_SECOND]
     * @return 两轴轴位与所属剖面段；退化输入一律返回 [AutoFacingCommand.NONE]
     */
    fun command(
        bearingLocal: Vec3,
        yawRateRadPerSecond: Float,
        pitchRateRadPerSecond: Float,
        deltaSeconds: Double,
        yawCapRadPerSecond: Double = FlightDynamics.YAW_RATE_RAD_PER_SECOND.toDouble(),
        pitchCapRadPerSecond: Double = FlightDynamics.PITCH_RATE_RAD_PER_SECOND.toDouble(),
    ): AutoFacingCommand {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0.0) return AutoFacingCommand.NONE
        val x = bearingLocal.x.toDouble()
        val y = bearingLocal.y.toDouble()
        val z = bearingLocal.z.toDouble()
        val length = sqrt(x * x + y * y + z * z)
        if (!(length > 1e-6) || !length.isFinite()) return AutoFacingCommand.NONE

        val right = x / length
        // 船头是局部 −Z：目标在前方时 forward 为正
        val forward = -z / length
        val up = y / length
        // 水平投影：目标在正上 / 正下时偏航方向没有定义（与 ApproachSteering 同一处理）
        val horizontal = sqrt(right * right + forward * forward)
        val yawError = if (horizontal < 1e-6) 0.0 else atan2(right, forward)
        val pitchError = atan2(up, horizontal)

        // 实际角速度 → "朝目标方向为正"：偏航实际正 = 左转，与轴位相反；俯仰同号
        val yawToward = -yawRateRadPerSecond.toDouble()
        val pitchToward = pitchRateRadPerSecond.toDouble()

        val yawStep =
            AutoFacingTurn.step(
                remainingRadians = abs(yawError),
                currentRateRadPerSecond = yawToward,
                axisCapRadPerSecond = yawCapRadPerSecond,
                deltaSeconds = deltaSeconds,
            )
        val pitchStep =
            AutoFacingTurn.step(
                remainingRadians = abs(pitchError),
                currentRateRadPerSecond = pitchToward,
                axisCapRadPerSecond = pitchCapRadPerSecond,
                deltaSeconds = deltaSeconds,
            )

        return AutoFacingCommand(
            yawAxis = axisOf(yawError, yawStep, yawCapRadPerSecond),
            pitchAxis = axisOf(pitchError, pitchStep, pitchCapRadPerSecond),
            yawSegment = yawStep.segment,
            pitchSegment = pitchStep.segment,
        )
    }

    /**
     * 误差角 + 剖面角速度 → 轴位。
     *
     * @param errorRadians 该轴的误差角（带符号：正 = 目标在右 / 上）
     * @param step 该轴剖面输出的角速度（"朝目标方向为正"）
     * @param capRadPerSecond 该轴上限；非法时 [AutoFacingTurn.axisFraction] 返回 0
     * @return 轴位；误差已在死区内时返回 0（飞控会把残余角速度刹到 0）
     */
    private fun axisOf(
        errorRadians: Double,
        step: TurnRateStep,
        capRadPerSecond: Double,
    ): Float {
        if (!errorRadians.isFinite()) return 0f
        if (abs(errorRadians) <= AutoFacingTurn.DEADBAND_RADIANS) return 0f
        val direction = sign(errorRadians)
        return (AutoFacingTurn.axisFraction(step.rateRadPerSecond, capRadPerSecond) * direction)
            .coerceIn(-1.0, 1.0)
            .toFloat()
    }
}
