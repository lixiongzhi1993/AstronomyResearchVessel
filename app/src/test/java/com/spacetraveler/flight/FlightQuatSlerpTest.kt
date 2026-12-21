package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import com.spacetraveler.math.FlightQuat

/**
 * 姿态插值（slerp）的单测。
 *
 * ## 为什么单独测这个
 *
 * 它只服务一个功能：**自动对准跃迁目标**（0.6 s 把船头转到目标方向）。
 * 一旦插值写错，症状是"锁定之后船头朝奇怪的方向转"或"转到位后还在慢慢漂"，
 * 而这两种现象在模拟器里都很难与"手柄漂移"区分开 —— 必须在单测里卡住。
 *
 * 断言用**方向**而不是四元数分量：`q` 与 `−q` 是同一个姿态，
 * 逐分量比较会在等价表示上误报。
 */
class FlightQuatSlerpTest {

    /** 允许的方向误差（点积）：`1 - 1e-5` ≈ 0.26°。 */
    private val directionTolerance = 1e-5f

    @Test
    fun `两端点分别等于起止姿态`() {
        val from = FlightQuat.facing(Vec3(0f, 0f, -1f))
        val to = FlightQuat.facing(Vec3(-1f, 0f, 0f))

        val atZero = FlightQuat.slerp(from, to, 0f)
        val atOne = FlightQuat.slerp(from, to, 1f)

        assertTrue("t=0 应等于起点", dotFromHeading(atZero, Vec3(0f, 0f, -1f)) > 1f - directionTolerance)
        assertTrue("t=1 应等于终点", dotFromHeading(atOne, Vec3(-1f, 0f, 0f)) > 1f - directionTolerance)
    }

    @Test
    fun `中点落在两方向的角平分线上`() {
        // 90° 的两个方向：中点应当正好是 45°
        val from = FlightQuat.facing(Vec3(0f, 0f, -1f))
        val to = FlightQuat.facing(Vec3(-1f, 0f, 0f))
        val middle = FlightQuat.slerp(from, to, 0.5f)
        val expected = Vec3(-0.70710678f, 0f, -0.70710678f)
        assertTrue(
            "中点方向应指向 45°，实际点积 ${dotFromHeading(middle, expected)}",
            dotFromHeading(middle, expected) > 1f - directionTolerance,
        )
    }

    @Test
    fun `四元数取反表示同一姿态时走最短弧`() {
        // `−to` 与 `to` 是同一个姿态：不处理的话会沿 270° 的大圈转过去
        val from = FlightQuat.facing(Vec3(0f, 0f, -1f))
        val to = FlightQuat.facing(Vec3(-1f, 0f, 0f))
        val flippedTo = FlightQuat(-to.x, -to.y, -to.z, -to.w)

        val withFlipped = FlightQuat.slerp(from, flippedTo, 0.5f)
        val expected = Vec3(-0.70710678f, 0f, -0.70710678f)
        assertTrue(
            "取反后仍应走短弧，实际点积 ${dotFromHeading(withFlipped, expected)}",
            dotFromHeading(withFlipped, expected) > 1f - directionTolerance,
        )
    }

    @Test
    fun `结果始终是单位四元数`() {
        val from = FlightQuat.facing(Vec3(0.3f, 0.8f, -0.5f))
        val to = FlightQuat.facing(Vec3(-0.9f, 0.1f, 0.4f))
        listOf(0f, 0.17f, 0.5f, 0.83f, 1f).forEach { fraction ->
            val interpolated = FlightQuat.slerp(from, to, fraction)
            assertTrue("t=$fraction 的长度应接近 1，实际 ${interpolated.length()}", abs(interpolated.length() - 1f) < 1e-4f)
        }
    }

    @Test
    fun `进度超出范围会被截断`() {
        val from = FlightQuat.facing(Vec3(0f, 0f, -1f))
        val to = FlightQuat.facing(Vec3(1f, 0f, 0f))

        val beforeStart = FlightQuat.slerp(from, to, -3f)
        val afterEnd = FlightQuat.slerp(from, to, 7f)

        assertTrue("负进度应退回起点", dotFromHeading(beforeStart, Vec3(0f, 0f, -1f)) > 1f - directionTolerance)
        assertTrue("超界进度应停在终点", dotFromHeading(afterEnd, Vec3(1f, 0f, 0f)) > 1f - directionTolerance)
    }

    @Test
    fun `两端相同时原点返回且不产生 NaN`() {
        val attitude = FlightQuat.facing(Vec3(0.2f, -0.1f, -0.97f))
        val interpolated = FlightQuat.slerp(attitude, attitude, 0.5f)
        assertEquals("同一姿态插值应原样返回", 1f, dotFromHeading(interpolated, Vec3(0.2f, -0.1f, -0.97f)), 1e-5f)
        assertTrue("不能出现 NaN", interpolated.x.isFinite() && interpolated.w.isFinite())
    }

    /** 姿态下船头方向与给定方向的点积（`1` = 完全一致）。 */
    private fun dotFromHeading(attitude: FlightQuat, expected: Vec3): Float =
        Vec3.dot(attitude.rotate(Vec3.FORWARD), expected.normalized())
}
