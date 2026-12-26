package com.spacetraveler.room.adapter

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.RoomPose
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class OccluderBatchTest {
    private fun triangle(id: Long, x: Float = 1f, count: Int = 3, indices: Int = 3) = RoomMesh(
        UUID(0L, id),
        RoomPose(Vec3(x, 2f, 1f), FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 0.4f)),
        Vector3(1.5f, 2f, .8f),
        List(count) { Vector3(it * .1f, it * .2f, if (it == 1) .5f else 0f) },
        List(indices) { it % 3 }, emptyList(),
    )

    @Test fun preservesTransformedTrianglesAndWinding() {
        val sources = listOf(triangle(1), triangle(2, 2f))
        val merged = OccluderBatch.partition(sources).single().geometry()
        assertEquals(RoomPose.Identity, merged.pose)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), merged.indices)
        val expected = sources.flatMap { a -> a.indices.map { a.point(a.vertices[it]) } }
        assertEquals(expected, merged.indices.map { merged.point(merged.vertices[it]) })
    }

    @Test fun cellsDoNotCrossZeroOrMergeDistantObjects() {
        val anchors = listOf(triangle(1, -.1f), triangle(2), triangle(3, 5f))
        assertEquals(anchors, OccluderBatch.partition(anchors).map { it.geometry() })
        assertTrue(OccluderBatch.partition(emptyList()).isEmpty())
    }

    @Test fun honorsBothUploadLimitsAndPreservesOversizedSingles() {
        val anchors = listOf(triangle(1, count = 8192), triangle(2), triangle(3, indices = 49152),
            triangle(4, count = 8200), triangle(5), triangle(6))
        val groups = OccluderBatch.partition(anchors)
        assertEquals(listOf(1, 1, 1, 1, 2), groups.map { it.sources.size })
        assertSame(anchors[3], groups[3].geometry())
        assertEquals(anchors, groups.flatMap { it.sources })
    }

    @Test fun keepsCarveCandidatesIndependentWithoutDroppingNeighbors() {
        val a = triangle(1)
        val b = triangle(2)
        val c = triangle(3)
        val groups = OccluderBatch.partition(listOf(a, b, c)) { it === b }
        assertSame(b, groups.single { it.sources.size == 1 }.geometry())
        assertEquals(listOf(a, c), groups.single { it.sources.size > 1 }.sources)
    }

    @Test fun sameIdWithNewGeometryAndMissingMembersInvalidateOnlyTheirOwnGroup() {
        val a = triangle(1)
        val b = triangle(2)
        val c = triangle(3, 6f)
        val (near, far) = OccluderBatch.partition(listOf(a, b, c))
        val wanted = listOf(c, a, b).associateBy { it.anchorUUID }.toMutableMap()
        assertTrue(near.unchanged(wanted))
        wanted[b.anchorUUID] = triangle(2, 2f)
        assertFalse(near.unchanged(wanted))
        wanted.remove(b.anchorUUID)
        assertFalse(near.unchanged(wanted))
        assertTrue(far.unchanged(wanted))
    }
}
