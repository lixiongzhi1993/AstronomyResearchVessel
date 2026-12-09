package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 落点解析的**唯一入口**（BUG-0307 的第二条纯函数锁）。
 *
 * 锁的是"用哪一条依据给行号"这个决定：
 *
 * | 情形 | 期望 |
 * | --- | --- |
 * | 平台给到了行实体 | 用实体（`TARGET_ENTITY`），**落点再偏也不改行** |
 * | 平台没给行实体 | 用落点反推（`PANEL_POINT`） |
 * | 落点在面板外 | 没有行（`NONE`） |
 */
class TapLandingTest {

    /** 一块 1×1 m、正面 +Z（观察者在 +Z 侧）、世界 +Y 朝上的面板，中心在原点。 */
    private val panel =
        TapPanelPlane(
            centerM = Vec3.ZERO,
            toEye = Vec3(0f, 0f, 1f),
            upAxis = Vec3.UP,
            widthM = 1f,
            heightM = 1f,
        )

    /** 8 行均匀分布：v 0..1 上→下。 */
    private fun rowOfV(v: Float): Int = (v * 8f).toInt().coerceIn(0, 7)

    @Test
    fun `平台给了行实体时 落点再偏也用实体给的这一行`() {
        // 落点落在面板最下面（v≈0.9 ⇒ 第 8 行），但平台说命中的是第 2 行实体
        val landing =
            tapLandingResolve(
                targetEntityRow = 1,
                pointM = Vec3(0f, -0.4f, 0f),
                panel = panel,
                rowOfV = ::rowOfV,
            )

        assertEquals(TapLandingBasis.TARGET_ENTITY, landing.basis)
        assertEquals("行号必须来自 targetEntity，不受落点偏差影响", 1, landing.rowIndex)
        // uv 仍然要算出来：A/B 读数需要"实体行 vs 落点反推行"两个值同帧可比
        assertTrue("uv 要照常给，才能比对两条依据", landing.v > 0.8f)
    }

    @Test
    fun `没有行实体时用落点反推`() {
        val landing =
            tapLandingResolve(
                targetEntityRow = null,
                pointM = Vec3(0f, -0.4f, 0f),
                panel = panel,
                rowOfV = ::rowOfV,
            )

        assertEquals(TapLandingBasis.PANEL_POINT, landing.basis)
        assertEquals(7, landing.rowIndex)
        assertTrue(landing.v > 0.8f)
    }

    @Test
    fun `面板中心落在第 5 行 也就是 0 基的 4`() {
        val landing =
            tapLandingResolve(
                targetEntityRow = null,
                pointM = Vec3.ZERO,
                panel = panel,
                rowOfV = ::rowOfV,
            )

        assertEquals(0.5f, landing.v, 1e-4f)
        assertEquals(4, landing.rowIndex)
    }

    @Test
    fun `落点在面板外时两条依据都不可用`() {
        val landing =
            tapLandingResolve(
                targetEntityRow = null,
                pointM = Vec3(5f, 0f, 0f),
                panel = panel,
                rowOfV = ::rowOfV,
            )

        assertEquals(TapLandingBasis.NONE, landing.basis)
        assertNull(landing.rowIndex)
        assertTrue("没有面板坐标时必须给 NaN，不能拿 0 冒充左上角", landing.u.isNaN())
    }

    @Test
    fun `离面太远不算落在面板上`() {
        // 面板厚度半带是 0.05 m；0.2 m 前方已经是另一块面的空间
        val landing =
            tapLandingResolve(
                targetEntityRow = null,
                pointM = Vec3(0f, 0f, 0.2f),
                panel = panel,
                rowOfV = ::rowOfV,
            )

        assertEquals(TapLandingBasis.NONE, landing.basis)
    }

    @Test
    fun `面板几何缺失时不崩 只报没有依据`() {
        val landing = tapLandingResolve(targetEntityRow = null, pointM = Vec3.ZERO, panel = null)

        assertEquals(TapLandingBasis.NONE, landing.basis)
        assertNull(landing.rowIndex)
    }

    @Test
    fun `面内坐标与 HUD 约定的方向一致 u 左到右 v 上到下`() {
        // 面板右边缘（+X）应是 u=1；上边缘（+Y）应是 v=0
        val right = panelUvOf(panel, Vec3(0.5f, 0f, 0f))
        val top = panelUvOf(panel, Vec3(0f, 0.5f, 0f))

        assertEquals(1f, requireNotNull(right).u, 1e-4f)
        assertEquals(0f, requireNotNull(top).v, 1e-4f)
    }

    @Test
    fun `不为零的宽度与高度才可点`() {
        assertNull(panelUvOf(panel.copy(widthM = 0f), Vec3.ZERO))
        assertNull(panelUvOf(panel.copy(heightM = 0f), Vec3.ZERO))
    }
}
