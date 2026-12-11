package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 大气两层交接曲线的判据（BUG-0360 的结构锁）。
 *
 * 这一层存在的唯一理由是"100 km 上下不再硬切、且这段高度上有大气"。所以只锁三件
 * 会直接让画面跳变 / 丢失的性质：
 *
 * 1. **互补**：同一高度上 `穹顶 + 光晕 = 1`（大气既不消失也不加倍）；
 * 2. **两端**：贴地只有穹顶、太空只有光晕（不会两条腿都关掉）；
 * 3. **单调**：两段都随高度单调（没有"上去又回来"的抖动）。
 *
 * **观感不在这里判**：哪一侧在画面上更好看只能靠真机截图。
 */
class AtmosphereLayerFadeTest {

    private val earthRadiusM = 6_371_000.0

    @Test
    fun `贴地只有眼心天穹_太空只有体心光晕`() {
        assertEquals("贴地（5 m）穹顶必须满强度", 1f, AtmosphereLayerFade.domeStrength01(5.0), 0f)
        assertEquals("贴地不能画体心光晕（会被地形挡住 / 只剩地平线假亮线）", 0f, AtmosphereLayerFade.limbStrength01(5.0), 0f)
        assertEquals("太空穹顶必须关", 0f, AtmosphereLayerFade.domeStrength01(400_000.0), 0f)
        assertEquals("太空光晕必须满强度", 1f, AtmosphereLayerFade.limbStrength01(400_000.0), 0f)
    }

    @Test
    fun `交叉窗口内两者之和恒为 1`() {
        var altitude = AtmosphereLayerFade.FADE_START_M
        while (altitude <= AtmosphereLayerFade.FADE_END_M) {
            val sum = AtmosphereLayerFade.domeStrength01(altitude) + AtmosphereLayerFade.limbStrength01(altitude)
            assertEquals("离地 ${altitude}m 处穹顶 + 光晕必须为 1", 1f, sum, 1e-6f)
            altitude += 1_000.0
        }
    }

    @Test
    fun `两段都随高度单调`() {
        var previousDome = Float.MAX_VALUE
        var previousLimb = -Float.MAX_VALUE
        var altitude = 0.0
        while (altitude <= 500_000.0) {
            val dome = AtmosphereLayerFade.domeStrength01(altitude)
            val limb = AtmosphereLayerFade.limbStrength01(altitude)
            assertTrue("穹顶在 ${altitude}m 处回升了（$previousDome → $dome）", dome <= previousDome + 1e-6f)
            assertTrue("光晕在 ${altitude}m 处回落了（$previousLimb → $limb）", limb >= previousLimb - 1e-6f)
            assertTrue("强度必须落在 0..1（${altitude}m: $dome / $limb）", dome in 0f..1f && limb in 0f..1f)
            previousDome = dome
            previousLimb = limb
            altitude += 500.0
        }
    }

    @Test
    fun `旧硬切高度上两层各占一半`() {
        // 100 km 是旧实现的硬切点：现在它落在交叉窗口中段，两侧都还有东西。
        val dome = AtmosphereLayerFade.domeStrength01(100_000.0)
        val limb = AtmosphereLayerFade.limbStrength01(100_000.0)
        assertTrue("100 km 处穹顶应当还剩一些（实际 $dome）", dome > 0.15f)
        assertTrue("100 km 处光晕应当已经起来（实际 $limb）", limb > 0.70f)
        assertEquals(1f, dome + limb, 1e-6f)
    }

    @Test
    fun `没有大气的天体读数固定为无`() {
        assertEquals("无", AtmosphereLayerFade.describe(5.0, hasAtmosphere = false))
        assertEquals("无", AtmosphereLayerFade.describe(400_000.0, hasAtmosphere = false))
    }

    @Test
    fun `非有限高度按关处理`() {
        assertEquals(0f, AtmosphereLayerFade.domeStrength01(Double.NaN), 0f)
        assertEquals(0f, AtmosphereLayerFade.limbStrength01(Double.NaN), 0f)
    }
}
