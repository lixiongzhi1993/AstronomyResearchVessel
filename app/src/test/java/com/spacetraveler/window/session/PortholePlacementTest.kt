package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.*
import com.spacetraveler.window.render.*
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonArea
import org.junit.Assert.*
import org.junit.Test

class PortholePlacementTest {
    private val eye = Vec3(0f, 1.5f, 0f)
    private val frame = PlaneFrame(Vec3(0f, 1.5f, -2f), Vec3.RIGHT, Vec3.UP, -Vec3.FORWARD, 2f, 1.5f)
    private val wall = HostSurface(SurfaceKind.FRONT, frame, frame.toHostPlane(PlaneId(7)))
    private val center = Point2(0f, 0f)
    private val outline = listOf(Point2(-.3f,-.3f),Point2(.3f,-.3f),Point2(.3f,.3f),Point2(-.3f,.3f))
    private fun window(id: Long) = PortholeRecord(id, PortholeState.REAL, emptyList(), outline,
        PortholeStyle(color = FrameColor.GOLD), wall.hostPlane, center, autoInstalled = true)
    private fun position(record: PortholeRecord) =
        record.host!!.frameOn(listOf(wall))!!.toWorld(record.anchor)

    @Test fun recoveredRoomBindsOneLegacyWallButNeverStealsGlassOrGuessesBetweenWalls() {
        val original = window(1).copy(host = HostPlane(PlaneId(15935064), 3.265f, 1.70f))
        val live = frame.copy(halfWidthM = 3.275f, halfHeightM = 1.605f)
        val front = HostSurface(SurfaceKind.FRONT, live, live.toHostPlane(PlaneId(15702502)))
        val glass = window(3).floating(inFrontOfViewer(eye, Vec3.FORWARD, .6f))
        val snapshot = PortholeSnapshot(listOf(original, glass), 4)
        fun restore(vararg surfaces: HostSurface) = PortholeEditSession(PortholeRegistry()).apply {
            walls = surfaces.toList()
        }.restoreLayout(snapshot, eye, Vec3.RIGHT, verifiedEmulatorRoom = true)
        val result = restore(front)
        assertEquals(front.hostPlane, result.first().host)
        assertEquals(glass, result.last())
        val another = front.copy(hostPlane = live.toHostPlane(PlaneId(999)))
        assertFalse(restore(front, another).first().isAttachedToWall)
    }

    @Test fun mountedPoseSurvivesRekeyAndRepeatedSavesWithoutChangingLocalCoordinates() {
        val saved = window(1).copy(host = wall.hostPlane.copy(mountedFrame = frame))
        val changed = frame.copy(originM = frame.originM + Vec3(.05f, -.09f, -.10f))
        val other = HostSurface(SurfaceKind.FRONT, changed, changed.toHostPlane(PlaneId(42)))
        var snapshot = PortholeSnapshot(listOf(saved), 2)
        repeat(10) {
            val session = PortholeEditSession(PortholeRegistry()).apply { walls = listOf(other) }
            val record = session.restoreLayout(snapshot, eye, Vec3.RIGHT, true).single()
            assertEquals(other.planeId, record.host?.planeId)
            assertEquals(frame, session.framesByPlane[other.planeId])
            assertEquals(saved.outline, record.outline)
            val written = PortholeRegistryCodec.encode(session.recordsForSave(rememberWalls = true), 2)
            snapshot = checkNotNull(PortholeRegistryCodec.decode(written))
            assertEquals(frame, snapshot.records.single().host?.mountedFrame)
        }
        val far = changed.copy(originM = changed.originM + Vec3.RIGHT)
        val unrelated = other.copy(frame = far, hostPlane = far.toHostPlane(PlaneId(43)))
        assertEquals(saved, recoverMountedWalls(listOf(saved), listOf(unrelated)).records.single())
    }

    @Test fun refittedEmulatorWallNeedsThreeMeasuredPointsInTheSavedWindow() {
        // 同一房间两次拟合的中心深度相差 28 cm。只有原轮廓附近的实测点可以补证。
        val original = window(1).copy(host = wall.hostPlane.copy(mountedFrame = frame))
        val glass = window(3).floating(inFrontOfViewer(eye, Vec3.FORWARD, .58f))
        val snapshot = PortholeSnapshot(listOf(original, glass), 4)
        val rekeyed = frame.copy(originM = frame.originM + frame.normalAxis * .28f)
        val points = outline.take(3).map { frame.toWorld(it, .16f) }
        val live = HostSurface(SurfaceKind.FRONT, rekeyed, rekeyed.toHostPlane(PlaneId(42)), supportPoints = points)
        fun restore(vararg surfaces: HostSurface, verified: Boolean = true): List<PortholeRecord> {
            val session = PortholeEditSession(PortholeRegistry()).apply { walls = surfaces.toList() }
            val records = session.restoreLayout(snapshot, eye, Vec3.FORWARD, verified)
            assertEquals(glass, records.last())
            if (records.first().isAttachedToWall) {
                assertEquals(frame, session.framesByPlane[PlaneId(42)])
                assertEquals(original.outline, records.first().outline)
            } else {
                assertEquals(original, session.recordsForSave(true).first())
            }
            return records
        }
        assertEquals(PlaneId(42), restore(live).first().host?.planeId)
        assertFalse(restore(live, verified = false).first().isAttachedToWall)
        assertFalse(restore(live.copy(supportPoints = emptyList())).first().isAttachedToWall)
        assertFalse(restore(live.copy(supportPoints = points.take(2))).first().isAttachedToWall)
        val line = (-1..1).map { frame.toWorld(Point2(it * .1f, 0f), .16f) }
        assertFalse(restore(live.copy(supportPoints = line)).first().isAttachedToWall)
        val otherSide = points.map { it + frame.normalAxis * .05f }
        assertFalse(restore(live.copy(supportPoints = otherSide)).first().isAttachedToWall)
        assertFalse(restore(live.copy(supportPoints = points.map { it + Vec3.RIGHT })).first().isAttachedToWall)
        assertFalse(restore(live, live.copy(hostPlane = rekeyed.toHostPlane(PlaneId(43)))).first().isAttachedToWall)
    }

    @Test fun tiltedFrontWallRetainsOriginalAxesOnlyWithLocalSupport() {
        // StRCBUpgrade 的 #15888935 / #15935064 记录，方向按日志重建，采样点在下方单独构造。
        fun front(origin: Vec3, n: Vec3, width: Float): PlaneFrame {
            val normal = n.normalized()
            val right = Vec3.cross(Vec3.UP, normal).normalized()
            return PlaneFrame(origin, right, Vec3.cross(normal, right), normal, width, 1.7f)
        }
        val a = front(Vec3(.02f, 2.01f, -4.74f), Vec3(.06f, .08f, 1f), 3.27f)
        val b = front(Vec3(.03f, 2.02f, -4.46f), Vec3(.08f, -.06f, 1f), 3.265f)
        val anchor = Point2(-.019f, -.357f)
        val stored = window(1).copy(
            host = a.toHostPlane(PlaneId(15888935)).copy(mountedFrame = a),
            anchor = anchor, outline = outline.map { it + anchor },
        )
        val fit = HostSurface(SurfaceKind.FRONT, b, b.toHostPlane(PlaneId(15935064)))
        assertTrue(kotlin.math.abs(Vec3.dot(a.toWorld(anchor) - b.originM, b.normalAxis)) > WALL_SNAP_MAX_DISTANCE_M)
        val points = listOf(Point2(-.2f, -.4f), Point2(.12f, -.28f), Point2(.07f, -.53f)).map { a.toWorld(it, .18f) }
        fun restored(surface: HostSurface) = recoverMountedWalls(listOf(stored), listOf(surface)).records.single()
        assertEquals(stored, restored(fit))
        val recovery = recoverMountedWalls(listOf(stored), listOf(fit.copy(supportPoints = points)))
        val actual = recovery.records.single()
        assertEquals(fit.planeId, actual.host?.planeId)
        assertEquals(a, recovery.surfaces.single().frame)
        assertEquals(stored.outline, actual.outline)
        assertEquals(anchor, actual.anchor)
        assertEquals(stored, restored(fit.copy(supportPoints = points.map { it + a.normalAxis * .04f })))
    }

    @Test fun missingWallWithIdenticalSizeNeverClaimsFloatingViewport() {
        val other = wall.copy(hostPlane = frame.toHostPlane(PlaneId(42)))
        for (surfaces in listOf(listOf(other), emptyList())) {
            val saved = window(7).copy(anchor = Point2(1f, 0f), outline = outline.map { it + Point2(1f, 0f) })
            val restored = restoreWindows(listOf(saved), surfaces, eye, Vec3.RIGHT).single()
            val p = position(restored)
            assertFalse(restored.isAttachedToWall)
            assertTrue(restored.autoInstalled)
            assertEquals(.85f, p.x, .001f)
            assertEquals(0f, p.z, .001f)
            assertEquals(.36f, polygonArea(restored.outline), .001f)
        }
    }

    @Test fun pendingWindowKeepsOriginalWallUntilManualPlacement() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val saved = PortholeSnapshot(listOf(window(1)), 2L)
        val first = session.restoreLayout(saved, eye, Vec3.RIGHT).single()
        assertFalse(first.isAttachedToWall)
        assertEquals(saved.records, session.recordsForSave())
        session.walls = listOf(wall)
        assertFalse(registry.find(1)!!.isAttachedToWall)
        assertTrue(session.restoreLayout(saved, eye, Vec3.RIGHT).single().isAttachedToWall)
        session.walls = emptyList()
        session.restoreLayout(saved, eye, Vec3.FORWARD)
        session.placeFloating(1, frame)
        assertEquals(frame, session.recordsForSave().single().host?.spatialFrame)
    }

    @Test fun floatingGlassCanBePickedUpAtCenterWithoutReachingFrame() {
        val restored = restoreWindows(listOf(window(1)), emptyList(), eye, Vec3.FORWARD)
        val hit = requireNotNull(wallPortholeAtGaze(restored, emptyList(), eye, Vec3.FORWARD))
        assertEquals(1L, hit.id)
        assertFalse(hit.glass)
    }

    @Test fun snappingUnionPreservesRotationInWallPlane() {
        val turned = frame.copy(rightAxis = Vec3.UP, upAxis = -Vec3.RIGHT)
        val result = window(1).floating(turned).snapAfterUnion(listOf(wall))
        assertTrue(result.isAttachedToWall)
        assertEquals(Point2(.3f, -.3f), result.outline.first())
        assertEquals(.36f, polygonArea(result.outline), .001f)
    }

    @Test fun threeOverlappingWindowsStackInNumericOrderWithoutDrift() {
        val restored = restoreWindows(listOf(window(5), window(2), window(3)), listOf(wall), eye, Vec3.FORWARD)
        val sorted = restored.sortedBy { it.id }
        assertTrue(sorted.first().isAttachedToWall)
        sorted.forEachIndexed { i, record -> assertEquals(-2f + i * .1f, position(record).z, .0001f) }
        assertEquals(restored, restoreWindows(restored, listOf(wall), eye, Vec3.FORWARD))
    }

    @Test fun olderWindowMovesAndPushesNewerAlongNormalTowardViewer() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry).apply {
            walls = listOf(wall)
            viewerEye = { Vec3(0f, 1f, -4f) }
        }
        registry.add(window(6))
        registry.add(window(2).copy(host = null))
        assertEquals(WindowAttachResult.ATTACHED, session.attachWindowTo(2, wall.hostPlane, center))
        assertEquals(-2.1f, position(registry.find(6)!!).z, .001f)
        assertTrue(registry.find(2)!!.isAttachedToWall)
        assertTrue(session.undo())
        assertTrue(registry.find(6)!!.isAttachedToWall)
        assertNull(registry.find(2)!!.host)
    }

    @Test fun disappearancePreservesPortalButRemovesSnapTarget() {
        val registry = PortholeRegistry()
        registry.add(window(1))
        val session = PortholeEditSession(registry)
        session.walls = listOf(wall)
        session.walls = emptyList()
        assertTrue(registry.snapshot().single().isAttachedToWall)
        assertEquals(frame, session.framesByPlane[wall.planeId])
        assertNull(autoSnapTarget(frame.originM, frame.normalAxis, session.walls))
        assertTrue(session.detachWindow(1))
        assertFalse(registry.snapshot().single().isAttachedToWall)
    }

    @Test fun offsetWorkspaceMergesRealOutlineThenSnapsByNewCentroidInOneUndo() {
        val registry = PortholeRegistry()
        registry.add(window(1))
        val session = PortholeEditSession(registry).apply {
            walls = listOf(wall)
            workspaceOrigin = { frame.copy(originM = frame.originM + Vec3(.32f, 0f, .01f)) }
        }
        registry.restore(listOf(window(1)), 2)
        session.beginVirtual(EllipseShape.circle(center, .18f))
        val before = registry.snapshot()
        assertEquals(1, session.finishPlane())
        val merged = registry.snapshot().single()
        assertTrue(merged.isAttachedToWall)
        assertEquals(wall.hostPlane, merged.host)
        assertTrue(polygonArea(merged.outline) > .36f)
        assertTrue(merged.anchor.x in .001f.. .3f)
        assertEquals(FrameColor.GOLD, merged.style.color)
        assertTrue(session.undo())
        assertEquals(before, registry.snapshot())
        assertTrue(session.redo())
        assertEquals(merged, registry.snapshot().single())
    }
}
