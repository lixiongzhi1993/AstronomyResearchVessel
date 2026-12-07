package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 微波背景球壳的显隐口径（负责人 2026-12-04：「星图放大后，微波背景辐射球壳应该消失隐藏」）。
 *
 * 判据只有一条：**家位不透明、放大就淡出、放大到位完全不画**。
 * 数值都是纯函数，渲染层只读结果。
 */
class ImmersiveShellVisibilityTest {

    private val homeRadiusM = ImmersiveChartParams.DEFAULT.markedStructureRadiusM

    @Test
    fun `家位半径时球壳完全显示`() {
        assertEquals(1f, ImmersiveShellVisibility.opacityForZoom(homeRadiusM, homeRadiusM), 1e-6f)
    }

    @Test
    fun `半径小于家位时球壳仍然完全显示`() {
        assertEquals(1f, ImmersiveShellVisibility.opacityForZoom(homeRadiusM, homeRadiusM * 0.8), 1e-6f)
    }

    @Test
    fun `放大一半区间时球壳半透明`() {
        val half = homeRadiusM * (1.0 + (ImmersiveShellVisibility.ZOOM_HIDDEN_RATIO - 1.0) * 0.5)
        assertEquals(0.5f, ImmersiveShellVisibility.opacityForZoom(homeRadiusM, half), 1e-6f)
    }

    @Test
    fun `放大到选中半径上限时球壳完全不画`() {
        // 选中缩放上限 = 边界 × 1.05；这里直接用 1.10 倍的家位半径
        val max = homeRadiusM * ImmersiveShellVisibility.ZOOM_HIDDEN_RATIO
        val opacity = ImmersiveShellVisibility.opacityForZoom(homeRadiusM, max)
        assertEquals(0f, opacity, 1e-6f)
        assertFalse(ImmersiveShellVisibility.visible(opacity))
    }

    @Test
    fun `展开过渡前半程球壳仍显示 后四成淡到零`() {
        assertEquals(1f, ImmersiveShellVisibility.opacityForExpand(0.0), 1e-6f)
        // 加载阶段恒为 0 进度：球壳必须还在（否则加载期间画面是空的）
        assertEquals(1f, ImmersiveShellVisibility.opacityForExpand(ImmersiveShellVisibility.EXPAND_FADE_START), 1e-6f)
        val mid = (ImmersiveShellVisibility.EXPAND_FADE_START + 1.0) * 0.5
        assertEquals(0.5f, ImmersiveShellVisibility.opacityForExpand(mid), 1e-6f)
        val end = ImmersiveShellVisibility.opacityForExpand(1.0)
        assertEquals(0f, end, 1e-6f)
        assertFalse(ImmersiveShellVisibility.visible(end))
    }

    @Test
    fun `退化输入不会把球壳永久隐藏`() {
        assertEquals(1f, ImmersiveShellVisibility.opacityForZoom(0.0, 0.2), 1e-6f)
        assertEquals(1f, ImmersiveShellVisibility.opacityForZoom(-0.2, 0.2), 1e-6f)
        assertEquals(1f, ImmersiveShellVisibility.opacityForZoom(homeRadiusM, Double.NaN), 1e-6f)
        assertEquals(1f, ImmersiveShellVisibility.opacityForExpand(Double.NaN), 1e-6f)
    }

    @Test
    fun `可见阈值高于零 避免依赖低 alpha 混合`() {
        assertTrue(ImmersiveShellVisibility.visible(1f))
        assertTrue(ImmersiveShellVisibility.visible(ImmersiveShellVisibility.HIDDEN_EPSILON + 0.01f))
        assertFalse(ImmersiveShellVisibility.visible(ImmersiveShellVisibility.HIDDEN_EPSILON))
        assertFalse(ImmersiveShellVisibility.visible(0f))
    }
}
