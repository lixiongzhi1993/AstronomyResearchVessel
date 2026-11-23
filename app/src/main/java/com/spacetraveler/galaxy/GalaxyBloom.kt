// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/render/BloomFilter.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名/对象名改为 com.spacetraveler.galaxy.GalaxyBloom；算法未改
package com.spacetraveler.galaxy

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max

/**
 * 屏幕空间泛光：只让**超过阈值**的像素参与，再以加法叠回原图。
 *
 * ## 为什么是泛光而不是模糊
 *
 * 模糊会把所有结构（包括星点与尘埃）一起糊掉，那正是"星系被画成一团糊光"的来源。
 * 泛光是"亮到溢出"的物理效果：只有核球、亮星这类超过阈值的能量才扩散，
 * 所以星点本身仍然锐利，只是多了一圈光晕。
 *
 * ## 谁在用
 *
 * 星系贴片烘焙（[GalaxyBake]）与将来的内部天球共用同一份实现：
 * 两处若各写一套，星点光晕会一个偏硬一个偏软，拼在同一个画面里"不像同一个人拍的"。
 */
object GalaxyBloom {

    /** 泛光缓冲的降采样倍数：4 倍足够，再高会把光晕糊成一片。 */
    private const val DOWNSCALE = 4

    /**
     * 把泛光叠回线性 HDR 缓冲。
     *
     * @param hdr 三通道交错 HDR，`[(y·width + x)·3 + channel]`，会被**就地**修改
     * @param width 宽（像素）
     * @param height 高（像素）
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
        // 低分辨率光晕双线性铺回每个像素。只写回 4×4 块的中心点会在亮区打出点阵。
        for (y in 0 until height) {
            val gy = y.toDouble() / DOWNSCALE - 0.5
            val y0 = floor(gy).toInt()
            val y1 = y0 + 1
            val fy = gy - y0
            for (x in 0 until width) {
                val gx = x.toDouble() / DOWNSCALE - 0.5
                val x0 = floor(gx).toInt()
                val x1 = x0 + 1
                val fx = gx - x0
                val targetIndex = (y * width + x) * 3
                for (channel in 0 until 3) {
                    val halo = bilerp(tight, wide, bloomWidth, bloomHeight, x0, y0, x1, y1, fx, fy, channel)
                    hdr[targetIndex + channel] += strength * halo
                }
            }
        }
    }

    /** 紧光晕与宽光晕按 0.65 / 0.95 混合后，在降采样网格上做双线性。越界样本钳到边缘。 */
    private fun bilerp(
        tight: FloatArray,
        wide: FloatArray,
        bloomWidth: Int,
        bloomHeight: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        fx: Double,
        fy: Double,
        channel: Int,
    ): Double {
        val top = haloAt(tight, wide, bloomWidth, bloomHeight, x0, y0, channel) * (1.0 - fx) +
            haloAt(tight, wide, bloomWidth, bloomHeight, x1, y0, channel) * fx
        val bottom = haloAt(tight, wide, bloomWidth, bloomHeight, x0, y1, channel) * (1.0 - fx) +
            haloAt(tight, wide, bloomWidth, bloomHeight, x1, y1, channel) * fx
        return top * (1.0 - fy) + bottom * fy
    }

    /** 降采样网格上一个 texel 的混合光晕。坐标钳在图内。 */
    private fun haloAt(
        tight: FloatArray,
        wide: FloatArray,
        bloomWidth: Int,
        bloomHeight: Int,
        x: Int,
        y: Int,
        channel: Int,
    ): Double {
        val clampedX = x.coerceIn(0, bloomWidth - 1)
        val clampedY = y.coerceIn(0, bloomHeight - 1)
        val index = (clampedY * bloomWidth + clampedX) * 3 + channel
        return 0.65 * tight[index] + 0.95 * wide[index]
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
