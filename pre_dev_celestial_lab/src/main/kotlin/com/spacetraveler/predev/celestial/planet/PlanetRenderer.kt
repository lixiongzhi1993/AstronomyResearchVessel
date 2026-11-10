package com.spacetraveler.predev.celestial.planet

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import com.spacetraveler.predev.celestial.render.ImageBuffer
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 离屏行星渲染：光线—球体求交 + 程序化表面 + 大气边缘光。
 *
 * ## 相机与单位
 *
 * - 天体半径归一化为 `1`，球心在原点；相机在 `+Z` 轴、距离 [CAMERA_DISTANCE]。
 * - 视场角 [FIELD_OF_VIEW_DEGREES]：刻意偏窄，让天体占满画面且透视不过分夸张。
 * - 每个像素做 `samplesPerAxis²` 次**固定网格**抖动采样（不是随机），
 *   所以同参数下像素完全确定。
 *
 * ## 这个渲染器**不是**父项目运行时的实现
 *
 * 它只为"选美术方向"服务：路径可以慢、可以贵。集成时用 SDK 材质重写同一套
 * 参数与公式，并按一体机预算降级（顺序见 `docs/decisions/ADR-0001`）。
 */
object PlanetRenderer {

    /** 相机到球心的距离（单位：天体半径）。3.0 时球面几乎占满 34° 视场。 */
    private const val CAMERA_DISTANCE = 3.0

    /** 垂直视场角（度）。 */
    private const val FIELD_OF_VIEW_DEGREES = 34.0

    /** 大气辉光的最大半径（天体半径的倍数）：略大于 1，用来画球外的光圈。 */
    private const val HALO_RADIUS = 1.16

    /** 水的镜面高光指数（Blinn-Phong）；越大高光越窄。 */
    private const val WATER_SPECULAR_POWER = 110.0

    /** 背光面的冷色环境光（模拟星光反照），避免纯黑。 */
    private val NIGHT_AMBIENT = LinearColor(0.03, 0.045, 0.075)

    /**
     * 渲染一颗天体。
     *
     * @param appearance 外观配方。
     * @param size 输出边长（正方形），单位像素。
     * @param samplesPerAxis 每轴采样数；`1` = 无抗锯齿，`2` = 4 采样，`4` = 16 采样。
     */
    fun render(appearance: PlanetAppearance, size: Int, samplesPerAxis: Int = 2): ImageBuffer {
        require(size >= 16) { "size 太小：$size" }
        require(samplesPerAxis >= 1) { "samplesPerAxis 至少 1" }

        val buffer = ImageBuffer(size, size)
        val noise = ValueNoise3(appearance.seed)
        val camera = Vec3(0.0, 0.0, CAMERA_DISTANCE)
        val tanHalfFov = kotlin.math.tan(Math.toRadians(FIELD_OF_VIEW_DEGREES) / 2.0)

        for (y in 0 until size) {
            for (x in 0 until size) {
                for (sampleY in 0 until samplesPerAxis) {
                    for (sampleX in 0 until samplesPerAxis) {
                        // 固定网格抖动：偏移是常数，不引入随机性。
                        val ndcX = ((x + (sampleX + 0.5) / samplesPerAxis) / size) * 2.0 - 1.0
                        val ndcY = 1.0 - ((y + (sampleY + 0.5) / samplesPerAxis) / size) * 2.0
                        val direction = Vec3(ndcX * tanHalfFov, ndcY * tanHalfFov, -1.0).normalized()
                        buffer.addSample(x, y, shadeRay(appearance, noise, camera, direction))
                    }
                }
            }
        }
        return buffer
    }

    /** 单条光线：命中球面则着色，否则画星空底色 + 大气辉光。 */
    private fun shadeRay(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        camera: Vec3,
        direction: Vec3,
    ): LinearColor {
        val halfB = camera.dot(direction)
        val c = camera.dot(camera) - 1.0
        val discriminant = halfB * halfB - c
        if (discriminant <= 0.0) return background(appearance, camera, direction)

        val distance = -halfB - sqrt(discriminant)
        if (distance <= 0.0) return background(appearance, camera, direction)

        val point = camera + direction * distance
        val normal = point.normalized()
        val sample = PlanetSurfaceShader.sample(appearance, noise, normal)
        val sun = appearance.sunDirection
        val ndl = normal.dot(sun)
        // 视线与球面法线的余弦；球心 1、球缘 0。气态行星的临边昏暗按它算。
        val viewDotNormal = max(0.0, -(direction.dot(normal)))
        val limbDarkening =
            if (appearance.kind == SurfaceKind.GAS) 0.70 + 0.30 * sqrt(viewDotNormal) else 1.0

        // 半兰伯特的"包裹"版本：终结线更软，像有大气散射的星体。
        val wrapped = ((ndl + 0.28) / 1.28).coerceIn(0.0, 1.0)
        val diffuse = appearance.light.ambient + appearance.light.intensity * wrapped

        var color = sample.color * (diffuse * limbDarkening)
        // 背光面补一点冷环境光，避免整块死黑。
        color += sample.color.modulate(NIGHT_AMBIENT) * (1.0 - wrapped)

        // 冰 / 浅海的次表面通透：把光"渗"到背光侧。
        if (appearance.subsurface > 0.0) {
            val transmitted = ((1.0 - wrapped) * appearance.subsurface * 0.55).coerceIn(0.0, 1.0)
            color += sample.color.modulate(LinearColor(0.35, 0.65, 0.85)) * transmitted
        }

        // 水的镜面高光：只在阳面出现一条细亮的反光。
        if (sample.isWater && ndl > 0.0) {
            val view = direction * -1.0
            val halfVector = (sun + view).normalized()
            val specular = max(0.0, normal.dot(halfVector)).pow(WATER_SPECULAR_POWER)
            // 0.22 而不是 0.55：正对太阳时高光会盖住整片海洋，把地球洗成白球。
            color += LinearColor(1.0, 0.96, 0.88) * (specular * 0.22 * wrapped)
        }

        // 大气边缘光：视线越贴近球缘，越亮。
        val fresnel = (1.0 - viewDotNormal).coerceIn(0.0, 1.0).pow(appearance.atmosphere.rimPower)
        val rimLighting = (0.18 + 0.82 * ((ndl + 1.0) / 2.0)).coerceIn(0.0, 1.0)
        color += appearance.atmosphere.color * (fresnel * appearance.atmosphere.strength * rimLighting)

        return color
    }

    /** 球外背景：深空底色 + 贴着球缘的大气辉光。 */
    private fun background(appearance: PlanetAppearance, camera: Vec3, direction: Vec3): LinearColor {
        // 视线到球心的最近距离：< HALO_RADIUS 时算"擦过大气"。
        val projection = camera.dot(direction)
        val closest = sqrt(max(0.0, camera.dot(camera) - projection * projection))
        var color = deepSpaceColor(direction)

        if (projection < 0.0 && closest < HALO_RADIUS) {
            val t = ((HALO_RADIUS - closest) / (HALO_RADIUS - 1.0)).coerceIn(0.0, 1.0)
            val glow = t * t * (3.0 - 2.0 * t)
            color += appearance.atmosphere.color * (glow * appearance.atmosphere.strength * 0.55)
        }
        return color
    }

    /** 深空底色：极暗的冷色渐变，给天体一个不那么"贴纸"的背景。 */
    private fun deepSpaceColor(direction: Vec3): LinearColor {
        val up = (direction.y * 0.5 + 0.5).coerceIn(0.0, 1.0)
        return LinearColor(0.006, 0.009, 0.018).mix(LinearColor(0.012, 0.016, 0.030), up)
    }
}
