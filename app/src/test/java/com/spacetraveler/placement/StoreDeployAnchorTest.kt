package com.spacetraveler.placement

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 商城召唤物落点（`StoreDeployLayout`）的 JVM 用例。
 *
 * 锁的是 2026-12-11 负责人给出的三条口径，而不是当时的数值：
 * 1. **与平板保持相同高度**（花盆底面 / 栖杆底面 / 唱片机中心都在平板中心的高度上）；
 * 2. **落在平板附近且水平**（横向取屏幕右手边、底面不跟平板倾斜）；
 * 3. 三件同时在场时**互不重叠**（否则"东西出来了"看起来更像"东西叠在一起"）。
 */
class StoreDeployAnchorTest {

    /** 玩家站在原点朝 −Z，平板按默认摆位放在右前方 45°、0.80 m、中心高 1.52 m。 */
    private val frame =
        TabletDeployFrame(
            centerM = Vec3(0.566f, 1.52f, -0.566f),
            facing = Vec3(-0.7071068f, 0f, 0.7071068f),
        )

    @Test fun oppositeSidesFollowTheTabletAfterTurning() {
        for (direction in listOf(frame.facing, Vec3.RIGHT, -Vec3.RIGHT, Vec3.FORWARD)) {
            val tablet = frame.copy(facing = direction)
            val right = Vec3.cross(Vec3.UP, direction).normalized()
            fun x(slot: StoreDeploySlot) = Vec3.dot(StoreDeployLayout.anchorOf(tablet, slot) - tablet.centerM, right)
            assertTrue(x(StoreDeploySlot.TURNTABLE) < -.304f)
            assertTrue(x(StoreDeploySlot.PERCH) > .304f)
        }
    }

    @Test
    fun `三格都与平板同高`() {
        StoreDeploySlot.entries.forEach { slot ->
            val anchor = StoreDeployLayout.anchorOf(frame, slot)
            assertEquals("$slot 的高度应等于平板中心", frame.centerM.y, anchor.y, 1e-5f)
        }
    }

    @Test
    fun `横向偏移落在屏幕右手边`() {
        val anchor = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.FLOWER)
        // 屏幕右手边 = UP × facing = (0.707, 0, 0.707)：横向分量应完全落在这一侧
        val lateral = Vec3.cross(Vec3.UP, frame.facing).normalized()
        val offset = Vec3(anchor.x - frame.centerM.x, 0f, anchor.z - frame.centerM.z)
        assertTrue("花应在平板右侧之外", Vec3.dot(offset, lateral) > 0.30f)
    }

    @Test
    fun `横向与拉出量按格位换算`() {
        StoreDeploySlot.entries.forEach { slot ->
            val anchor = StoreDeployLayout.anchorOf(frame, slot)
            val lateral = Vec3.cross(Vec3.UP, frame.facing).normalized()
            val offset = Vec3(anchor.x - frame.centerM.x, 0f, anchor.z - frame.centerM.z)
            assertEquals("$slot 的横向偏移", slot.lateralM, Vec3.dot(offset, lateral), 1e-4f)
            assertEquals("$slot 的拉出量", slot.pullTowardPlayerM, Vec3.dot(offset, frame.facing), 1e-4f)
        }
    }

    @Test
    fun `花与栖杆同时在场时不重叠`() {
        // 花半深 0.092 m（0.184 / 2）、栖杆半深 0.0985 m（0.197 / 2），两者沿朝玩家方向的间距
        // 必须大于半深之和，否则"花与杆插在一起"
        val flower = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.FLOWER)
        val perch = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.PERCH)
        val gap = Vec3.dot(flower - perch, frame.facing)
        assertTrue("花与杆的深度间距 = $gap m，应 > 0.19 m", gap > 0.19f)
    }

    @Test
    fun `唱片机与花和栖杆都留出一格`() {
        val turntable = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.TURNTABLE)
        val flower = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.FLOWER)
        val perch = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.PERCH)
        assertTrue("唱片机离花 = ${turntable.distanceTo(flower)} m", turntable.distanceTo(flower) > 0.36f)
        assertTrue("唱片机离杆 = ${turntable.distanceTo(perch)} m", turntable.distanceTo(perch) > 0.36f)
    }

    @Test
    fun `平板被抓到竖直朝上时仍然给出有限落点`() {
        val facingUp = frame.copy(facing = Vec3(0f, 1f, 0f))
        val anchor = StoreDeployLayout.anchorOf(facingUp, StoreDeploySlot.FLOWER)
        assertTrue(anchor.x.isFinite() && anchor.y.isFinite() && anchor.z.isFinite())
        assertEquals(frame.centerM.y, anchor.y, 1e-5f)
    }

    @Test
    fun `平板倾斜时落点仍然水平不跟着俯仰`() {
        // 平板绕屏幕右手边前倾 30°：中心高度不变，召唤物也只按水平分量定位
        val tilted = frame.copy(facing = Vec3(-0.7071068f, 0.5f, 0.7071068f))
        val flatAnchor = StoreDeployLayout.anchorOf(frame, StoreDeploySlot.FLOWER)
        val tiltedAnchor = StoreDeployLayout.anchorOf(tilted, StoreDeploySlot.FLOWER)
        assertEquals(flatAnchor.x, tiltedAnchor.x, 1e-4f)
        assertEquals(flatAnchor.z, tiltedAnchor.z, 1e-4f)
        assertEquals(flatAnchor.y, tiltedAnchor.y, 1e-5f)
    }
}
