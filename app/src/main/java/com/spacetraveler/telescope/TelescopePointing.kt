package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * 望远镜的机械指向（方位角 + 俯仰角）。
 *
 * 装配根坐标：`+Y` 上、`−Z` 正前；`yaw = 0, pitch = 0` 时镜筒指向 `−Z`。
 *
 * @param yawRadians 方位角（弧度，绕 `+Y`，正 = 左舷；与飞船偏航同一手性）
 * @param pitchRadians 俯仰角（弧度，绕本地 `+X`，正 = 抬头）
 */
data class TelescopeMountAngles(
    val yawRadians: Double,
    val pitchRadians: Double,
) {
    /**
     * 镜筒指向（单位向量）。
     *
     * `Ry(yaw)` 作用在 `(0,0,−1)` 上得 `(−sinψ·cosφ, sinφ, −cosψ·cosφ)`。
     */
    fun direction(): DoubleVec3 {
        val cosPitch = cos(pitchRadians)
        return DoubleVec3(
            -sin(yawRadians) * cosPitch,
            sin(pitchRadians),
            -cos(yawRadians) * cosPitch,
        )
    }

    /** 俯仰夹到 `[−50°, +70°]`（机械干涉上界，见资产 SOURCE.md）。 */
    fun withPitchClamped(): TelescopeMountAngles {
        val clamped = pitchRadians.coerceIn(
            Math.toRadians(TelescopePointing.PITCH_MIN_DEGREES),
            Math.toRadians(TelescopePointing.PITCH_MAX_DEGREES),
        )
        return if (clamped == pitchRadians) this else copy(pitchRadians = clamped)
    }

    /** 一行日志。 */
    fun describe(): String =
        String.format(Locale.US, "方位=%+.2f° 俯仰=%+.2f°", Math.toDegrees(yawRadians), Math.toDegrees(pitchRadians))

    companion object {

        /**
         * 由方向反解角度。
         *
         * `pitch = asin(y)`；`yaw = atan2(−x, −z)`。方向接近 `±Y` 时方位不唯一，
         * `atan2(0, 0)` 返回 0（保持确定值，不抛异常）。
         *
         * @param direction 镜筒指向（不必单位化；零向量返回 `(0,0)`）
         */
        fun fromDirection(direction: DoubleVec3): TelescopeMountAngles {
            val unit = direction.normalized()
            if (unit.lengthSquared() < 1e-18) return TelescopeMountAngles(0.0, 0.0)
            return TelescopeMountAngles(
                yawRadians = atan2(-unit.x, -unit.z),
                pitchRadians = asin(unit.y.coerceIn(-1.0, 1.0)),
            )
        }
    }
}

/** 望远镜指向状态机（三态，无第四态）。 */
enum class TelescopePointingState {

    /** `Δ < 0.5°`：镜筒**完全不写**（零成本、零抖动）。 */
    HOLD,

    /** `Δ ≥ 0.5°`：以 0.2 s 时间常数追上。 */
    PUSH,

    /** 无输入 ≥ 0.5 s 且仍有残差：以 0.5 s 时间常数静默对齐。 */
    SETTLE,
}

/**
 * [TelescopePointing.update] 的一帧结果。
 *
 * @param physical 本帧结束后的机械指向（HOLD 时等于传入值）
 * @param state 本帧结束后的状态
 * @param deltaDegrees 本帧结束后的指向差 `Δ`（度）
 * @param wrote 本帧是否真的写了镜筒变换（`false` = 零写入）
 */
data class TelescopePointingFrame(
    val physical: TelescopeMountAngles,
    val state: TelescopePointingState,
    val deltaDegrees: Double,
    val wrote: Boolean,
) {
    /** 一行日志（`TELESCOPE-POINT:`），只在 [wrote] 时打，避免刷屏。 */
    fun describe(): String =
        String.format(Locale.US, "%s 状态=%s Δ=%.3f° 写入=%s", physical.describe(), state, deltaDegrees, wrote)
}

/**
 * 望远镜的**两级指向**：逻辑视向 `θ` 驱动画面，物理视向 `φ` 驱动镜筒网格。
 *
 * ## 为什么要有死区
 *
 * 0.5° 对应镜筒前端位移 4.8–6.2 mm（方案 §5.5 表 E），只有窗半径的约 1.2%，肉眼不可辨。
 * 去掉死区会让 0.01° 档下筒子跟着手抖抽搐；死区太大又会出现"画面动了、筒子不跟"的穿帮。
 *
 * ## 空放大段（`F < 0.1°`）
 *
 * 指向被**强制冻结**：不写 `φ`、也不推进缓动，`Δ` 照常累积。退档回 `F ≥ 0.1°`
 * 时若 `Δ ≥ 0.5°` 直接进 [TelescopePointingState.PUSH]。冻结是"不写实体"，
 * **不是**第四种状态。
 *
 * 本类不碰 SDK、不持有实体；一帧最多返回一次"该写什么"，写入由适配层完成。
 */
object TelescopePointing {

    /** 死区（度）：`Δ` 小于它时镜筒完全不动。 */
    const val DEADBAND_DEGREES: Double = 0.5

    /** 到位判据（度）：`Δ` 小于它就回到 HOLD。 */
    const val ARRIVE_DEGREES: Double = 0.05

    /** PUSH 的时间常数（秒）：玩家正在操作，跟手优先。 */
    const val PUSH_TIME_CONSTANT_SECONDS: Double = 0.2

    /** SETTLE 的时间常数（秒）：静默对齐更慢，看不出"自己动了一下"。 */
    const val SETTLE_TIME_CONSTANT_SECONDS: Double = 0.5

    /** 无输入多久后进入 SETTLE（秒）。 */
    const val SETTLE_AFTER_IDLE_SECONDS: Double = 0.5

    /**
     * 单帧最大转角（度）。
     *
     * 这不是限速，而是**卡顿保护**：正常 72 Hz 下 `Δ = 30°` 的一帧只走约 2°；
     * 掉帧 0.5 s 也只走约 27°。取 12° 保证任何一帧都不会出现肉眼可见的跳变。
     */
    const val MAX_STEP_DEGREES: Double = 12.0

    /** 俯仰机械下界（度）：−50° 起前端扫到叉架基座。 */
    const val PITCH_MIN_DEGREES: Double = -50.0

    /** 俯仰机械上界（度）：+70° 起尾部扫进立柱。 */
    const val PITCH_MAX_DEGREES: Double = 70.0

    /** 单帧时间步上限（秒）：掉帧再久也不按 5 s 做缓动。 */
    private const val MAX_DELTA_SECONDS: Double = 0.5

    /** 方向判零阈值。 */
    private const val MIN_DIRECTION_SQUARED: Double = 1e-18

    /**
     * 推进一帧。
     *
     * @param logical 本帧的逻辑视向 `θ`（玩家输入驱动；会被夹到指向锥与俯仰区间）
     * @param physical 上一帧的物理视向 `φ`
     * @param state 上一帧的状态
     * @param deltaSeconds 帧间隔（秒；非有限 / `<= 0` 按 0 处理）
     * @param idleSeconds 距最后一次玩家输入的时长（秒；负值按 0）
     * @param fieldDegrees 当前视场（度）；`< 0.1°` 时冻结
     */
    fun update(
        logical: TelescopeMountAngles,
        physical: TelescopeMountAngles,
        state: TelescopePointingState,
        deltaSeconds: Double,
        idleSeconds: Double,
        fieldDegrees: Double,
    ): TelescopePointingFrame {
        val logicalClamped = logical.withPitchClamped()
        val physicalClamped = physical.withPitchClamped()
        val logicalDirection = logicalClamped.direction()
        val physicalDirection = physicalClamped.direction()
        val deltaDegrees = Math.toDegrees(angleBetween(logicalDirection, physicalDirection))
        val idle = if (idleSeconds.isFinite()) idleSeconds.coerceAtLeast(0.0) else Double.MAX_VALUE

        // 空放大段：冻结指向（不写、不推进缓动），Δ 照常上报。
        if (fieldDegrees.isFinite() && fieldDegrees < TelescopeObservation.DIFFRACTION_LIMIT_DEGREES) {
            return TelescopePointingFrame(physicalClamped, state, deltaDegrees, wrote = false)
        }

        var nextState = state
        when (state) {
            TelescopePointingState.HOLD -> {
                nextState = when {
                    deltaDegrees >= DEADBAND_DEGREES -> TelescopePointingState.PUSH
                    idle >= SETTLE_AFTER_IDLE_SECONDS && deltaDegrees > ARRIVE_DEGREES -> TelescopePointingState.SETTLE
                    else -> TelescopePointingState.HOLD
                }
            }
            TelescopePointingState.PUSH -> {
                nextState = if (deltaDegrees <= ARRIVE_DEGREES) TelescopePointingState.HOLD else TelescopePointingState.PUSH
            }
            TelescopePointingState.SETTLE -> {
                nextState = when {
                    idle < SETTLE_AFTER_IDLE_SECONDS ->
                        if (deltaDegrees >= DEADBAND_DEGREES) TelescopePointingState.PUSH else TelescopePointingState.HOLD
                    deltaDegrees <= ARRIVE_DEGREES -> TelescopePointingState.HOLD
                    else -> TelescopePointingState.SETTLE
                }
            }
        }

        if (nextState == TelescopePointingState.HOLD) {
            return TelescopePointingFrame(physicalClamped, nextState, deltaDegrees, wrote = false)
        }

        val timeConstant =
            if (nextState == TelescopePointingState.PUSH) PUSH_TIME_CONSTANT_SECONDS else SETTLE_TIME_CONSTANT_SECONDS
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds.coerceAtMost(MAX_DELTA_SECONDS) else 0.0
        if (dt <= 0.0 || deltaDegrees <= ARRIVE_DEGREES) {
            return TelescopePointingFrame(physicalClamped, nextState, deltaDegrees, wrote = false)
        }

        // 指数缓动：本帧走 Δ·(1 − e^(−dt/τ))，再被单帧上限夹住。
        val fraction = 1.0 - exp(-dt / timeConstant)
        val stepDegrees = (deltaDegrees * fraction).coerceAtMost(MAX_STEP_DEGREES)
        val rotated = rotateToward(physicalDirection, logicalDirection, Math.toRadians(stepDegrees))
        val nextPhysical = TelescopeMountAngles.fromDirection(rotated).withPitchClamped()
        val remaining = Math.toDegrees(angleBetween(logicalDirection, nextPhysical.direction()))
        val settled = remaining <= ARRIVE_DEGREES
        return TelescopePointingFrame(
            physical = nextPhysical,
            state = if (settled) TelescopePointingState.HOLD else nextState,
            deltaDegrees = remaining,
            wrote = true,
        )
    }

    /** 两个单位方向的夹角（弧度，`0..π`）。 */
    private fun angleBetween(first: DoubleVec3, second: DoubleVec3): Double {
        if (first.lengthSquared() < MIN_DIRECTION_SQUARED || second.lengthSquared() < MIN_DIRECTION_SQUARED) return 0.0
        return acos(DoubleVec3.dot(first, second).coerceIn(-1.0, 1.0))
    }

    /** 沿最短弧把 [from] 转 [stepRadians] 弧度（不越过 [to] 的判据由调用方夹住）。 */
    private fun rotateToward(from: DoubleVec3, to: DoubleVec3, stepRadians: Double): DoubleVec3 {
        if (stepRadians <= 0.0) return from
        val axisRaw = DoubleVec3.cross(from, to)
        if (axisRaw.lengthSquared() < MIN_DIRECTION_SQUARED) {
            // 同向：无需转；反向：任取一条垂直轴（与 DoubleQuat.fromUnitVectors 同一取舍）。
            if (DoubleVec3.dot(from, to) > 0.0) return to
            val helper = if (abs(from.x) < 0.9) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
            val axis = DoubleVec3.cross(from, helper).normalized()
            return DoubleQuat.fromAxisAngle(axis, stepRadians).rotate(from)
        }
        return DoubleQuat.fromAxisAngle(axisRaw.normalized(), stepRadians).rotate(from)
    }

    /** 供读数 / 测试使用：方位角的 `−π..π` 归一化。 */
    fun normalizeYaw(yawRadians: Double): Double {
        var yaw = yawRadians
        while (yaw > PI) yaw -= 2.0 * PI
        while (yaw < -PI) yaw += 2.0 * PI
        return yaw
    }
}
