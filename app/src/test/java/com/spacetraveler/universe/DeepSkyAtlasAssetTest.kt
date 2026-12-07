package com.spacetraveler.universe

import com.spacetraveler.universe.DEEP_SKY_ATLAS_HEIGHT_PX
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DEEP_SKY_ATLAS_WIDTH_PX
import com.spacetraveler.universe.DEEP_SKY_TILE_PX
import com.spacetraveler.universe.DeepSkyAtlasFile
import com.spacetraveler.universe.DeepSkyAtlasPixels
import com.spacetraveler.universe.TILE_IRREGULAR
import com.spacetraveler.universe.adapter.DEEP_SKY_ATLAS_ASSET_PATH
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验**入库的深空形态图集**（`assets/deepsky/deep_sky_atlas.bin`）。
 *
 * ## 为什么需要它
 *
 * 这张图集是离线烘的（见 `GalaxyAtlasBakeTest`），也就是说它**不是**每次构建都会重新生成：
 * 改了 `GalaxyFactory` 的形状参数、`GalaxyBake` 的曝光、或 `GalaxyPlate` 的色调映射，
 * 图集不会自己跟着变。少了这份校验，错误会以"某些星系上屏是一个白方块"的形式
 * 只出现在头显里 —— 而模拟器的 `screencap` 抓不到空间层（KB C20）。
 *
 * 这里断言的都是**能失败的**判据：
 *
 * | 判据 | 失败意味着 |
 * | --- | --- |
 * | 文件能解码 + 尺寸 2048×64 | 忘了烘 / 格式改了没重烘 / 资产没入库（会让 UV 整行错位） |
 * | 每格峰值 ≥ [MINIMUM_TILE_PEAK] | 这一格是空的（贴图上屏等于没有天体） |
 * | 每格均值 ≥ [MINIMUM_TILE_MEAN] | 这一格几乎全黑（同上，只是没那么彻底） |
 * | 星系格均值 ≤ [MAXIMUM_GALAXY_TILE_MEAN] | ACES 并顶 / 曝光标定失效（上屏是一块白斑） |
 * | 星系格均值极差 ≤ [MAXIMUM_GALAXY_MEAN_SPREAD] 倍 | 某几格比别的亮一个档（天球上会"跳"） |
 *
 * 解码用产品同一份 [DeepSkyAtlasFile]（纯 Kotlin，无图像库依赖），
 * 所以这条校验同时也在测"运行时到底能不能读懂这个文件"。
 */
class DeepSkyAtlasAssetTest {

    @Test
    fun `入库图集能解码且尺寸正确`() {
        val pixels = readAtlas()
        assertEquals(
            "图集宽必须是 32 格 × $DEEP_SKY_TILE_PX px",
            DEEP_SKY_ATLAS_WIDTH_PX,
            pixels.width,
        )
        assertEquals("图集高必须等于格高", DEEP_SKY_ATLAS_HEIGHT_PX, pixels.height)
    }

    @Test
    fun `每格都有内容且亮度齐平`() {
        val pixels = readAtlas()
        val statistics = (0 until DEEP_SKY_ATLAS_TILE_COUNT).map { tile -> tileStatistics(pixels, tile) }
        statistics.forEachIndexed { tile, stats ->
            assertTrue(
                "格 $tile 峰值 ${stats.peak} 太低：这格是空的，上屏等于没有天体",
                stats.peak >= MINIMUM_TILE_PEAK,
            )
            assertTrue(
                "格 $tile 均值 ${"%.1f".format(stats.mean)} 太低：这格几乎全黑",
                stats.mean >= MINIMUM_TILE_MEAN,
            )
        }

        val galaxyMeans = statistics.take(TILE_IRREGULAR + 1).map { it.mean }
        val brightest = galaxyMeans.max()
        val dimmest = galaxyMeans.min()
        assertTrue(
            "星系格最亮均值 ${"%.1f".format(brightest)} 超上限：ACES 并顶了（曝光标定失效，上屏会是白斑）",
            brightest <= MAXIMUM_GALAXY_TILE_MEAN,
        )
        assertTrue(
            "星系格均值极差 ${"%.1f".format(brightest / dimmest)} 倍" +
                "（${"%.1f".format(dimmest)}–${"%.1f".format(brightest)}）过大：" +
                "天球上会有几类星系比别的亮一个档",
            brightest / dimmest <= MAXIMUM_GALAXY_MEAN_SPREAD,
        )
    }

    /** 读图集并按产品格式解码；文件缺失时给出可执行的补救命令，而不是一句 NPE。 */
    private fun readAtlas(): DeepSkyAtlasPixels {
        val file = File("src/main/assets/$DEEP_SKY_ATLAS_ASSET_PATH")
        assertTrue(
            "图集不存在：${file.absolutePath}。" +
                "按 assets/deepsky/SOURCE.md 的「重新生成」一节跑 GalaxyAtlasBakeTest",
            file.isFile,
        )
        val decoded = DeepSkyAtlasFile.decode(file.readBytes())
        assertNotNull("图集解码失败（magic / 版本 / 长度不符）：${file.absolutePath}", decoded)
        return requireNotNull(decoded)
    }

    /**
     * 统计某一格的峰值与三通道均值（0–255）。
     *
     * @param pixels 解码后的图集
     * @param tile 格号
     */
    private fun tileStatistics(pixels: DeepSkyAtlasPixels, tile: Int): TileStatistics {
        val originX = tile * DEEP_SKY_TILE_PX
        var peak = 0
        var sum = 0.0
        for (y in 0 until DEEP_SKY_TILE_PX) {
            for (x in 0 until DEEP_SKY_TILE_PX) {
                val (red, green, blue) = pixels.rgbAt(originX + x, y)
                if (red > peak) peak = red
                if (green > peak) peak = green
                if (blue > peak) peak = blue
                sum += red + green + blue
            }
        }
        return TileStatistics(peak, sum / (DEEP_SKY_TILE_PX * DEEP_SKY_TILE_PX * 3.0))
    }

    /** 一格的亮度统计。 */
    private data class TileStatistics(
        /** 最亮单通道（0–255）。 */
        val peak: Int,
        /** 三通道均值（0–255）。 */
        val mean: Double,
    )

    private companion object {
        /** 单格峰值下限：低于它说明这格几乎没有画上东西。 */
        const val MINIMUM_TILE_PEAK = 96

        /** 单格均值下限（0–255）：星系再暗，均摊下来也不该低于这个数。 */
        const val MINIMUM_TILE_MEAN = 2.0

        /**
         * 星系格均值上限（0–255）。
         *
         * 实测（2026-11-15 标定后）最亮的格约 40；60 是"明显并顶"的界线，
         * 再高就是曝光归一 / 亮度标定退化的信号。
         */
        const val MAXIMUM_GALAXY_TILE_MEAN = 60.0

        /** 星系格之间的均值极差上限（倍）。解析图集旧版是约 9 倍，烘焙版要求更齐。 */
        const val MAXIMUM_GALAXY_MEAN_SPREAD = 6.0
    }
}
