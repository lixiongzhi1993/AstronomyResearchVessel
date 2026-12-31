package com.spacetraveler.universe

import com.spacetraveler.horizon.WorldHorizon
import com.spacetraveler.math.Vec3
import com.spacetraveler.porthole.WORLD_HORIZON_LINE_HALF_WIDTH_DEG
import com.spacetraveler.porthole.WORLD_HORIZON_SEGMENTS
import com.spacetraveler.porthole.WORLD_HORIZON_TINT
import com.spacetraveler.universe.adapter.OrbitRingBuffer
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.closedSkyLinePaths
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonBufferTest {
    private val tint = WORLD_HORIZON_TINT
    private val line = WORLD_HORIZON_LINE_HALF_WIDTH_DEG

    @Test fun changingAxisAndAngularRadiusMatchTheFullMesh() {
        val buffer = OrbitRingBuffer()
        val radius = 90f
        var firstTopology: IntArray? = null
        for (axis in listOf(Vec3.FORWARD, Vec3.UP, Vec3.ZERO, Vec3(0.5f, -0.3f, 0.2f))) {
            for (halfAngle in listOf(0.5f, 1.2f, 9f, 52.43f, 89.95f, 90f)) {
                val directions = WorldHorizon.solidRingDirections(axis, halfAngle, WORLD_HORIZON_SEGMENTS)
                val closed = directions + directions.first()
                val original = OrbitRingPath(closed, List(closed.size) { 1f }, tint, line)
                val model = createOrbitRingMeshModel(listOf(original), radius)
                buffer.build(closedSkyLinePaths(directions, line, tint), radius)
                assertEquals(WORLD_HORIZON_SEGMENTS * 2, buffer.vertexCount)
                assertEquals(model.positions.size, buffer.vertexCount)
                assertTrue(buffer.sameIndices(model.triangleIndices.toIntArray()))
                if (firstTopology == null) firstTopology = buffer.indices.copyOf(buffer.indexCount)
                assertTrue(buffer.sameIndices(firstTopology))
                val actual = buffer.vertices.copyOf(buffer.vertexCount * OrbitRingBuffer.STRIDE)
                val expected = FloatArray(actual.size)
                var k = 0
                for (i in model.positions.indices) {
                    val v = model.positions[i]
                    val c = requireNotNull(model.colors)[i]
                    val uv = requireNotNull(model.uv0)[i]
                    for (value in floatArrayOf(v.x, v.y, v.z, c.red, c.green, c.blue, c.alpha, uv.x, uv.y)) {
                        expected[k++] = value
                    }
                }
                assertArrayEquals(expected, actual, 0f)
            }
        }
    }

    @Test fun emptyAndChangedTopologyDoNotReuseAnOldIndexStream() {
        val buffer = OrbitRingBuffer()
        fun draw(segments: Int) {
            val directions = WorldHorizon.solidRingDirections(Vec3.FORWARD, 68f, segments)
            buffer.build(closedSkyLinePaths(directions, line, tint), 30f)
        }
        draw(128)
        val old = buffer.indices.copyOf(buffer.indexCount)
        buffer.build(closedSkyLinePaths(emptyList(), line, tint), 30f)
        assertEquals(0, buffer.vertexCount)
        assertFalse(buffer.sameIndices(old))
        draw(144)
        assertFalse(buffer.sameIndices(old))
        draw(128)
        assertTrue(buffer.sameIndices(old))
    }
}
