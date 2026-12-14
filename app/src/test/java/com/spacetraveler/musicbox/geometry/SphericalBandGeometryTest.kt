package com.spacetraveler.musicbox.geometry

import com.spacetraveler.musicbox.playback.PlaybackBell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * 球面带几何的回归锁（2026-12-11 用户报「曲名带嵌进天体内部看不到」）。
 *
 * 判据只有两条，但两条都必须是数：
 * 1. **没有任何顶点落进球体内部** —— 半径恒为 `SURFACE_LIFT`（> 1），这是"相切不嵌入"的
 *    可断言形式；旧的平面环做不到这一点（极区半个带宽切进球体，半径会小于 1）。
 * 2. **三角形仍朝外** —— 换成球面几何后绕序必须与 `UnitSphereGeometry` 一致，
 *    否则 `CULLING.BACK` 会把正面剔掉、曲名一个像素都不出。
 */
class SphericalBandGeometryTest {

    @Test
    fun `playing titles and progress hover five millimeters above every latitude`() {
        val scale = SphericalBandGeometryFactory.scaleForRadius(PlaybackBell.restingCenterDistance())
        for (index in 0 until PlaybackBell.BAND_COUNT) {
            val polar = PlaybackBell.bandPolarAngle(index)
            val width = PlaybackBell.bandWidthRadians()
            val ring = SphericalBandGeometryFactory.create(polar, width, 48)
            val arc = SphericalBandGeometryFactory.createArc(polar, width, 1f, 2f, 24)
            for (mesh in listOf(ring, arc)) {
                for (i in mesh.positions.indices step 3) {
                    val x = mesh.positions[i]
                    val y = mesh.positions[i + 1]
                    val z = mesh.positions[i + 2]
                    val radius = sqrt(x * x + y * y + z * z) * scale
                    assertEquals(0.005f, radius - PlaybackBell.BODY_RADIUS_M, 1e-6f)
                }
            }
        }
    }

    @Test
    fun `every vertex sits just outside the sphere surface`() {
        val geometry = SphericalBandGeometryFactory.create(
            polarCenterRad = polarOfLatitude(64.16f),
            widthRad = 0.2f,
            segments = 24,
        )
        for (vertex in 0 until geometry.vertexCount) {
            val base = vertex * 3
            val radius = sqrt(
                geometry.positions[base] * geometry.positions[base] +
                    geometry.positions[base + 1] * geometry.positions[base + 1] +
                    geometry.positions[base + 2] * geometry.positions[base + 2],
            )
            // 内侧（< 1.0）就是"嵌进天体"，这正是缺陷的形态；外侧抬升不该超过 0.5%。
            assertEquals(
                "顶点 $vertex 的半径应等于表面抬升系数（嵌进球体即失败）",
                SphericalBandGeometryFactory.SURFACE_LIFT,
                radius,
                1e-5f,
            )
            assertTrue("顶点 $vertex 不得落进球体内部（radius=$radius）", radius > 1f)
        }
    }

    @Test
    fun `every triangle faces outward`() {
        val geometry = SphericalBandGeometryFactory.create(
            polarCenterRad = polarOfLatitude(53.5f),
            widthRad = PlaybackBandWidthOnUnitSphere,
            segments = 16,
        )
        val positions = geometry.positions
        val indices = geometry.indices
        assertEquals(0, indices.size % 3)
        assertEquals(16 * 6, indices.size)

        var triangle = 0
        var checked = 0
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
            if (length < 1e-6f) continue
            val cx = (ax + positions[i1] + positions[i2]) / 3f
            val cy = (ay + positions[i1 + 1] + positions[i2 + 1]) / 3f
            val cz = (az + positions[i1 + 2] + positions[i2 + 2]) / 3f
            val dot = (nx * cx + ny * cy + nz * cz) / length
            assertTrue("三角形 $triangle 的法线朝内（dot=$dot）", dot > 0.05f)
            checked++
        }
        assertEquals("球面带每个三角形都非退化", 16 * 2, checked)
    }

    @Test
    fun `band spans exactly the requested width along the meridian`() {
        val center = polarOfLatitude(44.43f)
        val width = 0.18f
        val geometry = SphericalBandGeometryFactory.create(
            polarCenterRad = center,
            widthRad = width,
            segments = 8,
        )
        val half = width * 0.5f
        // 顶点 y 就是 cos(极角)：只取两条边界纬线，跨度应等于 cos(center−half) 与 cos(center+half) 之差。
        val topY = cos(center - half)
        val bottomY = cos(center + half)
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (vertex in 0 until geometry.vertexCount) {
            val y = geometry.positions[vertex * 3 + 1] / SphericalBandGeometryFactory.SURFACE_LIFT
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        assertEquals("带北缘纬度", topY, maxY, 1e-4f)
        assertEquals("带南缘纬度", bottomY, minY, 1e-4f)
    }

    @Test
    fun `uv faces the outside reader so band titles are not upside down`() {
        val geometry = SphericalBandGeometryFactory.create(
            polarCenterRad = 1f,
            widthRad = 0.2f,
            segments = 4,
        )
        val stride = 5
        // 2026-12-12 真机：曲名整段转了 180°。两条朝向各错一半，一起错就是"倒过来"：
        // ① 北缘必须是 v=1（位图第 0 行 = 文本顶部）、南缘 v=0；
        assertEquals("带北缘 v 必须为 1（位图首行 = 文本顶部）", 1f, geometry.uvs[1], 1e-6f)
        assertEquals("带南缘 v 必须为 0", 0f, geometry.uvs[stride * 2 + 1], 1e-6f)
        // ② u 随经度递减（球外看经度增大朝屏幕左），否则文字左右镜像。
        assertEquals("经度 0 处 u=1（位图右端）", 1f, geometry.uvs[0], 1e-6f)
        assertEquals("经度 2π 处 u=0（位图左端）", 0f, geometry.uvs[(stride - 1) * 2], 1e-6f)
        // 同一列的两行 u 必须相同（贴图只在经线上延展，不能斜着撕开）
        assertEquals(geometry.uvs[0], geometry.uvs[stride * 2], 1e-6f)
    }

    /** 纬度（度，北正）→ 极角（弧度，从北极算起）。与 `PlaybackBell` 同一定义。 */
    private fun polarOfLatitude(latitudeDegrees: Float): Float =
        ((90f - latitudeDegrees) * PI.toFloat() / 180f)

    /** 单位球上 2 cm 带宽对应的角宽：`0.02 / 0.10`。 */
    private val PlaybackBandWidthOnUnitSphere: Float = 0.02f / 0.10f
}
