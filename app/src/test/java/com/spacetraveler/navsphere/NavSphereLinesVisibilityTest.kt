package com.spacetraveler.navsphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 球面线条总开关的锁（BUG-0162 / BUG-0301）。
 *
 * ## 为什么必须在 JVM 上锁死
 *
 * 同一个根因出现过两次：
 *
 * 1. 2026-11-21（BUG-0162）：`hud hide` 与球面线条共用一道门，录像脚本为了不拍到
 *    2D 面板必须 `hud hide`，代价是准星 / 逃逸圈整层消失。当时的修法是加 override，
 *    **默认值仍是 `!hudPanelHidden`**。
 * 2. 2026-12-08（BUG-0301，真机）：玩家用剑指上滑收起四屏 → `hudPanelHidden = true`
 *    → 准星、逃逸圈、目标箭头、读数一起被收掉。用户原话「玩家 hud 仅那 4 块 hud 显示屏」。
 *
 * 所以现在锁的不是"override 能不能救"，而是**默认值本身**：
 * 没有显式开关时球面装饰层必须常显，四屏怎么隐都不影响它。
 */
class NavSphereLinesVisibilityTest {

    @Test
    fun `默认常显且与四屏显隐无关`() {
        assertTrue(
            "玩家手势收起四屏时准星必须仍然在（BUG-0301 的判据）",
            navSphereLinesVisible(override = null),
        )
    }

    @Test
    fun `显式开等于默认`() {
        assertTrue(navSphereLinesVisible(override = true))
    }

    @Test
    fun `显式关才收掉`() {
        assertFalse(
            "干净场景只能由 `nav lines off` 显式要求，不能被别的开关连带",
            navSphereLinesVisible(override = false),
        )
    }

    @Test
    fun `读数文本与确认行同口径`() {
        // 2026-11-21 实测两处写成 `跟随HUD` / `跟随 HUD`，录像脚本按文本判断会漏匹配
        assertEquals("开（强制）", navLinesModeText(override = true))
        assertEquals("关（强制）", navLinesModeText(override = false))
        assertEquals("开（默认）", navLinesModeText(override = null))
    }

    @Test
    fun `球面装饰层整组随同一个开关`() {
        // 准星 / 逃逸圈 / 目标箭头 / 光点 / 读数 / 跃迁提示必须同进同退：
        // 只藏线条而留下读数，会在眼前留一块孤立的字（BUG-0162 的教训）
        val state =
            NavSphereRenderState(
                centerM = com.spacetraveler.math.Vec3(0f, 0f, 0f),
                modelAttitude = com.spacetraveler.math.FlightQuat.IDENTITY,
                skyRotation = com.spacetraveler.math.FlightQuat.IDENTITY,
                radiusM = 1f,
                anchorVisible = false,
                linesVisible = false,
                escapeAxisUniverseDirection = com.spacetraveler.math.Vec3.FORWARD,
                escapeHalfAngleDegrees = 30f,
                escapeAligned = false,
            )
        val hidden = navSphereLayerVisibility(state)
        assertFalse("显式关掉时准星不画", hidden.reticle)
        assertFalse("显式关掉时逃逸圈不画", hidden.escapeRing)
    }
}
