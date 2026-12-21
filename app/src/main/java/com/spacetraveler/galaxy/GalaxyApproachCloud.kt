package com.spacetraveler.galaxy

import com.spacetraveler.math.SeededNoise
import com.spacetraveler.math.DeterministicRandom
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 舷窗看到的同一星系在两个采样尺度下的投影。近层只增加采样密度，
 * 不重设坐标、随机场或星系形态。纹素和星点用同一倾角及径向投影。
 */
internal object GalaxyApproachCloud {
    const val DETAIL_RADIUS = 0.205
    private const val SIZE = 384

    fun bake(
        parameters: GalaxyParameters, axisRatio: Double, size: Int = SIZE,
        population: GalaxyCloud = GalaxyPointLod.approachCloud(parameters),
    ): GalaxyModelAtlas.AtlasPixels {
        require(size >= 8)
        val model = GalaxyModel(parameters)
        val radius = parameters.diskRadiusKpc
        val tilt = axisRatio.coerceIn(0.1, 1.0)
        val slope = sqrt(1.0 - tilt * tilt)
        val seed = parameters.seed
        val elliptical = parameters.armCount == 0 && parameters.dustTauPerKpc == 0.0
        val projectedBulge = sqrt(tilt * tilt + slope * slope * parameters.bulgeFlattening * parameters.bulgeFlattening)

        fun plate(detail: Boolean): GalaxyPlate {
            val extent = if (detail) DETAIL_RADIUS else 1.02
            val pixels = IntArray(size * size) { 0xff000000.toInt() }
            val coordinates = DoubleArray(size) {
                extent * ((2.0 * it + 1) / size - 1.0)
            }
            val glints = unresolvedStars(population, tilt, slope, extent, size)
            for (j in 1 until size - 1) {
                val v = -coordinates[j]
                for (i in 1 until size - 1) {
                    val u = coordinates[i]
                    val border = smooth((1.0 - (u*u + v*v) / (extent*extent)) * if (detail) 1.55 else 4.0)
                    if (border == 0.0) continue
                    val z = -u * radius
                    val x = -v * radius / tilt
                    val r = sqrt(x*x + z*z)
                    val phi = atan2(z, x)
                    val bulgeX = -v * radius / projectedBulge
                    val bulgeR = sqrt(bulgeX*bulgeX + z*z)
                    val core = model.bulgeDensity(bulgeX, 0.0, z)
                    val inner = exp(-bulgeR / parameters.bulgeEffectiveRadiusKpc)
                    val nucleus = exp(-bulgeR / (radius * 0.018))
                    val halo = exp(-bulgeR / (radius * 0.34))
                    val grains = SeededNoise.fbm(seed + 31, u, v, 0.17, 32.0, if (detail) 5 else 3)
                    val fine = if (detail) SeededNoise.fbm(seed + 33, u, v, 0.13, 180.0, 3) else 0.0
                    val unresolved = (1.0 + 0.20 * grains + 0.34 * fine).coerceAtLeast(0.25)
                    val glint = glints[j*size+i].toDouble()
                    var warm = (0.51 * core + 0.51 * inner + 2.8 * nucleus) * unresolved
                    var blue: Double
                    var rose = 0.0
                    if (elliptical) {
                        // 无尘核球的外围是稀薄的老年恒星晕，避免把气体噪声画成一盘假旋臂。
                        warm += 0.28 * inner * unresolved
                        blue = halo * (0.23 + 0.18 * (1.0 - inner)) * unresolved
                    } else {
                        // 旋臂的密度峰是恒星形成区的包络，不能把轮廓线直接当作光强。
                        val large = SeededNoise.fbm(seed + 45, x/radius, -u, 0.39, 3.3, 4)
                        val offset = (0.90 * large + 0.27 * grains) / parameters.armCount.coerceAtLeast(1)
                        val arm = model.armProfile(r, phi + offset)
                        val arms = maxOf(arm, model.branchProfile(r, phi) * 0.85, model.ringProfile(r, phi) * 0.75)
                        // 臂根接入棒和核球，不能让尘道绕过星核又穿回对面，形成重复的亮环。
                        val join = smooth((r / parameters.armStartRadiusKpc - 0.72 + 0.26 * large) / 0.82)
                        val dustArm = model.dustArmProfile(r, phi + offset) * join
                        val disk = model.diskDensityWithArm(x, 0.0, z, r, phi, arms * join)
                        val patches = smooth(0.43 + 1.22 * large + 0.52 * grains + 0.16 * fine)
                        val bar = model.barDensity(x, 0.0, z) * parameters.barGain
                        val lane = (dustArm * (0.10 + 0.64 * patches) + model.barDustLaneWeight(x, z)).coerceAtMost(1.0)
                        // 沿倾斜视线从前向后积累三层。大尺度和尘道坐标固定，近层仅加入更高频的细丝。
                        var transmission = 1.0
                        var gas = 0.0
                        var knots = 0.0
                        for (slice in 1 downTo -1) {
                            val h = parameters.diskScaleHeightKpc * slice / radius
                            val along = x / radius + h * slope / tilt
                            val eddy = SeededNoise.fbm(seed, along, h, -u, 6.0, 4)
                            val filament = SeededNoise.fbm(seed + 1, along + 0.035 * eddy, h, -u, 24.0, if (detail) 5 else 3)
                            val density = (0.52 + eddy * 0.53 + filament * 0.51 + fine * 0.20).coerceIn(0.0, 1.0)
                            val tau = (0.05 + 0.96 * lane) * (0.32 + density) * parameters.dustTauPerKpc / 26.0
                            val light = density * transmission * exp(-0.5 * tau) * if (slice == 0) 0.56 else 0.26
                            gas += light
                            knots += light * smooth((filament + eddy * 0.34 - 0.32) * 3.8)
                            transmission *= exp(-tau)
                        }
                        val glow = (0.17 + 1.63 * gas) * (0.20 + 0.80 * transmission)
                        val birth = patches * arms * exp(-r / radius) * join
                        warm = (warm + 0.58 * bar + 0.16 * disk) * (0.55 + 0.45 * transmission)
                        blue = (0.09 * disk + 1.15 * birth + 0.29 * halo) * glow
                        rose = (0.08 * disk + birth) * knots * model.hiiChainWeight(r, phi) * 2.4
                    }
                    val white = 0.70 * nucleus + 0.025 * halo
                    val red = warm + white + blue * 0.42 + rose + glint * 0.79
                    val green = warm * 0.66 + white + blue * 0.74 + rose * 0.24 + glint * 0.90
                    val violet = warm * 0.30 + white + blue * 1.55 + rose * 0.65 + glint
                    pixels[j * size + i] = 0xff000000.toInt() or
                        (channel(red * border) shl 16) or (channel(green * border) shl 8) or channel(violet * border)
                }
            }
            return GalaxyPlate(size, size, pixels)
        }
        return GalaxyModelAtlas.compose(plate(false), detail = plate(true))
    }

    /** 沿已有恒星分布采样未分辨的伴星。两个尺度使用同一组样本，按像素覆盖面积分摊光通量。 */
    private fun unresolvedStars(
        cloud: GalaxyCloud, tilt: Double, slope: Double, extent: Double, size: Int,
    ): FloatArray {
        val pixels = FloatArray(size * size)
        val random = DeterministicRandom(cloud.parameters.seed xor 0x1ba64L)
        val sampling = size * 0.5 / extent
        val unit = sampling / cloud.diskRadiusKpc
        val power = (0.12 / extent).coerceAtMost(0.58)
        for (star in cloud.stars) {
            val x = -star.zKpc * unit + size * 0.5
            val y = (star.xKpc * tilt - star.yKpc * slope) * unit + size * 0.5
            repeat(6) {
                val dispersion = (0.006 + 0.044 * random.nextDouble()) * sampling
                val u = x + random.nextGaussian() * dispersion
                val v = y + random.nextGaussian() * dispersion
                val energy = random.nextDouble()
                if (u < 1 || u >= size - 2 || v < 1 || v >= size - 2) return@repeat
                val i = u.toInt()
                val j = v.toInt()
                val a = (u - i).toFloat()
                val b = (v - j).toFloat()
                val brightness = (power * energy * energy * energy).toFloat()
                val p = j * size + i
                pixels[p] += brightness * (1-a) * (1-b)
                pixels[p+1] += brightness * a * (1-b)
                pixels[p+size] += brightness * (1-a) * b
                pixels[p+size+1] += brightness * a * b
            }
        }
        return pixels
    }

    private fun channel(value: Double): Int = (255.0 * value / (0.67 + value)).toInt().coerceIn(0, 255)

    private fun smooth(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}
