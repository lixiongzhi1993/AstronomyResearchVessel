package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import kotlin.math.min
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.math.FlightQuat

/**
 * 飞行动力学：**唯一的积分实现**，纯函数 `(状态, 输入, dt) → 新状态`。
 *
 * ## 为什么是纯函数
 *
 * `modular-decoupling.mdc` 要求核心逻辑能脱离模拟器单测。这里没有协程、没有 SDK、
 * 没有"当前时间"，所有行为都只由三个入参决定，所以任何一条手感参数都可以在单测里
 * 用固定 dt 复现；真机/模拟器的差异只留在调用方（谁按多少赫兹调 [step]）。
 *
 * ## 手感模型（"街机 6 自由度"，不是牛顿航天器）
 *
 * | 项 | 模型 | 理由 |
 * | --- | --- | --- |
 * | 转向 | 船体**局部轴**角速度，**线性加速度斜坡** | 抬头永远是"驾驶员抬头方向"，滚成什么样都不会错轴 |
 * | 平移 | 沿船体当前轴，同一个斜坡模型 | 速度跟着船头走，转向后不用重新加速 |
 * | 加速度 | 由 `AccelerationModel` 统一算：`上限 × 杆行程` | 杆位决定"上限 + 加速度"，不再"一推就跟上" |
 * | 刹车 | 由 `ThrottleLever.brakeFraction` 给出：杆拉回越靠近零速区，减速度越大 | 推得越远加速越狠、拉得越到底刹车越狠，是同一根杆的两个方向 |
 * | 阻尼 | 松手目标速度 0，按满行程刹车 | 按钮式操作必须能停；不是太空滑行模拟器 |
 * | 位置 | 世界坐标累加 | 只给 HUD / 目标距离用，星空在无穷远不参与 |
 *
 * 所有常数都是**可调参数**，改这里一处就改全局手感。
 */
object FlightDynamics {

    /**
     * 常规巡航速度（km/s）。
     *
     * 100 km/s ≈ 36 万 km/h，是"看得到明显位移、又不至于一帧飞出可视范围"的量级；
     * 星空在无穷远，所以速度只影响 HUD 与目标距离，不影响画面观感——
     * 想要更有"远航感"就调大这个数，不必动别处。
     *
     * 现在它有两层含义：① 按钮点动的速度参照；② 没有档位信息时
     * （`FlightInput.forwardSpeedRangeKmPerSecond` 未给）的加速度参照量程。
     */
    const val CRUISE_SPEED_KM_PER_SECOND = 100f

    /**
     * 平移速度相对巡航速度的比例。
     *
     * 0.35 是侧推器弱于主推力的常见设定；调大会让平移显得像"横着飞的主引擎"。
     */
    const val STRAFE_SPEED_RATIO = 0.35f

    /**
     * 偏航角速度上限（弧度/秒）。0.293 ≈ 16.8°/s：转 90° 约 5.4 s。
     *
     * 2026-12-09：用户反馈"转向速度太快"，三轴上限一律取原值的 2/3
     * （0.44 → 0.293）。只降上限、不降加速度参照（见
     * [ROTATION_REFERENCE_RAD_PER_SECOND]），所以"推满到满舵"的到位时间反而更短。
     */
    const val YAW_RATE_RAD_PER_SECOND = 0.293f

    /** 俯仰角速度上限（弧度/秒）。0.233 ≈ 13.4°/s（原 0.35 的 2/3）。 */
    const val PITCH_RATE_RAD_PER_SECOND = 0.233f

    /** 翻滚角速度上限（弧度/秒）。0.527 ≈ 30.2°/s（原 0.79 的 2/3）。 */
    const val ROLL_RATE_RAD_PER_SECOND = 0.527f

    /**
     * 自动转向 / 瞄准的**死区**（弧度，约 1.0°）。
     *
     * 自动朝向（[AutoFacingTurn]）与比例转向（`autopilot/ApproachSteering`）必须共用同一个值：
     * 两处各写一个会出现"对准判据说到了、剖面还在转"的僵持。
     *
     * 1° 在 0.01 AU 处约 260 km 横向误差，但真正的到达判据是球心距（不是朝向），
     * 所以这 1° 不影响命中；再小则轴位会在 0 附近逐帧抖动。
     */
    const val ATTITUDE_DEADBAND_RADIANS = 0.0175

    /**
     * 转向的参照量程（弧度/秒）：**刻意保留旧滚转上限 0.79**，不跟着三轴上限一起降。
     *
     * 2026-12-09 用户只要求"转向速度上限变 2/3"：上限降了、加速度不动，
     * 满行程到满舵的**到位时间更短**（0.79 → 新滚转 0.527 只占参照的 2/3 行程），
     * 手感是"慢而干脆"而不是"又慢又肉"。若把它也跟着降到 0.527，
     * 加速度会同步降 1/3，玩家会读成"推了没反应"。
     */
    const val ROTATION_REFERENCE_RAD_PER_SECOND = 0.79f

    /**
     * 单步最大 dt（秒）。
     *
     * 0.1 s：应用切后台 / 掉帧后 dt 可能是几秒，直接积分会让姿态与位置跳跃式变化。
     * 截断相当于"丢掉这段时间"，比补算更安全（补算会瞬时转过 180°）。
     */
    const val MAX_STEP_SECONDS = 0.1f

    /**
     * 推进一帧。
     *
     * @param state 当前状态
     * @param input 本帧输入（`-1..1`，[FlightAxis.THROTTLE] 为 `0..1`）
     * @param deltaSeconds 距上一帧的秒数；`<= 0` 原样返回，超过 [MAX_STEP_SECONDS] 会被截断
     * @return 新状态（不修改入参）
     */
    fun step(state: FlightState, input: FlightInput, deltaSeconds: Float): FlightState {
        if (deltaSeconds <= 0f || !deltaSeconds.isFinite()) return state
        val delta = min(deltaSeconds, MAX_STEP_SECONDS)
        val throttle = input.throttle.coerceIn(0f, 1f)

        // ---- 姿态：目标角速度 → 加速度斜坡 → 局部轴增量右乘 ----
        // 符号：绕 +Y 正转是"左转"，所以右转取负；抬头绕 +X 正转；右翻滚绕 −Z（即绕 +Z 取负）。
        val yawInput = input.yaw.coerceIn(-1f, 1f)
        val pitchInput = input.pitch.coerceIn(-1f, 1f)
        val rollInput = input.roll.coerceIn(-1f, 1f)
        val targetYawRate = -yawInput * YAW_RATE_RAD_PER_SECOND
        val targetPitchRate = pitchInput * PITCH_RATE_RAD_PER_SECOND
        val targetRollRate = -rollInput * ROLL_RATE_RAD_PER_SECOND

        val yawRate = rampRate(state.yawRateRadPerSecond, targetYawRate, kotlin.math.abs(yawInput), delta)
        val pitchRate = rampRate(state.pitchRateRadPerSecond, targetPitchRate, kotlin.math.abs(pitchInput), delta)
        val rollRate = rampRate(state.rollRateRadPerSecond, targetRollRate, kotlin.math.abs(rollInput), delta)

        val deltaRotation = FlightQuat.fromLocalEuler(yawRate * delta, pitchRate * delta, rollRate * delta)
        // 积分在 `A`（天球姿态）上做，结果写回 `R`；`Δ` 一个字节都不碰（ADR-0015 §3.2 / 不变式 I2）。
        // `R = Δ · A⁻¹`：飞船右转 ⇒ 天球相对舱室左转（与 `SkyFlightRigTest.右转会让星空向左移动` 同号）。
        val nextShipAttitude = (state.shipAttitude * deltaRotation).normalized()
        val nextSkyRotation = (state.modelAttitude * nextShipAttitude.conjugate()).normalized()

        // ---- 线速度：沿船体局部轴，同一个加速度斜坡 ----
        // 前进有两个来源：滑块给出的绝对目标速度（`targetForwardSpeedKmPerSecond`），
        // 加上按钮点动（`longitudinal`，按巡航速度折算）。只给按钮时退化成本来的行为。
        val buttonForward =
            input.longitudinal.coerceIn(-1f, 1f).toDouble() *
                CRUISE_SPEED_KM_PER_SECOND *
                throttle
        val targetForward = (input.targetForwardSpeedKmPerSecond?.toDouble() ?: 0.0) + buttonForward
        val strafeRange = (CRUISE_SPEED_KM_PER_SECOND * STRAFE_SPEED_RATIO).toDouble()
        val targetStrafeRight = input.strafeRight.coerceIn(-1f, 1f).toDouble() * strafeRange * throttle
        val targetStrafeUp = input.strafeUp.coerceIn(-1f, 1f).toDouble() * strafeRange * throttle

        // 参照量程按档：亚光速 2998 km/s 与星系团跃迁 1.7e22 km/s 不能用同一个加速度常数。
        // **不用当前速度做参照**：那会让 a = v/T 变成指数衰减，减速又回到"永远差一点"。
        val forwardRange =
            input.forwardSpeedRangeKmPerSecond
                .takeIf { it > 0f }
                ?.toDouble()
                ?: CRUISE_SPEED_KM_PER_SECOND.toDouble()

        // 加速行程：杆离零速点多远。没给就用按钮量兜底（见 `FlightInput` 注释）。
        val forwardAuthority =
            (
                input.forwardAccelerationFraction
                    ?: maxOf(
                        kotlin.math.abs(input.longitudinal.coerceIn(-1f, 1f)),
                        if (input.targetForwardSpeedKmPerSecond != null) 1f else 0f,
                    )
            ).toDouble()

        val velocity =
            FlightVelocity(
                forwardKmPerSecond =
                    // 杆停在降档档位时"保持速度不变"：那一段是降档意图，不是速度指令。
                    // 例外：按钮点动（`longitudinal`）仍要能用 —— 操作台上那是另一路输入。
                    if (input.holdsForwardSpeed && input.longitudinal == 0f) {
                        state.velocity.forwardKmPerSecond
                    } else if (input.throttleStroke != null && input.longitudinal == 0f) {
                        // 速度行程本身已限速，再套普通加速度斜坡会让非线性区间的迟滞失真。
                        input.throttleStroke.speedAfter(state.velocity.forwardKmPerSecond, delta)
                    } else {
                        AccelerationModel.rampToward(
                            current = state.velocity.forwardKmPerSecond,
                            target = targetForward,
                            controlFraction = forwardAuthority.coerceIn(0.0, 1.0),
                            referenceMagnitude = forwardRange,
                            rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                            deltaSeconds = delta.toDouble(),
                            brakeFraction = input.brakeFraction?.toDouble(),
                        )
                    },
                strafeRightKmPerSecond =
                    AccelerationModel.rampToward(
                        current = state.velocity.strafeRightKmPerSecond,
                        target = targetStrafeRight,
                        controlFraction = kotlin.math.abs(targetStrafeRight) / strafeRange,
                        referenceMagnitude = strafeRange,
                        rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                        deltaSeconds = delta.toDouble(),
                    ),
                strafeUpKmPerSecond =
                    AccelerationModel.rampToward(
                        current = state.velocity.strafeUpKmPerSecond,
                        target = targetStrafeUp,
                        controlFraction = kotlin.math.abs(targetStrafeUp) / strafeRange,
                        referenceMagnitude = strafeRange,
                        rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                        deltaSeconds = delta.toDouble(),
                    ),
            )

        // ---- 位置：用**新**姿态把局部速度转成世界速度再积分（半隐式，转向时位移方向与画面一致）----
        val nextStateForVelocity =
            state.copy(skyRotation = nextSkyRotation, velocity = velocity, throttle = throttle)
        val worldVelocityMetersPerSecond = nextStateForVelocity.worldVelocityKmPerSecond() * 1000f
        val positionMeters = state.positionMeters + worldVelocityMetersPerSecond * delta

        return FlightState(
            modelAttitude = state.modelAttitude,
            skyRotation = nextSkyRotation,
            velocity = velocity,
            positionMeters = positionMeters,
            throttle = throttle,
            yawRateRadPerSecond = yawRate,
            pitchRateRadPerSecond = pitchRate,
            rollRateRadPerSecond = rollRate,
            // 转向在 `A` 上右乘局部增量、不换口径（天球系还在天球系、贴地态还在贴地态），
            // 所以保留入参口径；重置成默认 SKY 会把贴地态（BODY）冲掉（BUG-0375 复现第 2 次）。
            attitudeFrame = state.attitudeFrame,
        )
    }

    /**
     * 一个姿态轴一帧的推进：目标角速度由输入给出，加速度由输入行程给出。
     *
     * @param current 当前实际角速度（rad/s，带符号）
     * @param target 目标角速度（rad/s，带符号）
     * @param controlFraction 该轴的输入行程 `0..1`（取绝对值：左右推一样有力）
     * @param deltaSeconds 本帧秒数（已截断）
     */
    private fun rampRate(current: Float, target: Float, controlFraction: Float, deltaSeconds: Float): Float =
        AccelerationModel.rampToward(
            current = current.toDouble(),
            target = target.toDouble(),
            controlFraction = controlFraction.toDouble(),
            referenceMagnitude = ROTATION_REFERENCE_RAD_PER_SECOND.toDouble(),
            rampSeconds = AccelerationModel.ROTATION_RAMP_SECONDS.toDouble(),
            deltaSeconds = deltaSeconds.toDouble(),
        ).toFloat()
}

/**
 * 判断状态是否已经静止（速度与角速度都可忽略）。HUD 用来隐藏"运动中"提示。
 *
 * @param tolerance 速度阈值 km/s，默认 0.05（肉眼不可见的漂移）
 */
fun FlightState.isStationary(tolerance: Float = 0.05f): Boolean =
    velocity.magnitude() < tolerance &&
        kotlin.math.abs(yawRateRadPerSecond) < 0.01f &&
        kotlin.math.abs(pitchRateRadPerSecond) < 0.01f &&
        kotlin.math.abs(rollRateRadPerSecond) < 0.01f

/** 世界坐标位移的快捷读取（米）。 */
fun FlightState.positionMagnitudeMeters(): Float = positionMeters.length()

/** 船头方向与某个世界方向的夹角余弦（`1` = 正对）。用于"目标是否在视野中心"。 */
internal fun FlightState.alignmentWith(direction: Vec3): Float =
    Vec3.dot(headingDirection(), direction.normalized())
