package com.spacetraveler.interaction

import com.spacetraveler.math.FlightQuat
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 抓握时的**旋转跟随**：手腕姿态增量 → 整件姿态，并按 [STEP_DEGREES] 量化。
 *
 * ## 为什么需要单独一份
 *
 * 平板、座舱三件套、锚点模型三处都要"抓住之后跟着手腕转"，判据必须**只有一份**：
 * 三处各写一次 `Δ = 现在 · 起点⁻¹` 时，只要有一处忘了右乘/左乘顺序不同，
 * 三件物体的转向就会差一个坐标系（BUG-0035 那类"拧反"的形态）。
 *
 * ## 平台没有可直接用的接口（2026-12-08 核实）
 *
 * PICO Spatial SDK 的手势接口里只有两个带旋转的：
 * `detectSpatialRotateGesture()` 与 `detectSpatialTransformGesture()`，
 * 两者都要求**双手捏合**（官方原文见
 * `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` §2），
 * 而且回调给的是**增量**、挂在 `SpatialView` 的 `pointerInput` 上。
 * 本项目的抓握是"握拳抓住一件实体、再拧手腕"，既不是双手捏合，也不是 Compose 视图手势，
 * 所以走手部关节的腕姿态（`HandJointPose.rotation`，局部 → 世界）。
 * 这一条口径写在 `docs/changes/2026-12-08-grab-rotation-follow.md`。
 *
 * ## 为什么量化"累计增量"而不是"每帧增量"
 *
 * 抓住那一刻记下起点姿态，之后每帧都算**相对起点**的总转角再量化：
 * 于是 1° 是绝对刻度，手停在 37.4° 就一直是 37°，不会因为每帧四舍五入而慢慢漂走。
 *
 * 纯函数、零 SDK：可在 JVM 里直接测（`GrabRotationTest`）。
 */
object GrabRotation {

    /**
     * 旋转步进（度）：用户 2026-12-08 定"暂定 1 度"。
     *
     * 1° 在 0.5 m 外的平板上约 8.7 mm 位移，肉眼看得见"一格一格"；
     * 再小就与腕关节抖动（1–2°）同量级，会被读成持续漂移。
     */
    const val STEP_DEGREES: Float = 1f

    /** 四元数模长的下限：低于它就是读到零值 / 半截数据（平台丢帧的形态）。 */
    private const val MIN_QUAT_LENGTH: Float = 0.5f

    /**
     * 手腕姿态增量 `Δ = 现在 · 起点⁻¹`（局部 → 世界）。
     *
     * 先转起点姿态的逆、再转现在的姿态 —— 这样得到的 Δ 是"手相对起点多转了多少"，
     * 与手当前朝向无关，不会自激。
     *
     * @param startHand 抓住那一刻的手腕姿态（单位四元数）
     * @param nowHand 本帧手腕姿态（单位四元数）
     * @return 增量（已归一化）；任一输入不可信时返回 `null`
     */
    fun handDelta(startHand: FlightQuat, nowHand: FlightQuat): FlightQuat? {
        if (!isUsable(startHand) || !isUsable(nowHand)) return null
        return (nowHand * startHand.conjugate()).normalized()
    }

    /**
     * 把一次旋转量化到 [stepDegrees] 的整数倍（轴不变，只圆整转角）。
     *
     * 四元数有双重覆盖（`q` 与 `-q` 是同一个旋转），所以先统一到 `w >= 0`
     * （转角 0..π）；否则 `atan2` 会把"转了 350°"读成"转了 10°"的补角，
     * 量化结果与玩家的手势方向相反。
     *
     * @param delta 待量化的旋转（不必归一化）
     * @param stepDegrees 步进（度）；`<= 0` 表示不量化（原样归一化返回）
     * @return 量化后的旋转；输入退化时返回 [FlightQuat.IDENTITY]
     */
    fun quantize(delta: FlightQuat, stepDegrees: Float = STEP_DEGREES): FlightQuat {
        if (!isUsable(delta)) return FlightQuat.IDENTITY
        val normalized = delta.normalized()
        if (stepDegrees <= 0f) return normalized
        val aligned =
            if (normalized.w < 0f) {
                FlightQuat(-normalized.x, -normalized.y, -normalized.z, -normalized.w)
            } else {
                normalized
            }
        val xyzLength = sqrt(aligned.x * aligned.x + aligned.y * aligned.y + aligned.z * aligned.z)
        // 转角 θ = 2·atan2(|xyz|, w)；`w >= 0` 时 θ ∈ [0, π]
        val angleRadians = 2f * atan2(xyzLength, aligned.w)
        if (angleRadians <= 0f || xyzLength <= 0f) return FlightQuat.IDENTITY
        val stepRadians = Math.toRadians(stepDegrees.toDouble()).toFloat()
        val steps = (angleRadians / stepRadians).roundToInt()
        if (steps == 0) return FlightQuat.IDENTITY
        val axis = aligned.rotationAxis()
        if (axis.lengthSquared() <= 0f) return FlightQuat.IDENTITY
        return FlightQuat.fromAxisAngle(axis, steps * stepRadians)
    }

    /**
     * 抓住之后整件应该摆成什么姿态：`起点姿态` 再叠加**量化过的**手腕增量。
     *
     * @param startRoot 抓住那一刻整件的姿态（单位四元数）
     * @param startHand 抓住那一刻的手腕姿态；`null` = 那一帧没有旋转数据
     * @param nowHand 本帧手腕姿态；`null` = 这一帧丢失旋转数据
     * @param stepDegrees 步进（度）
     * @return 新姿态；任一输入缺失 / 退化时返回 `null`（调用方保持上一帧姿态，不要写零值）
     */
    fun following(
        startRoot: FlightQuat,
        startHand: FlightQuat?,
        nowHand: FlightQuat?,
        stepDegrees: Float = STEP_DEGREES,
    ): FlightQuat? {
        if (!isUsable(startRoot) || startHand == null || nowHand == null) return null
        val delta = handDelta(startHand, nowHand) ?: return null
        val stepped = quantize(delta, stepDegrees)
        return (stepped * startRoot).normalized()
    }

    /**
     * 把**偏航角**（弧度）量化到 [stepDegrees] 的整数倍（只有绕 +Y 一个自由度的部件用）。
     *
     * @param radians 累计偏航（弧度，右手定则绕 +Y）
     * @param stepDegrees 步进（度）；`<= 0` 表示不量化
     * @return 量化后的偏航（弧度）
     */
    fun quantizeRadians(radians: Float, stepDegrees: Float = STEP_DEGREES): Float {
        if (!radians.isFinite() || stepDegrees <= 0f) return radians
        val stepRadians = Math.toRadians(stepDegrees.toDouble()).toFloat()
        return (radians / stepRadians).roundToInt() * stepRadians
    }

    /**
     * 姿态是否可信：有限、模长接近 1。
     *
     * 平台丢帧时手部关节会给全 0 四元数（模长 0），直接拿它算增量会得到 NaN / 零缩放。
     */
    private fun isUsable(quat: FlightQuat): Boolean {
        if (!quat.x.isFinite() || !quat.y.isFinite() || !quat.z.isFinite() || !quat.w.isFinite()) return false
        return quat.length() >= MIN_QUAT_LENGTH
    }
}
