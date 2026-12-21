package com.spacetraveler.portal

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 紫色光幕（R10）的回归锁。
 *
 * 锁三件事：
 * 1. 还在加载时只有呼吸，不透明度**永远盖得住**（不会掉到半透以下，露出空洞）；
 * 2. 就绪那一刻**连续**（淡出从呼吸值起算，不跳变）；
 * 3. 淡出结束必须是**精确的 0**（调用方据此隐藏实体，浮点余量会让紫幕永远留一像素）。
 */
class PortalLoadingCurtainTest {

    @Test
    fun `加载期一直在呼吸且不低于阈值`() {
        val start = 1_000_000_000L
        var minOpacity = 1f
        var maxOpacity = 0f
        // 取两个呼吸周期（2π/2.4 ≈ 2.62 s）内的 200 个采样点
        repeat(200) { index ->
            val now = start + (index * 26_000_000L)
            val opacity = PortalLoadingCurtain.opacityAt(start, readyAtNanos = null, nowNanos = now)
            assertTrue("不透明度必须落在 0..1：$opacity", opacity in 0f..1f)
            assertTrue("加载期不能露洞（应 ≥ 0.45）：$opacity", opacity >= 0.45f)
            minOpacity = minOf(minOpacity, opacity)
            maxOpacity = maxOf(maxOpacity, opacity)
        }
        assertTrue("呼吸必须真的在动（min=$minOpacity max=$maxOpacity）", maxOpacity - minOpacity > 0.2f)
    }

    @Test
    fun `就绪瞬间连续（前后差小于 1 毫秒的斜率）`() {
        val start = 5_000_000_000L
        val ready = start + 1_234_000_000L
        val before = PortalLoadingCurtain.opacityAt(start, ready, ready - 1_000_000L)
        val at = PortalLoadingCurtain.opacityAt(start, ready, ready)
        assertTrue(
            "就绪瞬间不许跳变：before=$before at=$at",
            abs(before - at) < 0.01f,
        )
    }

    @Test
    fun `超时后自动淡出（内容永远不就绪也不能一直挡着）`() {
        val start = 0L
        val timeoutAt = (PortalLoadingCurtain.TIMEOUT_SECONDS * 1_000_000_000L).toLong()
        // 超时前一刻还在呼吸
        val beforeTimeout = PortalLoadingCurtain.opacityAt(start, null, timeoutAt - 1_000_000L)
        assertTrue("超时前应仍在加载态：$beforeTimeout", beforeTimeout >= 0.45f)
        // 超时后按淡出曲线掉到 0
        val afterFade =
            PortalLoadingCurtain.opacityAt(
                start,
                null,
                timeoutAt + (PortalLoadingCurtain.FADE_SECONDS * 1_000_000_000L).toLong() + 1_000_000L,
            )
        assertEquals(0f, afterFade, 0f)
    }

    @Test
    fun `淡出结束精确为 0`() {
        val start = 0L
        val ready = 3_000_000_000L
        val after = ready + (PortalLoadingCurtain.FADE_SECONDS * 1_000_000_000L).toLong() + 1_000_000L
        assertEquals(0f, PortalLoadingCurtain.opacityAt(start, ready, after), 0f)
    }

    @Test
    fun `淡出中点约为起点一半`() {
        val start = 0L
        val ready = 2_000_000_000L
        val half = ready + (PortalLoadingCurtain.FADE_SECONDS * 1_000_000_000L / 2.0).toLong()
        val fadeStart = PortalLoadingCurtain.opacityAt(start, ready, ready)
        val middle = PortalLoadingCurtain.opacityAt(start, ready, half)
        assertEquals(fadeStart / 2f, middle, 0.02f)
    }

    @Test
    fun `时钟倒退（负的已等待时长）按 0 处理`() {
        val start = 10_000_000_000L
        // now < start：退化输入，不能出 NaN / 负相位
        val opacity = PortalLoadingCurtain.opacityAt(start, readyAtNanos = null, nowNanos = start - 5_000_000_000L)
        assertEquals(PortalLoadingCurtain.BASE_OPACITY, opacity, 1e-6f)
    }
}
