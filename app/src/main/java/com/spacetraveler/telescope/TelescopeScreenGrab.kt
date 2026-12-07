package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos

/**
 * 玩家的哪只手（左 / 右）。领域层自己的枚举，不依赖平台类型。
 */
enum class TelescopeHand { LEFT, RIGHT }

/**
 * 玩家握持望远镜控制屏 / 镜筒时的一帧位姿（手）。
 *
 * @param positionM 手掌 / 抓取点在世界中的位置（米，装配根坐标）
 * @param rotation 手部姿态（局部 → 世界）；不要求单位化，反解内部会归一
 * @param hand 哪只手（镜筒左 / 右手都支持；控制屏只接右手的调试抓取）
 * @param gripHeld 这只手的握持键**当前**是否按住（`false` 既可能是松开，
 *   也可能是该输入源没有握持事件；后者不会进入握持态，所以不用额外区分）
 */
data class TelescopeHandPose(
    val positionM: DoubleVec3,
    val rotation: DoubleQuat,
    val hand: TelescopeHand = TelescopeHand.RIGHT,
    val gripHeld: Boolean = false,
)

/**
 * 抓取瞬间记下的**刚体偏移**（松手即丢弃）。
 *
 * 这三个量描述"手抓着屏幕时，屏幕相对手是怎么固定的"：
 * - [wristOffsetInHandM] 腕球心在手坐标系里的位置（米）；
 * - [handRotationAtGrab] 抓取时刻的手部姿态（用来把当前手姿换算成增量旋转）；
 * - [screenRotationAtGrab] 抓取时刻的屏幕附加旋转 `Qs0 = qA0 · qW0`。
 *
 * @param wristOffsetInHandM 腕球心相对手的偏移（手坐标系，米）
 * @param handRotationAtGrab 抓取时刻的手部姿态（局部 → 世界）
 * @param screenRotationAtGrab 抓取时刻的屏幕附加旋转（不含资产常量 `R0`）
 */
data class TelescopeScreenGrabOffset(
    val wristOffsetInHandM: DoubleVec3,
    val handRotationAtGrab: DoubleQuat,
    val screenRotationAtGrab: DoubleQuat,
)

/**
 * [TelescopeScreenGrab.solve] 的一帧结果：**只有两个关节旋转**，没有任何位置。
 *
 * 位置由资产拓扑决定（`ScreenWristJoint` 的固定局部平移），代码写位置反而会破坏
 * "连杆长度不变"。这里额外给出 [armDirection] / 两个角度只用于日志与下一帧的退化兜底。
 *
 * @param armRotation 连杆根部球关节的本地旋转 `qA`（相对静止方向 `u0`）
 * @param wristRotation 屏幕腕关节的本地旋转 `qW`（相对连杆）
 * @param armDirection 连杆方向 `u`（单位向量，装配根坐标）
 * @param armConeDegrees 连杆相对静止方向的夹角（度，`0..20`）
 * @param wristRotationDegrees 腕关节旋转角（度，`0..30`）
 * @param armClamped 这一帧连杆锥角是否被夹到上限
 * @param wristClamped 这一帧腕关节角是否被夹到上限
 */
data class TelescopeScreenRotations(
    val armRotation: DoubleQuat,
    val wristRotation: DoubleQuat,
    val armDirection: DoubleVec3,
    val armConeDegrees: Double,
    val wristRotationDegrees: Double,
    val armClamped: Boolean,
    val wristClamped: Boolean,
) {
    /** 一行日志：两个角度 + 是否触到限位。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "连杆=%+.2f°%s 腕部=%+.2f°%s",
            armConeDegrees,
            if (armClamped) "（限位）" else "",
            wristRotationDegrees,
            if (wristClamped) "（限位）" else "",
        )
}

/**
 * 望远镜控制屏的**握持反解**（纯函数，零 SDK）。
 *
 * 玩家握住屏幕移动 / 旋转时，屏幕被两根串联的球关节托着：
 * 连杆只能绕根部球心 `A` 摆，屏幕只能绕腕球心转。几何里没有挡块，
 * "连杆长度不变"由资产拓扑保证（`ScreenWristJoint` 的固定局部平移）。
 *
 * ## 每帧三步（`plans/2026-11-30-telescope-development-plan.md` §5.9.3）
 *
 * ```
 * W*  = h + Qh · o
 * u   = clampToCone(normalize(W* − A), u0, 20°)
 * qA  = fromUnitVectors(u0, u)
 * Q*  = Qh · Qh0⁻¹ · Qs0
 * qW  = clampRotation(qA⁻¹ · Q*, 30°)
 * ```
 *
 * **先夹连杆、后夹腕部**：位置优先级高于姿态。手拉出锥角时，屏幕"被机械挡住"
 * 停在锥面上，朝向仍按手的旋转走（再受 30° 上限约束）。
 *
 * ## 退化分支（缺一个就会卡在"抓不住 / 松不开"）
 *
 * - `W* − A` 近零 / 非有限 ⇒ 保持上一帧的连杆方向 [solve] 的 `previousArmDirection`；
 * - `u*` 与 `u0` 反向 ⇒ 任取一条垂直轴转 π（[DoubleQuat.fromUnitVectors] 内处理）；
 * - 手部追踪丢帧的判定**不在这里**：调用方累计 0.15 s 才松手，本函数只做几何。
 *
 * ## 为什么没有 position
 *
 * 腕球心的世界位置恒为 `A + qA · (0.2051, 0.0140, 0.2051)`，是 `qA` 的结果，
 * 不是独立自由度。任何"给腕球心写位置"的接口都会让"长度不变"失效
 * （方案 §5.9.6 第 3 条）。
 */
object TelescopeScreenGrab {

    /** 连杆根部球心（米，装配根坐标；`ScreenArmJoint` 的固定局部平移）。 */
    val ARM_ROOT_M: DoubleVec3 = DoubleVec3(0.0925, 1.105, 0.015)

    /** 腕球心相对根部球心的静止偏移（米；`ScreenWristJoint` 的固定局部平移）。 */
    val WRIST_REST_OFFSET_M: DoubleVec3 = DoubleVec3(0.2051, 0.0140, 0.2051)

    /**
     * 腕球心到根部球心的距离（米）。
     *
     * 建模常量是 `0.290`；含球头嵌入后资产实测 **0.2904**。用实测值做不变量断言，
     * 不要用理想化的 `cos45° × 0.4106`。
     */
    val ARM_LENGTH_M: Double = WRIST_REST_OFFSET_M.length()

    /**
     * 连杆的**静止方向** `u0`（单位向量）。
     *
     * 不是理想化的 `(cos45°, 0, sin45°)`：腕球比梁轴高 14 mm，`u0.y ≈ 0.0482`。
     * 用资产算，别用习惯值（方案 §5.9.3）。
     */
    val REST_DIRECTION: DoubleVec3 = WRIST_REST_OFFSET_M.normalized()

    /** 连杆锥角出厂夹紧（度）：组合行程 PASS 的安全值，几何上界 35°。 */
    const val ARM_CONE_LIMIT_DEGREES: Double = 20.0

    /** 腕关节转角出厂夹紧（度，任意轴）：几何上界 55°。 */
    const val WRIST_ROTATION_LIMIT_DEGREES: Double = 30.0

    /** 方向向量的判零阈值（米）。低于它就当作"手把腕球心拖到了球心"。 */
    private const val MIN_DIRECTION_LENGTH_M: Double = 1e-9

    /** 角度比较余量（弧度）。只用于"是否触限"的日志标记，不影响夹紧结果。 */
    private const val ANGLE_EPSILON: Double = 1e-9

    /**
     * 抓取瞬间：记下"手 → 腕球心"的刚体偏移与当时的屏幕附加旋转。
     *
     * @param handPose 抓取那一帧的手部位姿
     * @param wristCenterM 抓取那一帧的腕球心世界位置（米，装配根坐标）
     * @param armRotation 抓取那一帧的连杆关节旋转 `qA0`
     * @param wristRotation 抓取那一帧的腕关节旋转 `qW0`
     */
    fun beginGrab(
        handPose: TelescopeHandPose,
        wristCenterM: DoubleVec3,
        armRotation: DoubleQuat,
        wristRotation: DoubleQuat,
    ): TelescopeScreenGrabOffset {
        val handRotation = handPose.rotation.normalized()
        val offset = handRotation.conjugate().rotate(wristCenterM - handPose.positionM)
        return TelescopeScreenGrabOffset(
            wristOffsetInHandM = offset,
            handRotationAtGrab = handRotation,
            screenRotationAtGrab = armRotation.normalized() * wristRotation.normalized(),
        )
    }

    /**
     * 每帧反解。
     *
     * @param handPose 当前手部位姿
     * @param offset [beginGrab] 记下的刚体偏移
     * @param previousArmDirection 上一帧的连杆方向（退化时保持它；传 `null` / 非法值退回 [REST_DIRECTION]）
     * @param armRootM 根部球心（米；默认 [ARM_ROOT_M]，装配根搬动时由调用方传新值）
     * @param restDirection 连杆静止方向 `u0`（默认 [REST_DIRECTION]）
     * @param coneLimitDegrees 连杆锥角上限（度；默认 [ARM_CONE_LIMIT_DEGREES]）
     * @param wristLimitDegrees 腕关节转角上限（度；默认 [WRIST_ROTATION_LIMIT_DEGREES]）
     */
    fun solve(
        handPose: TelescopeHandPose,
        offset: TelescopeScreenGrabOffset,
        previousArmDirection: DoubleVec3? = null,
        armRootM: DoubleVec3 = ARM_ROOT_M,
        restDirection: DoubleVec3 = REST_DIRECTION,
        coneLimitDegrees: Double = ARM_CONE_LIMIT_DEGREES,
        wristLimitDegrees: Double = WRIST_ROTATION_LIMIT_DEGREES,
    ): TelescopeScreenRotations {
        val rest = restDirection.normalized().let { if (it.lengthSquared() > MIN_DIRECTION_LENGTH_M) it else REST_DIRECTION }
        val coneLimitRadians = Math.toRadians(coneLimitDegrees.coerceAtLeast(0.0))
        val wristLimitRadians = Math.toRadians(wristLimitDegrees.coerceAtLeast(0.0))

        val handRotation = handPose.rotation.normalized()
        val wristTarget = handPose.positionM + handRotation.rotate(offset.wristOffsetInHandM)
        val rawDirection = wristTarget - armRootM
        val previous = previousArmDirection?.normalized()?.takeIf { it.lengthSquared() > MIN_DIRECTION_LENGTH_M }
        val fallbackDirection = previous ?: rest

        // 退化：W* 与 A 重合 / 非有限 ⇒ 保持上一帧连杆方向（方案 §5.9.5）。
        val rawUnit =
            if (rawDirection.lengthSquared() > MIN_DIRECTION_LENGTH_M) rawDirection.normalized() else fallbackDirection
        val rawCone = angleBetween(rest, rawUnit)
        val direction = clampToCone(rawUnit, rest, coneLimitRadians)
        val armRotation = DoubleQuat.fromUnitVectors(rest, direction)

        // 姿态：屏幕应有的附加旋转 → 相对连杆的腕角 → 夹到 30°。
        val targetRotation = handRotation * offset.handRotationAtGrab.conjugate() * offset.screenRotationAtGrab
        val rawWristRotation = (armRotation.conjugate() * targetRotation).normalized()
        val rawWristAngle = rawWristRotation.angleRadians()
        val wristRotation = DoubleQuat.clampedToMaxAngle(rawWristRotation, wristLimitRadians)

        return TelescopeScreenRotations(
            armRotation = armRotation,
            wristRotation = wristRotation,
            armDirection = double(direction),
            armConeDegrees = Math.toDegrees(angleBetween(rest, direction)),
            wristRotationDegrees = Math.toDegrees(wristRotation.angleRadians()),
            armClamped = rawCone > coneLimitRadians + ANGLE_EPSILON,
            wristClamped = rawWristAngle > wristLimitRadians + ANGLE_EPSILON,
        )
    }

    /**
     * 把方向夹到以 [rest] 为轴、半角 [limitRadians] 的锥面内。
     *
     * 超限时**绕 `u0 × u*` 把 `u0` 转到锥面上**，结果与 `u0` 的夹角**恰好等于**上限
     * （不是把 `u*` 按比例缩放 —— 那会改变方向且不落在锥面上）。
     *
     * @param direction 目标方向（不必单位化；近零时返回 [rest]）
     * @param rest 锥轴（单位向量）
     * @param limitRadians 半角上限（弧度）
     */
    fun clampToCone(direction: DoubleVec3, rest: DoubleVec3, limitRadians: Double): DoubleVec3 {
        val axis = rest.normalized()
        if (axis.lengthSquared() < MIN_DIRECTION_LENGTH_M) return DoubleVec3.ZERO
        val unit = direction.normalized()
        if (unit.lengthSquared() < MIN_DIRECTION_LENGTH_M) return double(axis)
        val angle = angleBetween(axis, unit)
        if (angle <= limitRadians) return double(unit)

        val perpendicular = DoubleVec3.cross(axis, unit)
        val perpendicularLength = perpendicular.length()
        if (perpendicularLength < MIN_DIRECTION_LENGTH_M) {
            // 完全反向：轴不唯一，任取一条与 axis 垂直的轴，把 axis 转到锥面上。
            val helper = if (abs(axis.x) < 0.9) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
            val fallbackAxis = DoubleVec3.cross(axis, helper).normalized()
            return DoubleQuat.fromAxisAngle(fallbackAxis, limitRadians).rotate(axis)
        }
        return DoubleQuat.fromAxisAngle(perpendicular / perpendicularLength, limitRadians).rotate(axis)
    }

    /** 两个方向的夹角（弧度，`0..π`）。非单位向量会先归一。 */
    fun angleBetween(first: DoubleVec3, second: DoubleVec3): Double {
        val a = first.normalized()
        val b = second.normalized()
        if (a.lengthSquared() < MIN_DIRECTION_LENGTH_M || b.lengthSquared() < MIN_DIRECTION_LENGTH_M) return 0.0
        return acos(DoubleVec3.dot(a, b).coerceIn(-1.0, 1.0))
    }

    /**
     * 屏幕可见朝向（不含资产常量 `R0`）。
     *
     * `qA · qW · R0` 里的 `R0` 由整机 `Screen` 节点带着；拆件路线要自己乘在屏幕实体上
     * （`plans/2026-11-30-telescope-development-plan.md` §2.6）。
     */
    fun screenExtraRotation(rotations: TelescopeScreenRotations): DoubleQuat =
        rotations.armRotation * rotations.wristRotation

    /** 复制一份，避免把内部不可变对象的引用暴露给调用方后又被误当成可写状态。 */
    private fun double(value: DoubleVec3): DoubleVec3 = DoubleVec3(value.x, value.y, value.z)

    /**
     * 由静止偏移反算腕球心（米）。只给**测试与日志自检**用，不是可写入口。
     *
     * @param armRootM 根部球心
     * @param armRotation 连杆关节旋转
     * @param restOffsetM 腕球心相对根部球心的静止偏移（默认 [WRIST_REST_OFFSET_M]）
     */
    fun wristCenterForCheck(
        armRootM: DoubleVec3,
        armRotation: DoubleQuat,
        restOffsetM: DoubleVec3 = WRIST_REST_OFFSET_M,
    ): DoubleVec3 = armRootM + armRotation.rotate(restOffsetM)
}
