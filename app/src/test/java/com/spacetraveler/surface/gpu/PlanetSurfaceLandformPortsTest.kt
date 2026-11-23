package com.spacetraveler.surface.gpu

import com.spacetraveler.celestial.terrain.LandformKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.surface.Landforms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `landformPortsOf` 的**槽位认领锁**（P2-B5b）。
 *
 * ## 为什么要单独测这一层
 *
 * 着色器只有五个槽，每类的**盐**是写死的常量（`PS_LF_SALT_CRATER_LARGE` 等）。
 * 所以"哪条配方进哪个槽"不是按顺序塞，而是按**语义**认领：盐不符的坑会被丢进错误的晶格，
 * 结果是"看得见的坑"与"撞得到的坑"完全不是同一个（`landing-and-terrain.md` §5.5）。
 *
 * 这里钉三件事：
 *
 * 1. **认领正确**：大坑 / 中坑按盐分开，峡谷 / 火山 / 沙丘各占一槽；
 * 2. **装不下就说装不下**：第二个峡谷、未知盐的坑 ⇒ `exact = false`（GPU 判据据此退回 CPU）；
 * 3. **端口分量顺序**：`(强度, 特征尺度米, 密度)` —— 写反不会报错，只会画出乱码地形。
 */
class PlanetSurfaceLandformPortsTest {

    /** 地球半径（米）：地貌晶格尺度按它换算，固定值保证断言可复现。 */
    private val earthRadiusM = 6_371_000.0

    /** 火星半径（米）：干旱档的参照天体。 */
    private val marsRadiusM = 3_389_500.0

    @Test
    fun `空配方得到五槽全关`() {
        val ports = landformPortsOf(emptyList())
        assertFalse("空配方不能有任何活动槽", ports.anyActive)
        assertTrue("空配方是精确的（GPU 可以接管，只是没有地貌）", ports.exact)
        assertEquals(LandformSlot.NONE, ports.craterLarge)
        assertEquals(LandformSlot.NONE, ports.dune)
    }

    @Test
    fun `无大气档的坑与火山按盐认领`() {
        // 4242 的一半朝上会带火山；两种情形都必须认领正确，所以两边都断言
        val recipes = Landforms.of(SurfaceClimate.AIRLESS, false, 4242L, earthRadiusM)
        val ports = landformPortsOf(recipes)
        assertTrue("无大气档必须精确装进五槽", ports.exact)
        assertTrue("大坑槽必须有地貌", ports.craterLarge.isActive)
        assertTrue("中坑槽必须有地貌", ports.craterSmall.isActive)
        assertEquals(
            "大坑槽的特征尺度必须来自 CRATER_SALT_LARGE 那条配方",
            45_000.0,
            ports.craterLarge.featureScaleM,
            1e-9,
        )
        assertEquals(
            "中坑槽的特征尺度必须来自 CRATER_SALT_SMALL 那条配方",
            12_000.0,
            ports.craterSmall.featureScaleM,
            1e-9,
        )
        assertFalse("无大气星没有峡谷", ports.canyon.isActive)
        assertFalse("无大气星没有沙丘（没有风）", ports.dune.isActive)
        // 火山由种子决定有没有（约一半天体）：两种情形都必须与配方表一致
        val volcanoRecipe = recipes.firstOrNull { it.kind == LandformKind.VOLCANO }
        assertEquals(
            "火山槽的活动状态必须等于配方表里有没有火山",
            volcanoRecipe != null,
            ports.volcano.isActive,
        )
        if (volcanoRecipe != null) {
            assertEquals(
                "火山槽的强度必须等于配方表里的火山强度",
                volcanoRecipe.strength01,
                ports.volcano.strength01,
                0.0,
            )
        }
    }

    @Test
    fun `干旱档四类地貌各进各的槽`() {
        val recipes = Landforms.of(SurfaceClimate.ARID, true, 7L, marsRadiusM)
        val ports = landformPortsOf(recipes)
        assertTrue("干旱档必须精确装进五槽", ports.exact)
        assertTrue("必须有峡谷", ports.canyon.isActive)
        assertTrue("必须有沙丘", ports.dune.isActive)
        assertEquals(
            "峡谷的特征尺度必须来自配方（420 km）",
            420_000.0,
            ports.canyon.featureScaleM,
            1e-9,
        )
        assertEquals("沙丘的特征尺度必须来自配方（700 m）", 700.0, ports.dune.featureScaleM, 1e-9)
        assertFalse("干旱档没有火山", ports.volcano.isActive)
        // 峡谷 / 沙丘不吃密度：端口如实透传配方值（默认 1.0），着色器不读它
        assertFalse("峡谷不该被密度关掉（密度对它无意义）", ports.canyon.density01 <= 0.0)
        assertFalse("沙丘不该被密度关掉（密度对它无意义）", ports.dune.density01 <= 0.0)
    }

    @Test
    fun `第二个同类配方判为不精确`() {
        val canyon = LandformRecipe(LandformKind.CANYON, 0.20, 420_000.0)
        val ports = landformPortsOf(listOf(canyon, canyon.copy(featureScaleM = 90_000.0)))
        assertFalse("两个峡谷只有一槽 ⇒ 不精确", ports.exact)
        assertEquals("第一份仍然进槽（便于日志读数）", 420_000.0, ports.canyon.featureScaleM, 0.0)
    }

    @Test
    fun `未知盐的陨石坑判为不精确`() {
        val weird = LandformRecipe(LandformKind.CRATER_FIELD, 0.20, 45_000.0, salt = 12345L)
        val ports = landformPortsOf(listOf(weird))
        assertFalse("着色器里没有这个盐的常量 ⇒ 坑心会算到别的格子", ports.exact)
        assertFalse("这个槽必须留空（不能把未知盐当大坑）", ports.craterLarge.isActive)
    }

    @Test
    fun `同一种盐出现两次判为不精确`() {
        val large = LandformRecipe(
            LandformKind.CRATER_FIELD,
            0.20,
            45_000.0,
            salt = Landforms.CRATER_SALT_LARGE,
        )
        val ports = landformPortsOf(listOf(large, large.copy(strength01 = 0.10)))
        assertFalse("第二个大坑没有槽位", ports.exact)
    }

    @Test
    fun `端口分量按强度尺度密度顺序`() {
        val slot = LandformSlot(strength01 = 0.25, featureScaleM = 12_345.0, density01 = 0.4)
        assertEquals("x = 强度", 0.25f, slot.x, 0f)
        assertEquals("y = 特征尺度（米）", 12_345f, slot.y, 0f)
        assertEquals("z = 密度", 0.4f, slot.z, 0f)
        assertTrue("强度为正即活动", slot.isActive)
        assertFalse("强度为 0 即关闭", LandformSlot.NONE.isActive)
    }
}
