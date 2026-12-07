package com.spacetraveler.universe

import com.spacetraveler.universe.RenderTargetClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 预判公式（方案 §5.3、§9.2）：`tEnter` / `tGrow` / 预判窗。
 *
 * 预判的意义是"按飞行朝向与目标位置预判"：**在它进视野之前**就把入场级别建好，
 * 抵达表演才不用停下来等装载。
 */
class RenderPrefetchTest {

    /** 可空秒数转成可比较的 `Double`（断言用；`null` 用 NaN 表示"没有这个时间"）。 */
    private fun Double?.orNaN(): Double = this ?: Double.NaN

    @Test
    fun `tEnter 按外沿与视野的差除以闭合速率`() {
        // δ=60°、半角 1°、视野外沿 49° ⇒ gap = 10°，闭合 30°/s ⇒ 0.333 s
        assertEquals(
            10.0 / 30.0,
            RenderTargetClassifier.entersViewSeconds(60.0, 1.0, 30.0).orNaN(),
            1e-9,
        )
    }

    @Test
    fun `delta 小于 1 度时 tEnter 直接为 0`() {
        // acos 的导数在 δ→0 处发散，差分出的速率会炸成天文数字（评审 R13）
        assertEquals(0.0, RenderTargetClassifier.entersViewSeconds(0.5, 0.1, 9999.0).orNaN(), 1e-12)
    }

    @Test
    fun `已经在视野内时 tEnter 为 0`() {
        assertEquals(0.0, RenderTargetClassifier.entersViewSeconds(20.0, 5.0, 10.0).orNaN(), 1e-12)
    }

    @Test
    fun `不会靠近时没有预判时间`() {
        assertNull(RenderTargetClassifier.entersViewSeconds(60.0, 1.0, 0.0))
        assertNull(RenderTargetClassifier.entersViewSeconds(60.0, 1.0, -5.0))
    }

    @Test
    fun `tGrow 按 0_5 度门槛除以增长率`() {
        // 0.2° → 0.5°，增长 0.1°/s ⇒ 3 s
        assertEquals(3.0, RenderTargetClassifier.growsToRenderTargetSeconds(0.2, 0.1).orNaN(), 1e-9)
    }

    @Test
    fun `已经跨过 0_5 度门槛时 tGrow 为 0`() {
        assertEquals(0.0, RenderTargetClassifier.growsToRenderTargetSeconds(0.6, 0.1).orNaN(), 1e-12)
    }

    @Test
    fun `物理半角 12 度以上不再用 tGrow`() {
        // 12° 以上已经在 PROXY 档，跨 0.5° 门槛没有任何意义
        assertNull(RenderTargetClassifier.growsToRenderTargetSeconds(12.0, 0.1))
        assertNull(RenderTargetClassifier.growsToRenderTargetSeconds(13.0, 0.1))
        // 12° 以下、已经过了门槛：返回 0（由 isRenderTarget 直接判定，不靠 tGrow 命中）
        assertEquals(0.0, RenderTargetClassifier.growsToRenderTargetSeconds(11.9, 0.1).orNaN(), 1e-12)
    }

    @Test
    fun `不增大时没有 tGrow`() {
        assertNull(RenderTargetClassifier.growsToRenderTargetSeconds(0.2, 0.0))
        assertNull(RenderTargetClassifier.growsToRenderTargetSeconds(0.2, -1.0))
    }

    @Test
    fun `预判窗夹在 3 到 45 秒`() {
        assertEquals(3.0, RenderTargetClassifier.prefetchWindowSeconds(0.0), 1e-12)
        assertEquals(17.0, RenderTargetClassifier.prefetchWindowSeconds(10.0), 1e-12)
        assertEquals(45.0, RenderTargetClassifier.prefetchWindowSeconds(1_000.0), 1e-12)
        assertEquals(
            "坏估计值不能把窗口算成 NaN",
            3.0,
            RenderTargetClassifier.prefetchWindowSeconds(Double.NaN),
            1e-12,
        )
    }
}
