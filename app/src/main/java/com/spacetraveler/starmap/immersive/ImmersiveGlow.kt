package com.spacetraveler.starmap.immersive

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 亮核、窄星芒和柔光共用一张小贴图。 */
internal object ImmersiveGlow {
    const val SIDE_PX = 64

    /** 发光面片半宽独立于天体/拾取半径。保留细小亮核和很淡的外晕。 */
    fun halfWidthM(id: String): Float {
        val energy = ((id.hashCode() * 0x45d9f3b) ushr 24) / 255f
        return 0.008f + 0.008f * energy * energy
    }

    fun argb(): IntArray {
        val mid = (SIDE_PX - 1) * 0.5
        return IntArray(SIDE_PX * SIDE_PX) { index ->
            val x = (index % SIDE_PX - mid) / mid
            val y = (index / SIDE_PX - mid) / mid
            val r2 = x * x + y * y
            if (r2 >= 1.0) return@IntArray 0
            val core = 2.05 * exp(-186.0 * r2)
            val rays = 0.38 * exp(-4.8 * (abs(x) + abs(y))) * exp(-520.0 * minOf(x * x, y * y))
            val light = core + rays + 0.18 * exp(-36.0 * r2) + 0.105 * exp(-3.2 * r2)
            val alpha = (255.0 * (light * (1.0 - r2)).coerceAtMost(1.0)).roundToInt()
            (alpha shl 24) or 0x00FF_FFFF
        }
    }

    /** 旋臂是盘内连续的密度起伏，亮核、薄盘与弥散外晕共用原有贴图。 */
    fun galaxyArgb(side: Int): IntArray {
        val mid = (side - 1) * 0.5
        val rng = kotlin.random.Random(0x51A7)
        return IntArray(side * side) { index ->
            val x = (index % side - mid) / mid
            val y = (index / side - mid) / mid
            val r2 = x * x + y * y
            if (r2 >= 1.0) return@IntArray 0
            val disk = sqrt(x * x + y * y * 2.5)
            val angle = atan2(y * 1.58, x)
            val phase = 2.0 * angle - 9.0 * disk + 0.35 * cos(3.0 * angle + disk)
            val ridge = 0.5 + 0.5 * cos(phase)
            val core = 1.1 * exp(-62.0 * disk * disk)
            val arms = (0.24 + 0.64 * ridge * ridge) * exp(-2.65 * disk)
            val light = core + arms * (0.68 + 0.64 * rng.nextFloat()) + 0.12 * exp(-4.5 * r2)
            val alpha = (255.0 * (light * (1.0 - r2)).coerceAtMost(1.0)).roundToInt()
            (alpha shl 24) or 0x00FF_FFFF
        }
    }
}
