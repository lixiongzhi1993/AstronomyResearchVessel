package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.adapter.NearbyBodyRef
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.VirtualDesignation
import org.junit.Assert.*
import org.junit.Test

class CruiseContactCacheTest {
    private val sol = SolarSystem.SYSTEM
    private val virtual = sol.copy(id = "otherA", virtual = true)
    private val direction = Vec3.FORWARD
    private val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(sol)
    private val moons = SystemSkyFromCruise.moonsWithCentersLocalAu(sol)
    private val planetFields = mutableMapOf<Planet, TerrainHeightField>()
    private val moonFields = mutableMapOf<Pair<String, Moon>, TerrainHeightField>()
    private var requests = 0
    private val cache = CruiseContactCache(
        planetTerrain = { planet ->
            requests++
            planetFields.getOrPut(planet) {
                TerrainHeightField.flat(
                    PlanetLanding.bodyScaleOf(planet).seed,
                    PlanetLanding.profileOf(planet).surfaceRadiusM,
                )
            }
        },
        moonTerrain = { id, moon ->
            requests++
            moonFields.getOrPut(id to moon) {
                TerrainHeightField.flat(
                    PlanetLanding.bodyScaleOf(id, moon).seed,
                    PlanetLanding.profileOf(id, moon).surfaceRadiusM,
                )
            }
        },
    )

    private fun verifyAll(system: PlanetarySystem, dir: Vec3) {
        val planets = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        val entries = SystemSkyFromCruise.moonsWithCentersLocalAu(system)
        val bodies = cache.bodies(system, dir, planets, entries)
        assertTrue(entries.isNotEmpty())
        assertEquals(system.planets.size + entries.size, bodies.size)
        system.planets.forEachIndexed { index, planet ->
            val b = bodies[index]
            assertSame(planets[index], b.center)
            assertEquals(PlanetLanding.surfaceRadiusAuOf(planet), b.radiusAu, 0.0)
            assertSame(planetFields.getValue(planet), b.terrain)
            assertEquals(PlanetLanding.profileOf(planet).surfaceRadiusM, b.surfaceRadiusM, 0.0)
            assertEquals(PlanetLanding.horizonEnvelopeOf(planet), b.horizon)
            assertEquals(VirtualDesignation.planetNameOf(system, planet, index, dir), b.label)
            assertEquals(PlanetLanding.landingClassOf(planet), b.landingClass)
            assertEquals(NearbyBodyRef.Planet(index), b.ref)
        }
        entries.forEachIndexed { index, (moon, center) ->
            val b = bodies[system.planets.size + index]
            val id = system.id
            assertSame(center, b.center)
            assertEquals(PlanetLanding.surfaceRadiusAuOf(id, moon), b.radiusAu, 0.0)
            assertSame(moonFields.getValue(id to moon), b.terrain)
            assertEquals(PlanetLanding.profileOf(id, moon).surfaceRadiusM, b.surfaceRadiusM, 0.0)
            assertEquals(PlanetLanding.horizonEnvelopeOf(id, moon), b.horizon)
            assertEquals(VirtualDesignation.moonNameOf(system, moon, dir), b.label)
            assertEquals(PlanetLanding.landingClassOf(id, moon), b.landingClass)
            assertEquals(NearbyBodyRef.Moon(moon.name), b.ref)
        }
    }

    @Test fun planetsAndMoonsMatchUncachedInputsOnRealAndGeneratedSystems() {
        verifyAll(sol, direction)
        verifyAll(virtual, direction)
        verifyAll(virtual, Vec3.RIGHT)
        verifyAll(sol, direction)
    }

    @Test fun equalDirectionAcrossFramesReusesInputsUntilCleared() {
        val before = cache.bodies(sol, direction, centers, moons)
        assertEquals(before.size, requests)
        repeat(1000) { assertSame(before, cache.bodies(sol, direction.copy(), centers, moons)) }
        assertEquals(before.size, requests)
        planetFields.clear()
        moonFields.clear()
        cache.clear()
        val after = cache.bodies(sol, direction, centers, moons)
        assertEquals(before.size * 2, requests)
        assertNotSame(before, after)
        assertNotSame(before.first().terrain, after.first().terrain)
        assertNotSame(before.last().terrain, after.last().terrain)
    }

    @Test fun systemReplacementDirectionAndEachGeometrySourceInvalidateIndependently() {
        val first = cache.bodies(virtual, direction, centers, moons)
        val sameId = virtual.copy()
        val replaced = cache.bodies(sameId, direction, centers, moons)
        assertNotSame(first, replaced)
        val rotated = cache.bodies(sameId, Vec3.RIGHT, centers, moons)
        assertNotSame(replaced, rotated)
        assertNotEquals(replaced[0].label, rotated[0].label)
        val copiedCenters = ArrayList(centers)
        val newPlanets = cache.bodies(sameId, Vec3.RIGHT, copiedCenters, moons)
        assertNotSame(rotated, newPlanets)
        val newMoons = cache.bodies(sameId, Vec3.RIGHT, copiedCenters, ArrayList(moons))
        assertNotSame(newPlanets, newMoons)
        assertNotSame(first, cache.bodies(virtual, direction, centers, moons))
    }

    @Test fun truncatedCentersNullTerrainAndRepeatedMoonsRetainIterationOrder() {
        val noRock = CruiseContactCache({ null }, { id, moon ->
            TerrainHeightField.flat(PlanetLanding.bodyScaleOf(id, moon).seed, 100.0)
        })
        val moon = moons.first()
        val subset = noRock.bodies(sol, direction, centers.take(1), listOf(moon, moon))
        assertEquals(3, subset.size)
        assertEquals(NearbyBodyRef.Planet(0), subset.first().ref)
        assertNull(subset.first().terrain)
        assertSame(moon.second, subset[1].center)
        assertEquals(subset[1].ref, subset[2].ref)
        assertTrue(noRock.bodies(sol, direction, emptyList(), emptyList()).isEmpty())
    }

    @Test fun failedRebuildCannotExposePartialBodiesOrReplacePreviousFrame() {
        var fail = false
        val subject = CruiseContactCache({ null }, { id, moon ->
            check(!fail)
            TerrainHeightField.flat(PlanetLanding.bodyScaleOf(id, moon).seed, 100.0)
        })
        val before = subject.bodies(sol, direction, centers, moons)
        fail = true
        assertThrows(IllegalStateException::class.java) {
            subject.bodies(virtual, direction, centers, moons)
        }
        assertSame(before, subject.bodies(sol, direction, centers, moons))
        fail = false
        val complete = subject.bodies(virtual, direction, centers, moons)
        assertNotSame(before, complete)
        assertEquals(before.size, complete.size)
    }
}
