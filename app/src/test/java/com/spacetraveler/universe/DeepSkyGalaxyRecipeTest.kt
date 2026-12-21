package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalaxyShape
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DeepSkyGalaxyRecipe
import com.spacetraveler.universe.DeepSkyObject
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyMorphology
import com.spacetraveler.universe.TILE_BARRED_SPIRAL_BASE
import com.spacetraveler.universe.TILE_ELLIPTICAL_BASE
import com.spacetraveler.universe.TILE_IRREGULAR
import com.spacetraveler.universe.TILE_SOFT_GLOW
import com.spacetraveler.universe.TILE_SPIRAL_BASE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `DeepSkyGalaxyRecipe` 的验收：星表字段 → 星系配方的映射必须**可复现、可判定**。
 *
 * 断言的依据是 `DeepSkyGalaxyRecipe` 文件头的映射表（`Hubble` 形态 → `GalaxyShape`）
 * 与 `docs/design/galaxy-model-and-approach.md` §1 的"同 id 必须同星系"。
 */
class DeepSkyGalaxyRecipeTest {

    @Test
    fun `已知近邻星系按名字别名解析`() {
        assertEquals("m31", DeepSkyGalaxyRecipe.knownIdOf("M31 Andromeda Galaxy"))
        assertEquals("m31", DeepSkyGalaxyRecipe.knownIdOf("NGC 224"))
        assertEquals("m31", DeepSkyGalaxyRecipe.knownIdOf("M 31"))
        assertEquals("cena", DeepSkyGalaxyRecipe.knownIdOf("Cen A"))
        assertEquals("cena", DeepSkyGalaxyRecipe.knownIdOf("NGC 5128"))
        assertEquals("lmc", DeepSkyGalaxyRecipe.knownIdOf("LMC"))
    }

    @Test
    fun `不是已知星系的名字返回 null`() {
        assertNull(DeepSkyGalaxyRecipe.knownIdOf("NGC 9999"))
        assertNull(DeepSkyGalaxyRecipe.knownIdOf(""))
        assertNull(DeepSkyGalaxyRecipe.knownIdOf("Abell 1656"))
    }

    @Test
    fun `M31 用实测的两条主臂而不是随机条数`() {
        val recipe = DeepSkyGalaxyRecipe.recipeOf(deepSky(name = "M31 Andromeda Galaxy"))
        assertEquals("M31 的旋臂条数取自星表（2 主 + 0 次）", 2, recipe.armCount)
        assertEquals(0, recipe.secondaryArmCount)
        // 已知星系带实测二级结构：M31 有 10 kpc 环 → 特征表必须非空
        assertTrue("已知星系必须带实测宏观结构", recipe.features.isNotEmpty())
    }

    @Test
    fun `同一颗天体两次生成完全一致`() {
        val objectA = deepSky(name = "NGC 4565", morphology = GalaxyMorphology(GalaxyClass.SPIRAL, 3))
        assertEquals(
            "同 seed 必须给出同一配方",
            DeepSkyGalaxyRecipe.recipeOf(objectA),
            DeepSkyGalaxyRecipe.recipeOf(objectA),
        )
    }

    @Test
    fun `不同天体得到不同的 seed`() {
        val seeds = (0 until 200).map { index ->
            DeepSkyGalaxyRecipe.seedOf(deepSky(name = "Generic Galaxy $index"))
        }
        assertEquals("200 个不同名字不应撞 seed", 200, seeds.toSet().size)
    }

    @Test
    fun `名字大小写不影响身份`() {
        val lower = DeepSkyGalaxyRecipe.seedOf(deepSky(name = "m51 whirlpool"))
        val upper = DeepSkyGalaxyRecipe.seedOf(deepSky(name = "M51 Whirlpool"))
        assertEquals(lower, upper)
    }

    @Test
    fun `形态映射覆盖每种 Hubble 类`() {
        fun shape(classOf: GalaxyClass, stage: Int) =
            DeepSkyGalaxyRecipe.shapeOf(
                deepSky(morphology = GalaxyMorphology(galaxyClass = classOf, stage = stage)),
            )

        assertEquals(GalaxyShape.ELLIPTICAL, shape(GalaxyClass.ELLIPTICAL, 4))
        assertEquals(GalaxyShape.LENTICULAR, shape(GalaxyClass.LENTICULAR, 0))
        assertEquals(GalaxyShape.BARRED_SPIRAL, shape(GalaxyClass.BARRED_SPIRAL, 2))
        assertEquals(GalaxyShape.IRREGULAR, shape(GalaxyClass.IRREGULAR, 0))
        // 阶段码 0–2 是大设计、3–5 多臂、6–7 絮状
        assertEquals(GalaxyShape.GRAND_DESIGN_SPIRAL, shape(GalaxyClass.SPIRAL, 0))
        assertEquals(GalaxyShape.GRAND_DESIGN_SPIRAL, shape(GalaxyClass.SPIRAL, 2))
        assertEquals(GalaxyShape.MULTI_ARM_SPIRAL, shape(GalaxyClass.SPIRAL, 3))
        assertEquals(GalaxyShape.MULTI_ARM_SPIRAL, shape(GalaxyClass.SPIRAL, 5))
        assertEquals(GalaxyShape.FLOCCULENT_SPIRAL, shape(GalaxyClass.SPIRAL, 6))
        assertEquals(GalaxyShape.FLOCCULENT_SPIRAL, shape(GalaxyClass.SPIRAL, 7))
    }

    @Test
    fun `缺形态记录时按类型给最常见的样子`() {
        assertEquals(
            GalaxyShape.FLOCCULENT_SPIRAL,
            DeepSkyGalaxyRecipe.shapeOf(deepSky(type = DeepSkyType.GALAXY)),
        )
        assertEquals(
            GalaxyShape.MULTI_ARM_SPIRAL,
            DeepSkyGalaxyRecipe.shapeOf(deepSky(type = DeepSkyType.GALAXY_PAIR)),
        )
        assertEquals(
            GalaxyShape.ELLIPTICAL,
            DeepSkyGalaxyRecipe.shapeOf(deepSky(type = DeepSkyType.GALAXY_CLUSTER)),
        )
    }

    @Test
    fun `椭圆星系没有旋臂也没有尘埃`() {
        val recipe = DeepSkyGalaxyRecipe.recipeOf(
            deepSky(morphology = GalaxyMorphology(GalaxyClass.ELLIPTICAL, 3)),
        )
        assertEquals("椭圆不该有旋臂", 0, recipe.armCount)
        assertEquals("椭圆不该有尘埃带", 0.0, recipe.dustTauPerKpc, 1e-9)
    }

    @Test
    fun `角径越大配方越大`() {
        val compact = DeepSkyGalaxyRecipe.recipeOf(deepSky(name = "tile-small", majorAxisArcmin = 1f))
        val large = DeepSkyGalaxyRecipe.recipeOf(deepSky(name = "tile-large", majorAxisArcmin = 180f))
        assertTrue(
            "大角径星系的盘半径必须更大：${compact.diskRadiusKpc} vs ${large.diskRadiusKpc}",
            large.diskRadiusKpc > compact.diskRadiusKpc,
        )
    }

    @Test
    fun `图集前 26 格都能造出星系`() {
        for (tile in 0..TILE_IRREGULAR) {
            assertNotNull("格 $tile 应该有配方", DeepSkyGalaxyRecipe.tileRecipeOf(tile))
        }
        for (tile in TILE_SOFT_GLOW until DEEP_SKY_ATLAS_TILE_COUNT) {
            assertNull("格 $tile 不是星系，应返回 null", DeepSkyGalaxyRecipe.tileRecipeOf(tile))
        }
    }

    @Test
    fun `图集椭圆的阶段码就是椭率`() {
        val sphere = DeepSkyGalaxyRecipe.tileRecipeOf(TILE_ELLIPTICAL_BASE)!!
        val flat = DeepSkyGalaxyRecipe.tileRecipeOf(TILE_ELLIPTICAL_BASE + 7)!!
        assertEquals("E0 应为正圆", 1.0, sphere.bulgeFlattening, 1e-9)
        assertEquals("E7 轴比约 0.3", 0.3, flat.bulgeFlattening, 1e-9)
        assertEquals("椭圆格不该有旋臂", 0, flat.armCount)
    }

    @Test
    fun `图集旋涡行的螺距由紧到松`() {
        val pitches = (0..7).map {
            DeepSkyGalaxyRecipe.tileRecipeOf(TILE_SPIRAL_BASE + it)!!.armPitchDegrees
        }
        pitches.zipWithNext().forEach { (tight, loose) ->
            assertTrue("螺距必须单调变松：$pitches", loose > tight)
        }
        val barred = (0..7).map {
            DeepSkyGalaxyRecipe.tileRecipeOf(TILE_BARRED_SPIRAL_BASE + it)!!.armPitchDegrees
        }
        barred.zipWithNext().forEach { (tight, loose) ->
            assertTrue("棒旋螺距必须单调变松：$barred", loose > tight)
        }
    }

    @Test
    fun `图集格的配方可复现`() {
        assertEquals(
            DeepSkyGalaxyRecipe.tileRecipeOf(TILE_SPIRAL_BASE + 4),
            DeepSkyGalaxyRecipe.tileRecipeOf(TILE_SPIRAL_BASE + 4),
        )
    }

    @Test
    fun `各类天体都能造出合法配方`() {
        val samples = buildList {
            DeepSkyType.entries.forEachIndexed { index, type ->
                add(deepSky(name = "sample-$index", type = type))
                GalaxyClass.entries.forEach { classOf ->
                    (0..7 step 3).forEach { stage ->
                        add(
                            deepSky(
                                name = "sample-$index-${classOf.name}-$stage",
                                type = type,
                                morphology = GalaxyMorphology(galaxyClass = classOf, stage = stage),
                            ),
                        )
                    }
                }
            }
        }
        samples.forEach { object_ ->
            // 造配方本身会跑 `GalaxyParameters.init` 的全部约束，不抛异常即通过
            val recipe = DeepSkyGalaxyRecipe.recipeOf(object_)
            assertTrue(
                "${object_.name} 的盘半径必须为正：${recipe.diskRadiusKpc}",
                recipe.diskRadiusKpc > 0.0,
            )
        }
    }

    @Test
    fun `不同星表天体得到的不是同一颗星系`() {
        val one = DeepSkyGalaxyRecipe.recipeOf(deepSky(name = "NGC 1000"))
        val other = DeepSkyGalaxyRecipe.recipeOf(deepSky(name = "NGC 1001"))
        assertNotEquals("两颗不同星系不该完全同配方", one, other)
    }

    /**
     * 造一个星表天体的测试样本。
     *
     * @param name 显示名（身份键来源）
     * @param type 类型；有形态时图集/配方按形态走，类型只影响缺形态时的推断
     * @param morphology 形态；`null` 表示星表没记录
     * @param majorAxisArcmin 长轴（角分）
     */
    private fun deepSky(
        name: String = "Test Galaxy",
        type: DeepSkyType = DeepSkyType.GALAXY,
        morphology: GalaxyMorphology? = null,
        majorAxisArcmin: Float = 60f,
    ): DeepSkyObject = DeepSkyObject(
        name = name,
        type = type,
        rightAscensionHours = 12f,
        declinationDegrees = 20f,
        magnitude = 10f,
        majorAxisArcmin = majorAxisArcmin,
        minorAxisArcmin = majorAxisArcmin * 0.6f,
        positionAngleDegrees = 30f,
        distanceLightYears = null,
        morphology = morphology,
    )
}
