package com.spacetraveler.galaxy

// 图集格号常量住在 `universe.DeepSkyAppearance`（`internal`，同模块可见）：
// 测试要按"真实图集格"取配方，好让"图集能烘出来"这件事在这里也被覆盖。
import com.spacetraveler.universe.DeepSkyGalaxyRecipe
import com.spacetraveler.universe.TILE_BARRED_SPIRAL_BASE
import com.spacetraveler.universe.TILE_ELLIPTICAL_BASE
import com.spacetraveler.universe.TILE_IRREGULAR
import com.spacetraveler.universe.TILE_SPIRAL_BASE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `GalaxyBake` 的验收：贴片必须**确定性、非空白、遵守图集像素约定**。
 *
 * 断言依据是 `GalaxyPlate` 文件头的像素约定（alpha 255 / 最亮通道 = 255 / 圆形淡出）
 * 与 `docs/design/galaxy-model-and-approach.md` §1 的"同 id 必须同星系"。
 */
class GalaxyBakeTest {

    @Test
    fun `同配方两次烘焙逐像素相同`() {
        val recipe = tileRecipe(TILE_SPIRAL_BASE + 4)
        val first = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1)
        val second = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1)
        assertEquals("同配方必须给出同一张图", fingerprint(first.plate), fingerprint(second.plate))
    }

    @Test
    fun `贴片遵守图集像素约定`() {
        val result = GalaxyBake.impostor(tileRecipe(TILE_SPIRAL_BASE + 4), sizePixels = 32, supersample = 1)
        assertEquals(32, result.plate.widthPx)
        assertEquals(32, result.plate.heightPx)
        assertEquals("最亮通道必须归一到 255", 255, result.plate.peakChannelLevel())
        assertTrue("贴片不能是空白：覆盖 ${result.plate.coverageRatio()}", result.plate.coverageRatio() > 0.02)
        // alpha 恒为 255：材质走加法混合，黑就是"什么都不加"
        for (pixel in result.plate.argb) {
            assertEquals(0xFF, (pixel ushr 24) and 0xFF)
        }
    }

    @Test
    fun `四角被圆形淡出抹成纯黑`() {
        val plate = GalaxyBake.impostor(tileRecipe(TILE_ELLIPTICAL_BASE), sizePixels = 32, supersample = 1).plate
        listOf(0 to 0, 31 to 0, 0 to 31, 31 to 31).forEach { (x, y) ->
            assertEquals("角点 ($x,$y) 必须是黑的，否则四边形会露出硬边", 0, plate.argbAt(x, y) and 0x00FFFFFF)
        }
    }

    @Test
    fun `不同形态烘出不同的图`() {
        val sphere = GalaxyBake.impostor(tileRecipe(TILE_ELLIPTICAL_BASE), sizePixels = 32, supersample = 1)
        val spiral = GalaxyBake.impostor(tileRecipe(TILE_SPIRAL_BASE + 6), sizePixels = 32, supersample = 1)
        assertNotEquals("椭圆与旋涡不该是同一张图", fingerprint(sphere.plate), fingerprint(spiral.plate))
    }

    @Test
    fun `超采样只影响画质不影响尺寸`() {
        val recipe = tileRecipe(TILE_BARRED_SPIRAL_BASE + 3)
        val single = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1)
        val sampled = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 2)
        assertEquals(32, single.plate.widthPx)
        assertEquals(32, sampled.plate.widthPx)
        assertEquals(1, single.supersample)
        assertEquals(2, sampled.supersample)
        assertEquals("归一化之后两者峰值仍为 255", 255, sampled.plate.peakChannelLevel())
    }

    @Test
    fun `图集前 26 格都能烘出非空白贴片`() {
        var totalMilliseconds = 0L
        for (tile in 0..TILE_IRREGULAR) {
            val recipe = tileRecipe(tile)
            val result = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1)
            totalMilliseconds += result.millis
            assertEquals("格 $tile 峰值必须归一到 255", 255, result.plate.peakChannelLevel())
            assertTrue("格 $tile 不能是空白", result.plate.coverageRatio() > 0.01)
            assertTrue("格 $tile 必须有渲染统计", result.render.spriteCount >= 0)
        }
        println("GALAXY-BAKE: 26 格 32px×1 合计 ${totalMilliseconds}ms（平均 ${totalMilliseconds / 26}ms）")
    }

    @Test
    fun `轴比越扁贴片越扁`() {
        val recipe = tileRecipe(TILE_SPIRAL_BASE + 3)
        val faceOn = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1, axisRatio = 1.0).plate
        val edgeOn = GalaxyBake.impostor(recipe, sizePixels = 32, supersample = 1, axisRatio = 0.25).plate
        // 扁的贴片沿纵向的亮像素跨度必须明显更小
        assertTrue(
            "轴比 0.25 的纵向跨度必须小于正面：${verticalSpan(faceOn)} vs ${verticalSpan(edgeOn)}",
            verticalSpan(edgeOn) < verticalSpan(faceOn),
        )
    }

    /** 贴片的 FNV-1a 指纹：跨 JVM 稳定，不依赖 `hashCode` 实现。 */
    private fun fingerprint(plate: GalaxyPlate): Long {
        var hash = -3750763034362895579L
        for (pixel in plate.argb) {
            hash = (hash xor pixel.toLong()) * 1099511628211L
        }
        return hash
    }

    /**
     * 亮度超过"半个峰值"的像素在纵向上的跨度（行数）。
     *
     * @param plate 待测贴片
     */
    private fun verticalSpan(plate: GalaxyPlate): Int {
        var first = -1
        var last = -1
        for (y in 0 until plate.heightPx) {
            for (x in 0 until plate.widthPx) {
                val pixel = plate.argbAt(x, y)
                val level = maxOf((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)
                if (level > 128) {
                    if (first < 0) first = y
                    last = y
                    break
                }
            }
        }
        return if (first < 0) 0 else last - first + 1
    }

    /**
     * 取图集某一格的配方；不是星系格时直接判失败（测试只在 0–25 上调用）。
     *
     * @param tileIndex 图集格号
     */
    private fun tileRecipe(tileIndex: Int): GalaxyParameters =
        requireNotNull(com.spacetraveler.universe.DeepSkyGalaxyRecipe.tileRecipeOf(tileIndex)) {
            "格 $tileIndex 应该有星系配方"
        }
}
