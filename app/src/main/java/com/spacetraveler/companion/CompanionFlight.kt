package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sin

/**
 * 一帧的运动状态：位置 + 速度（都是 Stage 米 / 米每秒）。
 *
 * 为什么把速度也带着走：弹簧要读上一帧的速度，而"停稳了没有"的判据也要它。
 * 不带着速度、每帧从位置硬算，会让加速度项恒为 0 —— 那就不再是弹簧，而是插值。
 */
data class CompanionMotion(
    /** 位置（米，Stage）。 */
    val positionM: Vec3,
    /** 速度（米/秒，Stage）。 */
    val velocityMps: Vec3,
) {
    companion object {
        /** 静止在某一处（速度 0）。 */
        fun at(positionM: Vec3): CompanionMotion = CompanionMotion(positionM, Vec3(0f, 0f, 0f))
    }
}

/**
 * 蜂鸟的**运动学**（纯函数，零 SDK，JVM 可测）。
 *
 * ```
 * accel = ω²(target − p) − 2ζω·v      // 临界阻尼弹簧
 * v    += clamp(accel·dt, A_MAX)
 * v     = clamp(v, V_MAX)
 * p    += v·dt
 * ```
 *
 * 这是**运动学**而不是动力学：不给推力、不算重量，只保证"看得见连续的加速与减速"。
 * 文档里必须这样写，免得后人以为这是物理积分（`first-principles.mdc` §四）。
 */
object CompanionFlight {

    /**
     * 推进一步。
     *
     * @param current 上一帧的位置与速度
     * @param targetM 目标点（米，Stage）；由行为模式算出，**不是**世界里的物理目标
     * @param dtSeconds 帧间隔（秒）；≤ 0 时原样返回（暂停帧不该动位置）
     * @param omega 弹簧角频率（rad/s）
     * @param dampingRatio 阻尼比（1.0 = 临界阻尼）
     * @param maxSpeedMps 速度上限（m/s）
     * @param maxAccelMps2 加速度上限（m/s²）
     * @return 新一帧的位置与速度
     */
    fun step(
        current: CompanionMotion,
        targetM: Vec3,
        dtSeconds: Float,
        omega: Float = CompanionSpec.SPRING_OMEGA_RAD_PER_S,
        dampingRatio: Float = CompanionSpec.SPRING_DAMPING_RATIO,
        maxSpeedMps: Float = CompanionSpec.MAX_SPEED_MPS,
        maxAccelMps2: Float = CompanionSpec.MAX_ACCEL_MPS2,
    ): CompanionMotion {
        if (dtSeconds <= 0f) return current
        val displacement = targetM - current.positionM
        val spring = displacement * (omega * omega)
        val damper = current.velocityMps * (2f * dampingRatio * omega)
        val accel = limit(spring - damper, maxAccelMps2)
        val velocity = limit(current.velocityMps + accel * dtSeconds, maxSpeedMps)
        return CompanionMotion(current.positionM + velocity * dtSeconds, velocity)
    }

    /**
     * 是否停稳在目标点（距离与速度都进门槛）。
     *
     * 两个条件缺一不可：只有距离判据时"高速掠过目标点"会被判成到位，
     * 于是鸟在目标点附近闪一下 `Idle`、下一帧又切回飞行。
     */
    fun arrived(
        motion: CompanionMotion,
        targetM: Vec3,
        distanceM: Float = CompanionSpec.ARRIVE_DISTANCE_M,
        speedMps: Float = CompanionSpec.ARRIVE_SPEED_MPS,
    ): Boolean = motion.positionM.distanceTo(targetM) <= distanceM && motion.velocityMps.length() <= speedMps

    /**
     * 把目标点推出玩家头部禁飞球之外。
     *
     * @param targetM 行为算出来的目标点（米，Stage）
     * @param eyeM 玩家眼睛位置（米，Stage）
     * @param radiusM 禁飞球半径（米）
     * @return 在球内就沿"眼睛 → 目标"方向推到球面上，球外原样返回
     */
    fun keepOutOfHead(
        targetM: Vec3,
        eyeM: Vec3,
        radiusM: Float = CompanionSpec.HEAD_KEEPOUT_RADIUS_M,
    ): Vec3 {
        val offset = targetM - eyeM
        val distance = offset.length()
        if (distance >= radiusM) return targetM
        // 目标点与眼睛重合时没有方向可用：往正后方推（玩家看不见它，比穿脸好）
        val direction = if (distance < 1e-4f) Vec3(0f, 0f, 1f) else offset / distance
        return eyeM + direction * radiusM
    }

    /**
     * 按限速把朝向转到目标角（绕 +Y 的偏航，弧度）。
     *
     * 走**最短弧**：`wrap` 到 ±π 再夹一次，否则从 179° 转到 −179° 会绕一整圈。
     *
     * @param currentYawRadians 当前偏航
     * @param desiredYawRadians 目标偏航
     * @param dtSeconds 帧间隔（秒）
     * @param rateDegPerSecond 角速度上限（度/秒）
     * @return 新的偏航（弧度，可能超出 ±π，调用方写四元数时不需要归一）
     */
    fun yawTowards(
        currentYawRadians: Float,
        desiredYawRadians: Float,
        dtSeconds: Float,
        rateDegPerSecond: Float = CompanionSpec.YAW_RATE_DEG_PER_S,
    ): Float {
        if (dtSeconds <= 0f) return currentYawRadians
        val delta = wrapRadians(desiredYawRadians - currentYawRadians)
        val maxStep = Math.toRadians(rateDegPerSecond.toDouble()).toFloat() * dtSeconds
        return currentYawRadians + delta.coerceIn(-maxStep, maxStep)
    }

    /**
     * 从"看向某点"算目标偏航（绕 +Y；与 Stage 的 −Z 正前方同口径）。
     *
     * @param fromM 起点（米，Stage）
     * @param toM 要看的点（米，Stage）
     * @return 偏航（弧度）；两点在竖直线上（水平距离为 0）时返回 0
     */
    fun yawLookingAt(fromM: Vec3, toM: Vec3): Float {
        val dx = toM.x - fromM.x
        val dz = toM.z - fromM.z
        if (abs(dx) < 1e-5f && abs(dz) < 1e-5f) return 0f
        // Stage 正前方是 −Z ⇒ 偏航 = atan2(−dx, −dz)
        return atan2(-dx, -dz)
    }

    /** 把角折进 (−π, π]。 */
    fun wrapRadians(radians: Float): Float {
        var value = radians
        while (value > PI) value -= (2.0 * PI).toFloat()
        while (value <= -PI) value += (2.0 * PI).toFloat()
        return value
    }

    /**
     * 0 → 1 的 smoothstep 推进（淡入淡出用）。
     *
     * 两端导数为 0，所以淡入 / 淡出的首尾不会"突然开始动"，看起来才像呼吸而不是开关。
     *
     * @param seconds 已经过的秒数
     * @param durationSeconds 总时长（秒）；≤ 0 时视为瞬间完成
     * @return 0–1；`seconds ≥ durationSeconds` 时恒为 1
     */
    fun smoothAlpha(seconds: Float, durationSeconds: Float): Float {
        if (durationSeconds <= 0f) return 1f
        val t = (seconds / durationSeconds).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * 悬停点与微动（纯函数）。
 *
 * 悬停点 = 眼睛 + 前向 × 0.55 + 上 × 0.02 + 右 × 0.12；
 * 三处偏移各自可调，**不要**把它写成"眼位加个常数向量"（那样转头时鸟会跑到侧面）。
 */
object CompanionHover {

    /**
     * 算悬停点（眼前偏上偏右）。
     *
     * @param eyeM 眼睛位置（米，Stage）
     * @param forward 视线前向（单位向量，Stage）
     * @param up 世界上方向（单位向量，通常 +Y）
     * @return 悬停点（米，Stage）；`forward` 退化时退回纯竖直偏移
     */
    fun hoverPoint(eyeM: Vec3, forward: Vec3, up: Vec3): Vec3 =
        offsetPoint(
            eyeM = eyeM,
            forward = forward,
            up = up,
            forwardM = CompanionSpec.HOVER_FORWARD_M,
            upM = CompanionSpec.HOVER_UP_M,
            rightM = CompanionSpec.HOVER_RIGHT_M,
        )

    /**
     * 算待机位（不召唤时停的地方：眼前偏下偏右）。
     *
     * @param eyeM 眼睛位置（米，Stage）
     * @param forward 视线前向（单位向量）
     * @param up 世界上方向（单位向量）
     * @return 待机位（米，Stage）
     */
    fun parkPoint(eyeM: Vec3, forward: Vec3, up: Vec3): Vec3 =
        offsetPoint(
            eyeM = eyeM,
            forward = forward,
            up = up,
            forwardM = CompanionSpec.PARK_FORWARD_M,
            upM = CompanionSpec.PARK_UP_M,
            rightM = CompanionSpec.PARK_RIGHT_M,
        )

    /**
     * 指数平滑（跟头用）。
     *
     * `alpha = 1 − exp(−dt/τ)`：与帧率无关 —— 换成 `alpha = k·dt` 那种写法时，
     * 30 fps 与 90 fps 的跟随速度会差 3 倍。
     *
     * @param previousM 上一帧的平滑值；`null` = 第一帧，直接取 [desiredM]
     * @param desiredM 本帧的原始目标
     * @param dtSeconds 帧间隔（秒）
     * @param lagSeconds 时间常数（秒）；≤ 0 时不平滑
     * @return 平滑后的点
     */
    fun smooth(previousM: Vec3?, desiredM: Vec3, dtSeconds: Float, lagSeconds: Float): Vec3 {
        if (previousM == null || lagSeconds <= 0f || dtSeconds <= 0f) return desiredM
        val alpha = (1f - exp(-dtSeconds / lagSeconds)).coerceIn(0f, 1f)
        return previousM + (desiredM - previousM) * alpha
    }

    /**
     * 悬停微动：上下与左右两个**不成整数比**的正弦叠加。
     *
     * 频率比 0.12 : 3.7 不是整数比，所以看不出循环；幅值必须小于 `V_MAX · dt`，
     * 否则会和弹簧打架（表现为位置一顿一顿）。
     *
     * @param seconds 自召唤以来的秒数
     * @param up 世界上方向（单位向量）
     * @param right 右方向（单位向量，由前向叉乘算出）
     * @return 要叠到悬停点上的位移（米）
     */
    fun bobOffset(seconds: Float, up: Vec3, right: Vec3): Vec3 {
        val upPhase = sin(seconds * CompanionSpec.BOB_UP_HZ * 2f * PI.toFloat())
        val rightPhase = sin(seconds * CompanionSpec.BOB_RIGHT_HZ * 2f * PI.toFloat())
        return up * (CompanionSpec.BOB_UP_AMPLITUDE_M * upPhase) +
            right * (CompanionSpec.BOB_RIGHT_AMPLITUDE_M * rightPhase)
    }

    /**
     * 悬停微动的偏航分量（弧度）。
     *
     * @param seconds 自召唤以来的秒数
     * @return 要叠到偏航上的角度
     */
    fun bobYaw(seconds: Float): Float =
        CompanionSpec.BOB_YAW_AMPLITUDE_RAD * sin(seconds * CompanionSpec.BOB_YAW_HZ * 2f * PI.toFloat())

    /**
     * Stage 的右方向 = 前向 × 上（水平化后归一）。
     *
     * 用 `forward × up` 而不是 `up × forward`：Stage 里前向是 −Z、上是 +Y，
     * 前叉上得到 +X（右）。写反了鸟会偏到左边，而且不会报错。
     */
    fun rightOf(forward: Vec3, up: Vec3): Vec3 {
        val right = Vec3.cross(forward, up)
        return if (right.lengthSquared() < 1e-6f) Vec3(1f, 0f, 0f) else right.normalized()
    }

    /** 三个偏移量的公共实现（悬停位 / 待机位只有数字不同）。 */
    private fun offsetPoint(
        eyeM: Vec3,
        forward: Vec3,
        up: Vec3,
        forwardM: Float,
        upM: Float,
        rightM: Float,
    ): Vec3 {
        val unitForward = if (forward.lengthSquared() < 1e-6f) Vec3.FORWARD else forward.normalized()
        val unitUp = if (up.lengthSquared() < 1e-6f) Vec3.UP else up.normalized()
        val right = rightOf(unitForward, unitUp)
        return eyeM + unitForward * forwardM + unitUp * upM + right * rightM
    }
}

/** 把向量长度夹到上限（0 向量原样返回）。 */
private fun limit(vector: Vec3, maxLength: Float): Vec3 {
    val length = vector.length()
    if (length <= maxLength || length < 1e-6f) return vector
    return vector * (maxLength / length)
}
