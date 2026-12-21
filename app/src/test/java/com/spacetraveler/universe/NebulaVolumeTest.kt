package com.spacetraveler.universe

import com.spacetraveler.testing.writeRgbPng
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NebulaVolumeTest {
    private val band = SkyNebulaBand.GALACTIC
    private val width = SkyNebulaOverlay.GRID_WIDTH_PX
    private val height = SkyNebulaOverlay.GRID_HEIGHT_PX

    @Test
    fun `银河系及参考全景不加异星系雾层`() {
        val home = SkyNebula.seedOf(HomeGalaxy.ID)
        assertFalse(NebulaVolume.enabled(home, band))
        assertFalse(NebulaVolume.enabled(0L, band))
        assertFalse(NebulaVolume.enabled(42L, SkyNebulaBand.HOME_PANORAMA))
        assertTrue(SkyNebulaOverlay.gridOf(home, band).transmission == null)
    }

    @Test
    fun `透射率有界且极区保持原样并在经度接缝连续`() {
        val seed = SkyNebula.seedOf("chart:group/166084/g0")
        val grid = SkyNebulaOverlay.gridOf(seed, band)
        val t = requireNotNull(grid.transmission)
        assertTrue(t.all { it in 0f..1f })
        assertTrue(t.any { it < 0.9f })
        for (row in 0 until height) {
            val v = (row + 0.5f) / height
            val left = SkyNebulaOverlay.compositeArgb(0xff604020.toInt(), 0f, v, grid)
            val right = SkyNebulaOverlay.compositeArgb(0xff604020.toInt(), 1f, v, grid)
            assertEquals(left, right)
            if (row < height / 4 || row >= height * 3 / 4) {
                for (col in 0 until width) assertEquals(1f, t[row * width + col], 0f)
            }
        }
        val again = SkyNebulaOverlay.bakeGrid(seed, band, NebulaVolume.STEPS)
        assertTrue(grid.red.contentEquals(again.red))
        assertTrue(grid.green.contentEquals(again.green))
        assertTrue(grid.blue.contentEquals(again.blue))
        assertTrue(t.contentEquals(again.transmission))
    }

    @Test
    fun `异星系的可见云团与覆盖增加且保留暗空`() {
        val results = mutableListOf<String>()
        val dir = System.getenv("NEBULA_PREVIEW_DIR")?.let { File(it).apply { mkdirs() } }
        for (id in listOf(166084, 5064336, 923, 1893, 10011, 14000)) {
            val galaxy = "chart:group/$id/g0"
            val seed = SkyNebula.seedOf(galaxy)
            var oldVisible = 0
            var oldClouds = 0
            val counts = if (dir != null && id in listOf(166084, 5064336)) {
                listOf(0, 6, NebulaVolume.STEPS, 24, 48).distinct()
            } else listOf(0, NebulaVolume.STEPS)
            for (steps in counts) {
                val start = System.nanoTime()
                val grid = SkyNebulaOverlay.bakeGrid(seed, band, steps)
                val ms = (System.nanoTime() - start) / 1_000_000
                val level = FloatArray(grid.size) { i -> maxOf(grid.red[i], grid.green[i], grid.blue[i]) }
                val visible = level.count { it >= 0.04f }
                val clouds = cloudCount(level)
                results += "$id steps=$steps ms=$ms visible=$visible clouds=$clouds mean=${level.average()} peak=${level.maxOrNull()}"
                if (steps == 0) {
                    oldVisible = visible
                    oldClouds = clouds
                } else if (steps == NebulaVolume.STEPS) {
                    assertTrue("$id 云团数量 $oldClouds → $clouds", clouds > oldClouds)
                    assertTrue("$id 星云覆盖 $oldVisible → $visible", visible > oldVisible)
                    assertTrue("$id 保留暗空", visible < grid.size / 16)
                    assertTrue(level.all { it.isFinite() && it in 0f..1f })
                }
                if (dir != null && id in listOf(166084, 5064336)) {
                    val order = GalaxySkyBakeOrder.entry(galaxy)
                    val pixels = renderGalaxySkyPixels(
                        InteriorSkyRadianceSource.of(galaxy, order.parameters), 2048, 1024, 128, 64, seed,
                        gridOf = { grid },
                    )
                    val rgb = ByteArray(pixels.size * 3) { i ->
                        (pixels[i / 3] ushr (16 - 8 * (i % 3))).toByte()
                    }
                    writeRgbPng(File(dir, "sky-$id-$steps.png"), rgb, 2048, 1024)
                }
            }
        }
        if (dir != null) File(dir, "volumes.txt").writeText(results.joinToString("\n"))
    }

    @Test
    fun `异星系盘面保持暗场与暖核并为星点预留亮度`() {
        val dark = NebulaVolume.diskArgb(0.05f, 1f, 1f, 1f)
        assertEquals(0xff03040a.toInt(), dark)
        var previous = 0
        for (i in 0..255) {
            val pixel = NebulaVolume.diskArgb(i / 255f, 1f, 1f, 1f)
            val r = (pixel ushr 16) and 255
            val g = (pixel ushr 8) and 255
            val b = pixel and 255
            assertEquals(255, pixel ushr 24)
            assertTrue(r + g + b >= previous)
            previous = r + g + b
            assertTrue(maxOf(r, g, b) < 155)
            if (i == 60) assertTrue(b > r && b > g)
            if (i == 255) assertTrue(r > g && g > b)
        }
    }

    @Test
    fun `同一星系云层有冷暖分区且亮边保留色彩`() {
        val grid = SkyNebulaOverlay.gridOf(SkyNebula.seedOf("chart:group/166084/g0"), band)
        var warm = 0
        var cool = 0
        var cyan = 0
        for (i in grid.red.indices) {
            val r = grid.red[i]
            val g = grid.green[i]
            val b = grid.blue[i]
            val peak = maxOf(r, g, b)
            assertTrue(peak < 0.26f)
            if (peak < 0.05f) continue
            if (r > 1.35f * b && r > 1.5f * g) warm++
            if (b > 1.35f * r && b > 1.5f * g) cool++
            if (g > 1.6f * r && g > 0.7f * b) cyan++
        }
        assertTrue("暖云=$warm 冷云=$cool 青色=$cyan", warm > 100 && cool > 100 && cyan > 20)
    }

    @Test
    fun `体积消光只衰减背景且加法网格仍按原口径合成`() {
        val empty = FloatArray(width * height)
        val medium = SkyNebulaOverlay.NebulaColorGrid(1L, empty, empty, empty, FloatArray(empty.size) { 0.5f })
        val clear = SkyNebulaOverlay.NebulaColorGrid(1L, empty, empty, empty)
        val base = 0xff804020.toInt()
        assertEquals(0xff402010.toInt(), SkyNebulaOverlay.compositeArgb(base, 0.5f, 0.5f, medium))
        assertEquals(base, SkyNebulaOverlay.compositeArgb(base, 0.5f, 0.5f, clear))
    }

    // 四邻域连通，左右边界相接。过滤不足六个采样点的孤立细丝。
    private fun cloudCount(level: FloatArray): Int {
        val pending = BooleanArray(level.size) { level[it] >= 0.04f }
        val queue = IntArray(level.size)
        var clouds = 0
        for (i in pending.indices) {
            if (!pending[i]) continue
            var read = 0
            var end = 0
            fun add(index: Int) {
                if (index in pending.indices && pending[index]) {
                    pending[index] = false
                    queue[end++] = index
                }
            }
            add(i)
            while (read < end) {
                val at = queue[read++]
                add(if (at % width == 0) at + width - 1 else at - 1)
                add(if (at % width == width - 1) at - width + 1 else at + 1)
                add(at - width)
                add(at + width)
            }
            if (end >= 6) clouds++
        }
        return clouds
    }
}
