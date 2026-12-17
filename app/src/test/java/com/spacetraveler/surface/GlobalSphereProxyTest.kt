package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalSphereProxyTest {
    private val body = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 721619L)
    private val frame = SkyToBodyFrame(DoubleVec3(1.0, 0.0, 0.0))

    private fun SphereProxyMesh.position(i: Int) = DoubleVec3(
        positions[i * 3].toDouble(), positions[i * 3 + 1].toDouble(), positions[i * 3 + 2].toDouble(),
    )

    @Test fun outwardFacesAndNoWrapAcrossTexture() {
        for (level in 4..5) {
            val mesh = globalSphereProxy(level, body, frame.forward, frame)
            val rows = 2 shl level
            val columns = rows * 2
            assertEquals((rows - 1) * columns * 6, mesh.indices.size)
            for (y in 0..rows) {
                val start = y * (columns + 1)
                assertEquals(1.0, mesh.position(start).dot(mesh.position(start + columns)), 1e-6)
                assertEquals(0f, mesh.uvs[start * 2], 0f)
                assertEquals(1f, mesh.uvs[(start + columns) * 2], 0f)
            }
            for (i in mesh.indices.indices step 3) {
                val a = mesh.position(mesh.indices[i])
                val b = mesh.position(mesh.indices[i + 1])
                val c = mesh.position(mesh.indices[i + 2])
                assertTrue((b - a).cross(c - a).dot(a) > 0.0)
                for (j in 0..2) {
                    val u = mesh.uvs[mesh.indices[i + j] * 2]
                    val v = mesh.uvs[mesh.indices[i + (j + 1) % 3] * 2]
                    assertTrue(abs(u - v) <= 1f / columns)
                }
            }
        }
    }

    @Test fun longitudeUsesBodyAxesAndSunUsesSkyAxes() {
        val mesh = globalSphereProxy(4, body, frame.forward, frame)
        val reverse = globalSphereProxy(4, body, -frame.forward, frame)
        val center = 16 * 65 + 32
        assertEquals(1.0, mesh.position(center).dot(frame.forward), 1e-6)
        assertEquals(1.0, mesh.position(center + 16).dot(frame.right), 1e-6)
        assertEquals(1.0, mesh.position(0).dot(frame.up), 1e-6)
        assertEquals(0f, mesh.uvs[1], 0f)
        assertTrue(mesh.colors[center * 3] > reverse.colors[center * 3] * 3)
        assertTrue(mesh.colors[(center - 32) * 3] < reverse.colors[(center - 32) * 3])
        assertTrue(mesh.positions.contentEquals(reverse.positions))
        assertTrue(mesh.uvs.contentEquals(reverse.uvs))
    }
}
