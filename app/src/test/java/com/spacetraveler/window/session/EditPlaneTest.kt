package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.model.*
import com.spacetraveler.window.render.*
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.*
import org.junit.Test

class EditPlaneTest {
    private val frame = PlaneFrame(Vec3.ZERO, Vec3.RIGHT, Vec3.UP, -Vec3.FORWARD, 2f, 1f)
    private val registry = PortholeRegistry()
    private val session = PortholeEditSession(registry).apply { workspaceOrigin = { frame } }
    private val shape = EllipseShape.circle(Point2(0f,0f), .15f)

    @Test fun finishedFloatingWindowNeedsRoomSurfaceForSky() {
        session.beginVirtual(shape)
        assertEquals(1, session.finishPlane())
        val real = registry.snapshot().single()
        assertFalse(real.isVirtual)
        assertNotNull(real.host?.spatialFrame)
        assertFalse(real.isAttachedToWall)
        assertFalse(real.copy(host = null).isAttachedToWall)
        assertTrue(real.copy(host = HostPlane(PlaneId(1L), 2f, 1f)).isAttachedToWall)
    }

    @Test fun leavingWorkshopKeepsRealAndNeverRestoresDrafts() {
        session.beginVirtual(shape)
        session.finishPlane()
        val real = registry.snapshot()
        repeat(3) { session.beginVirtual(shape) }
        session.discardVirtualWindows()
        assertEquals(real, registry.snapshot())
        assertNull(session.editingId)
        while (session.undo()) assertTrue(registry.snapshot().none { it.isVirtual })
        while (session.redo()) assertTrue(registry.snapshot().none { it.isVirtual })
        assertEquals(real, registry.snapshot())
    }

    @Test fun chainAndIndependentAreOneTransaction() {
        val leader = session.beginVirtual(shape)
        repeat(2) { session.beginVirtual(shape) }
        val isolated = session.beginVirtual(shape)
        session.moveWindow(isolated, Point2(.7f,0f))
        session.moveWindow(leader, Point2(.3f,0f))
        assertTrue(registry.snapshot().all { it.host?.spatialFrame?.originM == Vec3(.3f,0f,0f) })
        val before = registry.snapshot()
        assertEquals(2, session.finishPlane())
        assertNull(session.primary())
        assertTrue(registry.snapshot().all { !it.isVirtual })
        assertTrue(session.undo())
        assertEquals(before, registry.snapshot())
        assertTrue(session.redo())
        assertEquals(2, registry.snapshot().size)
    }

    @Test fun realMembersSeparateAndSupplyFinish() {
        session.beginVirtual(shape, PortholeStyle(color = FrameColor.GOLD))
        assertEquals(1, session.finishPlane())
        val real = registry.snapshot().single()
        session.beginVirtual(shape)
        val host = session.primary()!!.host!!
        val duplicate = real.copy(id = registry.allocateId(), host = null)
        registry.add(duplicate)
        assertEquals(WindowAttachResult.ATTACHED, session.attachWindowTo(real.id,host,Point2(0f,0f)))
        assertEquals(WindowAttachResult.ATTACHED, session.attachWindowTo(duplicate.id,host,Point2(0f,0f)))
        assertEquals(.1f, registry.find(duplicate.id)!!.host!!.spatialFrame!!.originM.z, .001f)
        registry.remove(duplicate.id)
        assertEquals(1, session.finishPlane())
        assertEquals(FrameColor.GOLD, registry.snapshot().single().style.color)
        val saved = PortholeRegistryCodec.encode(registry.snapshot(), registry.peekNextId())
        val loaded = PortholeRegistryCodec.decode(saved)!!.records
        assertEquals(registry.snapshot(), PortholeRegistryCodec.reconcileHosts(loaded, emptyList()))
    }

    @Test fun coincidentDraftMergesAcrossPlanesAndUndoRestoresBoth() {
        session.beginVirtual(shape)
        assertEquals(1, session.finishPlane())
        session.beginVirtual(shape)
        val before = registry.snapshot()
        assertEquals(1, session.finishPlane())
        assertFalse(registry.snapshot().single().isVirtual)
        assertTrue(session.undo())
        assertEquals(before, registry.snapshot())
        session.movePlane(frame.copy(originM = Vec3.RIGHT))
        assertEquals(1, session.finishPlane())
    }

    @Test fun frameGrabMovesLeaderAndFollowersAndReleasesGuides() {
        val leader = session.beginVirtual(shape)
        val second = session.beginVirtual(shape)
        session.moveWindow(second, Point2(.5f,0f))
        val wall = HostSurface(SurfaceKind.FRONT,frame,frame.toHostPlane(PlaneId(23)))
        val poses = mutableMapOf<Long,Vec3?>()
        val grab = com.spacetraveler.tablet.CabinPortholeGrab(registry::snapshot, { listOf(wall) }, session) {
            id, point, _ -> poses[id] = point
        }
        var walls = emptyList<HostSurface>()
        grab.showGuides = { nearby, _, _ -> walls = nearby }
        val hand = Vec3(-.20f,0f,0f)
        grab.update(hand, null, true, 0.0)
        assertEquals(leader, grab.update(hand, null, true, 3.1).grabbedPortholeId)
        val moved = hand + Vec3(0f,0f,.8f)
        grab.update(moved, null, true, 3.2)
        assertEquals(listOf(wall), walls)
        assertEquals(.8f, poses.getValue(second)!!.z, .001f)
        val far = hand + Vec3(0f,0f,1.1f)
        grab.update(far, null, true, 3.3)
        assertTrue(walls.isEmpty())
        grab.update(far, null, false, 3.4)
        assertTrue(poses.values.all { it == null })
        assertEquals(1.1f, registry.find(second)!!.host!!.spatialFrame!!.originM.z, .001f)
        assertEquals(registry.find(leader)!!.host,registry.find(second)!!.host)
    }

    @Test fun guideRadiusIncludesOneMetreAndRejectsMissingWall() {
        val wall = HostSurface(SurfaceKind.LEFT, frame, frame.toHostPlane(PlaneId(12)))
        assertTrue(wall.nearGrip(Vec3(1.8f,0f,1f)))
        assertFalse(wall.nearGrip(Vec3(0f,0f,1.001f)))
        assertFalse(wall.nearGrip(Vec3(2.9f,0f,.6f)))
        assertFalse(wall.copy(kind = SurfaceKind.FLOOR).nearGrip(Vec3.ZERO))
        val patch = wall.copy(patches = listOf(WallPatch(1.2f,1.9f,-.4f,.4f)))
        assertFalse(patch.nearGrip(Vec3.ZERO))
        assertTrue(patch.nearGrip(Vec3(1f,0f,.9f)))
    }

    @Test fun gridAndSnapRespectScannedBounds() {
        val surface = HostSurface(SurfaceKind.FRONT, frame, frame.toHostPlane(PlaneId(42)),
            listOf(WallPatch(.1f,.6f,-.5f,.5f)))
        assertNull(autoSnapTarget(Vec3.ZERO, frame.normalAxis, listOf(surface)))
        assertNotNull(autoSnapTarget(Vec3(.3f,0f,.1f), frame.normalAxis, listOf(surface)))
        val mesh = gridLines(surface)
        assertTrue(surface.sameGridAs(surface.copy(frame = frame.copy(originM = Vec3.UP))))
        assertFalse(surface.sameGridAs(surface.copy(frame = frame.copy(halfWidthM = 3f))))
        assertFalse(surface.sameGridAs(surface.copy(patches = emptyList())))
        assertTrue(mesh.isNotEmpty())
        assertTrue(mesh.flatMap { listOf(it.first,it.second,it.third) }.all { it.x in .1f.. .6f })
    }
}
