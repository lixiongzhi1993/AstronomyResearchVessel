package com.spacetraveler.predev.sky.render

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * 屏幕空间泛光：只让**超过阈值**的像素参与，再以加法叠回原图。
 *
 * ## 为什么是泛光而不是模糊
 *
 * 模糊会把所有结构（包括星点与尘埃）一起糊掉，正是"天球太糊"的来源之一。
 * 泛光是"亮到溢出"的物理效果：只有核球、亮星这类超过阈值的能量才扩散，
 * 所以星点本身仍然锐利，只是多了一圈光晕。
 *
 * ## 与星系渲染器共用
 *
 * 天球与星系外部视角用的是同一套算法（同一份代码），否则两张图的星点光晕
 * 会一个偏硬、一个偏软，拼在一起会"不像同一个人拍的"。
 */
object BloomFilter {

    /** 泛光缓冲的降采样倍数：4 倍足够，再高会把光晕糊成一片。 */
    private const val DOWNSCALE = 4

    /**
     * 把泛光叠回线性 HDR 缓冲。
     *
     * @param hdr 三通道交错 HDR，`[(y*width + x)*3 + channel]`，会被就地修改
     * @param strength 泛光强度（0 = 关闭）
     * @param threshold 阈值（线性亮度）：低于它的像素不发光晕
     */
    fun apply(hdr: DoubleArray, width: Int, height: Int, strength: Double, threshold: Double) {
        if (strength <= 0.0) return
        require(hdr.size >= width * height * 3) { "HDR 缓冲小于 ${width}x$height" }

        val bloomWidth = max(1, width / DOWNSCALE)
        val bloomHeight = max(1, height / DOWNSCALE)
        val bright = FloatArray(bloomWidth * bloomHeight * 3)

        for (by in 0 until bloomHeight) {
            for (bx in 0 until bloomWidth) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var samples = 0
                val startX = bx * DOWNSCALE
                val startY = by * DOWNSCALE
                for (dy in 0 until DOWNSCALE) {
                    val y = startY + dy
                    if (y >= height) continue
                    for (dx in 0 until DOWNSCALE) {
                        val x = startX + dx
                        if (x >= width) continue
                        val index = (y * width + x) * 3
                        red += hdr[index]
                        green += hdr[index + 1]
                        blue += hdr[index + 2]
                        samples++
                    }
                }
                if (samples == 0) continue
                val inverseSamples = 1.0 / samples
                val luminance = 0.2126 * red + 0.7152 * green + 0.0722 * blue
                val contribution = softThreshold(luminance * inverseSamples, threshold)
                val index = (by * bloomWidth + bx) * 3
                bright[index] = (red * inverseSamples * contribution).toFloat()
                bright[index + 1] = (green * inverseSamples * contribution).toFloat()
                bright[index + 2] = (blue * inverseSamples * contribution).toFloat()
            }
        }

        val tight = gaussianBlur(bright, bloomWidth, bloomHeight, 2.2)
        val wide = gaussianBlur(bright, bloomWidth, bloomHeight, 7.5)
        for (by in 0 until bloomHeight) {
            for (bx in 0 until bloomWidth) {
                val bloomIndex = (by * bloomWidth + bx) * 3
                val x = min(width - 1, bx * DOWNSCALE + DOWNSCALE / 2)
                val y = min(height - 1, by * DOWNSCALE + DOWNSCALE / 2)
                val targetIndex = (y * width + x) * 3
                for (channel in 0 until 3) {
                    val halo = 0.65 * tight[bloomIndex + channel] + 0.95 * wide[bloomIndex + channel]
                    hdr[targetIndex + channel] += strength * halo
                }
            }
        }
    }

    /** 软阈值：阈值以下为 0，阈值以上平滑过渡，避免泛光边界出现硬台阶。 */
    private fun softThreshold(value: Double, threshold: Double): Double {
        if (threshold <= 0.0) return 1.0
        val knee = threshold * 0.5
        if (value <= threshold - knee) return 0.0
        if (value >= threshold + knee) return 1.0
        val normalized = (value - (threshold - knee)) / (2.0 * knee)
        return normalized * normalized * (3.0 - 2.0 * normalized)
    }

    /** 可分离高斯模糊（边缘钳制），作用在降采样后的泛光缓冲上。 */
    private fun gaussianBlur(source: FloatArray, width: Int, height: Int, sigma: Double): FloatArray {
        val radius = max(1, ceil(2.5 * sigma).toInt())
        val kernel = DoubleArray(radius * 2 + 1)
        var kernelSum = 0.0
        for (offset in -radius..radius) {
            val weight = exp(-(offset * offset) / (2.0 * sigma * sigma))
            kernel[offset + radius] = weight
            kernelSum += weight
        }
        for (index in kernel.indices) kernel[index] /= kernelSum

        val horizontal = FloatArray(source.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                for (offset in -radius..radius) {
                    val sampleX = (x + offset).coerceIn(0, width - 1)
                    val index = (y * width + sampleX) * 3
                    val weight = kernel[offset + radius]
                    red += source[index] * weight
                    green += source[index + 1] * weight
                    blue += source[index + 2] * weight
                }
                val index = (y * width + x) * 3
                horizontal[index] = red.toFloat()
                horizontal[index + 1] = green.toFloat()
                horizontal[index + 2] = blue.toFloat()
            }
        }

        val result = FloatArray(source.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                for (offset in -radius..radius) {
                    val sampleY = (y + offset).coerceIn(0, height - 1)
                    val index = (sampleY * width + x) * 3
                    val weight = kernel[offset + radius]
                    red += horizontal[index] * weight
                    green += horizontal[index + 1] * weight
                    blue += horizontal[index + 2] * weight
                }
                val index = (y * width + x) * 3
                result[index] = red.toFloat()
                result[index + 1] = green.toFloat()
                result[index + 2] = blue.toFloat()
            }
        }
        return result
    }
}
