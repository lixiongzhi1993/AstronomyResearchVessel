package com.spacetraveler.math

import kotlin.math.sqrt

/** 归一化半径 1 不动，外缘压密。逆映射见 galaxyDisk.glsl。 */
object RadialProjection {
    fun projectedScale(x: Float, y: Float, radius: Float, strength: Float): Float {
        if (strength <= 0f) return 1f
        val r2 = (x * x + y * y) / (radius * radius)
        return sqrt((1f + strength) / (1f + strength * r2))
    }
}
