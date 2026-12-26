package com.spacetraveler.universe

import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceStyle
import org.junit.Assert.*
import org.junit.Test

/** T-TEST 卫星目录、独立取种及稳定区间。 */
class MoonModelTest {
    @Test fun catalogAndPhysicalSizes() {
        val sol = SolarSystem.SYSTEM
        assertEquals(33, sol.moons.size)
        assertEquals(sol.planets.map { it.name }.toSet(), SolarMoonCatalog.byParent.keys)
        assertEquals(33, sol.moons.map { it.name }.toSet().size)
        assertEquals("月球", sol.moons.first().name)
        assertEquals(2, sol.moons.count { it.parentName == "火星" })
        assertTrue(sol.moons.none { it.parentName in listOf("水星", "金星", "谷神星") })
        assertEquals(421800.0, sol.moons.single { it.name == "木卫一" }.orbitRadiusAu * MoonModel.KM_PER_AU, 0.001)
        assertEquals(2574.76, PlanetLanding.bodyScaleOf(sol.id, sol.moons.single { it.name == "土卫六" }).radiusKm, 1e-5)
        assertTrue(sol.moons.all { it.catalog != null && it.radiusEarth < SolarSystem.planetNamed(it.parentName)!!.radiusEarth })
    }

    @Test fun observationsAreResolvedIndividually() {
        val entry = MoonData("test", "有周期", periodDays = 9.5, radiusKm = 345.0, albedo = 0.0)
        val other = MoonData("test2", "有质量", gm = 3.2, orbitKm = 456789.0, style = SurfaceStyle.V1)
        val system = SolarSystem.SYSTEM.copy(planets = listOf(SolarSystem.planetNamed("海王星")!!))
        val moons = MoonModel.forSystem(system, 0L, mapOf("海王星" to listOf(entry, other)))
        val first = moons.first()
        assertEquals(entry, first.catalog)
        assertEquals(0.0, first.albedo, 0.0)
        assertEquals(9.5, first.orbitalPeriodDays, 0.0)
        assertEquals(345.0, first.radiusEarth * 6371.0, 1e-6)
        assertTrue(first.orbitRadiusAu > 0 && first.massEarth > 0)
        assertEquals(SurfaceOrigin.INFERRED, first.surface?.origin)
        val second = moons.last()
        assertEquals(3.2, second.massEarth * 398600.436, 1e-10)
        assertEquals(456789.0, second.orbitRadiusAu * MoonModel.KM_PER_AU, 1e-6)
        assertTrue(second.orbitalPeriodDays > 0 && second.radiusEarth > 0)
        assertEquals(SurfaceStyle.V1, second.surface?.style)
        assertTrue(MoonModel.forSystem(system, 0L, mapOf("海王星" to emptyList())).isEmpty())
    }

    @Test fun repeatableMixedPopulationWithRoomForEachOrbit() {
        var empty = 0
        var multis = 0
        val styles = mutableSetOf<SurfaceStyle>()
        repeat(2048) { index ->
            val system = PlanetarySystemGenerator.generate("moon-$index", 31L)
            assertEquals(system, PlanetarySystemGenerator.generate("moon-$index", 31L))
            if (system.moons.isEmpty()) empty++
            assertEquals(system.moons.size, system.moons.distinctBy { it.name }.size)
            val reversed = MoonModel.forSystem(system.copy(planets = system.planets.reversed()), 31L)
            assertEquals(system.moons.toSet(), reversed.toSet())
            for ((name, family) in system.moons.groupBy { it.parentName }) {
                val parent = system.planets.single { it.name == name }
                if (family.size > 1) multis++
                var previous = 0.0
                for (moon in family) {
                    assertNull(moon.catalog)
                    styles += moon.surface!!.style
                    assertTrue(moon.radiusEarth > 0 && moon.radiusEarth < parent.radiusEarth)
                    assertTrue(moon.surfaceGravityG > 0 && moon.orbitalPeriodDays > 0)
                    val km = moon.orbitRadiusAu * MoonModel.KM_PER_AU
                    assertTrue(km in MoonModel.innerLimitKm(parent)..MoonModel.outerLimitKm(system, parent))
                    assertTrue(km > previous * 1.8)
                    previous = km
                }
            }
        }
        println("2048 systems: empty=$empty, multiple families=$multis, styles=$styles")
        assertTrue(empty in 1..2047 && multis > 0 && styles.size >= 4)
    }
}
