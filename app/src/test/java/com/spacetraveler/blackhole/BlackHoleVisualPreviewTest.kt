package com.spacetraveler.blackhole

import com.spacetraveler.testing.writeRgbPng
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **临时工具**：在 JVM 上把黑洞贴图烘成 PNG，用来在没有头显时判观感。
 *
 * 为什么需要：模拟器的 `screencap` 抓不到空间层（KB C20），黑洞"像不像黑洞"只能靠
 * 负责人戴头显看。这个预览直接调用**产品用的同一个纯函数**
 * （[BlackHoleLensPixels.bake] → [BlackHoleImage] / [SchwarzschildLens] /
 * [AccretionDiskLight]），于是"阴影够不够黑、透镜弧有没有、盘面条纹对不对"
 * 可以先在图上看，而且图与真机贴图逐像素同源。
 *
 * 它不是单测：系统属性 `blackhole.preview.dir` 未设置时直接跳过。
 * （用系统属性而不是环境变量：Gradle 守护进程的环境在变量设置之前就固定了，
 * 环境变量会静默失效，见 `app/build.gradle.kts` 里的转发说明。）
 *
 * 用法：
 * ```
 * .\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.blackhole.BlackHoleVisualPreviewTest" `
 *     "-Dblackhole.preview.dir=.tmp-shots\bh-kotlin"
 * ```
 * 可选属性：`blackhole.preview.size`（默认 360）、
 * `blackhole.preview.inclinations`（逗号分隔倾角，默认 5,40,72,88）。
 */
class BlackHoleVisualPreviewTest {

    @Test
    fun `烘焙黑洞贴图预览`() {
        val outputDir = System.getProperty("blackhole.preview.dir") ?: return
        val dir = File(outputDir).apply { mkdirs() }
        val size = System.getProperty("blackhole.preview.size")?.toInt() ?: 360
        val inclinations =
            (System.getProperty("blackhole.preview.inclinations") ?: "5,40,72,88")
                .split(",")
                .map { it.trim().toDouble() }
        inclinations.forEach { inclination ->
            val startedAtNanos = System.nanoTime()
            val pixels =
                BlackHoleLensPixels.bake(
                    sizePx = size,
                    seed = PREVIEW_SEED,
                    inclinationDegrees = inclination,
                ) ?: error("预览烘焙不应被取消")
            val rgb = ByteArray(size * size * 3)
            for (index in 0 until size * size) {
                val argb = pixels[index]
                val offset = index * 3
                rgb[offset] = ((argb shr 16) and 0xFF).toByte()
                rgb[offset + 1] = ((argb shr 8) and 0xFF).toByte()
                rgb[offset + 2] = (argb and 0xFF).toByte()
            }
            val file = File(dir, "blackhole-i${inclination.toInt().toString().padStart(2, '0')}-$size.png")
            writeRgbPng(file, rgb, size, size)
            val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
            println(
                "BLACKHOLE-PREVIEW: ${file.absolutePath} 倾角=$inclination° 尺寸=$size 耗时=${elapsedMs}ms",
            )
            assertTrue("预览文件必须写出", file.exists() && file.length() > 0)
        }
    }

    private companion object {
        /** 预览用的固定种子：与产品某个黑洞的种子无关，只求可复现。 */
        const val PREVIEW_SEED = 0x5EA7L
    }
}
