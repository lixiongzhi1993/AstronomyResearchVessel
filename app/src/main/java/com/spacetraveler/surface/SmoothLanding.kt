package com.spacetraveler.surface

import com.spacetraveler.universe.CelestialRenderPlacement
import kotlin.math.sin

/** 物理接触走平均球面。地貌仅用于太空外观，保留旧地表世界供后续研究。 */
object SmoothLanding {
    const val GENERATE_WORLD = false

    // 圆面没有球体前缘穿窗问题。只压缩深度，保持双精度导航计算出的张角。
    // 与着色器的最近观察距离一致，避免正好 90° 半角时投影奇异。
    fun discPlacement(base: CelestialRenderPlacement, physicalHalfDeg: Double): CelestialRenderPlacement {
        val angle = physicalHalfDeg.coerceIn(0.0, 89.0)
        return base.copy(
            renderRadiusM = base.renderDistanceM * sin(Math.toRadians(angle)),
            halfAngleDegrees = angle,
            physicalHalfAngleDegrees = angle,
        )
    }
}
