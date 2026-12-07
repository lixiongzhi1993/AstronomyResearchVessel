package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalaxyShape
import com.spacetraveler.universe.GalacticSkyLayout
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyModelRecipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星系 id → 配方（贴脸模型的输入）。
 *
 * 这套推导是**纯函数**：同一 id 必须永远给出同一颗星系，否则"贴脸时的模型"
 * 与"远处那片贴片"会是两颗不同的星系，而这种错误在画面上只能靠肉眼发现。
 */
class GalaxyModelRecipeTest {

    @Test
    fun `同一个 id 永远给出同一份配方`() {
        val first = GalaxyModelRecipe.of("galaxy:ahead-1")
        val second = GalaxyModelRecipe.of("galaxy:ahead-1")
        assertEquals("seed 必须稳定", first.seed, second.seed)
        assertEquals("盘半径必须稳定", first.diskRadiusKpc, second.diskRadiusKpc, 1e-9)
        assertEquals("旋臂条数必须稳定", first.armCount, second.armCount)
        assertEquals("螺距必须稳定", first.armPitchDegrees, second.armPitchDegrees, 1e-9)
    }

    @Test
    fun `不同 id 给出不同星系`() {
        // 不能"整片天空都是同一颗星系换亮度"：seed 与盘半径都应该分开
        val a = GalaxyModelRecipe.of("galaxy:ahead-1")
        val b = GalaxyModelRecipe.of("galaxy:ahead-2")
        assertNotEquals("seed 必须不同", a.seed, b.seed)
        assertTrue(
            "盘半径应有可见差异（实际 ${a.diskRadiusKpc} vs ${b.diskRadiusKpc}）",
            kotlin.math.abs(a.diskRadiusKpc - b.diskRadiusKpc) > 1e-6,
        )
    }

    @Test
    fun `形态与天球层同源`() {
        // 远处贴片（`GalacticSkyLayout`）与贴脸模型必须判成同一种形态，
        // 否则会"远处看是椭圆、贴脸变成旋涡"
        for (id in listOf("galaxy:a", "galaxy:b", "galaxy:c", "galaxy:d")) {
            val skyShowsElliptical =
                GalacticSkyLayout.morphologyOfGalaxy(id).galaxyClass == GalaxyClass.ELLIPTICAL
            val modelShape = GalaxyModelRecipe.shapeOf(id)
            assertEquals(
                "形态必须与天球层一致（$id）",
                if (skyShowsElliptical) GalaxyShape.ELLIPTICAL else GalaxyShape.MULTI_ARM_SPIRAL,
                modelShape,
            )
        }
    }

    @Test
    fun `椭圆星系没有旋臂`() {
        // 找一个椭圆 id（推导只看 id，所以扫一遍就一定能找到）
        val ellipticalId =
            (1..64).map { "galaxy:e$it" }.firstOrNull { GalaxyModelRecipe.shapeOf(it) == GalaxyShape.ELLIPTICAL }
                ?: error("64 个 id 里一个椭圆都没有，形态推导可能已经坏了")
        val parameters = GalaxyModelRecipe.of(ellipticalId)
        assertEquals("椭圆不应有旋臂", 0, parameters.armCount)
        assertEquals("没有旋臂就没有臂增益", 0.0, parameters.armBoost, 1e-9)
    }
}
