package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [EgressPrompt] 与 [PortalPlacement.defaultHatchSpot] 的纯函数口径。
 *
 * 这两块一个管"弹窗什么时候出现、点哪里算确认"，一个管"圆形盖摆在哪"，
 * 都不碰 SDK，所以出舱链路的第一道验收放在 JVM 上，模拟器只验"看起来对不对"。
 */
class EgressPromptTest {

    // ---- 出舱弹窗：进入 / 退出迟滞 ----

    @Test
    fun `出舱 站在内盘半径内就显示`() {
        val decision = EgressPrompt.update(EgressPromptKind.EGRESS, 0.44, wasVisible = false)
        assertTrue("0.44 m 在 0.45 m 进入半径内", decision.visible)
        assertEquals(EgressPromptKind.EGRESS, decision.kind)
    }

    @Test
    fun `出舱 刚超出进入半径但还在退出半径内 未显示时不弹`() {
        val decision = EgressPrompt.update(EgressPromptKind.EGRESS, 0.50, wasVisible = false)
        assertFalse("没有先站进去，0.50 m 不该突然弹出来", decision.visible)
    }

    @Test
    fun `出舱 已显示后走到退出半径内不消失`() {
        val decision = EgressPrompt.update(EgressPromptKind.EGRESS, 0.50, wasVisible = true)
        assertTrue("0.50 m ≤ 0.51 m 退出半径，弹窗必须保持", decision.visible)
    }

    @Test
    fun `出舱 走出退出半径才消失`() {
        val justInside = EgressPrompt.update(EgressPromptKind.EGRESS, 0.51, wasVisible = true)
        assertTrue("正好 0.51 m 仍在退出半径上", justInside.visible)
        val outside = EgressPrompt.update(EgressPromptKind.EGRESS, 0.52, wasVisible = true)
        assertFalse("0.52 m 超过退出半径（台子边缘），弹窗消失", outside.visible)
    }

    // ---- 回舱弹窗：另一组半径 ----

    @Test
    fun `回舱 走进光束半径即刻显示`() {
        assertTrue(EgressPrompt.update(EgressPromptKind.BOARD, 0.55, wasVisible = false).visible)
        assertFalse(EgressPrompt.update(EgressPromptKind.BOARD, 0.56, wasVisible = false).visible)
    }

    @Test
    fun `回舱 离开光束后按更大退出半径保持`() {
        assertTrue(EgressPrompt.update(EgressPromptKind.BOARD, 0.60, wasVisible = true).visible)
        assertFalse(EgressPrompt.update(EgressPromptKind.BOARD, 0.61, wasVisible = true).visible)
    }

    // ---- 退化输入 ----

    @Test
    fun `没有要问的事时永不显示`() {
        assertFalse(EgressPrompt.update(EgressPromptKind.NONE, 0.0, wasVisible = true).visible)
        assertFalse(EgressPrompt.update(EgressPromptKind.NONE, 10.0, wasVisible = false).visible)
    }

    @Test
    fun `距离非法按不在范围处理`() {
        assertFalse(EgressPrompt.update(EgressPromptKind.EGRESS, Double.NaN, wasVisible = true).visible)
        assertFalse(EgressPrompt.update(EgressPromptKind.EGRESS, -0.1, wasVisible = true).visible)
    }

    // ---- 按钮命中（2026-12-11 起只有一个居中「确认」） ----

    @Test
    fun `按钮区中央命中确认`() {
        assertEquals(EgressPromptButton.CONFIRM, EgressPrompt.buttonAt(0.50f, 0.75f))
        assertEquals(EgressPromptButton.CONFIRM, EgressPrompt.buttonAt(0.30f, 0.62f))
        assertEquals(EgressPromptButton.CONFIRM, EgressPrompt.buttonAt(0.70f, 0.88f))
    }

    @Test
    fun `按钮两侧留白不再命中 取消只能靠离开范围`() {
        assertNull("左侧留白不是按钮", EgressPrompt.buttonAt(0.20f, 0.75f))
        assertNull("右侧留白不是按钮", EgressPrompt.buttonAt(0.80f, 0.75f))
        assertNull("左边界外", EgressPrompt.buttonAt(0.259f, 0.75f))
        assertNull("右边界外", EgressPrompt.buttonAt(0.741f, 0.75f))
    }

    @Test
    fun `标题区与面板外都不是按钮`() {
        assertNull("v=0.30 在标题区", EgressPrompt.buttonAt(0.50f, 0.30f))
        assertNull("v=0.95 在按钮下沿之外", EgressPrompt.buttonAt(0.50f, 0.95f))
        assertNull("u<0 在面板外", EgressPrompt.buttonAt(-0.01f, 0.75f))
        assertNull("u>1 在面板外", EgressPrompt.buttonAt(1.01f, 0.75f))
    }

    // ---- 圆形出舱盖摆放 ----

    /** 4 × 4 m 地板，中心原点，y = 0.39（模拟器实测地板高度）。 */
    private fun hatchSpot(
        playerX: Double = 0.0,
        playerZ: Double = 0.0,
        forwardX: Double = 0.0,
        forwardZ: Double = -1.0,
        floorHalfWidthM: Double = 2.0,
        floorHalfDepthM: Double = 2.0,
        floorCenterX: Double = 0.0,
        floorCenterZ: Double = 0.0,
    ): PortalSpot =
        PortalPlacement.defaultHatchSpot(
            playerFloor = HorizontalPoint(playerX, playerZ),
            forward = HorizontalPoint(forwardX, forwardZ),
            floorCenter = HorizontalPoint(floorCenterX, floorCenterZ),
            floorHalfWidthM = floorHalfWidthM,
            floorHalfDepthM = floorHalfDepthM,
            floorYM = 0.39,
        )

    @Test
    fun `圆盖默认在玩家正前方一点二米`() {
        val spot = hatchSpot()
        assertEquals(0.0, spot.centerM.xM, 1e-6)
        assertEquals(-PortalPlacement.HATCH_DEFAULT_DISTANCE_M, spot.centerM.zM, 1e-6)
        assertEquals(0.39, spot.floorYM, 1e-9)
        assertTrue("4 m 地板放得下直径 1.2 m 的圆盖", spot.fitted)
        assertFalse(spot.clampedIntoFloor)
    }

    @Test
    fun `圆盖半径比对门框足迹更宽 必须整体在地板内缩区里`() {
        // 半深 1.0 m：可用 = 1.0 − 0.55 − 0.05 = 0.40 m，圆盖中心最多前移 0.40
        val spot = hatchSpot(floorHalfDepthM = 1.0)
        assertEquals(0.40, spot.distanceFromPlayerM, 1e-6)
        assertTrue("被墙截短必须标出来", spot.clampedIntoFloor)
        assertTrue("0.40 m 仍大于最小可感知距离 0.35 m", spot.fitted)
    }

    @Test
    fun `地板太浅时判为放不下 且不产生 NaN`() {
        val spot = hatchSpot(floorHalfDepthM = 0.5)
        assertEquals(0.0, spot.distanceFromPlayerM, 1e-6)
        assertFalse("圆心无处可放，不许硬塞", spot.fitted)
        assertTrue(spot.distanceFromPlayerM.isFinite())
    }

    @Test
    fun `朝向退化时用 Stage 正前方 不抛异常`() {
        val spot = hatchSpot(forwardX = 0.0, forwardZ = 0.0)
        assertEquals(-PortalPlacement.HATCH_DEFAULT_DISTANCE_M, spot.centerM.zM, 1e-6)
        assertEquals(0.0, spot.centerM.xM, 1e-6)
    }

    @Test
    fun `地板偏置时按地板中心夹 不按世界原点夹`() {
        val spot = hatchSpot(playerX = 5.0, playerZ = 5.0, floorCenterX = 5.0, floorCenterZ = 5.0)
        assertEquals(5.0, spot.centerM.xM, 1e-6)
        assertEquals(5.0 - PortalPlacement.HATCH_DEFAULT_DISTANCE_M, spot.centerM.zM, 1e-6)
    }

    // ---- 抓握拖动后的夹回（用户 2026-12-11：放手自动落地、不许卡墙里） ----

    @Test
    fun `拖动到地板外 按台子半径与边距夹回带内`() {
        // 4 × 4 m 地板：可用半宽 = 2.0 − 0.55 − 0.05 = 1.40
        val spot = hatchSpot()
        val clamped = PortalPlacement.clampHatchCenter(HorizontalPoint(9.0, -9.0), spot)
        assertEquals(1.40, clamped?.xM ?: Double.NaN, 1e-6)
        assertEquals(-1.40, clamped?.zM ?: Double.NaN, 1e-6)
    }

    @Test
    fun `拖动仍在地板内 位置原样保留`() {
        val spot = hatchSpot()
        val clamped = PortalPlacement.clampHatchCenter(HorizontalPoint(0.8, -1.1), spot)
        assertEquals(0.8, clamped?.xM ?: Double.NaN, 1e-6)
        assertEquals(-1.1, clamped?.zM ?: Double.NaN, 1e-6)
    }

    @Test
    fun `地板小到放不下台子时 抓握夹回返回空`() {
        // 半深 0.5 m < 0.55 + 0.05：任何位置都会卡墙，必须拒绝而不是硬塞
        val spot = hatchSpot(floorHalfDepthM = 0.5)
        assertNull(PortalPlacement.clampHatchCenter(HorizontalPoint(0.0, 0.0), spot))
    }
}
