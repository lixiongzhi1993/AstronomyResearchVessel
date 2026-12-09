package com.spacetraveler.hud.adapter

import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.interaction.HudDeckSurfaceId
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 四屏 HUD 平台可点面的命中几何（BUG-0303）。
 *
 * ## 为什么必须在 JVM 上锁
 *
 * 真机上这块面由平台的射线命中碰撞体、再把落点交回来。**几何判错的表现只有一种**：
 * 看着按钮捏合，动作落在隔壁格子 / 落在空白。它不会崩、不会报错、日志里也"处理了"，
 * 所以只能靠"给定一块面板 + 一个落点，断言判到哪块屏的哪个 uv"。
 *
 * 这里刻意不碰 SDK：`HudDeckSurface` 只吃 [HudDeckVisiblePanel] 与 `Vec3`，
 * 面板姿态可以手写（不必起场景、不必有贴图）。
 */
class HudDeckSurfaceTest {

    /** 一块正对玩家（toEye = +Z 朝玩家）、1.0 × 0.5 m 的面板，中心在 (0, 1.4, -1.0)。 */
    private val pose =
        HudPanelPose(
            centerM = Vec3(0f, 1.4f, -1f),
            // 玩家在 +Z 方向（Stage 前方是 −Z，所以朝玩家 = +Z）
            toEye = Vec3(0f, 0f, 1f),
            upAxis = Vec3(0f, 1f, 0f),
        )

    private val panel =
        HudDeckVisiblePanel(pose = pose, widthM = 1f, heightM = 0.5f)

    private fun surfaceOf(panels: Map<HudPanelSlot, HudDeckVisiblePanel> = mapOf(HudPanelSlot.HUD_1 to panel)) =
        HudDeckSurface { panels }

    @Test
    fun `面 id 与迁移账本一致`() {
        assertEquals(HudDeckSurfaceId.DECK_PANEL, surfaceOf().surfaceId)
    }

    @Test
    fun `中心点判在正中`() {
        val surface = surfaceOf()
        assertTrue("面板中心必然可点", surface.contains(pose.centerM))
        assertTrue(surface.consume(pose.centerM))
        val tap = surface.takePendingTap()
        assertNotNull("点到了就必须排队一次动作", tap)
        assertEquals(HudPanelSlot.HUD_1, tap!!.slot)
        assertEquals(0.5f, tap.point.u, 1e-4f)
        assertEquals(0.5f, tap.point.v, 1e-4f)
    }

    @Test
    fun `uv 方向与绘制一致_左上角是 0,0`() {
        val surface = surfaceOf()
        // 左上：右方向 −0.5、上方向 +0.5（右方向 = up × toEye = +X）
        val leftUp = pose.centerM + Vec3(-0.5f, 0.25f, 0f)
        assertTrue(surface.consume(leftUp))
        val tap = surface.takePendingTap()!!
        assertEquals("u=0 是左边缘", 0f, tap.point.u, 1e-4f)
        assertEquals("v=0 是上边缘", 0f, tap.point.v, 1e-4f)
    }

    @Test
    fun `面板外一点点就不算命中`() {
        val surface = surfaceOf()
        // 半宽 0.5，这里在右侧 0.55 ⇒ 界外
        assertFalse(surface.contains(pose.centerM + Vec3(0.55f, 0f, 0f)))
        assertFalse(surface.contains(pose.centerM + Vec3(0f, -0.30f, 0f)))
        assertFalse(surface.consume(pose.centerM + Vec3(0.55f, 0f, 0f)))
        assertNull("没命中就不该排队任何动作", surface.takePendingTap())
    }

    @Test
    fun `厚度带外不认_不许点穿到背后的面板`() {
        val surface = surfaceOf()
        assertFalse(
            "深 0.30 m 已经在厚度带外：这块点属于它后面的东西，不能被前面这块抢走",
            surface.contains(pose.centerM + Vec3(0f, 0f, 0.30f)),
        )
        assertTrue(
            "平台落点在碰撞盒表面上，±0.02 m 量级必须认",
            surface.contains(pose.centerM + Vec3(0f, 0f, 0.04f)),
        )
    }

    @Test
    fun `完全收起的面板不吃点击`() {
        // 收起态宽度为 0：那块位置只剩一条竖线，点它不该有任何动作
        val collapsed = panel.copy(widthM = 0f)
        val surface = surfaceOf(mapOf(HudPanelSlot.HUD_1 to collapsed))
        assertFalse(surface.contains(pose.centerM))
        // 连登记都没有（贴图还没绑上时本帧不入表）
        assertFalse(surfaceOf(emptyMap()).contains(pose.centerM))
    }

    @Test
    fun `滑动中的面板按可见四边形判命中`() {
        // 展开动画里面板贴着竖线滑出：中心沿右方向偏移 0.25、可见宽度只剩 0.5
        val sliding = panel.copy(widthM = 0.5f, centerOffsetAlongRightM = 0.25f)
        val surface = surfaceOf(mapOf(HudPanelSlot.HUD_1 to sliding))
        val visibleCenter = pose.centerM + Vec3(0.25f, 0f, 0f)
        assertTrue("可见四边形的中心可点", surface.contains(visibleCenter))
        assertFalse(
            "还没滑出来的那一半不可点（否则点到还没画出来的字）",
            surface.contains(pose.centerM + Vec3(-0.30f, 0f, 0f)),
        )
    }

    @Test
    fun `一次点击只被取走一次`() {
        val surface = surfaceOf()
        surface.consume(pose.centerM)
        assertNotNull(surface.takePendingTap())
        assertNull("同一帧不会被执行两次", surface.takePendingTap())
    }

    @Test
    fun `读数能看出有几块屏可点`() {
        val surface = surfaceOf()
        val line = surface.statusLine()
        assertTrue(line, line.contains("可点屏=1/4"))
        assertTrue(line, line.contains(HudDeckSurfaceId.DECK_PANEL))
    }
}
