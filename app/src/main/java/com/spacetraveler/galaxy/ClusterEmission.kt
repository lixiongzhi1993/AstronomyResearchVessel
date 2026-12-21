package com.spacetraveler.galaxy

import com.spacetraveler.math.SeededNoise
import com.spacetraveler.math.fnv1a64
import kotlin.math.exp
import kotlin.math.sqrt

/** 低亮度的团内弥散光。沿视线预积分，留出透明的暗区给独立的成员星系。 */
internal object ClusterEmission {
    fun bake(id: String, size: Int = 256): GalaxyModelAtlas.AtlasPixels {
        val seed = fnv1a64("$id/gas")
        val pixels = IntArray(size * size) { 0xff000000.toInt() }
        for (j in 1 until size - 1) for (i in 1 until size - 1) {
            val x = (2.0 * i + 1) / size - 1.0
            val y = (2.0 * j + 1) / size - 1.0
            val r = sqrt(x*x + y*y)
            if (r >= 1.0) continue
            val veil = SeededNoise.fbm(seed, x, y, 0.0, 2.3, 4)
            val bend = SeededNoise.fbm(seed + 1, x, y, 0.0, 3.4, 4)
            val edge = ((1.0 - r) * 3.5).coerceAtMost(1.0)
            val window = edge * edge * (3.0 - 2.0 * edge) * exp(-r*r*2.4)
            var warm = 0.0
            var cool = 0.0
            var transmission = 1.0
            for (k in 0..3) {
                val z = (k - 1.5) * 0.125
                val u = x + 0.19 * bend + z * 0.24
                val v = y + 0.21 * veil - z * 0.16
                val body = SeededNoise.fbm(seed + 2, u, v, z, 3.7, 5)
                val wisps = SeededNoise.fbm(seed + 3, u + 0.06 * body, v, z, 13.0, 3)
                val density = (0.43 + 0.48 * veil + 0.74 * body + 0.30 * wisps).coerceIn(0.0, 1.0)
                val light = transmission * density * density * (0.45 + 0.30 * wisps)
                warm += light * (0.42 + bend + 0.32 * wisps).coerceIn(0.0, 1.0)
                cool += light * (0.68 - 0.55 * bend)
                transmission *= exp(-density * (0.16 + 0.37 * (1.0 - wisps)))
            }
            fun tone(value: Double) = (255 * value * window / (1.4 + value * window)).toInt().coerceIn(0, 255)
            val red = tone(0.26 * cool + 0.96 * warm)
            val green = tone(0.74 * cool + 0.37 * warm)
            val blue = tone(1.46 * cool + 0.56 * warm)
            pixels[j*size + i] = 0xff000000.toInt() or (red shl 16) or (green shl 8) or blue
        }
        return GalaxyModelAtlas.compose(GalaxyPlate(size, size, pixels))
    }
}
