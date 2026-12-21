package com.spacetraveler.flight

import kotlin.math.abs
import kotlin.math.sign
import com.spacetraveler.drive.ThrottleLever

/**
 * 加速度式操控模型：**杆位决定"速度上限 + 加速度大小"，不直接决定速度**。
 *
 * ## 为什么从「一阶逼近」换成「线性斜坡」
 *
 * 旧实现用 `1 − exp(−dt/τ)` 把速度拉向目标：那本质上是**误差反馈**——
 * 误差越大加速度越大，所以杆一推船就"窜"，而且永远追不到（渐近收敛）。
 * 玩家反馈「太跟手」说的就是这件事。
 *
 * 新模型把两件事拆开：
 *
 * | 杆位给什么 | 由谁决定 |
 * | --- | --- |
 * | 目标速度（上限） | `ThrottleLever` 的档内映射（已有） |
 * | 加速度大小 | **本文件**：`加速度上限 × 杆行程` |
 *
 * 于是拉一半行程 = 上限一半的速度 + 一半的加速度；拉到目标值那一帧加速度**直接归 0**，
 * 速度精确停在目标上，不会越过、也不会拖着一条渐近尾巴。
 *
 * ## 三个量的定义
 *
 * ```
 * 加速度上限 = 参照量程 ÷ FULL_RAMP_SECONDS        （每档一个常数，见下）
 * 行程等效   = 杆离零速点多远（0..1）              （加速时）
 *            = 杆从远端拉回多少（0..1）            （减速时）
 * 实际加速度 = 加速度上限 × 行程等效
 * ```
 *
 * ### 参照量程为什么按"档"取
 *
 * 亚光速上限 2998 km/s，星系团跃迁上限约 1.7×10²² km/s —— 差 19 个数量级。
 * 用同一个 km/s² 常数会让高挡"一帧就到位"。所以参照量程由调用方按**当前档**传入
 * （`FlightInput.forwardSpeedRangeKmPerSecond`），本类不认识档位。
 *
 * ### 刹车为什么按"杆从远端拉回多少"算（2026-11-01 改）
 *
 * 旧实现减速一律按满行程算（"松手必须能停"）。负责人给了更细的规则：
 *
 * > 减速的加速度以油门距离远端的行程来计算（即距离 0 速度区越近，减速的加速度越大）。
 *
 * 于是减速行程由 `ThrottleLever.brakeFraction` 给出（越靠近零速点越大），
 * 本类只吃这个数，不认识杆。**安全底线保留**：[BRAKE_AUTHORITY_MIN] 保证
 * 行程再小也不会把加速度变成 0（否则速度会冻在半路，看起来像卡死）。
 * 另外"全停"按钮走 `FlightInputState.releaseAll()`（把杆收回零速点），
 * 所以"松手必须能停"仍然成立，不依赖减速行程的大小。
 *
 * ### 为什么还要"目标占量程的比例"兜底
 *
 * 有两个档位的杆在正中时目标**不是 0**：超巡的行程零点是最低速 `0.001c`、
 * 跃迁档是 `v_min`。它们的行程是 0 —— 只按行程算会得到"杆回中也加速不起来"。
 * 所以加速行程取 `max(杆行程, |目标| ÷ 参照量程)`：后半项正好是
 * "走到这个目标至少要多大的加速度"，于是任何目标都能在 FULL_RAMP_SECONDS 内到达。
 *
 * ## 帧率无关
 *
 * 线性斜坡的积分是精确的（`v += a·dt` 再夹到目标），30 fps 与 90 fps 走过的时间一样。
 * `modular-decoupling.mdc` 要求的"可脱离模拟器单测"也因此成立：本类没有时间、没有 SDK。
 */
object AccelerationModel {

    /**
     * 满行程下从静止加速到参照量程所需的时间（秒）。
     *
     * 2.6 s 的依据：旧的 τ=0.55 s 一阶响应在约 1.9 s 到 97%，玩家反馈"太快"。
     * 线性斜坡在 2.6 s 走完全程，前 1 s 只到 38%（旧模型 84%），
     * 起步的"重量感"主要来自这段差异。调到 1.5 s 会重新变得跟手，调到 5 s 像货船。
     */
    const val FULL_RAMP_SECONDS = 2.6f

    /** 满行程斜坡时间（`Double` 版本，供 `AccelerationModel.rampToward` 的精确重载使用）。 */
    val FULL_RAMP_SECONDS_PRECISE: Double = FULL_RAMP_SECONDS.toDouble()

    /**
     * 转向的满行程斜坡时间（秒）。
     *
     * 0.6 s 比平移短：姿态是第一人称的"自己的头"，慢到 2.6 s 会晕。
     * 旧的一阶响应 τ=0.18 s 约 0.4 s 到 90%；这里改成 0.6 s 的线性斜坡，
     * 起步更缓、到位更干脆（加速度在到达那一帧归零）。
     */
    const val ROTATION_RAMP_SECONDS = 0.6f

    /**
     * 减速时的行程等效值（`1` = 满行程）。
     *
     * 仅在调用方没给减速行程（`brakeFraction = null`）时使用，也就是
     * "按钮驱动"或单测的旧调用方式。正常驾驶路径上由
     * [`ThrottleLever.brakeFraction`] 按杆位给出，见类注释「刹车」。
     */
    const val BRAKE_AUTHORITY = 1.0

    /**
     * 单次调用的最大步长（秒）。
     *
     * 与 `FlightDynamics.MAX_STEP_SECONDS` 同一个值，这里再挡一次是为了本类
     * 被单独调用（单测、探针）时也不会被一个巨大的 dt 一步冲过目标。
     */
    const val MAX_STEP_SECONDS = 0.1f

    /** 单步最大 dt 的 `Double` 版本（与 [MAX_STEP_SECONDS] 同一个值）。 */
    val MAX_STEP_SECONDS_PRECISE: Double = MAX_STEP_SECONDS.toDouble()

    /**
     * 把 [current] 以"加速度上限 × 行程等效"的线性斜坡推向 [target]，**不越过目标**。
     *
     * ## 为什么参数是 `Double`
     *
     * 前进速度跨 25 个数量级（亚光速 3×10³ km/s ↔ 星系团跃迁 3.4×10²⁰ km/s）。
     * `docs/design/throttle-tiers-and-warp.md` 的 M2 验收项要求"用 `Double` 存语义速度"，
     * 这里落实：`Float` 在 1.2×10²⁰ 处的 ULP 是 **8.8×10¹² km/s**，
     * `Double` 是 **16384 km/s** —— 同样量的可表示余量大了 `5.4×10⁸` 倍。
     *
     * ⚠️ **但精度不是主修复，别指望它单独解决问题**：
     * 亚光速档每帧的减速步长只有约 115 km/s，`Double` 在 1×10²⁰ 处**照样吞掉**
     * （16384 > 115）。真正让"速度降不下来"的是**档位错配**：降档后当前速度还带着
     * 旧档量级，而斜坡用新档的加速度去追 —— 需要 10¹⁷ 秒。
     * 根治办法是 `FlightSession.rescaleSpeedToTier`：降档那一帧把速度**重标定**到新档。
     *
     * 姿态角速度只有 10⁻¹ 量级，`Double` 对它没有任何代价。
     * **不要为了"和姿态统一"把它改回 `Float`。**
     *
     * @param current 当前值（速度 km/s，或角速度 rad/s）
     * @param target 目标值（同单位）
     * @param controlFraction 操控行程 `0..1`：**加速**时用它（杆离零速点多远）
     * @param referenceMagnitude 参照量程（同单位的正数）：决定"满行程加速度上限"
     * @param rampSeconds 满行程从 0 走到 [referenceMagnitude] 所需的秒数
     * @param deltaSeconds 距上一帧的秒数；`<= 0` 原样返回
     * @param brakeFraction **减速**行程 `0..1`：杆从远端拉回多少。`null` = 满行程
     * @return 推进后的值；已经到达 / 越过目标时**精确等于** [target]
     */
    fun rampToward(
        current: Double,
        target: Double,
        controlFraction: Double,
        referenceMagnitude: Double,
        rampSeconds: Double,
        deltaSeconds: Double,
        brakeFraction: Double? = null,
    ): Double {
        if (!(deltaSeconds > 0.0) || !deltaSeconds.isFinite()) return current
        val difference = target - current
        if (difference == 0.0) return target
        if (!(referenceMagnitude > 0.0) || !(rampSeconds > 0.0)) return target

        val accelerating = abs(target) >= abs(current)
        val authority =
            if (accelerating) {
                // 目标本身占参照量程多少，就是"至少需要多少行程"：
                // 超巡的杆在正中时目标是 0.001c（不是 0），行程却是 0 ——
                // 只按行程算会得到"永远加速不起来"。取两者较大值，
                // 既保住"行程越远越快"，也保证任何目标都能在 FULL_RAMP_SECONDS 内到达。
                maxOf(controlFraction, abs(target) / referenceMagnitude)
                    .coerceIn(BRAKE_AUTHORITY_MIN, BRAKE_AUTHORITY)
            } else {
                (brakeFraction ?: BRAKE_AUTHORITY).coerceIn(BRAKE_AUTHORITY_MIN, BRAKE_AUTHORITY)
            }
        val accelPerSecond = referenceMagnitude / rampSeconds
        val maxStep = accelPerSecond * authority * minOf(deltaSeconds, MAX_STEP_SECONDS_PRECISE)
        if (!(maxStep > 0.0) || !maxStep.isFinite()) return current
        return if (abs(difference) <= maxStep) target else current + sign(difference) * maxStep
    }

    /**
     * 行程等效值的下限（`0..1`）。
     *
     * 0 会让"杆在正中但速度还没归零"这一帧的加速度变成 0 —— 速度冻在半路，
     * 玩家会以为卡住了。给一个极小正数既不改变手感，也不会让斜坡停摆。
     */
    private const val BRAKE_AUTHORITY_MIN = 1e-4
}
