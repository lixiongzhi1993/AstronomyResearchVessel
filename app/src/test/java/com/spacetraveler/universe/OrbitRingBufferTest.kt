package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.adapter.OrbitPathKind
import com.spacetraveler.universe.adapter.OrbitRingBuffer
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitRingBufferTest {
    private val path = OrbitRingPath(
        listOf(Vec3.FORWARD, Vec3(0.02f, 0f, -1f).normalized(), Vec3(0.04f, 0f, -1f).normalized()),
        listOf(1f, 0.75f, 0.2f), SkyTint(0.7f, 0.56f, 0.15f),
    )

    @Test fun preservesWindingWidthColorAndUvWhileReusingStorage() {
        val buffer = OrbitRingBuffer()
        buffer.build(List(100) { path }, 100f)
        val storage = buffer.vertices
        val triangles = buffer.indices
        buffer.build(listOf(path), 100f)
        assertSame(storage, buffer.vertices)
        assertSame(triangles, buffer.indices)
        assertEquals(6, buffer.vertexCount)
        assertEquals(12, buffer.indexCount)
        val snapshot = intArrayOf(0, 2, 3, 0, 3, 1, 2, 4, 5, 2, 5, 3)
        assertTrue(buffer.sameIndices(snapshot))
        assertFalse(buffer.sameIndices(snapshot.clone().also { it[8] = 3 }))
        assertArrayEquals(floatArrayOf(0f, -0.1047198f, -100f, 0.7f, 0.56f, 0.15f, 1f, 0.5f, 0.5f),
            storage.copyOf(9), 0.000001f)
        assertEquals(0.75f, storage[2 * 9 + 6], 0f)
        buffer.build(emptyList(), 100f)
        assertEquals(0, buffer.vertexCount)
        assertEquals(0, buffer.indexCount)
        assertFalse(buffer.sameIndices(snapshot))
    }

    @Test fun beltAndBrokenSegmentsMatchFullModelChannels() {
        val row = path.copy(kind = OrbitPathKind.BELT_ROW)
        val broken = path.copy(directions = path.directions.take(2) + Vec3.UP)
        val paths = listOf(row, row, broken, path.copy(kind = OrbitPathKind.BELT_EDGE))
        val buffer = OrbitRingBuffer()
        buffer.build(paths, 50f)
        val model = createOrbitRingMeshModel(paths, 50f)
        assertTrue(buffer.sameIndices(model.triangleIndices.toIntArray()))
        assertEquals(model.positions.size, buffer.vertexCount)
        assertEquals(0.055f, buffer.vertices[3], 0.000001f)
        assertEquals(0.32f, buffer.vertices[6], 0.000001f)
        for (i in model.positions.indices) {
            val p = model.positions[i]
            val c = requireNotNull(model.colors)[i]
            val uv = requireNotNull(model.uv0)[i]
            assertArrayEquals(floatArrayOf(p.x, p.y, p.z, c.red, c.green, c.blue, c.alpha, uv.x, uv.y),
                buffer.vertices.copyOfRange(i * 9, i * 9 + 9), 0f)
        }
    }
}
