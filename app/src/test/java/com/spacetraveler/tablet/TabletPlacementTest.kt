package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板"摆到玩家附近"的几何测试（纯 Kotlin）。
 *
 * ## 断言的是**方位**，不是米数
 *
 * 2026-11-19 第 5b 条把舱内装置的默认位置改成"中间 45° 全角视野清空、均匀分在玩家两侧"，
 * 平板从"正前方"移到**右手侧 45°**（见 `CABIN_SIDE_AZIMUTH_DEGREES`）。
 * 所以这里断言的是"相对玩家的方位角"与"在右手侧"，而不是写死坐标 ——
 * 距离（0.80 m）与下沉量（8 cm）仍可能按视场微调，方位角才是产品口径。
 */
class TabletPlacementTest {
    @Test fun trackedHeadingMatchesTheNormalizedOrientation() {
        val rotation = com.spacetraveler.math.FlightQuat.fromLocalEuler(0.7f, -1.14f, 0.3f)
        val sample = rotation.copy(x=rotation.x*.95f, y=rotation.y*.95f, z=rotation.z*.95f, w=rotation.w*.95f)
        val raw = HeadPose.tracked(Vec3(0.45f, 1.26f, -1.7f), sample)!!
        assertTrue((raw.forward - raw.rotation.rotate(Vec3.FORWARD)).length() < 1e-5f)
        assertTrue((raw.forward - rotation.rotate(Vec3.FORWARD)).length() < 1e-5f)
        org.junit.Assert.assertNull(HeadPose.tracked(raw.positionM, sample.copy(w=Float.NaN)))
    }


    @Test
    fun `tablet sits on the right side outside the central cone`() {
        val head = Vec3(0f, 1.6f, 0f)
        val pose = tabletPoseNearViewer(head, Vec3.FORWARD)

        // 正前方 −Z、右手 +X：默认方位 +45° ⇒ |x| 与 |z| 同量级
        assertTrue("平板应在玩家右手侧（+X）", pose.positionM.x > 0.4f)
        assertTrue("平板应在正前方一侧（−Z）", pose.positionM.z < -0.4f)
        assertTrue("平板应略低于视线", pose.positionM.y < head.y)
        assertEquals(
            "默认方位应是 45°（让开中间 45° 全角视野）",
            azimuthDegrees(pose.positionM, head, Vec3.FORWARD),
            CABIN_SIDE_AZIMUTH_DEGREES.toDouble(),
            AZIMUTH_EPSILON_DEGREES,
        )
        // 平板正面朝玩家：与"头 → 平板"的水平方向相反
        assertTrue("平板正面应朝玩家（x 分量朝内）", pose.facing.x < -0.4f)
        assertTrue("平板正面应朝玩家（z 分量朝后）", pose.facing.z > 0.4f)
    }

    @Test
    fun `tablet follows the player when they face plus X`() {
        val head = Vec3(1.2f, 1.6f, -0.5f)
        val pose = tabletPoseNearViewer(head, Vec3(1f, 0f, 0f))

        // 面向 +X 时右手边是 +Z：平板转到那一侧，而不是继续留在世界 −Z
        assertTrue("平板应在玩家 +X 一侧", pose.positionM.x > head.x + 0.4f)
        assertTrue("平板应转到玩家右手侧（+Z）", pose.positionM.z > head.z + 0.4f)
        assertEquals(
            "方位仍应是 45°（跟着头转向，不跟世界轴）",
            azimuthDegrees(pose.positionM, head, Vec3(1f, 0f, 0f)),
            CABIN_SIDE_AZIMUTH_DEGREES.toDouble(),
            AZIMUTH_EPSILON_DEGREES,
        )
    }

    @Test
    fun `looking straight down still places the tablet horizontally ahead`() {
        // 低头到 −90°：头前向的水平分量为 0，必须退回 Stage 正前方（并且仍让开中央视野），
        // 而不是把平板放到脚下的地板里 —— 那时玩家连面板边都看不到
        val head = Vec3(0f, 1.6f, 0f)
        val pose = tabletPoseNearViewer(head, Vec3(0f, -1f, 0f))

        assertTrue("平板应在玩家右手侧", pose.positionM.x > 0.4f)
        assertTrue("平板应在 −Z 前方", pose.positionM.z < -0.4f)
        assertTrue("平板不该沉到脚下", pose.positionM.y < head.y && pose.positionM.y > head.y - 0.3f)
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

    @Test
    fun `半躺坐姿的低头位按原值使用而不是抬回站姿眼高`() {
        // 2026-12-08 真机：用户半躺在椅子上，头显（头部中心）报到 0.72 m。
        // 旧下限 0.9 m 会把它当成平台坏数据、抬回 1.6 m 兜底 ⇒ HUD 悬在头顶且不再跟头。
        val seated = HeadPose(Vec3(0.2f, 0.72f, 0.36f), Vec3(0f, 0f, -1f))
        val usable = usableHeadPose(seated)
        assertEquals("坐姿头位必须原样使用：${usable.positionM.describe()}", seated, usable)
    }

    @Test
    fun `平台把高度报成地面时仍抬回默认眼高`() {
        // 与上一条的边界：Y 报到地面（0.2 m）仍然只可能是平台坏值，不能当"半躺"
        val usable = usableHeadPose(HeadPose(Vec3(1.2f, 0.2f, -0.4f), Vec3.FORWARD))
        assertEquals(1.6f, usable.positionM.y, 1e-4f)
    }

    /**
     * "头 → 装置"的水平方位角（度，右正左负）。
     *
     * @param positionM 装置位置（Stage 坐标，米）
     * @param headPositionM 玩家眼位（米）
     * @param flatForward 玩家前向（只用其水平分量；退化时按 Stage 正前方）
     */
    private fun azimuthDegrees(positionM: Vec3, headPositionM: Vec3, flatForward: Vec3): Double {
        val offsetX = positionM.x - headPositionM.x
        val offsetZ = positionM.z - headPositionM.z
        val length = kotlin.math.hypot(offsetX.toDouble(), offsetZ.toDouble())
        if (length < AZIMUTH_EPSILON_DEGREES) return Double.NaN
        val forward =
            Vec3(flatForward.x, 0f, flatForward.z)
                .normalized()
                .let { if (it.lengthSquared() < 1e-6f) Vec3.FORWARD else it }
        val forwardX = forward.x.toDouble()
        val forwardZ = forward.z.toDouble()
        val dot = forwardX * offsetX + forwardZ * offsetZ
        val cross = forwardX * offsetZ - forwardZ * offsetX
        return Math.toDegrees(kotlin.math.atan2(cross, dot))
    }

    companion object {
        /** 方位角断言的容差（度）：纯三角函数，浮点误差远小于它。 */
        private const val AZIMUTH_EPSILON_DEGREES = 1e-3
    }
}
