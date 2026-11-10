package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.DeterministicRandom
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 可分辨星点层：从**同一个三维模型的亮度分布**里抽方向，再按点光源画成 PSF。
 *
 * ## 为什么星点要"跟着弥散光"
 *
 * 上一版的星场是在方向空间里均匀分格的：整片天空星密度一致，只是亮度随机。
 * 结果就是"满天星点 + 一条亮的雾带"——带里没有星，带外全是星，一看就假。
 *
 * 真实的天空里，星点密度与**沿视线的恒星柱密度**成正比：
 * 朝银心看是密集的星云（人马座星云），朝银极看只有零星几颗。
 * 这里直接拿弥散光图层当权重（`亮度^0.55`），于是星点自然聚在带内、
 * 聚在银心方向、在暗隙处被尘埃吃掉——不需要第二套分布。
 *
 * ## 为什么不逐颗算距离
 *
 * 天球上的星是"无限远"的：运行时相机平移时它们不该有视差（那是飞行模式的
 * 3D 粒子层负责的事）。所以这里只决定**方向**与**能量**，不存距离。
 *
 * @param parameters 天球配方
 * @param seed 星点种子（与星系 / 尘埃的流分开，改一个不会动另一个）
 */
class SkyStarLayer(
    private val parameters: SkyParameters,
    private val seed: Long,
) {

    /**
     * 画星点。
     *
     * @param image 天球画布（弥散光已经画好，星点是加法）
     * @param projection 投影
     * @param luminanceMap 每个像素的弥散光亮度（与画布同分辨率），决定星点密度
     * @param transmissionMap 每个像素的尘埃透射率（星点要被暗隙吃掉）
     * @param starCount 星点总数（调用方按像素数缩放）
     * @return 实际画出的星点数
     */
    fun draw(
        image: SkyImage,
        projection: SkyProjection,
        luminanceMap: DoubleArray,
        transmissionMap: FloatArray,
        starCount: Int,
    ): Int {
        if (starCount <= 0) return 0
        val pixelCount = image.width * image.height
        require(luminanceMap.size >= pixelCount) { "亮度图小于画布" }
        require(transmissionMap.size >= pixelCount) { "透射率图小于画布" }

        // 1. 按"亮度^0.55 × 单位立体角"建累积分布。
        val cumulative = DoubleArray(pixelCount)
        var total = 0.0
        var luminanceSum = 0.0
        var index = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val luminance = max(0.0, luminanceMap[index])
                luminanceSum += luminance
                index++
            }
        }
        val meanLuminance = luminanceSum / pixelCount
        // 星点不能只落在带上：带外也要有"零星几颗"，取平均亮度的 8% 作底。
        val floorWeight = meanLuminance * 0.08 + 1e-7
        index = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val luminance = max(0.0, luminanceMap[index])
                // 单位立体角：1 / (每弧度的像素数乘积)。两极处像元面积小，权重也小。
                val scale = projection.pixelsPerRadian(projection.directionFor(x + 0.5, y + 0.5))
                val solidAngle = 1.0 / max(1e-9, scale.first * scale.second)
                val weight = (luminance + floorWeight).pow(0.55) * solidAngle
                total += weight
                cumulative[index] = total
                index++
            }
        }
        if (total <= 0.0) return 0

        // 2. 按累积分布抽方向，逐颗画。
        val random = DeterministicRandom(seed)
        val psfSigmaPixels = SkyImage.STAR_PSF_SIGMA_PIXELS
        val basePixelsPerRadian = projection.basePixelsPerRadian
        val brightFraction = parameters.starBrightFraction
        val tintStrength = parameters.starColorTint
        var drawn = 0
        repeat(starCount) {
            val target = random.nextDouble() * total
            val pixelIndex = binarySearch(cumulative, target)
            val x = pixelIndex % image.width
            val y = pixelIndex / image.width
            val direction = projection.directionFor(x + random.nextDouble(), y + random.nextDouble())

            val scale = projection.pixelsPerRadian(direction)
            // 固定角径 PSF，换算成该位置的像素 σ：等距圆柱两极会横向拉宽，这是投影的性质。
            val sigmaX = psfSigmaPixels * scale.first / basePixelsPerRadian
            val sigmaY = psfSigmaPixels * scale.second / basePixelsPerRadian

            val isBright = random.nextDouble() < brightFraction
            val roll = random.nextDouble()
            val energy = if (isBright) {
                2.5 + 18.0 * roll * roll * roll
            } else {
                0.03 + 0.55 * roll.pow(2.2)
            }

            // 星点能量跟着局部星族亮度走一点：带里的星更密、也更亮。
            val localLuminance = max(0.0, luminanceMap[pixelIndex])
            val boost = 0.55 + 0.45 * min(3.0, localLuminance / (meanLuminance * 3.0 + 1e-9))

            val color = starColor(image.get(x, y), tintStrength, random)
            val transmission = transmissionMap[pixelIndex].toDouble()
            val finalEnergy = energy * boost * parameters.starFluxGain * transmission
            image.splatAdditive(
                x + 0.5,
                y + 0.5,
                sigmaX,
                sigmaY,
                LinearColor(
                    color.r * finalEnergy,
                    color.g * finalEnergy,
                    color.b * finalEnergy,
                ),
            )
            drawn++
        }
        return drawn
    }

    /**
     * 星色 = 局部星族色 × 单颗星的色温。
     *
     * @param localDiffuse 该方向的弥散光颜色（星族平均色）
     * @param tintStrength 0 = 完全按色温随机，1 = 完全跟随局部星族
     */
    private fun starColor(
        localDiffuse: LinearColor,
        tintStrength: Double,
        random: DeterministicRandom,
    ): LinearColor {
        val luminance = localDiffuse.luminance()
        val normalized = if (luminance > 1e-9) {
            LinearColor(
                localDiffuse.r / luminance,
                localDiffuse.g / luminance,
                localDiffuse.b / luminance,
            )
        } else {
            LinearColor.WHITE
        }
        val temperature = temperatureColor(random.nextDouble())
        return LinearColor.WHITE.mix(normalized, tintStrength).mix(temperature, 0.5)
    }

    /** 色温 → 颜色：蓝白 → 中性白 → 暖橙（只做观感分布，不对应真实光谱型）。 */
    private fun temperatureColor(roll: Double): LinearColor {
        val cool = LinearColor(0.62, 0.74, 1.00)
        val neutral = LinearColor(1.00, 0.97, 0.92)
        val warm = LinearColor(1.00, 0.70, 0.44)
        return if (roll < 0.5) {
            cool.mix(neutral, roll * 2.0)
        } else {
            neutral.mix(warm, (roll - 0.5) * 2.0)
        }
    }

    /** 在递增数组里找第一个 ≥ target 的下标。 */
    private fun binarySearch(cumulative: DoubleArray, target: Double): Int {
        var low = 0
        var high = cumulative.size - 1
        while (low < high) {
            val middle = (low + high) ushr 1
            if (cumulative[middle] < target) low = middle + 1 else high = middle
        }
        return low
    }

    companion object {
        /**
         * 按输出像素数缩放星点数。
         *
         * 基准：1600×900 用配方里的 `starCount`。像素翻倍时星点数也翻倍，
         * 这样"每像素的星点数"不变——否则 4096 宽的母图会把星点摊得太稀。
         */
        fun scaledCount(configured: Int, width: Int, height: Int): Int {
            val basePixels = 1600.0 * 900.0
            val scale = (width.toDouble() * height) / basePixels
            return (configured * scale).toInt().coerceAtLeast(0)
        }
    }
}
