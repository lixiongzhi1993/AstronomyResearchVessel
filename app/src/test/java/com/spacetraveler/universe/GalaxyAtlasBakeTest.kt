package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalaxyBake
import com.spacetraveler.galaxy.GalaxyPlate
import com.spacetraveler.universe.DEEP_SKY_ATLAS_HEIGHT_PX
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DEEP_SKY_ATLAS_WIDTH_PX
import com.spacetraveler.universe.DEEP_SKY_TILE_PX
import com.spacetraveler.universe.DeepSkyAtlasFile
import com.spacetraveler.universe.DeepSkyGalaxyRecipe
import com.spacetraveler.universe.adapter.DEEP_SKY_ATLAS_ASSET_NAME
import com.spacetraveler.universe.deepSkyTileChroma
import com.spacetraveler.universe.deepSkyTileIntensity
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **离线烘**深空形态图集：26 个星系格用 `GalaxyBake` 真渲染，其余 6 格仍用解析函数。
 *
 * ## 为什么是离线
 *
 * 一格 64 px（2 倍超采样 = 128² × 64 步）在 JVM 上就是几百毫秒，
 * 26 格合起来是**十几秒**；设备侧按 ART 慢 3–5 倍还要更久。
 * 图集是"所有远处星系共用的同一张贴图"，它一次生成、永不改变 ——
 * 这件事放到运行时做等于让启动卡十几秒，所以做成**构建期资产**：
 * 本测试（`DEEPSKY_BAKE_DIR` 设置时）生成 `deep_sky_atlas.png`，
 * 运行时只做一次 PNG 解码（毫秒级）。
 *
 * ## 怎么重新生成
 *
 * ```
 * $env:DEEPSKY_BAKE_DIR="E:/pico/SpaceTraveler/app/src/main/assets/deepsky"
 * .\gradlew.bat :app:testDebugUnitTest --tests "*GalaxyAtlasBakeTest*"
 * ```
 *
 * 生成的 `deep_sky_atlas.png` 也必须写进 `assets/deepsky/SOURCE.md`（谁生成、什么参数）。
 *
 * ## 为什么同一份配方要在这里和运行时都算一遍
 *
 * 图集里星系格的内容**必须**来自 `DeepSkyGalaxyRecipe.tileRecipeOf`（与贴脸模型、
 * 内部天球同一份配方）。本测试调的就是那个函数，所以"改了配方却忘了重烘图集"
 * 会在 `DeepSkyAtlasAssetTest`（尺寸与内容自检）之外，由 `GitHub diff` 直接暴露——
 * 图集 PNG 是入库资产，参数一改它不变就说明没重烘。
 */
class GalaxyAtlasBakeTest {

    @Test
    fun `离线烘焙形态图集`() {
        val outputDir = System.getenv("DEEPSKY_BAKE_DIR") ?: return
        val dir = File(outputDir).apply { mkdirs() }
        val startedAt = System.nanoTime()

        val width = DEEP_SKY_ATLAS_WIDTH_PX
        val height = DEEP_SKY_ATLAS_HEIGHT_PX
        val rgb = ByteArray(width * height * 3)
        var galaxyTiles = 0

        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            val recipe = DeepSkyGalaxyRecipe.tileRecipeOf(tile)
            if (recipe != null) {
                val baked = GalaxyBake.impostor(
                    parameters = recipe,
                    sizePixels = DEEP_SKY_TILE_PX,
                    // 2 倍超采样：贴片只有 64 px，旋臂与尘埃都落在一两个像素里，
                    // 不超采样会被硬采样成噪点（与子项目 `SkyGalaxyStamp` 同一取舍）。
                    supersample = 2,
                )
                // 亮度标定：峰值由 `GalaxyPlate.fromHdr` 归一到 255，均值却随弥散面积大幅漂移。
                // 上屏"亮多少"看的是均值 × 面积，所以对齐到原解析图集同一格的均值，
                // 天球整体曝光就不会因为换贴图而变（见 `GalaxyPlate.adjustedToMeanLevel`）。
                val calibrated = baked.plate.adjustedToMeanLevel(analyticTileMeanOf(tile))
                println(
                    "GALAXY-ATLAS: 格 $tile 已烘 ${baked.millis}ms 峰值=${calibrated.peakChannelLevel()} " +
                        "均值=${"%.1f".format(calibrated.meanChannelLevel())}" +
                        "（原解析 ${"%.1f".format(analyticTileMeanOf(tile))}）" +
                        " 覆盖=${"%.1f".format(calibrated.coverageRatio() * 100.0)}%",
                )
                writeTile(rgb, width, tile, calibrated)
                galaxyTiles++
            } else {
                writeAnalyticTile(rgb, width, tile)
            }
        }

        val target = File(dir, DEEP_SKY_ATLAS_ASSET_NAME)
        target.writeBytes(DeepSkyAtlasFile.encode(rgb, width, height))
        val seconds = (System.nanoTime() - startedAt) / 1e9
        println(
            "GALAXY-ATLAS: 已写出 ${target.absolutePath}（${width}×$height，" +
                "$galaxyTiles 个星系格，${target.length()} 字节，合计 %.1fs）".format(seconds),
        )
        assertTrue("图集文件必须非空", target.length() > 0L)
    }

    /**
     * 把一张烘好的贴片写进图集条带。
     *
     * @param rgb 目标 RGB 缓冲（行优先，宽度为图集总宽）
     * @param atlasWidth 图集宽（像素）
     * @param tile 格号
     * @param plate 烘好的贴片（边长 = [DEEP_SKY_TILE_PX]）
     */
    private fun writeTile(rgb: ByteArray, atlasWidth: Int, tile: Int, plate: GalaxyPlate) {
        require(plate.widthPx == DEEP_SKY_TILE_PX && plate.heightPx == DEEP_SKY_TILE_PX) {
            "贴片尺寸 ${plate.widthPx} 与图集格 ${DEEP_SKY_TILE_PX} 不符"
        }
        val originX = tile * DEEP_SKY_TILE_PX
        for (y in 0 until DEEP_SKY_TILE_PX) {
            for (x in 0 until DEEP_SKY_TILE_PX) {
                val pixel = plate.argbAt(x, y)
                val offset = (y * atlasWidth + originX + x) * 3
                rgb[offset] = ((pixel shr 16) and 0xFF).toByte()
                rgb[offset + 1] = ((pixel shr 8) and 0xFF).toByte()
                rgb[offset + 2] = (pixel and 0xFF).toByte()
            }
        }
    }

    /**
     * 解析图集某一格的**三通道均值**（0–255），作为烘焙格的亮度标定目标。
     *
     * 直接调运行时烘贴图用的那两个函数（[deepSkyTileIntensity] / [deepSkyTileChroma]），
     * 所以"目标亮度"永远等于"换贴图之前天上那个亮度的平均值"，两者不会各说各话。
     *
     * @param tile 格号（非星系格同样成立，用于自检）
     */
    private fun analyticTileMeanOf(tile: Int): Double {
        var sum = 0.0
        for (y in 0 until DEEP_SKY_TILE_PX) {
            val ny = 1f - (y + 0.5f) / DEEP_SKY_TILE_PX * 2f
            for (x in 0 until DEEP_SKY_TILE_PX) {
                val nx = (x + 0.5f) / DEEP_SKY_TILE_PX * 2f - 1f
                val (red, green, blue) = analyticTileChannelLevels(tile, nx, ny)
                sum += red + green + blue
            }
        }
        return sum / (DEEP_SKY_TILE_PX * DEEP_SKY_TILE_PX * 3.0)
    }

    /**
     * 解析图集某一像素的三个通道值（0–255），与 `DeepSkyAtlas.createDeepSkyAtlasTexture` 同一算式。
     *
     * @param tile 格号
     * @param nx 归一化横坐标（-1 左边缘 … +1 右边缘）
     * @param ny 归一化纵坐标（-1 下边缘 … +1 上边缘）
     */
    private fun analyticTileChannelLevels(tile: Int, nx: Float, ny: Float): Triple<Int, Int, Int> {
        val level = (deepSkyTileIntensity(tile, nx, ny) * 255f).toInt().coerceIn(0, 255)
        val chroma = deepSkyTileChroma(tile, nx, ny) ?: return Triple(level, level, level)
        return Triple(
            (chroma.first * level).toInt().coerceIn(0, 255),
            (chroma.second * level).toInt().coerceIn(0, 255),
            (chroma.third * level).toInt().coerceIn(0, 255),
        )
    }

    /**
     * 非星系格（26–31：辉光 / 星团 / 星云）仍按解析函数烘，与运行时兜底路径**逐像素一致**。
     *
     * @param rgb 目标 RGB 缓冲
     * @param atlasWidth 图集宽（像素）
     * @param tile 格号（≥ [TILE_SOFT_GLOW]）
     */
    private fun writeAnalyticTile(rgb: ByteArray, atlasWidth: Int, tile: Int) {
        val originX = tile * DEEP_SKY_TILE_PX
        for (y in 0 until DEEP_SKY_TILE_PX) {
            // 位图行号向下增、`ny` 向上增，所以这里反过来算
            val ny = 1f - (y + 0.5f) / DEEP_SKY_TILE_PX * 2f
            for (x in 0 until DEEP_SKY_TILE_PX) {
                val nx = (x + 0.5f) / DEEP_SKY_TILE_PX * 2f - 1f
                val (red, green, blue) = analyticTileChannelLevels(tile, nx, ny)
                val offset = (y * atlasWidth + originX + x) * 3
                rgb[offset] = red.toByte()
                rgb[offset + 1] = green.toByte()
                rgb[offset + 2] = blue.toByte()
            }
        }
    }
}
