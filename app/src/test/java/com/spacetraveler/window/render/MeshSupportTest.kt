package com.spacetraveler.window.render

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallPatch
import com.spacetraveler.room.WallPlane
import com.spacetraveler.room.merged
import com.spacetraveler.room.sampleTriangle
import com.spacetraveler.tablet.CabinPortholeGrab
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.session.*
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.*
import org.junit.Test

class MeshSupportTest {
    private val frame = PlaneFrame(Vec3.ZERO, Vec3.RIGHT, Vec3.UP, -Vec3.FORWARD, 2f, 1f)
    private val shape = listOf(Point2(-.5f,-.4f),Point2(.5f,-.4f),Point2(.5f,.4f),Point2(-.5f,.4f))
    private val points = listOf(Vec3(-.44f,-.3f,.04f), Vec3(.45f,.24f,-.08f), Vec3(-.42f,.32f,.12f))
    private val wall = HostSurface(SurfaceKind.FRONT, frame, frame.toHostPlane(PlaneId(1)),
        listOf(WallPatch(-.5f,-.4f,-.4f,.4f), WallPatch(.4f,.5f,-.4f,.4f)), points)

    private fun snap(vararg walls: HostSurface, outline: List<Point2> = shape, window: PlaneFrame = frame) =
        autoSnapTarget(window.originM, window.normalAxis, walls.toList(),
            footprint = SnapFootprint(window, listOf(outline)))

    @Test fun threeRoughPointsAroundALargeCentralGapAreEnough() {
        assertNull(autoSnapTarget(Vec3.ZERO, frame.normalAxis, listOf(wall)))
        val hit = requireNotNull(snap(wall))
        assertEquals(Point2(0f,0f), hit.planeAnchor)
        assertTrue(hit.meshSupported)
        assertSame(wall, hit.surface)
    }

    @Test fun repeatedCollinearOrOutsidePointsCannotUseAPatchBoundingBox() {
        val middle = wall.copy(patches = listOf(WallPatch(-1f,1f,-1f,1f)))
        assertNull(snap(middle.copy(supportPoints = points.take(2))))
        assertNull(snap(middle.copy(supportPoints = points.take(2) + points[0])))
        assertNull(snap(middle.copy(supportPoints = listOf(Vec3.ZERO,Vec3(.2f,0f,.1f),Vec3(-.1f,0f,-.1f)))))
        assertNull(snap(middle, outline = listOf(Point2(-.5f,-.4f), Point2(.5f,-.4f), Point2(0f,.4f))))
        assertNull(snap(middle.copy(supportPoints = points.take(2) + Vec3(0f,.1f,.201f))))
    }

    @Test fun fragmentedWallsCombineOnlyOnTheSameFacingSide() {
        val a = wall.copy(supportPoints = points.take(1))
        val b = wall.copy(frame = frame.copy(originM = Vec3(0f,0f,.06f)),
            hostPlane = frame.toHostPlane(PlaneId(2)), supportPoints = points.drop(1))
        assertNotNull(snap(a,b))
        assertNull(snap(a,b.copy(frame = b.frame.copy(normalAxis = Vec3.RIGHT))))
        assertNull(snap(a,b.copy(frame = b.frame.copy(normalAxis = Vec3.FORWARD))))
        assertNull(snap(a,b.copy(kind = SurfaceKind.FLOOR)))
        assertNull(snap(a,b.copy(frame = b.frame.copy(originM = Vec3.FORWARD))))
    }

    @Test fun coarseTrianglesSampleOnlyTheirInteriorAndSurviveStageMapping() {
        val samples = linkedSetOf<Vec3>()
        samples.sampleTriangle(Vec3(-1f,-1f,0f), Vec3(1f,-1f,0f), Vec3(0f,1f,0f))
        assertTrue(samples.all { it.y <= 1.001f - 2f * kotlin.math.abs(it.x) })
        assertNotNull(snap(wall.copy(supportPoints = samples.toList())))
        val plane = WallPlane(Vec3.ZERO, frame.normalAxis, 1f, 1f, supportPoints = points)
        val scan = RoomScan("test", listOf(plane, plane.copy(semantics = "DOOR(mesh)")))
            .merged().transformedPoints({ it + Vec3.UP }, { it })
        assertEquals(2, scan.walls.size)
        assertEquals(points.map { it + Vec3.UP }, scan.walls.first().supportPoints)
    }

    @Test fun narrowStripsKeepCornersAndIntermediateSupportWithoutQuadraticOversampling() {
        val strip = linkedSetOf<Vec3>()
        strip.sampleTriangle(Vec3.ZERO, Vec3.RIGHT * 5f, Vec3.UP * .01f)
        assertTrue(strip.size in 50..110)
        assertTrue(strip.contains(Vec3.UP * .01f))
        assertTrue(strip.any { it.x in 1f..2f && it.y > .002f })
    }

    @Test fun heldFrameCanUseNewGridWithoutReleaseAndRestoreAcrossMissingMiddle() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry).apply { workspaceOrigin = { frame } }
        session.beginVirtual(EllipseShape.circle(Point2(0f,0f), .15f))
        assertEquals(1, session.finishPlane())
        val grab = CabinPortholeGrab(registry::snapshot, { session.walls }, session) { _,_,_ -> }
        var green: HostSurface? = null
        grab.showGuides = { _, target, _ -> green = target }
        val hand = Vec3(-.20f,0f,0f)
        grab.update(hand, null, true, 0.0)
        assertFalse(grab.holdingWindow)
        grab.update(hand, null, true, 3.1)
        assertTrue(grab.holdingWindow)
        assertNull(green)
        val short = frame.copy(originM = Vec3(.9f,0f,0f), halfWidthM = .1f)
        val surface = HostSurface(SurfaceKind.FRONT, short, short.toHostPlane(PlaneId(4)),
            listOf(WallPatch(-1.03f,-.98f,-.12f,.12f), WallPatch(-.82f,-.77f,-.12f,.12f)),
            listOf(Vec3(-.1f,-.06f,.01f),Vec3(-.1f,.06f,0f),Vec3(.11f,0f,-.02f)))
        session.walls = listOf(surface)
        grab.update(hand, null, true, 4.1)
        assertSame(surface, green)
        assertTrue(gridLines(surface).isNotEmpty())
        grab.update(hand, null, false, 4.2)
        assertFalse(grab.holdingWindow)
        val saved = registry.snapshot()
        assertEquals(surface.hostPlane, saved.single().host)
        assertFalse(surface.hostPlane.contains(saved.single().anchor))
        val restored = restoreWindows(saved, session.walls, Vec3.ZERO, Vec3.FORWARD)
        assertEquals(saved, restored)
        assertTrue(restoreWindows(saved, emptyList(), Vec3.ZERO, Vec3.FORWARD).single().host?.spatialFrame != null)
    }

    @Test fun finishingAFreePlaneUsesSameSupportCriteria() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry).apply {
            workspaceOrigin = { frame }
            walls = listOf(wall)
        }
        session.beginVirtual(EllipseShape.circle(Point2(0f,0f), .58f))
        assertEquals(1, session.finishPlane())
        assertEquals(wall.hostPlane, registry.snapshot().single().host)
    }
}
