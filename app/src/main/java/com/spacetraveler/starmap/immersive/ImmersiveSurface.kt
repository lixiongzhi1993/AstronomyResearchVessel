package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.SeededNoise
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.PlanetTextureSampler
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 小型等距柱状贴图。在单位球方向上采样，首尾经线一致。明暗一起烘焙，免受船舱灯影响。 */
internal object ImmersiveSurface {
    const val WIDTH = 384
    const val HEIGHT = WIDTH / 2

    fun pixels(body: ImmersiveBody, global: IntArray? = null): IntArray {
        require(global == null || global.size == WIDTH * HEIGHT)
        val seed = body.seed
        val base = body.color
        val scale = body.scale?.takeIf { it.surface != null && global == null }
        val kind = when (body.surface) {
            ImmersiveSurfaceKind.GAS_GIANT -> PlanetSurfaceKind.GAS_GIANT
            ImmersiveSurfaceKind.ICE_GIANT -> PlanetSurfaceKind.ICE_GIANT
            else -> PlanetSurfaceKind.ROCKY
        }
        val sampler = scale?.let { PlanetTextureSampler(it, kind, hd = false) }
        val phase = SeededNoise.hashToUnit(seed, 2, 7, 1) * 2 * PI
        val pixels = IntArray(WIDTH * HEIGHT)
        for (row in 0 until HEIGHT) {
            val latitude = PI * (0.5 - row.toDouble() / (HEIGHT - 1))
            val y = sin(latitude)
            val r = cos(latitude)
            for (column in 0 until WIDTH) {
                val a = 2.0 * PI * (column % (WIDTH - 1)) / (WIDTH - 1)
                val x = r * cos(a)
                val z = r * sin(a)
                val light = (-0.55 * x + 0.65 * y + 0.52 * z).coerceIn(0.0, 1.0)
                val shade = if (body.star) 1.0 else 0.29 + 0.84 * sqrt(light)
                if (global != null) {
                    val pixel = global[row * WIDTH + globalColumns[column]]
                    val scale = shade / 255.0
                    pixels[row * WIDTH + column] = rgb(
                        ((pixel ushr 16) and 255) * scale, ((pixel ushr 8) and 255) * scale, (pixel and 255) * scale,
                    )
                    continue
                }
                // 专属全球图优先。其余飞行天体复用同一球面采样器。
                if (sampler != null) {
                    pixels[row * WIDTH + column] = (0xFF shl 24) or sampler.rgb(x, y, z, shade)
                    continue
                }
                val field = SeededNoise.fbm(seed, x, y, z, 3.6, 5)
                val detail = SeededNoise.fbm(seed + 17, x, y, z, 23.0, 2)
                val color = when (body.surface) {
                    ImmersiveSurfaceKind.STAR -> {
                        val heat = (0.55 + field * 0.60 + detail * 0.48).toFloat()
                        EMBER.lerp(base, heat * 1.5f).lerp(WHITE, (heat - 0.52f) * 1.85f)
                    }
                    ImmersiveSurfaceKind.COMPACT_STAR -> base.lerp(WHITE, 0.42f)
                    ImmersiveSurfaceKind.BLACK_HOLE -> base
                    ImmersiveSurfaceKind.GAS_GIANT, ImmersiveSurfaceKind.ICE_GIANT -> {
                        val t = y + 0.063 * field + 0.009 * detail
                        val stripe = 0.5 + 0.32 * sin(t * 30 + phase) + 0.13 * sin(t * 83) + 0.13 * detail
                        val shadow = if (body.surface == ImmersiveSurfaceKind.ICE_GIANT) DEEP else CLAY
                        base.lerp(shadow, 0.72f).lerp(base, stripe.toFloat())
                            .lerp(WHITE, ((stripe - 0.52) * 1.1).toFloat())
                    }
                    ImmersiveSurfaceKind.OCEAN -> {
                        val land = (field + 0.065 * detail - 0.06).toFloat()
                        val water = DEEP.lerp(base, 0.72f + land)
                        val ground = SAND.lerp(FOREST, land * 5f).lerp(WHITE, land * 1.2f - 0.35f)
                        val cloud = SeededNoise.fbm(seed + 37, x, y * 1.7, z, 6.0, 4)
                        water.lerp(ground, land * 45f).lerp(WHITE, (cloud * 2.8 - 0.56).toFloat())
                    }
                    ImmersiveSurfaceKind.CLOUD -> {
                        // 浓云覆盖的岩质天体只见云顶，保留絮状明暗，不画巨行星的纬向条带。
                        val cloud = (0.52 + field * 0.88 + detail * 0.21).toFloat()
                        SAND.lerp(base, cloud).lerp(WHITE, (cloud - 0.5f) * 1.15f)
                    }
                    ImmersiveSurfaceKind.ARID -> {
                        val rock = (0.54 + field * 1.08 + detail * 0.32).toFloat()
                        CLAY.lerp(base, rock).lerp(WHITE, (rock - 0.78f) * 1.25f)
                    }
                    ImmersiveSurfaceKind.ROCK -> {
                        val rock = (0.55 + field * 1.1 + detail * 0.45).toFloat()
                        STONE.lerp(base, rock).lerp(WHITE, (rock - 0.82f) * 0.9f)
                    }
                }
                pixels[row * WIDTH + column] = rgb(color.red * shade, color.green * shade, color.blue * shade)
            }
        }
        return pixels
    }

    // 球网格从 +X 转向 +Z，全球图中心为 +Z、东经向 +X。与航点的经纬度约定一致。
    private val globalColumns = IntArray(WIDTH) { column ->
        val u = 0.75 - column.toDouble() / (WIDTH - 1)
        ((u + 1.0) * WIDTH).toInt() % WIDTH
    }

    internal fun rgb(red: Double, green: Double, blue: Double): Int =
        (0xFF shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)

    private fun channel(x: Double) = (x * 255).roundToInt().coerceIn(0, 255)
    private val WHITE = ImmersiveFogColor(1f, 0.99f, 0.97f)
    private val CLAY = ImmersiveFogColor(0.32f, 0.16f, 0.11f)
    private val STONE = ImmersiveFogColor(0.19f, 0.19f, 0.20f)
    private val DEEP = ImmersiveFogColor(0.025f, 0.12f, 0.35f)
    private val SAND = ImmersiveFogColor(0.92f, 0.79f, 0.52f)
    private val FOREST = ImmersiveFogColor(0.18f, 0.41f, 0.29f)
    private val EMBER = ImmersiveFogColor(0.89f, 0.29f, 0.065f)
}
