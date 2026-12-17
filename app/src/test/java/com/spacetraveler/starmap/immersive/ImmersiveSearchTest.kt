package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.GalaxyGroupRecord
import com.spacetraveler.starmap.SkyPositions
import com.spacetraveler.starmap.SkySearchIndex
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ImmersiveSearchTest {
    private val params = ImmersiveChartParams.DEFAULT
    private val catalog = ChartCatalog(
        (1000..1400).map { GalaxyGroupRecord(it, 1, ChartVector(it.toDouble(), 0.0, 0.0)) },
        intArrayOf(), intArrayOf(),
    )
    private val index = SkySearchIndex(listOf(
        SkySearchIndex.Card("solar:earth", "地球", "岩石行星", listOf("earth", "terra")),
        SkySearchIndex.Card("solar:solar-system", "太阳系", "行星系统", listOf("solar system")),
        SkySearchIndex.Card("deepsky:NGC0224", "M31 仙女座星系", "星系", listOf("M31", "andromedagalaxy", "NGC224")),
    ))

    @Test fun bilingualLookupUsesTheSameIdsEvenAwayFromHome() {
        fun first(q: String) = index.search(q, catalog, emptyList(), true).first()
        for (q in listOf("地球", "EARth", "ＥＡＲＴＨ", "Ert", "terra")) {
            val hit = first(q)
            assertEquals(q, "地球", hit.id)
            assertEquals("solar:earth", hit.card?.uid)
        }
        for (q in listOf("太阳系", "solar SYSTEM", "Sol")) assertEquals(SolarSystem.ID, first(q).id)
        for (q in listOf("仙女", "仙星系", "M 31", "Andromeda", "NGC２２４", "ngc 0224")) {
            assertEquals(q, "deepsky:NGC0224", first(q).card?.uid)
        }
        assertEquals("chart:group/1000", first("1000").id)
        assertEquals("chart:group/1000/g3", first("星系 3").id)
        assertEquals("chart:group/1000/g0/s2", first("planetary system 3").id)
        assertTrue(index.search("星系 3", catalog, emptyList(), false).isEmpty())
        assertTrue(index.search("nonsense1000", catalog, emptyList(), true).isEmpty())
        assertTrue(index.search("  ", catalog, emptyList(), true).isEmpty())
        assertTrue(index.search("1000", catalog, emptyList(), false).none { "/g" in it.id })
    }

    @Test fun wholeCatalogAndFullMemberRangeResolveWithoutDrawingEveryGroup() {
        val id = "chart:group/1245/g35/s23"
        for (q in listOf("1245 35 24", "PGC 1245 galaxy 35 system 24", "星系团 PGC 1245 · 星系 35 · 行星系 24", id)) {
            val hit = index.search(q, catalog, emptyList(), true).single()
            assertEquals(id, hit.id)
            val item = ImmersiveSearch.resolve(id, params, catalog, true)!!
            assertEquals(id, ChartFlightMap.flightId(item.structure.id))
            assertEquals("chart:group/1245/g35", ChartFlightMap.flightId(item.parent!!.id))
        }
        assertNull(ImmersiveSearch.resolve(id, params, catalog, false))
        assertTrue(index.search(id, catalog, emptyList(), false).isEmpty())
    }

    @Test fun repeatSelectionClearsOnlyTheMatchingRingEvenDuringAlignment() {
        val session = ImmersiveChartSession()
        val sol = ImmersiveSearch.resolve(SolarSystem.ID, params, catalog, true)!!
        val body = ChartFlightMap.bodyItems(sol.structure, SkySearchIndex.solarBodies, params.cubeHalfEdgeM)
            .first { it.name == "地球" }
        val earth = ImmersiveSearch.Hit(body, sol.structure)
        assertTrue(session.focusOn(earth))
        assertFalse(session.releaseSearchFocus(SolarSystem.ID))
        assertTrue(session.releaseSearchFocus(body.flightTarget!!.id))
        assertNull(session.state.selection)
        assertNull(session.state.transition)
        assertTrue(session.focusOn(sol))
        assertTrue(session.focusOn(earth))
        session.advance(2.0)
        assertFalse(session.releaseSearchFocus(SolarSystem.ID))
        assertTrue(session.releaseSearchFocus(body.flightTarget!!.id))
        assertNull(session.state.selection)
    }

    @Test fun locateFollowsDeepestLevelAndManualPanReleasesCamera() {
        val cluster = "chart:group/1014"
        val galaxy = "$cluster/g3"
        val system = "$galaxy/s2"
        val session = ImmersiveChartSession()
        val within = ChartRouteSnapshot(systemId = system, galaxyId = galaxy, clusterId = cluster,
            shipAu = Vec3(0.12f, 0.3f, 0f))
        for ((snapshot, tier) in listOf(
            within to ImmersiveTier.PLANETARY_SYSTEM,
            within.copy(systemId = null) to ImmersiveTier.GALAXY,
            within.copy(systemId = null, galaxyId = null) to ImmersiveTier.GALAXY_CLUSTER,
            within.copy(systemId = SolarSystem.ID, galaxyId = HomeGalaxy.ID, clusterId = null) to ImmersiveTier.PLANETARY_SYSTEM,
        )) {
            session.locateShip(snapshot.location(params, catalog, true)!!)
            assertEquals(tier, session.state.container!!.tier)
            assertEquals(ImmersivePhase.EXPANDED, session.state.phase)
            val marker = snapshot.ship(session.state, emptyList())!!
            if (snapshot.systemId != null) assertTrue(marker.positionM.length() > 0f)
            session.centerShip(marker.positionM)
            assertEquals(0f, (marker.positionM + session.state.panM).length(), 1e-6f)
            assertTrue(session.followingShip)
            session.dragChartBy(Vec3(0.02f, 0f, 0f))
            assertFalse(session.followingShip)
        }
    }

    @Test fun returnFromUncataloguedSystemAndVoidStillHasAnAnchor() {
        val origin = com.spacetraveler.starmap.HomeReturnTargets.estimatedOrigin("BH-Test", Vec3.FORWARD)
        val sol = com.spacetraveler.starmap.HomeReturnTargets.of(origin).last()
        assertEquals(SolarSystem.ID, sol.id)
        assertTrue(sol.distanceLightYears > 1.0)
        assertTrue(Vec3.dot(sol.direction, Vec3.FORWARD) < -0.99f)
        val snapshot = ChartRouteSnapshot(voidPosition = origin)
        val session = ImmersiveChartSession()
        session.locateShip(snapshot.location(params, catalog, true)!!)
        assertEquals(ImmersiveTier.OBSERVABLE_UNIVERSE, session.state.container?.tier)
        assertNotNull(snapshot.ship(session.state, emptyList(), catalog))
    }

    @Test fun bundledCoordinatesRoundTripThroughFlightAndChart() {
        val positions = File("src/main/assets/astronomy/positions.tsv").useLines { SkyPositions.parse(it) }
        val sky = ChartCatalog(catalog.groups, intArrayOf(), intArrayOf(), positions)
        val m31 = index.search("M31", sky, emptyList(), true).first().position!!
        assertTrue(m31.estimated)
        assertEquals(0.71232f, m31.raHours, 0.0001f)
        assertEquals(41.269f, m31.decDegrees, 0.001f)
        assertTrue(m31.distanceLy > 1e6)
        assertEquals(m31.world(), StarMapTargets.positionOf(m31.id, sky))
        assertEquals(ImmersiveTier.GALAXY, ImmersiveSearch.resolve(m31.id, params, sky, true)?.structure?.tier)
        assertSame(positions["host:11-com"], positions["exo:11-com-b"])
        assertFalse(positions["star:hyg:32263"]!!.estimated)
        assertEquals(8.6, positions["star:hyg:32263"]!!.distanceLy, 0.01)
        assertEquals("sky:cluster:abell1656", positions["cluster:abell1656"]!!.target().id)
    }
}
