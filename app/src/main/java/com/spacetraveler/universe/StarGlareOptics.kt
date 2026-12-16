package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import kotlin.math.tan

/** 半宽和偏移都是单位距离下的切平面长度，应用时才乘天球距离。 */
internal data class StarGlareProfile(
    val coreHalfSize: Float,
    val coreGain: Float,
    val scatterOffset: Vec3,
    val scatterHalfLength: Float,
    val scatterHalfWidth: Float,
    val scatterGain: Float,
)

/**
 * 舷窗主星的简化点扩散模型。光球始终钉在天球方向上，只有散射光向视野中心扩散。
 * 两个圆滑的亮度分量分别控制亮核与宽晕，没有固定的光线或跟时间旋转的图案。
 */
internal object StarGlareOptics {
    /** 贴图的半亮半径。远景亮核的半亮角由恒星显示角径给定。 */
    const val HALF_LIGHT_RADIUS = 0.20f

    /**
     * 两个方向都在天球系、已归一。20° 左右核心增益变化过半。背向时保持最暗档，
     * 避免 sin² 在 180° 重新变亮。系数是显示调校，不影响恒星光度或船内的灯。
     */
    fun alignment(star: Vec3, forward: Vec3): Float {
        val cosine = Vec3.dot(star, forward).coerceIn(0f, 1f)
        val c2 = cosine * cosine
        return (0.13f * c2 / (1f - 0.87f * c2)).coerceIn(0f, 1f)
    }

    fun profile(star: Vec3, forward: Vec3, halfAngleDegrees: Float): StarGlareProfile {
        val focus = alignment(star, forward)
        val offAxis = 1f - focus
        // 直接用未归一化的切向量做位移，视线穿过星心时连续归零，无方位角跳变。
        val tangent = forward - star * Vec3.dot(forward, star)
        val core = tan(Math.toRadians(halfAngleDegrees.toDouble())).toFloat() / HALF_LIGHT_RADIUS
        val spread = (halfAngleDegrees / StarGlareModel.GLARE_UNITY_HALF_ANGLE_DEG).coerceIn(1f, 1.25f)
        return StarGlareProfile(
            coreHalfSize = core,
            coreGain = 0.45f + 0.55f * focus,
            scatterOffset = tangent * (0.028f * spread),
            scatterHalfLength = (0.082f + 0.038f * offAxis) * spread,
            scatterHalfWidth = (0.082f - 0.055f * offAxis) * spread,
            // 给通用圆面贴图的临边昏暗留余量，宽晕过亮会衬出一圈暗边。
            scatterGain = 0.18f + 0.50f * focus,
        )
    }

    /** 大光球正视时略微抬高曝光，保留随视半角增加的降亮度趋势和黑子对比。 */
    fun discGain(distanceGain: Float, focus: Float): Float =
        distanceGain + (1f - distanceGain) * (0.06f + 0.26f * focus)

    /** 外晕对离轴更敏感，光球不会在转头时整体忽明忽暗。 */
    fun coronaGain(focus: Float): Float = 0.74f + 0.48f * focus
}
