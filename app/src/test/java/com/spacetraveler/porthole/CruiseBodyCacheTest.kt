package com.spacetraveler.porthole

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.adapter.DiscCloudInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CruiseBodyCacheTest {
    private val sol = SolarSystem.SYSTEM
    private val earth = sol.planets[SolarSystem.EARTH_INDEX]
    private val source = ProxyBodySource(
        earth.name, Vec3.ZERO, 1.0, PlanetLanding.profileOf(earth),
        PlanetLanding.bodyScaleOf(earth), PlanetLanding.surfaceKindOf(earth),
    )

    @Test fun reusesSourcesButInvalidatesCloudAndLockWhenSameIdIsRebuilt() {
        var builds = 0
        var requests = 0
        val cache = CruiseBodyCache(
            { builds++; listOf(source) },
            { DiscCloudInput(builds.toLong(), 0.2) },
            { requests++; true },
        )
        cache.update(sol)
        val sources = cache.sources
        cache.updateLock(earth.name, 0)
        repeat(100) { cache.update(sol) }
        assertSame(sources, cache.sources)
        assertEquals(1, builds)
        cache.update(sol.copy())
        assertEquals(2, builds)
        assertEquals(2L, cache.earthCloud?.seed)
        cache.updateLock(earth.name, 2_000_000_000L)
        assertEquals(0, requests)
    }

    @Test fun onlyStableLocalLockPrefetchesAndBusyWorkerCanRetry() {
        var requests = 0
        val cache = CruiseBodyCache({ listOf(source) }, { null }) {
            assertSame(source.body, it)
            ++requests >= 2
        }
        cache.update(sol)
        cache.updateLock("unknown", 0)
        cache.updateLock("unknown", 1_000_000_000L)
        cache.updateLock(earth.name, 2_000_000_000L)
        cache.updateLock(null, 2_900_000_000L)
        cache.updateLock(earth.name, 3_000_000_000L)
        cache.updateLock(earth.name, 3_999_999_999L)
        assertEquals(0, requests)
        cache.updateLock(earth.name, 4_000_000_000L)
        assertEquals(1, requests)
        repeat(100) { cache.updateLock(earth.name, 4_000_000_001L + it) }
        assertEquals(2, requests)
    }

    @Test fun nearbyPrefetchYieldsToLockRetriesAndResetsWithSystem() {
        var requests = 0
        val cache = CruiseBodyCache({ listOf(source) }, { null }) { ++requests > 1 }
        cache.update(sol)
        cache.updateLock("other", 0)
        cache.warmNearby(earth.name)
        assertEquals(0, requests)
        cache.updateLock(null, 1)
        repeat(10) { cache.warmNearby(earth.name) }
        assertEquals(2, requests)
        cache.update(sol.copy())
        cache.warmNearby(earth.name)
        assertEquals(3, requests)
    }
}
