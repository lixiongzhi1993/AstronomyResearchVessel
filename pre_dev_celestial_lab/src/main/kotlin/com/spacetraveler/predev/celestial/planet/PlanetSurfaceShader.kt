package com.spacetraveler.predev.celestial.planet

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * 与几何无关的**程序化表面配色**。
 *
 * 输入是"天体本地坐标系里的单位法向"，输出是反照率颜色与"是否水面"。
 * 光照、阴影、大气边缘光、镜面高光由调用方（[PlanetRenderer] / 太阳系场景渲染器）负责 ——
 * 这样同一个配方既能用于单颗行星特写，也能用于太阳系全景里的小圆盘。
 *
 * ## 为什么单独抽出来
 *
 * 太阳系场景需要一次性绘制 8–9 颗行星，而单行星渲染器只画一颗。把"表面长什么样"
 * 与"怎么投影、怎么叠大气"分开后，两个渲染器读同一份 [PlanetAppearance]，
 * 预研结论不会因为换渲染路径而漂移。
 */
object PlanetSurfaceShader {

    /** 表面着色结果：颜色 + 是否水面（决定要不要镜面高光）。 */
    data class SurfaceSample(
        /** 反照率颜色（线性光，通常 0–1）。 */
        val color: LinearColor,
        /** 是否水面；只有岩石行星的海洋会返回 true。 */
        val isWater: Boolean,
    )

    /**
     * 按天体类型分派表面配色。
     *
     * @param appearance 外观配方（只读）。
     * @param noise 与 `appearance.seed` 绑定的确定性噪声。
     * @param normal 天体本地坐标系里的单位法向；极点方向由调用方的本体基决定。
     */
    fun sample(appearance: PlanetAppearance, noise: ValueNoise3, normal: Vec3): SurfaceSample =
        when (appearance.kind) {
            SurfaceKind.ROCKY -> rockySurface(appearance, noise, normal)
            SurfaceKind.GAS -> gasSurface(appearance, noise, normal)
            SurfaceKind.ICE -> iceSurface(appearance, noise, normal)
        }

    /** 岩石行星：大陆 / 海洋 / 极冠 / 云。 */
    private fun rockySurface(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normal: Vec3,
    ): SurfaceSample {
        val palette = appearance.palette
        // 域扭曲后的"大陆场"：扭曲让海岸线不呈球面噪声那种圆斑。
        val warped = noise.warp(normal * appearance.continentScale, appearance.continentWarp, 1.0)
        val continents = noise.fbm(warped.x, warped.y, warped.z, octaves = 6)
        val detail = noise.fbm(normal.x * 7.3, normal.y * 7.3, normal.z * 7.3, octaves = 5)
        val mountains = noise.ridged(normal.x * 5.1, normal.y * 5.1, normal.z * 5.1, octaves = 4)

        var height = continents * 0.78 + detail * 0.16
        height -= (1.0 - detail) * 0.04
        // 极冠：|y| 大时并入白色。
        val polar = smoothstep(0.70, 0.93, abs(normal.y))

        val isWater = height < appearance.seaLevel
        val color =
            if (isWater) {
                val depth = ((appearance.seaLevel - height) / max(1e-6, appearance.seaLevel)).coerceIn(0.0, 1.0)
                palette[0].mix(palette[1], 1.0 - depth)
            } else {
                val elevation =
                    ((height - appearance.seaLevel) / max(1e-6, 1.0 - appearance.seaLevel)).coerceIn(0.0, 1.0)
                val ridge = mountains * appearance.ridgeStrength
                // 低地 → 高地 → 峰顶三段；山脊让高地更"硬"。
                val land =
                    if (elevation < 0.55) {
                        palette[2].mix(palette[3], elevation / 0.55)
                    } else {
                        palette[3].mix(palette[4], ((elevation - 0.55) / 0.45).coerceIn(0.0, 1.0))
                    }
                land.mix(palette[4], (ridge * 0.55).coerceIn(0.0, 1.0))
            }

        // 极冠覆盖（把海也压成冰盖）。
        val icy = color.mix(palette[4], polar * 0.92)

        // 云层：独立频率的噪声，阈值越高越少。
        val clouds =
            if (appearance.cloudCoverage > 0.0) {
                val cloudWarp = noise.warp(normal * appearance.cloudScale, 0.6, 1.0)
                val density = noise.fbm(cloudWarp.x, cloudWarp.y, cloudWarp.z, octaves = 6)
                smoothstep(appearance.cloudCoverage, appearance.cloudCoverage + 0.28, density)
            } else {
                0.0
            }
        return SurfaceSample(
            color = icy.mix(appearance.cloudColor, clouds * 0.72),
            isWater = isWater && polar < 0.5,
        )
    }

    /** 气态巨行星：纬向带纹 + 湍流 + 涡旋，无固体表面。 */
    private fun gasSurface(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normal: Vec3,
    ): SurfaceSample {
        val palette = appearance.palette
        // 湍流：让带纹"流动"而不是水平直线。
        val turbulence = noise.fbm(normal.x * 3.1, normal.y * 2.4, normal.z * 3.1, octaves = 5) - 0.5
        val latitude = normal.y + turbulence * appearance.bandTurbulence * 0.16

        val band = (sin(latitude * appearance.bandFrequency * PI) * 0.5 + 0.5).coerceIn(0.0, 1.0)
        var color =
            when {
                band < 0.35 -> palette[0].mix(palette[1], band / 0.35)
                band < 0.75 -> palette[1].mix(palette[2], (band - 0.35) / 0.40)
                else -> palette[2].mix(palette[1], (band - 0.75) / 0.25)
            }

        // 涡旋：噪声极值处一个偏暖的斑，模拟大红斑那类结构。
        if (appearance.stormStrength > 0.0) {
            val stormNoise = noise.fbm(normal.x * 4.6 + 13.1, normal.y * 9.2, normal.z * 4.6, octaves = 4)
            val storm = smoothstep(0.62, 0.80, stormNoise) * appearance.stormStrength
            color = color.mix(palette[3], storm)
        }

        // 临边昏暗必须由渲染器按**真实视线**乘（全景与特写的相机不同），
        // 这里只返回反照率，否则全景里会把某个固定方向当成视线。
        return SurfaceSample(color = color, isWater = false)
    }

    /** 冰质天体：冰壳 / 裂隙 / 极冠。 */
    private fun iceSurface(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normal: Vec3,
    ): SurfaceSample {
        val palette = appearance.palette
        val warped = noise.warp(normal * appearance.continentScale, appearance.continentWarp, 1.0)
        val shell = noise.fbm(warped.x, warped.y, warped.z, octaves = 6)
        // 裂隙：脊状噪声的等值面 → 细长的线。
        val cracks = 1.0 - abs(noise.ridged(normal.x * 9.4, normal.y * 9.4, normal.z * 9.4, octaves = 5) * 2.0 - 1.0)
        val height = shell * 0.82 + cracks * 0.18 * appearance.ridgeStrength

        val color =
            when {
                height < appearance.seaLevel -> palette[0].mix(palette[1], height / appearance.seaLevel)
                height < 0.68 ->
                    palette[1].mix(palette[2], (height - appearance.seaLevel) / (0.68 - appearance.seaLevel))
                height < 0.88 -> palette[2].mix(palette[3], (height - 0.68) / 0.20)
                else -> palette[3].mix(palette[4], (height - 0.88) / 0.12)
            }

        // 裂隙处露出更深的冰蓝色。
        val withCracks = color.mix(palette[0], smoothstep(0.55, 0.85, cracks) * 0.55)
        val polar = smoothstep(0.78, 0.96, abs(normal.y))
        return SurfaceSample(color = withCracks.mix(palette[4], polar * 0.7), isWater = false)
    }

    /** 三阶 smoothstep；`edge0 >= edge1` 时返回阶跃，避免除零。 */
    private fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
        if (edge1 <= edge0) return if (value < edge0) 0.0 else 1.0
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}
