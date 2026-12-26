package com.spacetraveler.navigation

import kotlin.math.ln

/** 根据已有接近走廊 d(t)=d(0) exp(-t/T)，给第一个需要皮肤的角径预留时间。
 * 只调有限期内的自动接近速度上限，飞行位移继续由原积分器产生。
 */
internal object LoadingPace {
    private const val MAX_SECONDS = 24.0
    private const val MIN_SPAN = 0.4

    /** 匀定朝向、无额外限速时到首次用图边界的预计秒数。仅供记录预测误差。 */
    fun secondsToBoundary(base: Double, distanceAu: Double, radiusAu: Double, cosine: Double): Double? {
        if (!base.isFinite() || base <= 0 || !radiusAu.isFinite() || radiusAu <= 0 ||
            !distanceAu.isFinite() || distanceAu <= 0 || !cosine.isFinite() || cosine <= 0.5
        ) return null
        val boundary = radiusAu / kotlin.math.sin(Math.toRadians(1.2))
        return (ln(distanceAu / boundary).coerceAtLeast(0.0) * base / cosine.coerceAtMost(1.0))
            .takeIf { it.isFinite() }
    }

    fun seconds(
        base: Double, distanceAu: Double, radiusAu: Double, elapsed: Double,
        expected: Double, closingCosine: Double, pending: Boolean,
    ): Double {
        if (!pending || !base.isFinite() || base <= 0 || !distanceAu.isFinite() ||
            !radiusAu.isFinite() || radiusAu <= 0 || distanceAu <= radiusAu * 2 ||
            !elapsed.isFinite() || elapsed !in 0.0..45.0 || !expected.isFinite() ||
            !closingCosine.isFinite() || closingCosine <= 0.5
        ) return base
        val boundary = radiusAu / kotlin.math.sin(Math.toRadians(1.2))
        val ratio = distanceAu / boundary
        val span = ln(ratio).coerceAtLeast(MIN_SPAN)
        // 图集仍在途时，进入用图范围后逐步保留末段余量。超时前平滑回到原走廊。
        val near = ((1.0 - ratio) / 0.2).coerceIn(0.0, 1.0)
        val remaining = maxOf(expected - elapsed, near * MIN_SPAN * MAX_SECONDS)
            .coerceIn(0.0, 45.0 - elapsed)
        val cap = (remaining / span).coerceAtMost(MAX_SECONDS)
        val ramp = (elapsed / 2.0).coerceIn(0.0, 1.0)
        return base + (cap - base).coerceAtLeast(0.0) * ramp
    }
}
