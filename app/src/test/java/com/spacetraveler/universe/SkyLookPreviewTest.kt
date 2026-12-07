package com.spacetraveler.universe

import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import org.junit.Test

/**
 * 临时预览工具（不作为回归锁）：把星云 / 星点按天图口径渲成 PPM，供人眼与统计比对。
 *
 * 单元测试跑在 Android SDK 桩上，没有 `java.awt`，所以直接写 PPM（P6，无压缩）。
 * 运行：
 * `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyLookPreviewTest"`
 * 产物：`app/build/sky-preview` 目录下的三张 PPM
 */
class SkyLookPreviewTest {

    private val width = 2048
    private val height = 1024

    @Test
    fun `导出星云与星点预览`() {
        val seed = SkyNebula.seedOf("galaxy:preview")
        val outDir = File("build/sky-preview").apply { mkdirs() }

        // ---- 星云单独一张（黑底，便于看絮状结构） ----
        val nebulaOnly = IntArray(width * height) { 0xFF000000.toInt() }
        val gridStartedAt = System.nanoTime()
        val grid = SkyNebulaOverlay.gridOf(seed)
        println("PREVIEW 网格耗时=${(System.nanoTime() - gridStartedAt) / 1_000_000}ms")
        val overlayStartedAt = System.nanoTime()
        SkyNebulaOverlay.applyAdditive(
            nebulaOnly, width, height, grid, 1f,
        )
        println("PREVIEW 叠加耗时=${(System.nanoTime() - overlayStartedAt) / 1_000_000}ms")
        writePpm(File(outDir, "nebula-only.ppm"), nebulaOnly)

        // ---- 星点单独一张（位置按星系权重表：跟着银河带聚） ----
        val starsOnly = IntArray(width * height) { 0xFF000000.toInt() }
        val fieldStartedAt = System.nanoTime()
        val starField = SkyStarPlacement.fieldOf("galaxy:preview")
        println("PREVIEW 星点权重耗时=${(System.nanoTime() - fieldStartedAt) / 1_000_000}ms")
        printFieldRowProfile(starField)
        for (row in listOf(0, 1, 2, 8, 16, 32, 60, 63, 64, 96, 126, 127)) {
            println(
                "PREVIEW 权重抽查 row=$row lat=%.1f w=%.6f".format(
                    90f - (row + 0.5f) / starField.heightPx * 180f,
                    starField.weightAt(64, row),
                ),
            )
        }
        printRadianceProfile()
        val specks = SkyStarSpeckle.specks(seed, field = starField)
        for (speck in specks) SkyStarSpeckle.stamp(starsOnly, width, height, speck)
        writePpm(File(outDir, "stars-only.ppm"), starsOnly)
        printLatitudeProfile(specks)

        // ---- 星云 + 星点（有银河带的底，检验"星点是否被明亮区吃掉"） ----
        val combined = IntArray(width * height) { index ->
            val v = (index / width + 0.5f) / height
            val band = exp(-((v - 0.5f) * (v - 0.5f)) / (2f * 0.10f * 0.10f))
            val level = (0.10f + 0.55f * band).coerceIn(0f, 1f)
            val channel = (level * 255f).toInt()
            (0xFF shl 24) or (channel shl 16) or ((channel * 0.92f).toInt() shl 8) or (channel * 0.85f).toInt()
        }
        SkyNebulaOverlay.applyAdditive(
            combined, width, height, SkyNebulaOverlay.gridOf(seed), 1f,
        )
        for (speck in specks) SkyStarSpeckle.stamp(combined, width, height, speck)
        writePpm(File(outDir, "nebula-and-stars.ppm"), combined)

        println("PREVIEW 星点数=${specks.size}")
        println("PREVIEW 星云 ${stats(nebulaOnly, width, height)}")
        println("PREVIEW 星点 ${stats(starsOnly, width, height)}")
        println("PREVIEW 合并 ${stats(combined, width, height)}")
        printDensityQuantiles(seed)
        println("PREVIEW 输出目录=${outDir.absolutePath}")
    }

    /** 模型自己的亮度剖面：显示值 → 线性光比（反解开方曲线），供定 `BAND_EXPONENT`。 */
    private fun printRadianceProfile() {
        val source = InteriorSkyRadianceSource.of("galaxy:preview", com.spacetraveler.galaxy.InteriorSkyParameters(marchSteps = 24))
        val floor = com.spacetraveler.galaxy.InteriorSkyRadiance.AMBIENT_DISPLAY_FLOOR.toFloat()
        val text =
            listOf(0, 2, 4, 6, 8, 10, 12, 15, 20, 25, 30, 45, 60, 90).joinToString(" ") { latitudeDegrees ->
                val display = source.displayBrightness(source.sample(0f, latitudeDegrees.toFloat()).radiance)
                val root = ((display - floor) / (1f - floor)).coerceIn(0f, 1f)
                "b=$latitudeDegrees 显示=${"%.2f".format(display)} 线性=${"%.4f".format(root * root)}"
            }
        println("PREVIEW 亮度剖面 $text")
    }

    /** 权重表的纬度剖面（每 5° 的行权重之和，归一化到带脊 = 1），供定 `BAND_EXPONENT` 用。 */
    private fun printFieldRowProfile(field: SkyStarPlacement.Field) {
        val buckets = FloatArray(37)
        for (row in 0 until field.heightPx) {
            var rowWeight = 0f
            for (column in 0 until field.widthPx) rowWeight += field.weightAt(column, row)
            // 行面积 ∝ sin(π·v)：换成"单位立体角的密度"再比
            val v = (row + 0.5f) / field.heightPx
            val area = kotlin.math.sin(Math.PI.toFloat() * v)
            val latitudeDegrees = 90f - v * 180f
            val bucket = ((-latitudeDegrees + 90f) / 5f).toInt().coerceIn(0, 36)
            buckets[bucket] += rowWeight / area
        }
        val peak = buckets.max()
        val text =
            buckets.indices.filter { it % 2 == 1 }.joinToString(" ") { index ->
                val latitudeDegrees = 90f - index * 5f + 2f
                "${if (latitudeDegrees >= 0) "+" else ""}${latitudeDegrees.toInt()}:${"%.2f".format(buckets[index] / peak)}"
            }
        println("PREVIEW 权重纬度剖面（带脊=1） $text")
        println(
            "PREVIEW 权重抽查 极区行=${"%.1f".format(buckets[0] / peak)} 赤道行=${"%.1f".format(buckets[17] / peak)}" +
                " 南天极行=${"%.1f".format(buckets[35] / peak)}",
        )
    }

    /** 星点的纬度剖面（每 10° 一档，供人眼核对"带上密、带外疏"）。 */
    private fun printLatitudeProfile(specks: List<SkyStarSpeckle.Speck>) {
        val buckets = IntArray(18)
        specks.forEach { speck ->
            val latitudeDegrees = 90f - speck.v * 180f
            val bucket = ((latitudeDegrees + 90f) / 10f).toInt().coerceIn(0, 17)
            buckets[bucket]++
        }
        val text =
            buckets.indices.joinToString(" ") { index ->
                val low = -90 + index * 10
                "${if (low >= 0) "+" else ""}$low:${buckets[index]}"
            }
        println("PREVIEW 星点纬度剖面 $text")
    }

    /** 密度分位：用来定 `DENSITY_LOW/HIGH`（覆盖率落在 15–30% 才不是"整片糊住"）。 */
    private fun printDensityQuantiles(seed: Long) {
        val columns = 360
        val rows = 180
        val densities = ArrayList<Float>(columns * rows)
        for (row in 0 until rows) {
            val latitude = (0.5f - (row + 0.5f) / rows) * Math.PI.toFloat()
            for (column in 0 until columns) {
                val longitude = ((column + 0.5f) / columns - 0.5f) * 2f * Math.PI.toFloat()
                val cosLatitude = kotlin.math.cos(latitude)
                densities += SkyNebula.densityAt(
                    cosLatitude * kotlin.math.cos(longitude),
                    cosLatitude * kotlin.math.sin(longitude),
                    kotlin.math.sin(latitude),
                    seed,
                )
            }
        }
        densities.sort()
        fun quantile(fraction: Float): Float = densities[(fraction * (densities.size - 1)).toInt()]
        val covered = densities.count { it > SkyNebula.DENSITY_FLOOR }
        println(
            "PREVIEW 密度 p50=${"%.3f".format(quantile(0.50f))} p70=${"%.3f".format(quantile(0.70f))}" +
                " p80=${"%.3f".format(quantile(0.80f))} p90=${"%.3f".format(quantile(0.90f))}" +
                " p95=${"%.3f".format(quantile(0.95f))} p98=${"%.3f".format(quantile(0.98f))}" +
                " 覆盖=${"%.1f".format(covered * 100.0 / densities.size)}%",
        )
    }

    /** 写 PPM（P6）：每像素三字节 RGB。 */
    private fun writePpm(file: File, pixels: IntArray) {
        file.outputStream().buffered().use { stream ->
            stream.write("P6\n$width $height\n255\n".toByteArray())
            val row = ByteArray(width * 3)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val pixel = pixels[y * width + x]
                    row[x * 3] = ((pixel shr 16) and 0xFF).toByte()
                    row[x * 3 + 1] = ((pixel shr 8) and 0xFF).toByte()
                    row[x * 3 + 2] = (pixel and 0xFF).toByte()
                }
                stream.write(row)
            }
        }
    }

    private fun stats(pixels: IntArray, w: Int, h: Int): String {
        var sum = 0.0
        var maxValue = 0
        var above8 = 0
        var above40 = 0
        var gradientSum = 0.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val pixel = pixels[y * w + x]
                val luminance = luminance(pixel)
                sum += luminance
                val rounded = luminance.toInt()
                if (rounded > maxValue) maxValue = rounded
                if (rounded > 8) above8++
                if (rounded > 40) above40++
                if (x > 0) gradientSum += abs(luminance - luminance(pixels[y * w + x - 1]))
            }
        }
        val count = w * h
        return "均值=${"%.2f".format(sum / count)} 峰值=$maxValue" +
            " >8=${"%.2f".format(above8 * 100.0 / count)}%" +
            " >40=${"%.2f".format(above40 * 100.0 / count)}%" +
            " 横向梯度=${"%.3f".format(gradientSum / count)}"
    }

    private fun luminance(pixel: Int): Double =
        (pixel shr 16 and 0xFF) * 0.3 + (pixel shr 8 and 0xFF) * 0.6 + (pixel and 0xFF) * 0.1
}
