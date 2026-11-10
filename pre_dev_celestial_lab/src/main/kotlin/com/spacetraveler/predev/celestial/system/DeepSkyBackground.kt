package com.spacetraveler.predev.celestial.system

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.color.blackbodyLinearColor
import com.spacetraveler.predev.celestial.math.SplitMix64
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.math.fnv1a64
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 深空背景：确定性星点 + 银河带 + 极暗的底色。
 *
 * ## 为什么不用贴图
 *
 * 贴图会绑死分辨率、带来许可问题，而且换一个视场就要重新拼。这里全部程序化：
 * 星点方向由 [SplitMix64] 从显式 seed 抽出，银河带用 [ValueNoise3] 的 fBm；
 * 同 seed + 同相机 → 同像素。
 *
 * ## 亮度约定
 *
 * 背景是**加性**的暗层：最亮的星也只有 ~0.6（线性），绝大多数 < 0.05。
 * 太阳日面/日冕的 HDR 亮度由渲染器另加，经过 ACES 后不会把星点冲掉。
 *
 * @param width 内部渲染宽度（像素，已含超采样）
 * @param height 内部渲染高度（像素）
 */
class DeepSkyBackground private constructor(
    val width: Int,
    val height: Int,
    private val pixels: DoubleArray,
) {

    /**
     * 读取某个像素的线性背景色。
     *
     * @param x 像素列（0 = 左）
     * @param y 像素行（0 = 上）
     */
    fun colorAt(x: Int, y: Int): LinearColor {
        if (x !in 0 until width || y !in 0 until height) return LinearColor.BLACK
        val index = (y * width + x) * 3
        return LinearColor(pixels[index], pixels[index + 1], pixels[index + 2])
    }

    /** 在已有颜色上叠加（用于日冕等加性层）。 */
    private fun add(x: Int, y: Int, color: LinearColor, weight: Double = 1.0) {
        if (x !in 0 until width || y !in 0 until height) return
        val index = (y * width + x) * 3
        pixels[index] += color.r * weight
        pixels[index + 1] += color.g * weight
        pixels[index + 2] += color.b * weight
    }

    companion object {

        /** 星点数量；12 000 在 2048 内部解析度下能铺出密度，又不会变成噪声墙。 */
        private const val DEFAULT_STAR_COUNT = 12_000

        /** 星点方向推到"无穷远"用的距离（显示单位）。 */
        private const val STAR_DISTANCE = 1.0e7

        /** 银河带宽度（以银纬正弦为单位）。0.13 约为 ±7.5°。 */
        private const val GALACTIC_BAND_WIDTH = 0.13

        /** 银河带整体亮度（线性）。0.030 ≈ 暗室里能看清的银河，不会抢行星。 */
        private const val GALACTIC_BAND_BRIGHTNESS = 0.030

        /**
         * 生成背景。
         *
         * @param camera 相机（决定星点投影与银河带方向）
         * @param width 内部渲染宽度
         * @param height 内部渲染高度
         * @param seed 显式种子
         * @param starCount 星点数量
         */
        fun create(
            camera: SceneCamera,
            width: Int,
            height: Int,
            seed: Long,
            starCount: Int = DEFAULT_STAR_COUNT,
        ): DeepSkyBackground {
            require(width > 0 && height > 0) { "背景尺寸必须为正：${width}×$height" }
            val pixels = DoubleArray(width * height * 3)
            val background = DeepSkyBackground(width, height, pixels)
            background.paintBaseGradient(camera)
            background.paintGalacticBand(camera, seed)
            background.paintStars(camera, seed, starCount)
            return background
        }
    }

    /** 极暗的深空底色：上方略蓝、下方略暖，避免纯黑死区。 */
    private fun paintBaseGradient(camera: SceneCamera) {
        for (y in 0 until height) {
            for (x in 0 until width) {
                val direction = rayDirection(camera, x, y, width, height)
                val up = (direction.y * 0.5 + 0.5).coerceIn(0.0, 1.0)
                val color =
                    LinearColor(0.0030, 0.0038, 0.0062)
                        .mix(LinearColor(0.0045, 0.0052, 0.0080), up)
                val index = (y * width + x) * 3
                pixels[index] = color.r
                pixels[index + 1] = color.g
                pixels[index + 2] = color.b
            }
        }
    }

    /** 银河带：以真实银道面法线为中心的高斯带 + 噪声成团 + 暗尘带。 */
    private fun paintGalacticBand(camera: SceneCamera, seed: Long) {
        // J2000 银河北极与银心（公开天文常数），换算到渲染坐标。
        val galacticPole = SolarSystemSceneFactory.equatorialToRender(192.85948, 27.12825)
        val galacticCenter = SolarSystemSceneFactory.equatorialToRender(266.40510, -28.936175)
        val noise = ValueNoise3(seed xor fnv1a64("milky-way"))
        // 单位化的"银河光颜色"：亮度由下面的 brightness 标量控制。
        // 不能像早期版本那样把 0.03 写进颜色再乘 0.03 的亮度，否则乘积只剩 1e-3。
        val warm = LinearColor(1.00, 0.92, 0.82)
        val cool = LinearColor(0.66, 0.78, 1.00)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val direction = rayDirection(camera, x, y, width, height)
                val sinLatitude = direction.dot(galacticPole)
                val band = exp(-((sinLatitude / GALACTIC_BAND_WIDTH) * (sinLatitude / GALACTIC_BAND_WIDTH)))
                if (band < 0.002) continue
                val clump =
                    noise.fbm(
                        direction.x * 2.4 + 3.1,
                        direction.y * 2.4 + 7.7,
                        direction.z * 2.4 + 1.9,
                        octaves = 5,
                    )
                val dust =
                    noise.fbm(
                        direction.x * 5.1 - 2.2,
                        direction.y * 5.1 + 4.4,
                        direction.z * 5.1 - 8.8,
                        octaves = 4,
                    )
                val centerWeight = (direction.dot(galacticCenter) * 0.5 + 0.5).coerceIn(0.0, 1.0)
                val tint = warm.mix(cool, centerWeight)
                val dustMask = exp(-((sinLatitude / (GALACTIC_BAND_WIDTH * 0.38)) * (sinLatitude / (GALACTIC_BAND_WIDTH * 0.38))))
                val brightness =
                    band * (0.25 + 1.05 * clump) * GALACTIC_BAND_BRIGHTNESS * (1.0 - 0.55 * dust * dustMask)
                // 外层宽晕：3 倍带宽，补出"银河照亮夜空"的底光。
                val wideBand = exp(-((sinLatitude / (GALACTIC_BAND_WIDTH * 3.0)) * (sinLatitude / (GALACTIC_BAND_WIDTH * 3.0))))
                val wide = wideBand * (0.006 + 0.008 * clump)
                add(x, y, tint, brightness.coerceAtLeast(0.0) + wide)
            }
        }
    }

    /** 星点：均匀球面分布 + 幂律亮度 + 黑体色 + 小 PSF。 */
    private fun paintStars(camera: SceneCamera, seed: Long, starCount: Int) {
        val random = SplitMix64(seed xor fnv1a64("stars"))
        repeat(starCount) {
            // 均匀球面：z 均匀、方位角均匀。
            val z = random.nextDouble() * 2.0 - 1.0
            val phi = random.nextDouble() * 2.0 * PI
            val horizontal = sqrt(max(0.0, 1.0 - z * z))
            val direction = Vec3(horizontal * cos(phi), z, horizontal * sin(phi))

            val point = camera.position + direction * STAR_DISTANCE
            val projected = camera.project(point) ?: return@repeat
            val centerX = (projected.ndcX * 0.5 + 0.5) * width
            val centerY = (0.5 - projected.ndcY * 0.5) * height
            if (centerX < -8.0 || centerX > width + 8.0 || centerY < -8.0 || centerY > height + 8.0) {
                return@repeat
            }

            // 亮度：多数很暗，少数很亮（u^7 的幂律）。
            val u = random.nextDouble()
            var flux = 0.008 + 0.70 * u.pow(7.0)
            if (random.nextDouble() < 0.012) flux *= 2.6
            val temperatureK = 2_600.0 + 10_500.0 * random.nextDouble().pow(1.4)
            val color = blackbodyLinearColor(temperatureK) * flux
            val sigma = 0.55 + 1.45 * sqrt(flux)
            splatGaussian(centerX, centerY, sigma, color)
        }
    }

    /** 按高斯核叠加一个星点；核半径 3σ。 */
    private fun splatGaussian(centerX: Double, centerY: Double, sigma: Double, color: LinearColor) {
        val radius = ceil(sigma * 3.0).toInt().coerceAtLeast(1)
        val left = (centerX - radius).toInt()
        val right = (centerX + radius).toInt()
        val top = (centerY - radius).toInt()
        val bottom = (centerY + radius).toInt()
        val inverseTwoSigmaSquared = 1.0 / (2.0 * sigma * sigma)
        // 亮星多一圈很淡的光晕，模拟相机/眼睛的散射。
        val haloSigma = sigma * 3.2
        val inverseTwoHaloSigmaSquared = 1.0 / (2.0 * haloSigma * haloSigma)
        for (y in top..bottom) {
            for (x in left..right) {
                val dx = x + 0.5 - centerX
                val dy = y + 0.5 - centerY
                val distanceSquared = dx * dx + dy * dy
                val core = exp(-distanceSquared * inverseTwoSigmaSquared)
                val halo = exp(-distanceSquared * inverseTwoHaloSigmaSquared) * 0.08
                add(x, y, color, core + halo)
            }
        }
    }

    /** 屏幕像素 → 世界方向（单位向量）。 */
    private fun rayDirection(camera: SceneCamera, x: Int, y: Int, width: Int, height: Int): Vec3 {
        val ndcX = ((x + 0.5) / width) * 2.0 - 1.0
        val ndcY = 1.0 - ((y + 0.5) / height) * 2.0
        return (camera.forward + camera.right * (ndcX * camera.tanHalfFov) +
            camera.trueUp * (ndcY * camera.tanHalfFov)).normalized()
    }
}
