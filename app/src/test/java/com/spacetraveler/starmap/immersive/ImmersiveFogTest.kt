package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每一层体积雾配色（需求第 3、5 条）的回归锁。
 *
 * 判据不是"颜色好不好看"，而是可断言的几条：
 * 1. 可观测宇宙的基色是紫色（蓝 > 红 > 绿）；
 * 2. 有光谱时主色向光谱靠拢 70%，没有光谱时用基色；
 * 3. 内浓外淡（中心比边缘亮），浓度在 0–1 之间；
 * 4. 越靠近地面层雾越薄。
 */
class ImmersiveFogTest {

    @Test
    fun `可观测宇宙的基色是紫色`() {
        val color = ImmersiveFog.baselineOf(ImmersiveTier.OBSERVABLE_UNIVERSE)
        assertTrue("蓝应该最大", color.blue > color.red)
        assertTrue("红应该大于绿", color.red > color.green)
    }

    @Test
    fun `没有光谱时用该层基色`() {
        val palette = ImmersiveFog.palette(ImmersiveTier.OBSERVABLE_UNIVERSE, spectrumKelvin = null)
        val baseline = ImmersiveFog.baselineOf(ImmersiveTier.OBSERVABLE_UNIVERSE)
        // inner 比基色亮、outer 比基色暗，但色相仍在同一族
        assertTrue(palette.inner.blue >= baseline.blue)
        assertTrue(palette.outer.blue <= baseline.blue)
    }

    @Test
    fun `有光谱时主色向光谱靠拢`() {
        val cool = ImmersiveFog.palette(ImmersiveTier.PLANETARY_SYSTEM, spectrumKelvin = 3000f)
        val hot = ImmersiveFog.palette(ImmersiveTier.PLANETARY_SYSTEM, spectrumKelvin = 30000f)
        // 3000 K 偏红，30000 K 偏蓝
        assertTrue(cool.inner.red / cool.inner.blue > hot.inner.red / hot.inner.blue)
    }

    @Test
    fun `内浓外淡 浓度在合法区间`() {
        for (tier in ImmersiveTier.entries) {
            val palette = ImmersiveFog.palette(tier, spectrumKelvin = null)
            assertTrue("$tier density", palette.density in 0f..1f)
            val innerLuma = palette.inner.red + palette.inner.green + palette.inner.blue
            val outerLuma = palette.outer.red + palette.outer.green + palette.outer.blue
            assertTrue("$tier 内层应比外层亮", innerLuma > outerLuma)
        }
    }

    @Test
    fun `越靠近地面层雾越薄`() {
        assertTrue(ImmersiveFog.densityOf(ImmersiveTier.OBSERVABLE_UNIVERSE) > ImmersiveFog.densityOf(ImmersiveTier.PLANETARY_SYSTEM))
        assertTrue(ImmersiveFog.densityOf(ImmersiveTier.PLANETARY_SYSTEM) > ImmersiveFog.densityOf(ImmersiveTier.CELESTIAL_BODY))
    }

    @Test
    fun `结构配色直接取结构的光谱`() {
        val structure = ImmersiveStructure(
            id = "s",
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "行星系",
            centerM = com.spacetraveler.math.Vec3.ZERO,
            radiusM = 0.05,
            spectrumKelvin = 5800f,
        )
        val fromStructure = ImmersiveFog.paletteFor(structure)
        val fromTier = ImmersiveFog.palette(ImmersiveTier.PLANETARY_SYSTEM, 5800f)
        assertEquals(fromTier, fromStructure)
    }

    @Test
    fun `颜色插值端点与控制点`() {
        val black = ImmersiveFogColor(0f, 0f, 0f)
        val white = ImmersiveFogColor(1f, 1f, 1f)
        assertEquals(black, black.lerp(white, 0f))
        assertEquals(white, black.lerp(white, 1f))
        val mid = black.lerp(white, 0.5f)
        assertEquals(0.5f, mid.red, 1e-6f)
        // 越界比例被夹住
        assertEquals(white, black.lerp(white, 2f))
        assertEquals(black, black.lerp(white, -1f))
    }

    @Test
    fun `不同层级的配色不应全部相同`() {
        val universe = ImmersiveFog.palette(ImmersiveTier.OBSERVABLE_UNIVERSE, null)
        val system = ImmersiveFog.palette(ImmersiveTier.PLANETARY_SYSTEM, null)
        assertNotEquals(universe, system)
    }
}
