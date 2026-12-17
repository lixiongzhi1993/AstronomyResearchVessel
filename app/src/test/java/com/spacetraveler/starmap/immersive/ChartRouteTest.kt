package com.spacetraveler.starmap.immersive

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.*
import org.junit.Test

class ChartRouteTest {
    private val state = ImmersiveChartSession().state
    private val earth = WarpTarget("earth", "地球", WarpTargetKind.PLANET, Vec3.FORWARD, 0.1, "Sol")
    private val snapshot = ChartRouteSnapshot(systemId = "Sol", bodies = listOf(earth))
    private val body = ChartFlightMap.bodyItems(snapshot.localSystem()!!, snapshot.bodies, 0.5).single()

    @Test fun liftedHandleDoesNotChangeDefaultFlyby() {
        val handle = ImmersiveWaypointPlacement.begin(body, state.params)!!.copy(positionM = Vec3.UP)
        val stop = waypointOf(handle, body, state, "Sol")!!
        assertEquals("earth", stop.targetId)
        assertEquals("Sol", stop.systemId)
        assertNull(stop.offset)
        assertEquals(RouteAction.FLYBY, stop.action)
        val route = snapshot.copy(draft = RouteDraft(listOf(stop))).project(state, listOf(body))
        assertTrue(route.stops.single().visible)
        assertEquals(frameOf(body, state).centerM, route.stops.single().positionM)
        assertTrue(route.stops.single().canLand)
    }

    @Test fun surfaceDragStoresLandingAndFreeDragStoresRelativePoint() {
        val frame = frameOf(body, state)
        val draft = ImmersiveWaypointPlacement.begin(frame, state.params)!!
        val north = frame.centerM + Vec3.UP * frame.radiusM.toFloat()
        val snapped = ImmersiveWaypointPlacement.dragTo(draft, north, state.params, frame, frame)
        val stop = waypointOf(snapped, body, state, "Sol")!!
        assertEquals(RouteAction.LAND, stop.action)
        assertEquals(90.0, stop.latitudeDegrees, 0.00001)
        val dragged = ImmersiveWaypointPlacement.dragTo(draft, Vec3.UP * 0.15f, state.params, frame, frame)
        val free = waypointOf(dragged, body, state, "Sol")!!
        assertEquals(RouteAction.FLYBY, free.action)
        assertNotNull(free.offset)
        val live = snapshot.copy(draft = RouteDraft(listOf(stop, free)), run = RouteRunInfo(running = true, currentIndex = 1))
        val route = live.project(state, listOf(body))
        assertTrue(route.canDelete(0))
        assertFalse(route.canDelete(1))
        assertEquals(1, route.nextIndex)
        assertTrue((route.stops.last().positionM - dragged.positionM).length() < 1e-5)
        assertFalse(live.project(state, emptyList()).stops.first().visible)
    }

    @Test fun layersUseStableNavigationPaths() {
        assertEquals("chart:group/42/g2/s12", ChartFlightMap.flightId("ic:system:42:2:12"))
        assertEquals("Sol", ChartFlightMap.flightId("local/Sol"))
        assertNull(ChartFlightMap.flightId("local/Sol/body/地球"))
    }

    @Test fun remotePreviewUsesTheSystemsSkyCoordinatesForEveryBody() {
        val system = "chart:group/930/g1/s4"
        val targets = ChartFlightMap.bodies(system, Vec3.RIGHT)
        assertTrue(targets.size > 1)
        for (item in targets) {
            assertEquals(system, item.parentId)
            assertTrue(item.name, item.name.contains(VirtualDesignation.coordinateOf(Vec3.RIGHT)))
        }
    }

    @Test fun clippedLinksAndPickingUseTheSameCube() {
        val origin = Vec3(0f, 0f, 1f)
        val clipped = ImmersiveGeometry.clipSegment(origin, -origin, 1.0)!!
        assertEquals(0.5f, clipped.first.z, 0.0001f)
        assertEquals(-0.5f, clipped.second.z, 0.0001f)
        assertNull(ImmersiveGeometry.clipSegment(origin, origin + Vec3.UP, 1.0))
        assertEquals(0.2f, dragPoint(ImmersivePickRay(origin, Vec3.FORWARD), Vec3.ZERO, 0.2)!!.z, 0.0001f)
        assertNull(dragPoint(ImmersivePickRay(origin, origin), Vec3.ZERO, 0.2))
    }

    @Test fun lastPageOnlyExposesExistingStops() {
        val regions = ImmersiveHudLayout.routeRegions(ImmersiveHudLayout.Context(firstStop = 5, stopCount = 7))
        val indices = regions.mapNotNull { (it.target as? ImmersiveHudLayout.Target.Stop)?.index }
        assertEquals(listOf(5, 6), indices)
    }

    @Test fun projectionUsesTheSameScaleForShipAndPlanet() {
        val au = Vec3(2f, 0f, 0f)
        val ship = snapshot.copy(shipAu = au).ship(state, listOf(body))!!
        val expected = ChartFlightMap.mapPosition(au, 0.0, state.params.cubeHalfEdgeM)
        assertEquals(expected * state.effectivePose.layerZoom(state.params), ship.positionM)
        assertNull(ChartFlightMap.flightId("ic:system:42:2:12/body/earth"))
    }

    @Test fun previewBodySnapsAndPannedFreePointIsClippedInCubeSpace() {
        val parent = snapshot.localSystem()!!.copy(radiusM = 0.2)
        val preview = previewBodies(parent, listOf(body)).single()
        val hit = pickAttachment(ImmersivePickRay(Vec3(0f, 0f, 1f), Vec3.FORWARD), listOf(preview))!!
        val draft = ImmersiveWaypointPlacement.begin(parent, state.params)!!
        val snap = ImmersiveWaypointPlacement.dragTo(draft, hit.second, state.params, parent, hit.first)
        assertEquals(earth.id, waypointOf(snap, hit.first, state, "Sol", preview)?.targetId)
        val pan = Vec3(0.5f, 0f, 0f)
        val drag = ImmersiveWaypointPlacement.dragTo(draft, Vec3(-2f, 0f, 0f), state.params, parent, panM = pan)
        assertEquals(-state.params.cubeHalfEdgeM, (drag.positionM + pan).x.toDouble(), 1e-6)
    }
}
