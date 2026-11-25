package com.spacetraveler.flight

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 自动朝向这一帧处于剖面哪一段（`flight-controls.md` §2.2 的四段）。
 *
 * `CRUISE` **可以整段不存在**：剩余角小到爬不到本轴上限时，剖面是"加速 → 减速"两段。
 */
enum class TurnSegment {
    /** ① 加速转向：角速度按斜坡爬升，船"开始动起来"有延迟。 */
    ACCELERATE,

    /** ② 恒速转向：角速度钉在本轴上限，是主体过程。 */
    CRUISE,

    /** ③ 减速转向：剩余角进入刹车段，角速度按同一斜坡回落。 */
    BRAKE,

    /** ④ 锁定：剩余角已进入死区且角速度归零，姿态稳定不再微抖。 */
    LOCKED,
}

/**
 * 剖面一帧的输出。
 *
 * @param rateRadPerSecond 下一帧的角速度（rad/s）。**正 = 朝目标方向转**（偏航即右转、
 *   俯仰即抬头），与 `autopilot/ApproachSteering` 的轴位同号；负 = 仍在朝反方向转（需要先刹住）。
 * @param segment 这一帧属于四段的哪一段
 */
data class TurnRateStep(
    val rateRadPerSecond: Double,
    val segment: TurnSegment,
) {
    /** 是否已经转到位（可以停止发轴位）。 */
    val isLocked: Boolean get() = segment == TurnSegment.LOCKED
}

/**
 * **自动朝向**的转向剖面（纯函数，JVM 可测）。
 *
 * ## 它解决什么
 *
 * 跃迁准备流程要求"表演飞船转向的重量迟滞感"（负责人 2026-11-25）：
 * `加速 → 恒速 → 减速 → 锁定` 四段必须看得见。既有的两条路都不满足：
 *
 * | 既有实现 | 为什么不能用 |
 * | --- | --- |
 * | `autopilot/ApproachSteering` 比例控制 | 角速度 ∝ 误差角。180° 时误差角最大、角速度被推到任意大，一帧转完就是跳变 |
 * | `FlightSession.applyWarpAlignment` 的 `slerp` | 位置控制，连角速度都没有，读不出"重量" |
 *
 * ## 算法：按"刚好刹停"解理想角速度
 *
 * 设本轴上限 `v_max`、转向斜坡角加速度 `a`（[rampAccelerationRadPerSecondSquared]）、
 * 剩余角 `θ`（已扣除死区）。若这一帧以角速度 `v` 转，刹车到 0 还能转过
 * `v² / (2a)`（见 [brakingAngleForRate]），所以"刚好停在死区边界"的理想角速度是
 *
 * ```
 * v_ideal = min(v_max, √(2·a·max(0, θ − 死区)))
 * ```
 *
 * 于是四段不需要任何阈值去"分档"，它们从同一条曲线自然长出来：
 *
 * | 段 | 何时出现 | 判据 |
 * | --- | --- | --- |
 * | ① 加速 | 当前角速度比理想值小 | `v_ideal > v_current`（一帧变化被斜坡夹住） |
 * | ② 恒速 | 剩余角大到 `√(2aθ) > v_max` | `v_ideal` 被 `v_max` 截断 |
 * | ③ 减速 | 剩余角进入刹车段 | `v_ideal < v_max` 且不再增长 |
 * | ④ 锁定 | 剩余角 ≤ 死区且已刹停 | `v_ideal ≈ 0` 且 `v_next ≈ 0` |
 *
 * 刹车段的角度阈值因此是**反解出来的**（`v²/(2a)`），不是拍一个固定值 ——
 * 固定值会在不同剩余角下出现"刹过头"或"停不住"两种观感。
 *
 * ## 与 `FlightDynamics` 的分工（不要在这里积分姿态）
 *
 * 本对象**只回答"这一帧的角速度该是多少"**，并给出等价轴位（[axisFraction]）。
 * 姿态积分、角速度斜坡的最终执行者仍是 [`FlightDynamics`]（唯一所有者）：
 *
 * - 加速时飞控的行程 = 轴位大小，实际角加速度是 `a × 轴位`，比这里的 `a` 更缓
 *   —— 于是"起步有延迟"这一段由飞控真实执行，不是本函数伪造的；
 * - 减速时飞控的目标角速度量级小于当前值，走满行程刹车（`AccelerationModel`
 *   的 `brakeFraction = null` 分支），与这里反解的 `a` 同一个值。
 *
 * ## 符号约定
 *
 * 输入输出都用"朝目标方向为正"。调用方拿误差角（如 `ApproachSteering` 的 `yawError`）
 * 的**符号**乘上去，再除以本轴上限就得到轴位。`FlightDynamics` 里偏航存的符号是
 * "正 = 左转"，与这里相反 —— 转换只在发轴位那一处做，**不要在两处各反一次**。
 */
object AutoFacingTurn {

    /**
     * 转向斜坡的角加速度（rad/s²）。
     *
     * 由飞控的两个常数推出，不另立数值：`ROTATION_REFERENCE_RAD_PER_SECOND / ROTATION_RAMP_SECONDS`
     * = 0.79 / 0.6 ≈ 1.3167。**跟着飞控改**，否则"反解刹车角"与实际刹车距离对不上，
     * 表现为到位前突然顿一下或直接冲过死区。
     */
    val rampAccelerationRadPerSecondSquared: Double =
        (FlightDynamics.ROTATION_REFERENCE_RAD_PER_SECOND / AccelerationModel.ROTATION_RAMP_SECONDS)
            .toDouble()

    /**
     * 转向死区（弧度，约 1.0°）：与 `autopilot/ApproachSteering` 共用
     * [FlightDynamics.ATTITUDE_DEADBAND_RADIANS] 这一个值。
     *
     * 两处各写一个值会出现"对准判据说到了、剖面还在转"的僵持。
     */
    const val DEADBAND_RADIANS: Double = FlightDynamics.ATTITUDE_DEADBAND_RADIANS

    /**
     * 角速度比较的数值容差（rad/s）。
     *
     * 1e-3 ≈ 0.057°/s，比任何可见漂移都小一个量级以上；只用来吸收浮点误差与
     * 斜坡夹取后"差一点没到"的情况，不参与手感。
     */
    private const val RATE_EPSILON = 1e-3

    /**
     * 以角速度 [rateRadPerSecond] 按斜坡减到 0 所转过的角度（弧度）。
     *
     * `v² / (2a)`：恒定减速度的刹车距离公式。剖面用它反解"什么时候必须开始刹车"，
     * 测试用它作为"刹车段阈值不是拍脑袋"的判据。
     *
     * @return 非负角度；[rateRadPerSecond] 非有限时返回 0
     */
    fun brakingAngleForRate(rateRadPerSecond: Double): Double {
        if (!rateRadPerSecond.isFinite()) return 0.0
        return rateRadPerSecond * rateRadPerSecond / (2.0 * rampAccelerationRadPerSecondSquared)
    }

    /**
     * 推进一帧剖面，给出下一帧角速度。
     *
     * @param remainingRadians 还差多少角度（弧度，取绝对值；可为负，负值按 0 处理）
     * @param currentRateRadPerSecond 当前角速度（rad/s，**正 = 正朝目标转**）
     * @param axisCapRadPerSecond 本轴角速度上限（rad/s）：偏航
     *   [`FlightDynamics.YAW_RATE_RAD_PER_SECOND`]、俯仰 `PITCH_RATE_RAD_PER_SECOND`
     * @param deltaSeconds 本帧秒数
     * @param deadbandRadians 死区（弧度），默认 [`DEADBAND_RADIANS`]
     * @return 下一帧角速度与所属段；**非法输入一律返回角速度 0 + [TurnSegment.LOCKED]**
     *   （安全侧：宁可这一帧不转，也不返回 NaN 让姿态积分炸掉）
     */
    fun step(
        remainingRadians: Double,
        currentRateRadPerSecond: Double,
        axisCapRadPerSecond: Double,
        deltaSeconds: Double,
        deadbandRadians: Double = DEADBAND_RADIANS,
    ): TurnRateStep {
        if (!remainingRadians.isFinite() ||
            !currentRateRadPerSecond.isFinite() ||
            !axisCapRadPerSecond.isFinite() ||
            !deltaSeconds.isFinite() ||
            axisCapRadPerSecond <= 0.0 ||
            deltaSeconds <= 0.0
        ) {
            return TurnRateStep(rateRadPerSecond = 0.0, segment = TurnSegment.LOCKED)
        }

        val deadband = if (deadbandRadians.isFinite()) abs(deadbandRadians) else DEADBAND_RADIANS
        val remaining = remainingRadians.coerceAtLeast(0.0)
        // 刹车预算扣掉死区：目标不是"停在 0°"，而是"停在死区边界"，否则会反复进出死区抖动。
        val brakingBudgetRadians = (remaining - deadband).coerceAtLeast(0.0)
        val idealRate =
            min(axisCapRadPerSecond, sqrt(2.0 * rampAccelerationRadPerSecondSquared * brakingBudgetRadians))

        // 一帧角速度变化不超过 a·dt：与 `FlightDynamics.rampRate` 同一个斜坡上限。
        // 没有这一条，短角转向会在一帧内从 0 跳到上限（跳变，违反原则 2）。
        val maxRateChange = rampAccelerationRadPerSecondSquared * deltaSeconds
        val nextRate =
            idealRate.coerceIn(
                currentRateRadPerSecond - maxRateChange,
                currentRateRadPerSecond + maxRateChange,
            )

        val segment =
            when {
                // 已进入死区、且真的刹停了，才算锁定；还在刹的那一刻仍报减速段。
                idealRate <= RATE_EPSILON && abs(nextRate) <= RATE_EPSILON -> TurnSegment.LOCKED
                // **加速判据必须排在恒速之前**：理想值被上限截断时，从静止起步的第一帧
                // 角速度还在爬，不能因为"理想值 = 上限"就报成恒速段。
                nextRate > currentRateRadPerSecond + RATE_EPSILON -> TurnSegment.ACCELERATE
                idealRate <= RATE_EPSILON -> TurnSegment.BRAKE
                idealRate >= axisCapRadPerSecond - RATE_EPSILON -> TurnSegment.CRUISE
                else -> TurnSegment.BRAKE
            }
        return TurnRateStep(rateRadPerSecond = nextRate, segment = segment)
    }

    /**
     * 角速度 → 轴位比例（`-1..1`，与 `autopilot/ApproachSteering` 的 `yawAxis` / `pitchAxis` 同号）。
     *
     * 自动朝向只允许**发轴位**（`first-principles.mdc` §四），姿态由飞控积分。
     * 上限非法时返回 0（不转），避免除零得到 `Infinity` 灌进轴位。
     *
     * @param rateRadPerSecond 剖面给出的角速度（rad/s，正 = 朝目标转）
     * @param axisCapRadPerSecond 本轴上限（rad/s，必须 > 0）
     * @return 轴位；超过上限的部分被夹到 ±1
     */
    fun axisFraction(rateRadPerSecond: Double, axisCapRadPerSecond: Double): Double {
        if (!rateRadPerSecond.isFinite() || !axisCapRadPerSecond.isFinite() || axisCapRadPerSecond <= 0.0) {
            return 0.0
        }
        return (rateRadPerSecond / axisCapRadPerSecond).coerceIn(-1.0, 1.0)
    }
}
