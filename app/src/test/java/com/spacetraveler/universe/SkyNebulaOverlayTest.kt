package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SkyNebulaOverlay] 的口径锁：星云**只由星系 id 决定**、只增不减、且有界。
 *
 * 这些用例锁的不是"好不好看"，而是需求 3b 里那条可判定的同步约定：
 * 玩家在盘内移动 / 重烘天图时星云逐像素不变（否则窗外会"云换位置"）。
 * 观感参数（峰值强度、盘面权重的具体数值）不在这里断言，改了不该红。
 */
class SkyNebulaOverlayTest {

    @Test
    fun `同一个星系id的星云网格逐像素相同_重烘不会换云`() {
        val seed = SkyNebula.seedOf("galaxy:Test-A")
        val first = SkyNebulaOverlay.gridOf(seed)
        val second = SkyNebulaOverlay.gridOf(seed)
        assertEquals("网格尺寸", first.size, second.size)
        assertTrue("重烘必须是同一张网格", first.red.contentEquals(second.red))
        assertTrue("重烘必须是同一张网格", first.green.contentEquals(second.green))
        assertTrue("重烘必须是同一张网格", first.blue.contentEquals(second.blue))
    }

    @Test
    fun `不同星系id的星云网格不同_不会隔着几kpc看到同一条云`() {
        val a = SkyNebulaOverlay.gridOf(SkyNebula.seedOf("galaxy:Test-A"))
        val b = SkyNebulaOverlay.gridOf(SkyNebula.seedOf("galaxy:Test-B"))
        var differing = 0
        for (index in 0 until a.size) {
            if (a.red[index] != b.red[index] ||
                a.green[index] != b.green[index] ||
                a.blue[index] != b.blue[index]
            ) {
                differing++
            }
        }
        // 阈值取 5%：噪声是连续的，理论上几乎每个像素都不同；
        // 留出余量只是防止"两个种子恰好相邻"这类极小概率事件把测试弄红。
        assertTrue(
            "两个种子的网格应有 >5% 像素不同，实测 $differing/${a.size}",
            differing > a.size / 20,
        )
    }

    @Test
    fun `加法叠加只增不减且不溢出`() {
        val seed = SkyNebula.seedOf("galaxy:Test-A")
        val grid = SkyNebulaOverlay.gridOf(seed)
        // 64×32 覆盖足够多的方向：星云只占约四分之一天区，太小的图可能一个都采不到
        val width = 64
        val height = 32
        val black = IntArray(width * height) { 0xFF000000.toInt() }
        SkyNebulaOverlay.applyAdditive(black, width, height, grid, 1f)
        var litCount = 0
        for (pixel in black) {
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            if (red + green + blue > 0) litCount++
            assertTrue("通道不得越过 255", red <= 255 && green <= 255 && blue <= 255)
            assertEquals("alpha 必须保持不透明", 0xFF, (pixel ushr 24) and 0xFF)
        }
        assertTrue("叠加上去必须真的画出东西（实测 $litCount 个像素）", litCount > 0)

        // 全白底图：加法必须被夹住，不许回绕成黑色
        val white = IntArray(width * height) { 0xFFFFFFFF.toInt() }
        SkyNebulaOverlay.applyAdditive(white, width, height, grid, 1f)
        for (pixel in white) {
            assertEquals("白底叠加后仍是纯白", 0xFFFFFFFF.toInt(), pixel)
        }
    }

    @Test
    fun `增益为零等于完全不画`() {
        val seed = SkyNebula.seedOf("galaxy:Test-A")
        val original = IntArray(8 * 4) { index -> 0xFF000000.toInt() or (index * 7) }
        val copy = original.copyOf()
        SkyNebulaOverlay.applyAdditive(copy, 8, 4, SkyNebulaOverlay.gridOf(seed), 0f)
        assertTrue("增益 0 不许改任何一个像素", original.contentEquals(copy))
    }

    @Test
    fun `网格在银道面上比高纬浓`() {
        val grid = SkyNebulaOverlay.gridOf(SkyNebula.seedOf("galaxy:Test-A"))
        // 行中心 = v 0.5（银道面），行 0 附近 = 北极。盘面权重已烘进网格，
        // 所以同一张网格的"平均亮度"必须随纬度升高而下降。
        fun rowMean(row: Int): Double {
            var sum = 0.0
            for (column in 0 until SkyNebulaOverlay.GRID_WIDTH_PX) {
                val index = row * SkyNebulaOverlay.GRID_WIDTH_PX + column
                sum += grid.red[index] + grid.green[index] + grid.blue[index]
            }
            return sum / SkyNebulaOverlay.GRID_WIDTH_PX
        }
        val plane = rowMean(SkyNebulaOverlay.GRID_HEIGHT_PX / 2)
        val pole = rowMean(1)
        assertTrue("盘面应明显亮于高纬（盘面=$plane 高纬=$pole）", plane > pole * 2.0)
    }

    @Test
    fun `方向换算_与等距柱面一致`() {
        // u = 0.5 / v = 0.5 就是等距柱面的中心方向（+X）
        val center = SkyNebulaOverlay.directionAt(0.5f, 0.5f)
        assertEquals("中心方向 x", 1f, center[0], 1e-5f)
        assertEquals("中心方向 y", 0f, center[1], 1e-5f)
        assertEquals("中心方向 z", 0f, center[2], 1e-5f)
        // v = 0 是北极（+Z）
        val pole = SkyNebulaOverlay.directionAt(0.25f, 0f)
        assertEquals("北极方向 z", 1f, pole[2], 1e-5f)
        assertEquals("北极方向的水平分量", 0f, kotlin.math.hypot(pole[0], pole[1]), 1e-5f)
    }
}
