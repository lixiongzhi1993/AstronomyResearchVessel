package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.planet.SurfaceStyle
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 由代理、两种图集、CPU 近景和星图共用的体固坐标取色器。每个绘制器构建一次。
 * 低频场仅调制反照率，不能移动地表、改写真实影像或把视觉热窗变成发光光源。
 */
class RockyAlbedo(
    body: BodyScale,
    val appearance: PlanetAppearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body),
    /** 星图与实时代理按足迹限频，离线 4K 球冠使用完整细节。 */
    private val octaves: Int = 4,
) {
    private val style = body.surface?.style?.takeUnless { it.regime == SurfaceRegime.GIANT }
    private val noise = ValueNoise3(appearance.seed)
    private val ocean = style == SurfaceStyle.O1 || style == SurfaceStyle.O2
    private val proceduralOcean = ocean && body.surface?.origin == SurfaceOrigin.INFERRED

    /**
     * 轨道取色保留大陆和洋盆。原 30 km 足迹还会采到两组脊线，按海平面截断后会连成方框。
     * 改在球面上沿三个独立的低频场偏移采样点，再用旋转分形刻出小岛和海湾。
     * 近地水深、碰撞、真实 DEM 仍取原方向的高度。
     */
    internal fun sampleOrbitalInto(
        field: TerrainHeightField, x: Double, y: Double, z: Double, out: MutableLinearRgb,
    ) {
        val range = field.amplitudeM.coerceAtLeast(1.0)
        if (!proceduralOcean) {
            sampleInto(x, y, z, field.continentHeightM(x, y, z) / range, out)
            return
        }
        val u = 5.6 * x + 4.2 * z
        val v = 4.2 * x - 5.6 * z
        val w = 7.0 * y
        val a = x + drift(u, v, w)
        val b = y + drift(v + 13.1, w, u)
        val c = z + drift(w, u - 8.7, v)
        val norm = 1.0 / sqrt(a * a + b * b + c * c)
        // 360 km 山脉带在 600 km 足迹下完全淡出，保留 2800 km 大陆和部分大区起伏。
        val height = field.heightForTexelM(a * norm, b * norm, c * norm, 600_000.0)
        sampleInto(a * norm, b * norm, c * norm, height / range, out, true)
    }

    private fun drift(u: Double, v: Double, w: Double): Double =
        0.10 * (noise.value(u, v, w) - 0.5) +
            0.045 * (noise.value(1.6 * v + 1.2 * w, 1.6 * w - 1.2 * v, 2.0 * u + 7.3) - 0.5)

    /** 近地海岸严格按输入高度采样。 */
    fun sampleInto(x: Double, y: Double, z: Double, heightRatio: Double, out: MutableLinearRgb) =
        sampleInto(x, y, z, heightRatio, out, false)

    private fun sampleInto(x: Double, y: Double, z: Double, heightRatio: Double, out: MutableLinearRgb, orbitalOcean: Boolean) {
        if (style == null) {
            SurfaceColorizer.biomeColorInto(heightRatio, appearance, out)
            return
        }
        // 两个倾斜的采样基交叉叠加，打散低频格点在赤道和两极投出的方斑。
        val u = 0.8 * x + 0.6 * z
        val v = 0.6 * x - 0.8 * z
        val warp = noise.value(3.7 * v, 2.96 * y + 2.22 * u, 2.22 * y - 2.96 * u) - 0.5
        val small = noise.value(17.0 * u, 13.6 * v + 10.2 * y, 10.2 * v - 13.6 * y) - 0.5
        val d = 0.58 * warp + 0.16 * small
        val fine = noise.value(8.3 * u + d, 7.1 * y - d, 9.0 * v + warp) + 0.19 * small
        val zone = noise.value(2.6 * x + d, 2.6 * y - d, 2.6 * z + d) + 0.12 * warp + 0.06 * small
        // 球面多尺度侵蚀。每层旋转采样基，频率在远景按贴图像素截断，不引入经线接缝。
        var a = 5.7 * u + warp
        var b = 5.7 * v + zone
        var c = 5.7 * y - d
        var weight = 0.62
        var relief = 0.0
        var ridges = 0.0
        repeat(octaves) {
            val n = noise.value(a, b, c) - 0.5
            relief += n * weight
            ridges += (0.15 - abs(n)) * weight
            val next = 1.6 * b + 1.2 * c + 11.6 + 0.61 * n
            b = 1.6 * c - 1.2 * b + 5.2 - 0.57 * n
            c = 2.0 * a + 3.8 + 0.41 * n
            a = next
            weight *= 0.74
        }
        if (ocean) {
            val coast = if (orbitalOcean) {
                val bays = if (style == SurfaceStyle.O2) 0.82 else 0.60
                heightRatio + bays * relief + 0.19 * warp + 0.10 * small
            } else heightRatio
            SurfaceColorizer.biomeColorInto(coast, appearance, out)
            // 限频图集的一个纹素可能跨过水线。仅给这条窄带混合浅海和低地，避免二值台阶。
            if (orbitalOcean && octaves <= 4) {
                val margin = coast - (appearance.seaLevel * 2.0 - 1.0)
                if (abs(margin) < 0.052) {
                    val opposite = appearance.palette[if (margin < 0.0) 2 else 1]
                    val t = ramp(-0.052, 0.052, -abs(margin))
                    out.set(
                        (out.red + (opposite.r - out.red) * t).toFloat(),
                        (out.green + (opposite.g - out.green) * t).toFloat(),
                        (out.blue + (opposite.b - out.blue) * t).toFloat(),
                    )
                }
            }
            out.scale((1.0 + 0.76 * relief + 0.48 * ridges).coerceIn(0.55, 1.35).toFloat())
            return
        }
        val detail = fine + 0.41 * relief
        val field = zone + 0.38 * relief
        val axis = x + 0.34 * (field - 0.5) + 0.12 * warp
        val line = abs(field - 0.5)
        val rock = 0.34 + field * 0.30 + (detail - 0.5) * 0.20
        val value = when (style) {
            SurfaceStyle.R1 -> rock + 0.13 + 0.18 * rim(detail, 0.32) - 0.20 * ramp(0.68, 0.86, detail)
            SurfaceStyle.R2 -> rock - 0.30 * ramp(0.40, 0.51, field)
            SurfaceStyle.R3 -> rock + 0.09 * sin(32.0 * y + 7.0 * field + 2.0 * z)
            SurfaceStyle.R4 -> rock - 0.36 * rim(axis + 0.4 * z + 0.13 * warp, 0.0) - 0.16 * rim(axis + 0.5 * z, 0.18)
            SurfaceStyle.R5 -> rock - 0.13 + 0.18 * ramp(0.47, 0.51, field)
            SurfaceStyle.I1 -> 0.79 - 0.48 * rim(field, 0.5) - 0.21 * rim(detail, 0.5)
            SurfaceStyle.I2 -> rock - 0.21 + 0.60 * ramp(0.48, 0.76, abs(y) + 0.22 * (field - 0.5))
            SurfaceStyle.I3 -> 0.84 - 0.62 * ramp(0.58, 0.73, field + 0.23 * (detail - 0.5))
            SurfaceStyle.I4 -> rock - 0.26 + 0.54 * ramp(-0.15, 0.15, axis)
            SurfaceStyle.I5 -> 0.86 - 0.75 * ramp(0.51, 0.83, axis)
            SurfaceStyle.I6 -> 0.45 + 0.40 * ramp(0.35, 0.51, field) - 0.18 * rim(detail, 0.5)
            SurfaceStyle.O3 -> rock + 0.18 - 0.62 * ramp(0.61, 0.73, abs(y) + 0.74 * (field - 0.5) + 0.13 * warp)
            SurfaceStyle.C1 -> 0.62 + 0.17 * sin(13.0 * y + 5.0 * field) + 0.12 * detail
            SurfaceStyle.L1 -> rock - 0.21 + 0.62 * ramp(0.72, 0.85, field)
            SurfaceStyle.L2 -> rock - 0.25 + 0.60 * ramp(-0.14, 0.24, axis)
            SurfaceStyle.L3 -> 0.93 - 0.64 * ramp(0.54, 0.65, field + 0.14 * detail)
            SurfaceStyle.M1 -> rock - 0.09 + 0.27 * ramp(0.59, 0.77, detail + 0.25 * warp)
            SurfaceStyle.M2 -> rock + 0.30 * ramp(0.02, 0.15, line) - 0.17 * rim(detail, 0.54)
            SurfaceStyle.V1 -> 0.31 + 0.58 * field - 0.30 * rim(detail, 0.72)
            SurfaceStyle.S1 -> rock - 0.26 + 0.67 * ramp(0.79, 0.96, detail + 0.18 * field + 0.36 * warp)
            else -> error("非岩质分型 $style")
        }
        val strata = when (style.regime) {
            SurfaceRegime.ROCK -> 0.028 * sin(41.0 * field + 8.0 * ridges) + 0.16 * ridges
            SurfaceRegime.ICE -> 0.09 * ridges
            SurfaceRegime.MOLTEN -> 0.12 * rim(field + 0.3 * ridges, 0.57)
            else -> 0.0
        }
        // 平滑收敛亮部与暗部，避免熔岩和冰原直接截成大片纯色。
        val raw = value + 0.17 * heightRatio + 0.26 * relief + strata
        val soft = when {
            raw > 0.78 -> 1.0 - 0.0484 / (raw - 0.56)
            raw < 0.22 -> 0.0484 / (0.44 - raw)
            else -> raw
        }
        val t = soft * 4
        val i = t.toInt().coerceAtMost(3)
        val low = appearance.palette[i]
        val high = appearance.palette[i + 1]
        val f = t - i
        PlanetAppearanceSource.writeLinearColor(
            out,
            low.r + (high.r - low.r) * f,
            low.g + (high.g - low.g) * f,
            low.b + (high.b - low.b) * f,
        )
    }

    /** 窄线在连续场的等值面上形成，跨越换日线和极区也不接缝。 */
    private fun rim(value: Double, center: Double) = 1.0 - ramp(0.01, 0.065, abs(value - center))

    /** 两阈值之间平滑过渡，限制低分辨率采样时的闪烁。 */
    private fun ramp(low: Double, high: Double, value: Double): Double {
        val t = ((value - low) / (high - low)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}
