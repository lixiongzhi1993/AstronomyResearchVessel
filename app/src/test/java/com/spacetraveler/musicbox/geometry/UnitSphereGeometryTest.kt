package com.spacetraveler.musicbox.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 单位球绕序的回归锁（BUG-0363「天体模型看见内壁」）。
 *
 * 不变式只有一句：**每个非退化三角形的几何法线，必须与它的顶点质心同向（朝外）**。
 * 这条一旦被改反，`MaterialCullingMode.BACK` 就会把外表面剔掉、露出远半球的内壁。
 */
class UnitSphereGeometryTest {

    @Test
    fun `every triangle faces outward`() {
        val geometry = UnitSphereGeometryFactory.create(segments = 16, rings = 8)
        val positions = geometry.positions
        val indices = geometry.indices
        assertEquals(0, indices.size % 3)

        var degenerate = 0
        var checked = 0
        var triangle = 0
        while (triangle < indices.size) {
            val i0 = indices[triangle] * 3
            val i1 = indices[triangle + 1] * 3
            val i2 = indices[triangle + 2] * 3
            triangle += 3

            val ax = positions[i0]
            val ay = positions[i0 + 1]
            val az = positions[i0 + 2]
            val e1x = positions[i1] - ax
            val e1y = positions[i1 + 1] - ay
            val e1z = positions[i1 + 2] - az
            val e2x = positions[i2] - ax
            val e2y = positions[i2 + 1] - ay
            val e2z = positions[i2 + 2] - az
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            val length = sqrt(nx * nx + ny * ny + nz * nz)
            // 两极的行里同一位置被复制成多个顶点，会产出零面积三角形；它们不参与判据。
            if (length < 1e-6f) {
                degenerate++
                continue
            }
            val cx = (ax + positions[i1] + positions[i2]) / 3f
            val cy = (ay + positions[i1 + 1] + positions[i2 + 1]) / 3f
            val cz = (az + positions[i1 + 2] + positions[i2 + 2]) / 3f
            val dot = (nx * cx + ny * cy + nz * cz) / length
            assertTrue("三角形 $triangle 的法线朝内（dot=$dot）", dot > 0.05f)
            checked++
        }
        assertTrue("应当至少检查到一批有效三角形（degenerate=$degenerate）", checked > 100)
        assertTrue("退化三角形不应占多数（degenerate=$degenerate）", degenerate < indices.size / 3 / 2)
    }

    @Test
    fun `normals point away from the center and match positions`() {
        val geometry = UnitSphereGeometryFactory.create(segments = 12, rings = 6)
        for (vertex in 0 until geometry.vertexCount) {
            val base = vertex * 3
            val length =
                sqrt(
                    geometry.positions[base] * geometry.positions[base] +
                        geometry.positions[base + 1] * geometry.positions[base + 1] +
                        geometry.positions[base + 2] * geometry.positions[base + 2],
                )
            assertEquals("顶点 $vertex 应在单位球面上", 1f, length, 1e-4f)
            assertEquals(geometry.positions[base], geometry.normals[base], 1e-6f)
            assertEquals(geometry.positions[base + 1], geometry.normals[base + 1], 1e-6f)
            assertEquals(geometry.positions[base + 2], geometry.normals[base + 2], 1e-6f)
        }
    }

    @Test
    fun `uv keeps the north pole at v one and longitude at u`() {
        val geometry = UnitSphereGeometryFactory.create(segments = 8, rings = 4)
        // 第 0 行是北极：v = 1
        assertEquals(1f, geometry.uvs[1], 1e-6f)
        // 第 0 列 u = 0，最后一列 u = 1
        assertEquals(0f, geometry.uvs[0], 1e-6f)
        val lastVertex = geometry.vertexCount - 1
        assertEquals(1f, geometry.uvs[lastVertex * 2], 1e-6f)
        assertTrue(abs(geometry.uvs[lastVertex * 2 + 1]) < 1e-6f)
    }
}
