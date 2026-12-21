package com.spacetraveler.surface

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 干扰范围虚线圈的几何锁。 */
class EscapeConeGuideTest {

    @Test
    fun `圈上每个采样都落在给定角半径上`() {
        // 半角 30°、轴 +Z：每个方向的 dot(轴) 必须等于 cos30°。
        val dirs = EscapeConeGuide.dashedRingDirections(Vec3.FORWARD, 30f)
        val expected = kotlin.math.cos(Math.toRadians(30.0))
        dirs.forEach { dir ->
            assertEquals("采样必须归一化", 1f, dir.length(), 1e-4f)
            assertEquals(
                "采样必须落在 30° 圈上（实际 ${Vec3.dot(Vec3.FORWARD, dir)}）",
                expected,
                Vec3.dot(Vec3.FORWARD, dir).toDouble(),
                1e-4,
            )
        }
    }

    @Test
    fun `虚线只取实线段 段数符合开孔比例`() {
        val dirs = EscapeConeGuide.dashedRingDirections(Vec3.FORWARD, 30f)
        // 128 段、2 开 2 空 → 64 个实采样点
        assertEquals(64, dirs.size)
        assertEquals(64, EscapeConeGuide.dashCount())
    }

    @Test
    fun `轴退化时不抛异常 退回正前方`() {
        val dirs = EscapeConeGuide.dashedRingDirections(Vec3.ZERO, 30f)
        assertTrue(dirs.isNotEmpty())
        dirs.forEach { dir ->
            assertEquals(1f, dir.length(), 1e-4f)
            assertTrue("退化轴必须仍有方向", abs(Vec3.dot(Vec3.FORWARD, dir)) <= 1.0001f)
        }
    }
}
