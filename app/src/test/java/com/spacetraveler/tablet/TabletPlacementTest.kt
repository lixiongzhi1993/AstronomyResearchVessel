package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板"摆到玩家附近"的几何测试（纯 Kotlin）。
 *
 * 断言**方向、水平距离落在可读区间、朝向恒定水平**，不写死实现里的米数：
 * 距离常量（视场推导得出）以后可能微调，测试应继续成立。
 */
class TabletPlacementTest {

    @Test
    fun `tablet sits in front of a player looking along minus Z`() {
        val head = Vec3(0f, 1.6f, 0f)
        val pose = tabletPoseNearViewer(head, Vec3.FORWARD)

        assertEquals(0f, pose.positionM.x, 1e-4f)
        assertTrue("平板应在正前方（−Z）", pose.positionM.z < -0.4f)
        assertTrue("平板应略低于视线", pose.positionM.y < head.y)
        // 平板正面朝玩家：与玩家前向相反
        assertEquals(0f, pose.facing.x, 1e-4f)
        assertEquals(1f, pose.facing.z, 1e-4f)
    }

    @Test
    fun `tablet follows the player when they face plus X`() {
        val head = Vec3(1.2f, 1.6f, -0.5f)
        val pose = tabletPoseNearViewer(head, Vec3(1f, 0f, 0f))

        assertTrue("平板应在玩家 +X 一侧", pose.positionM.x > head.x + 0.4f)
        assertEquals("前向在 +X 时不应改变 Z", head.z, pose.positionM.z, 1e-4f)
        assertEquals(-1f, pose.facing.x, 1e-4f)
    }

    @Test
    fun `looking straight down still places the tablet horizontally ahead`() {
        // 低头到 −90°：头前向的水平分量为 0，必须退回 Stage 正前方而不是放到脚下
        val head = Vec3(0f, 1.6f, 0f)
        val pose = tabletPoseNearViewer(head, Vec3(0f, -1f, 0f))

        assertEquals(0f, pose.positionM.x, 1e-4f)
        assertTrue("平板应在 −Z 前方", pose.positionM.z < -0.4f)
        assertEquals(1f, pose.facing.z, 1e-4f)
    }

    @Test
    fun `facing is a horizontal unit vector and position stays at the horizontal distance`() {
        val head = Vec3(0f, 1.6f, 0f)
        val pose = tabletPoseNearViewer(head, Vec3(0.3f, 0.9f, -0.4f))

        assertEquals(1f, pose.facing.length(), 1e-4f)
        assertEquals(0f, pose.facing.y, 1e-5f)

        val horizontalDistance =
            kotlin.math.hypot(
                (pose.positionM.x - head.x).toDouble(),
                (pose.positionM.z - head.z).toDouble(),
            )
        assertTrue("水平距离应仍是一臂远（0.5–1.0 m）", horizontalDistance in 0.5..1.0)
    }

    @Test
    fun `zero head position from the emulator falls back to standing eye height`() {
        // 实测模拟器 6.1.0/6.1.9：`start()` 之后的第一次读取 position 是 (0,0,0) 占位
        // （约 1 s 后才是真实眼高，见 KB C34），这一档必须能兜住
        val usable = usableHeadPose(HeadPose(Vec3.ZERO, Vec3.FORWARD))

        assertEquals(0f, usable.positionM.x, 1e-4f)
        assertEquals(0f, usable.positionM.z, 1e-4f)
        assertEquals(1.6f, usable.positionM.y, 1e-4f)
    }

    @Test
    fun `implausibly low eye height keeps the horizontal position`() {
        val usable = usableHeadPose(HeadPose(Vec3(1.2f, 0.2f, -0.4f), Vec3.FORWARD))

        assertEquals(1.2f, usable.positionM.x, 1e-4f)
        assertEquals(-0.4f, usable.positionM.z, 1e-4f)
        assertEquals(1.6f, usable.positionM.y, 1e-4f)
    }

    @Test
    fun `a plausible head pose passes through unchanged`() {
        val original = HeadPose(Vec3(0.4f, 1.55f, -0.9f), Vec3(0f, 0f, -1f))
        assertEquals(original, usableHeadPose(original))
    }
}
