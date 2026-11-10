package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 面板摆位与跟随阻尼的单测（2026-11-03 起：**朝向固定、只跟位置**）。
 *
 * ## 为什么这些必须锁住
 *
 * 面板的位置**看不到也测不了**：模拟器截图拿不到空间层（KB C20），
 * 一旦符号写反（例如"右前方"变成左后方），面板会挂在玩家脑后，
 * 只能靠真人戴头显才发现。所以把四件事做成可断言的：
 * 1. 方位角决定位置：+25° 在右前方、距离等于常量；
 * 2. **姿态与头朝向无关**（用户拍板的"朝向固定"），且位置随头平移；
 * 3. 三个轴正交、上方向恒朝世界 +Y（抬头低头不翻转）；
 * 4. 阻尼与帧率无关（30 Hz 与 72 Hz 走同样秒数应得到同样的滞后）。
 */
class HudPanelSpecTest {

    /** 观察者：站在原点、看向 Stage 正前方（−Z）。 */
    private val viewer = HudViewerPose(eyeM = Vec3(0f, 1.6f, 0f), forward = Vec3.FORWARD, up = Vec3.UP)

    @Test
    fun `面板落在右前下方并保持一臂距离`() {
        val pose = hudPanelTargetPose(viewer)
        val offset = pose.centerM - viewer.eyeM
        assertTrue("方位角 +25° 应在右侧（x>0）", offset.x > 0f)
        assertTrue("仰角 −8° 应在视线下方（y<0）", offset.y < 0f)
        assertTrue("面板必须在正前方（z<0）", offset.z < 0f)
        assertEquals(
            "距离必须等于面板规格里的常量",
            HudPanelSpec.DISTANCE_M,
            offset.length(),
            1e-4f,
        )
    }

    @Test
    fun `朝向固定 转头不改变面板姿态`() {
        // 玩家把头转向左边 60°、低头 20°：面板的位置与朝向都必须一模一样
        val turned =
            HudViewerPose(
                eyeM = viewer.eyeM,
                forward = (Vec3.FORWARD * 0.47f + Vec3.RIGHT * -0.81f + Vec3.UP * -0.34f).normalized(),
                up = Vec3.UP,
            )
        val neutral = hudPanelTargetPose(viewer)
        val turnedPose = hudPanelTargetPose(turned)
        assertEquals("位置不该跟着头转", neutral.centerM, turnedPose.centerM)
        assertEquals("朝向不该跟着头转", neutral.toEye, turnedPose.toEye)
        assertEquals("上方向不该跟着头转", neutral.upAxis, turnedPose.upAxis)
    }

    @Test
    fun `位置跟头平移 位移相同`() {
        // 玩家往右、往上各走 0.4 m / 0.1 m：面板必须整体跟着挪同样的量
        val moved = HudViewerPose(eyeM = viewer.eyeM + Vec3(0.4f, 0.1f, -0.2f), forward = Vec3.FORWARD)
        val delta = hudPanelTargetPose(moved).centerM - hudPanelTargetPose(viewer).centerM
        assertEquals(0.4f, delta.x, 1e-4f)
        assertEquals(0.1f, delta.y, 1e-4f)
        assertEquals(-0.2f, delta.z, 1e-4f)
    }

    @Test
    fun `方位角能绕头转到身后`() {
        val behind = hudPanelTargetPose(viewer, azimuthDegrees = 180f)
        val offset = behind.centerM - viewer.eyeM
        assertTrue("180° 应落在身后（z>0）", offset.z > 0f)
        assertEquals("半径不随方位变化", HudPanelSpec.DISTANCE_M, offset.length(), 1e-3f)

        val left = hudPanelTargetPose(viewer, azimuthDegrees = -90f)
        assertTrue("−90° 应落在左手边（x<0）", (left.centerM - viewer.eyeM).x < 0f)
    }

    @Test
    fun `方位角超界被钳住`() {
        val clampedHigh = hudPanelTargetPose(viewer, azimuthDegrees = 720f)
        val at180 = hudPanelTargetPose(viewer, azimuthDegrees = 180f)
        assertEquals("超出 +180° 必须钳到 +180°", at180.centerM, clampedHigh.centerM)
        val clampedLow = hudPanelTargetPose(viewer, azimuthDegrees = -720f)
        assertEquals(
            "超出 −180° 必须钳到 −180°",
            hudPanelTargetPose(viewer, azimuthDegrees = -180f).centerM,
            clampedLow.centerM,
        )
    }

    @Test
    fun `三个轴是单位正交基 且上方向恒定朝上`() {
        // 方位从 −180° 扫到 +180°：任何方位下实体基都必须正交，否则文字会被斜切
        var azimuth = -180f
        while (azimuth <= 180f) {
            val pose = hudPanelTargetPose(viewer, azimuth)
            assertEquals(1f, pose.toEye.length(), 1e-4f)
            assertEquals(1f, pose.upAxis.length(), 1e-4f)
            assertEquals(
                "上方向必须与正面正交（方位 $azimuth）",
                0f,
                Vec3.dot(pose.toEye, pose.upAxis),
                1e-4f,
            )
            assertEquals(1f, pose.rightAxis().length(), 1e-4f)
            assertEquals(0f, Vec3.dot(pose.toEye, pose.rightAxis()), 1e-4f)
            assertTrue("上方向必须朝世界 +Y（不翻滚）", pose.upAxis.y > 0f)
            azimuth += 30f
        }
    }

    @Test
    fun `方位滑块的位置与角度互逆`() {
        for (degrees in listOf(-180f, -90f, 0f, 25f, 90f, 180f)) {
            val fraction = HudPanelSpec.azimuthFractionOf(degrees)
            assertTrue("归一化位置必须在 0..1（$degrees → $fraction）", fraction in 0f..1f)
            assertEquals("往返必须回到原角度", degrees, HudPanelSpec.azimuthOfFraction(fraction), 1e-3f)
        }
        assertEquals("0 在中间", 0.5f, HudPanelSpec.azimuthFractionOf(0f), 1e-4f)
    }

    @Test
    fun `默认方位就是滑块读数`() {
        // 面板默认 +25°，滑块必须画在那个位置，而不是停在中间（否则一开机就像被人拖过）
        val fraction = HudPanelSpec.azimuthFractionOf(HudPanelSpec.DEFAULT_AZIMUTH_DEGREES)
        assertNotEquals("默认值不该正好落在滑块中点", 0.5f, fraction, 1e-3f)
        assertEquals(
            HudPanelSpec.DEFAULT_AZIMUTH_DEGREES,
            HudPanelSpec.azimuthOfFraction(fraction),
            1e-3f,
        )
    }

    @Test
    fun `阻尼在首帧直接取目标`() {
        val target = hudPanelTargetPose(viewer)
        assertEquals(target, followHudPanelPose(previous = null, target = target, deltaSeconds = 0.016f))
    }

    @Test
    fun `阻尼随秒数收敛而与帧率无关`() {
        val target = hudPanelTargetPose(viewer)
        // 起点：面板在玩家前一米（模拟"玩家突然往前走了 1 m"）
        val start =
            hudPanelTargetPose(HudViewerPose(eyeM = Vec3(0f, 1.6f, 1f), forward = Vec3.FORWARD))

        // 60 Hz 走 0.5 s
        var sixty = start
        repeat(30) { sixty = followHudPanelPose(sixty, target, 1f / 60f) }
        // 30 Hz 走同样 0.5 s
        var thirty = start
        repeat(15) { thirty = followHudPanelPose(thirty, target, 1f / 30f) }

        val errorSixty = (sixty.centerM - target.centerM).length()
        val errorThirty = (thirty.centerM - target.centerM).length()
        // 起点离目标 1 m：0.5 s = 2.5τ，剩余比例 e^-2.5 ≈ 8.2%，所以误差约 8 cm
        assertTrue("0.5 s ≈ 2.5τ 应已跟到 ~10 cm 以内（误差 $errorSixty）", errorSixty < 0.10f)
        assertTrue(
            "30 Hz 与 60 Hz 走同样秒数应给出同样的滞后（$errorSixty vs $errorThirty）",
            abs(errorSixty - errorThirty) < 0.01f,
        )
    }

    @Test
    fun `阻尼在 dt 为零时保持上一帧`() {
        val previous = hudPanelTargetPose(HudViewerPose(eyeM = Vec3(1f, 1.6f, 0f), forward = Vec3.FORWARD))
        val target = hudPanelTargetPose(viewer)
        assertEquals(previous, followHudPanelPose(previous, target, deltaSeconds = 0f))
        assertEquals(previous, followHudPanelPose(previous, target, deltaSeconds = -1f))
    }

    @Test
    fun `阻尼会保留水平不翻转`() {
        // 从"身后"追到"前方"：插值路径会穿过侧面，上方向必须始终朝上
        var pose = hudPanelTargetPose(viewer, azimuthDegrees = 180f)
        val target = hudPanelTargetPose(viewer, azimuthDegrees = 0f)
        repeat(60) {
            pose = followHudPanelPose(pose, target, 1f / 60f)
            assertTrue("上方向必须始终朝世界 +Y", pose.upAxis.y > 0f)
            assertEquals("插值后的上方向仍要正交", 0f, Vec3.dot(pose.toEye, pose.upAxis), 1e-3f)
        }
    }
}
