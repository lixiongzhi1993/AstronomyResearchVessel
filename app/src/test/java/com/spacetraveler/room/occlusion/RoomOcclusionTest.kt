package com.spacetraveler.room.occlusion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 房间遮挡判定的纯函数锁（`RoomOcclusion`）。
 *
 * 这组用例钉的是**方向性**而不是数值：
 * 物体在墙前 = 可见、在墙后 = 被挡、物体自己贴着的墙不算挡、
 * 九个采样点里只要一个露头就算可见。数值（10 cm / 12 cm 边缘余量）由常量注释负责解释。
 */
class RoomOcclusionTest {

    /** 一面面向 +Z（法线朝玩家）的墙：中心 (0, 1.5, 0)，3 m 宽 × 3 m 高。 */
    private val wall =
        OccluderRect(
            center = Vec3(0f, 1.5f, 0f),
            right = Vec3.RIGHT,
            up = Vec3.UP,
            halfWidth = 1.5f,
            halfHeight = 1.5f,
        )

    @Test
    fun `眼位与物在同侧时可见`() {
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(0f, 1.5f, 1f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
        assertTrue(RoomOcclusion.anyVisible(eye, RoomOcclusion.samplesOf(target, Vec3(0.1f, 0.1f, 0.1f)), listOf(wall)))
    }

    @Test
    fun `物在墙后时被挡`() {
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(0f, 1.5f, -0.5f)
        assertTrue(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
        assertFalse(RoomOcclusion.anyVisible(eye, RoomOcclusion.samplesOf(target, Vec3(0.1f, 0.1f, 0.1f)), listOf(wall)))
    }

    @Test
    fun `物贴在墙前不算被挡`() {
        // 物体中心在墙前 5 cm：交点距采样点不足 12 cm，判可见（否则挂墙物件永远消失）
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(0f, 1.5f, 0.05f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
    }

    @Test
    fun `物在墙外的宽度之外可见`() {
        // 墙只覆盖 |x| <= 1.5 m；物体在 x = 3 m、z = -0.5，虽然"隔着墙面所在平面"但出了矩形
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(3f, 1.5f, -0.5f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
    }

    @Test
    fun `物在墙外的高度之外可见`() {
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(0f, 4.2f, -0.5f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
    }

    @Test
    fun `半个身子探出墙角时仍然可见`() {
        // 中心在墙后，但包围盒右缘探到 x = 1.6 m > 半宽 1.5 m
        val eye = Vec3(0f, 1.5f, 2f)
        val center = Vec3(1.45f, 1.5f, -0.3f)
        val samples = RoomOcclusion.samplesOf(center, Vec3(0.3f, 0.3f, 0.3f))
        assertTrue(RoomOcclusion.anyVisible(eye, samples, listOf(wall)))
    }

    @Test
    fun `没有墙时一律可见`() {
        val eye = Vec3(0f, 1.5f, 2f)
        val target = Vec3(0f, 1.5f, -3f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, emptyList()))
        assertTrue(RoomOcclusion.anyVisible(eye, emptyList(), emptyList()))
    }

    @Test
    fun `眼位落在墙面所在平面上时不判平行穿透`() {
        // 眼位在墙面内、目标在墙后：线段端点就是面内一点，t=0，被"眼位最小距离"挡掉
        val eye = Vec3(0f, 1.5f, 0f)
        val target = Vec3(0f, 1.5f, -1f)
        assertFalse(RoomOcclusion.isBlocked(eye, target, listOf(wall)))
    }

    @Test
    fun `斜墙的遮挡仍然成立`() {
        // 倾斜 45° 的墙：法线 (0, 0.707, 0.707)，半个 2 m × 2 m 方板
        val normal = Vec3(0f, 0.70710678f, 0.70710678f)
        val right = Vec3.cross(Vec3.UP, normal).normalized()
        val up = Vec3.cross(normal, right).normalized()
        val tilted = OccluderRect(Vec3(0f, 1.5f, 0f), right, up, 2f, 2f)
        val eye = Vec3(0f, 1.5f, 2f)
        val behind = Vec3(0f, 1.5f, -1f)
        assertTrue(RoomOcclusion.isBlocked(eye, behind, listOf(tilted)))
    }
}
