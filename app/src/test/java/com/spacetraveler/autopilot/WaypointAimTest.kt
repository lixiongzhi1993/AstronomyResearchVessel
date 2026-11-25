package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos

/**
 * 巡航瞄准落点的回归锁。
 *
 * 两条判据缺一不可：
 *
 * 1. **能对上**：落点在前半球时瞄准方向就是落点方向（残差归零）；
 * 2. **不能穿**：落点在背面时瞄准方向必须被夹到 80° 安全锥内，且夹取后仍在
 *    "落点 → 船方向"的大圆平面里（否则会绕出另一个方向，航迹不再是那一条）。
 */
class WaypointAimTest {

    private val northPole = DoubleVec3(0.0, 1.0, 0.0)
    private val equatorZero = DoubleVec3(0.0, 0.0, 1.0)

    private fun angleDegrees(a: DoubleVec3, b: DoubleVec3): Double {
        val x = a.normalized()
        val y = b.normalized()
        return Math.toDegrees(acos(DoubleVec3.dot(x, y).coerceIn(-1.0, 1.0)))
    }

    @Test
    fun `落点与船同向时瞄准方向就是落点`() {
        val aim = WaypointAim.aimDirectionOf(equatorZero, equatorZero)
        assertNotNull(aim)
        assertEquals(0.0, aim!!.offAxisDegrees, 1e-9)
        assertFalse(aim.clamped)
        assertTrue(angleDegrees(aim.directionUnit, equatorZero) < 1e-6)
    }

    @Test
    fun `前半球小偏轴不被夹取`() {
        // 从 +Z 方向来，目标偏 30°（往 +Y 方向）
        val ship = DoubleVec3(0.0, 0.0, 1.0)
        val target = DoubleVec3(0.0, 0.5, 0.8660254037844386)
        val aim = WaypointAim.aimDirectionOf(ship, target)!!
        assertFalse("30° 在 80° 锥内不该被夹", aim.clamped)
        assertEquals(30.0, aim.offAxisDegrees, 1e-6)
        assertEquals(0.0, angleDegrees(aim.directionUnit, target), 1e-9)
    }

    @Test
    fun `背面落点被夹到八十度`() {
        val ship = DoubleVec3(0.0, 0.0, 1.0)
        val target = DoubleVec3(0.0, 0.0, -1.0) // 正背面
        val aim = WaypointAim.aimDirectionOf(ship, target)!!
        assertTrue("正背面必须被夹", aim.clamped)
        assertEquals(WaypointAim.MAX_OFFSET_DEGREES, aim.offAxisDegrees, 1e-6)
        assertEquals(
            "夹取后与船方向的夹角必须正好是上限",
            WaypointAim.MAX_OFFSET_DEGREES,
            angleDegrees(aim.directionUnit, ship),
            1e-6,
        )
    }

    @Test
    fun `侧面一百二十度被夹回且落在大圆上`() {
        val ship = DoubleVec3(0.0, 0.0, 1.0)
        // 120°：cos120 = -0.5
        val target = DoubleVec3(0.0, 0.8660254037844386, -0.5)
        val aim = WaypointAim.aimDirectionOf(ship, target)!!
        assertTrue(aim.clamped)
        assertEquals(80.0, angleDegrees(aim.directionUnit, ship), 1e-6)
        // 共面判据：ship、target、aim 三者的混合积应为 0（都在同一大圆上）
        assertEquals(
            0.0,
            DoubleVec3.dot(DoubleVec3.cross(ship, target), aim.directionUnit),
            1e-9,
        )
    }

    @Test
    fun `限角超过九十度时被硬封顶到八十九度`() {
        val ship = DoubleVec3(0.0, 0.0, 1.0)
        val target = DoubleVec3(0.0, 0.0, -1.0)
        val aim = WaypointAim.aimDirectionOf(ship, target, maxOffsetDegrees = 175.0)!!
        assertEquals(WaypointAim.SAFE_MAX_OFFSET_DEGREES, aim.offAxisDegrees, 1e-6)
    }

    @Test
    fun `退化输入返回 null`() {
        assertNull(WaypointAim.aimDirectionOf(DoubleVec3.ZERO, equatorZero))
        assertNull(WaypointAim.aimDirectionOf(equatorZero, DoubleVec3.ZERO))
        assertNull(WaypointAim.aimDirectionOf(DoubleVec3(Double.NaN, 0.0, 0.0), equatorZero))
    }

    @Test
    fun `极点与反向都不产生 NaN`() {
        val ship = northPole
        // 目标在南方 150°（跨越极点的情形）
        val target = DoubleVec3(0.0, -0.8660254037844386, 0.5)
        val aim = WaypointAim.aimDirectionOf(ship, target)!!
        assertTrue(aim.directionUnit.x.isFinite())
        assertTrue(aim.directionUnit.y.isFinite())
        assertTrue(aim.directionUnit.z.isFinite())
        assertEquals(1.0, aim.directionUnit.length(), 1e-6)
        assertEquals(80.0, angleDegrees(aim.directionUnit, ship), 1e-6)
    }
}
