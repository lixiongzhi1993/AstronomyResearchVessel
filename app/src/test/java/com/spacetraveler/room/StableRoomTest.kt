package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class StableRoomTest {
    private val first = WallPlane(Vec3(0f, 1f, -2f), -Vec3.FORWARD, 2f, 1f)
    private val next = first.copy(center = Vec3(0f, 1f, -5f))
    private fun scan(vararg walls: WallPlane) = RoomScan("test", walls.toList())

    @Test fun movingBetweenRoomsAdmitsAfterTenAndRetiresAfterTwenty() {
        val room = StableRoom(scan(first))
        assertNull(room.update(scan(next), 0))
        assertNull(room.update(scan(next), 9999))
        assertEquals(listOf(first, next), room.update(scan(next), 10000)!!.walls)
        assertNull(room.update(scan(next), 19999))
        assertEquals(listOf(next), room.update(scan(next), 20000)!!.walls)
        assertNull(room.update(scan(next), 50000))
    }

    @Test fun interruptedAbsenceAndJitterDoNotRemoveOrReplaceEarlierWall() {
        val room = StableRoom(scan(first))
        val jitter = first.copy(halfHeight = 1.01f)
        assertNull(room.update(scan(), 1))
        assertNull(room.update(scan(jitter), 19000))
        assertNull(room.update(scan(), 20000))
        assertNull(room.update(scan(), 39999))
        room.interrupt()
        assertNull(room.update(scan(), 50000))
        assertEquals(emptyList<WallPlane>(), room.update(scan(), 70000)!!.walls)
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

    @Test fun headReferenceJumpRequestsAScanWhileSmallMotionAndLongBreaksDoNot() {
        val monitor = com.spacetraveler.room.adapter.RoomMonitor()
        assertFalse(monitor.referenceJump(Vec3.ZERO, Vec3.FORWARD, 0L))
        assertFalse(monitor.referenceJump(Vec3.RIGHT * .02f, Vec3.FORWARD, 16_000_000L))
        assertTrue(monitor.referenceJump(Vec3.RIGHT * .02f, Vec3.RIGHT, 32_000_000L))
        assertTrue(monitor.referenceJump(Vec3.RIGHT, Vec3.RIGHT, 48_000_000L))
        assertFalse(monitor.referenceJump(Vec3.ZERO, Vec3.FORWARD, 1_000_000_000L))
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
