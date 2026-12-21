package com.spacetraveler.window.activity

import com.spacetraveler.math.Vec3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * 注视方向的一阶低通平滑（**纯逻辑**，可在 JVM 单测里把时间常数钉死）。
 *
 * ## 为什么要平滑
 *
 * 注视分区的动作是「整片内容升降档」。ADR-0017 §3.3 的文献结论：人眼对**闪烁与运动**
 * 的敏感度远高于对分辨率的敏感度，而星空（点状自发光）与星尘（运动条纹）恰恰是
 * 外周最容易察觉异常的两类内容。头姿本身在 VR 里带抖动（心跳、颈肌微动），
 * 拿原始朝向直接判档，窗就会在阈值上每帧翻转。
 *
 * 所以判定用的方向必须是「平滑后的注视方向」，而不是原始头朝向。
 *
 * ## 为什么是 200 ms 一阶低通
 *
 * 一阶低通的阶跃响应是 `1 − e^(−t/τ)`：τ = 0.2 s 时 200 ms 走完 **63%**、600 ms 走完 95%。
 * 这个量级能把逐帧抖动压掉一个数量级，又不会在"转头看另一扇窗"时明显滞后
 * （滞后只影响外围窗的档位，不影响玩家正在看的那扇 —— 那扇本来就判 A）。
 *
 * 做过时间常数对比：τ 取 0.5 s 时快速转头会出现"看向新窗、旧窗还是 A、新窗还是 B"
 * 的错档（一次转头约 0.3 s）；取 0.05 s 时抖动又压不住。0.2 s 是 ADR-0017 §3.3 的建议值。
 *
 * ## 为什么按**角度**插值（不是线性插值向量后归一化）
 *
 * 两个单位向量线性插值再归一化（nlerp）的角速度**不均匀**：角度越大每帧走得越少。
 * 90° 的阶跃用 20 帧走完时，nlerp 只走了 56% 的角度，而一阶低通要求 63%（`1 − e⁻¹`）——
 * 于是"200 ms 走完 63%"这句话在实现里就不成立了，调参时没法按公式推。
 * 这里改成**按角度插值**（slerp）：每帧把方向朝着目标转 `α × 当前夹角`，
 * 于是剩余夹角严格按 `e^(−t/τ)` 衰减，与公式一致。
 *
 * ## 线程
 *
 * 只在组合根的单线程帧循环里读写；不是线程安全的，也不需要是。
 *
 * @param timeConstantSeconds 时间常数 τ（秒）；非正数按默认值处理
 */
class GazeDirectionSmoother(
    private val timeConstantSeconds: Float = DEFAULT_GAZE_SMOOTHING_SECONDS,
) {

    /** 上一次输出的平滑方向（单位向量）；`null` = 还没收到过有效输入。 */
    private var smoothed: Vec3? = null

    /**
     * 推进一帧。
     *
     * @param target 本帧的**原始**注视方向（Stage 坐标，任意长度；内部归一化）
     * @param deltaSeconds 距上一帧的秒数；`<= 0`（首帧 / 帧时钟回退）时直接吸附到 [target]
     * @return 平滑后的单位向量。输入退化（零向量 / NaN）且没有历史时返回 [Vec3.FORWARD]
     *   （Stage 坐标下 `-Z` 是正前方，`FORWARD` 就是"朝前看"，是最保守的兜底）
     */
    fun update(target: Vec3, deltaSeconds: Float): Vec3 {
        // 归一化会顺带把 NaN 放大成 NaN，必须先判有效
        val targetUnit = target.normalizedOrNull()
        val previous = smoothed
        if (targetUnit == null) {
            // 坏输入不能污染历史：宁可这一帧继续用旧方向，也不要让判定跳到一个随机方向
            return previous ?: Vec3.FORWARD
        }
        if (previous == null || !(deltaSeconds > 0f) || !deltaSeconds.isFinite()) {
            smoothed = targetUnit
            return targetUnit
        }
        val tau =
            if (timeConstantSeconds > 0f) timeConstantSeconds else DEFAULT_GAZE_SMOOTHING_SECONDS
        // α = 1 − e^(−dt/τ)：dt 越大越接近 1
        val alpha = 1f - exp(-deltaSeconds / tau)
        if (alpha >= SNAP_ALPHA) {
            // 帧卡顿（dt ≥ ~0.92 s）时直接吸附：指数衰减已走完 99%，继续插值只剩拖尾
            smoothed = targetUnit
            return targetUnit
        }
        val cosine = Vec3.dot(previous, targetUnit).coerceIn(-1f, 1f)
        val angle = acos(cosine.toDouble()).toFloat()
        if (angle < ANGLE_EPSILON_RAD) {
            // 已经重合：不用改（也避免除零）
            smoothed = targetUnit
            return targetUnit
        }
        // 目标方向里**垂直于** previous 的分量：旋转平面的方向
        val perpendicular = targetUnit - previous * cosine
        val perpendicularLength = perpendicular.length()
        if (perpendicularLength < ANGLE_EPSILON_RAD) {
            // 正好反向（180°）：没有唯一的旋转平面，只能吸附
            smoothed = targetUnit
            return targetUnit
        }
        val perpendicularUnit = perpendicular * (1f / perpendicularLength)
        val stepRad = angle * alpha
        val next = previous * cos(stepRad) + perpendicularUnit * sin(stepRad)
        val nextUnit = next.normalizedOrNull()
        if (nextUnit == null) {
            smoothed = targetUnit
            return targetUnit
        }
        smoothed = nextUnit
        return nextUnit
    }

    /** 当前平滑方向（调试读数用）；还没收到过有效输入时为 `null`。 */
    fun current(): Vec3? = smoothed

    /**
     * 清空历史：下一次 [update] 直接吸附。
     *
     * 切"注视分区"开关、传送/瞬移船位、重新标定之后都要清 —— 否则会用上一处的方向
     * 平滑一段距离，读出来的档位像是错的。
     */
    fun reset() {
        smoothed = null
    }
}

/**
 * 归一化；长度过小或含非有限值时返回 `null`（而不是 NaN 向量）。
 *
 * 用长度平方判：`length() < 1e-6` 与 `lengthSquared() < 1e-12` 等价，后者不需要开方。
 */
private fun Vec3.normalizedOrNull(): Vec3? {
    val lengthSquared = lengthSquared()
    if (!lengthSquared.isFinite() || lengthSquared < 1e-12f) return null
    return normalized()
}

/**
 * 默认时间常数（秒）。
 *
 * 200 ms = ADR-0017 §3.3 的建议值：200 ms 走完 63% 的阶跃，既能压住头姿抖动，
 * 又不会在 0.3 s 的转头里把档位留在旧窗上。
 */
const val DEFAULT_GAZE_SMOOTHING_SECONDS = 0.2f

/**
 * 直接吸附的阈值（α ≥ 0.99 ⇒ `Δ` ≥ 4.6τ ≈ 0.92 s）。
 *
 * 帧卡顿 / 应用从后台回来时 `Δ` 会很大，此时继续按 α 插值只剩 0.7% 的拖尾，
 * 却会让"档位要等两帧才对" —— 直接吸附更接近玩家看到的事实（他确实转过头了）。
 */
private const val SNAP_ALPHA = 0.99f

/**
 * 视为"方向已重合"的夹角（弧度）：1e-4 rad ≈ 0.006°，远小于任何有意义的判定精度。
 *
 * 低于它就不做旋转：`perp / |perp|` 在夹角趋零时会放大浮点噪声，转出来的方向会抖。
 */
private const val ANGLE_EPSILON_RAD = 1e-4f
