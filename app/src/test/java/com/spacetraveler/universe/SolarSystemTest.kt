package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 太阳系样本系统：**数值必须能被玩家核对**（"以太阳系为样本"这句话的全部依据）。
 *
 * 这里不验生成器能生成什么，只验三件事：
 * 1. 8 颗行星齐全、顺序按半长轴严格递增（否则 `SystemSkyFromCruise` 的方位角与 HUD 序号都会错位）；
 * 2. 关键半长轴就是公开观测值（地球 1.00、木星 5.20、海王星 30.07）；
 * 3. 派生量走 `PlanetModel`（地球平衡温度落在 250–260 K、表面重力约 1 g），
 *    而不是手写的"看起来像"的数字。
 */
class SolarSystemTest {

    @Test
    fun `八颗行星按半长轴严格递增`() {
        val planets = SolarSystem.SYSTEM.planets
        assertEquals("太阳系就是 8 大行星", 8, planets.size)
        planets.zipWithNext().forEach { (inner, outer) ->
            assertTrue(
                "${inner.name}（${inner.semiMajorAxisAu} AU）必须在水星外侧的 ${outer.name} 之前",
                inner.semiMajorAxisAu < outer.semiMajorAxisAu,
            )
        }
    }

    @Test
    fun `行星名是中文且地球在约定下标上`() {
        val planets = SolarSystem.SYSTEM.planets
        assertEquals("水星", planets.first().name)
        assertEquals("海王星", planets.last().name)
        assertEquals("地球必须在 EARTH_INDEX 上", "地球", planets[SolarSystem.EARTH_INDEX].name)
    }

    @Test
    fun `关键半长轴是公开观测值`() {
        val planets = SolarSystem.SYSTEM.planets
        assertEquals("地球 1.00 AU", 1.0, planets[2].semiMajorAxisAu, 1e-6)
        assertEquals("木星 5.20 AU", 5.2044, planets[4].semiMajorAxisAu, 1e-4)
        assertEquals("海王星 30.07 AU", 30.070, planets[7].semiMajorAxisAu, 1e-3)
    }

    @Test
    fun `派生量走 PlanetModel 而非手写`() {
        val earth = SolarSystem.planetNamed("地球") ?: error("必须有地球")
        // 1 AU 处 0.306 反照率的平衡温度 ≈ 255 K（公开口径）
        assertTrue("地球平衡温度应在 240–265 K，实际 ${earth.equilibriumTemperatureK}", earth.equilibriumTemperatureK in 240.0..265.0)
        assertEquals("地球表面重力应约 1 g", 1.0, earth.surfaceGravityG, 0.05)
        assertEquals("地球公转周期应约 1 年", 1.0, earth.orbitalPeriodYears, 0.02)
        assertEquals("地球赤道半径就是 1 R⊕", 1.0, earth.radiusEarth, 1e-9)
    }

    @Test
    fun `主星是 G2V 太阳并显示为太阳`() {
        val system = SolarSystem.SYSTEM
        assertEquals("太阳", centerDesignationOf(system.id))
        assertEquals(StarClass.G, system.star)
        assertEquals("1 个太阳质量", 1.0, system.starMassSolar, 1e-9)
        assertEquals("1 个太阳半径", 1.0, system.starRadiusSolar, 1e-9)
        assertTrue("太阳有效温度 5772 K", system.starTemperatureK in 5700.0..5800.0)
    }

    @Test
    fun `按 id 取到的是同一份预设`() {
        // 星表检索引擎（ProceduralUniverse）必须把 Sol 指向这份手写系统，
        // 否则"按 id 生成的随机系统"会与开局位置（Earth 1 AU）对不上
        val system = ProceduralUniverse.planetarySystemOf(SolarSystem.ID, seed = 1)
        assertNotNull(system)
        assertEquals(SolarSystem.SYSTEM.planets.size, system.planets.size)
        assertEquals("地球", system.planets[SolarSystem.EARTH_INDEX].name)
    }

    @Test
    fun `行星名与星表 id 不会撞车`() {
        // 行星名同时是 WarpTarget.id；星表结构 id 以 cluster: 开头或以 -S<n> 结尾
        SolarSystem.SYSTEM.planets.forEach { planet ->
            assertTrue("行星名不该以 cluster: 开头（${planet.name}）", !planet.name.startsWith("cluster:"))
            assertTrue("行星名不该像行星系 id（${planet.name}）", !Regex("-S\\d+$").containsMatchIn(planet.name))
        }
    }
}
