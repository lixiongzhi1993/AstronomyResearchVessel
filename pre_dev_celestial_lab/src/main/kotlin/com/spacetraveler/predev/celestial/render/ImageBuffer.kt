package com.spacetraveler.predev.celestial.render

import com.spacetraveler.predev.celestial.color.LinearColor
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 浮点帧缓冲（线性光 RGB），负责累加采样、输出 PNG、计算客观指标。
 *
 * ## 为什么自己写而不是用 `BufferedImage` 直接画
 *
 * 超采样需要"多次采样后求平均"，8 位整数缓冲逐次取整会掉精度并放大条带。
 * 这里用 `Double` 累加，最后统一做一次色调映射。
 */
class ImageBuffer(val width: Int, val height: Int) {

    /** 三通道交错存放，下标 `(y * width + x) * 3`。 */
    private val pixels = DoubleArray(width * height * 3)

    /** 每个像素已累加的采样数，用于求平均。 */
    private val sampleCounts = IntArray(width * height)

    /** 累加一个采样（不做 clamp，留给色调映射）。越界坐标会被忽略。 */
    fun addSample(x: Int, y: Int, color: LinearColor) {
        if (x !in 0 until width || y !in 0 until height) return
        val index = (y * width + x) * 3
        pixels[index] += color.r
        pixels[index + 1] += color.g
        pixels[index + 2] += color.b
        sampleCounts[y * width + x] += 1
    }

    /** 写入一个已求平均的颜色（覆盖，不累加）。 */
    fun set(x: Int, y: Int, color: LinearColor) {
        if (x !in 0 until width || y !in 0 until height) return
        val index = (y * width + x) * 3
        pixels[index] = color.r
        pixels[index + 1] = color.g
        pixels[index + 2] = color.b
        sampleCounts[y * width + x] = max(1, sampleCounts[y * width + x])
    }

    /** 读取平均后的像素；未采样过的像素按黑色返回。 */
    fun get(x: Int, y: Int): LinearColor {
        if (x !in 0 until width || y !in 0 until height) return LinearColor.BLACK
        val pixelIndex = y * width + x
        val count = sampleCounts[pixelIndex]
        if (count <= 0) return LinearColor.BLACK
        val index = pixelIndex * 3
        val inverse = 1.0 / count
        return LinearColor(pixels[index] * inverse, pixels[index + 1] * inverse, pixels[index + 2] * inverse)
    }

    /** 转成 8 位 sRGB 图像（显示前唯一一次非线性变换）。 */
    fun toBufferedImage(): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val (r, g, b) = get(x, y).toDisplaySrgb()
                image.setRGB(x, y, (r shl 16) or (g shl 8) or b)
            }
        }
        return image
    }

    /** 写 PNG；父目录不存在时创建。 */
    fun writePng(path: Path) {
        path.parent?.let { Files.createDirectories(it) }
        check(ImageIO.write(toBufferedImage(), "png", path.toFile())) { "PNG 编码失败：$path" }
    }

    /**
     * 客观指标。用途是**发现异常**（死黑、死白、过灰、色彩单一），不是替代人眼评审。
     *
     * @return 平均亮度、亮度标准差、饱和像素比（显示 sRGB 任一通道 ≥ 250）、色相桶覆盖数（共 12 桶）。
     */
    fun metrics(): RenderMetrics {
        var luminanceSum = 0.0
        var luminanceSquareSum = 0.0
        var saturatedPixels = 0
        val hueBuckets = BooleanArray(HUE_BUCKET_COUNT)
        var countedPixels = 0

        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = get(x, y)
                val luminance = color.luminance()
                luminanceSum += luminance
                luminanceSquareSum += luminance * luminance
                countedPixels++
                // 饱和必须看**显示值**：线性 0.98 经 ACES 只到约 0.80，不是死白。
                val (displayRed, displayGreen, displayBlue) = color.toDisplaySrgb()
                if (displayRed >= SATURATION_THRESHOLD_8BIT ||
                    displayGreen >= SATURATION_THRESHOLD_8BIT ||
                    displayBlue >= SATURATION_THRESHOLD_8BIT
                ) {
                    saturatedPixels++
                }
                val maximum = max(color.r, max(color.g, color.b))
                val minimum = minOf(color.r, color.g, color.b)
                val range = maximum - minimum
                if (maximum > 0.02 && range / maximum > 0.12) {
                    hueBuckets[(hueOf(color) / (360.0 / HUE_BUCKET_COUNT)).toInt().coerceIn(0, HUE_BUCKET_COUNT - 1)] = true
                }
            }
        }

        val mean = if (countedPixels == 0) 0.0 else luminanceSum / countedPixels
        val variance = if (countedPixels == 0) 0.0 else (luminanceSquareSum / countedPixels) - mean * mean
        return RenderMetrics(
            meanLuminance = mean,
            contrastStdDev = sqrt(max(0.0, variance)),
            saturatedPixelRatio = if (countedPixels == 0) 0.0 else saturatedPixels.toDouble() / countedPixels,
            hueBucketsCovered = hueBuckets.count { it },
            pixelCount = countedPixels,
        )
    }

    /**
     * 按整数倍降采样（区域平均）。
     *
     * 太阳系场景在 `size × supersample` 的内部解析度上绘制（抗锯齿），
     * 最后用本方法缩回目标尺寸。平均值在浮点缓冲里做，避免 8 位截断。
     *
     * @param factor 每边的合并倍数（≥ 1）；宽高必须能被整除
     * @return 新的、尺寸为 `width / factor × height / factor` 的缓冲
     */
    fun downsampled(factor: Int): ImageBuffer {
        require(factor >= 1) { "降采样倍数必须 ≥ 1：$factor" }
        require(width % factor == 0 && height % factor == 0) {
            "尺寸 ${width}×${height} 不能被 $factor 整除"
        }
        if (factor == 1) {
            val copy = ImageBuffer(width, height)
            for (y in 0 until height) {
                for (x in 0 until width) copy.set(x, y, get(x, y))
            }
            return copy
        }
        val output = ImageBuffer(width / factor, height / factor)
        val sampleArea = factor * factor
        for (outputY in 0 until output.height) {
            for (outputX in 0 until output.width) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                for (offsetY in 0 until factor) {
                    for (offsetX in 0 until factor) {
                        val color = get(outputX * factor + offsetX, outputY * factor + offsetY)
                        red += color.r
                        green += color.g
                        blue += color.b
                    }
                }
                output.set(
                    outputX,
                    outputY,
                    LinearColor(red / sampleArea, green / sampleArea, blue / sampleArea),
                )
            }
        }
        return output
    }

    /** 像素数组的稳定指纹，用来在单测里断言"同 seed 同像素"。 */
    fun fingerprint(): Long {
        // FNV-1a over the raw bits：跨 JVM 稳定，不依赖 hashCode 的实现。
        var hash = -3750763034362895579L // 0xCBF29CE484222325
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = get(x, y)
                hash = mix(hash, color.r.toRawBits())
                hash = mix(hash, color.g.toRawBits())
                hash = mix(hash, color.b.toRawBits())
            }
        }
        return hash
    }

    companion object {
        /** 显示 sRGB 任一通道达到它就算"可能被截断"的饱和像素（250/255 ≈ 0.98）。 */
        private const val SATURATION_THRESHOLD_8BIT = 250

        /** 色相直方图桶数（30° 一桶）。 */
        private const val HUE_BUCKET_COUNT = 12

        /** 计算色相（度），只在有饱和度时调用。 */
        private fun hueOf(color: LinearColor): Double {
            val maximum = max(color.r, max(color.g, color.b))
            val minimum = minOf(color.r, color.g, color.b)
            val delta = maximum - minimum
            if (delta < 1e-9) return 0.0
            val hue = when (maximum) {
                color.r -> 60.0 * (((color.g - color.b) / delta).mod(6.0))
                color.g -> 60.0 * (((color.b - color.r) / delta) + 2.0)
                else -> 60.0 * (((color.r - color.g) / delta) + 4.0)
            }
            return if (hue < 0) hue + 360.0 else hue
        }

        /** FNV-1a 混合一个 64 位值。 */
        private fun mix(hash: Long, value: Long): Long = (hash xor value) * 1099511628211L
    }
}

/** 一张图的客观指标（只用于发现异常，不做"好不好看"的自动判定）。 */
data class RenderMetrics(
    /** 平均亮度（线性，Rec.709）。 */
    val meanLuminance: Double,
    /** 亮度标准差，越大越"有层次"。 */
    val contrastStdDev: Double,
    /** 饱和像素占比：过高说明有死白 / 死黑或过曝。 */
    val saturatedPixelRatio: Double,
    /** 12 个色相桶里非空的数量；太少 = 塑料感，太多 = 脏。 */
    val hueBucketsCovered: Int,
    /** 计入统计的像素数。 */
    val pixelCount: Int,
) {
    /** 人类可读的一行摘要。 */
    fun summary(): String = buildString {
        append("平均亮度=%.3f".format(meanLuminance))
        append(" 对比度=%.3f".format(contrastStdDev))
        append(" 饱和像素比=%.4f".format(saturatedPixelRatio))
        append(" 色相桶=$hueBucketsCovered/12")
        append(" 像素=$pixelCount")
    }
}

/** 判断一个亮度是否落在"看不见细节"的区间，供评审提示用。 */
fun RenderMetrics.isTooDark(): Boolean = meanLuminance < 0.10

/** 判断是否"发灰"（对比度不足）。 */
fun RenderMetrics.isFlat(): Boolean = contrastStdDev < 0.02

/** 判断是否明显过曝。 */
fun RenderMetrics.isBlownOut(): Boolean = saturatedPixelRatio > 0.02

/** 给评审用的提示行；空表示没有明显异常。 */
fun RenderMetrics.warnings(): List<String> = buildList {
    if (isTooDark()) add("平均亮度过低（< 0.10）：细节可能看不见")
    if (isFlat()) add("对比度过低（< 0.02）：画面可能发灰")
    if (isBlownOut()) add("饱和像素比 > 2%：可能有死白区域")
    if (hueBucketsCovered <= 3) add("色相单一（≤3 桶）：可能显得塑料")
}
