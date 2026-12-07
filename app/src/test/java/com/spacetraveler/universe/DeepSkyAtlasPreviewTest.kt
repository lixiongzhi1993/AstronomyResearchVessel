package com.spacetraveler.universe

import com.spacetraveler.testing.writeRgbPng
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DEEP_SKY_TILE_PX
import com.spacetraveler.universe.deepSkyTileChroma
import com.spacetraveler.universe.deepSkyTileIntensity
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 把深空形态图集**用产品同一批纯函数**重演成一张 PNG，供人眼判断配色。
 *
 * ## 为什么需要它
 *
 * 模拟器的 `screencap` 抓不到空间层（KB C20），"核球偏红、旋臂偏蓝、HII 结偏粉"
 * 对不对，本来只能戴头显看。这里用 [deepSkyTileIntensity] 与 [deepSkyTileChroma]
 * ——正是 `DeepSkyAtlas` 烘贴图时调的两个函数——在 CPU 上画一遍，
 * 于是"图集长什么样"可以先在图上看，再上真机。
 *
 * 它**不是单测**：环境变量 `DEEPSKY_PREVIEW_DIR` 未设置时直接跳过（与
 * `StarVisualPreviewTest` 同一约定）。设置后跑
 * `DEEPSKY_PREVIEW_DIR=<目录> ./gradlew :app:testDebugUnitTest --tests "*DeepSkyAtlasPreviewTest*"`。
 *
 * ## 图上是什么
 *
 * 8 列 × 4 行 = 32 格，按图集格号从左到右、从上到下排列
 * （0–7 椭圆 E0–E7，8–15 旋涡 Sa–Sm，16–23 棒旋 SBa–SBm，24 透鏡，25 不规则，
 * 26 弥散辉光，27 星团颗粒，28 行星状星云，29 HII 团块，30 超新星遗迹，31 反射星云）。
 *
 * 每格按图集的烘焙规则绘：`像素 = 色度 × 强度`；不烘色的格（26 / 27）画成灰阶。
 */
class DeepSkyAtlasPreviewTest {

    @Test
    fun `导出形态图集预览`() {
        val outputDir = System.getenv("DEEPSKY_PREVIEW_DIR") ?: return
        val dir = File(outputDir).apply { mkdirs() }
        val scale = 2
        val tilePx = DEEP_SKY_TILE_PX * scale
        val gap = 6
        val columns = 8
        val rows = DEEP_SKY_ATLAS_TILE_COUNT / columns
        val width = columns * tilePx + (columns + 1) * gap
        val height = rows * tilePx + (rows + 1) * gap
        val rgb = ByteArray(width * height * 3)
        // 背景用深灰而不是纯黑：格边缘的淡出区域要看得见（纯黑会把淡出吞掉）
        for (index in rgb.indices step 3) {
            rgb[index] = BACKGROUND
            rgb[index + 1] = BACKGROUND
            rgb[index + 2] = BACKGROUND
        }

        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            val column = tile % columns
            val row = tile / columns
            val originX = gap + column * (tilePx + gap)
            val originY = gap + row * (tilePx + gap)
            for (pixelY in 0 until tilePx) {
                val ny = 1f - (pixelY + 0.5f) / tilePx * 2f
                for (pixelX in 0 until tilePx) {
                    val nx = (pixelX + 0.5f) / tilePx * 2f - 1f
                    val level = deepSkyTileIntensity(tile, nx, ny)
                    val chroma = deepSkyTileChroma(tile, nx, ny)
                    val red = if (chroma == null) level else chroma.first * level
                    val green = if (chroma == null) level else chroma.second * level
                    val blue = if (chroma == null) level else chroma.third * level
                    val offset = ((originY + pixelY) * width + originX + pixelX) * 3
                    rgb[offset] = toByte(red)
                    rgb[offset + 1] = toByte(green)
                    rgb[offset + 2] = toByte(blue)
                }
            }
        }

        val target = File(dir, "deep-sky-atlas-preview.png")
        writeRgbPng(target, rgb, width, height)
        println("DEEP-SKY-PREVIEW: 已写出 ${target.absolutePath}（${width}×${height}）")
        assertTrue("预览图必须非空", target.length() > 0L)
    }

    /** 0–1 分量 → 0–255 字节。 */
    private fun toByte(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f).toInt().toByte()

    private companion object {
        /** 预览背景亮度（0–255）：深灰，让格边缘的淡出可见。 */
        const val BACKGROUND: Byte = 12
    }
}
