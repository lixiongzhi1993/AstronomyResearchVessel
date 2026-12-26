package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class StableRoomTest {
    private val first = WallPlane(Vec3(0f, 1f, -2f), -Vec3.FORWARD, 2f, 1f)
    private val next = first.copy(center = Vec3(0f, 1f, -5f))
    private fun scan(vararg walls: WallPlane) = RoomScan("test", walls.toList())
    private val mounted = listOf(MountedWindow(1L, first.center, first.normal, .6f) {
        it.distanceTo(first.center) <= .6f
    })
    private fun StableRoom.withWindow(scan: RoomScan, now: Long, held: Boolean = false) =
        update(scan, now, held, mounted)

    @Test fun idleReuseExpiresEvenWithNoMeshNotifications() {
        val refresh = RoomMeshRefresh()
        val read = refresh.ticket
        assertFalse(refresh.canReuse(read, -1, true, false, false))
        assertTrue(refresh.canReuse(read, 1_000, true, false, false))
        assertTrue(refresh.canReuse(read, 5_999, true, false, false))
        assertFalse(refresh.canReuse(read, 6_000, true, false, false))
    }

    @Test fun eventDuringReadCannotBeAcknowledgedByOldSnapshot() {
        val refresh = RoomMeshRefresh()
        val beforeLoad = refresh.ticket
        refresh.invalidate()
        refresh.invalidate()
        assertFalse(refresh.canReuse(beforeLoad, 1, true, false, false))
        assertTrue(refresh.canReuse(refresh.ticket, 1, true, false, false))
    }

    @Test fun missingSubscriptionHoldingAndUnconfirmedChangesForceLiveRead() {
        val refresh = RoomMeshRefresh()
        val read = refresh.ticket
        assertFalse(refresh.canReuse(read, 1_000, false, false, false))
        assertFalse(refresh.canReuse(read, 1_000, true, true, false))
        assertFalse(refresh.canReuse(read, 1_000, true, false, true))
    }

    @Test fun newWallRequestsLiveSamplesUntilConfirmedOrInterrupted() {
        val room = StableRoom(scan(first))
        val added = scan(first, next)
        assertFalse(room.hasPendingChanges)
        assertNull(room.update(added, 100))
        assertTrue(room.hasPendingChanges)
        room.interrupt()
        assertFalse(room.hasPendingChanges)
        assertNull(room.update(added, 5_000))
        assertNull(room.update(added, 14_999))
        assertTrue(room.hasPendingChanges)
        assertEquals(2, room.update(added, 15_000)!!.walls.size)
        assertFalse(room.hasPendingChanges)
    }

    @Test fun temporaryOccluderAdditionRemovalAndReappearanceRequireLiveSamples() {
        val observations = StableObservations(listOf("chair"), { a, b -> if (a == b) 0f else null },
            { a, b -> a == b })
        observations.update(emptyList(), 0)
        assertTrue(observations.hasPendingChanges)
        observations.update(listOf("chair"), 500)
        assertFalse(observations.hasPendingChanges)
        observations.update(listOf("chair", "desk"), 1_000)
        assertTrue(observations.hasPendingChanges)
        observations.update(listOf("chair", "desk"), 11_000)
        assertFalse(observations.hasPendingChanges)
    }

    @Test fun onlyCoveredPointsSurviveAndMovingTheWindowStopsProtection() {
        val outside = first.center + Vec3.RIGHT
        val mesh = first.copy(supportPoints = listOf(first.center, outside))
        val room = StableRoom(scan(mesh, next))
        val missing = room.withWindow(scan(), 10, true)!!.walls.single()
        assertTrue(room.hasPendingChanges)
        assertEquals(listOf(first.center), missing.supportPoints)
        assertTrue(missing.patches.none { it.contains(1f,0f) })
        assertNull(room.withWindow(scan(), 1000))
        assertTrue(room.update(scan(), 2000, true, emptyList())!!.walls.isEmpty())
        assertFalse(room.hasPendingChanges)
    }

    @Test fun planeFallbackCannotEraseMeshDuringShortTrackingLoss() {
        val mesh = first.copy(semantics = "WALL(mesh)", supportPoints = listOf(first.center))
        val room = StableRoom(scan(mesh))
        assertEquals(mesh.supportPoints, room.withWindow(scan(first), 0, true)!!.walls.single().supportPoints)
        assertEquals(mesh.supportPoints, room.withWindow(scan(), 5000, true)!!.walls.single().supportPoints)
        assertEquals(listOf(mesh), room.withWindow(scan(mesh), 18000, true)!!.walls)
        assertEquals(mesh.supportPoints, room.withWindow(scan(first), 19000, true)!!.walls.single().supportPoints)
        assertNull(room.withWindow(scan(first), 38999, true))
        assertEquals(listOf(first), room.withWindow(scan(first), 39000, true)!!.walls)
        assertEquals(listOf(mesh), room.withWindow(scan(mesh), 40000, true)!!.walls)
    }

    @Test fun smallNearbyFragmentsAddEvidenceWithoutMovingTheSavedPlane() {
        val side = first.copy(center = first.center + Vec3(2.1f, .3f, .04f), halfWidth = .01f,
            halfHeight = .1f, supportPoints = listOf(Vec3(2.1f,1.3f,-1.96f)),
            patches = listOf(WallPatch(-.01f,.01f,-.1f,.1f)))
        val isolated = next.copy(halfWidth = .1f, halfHeight = .12f)
        val wall = scan(first).withWallFragments(listOf(side, isolated, side.copy(semantics = "DOOR")))
        assertEquals(2, wall.walls.size)
        assertEquals(isolated, wall.walls.last())
        val primary = wall.walls.first()
        assertEquals(first.center, primary.center)
        assertEquals(first.normal, primary.normal)
        assertEquals(side.supportPoints, primary.supportPoints)
        assertTrue(primary.patches.single().contains(2.1f,.3f))
    }

    @Test fun oneHeldPollAdmitsPendingAndNewWallsButNotDoorsOrFurniture() {
        val room = StableRoom(scan())
        val door = next.copy(center = Vec3.FORWARD, semantics = "DOOR(mesh)")
        assertNull(room.update(scan(first), 0))
        val newScan = scan(first, next, door)
        assertEquals(listOf(first, next), room.update(newScan, 1000, true)!!.walls)
        assertNull(room.update(newScan, 2000, true))
        assertEquals(emptyList<WallPlane>(), room.update(scan(), 3000, true)!!.walls)
        assertNull(room.update(scan(), 23000, true))
    }

    @Test fun singleSmallPatchIsPublishedNowAndMissingMeshWaitsTwentySecondsEvenAfterRelease() {
        val left = WallPatch(-.52f,-.5f,.1f,.12f)
        val right = WallPatch(.5f,.52f,.1f,.12f)
        val a = first.copy(patches = listOf(left), supportPoints = listOf(Vec3(-.51f,1.1f,-2f)))
        val b = first.copy(patches = listOf(right), supportPoints = listOf(Vec3(.51f,1.1f,-2f)))
        val room = StableRoom(scan(a))
        val both = room.withWindow(scan(b), 1000, true)!!.walls.single()
        assertTrue(both.patches.any { it.contains(-.51f,.1f) })
        assertTrue(right in both.patches)
        assertEquals((a.supportPoints + b.supportPoints).toSet(), both.supportPoints.toSet())
        assertNull(room.withWindow(scan(b), 2000, true))
        assertNull(room.withWindow(scan(b), 20999))
        assertEquals(listOf(b), room.withWindow(scan(b), 21000)!!.walls)
        assertNull(room.update(scan(b), 22000))
    }

    @Test fun repeatedSightingsAndInterruptionsResetRemovalWithoutBlockingNewWalls() {
        val room = StableRoom(scan(first))
        assertEquals(1, room.withWindow(scan(), 0, true)!!.walls.size)
        assertEquals(listOf(first), room.withWindow(scan(first), 19000, true)!!.walls)
        assertEquals(setOf(first.center, next.center), room.withWindow(scan(next), 20000, true)!!.walls.map { it.center }.toSet())
        room.interrupt()
        assertNull(room.withWindow(scan(next), 39000, true))
        assertNull(room.withWindow(scan(next), 58999, true))
        assertEquals(listOf(next), room.withWindow(scan(next), 59000, true)!!.walls)
    }

    @Test fun movingBetweenRoomsAdmitsAfterTenAndRetiresAfterTwenty() {
        val room = StableRoom(scan(first))
        assertEquals(first.center, room.withWindow(scan(next), 0)!!.walls.single().center)
        assertNull(room.withWindow(scan(next), 9999))
        assertEquals(setOf(first.center, next.center), room.withWindow(scan(next), 10000)!!.walls.map { it.center }.toSet())
        assertNull(room.withWindow(scan(next), 19999))
        assertEquals(listOf(next), room.withWindow(scan(next), 20000)!!.walls)
        assertNull(room.update(scan(next), 50000))
    }

    @Test fun interruptedAbsenceAndJitterDoNotRemoveOrReplaceEarlierWall() {
        val room = StableRoom(scan(first))
        val jitter = first.copy(halfHeight = 1.01f)
        assertNotNull(room.withWindow(scan(), 1))
        assertEquals(listOf(jitter), room.withWindow(scan(jitter), 19000)!!.walls)
        assertNotNull(room.withWindow(scan(), 20000))
        assertNull(room.withWindow(scan(), 39999))
        room.interrupt()
        assertNull(room.withWindow(scan(), 50000))
        assertEquals(emptyList<WallPlane>(), room.withWindow(scan(), 70000)!!.walls)
    }

    @Test fun changedGeometryNeedsTenSecondsAtOneLocation() {
        val room = StableRoom(scan(first))
        val moved = first.copy(center = first.center + Vec3.FORWARD * .1f)
        val final = moved.copy(halfWidth = 1.4f)
        assertNull(room.update(scan(moved), 0))
        assertNull(room.update(scan(final), 9500))
        assertNull(room.update(scan(final), 19499))
        assertEquals(listOf(final), room.update(scan(final), 19500)!!.walls)
    }

    @Test fun headMotionOnlyExpeditesTheNextIdleReferenceCheck() {
        val state = RoomCalibration()
        fun checkMotion(p: Vec3, f: Vec3, time: Long, expedited: Boolean) {
            state.nextCheck = 800
            state.observeHead(p, f, time)
            assertEquals(if (expedited) 0L else 800L, state.nextCheck)
            assertFalse(state.pending)
            assertFalse(state.recall)
        }
        checkMotion(Vec3.ZERO, Vec3.FORWARD, 0L, false)
        checkMotion(Vec3.RIGHT * .02f, Vec3.FORWARD, 16_000_000L, false)
        checkMotion(Vec3.RIGHT * .02f, Vec3.RIGHT, 32_000_000L, true)
        checkMotion(Vec3.RIGHT, Vec3.RIGHT, 48_000_000L, true)
        checkMotion(Vec3.ZERO, Vec3.FORWARD, 1_000_000_000L, false)
    }

    @Test fun changingChairNeverBlocksStableSecondObjectOrWall() {
        data class ObjectPose(val id: String, val x: Int)
        val chair = ObjectPose("chair", 0)
        val human = ObjectPose("human", 2)
        val objects = StableObservations(listOf(chair),
            { a, b -> if (a.id == b.id) 0f else null }, { a, b -> a == b })
        for (i in 0..10) objects.update(listOf(chair.copy(x = i + 1), human), i * 1000L)
        assertEquals(listOf(chair, human), objects.current)
        assertFalse(objects.update(listOf(chair.copy(x = 11)), 11000))
        assertTrue(objects.update(listOf(chair.copy(x = 11)), 20000))
        assertEquals(listOf(chair.copy(x = 11), human), objects.current)
        assertTrue(objects.update(listOf(chair.copy(x = 11)), 21000))
        assertEquals(listOf(chair.copy(x = 11)), objects.current)
    }

    @Test fun remeshingDoesNotRestartTimerButOpeningADoorChangesCoverage() {
        val full = first.copy(patches = listOf(WallPatch(-2f, 2f, -1f, 1f)))
        val split = first.copy(patches = listOf(WallPatch(0f, 2f, -1f, 1f), WallPatch(-2f, 0f, -1f, 1f)))
        val room = StableRoom(scan())
        assertNull(room.update(scan(full), 1000))
        assertNull(room.update(scan(split), 5000))
        assertEquals(listOf(full), room.update(scan(full), 11000)!!.walls)
        val opening = split.copy(patches = split.patches.drop(1))
        assertNull(room.update(scan(opening), 12000))
        assertEquals(listOf(opening), room.update(scan(opening), 22000)!!.walls)
    }

    @Test fun emptyStartKeepsLookingAndFlickerRestartsClock() {
        val room = StableRoom(scan())
        assertNull(room.update(scan(first), 1000))
        assertNull(room.update(scan(), 9000))
        assertNull(room.update(scan(first), 10000))
        assertNull(room.update(scan(first), 19000))
        assertEquals(listOf(first), room.update(scan(first), 20000)!!.walls)
    }
}
