package com.spacetraveler.companion

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallPlane
import org.junit.Assert.*
import org.junit.Test

class CompanionAirspaceTest {
    private val eye = Vec3(0f, 1.55f, 0f)
    private val space = CompanionAirspace().apply { eye = this@CompanionAirspaceTest.eye }

    @Test fun escortHoldsWorldPositionAcrossHeadTurnsAndVariesItsNextHops() {
        val escort = CompanionEscort()
        val first = escort.next(.016f, eye, Vec3.FORWARD)
        assertEquals(first, escort.next(.2f, eye, Vec3.RIGHT))
        val hops = List(8) { escort.next(3f, eye, Vec3.FORWARD) }
        assertTrue(hops.any { it.x < -.2f } && hops.any { it.x > .2f })
        assertTrue(hops.maxOf { it.y } - hops.minOf { it.y } > .18f)
        assertTrue(hops.all { it.distanceTo(eye) in .38f..1.05f })
    }

    @Test fun actualTrianglesBlockDirectFlightAndPilotFliesAround() {
        val mesh = CompanionMesh(eye)
        val a = Vec3(-.3f, 0f, -1.4f)
        val b = Vec3(.6f, 0f, -1.4f)
        val c = b.copy(y = 1.95f)
        val d = a.copy(y = 1.95f)
        mesh.triangle(a, b, c)
        mesh.triangle(c, d, a)
        space.mesh = mesh
        val from = CompanionHover.parkPoint(eye, Vec3.FORWARD, Vec3.UP)
        val end = Vec3(.2f, 1.3f, -2.3f)
        assertFalse(space.clear(from, end))
        assertTrue(space.blocked(Vec3(.1f, 1.1f, -1.4f)))
        val bend = checkNotNull(space.via(from, end))
        assertTrue(space.clear(from, bend) && space.clear(bend, end))
        val pilot = CompanionPilot().apply { airspace = space }
        pilot.flyTo(end, true)
        var last = pilot.advance(0f, eye, Vec3.FORWARD)
        repeat(480) {
            last = pilot.advance(1f / 60, eye, Vec3.FORWARD)
            assertFalse(space.blocked(last.positionM))
            if (last.positionM.distanceTo(end) > .05f) assertFalse(last.settled)
        }
        assertTrue(last.settled)
        assertEquals(CompanionClip.PERCHED, last.clip)
    }

    @Test fun wallWithoutMeshAndNoFloorHaveSafeFallbacks() {
        space.room = RoomScan("scan", listOf(WallPlane(Vec3(0f, 1.5f, -1f), Vec3.FORWARD, 3f, 1.5f)))
        assertNull(space.via(Vec3(.5f, 1f, 0f), Vec3(.5f, 1f, -2f)))
        assertNotNull(CompanionRoam.flightPoint(17L, 1, eye + Vec3.RIGHT, null, space))
    }

    @Test fun roamChangesHeightAndDoesNotReturnToPreviousSpot() {
        space.room = RoomScan("scan", emptyList(), listOf(HorizontalSurface(HorizontalKind.FLOOR, Vec3.ZERO, 2f, 2f, "FLOOR")))
        var last = eye + Vec3.RIGHT
        val points = List(20) { i ->
            val next = checkNotNull(CompanionRoam.flightPoint(42, i, last, last, space))
            assertTrue(next.distanceTo(last) >= .7f)
            last = next
            next
        }
        assertTrue(points.maxOf { it.y } - points.minOf { it.y } > .6f)
    }

    @Test fun tabletPerchIsOnTopEdgeAndDisappearsWhenPacked() {
        val tablet = GrabShell.Box(Vec3(0f, 1.2f, -.75f), Vec3.RIGHT, Vec3.UP, Vec3.FORWARD, Vec3(.312f, .216f, .006f))
        space.fixtures = listOf(tablet)
        val perch = space.landingSites().single()
        assertEquals(1.416f, perch.y, .001f)
        assertTrue(perch.x in 0.15f..0.29f)
        assertFalse(space.blocked(perch))
        assertNotNull(space.via(eye + Vec3.RIGHT, perch))
        space.fixtures = emptyList()
        assertTrue(space.landingSites().isEmpty())
    }

    @Test fun tableAndDoorSupplyClearLandingPointsOnlyWhilePresent() {
        val disk = GrabShell.Cylinder(Vec3(0f, .8f, -1f), Vec3.UP, .04f, .5f)
        val beam = GrabShell.Box(Vec3(0f, 2f, -2f), Vec3.RIGHT, Vec3.UP, Vec3.FORWARD, Vec3(.45f, .06f, .05f))
        space.fixtures = listOf(GrabShell.Compound(listOf(disk)), GrabShell.Compound(listOf(beam)))
        val sites = space.landingSites()
        assertEquals(.84f, sites[0].y, .001f)
        assertEquals(-.57f, sites[0].z, .001f)
        assertEquals(2.06f, sites[1].y, .001f)
        assertTrue(sites.none(space::blocked))
        assertTrue(space.blocked(disk.centerM - Vec3.UP * .08f))
        space.eye = eye + Vec3.RIGHT
        assertTrue(space.landingSites(sites[0]).first().distanceTo(sites[0]) < .001f)
        space.fixtures = emptyList()
        assertTrue(space.landingSites().isEmpty())
    }
}
