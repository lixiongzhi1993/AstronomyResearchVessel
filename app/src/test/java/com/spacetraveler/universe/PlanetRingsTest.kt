package com.spacetraveler.universe

import com.spacetraveler.universe.PlanetRings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `PlanetRings` 的**有环行星映射锁**（阶段 2.4）。
 *
 * 太阳系里真实有环的行星只有土星与天王星，其余（含气巨木星、海王星）按 NASA 口径
 * 都只有微弱的尘埃环、不值得建模。这些断言锁住"哪颗有环、哪颗无环"，
 * 防止将来给程序化行星系里的随机行星也抽出一个环（那与
 * `celestial-generation-params.md` §「卫星与行星环（数据类留空位，不抽）」冲突）。
 */
class PlanetRingsTest {

    /** 有环行星名集合必须与映射一致。 */
    @Test
    fun `有环行星名与映射一致`() {
        assertEquals(setOf("土星", "天王星"), PlanetRings.ringPlanetNames)
    }

    @Test
    fun `土星和天王星有环`() {
        assertNotNull(PlanetRings.ringSystemOf("土星", seed = 42L))
        assertNotNull(PlanetRings.ringSystemOf("天王星", seed = 42L))
    }

    /** 岩质行星与气巨/冰巨（木星、海王星）都不建环。 */
    @Test
    fun `无环行星返回空`() {
        for (name in listOf("地球", "火星", "金星", "水星", "月球", "木星", "海王星")) {
            assertNull("$name 不应有环", PlanetRings.ringSystemOf(name, seed = 42L))
        }
    }

    /** 天王星环是窄暗环：半径在 NASA Uranus Fact Sheet 量级（1.65–2.03 R），纯尘埃无陨石。 */
    @Test
    fun `天王星环是窄暗尘埃环`() {
        val system = PlanetRings.ringSystemOf("天王星", seed = 42L)!!
        assertEquals(1.72, system.innerRadius, 1e-9)
        assertEquals(2.03, system.outerRadius, 1e-9)
        for (band in system.bands) {
            assertTrue("天王星环带宽度 ${band.width} 应是窄环（< 0.06 R）", band.width < 0.06)
            assertTrue("天王星环反照率 ${band.albedo} 应是暗环（< 0.3）", band.albedo < 0.3)
            assertEquals("天王星环不应有可分辨陨石", 0.0, band.asteroidDensity, 0.0)
        }
    }
}
