package com.spacetraveler.placement

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class CabinPoseArchiveTest {
    private fun pose(x: Float, angle: Float = 0f) =
        CabinPose(Vec3(x, 1.4f, -.7f), FlightQuat.fromAxisAngle(Vec3.UP, angle))
    private val head = CabinPose(Vec3(1f, 1.65f, 2f), FlightQuat.fromLocalEuler(.9f, .2f, -.3f))

    @Test fun roundTripAcrossDifferentHeadsetsAndAllThreeCockpitRoots() {
        val after = CabinPose(Vec3(-4f, 1.2f, 3f), FlightQuat.fromLocalEuler(-1.1f, .5f, .1f))
        for (item in CabinItem.entries) {
            val parts = List(item.parts) { pose(it.toFloat(), it * .7f) }
            val saved = parts.map { it.relativeTo(head) }
            val decoded = CabinPoseCodec.decode(item, CabinPoseCodec.encode(saved))!!
            val archive = CabinPoseArchive(mapOf(item to decoded)) { _, _ -> fail() }
            val restored = archive.restore(item, after)!!
            assertTrue(restored.indices.all { saved[it].unchanged(restored[it].relativeTo(after)) })
            archive.observe(item, restored, after, 0)
            archive.observe(item, restored, head, 30_000, flush = true)
            assertNull(archive.restore(item, head))
        }
    }

    @Test fun independentTenSecondsAndLastAdjustmentHeadReference() {
        val writes = mutableListOf<Pair<CabinItem, List<CabinPose>>>()
        val archive = CabinPoseArchive(emptyMap()) { item, parts -> writes += item to parts }
        fun move(item: CabinItem, p: CabinPose, ms: Long, eye: CabinPose = head) =
            archive.observe(item, listOf(p), eye, ms)
        val chart = CabinItem.CHART
        val bird = CabinItem.PERCH
        move(chart, pose(1f), 0)
        move(bird, pose(1f), 0)
        writes.clear()
        move(chart, pose(2f), 500)
        move(bird, pose(3f), 800)
        move(chart, pose(2f, .7f), 9000)
        move(bird, pose(3f), 10799)
        assertTrue(writes.isEmpty())
        move(bird, pose(3f), 10800)
        move(chart, pose(2f, .7f), 18999)
        assertEquals(bird, writes.single().first)
        move(chart, pose(2f, .7f), 19000, pose(4f, 1f))
        move(chart, pose(2f, .7f), 99000)
        assertEquals(2, writes.size)
        assertTrue(writes.last().second.single().restoredAt(head).unchanged(pose(2f, .7f)))
    }

    @Test fun stowCancelsOldWriteAndExitFlushesOnlyNewPlacement() {
        val writes = mutableListOf<List<CabinPose>>()
        val archive = CabinPoseArchive(emptyMap()) { _, parts -> writes.add(parts) }
        val item = CabinItem.PLAYER
        archive.observe(item, listOf(pose(1f)), head, 0)
        archive.observe(item, listOf(pose(2f)), head, 100)
        archive.observe(item, emptyList(), head, 300)
        archive.observe(item, emptyList(), head, 12000)
        assertEquals(2, writes.size)
        assertFalse(CabinPoseArchive(mapOf(item to writes.last())) { _, _ -> fail() }.deployed(item, true))
        archive.observe(item, listOf(pose(4f)), head, 13000)
        archive.observe(item, listOf(pose(5f)), head, 13100, flush = true)
        archive.observe(item, listOf(pose(5f)), head, 13200, flush = true)
        assertEquals(4, writes.size)
        assertTrue(writes.last().single().restoredAt(head).unchanged(pose(5f)))
    }

    @Test fun firstStowedSamplePersistsOnceAndDoesNotWriteAgainOnRestart() {
        val writes = mutableListOf<List<CabinPose>>()
        val item = CabinItem.GEAR
        val archive = CabinPoseArchive(emptyMap()) { _, row -> writes.add(row) }
        archive.observe(item, emptyList(), head, 0)
        archive.observe(item, emptyList(), head, 20000)
        val restarted = CabinPoseArchive(mapOf(item to writes.single())) { _, _ -> fail() }
        assertFalse(restarted.deployed(item, true))
        restarted.observe(item, emptyList(), head, 0)
    }

    @Test fun corruptOrIncompleteEntriesAreIsolated() {
        for (raw in listOf("NaN,0,0,0,0,0,1", "0,0,0,0,0,0,0", "1,1", "0,0,99,0,0,0,1")) {
            assertNull(CabinPoseCodec.decode(CabinItem.PLAYER, raw))
        }
        assertNull(CabinPoseCodec.decode(CabinItem.GEAR, "1,0,0,0,0,0,1"))
        assertEquals(emptyList<CabinPose>(), CabinPoseCodec.decode(CabinItem.GEAR, "off"))
    }
}
