package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 地表几何的回归锁：倾角与扫描漂移方向。
 *
 * 这两条都是"写错一个轴就只能在模拟器里人眼发现"的量，所以锁在 JVM：
 * 倾角错了会让摆平段永远不结束（或立刻结束），漂移方向错了会让船横着漂进天空。
 */
class SurfaceGeometryTest {

    private val tolerance = 1e-6

    @Test
    fun `船体朝上时倾角为零`() {
        val up = DoubleVec3(0.0, 1.0, 0.0)

        assertEquals(0.0, SurfaceGeometry.tiltDegrees(up, up), tolerance)
    }

    @Test
    fun `船体倒过来时倾角一百八十度`() {
        val up = DoubleVec3(0.0, 1.0, 0.0)
        val shipUp = DoubleVec3(0.0, -1.0, 0.0)

        assertEquals(180.0, SurfaceGeometry.tiltDegrees(shipUp, up), tolerance)
    }

    @Test
    fun `船体横躺时倾角九十度`() {
        val up = DoubleVec3(0.0, 1.0, 0.0)
        val shipUp = DoubleVec3(1.0, 0.0, 0.0)

        assertEquals(90.0, SurfaceGeometry.tiltDegrees(shipUp, up), tolerance)
    }

    @Test
    fun `退化输入按已摆平处理`() {
        // 退化时必须返回 0 而不是抛异常 / NaN：摆平段等的是"倾角 ≤ 5°"，
        // 一旦返回 NaN 就永远不结束，降落会卡在 200 m。
        assertEquals(0.0, SurfaceGeometry.tiltDegrees(DoubleVec3.ZERO, DoubleVec3(0.0, 1.0, 0.0)), tolerance)
        assertEquals(0.0, SurfaceGeometry.tiltDegrees(DoubleVec3(0.0, 1.0, 0.0), DoubleVec3.ZERO), tolerance)
    }

    @Test
    fun `不漂移时方向原样返回`() {
        val up = DoubleVec3(0.0, 1.0, 0.0)

        val same = SurfaceGeometry.driftEast(up, offsetM = 0.0, radiusM = 6_371_000.0)

        assertNotNull(same)
        assertEquals(up.x, same!!.x, tolerance)
        assertEquals(up.y, same.y, tolerance)
        assertEquals(up.z, same.z, tolerance)
    }

    @Test
    fun `漂移后的方向仍是单位向量且与天顶正交`() {
        val up = DoubleVec3(0.3, 0.8, 0.5).normalized()

        val moved = SurfaceGeometry.driftEast(up, offsetM = 20.0, radiusM = 6_371_000.0)

        assertNotNull(moved)
        val unit = moved!!
        val length = sqrt(unit.x * unit.x + unit.y * unit.y + unit.z * unit.z)
        assertEquals(1.0, length, tolerance)
        // 切向漂移不改变"离地半径"，所以与天顶的点积应仍是 1（到二阶小量）。
        val dot = unit.x * up.x + unit.y * up.y + unit.z * up.z
        assertEquals(1.0, dot, 1e-9)
        // 必须真的**朝东**动了：`east = normalize(北极 × 天顶)`，在地球上 20 m ≈ 3.1e-6 弧度。
        val eastX = up.z
        val eastZ = -up.x
        val eastLength = sqrt(eastX * eastX + eastZ * eastZ)
        val alongEast = (unit.x * eastX + unit.z * eastZ) / eastLength
        assertTrue("漂移必须沿当地东向，实际分量 $alongEast", alongEast > 1e-6)
    }

    @Test
    fun `极点附近漂移不返回 NaN`() {
        val pole = DoubleVec3(0.0, 1.0, 0.0)

        val moved = SurfaceGeometry.driftEast(pole, offsetM = 50.0, radiusM = 6_371_000.0)

        assertNotNull("极点退化时也要给出可用方向（换 +X 作参考轴）", moved)
        assertTrue(moved!!.x.isFinite() && moved.y.isFinite() && moved.z.isFinite())
    }

    @Test
    fun `退化天顶返回空`() {
        assertNull(SurfaceGeometry.driftEast(DoubleVec3.ZERO, offsetM = 20.0, radiusM = 6_371_000.0))
    }

    @Test
    fun `半径非法时不漂移`() {
        val up = DoubleVec3(0.0, 1.0, 0.0)

        val same = SurfaceGeometry.driftEast(up, offsetM = 20.0, radiusM = 0.0)

        assertEquals(up.y, same!!.y, tolerance)
    }
}
