package com.spacetraveler.universe

import com.spacetraveler.skin.TestPngDecoder
import com.spacetraveler.testing.writeRgbPng
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **烘**母星系档的星云叠加层：`assets/stars/nebula_home_equirect_1024.png`。
 *
 * ## 这张资产是什么
 *
 * 窗外的母星系天图是离线烘好的（`home_galaxy_equirect_*.jpg`），里面几乎没有彩色星云：
 * 2048×1024 上"饱和度 > 0.35 且亮度 > 40"的像素只占 0.03%。所以星云是**另一张**同口径的
 * 等距柱面图，运行时由 `loadHomeGalaxyPanorama` 用 `BlendMode.PLUS` 叠上去 ——
 * 叠加层可以单独重烘，底图保持"渲染原图"的身份。
 *
 * ## 为什么用 JVM 单测当烘焙入口
 *
 * 星云的颜色与形状由产品代码（[SkyNebula] / [SkyNebulaOverlay]）决定，**不能**在别处
 * 另写一份生成器：那样"窗外那片云"在母星系档与程序化档就会是两种质感，改一处参数
 * 另一处不跟着变。所以烘焙入口就是调用产品那三个纯函数，把它当夹具用。
 *
 * 不用 `javax.imageio`：Android 单测的 bootclasspath 里没有 AWT（同 `TestPngDecoder` 的说明），
 * 读写都走仓库里那两份测试专用的极简 PNG 工具。
 *
 * ## 为什么这条用例平时也必须跑
 *
 * 平时（没有 `HOME_NEBULA_BAKE=1`）它**不写文件**，只做两件事：
 *
 * 1. **对账**：按当前算法重烘一遍，与盘上那张比对 16 个抽样像素 ——
 *    改了 [SkyNebula] 的密度 / 色带 / 增益却忘了重烘，这里会红，
 *    并直接告诉你该跑哪个环境变量。没有这一步，"忘了重烘"会静默留下旧云，
 *    肉眼一整天都发现不了（旧版 `planeBias` 那次就是这样漏进仓库的）。
 * 2. **分布**：亮起来的像素必须绝大多数落在 [SkyNebulaBand.HOME_PANORAMA] 的带内 ——
 *    母星系贴图是赤道系，云若按天图 `v` 撒就会铺在没有银河带的地方。
 *
 * 重烘（**改了星云参数就必须做**）：
 *
 * ```powershell
 * $env:HOME_NEBULA_BAKE=1; .\gradlew.bat :app:testDebugUnitTest --tests "*HomeNebulaOverlayAssetTest*"
 * ```
 */
class HomeNebulaOverlayAssetTest {

    /** 叠加层分辨率：与 [SkyNebulaOverlay.GRID_WIDTH_PX] 同档，运行时双线性放大到天图。 */
    private val widthPx = 1024
    private val heightPx = 512

    @Test
    fun `叠加层必须是当前算法烘的且贴着银河带`() {
        val expected = bakePixels()
        val target = assetFile(HOME_NEBULA_OVERLAY_ASSET_PATH)
        if (System.getenv("HOME_NEBULA_BAKE") == "1") {
            target.parentFile?.mkdirs()
            writeRgbPng(target, toRgbBytes(expected), widthPx, heightPx)
            println("HOME-NEBULA: 已重烘 $target（${widthPx}x$heightPx）")
            return
        }
        assertTrue(
            "叠加层资产缺失：$target（先跑 HOME_NEBULA_BAKE=1 烘一次）",
            target.isFile,
        )
        val image = TestPngDecoder.decode(target)
        assertEquals("叠加层宽度", widthPx, image.width)
        assertEquals("叠加层高度", heightPx, image.height)

        // 抽样对账：均匀取 16 个点，任何一点不同都说明盘上的图不是这套算法烘的
        for (step in 0 until 16) {
            val column = (step * widthPx / 16 + widthPx / 32).coerceIn(0, widthPx - 1)
            val row = ((step * 7) % 16) * heightPx / 16 + heightPx / 32
            assertEquals(
                "($column,$row) 与当前算法不一致 —— 改了星云参数就必须重烘" +
                    "（HOME_NEBULA_BAKE=1，见类注释）",
                describe(expected[row * widthPx + column]),
                describe(image.at(column, row)),
            )
        }
        assertDistribution(expected)
    }

    /**
     * 亮起来的像素必须贴着银河带（[SkyNebulaBand.HOME_PANORAMA]）。
     *
     * ## 为什么按亮度加权、而不是数像素
     *
     * 高纬残量（[SkyNebulaBand] 的 6%）会把整片天都抬到 1–3 级灰度：
     * 数像素时它们与带内亮核一样是"非零"，于是天顶那些几乎看不见的斑点
     * 会把占比压到 30% 以下（2026-12-06 实测 16014/60543 = 26%，判据自己错了）。
     * 按亮度加权才是"画面上看得见的东西在哪"：带内权重 1.0 与高纬 0.06
     * 差 16 倍，正好把噪声项压下去。
     *
     * 判据：**亮度总量的 70% 以上落在纬度项 > 0.3（距盘面 ≈13° 以内）的方向**。
     * 只用 [SkyNebulaBand.latitudeWeightAtUv]（不含核球权重）：反银心一侧贴着盘面的云
     * 本来就该在带内，用合起来的权重会把它们判成"带外"。
     * 不取 100%：高纬残量（6%）本来就会漏一点，那正是高纬分子云的表达。
     */
    private fun assertDistribution(pixels: IntArray) {
        val band = SkyNebulaBand.HOME_PANORAMA
        var lit = 0
        var totalLuminance = 0.0
        var onBandLuminance = 0.0
        for (row in 0 until heightPx) {
            val v = (row + 0.5f) / heightPx
            for (column in 0 until widthPx) {
                val pixel = pixels[row * widthPx + column]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val luminance = red * 0.30 + green * 0.59 + blue * 0.11
                if (luminance >= 4.0) lit++
                totalLuminance += luminance
                if (band.latitudeWeightAtUv((column + 0.5f) / widthPx, v) > 0.3f) onBandLuminance += luminance
            }
        }
        assertTrue("叠加层必须真的画出星云（亮像素=$lit）", lit > widthPx * heightPx / 200)
        val share = onBandLuminance / totalLuminance
        assertTrue(
            "星云亮度应贴着银河带（带内 ${"%.1f".format(share * 100)}%）",
            share > 0.7,
        )
    }

    /** 按产品算法烘出叠加层像素（黑底 + 加法）。 */
    private fun bakePixels(): IntArray {
        // 离线图直接按输出像素中心采样。运行时程序星系仍走缓存网格。
        val seed = SkyNebula.seedOf(HomeGalaxy.ID)
        return IntArray(widthPx * heightPx) { index ->
            val u = (index % widthPx + 0.5f) / widthPx
            val v = (index / widthPx + 0.5f) / heightPx
            val color = SkyNebula.linearColorAtUv(u, v, seed)
            val gain = SkyNebulaBand.HOME_PANORAMA.weightAtUv(u, v) * SkyNebulaOverlay.HOME_GAIN * 255f
            val red = (color[0] * gain).toInt().coerceIn(0, 255)
            val green = (color[1] * gain).toInt().coerceIn(0, 255)
            val blue = (color[2] * gain).toInt().coerceIn(0, 255)
            (0xff shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }

    /** ARGB → RGB 字节（叠加层不需要 alpha：运行时用 `BlendMode.PLUS` 加法）。 */
    private fun toRgbBytes(pixels: IntArray): ByteArray {
        val rgb = ByteArray(pixels.size * 3)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            rgb[index * 3] = ((pixel shr 16) and 0xFF).toByte()
            rgb[index * 3 + 1] = ((pixel shr 8) and 0xFF).toByte()
            rgb[index * 3 + 2] = (pixel and 0xFF).toByte()
        }
        return rgb
    }

    /** 像素的可读形式（失败信息里要能直接看出是哪一路色差）。 */
    private fun describe(argb: Int): String =
        "r=${(argb shr 16) and 0xFF} g=${(argb shr 8) and 0xFF} b=${argb and 0xFF}"

    /** 资产路径：单测工作目录是 `app/`，但允许从仓库根跑。 */
    private fun assetFile(relativePath: String): File {
        val candidates = listOf(File("src/main/assets/$relativePath"), File("app/src/main/assets/$relativePath"))
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }
}
