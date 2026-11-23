package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨带淡化斜坡的行为锁。
 *
 * 这一类的失败都是**观感**上的（"某一帧闪一下""叠影不去"），JVM 里看不见画面，
 * 所以把边界写死成可断言的数字：首帧不可见、斜坡时长、单调、幂等、时钟跳变。
 */
class CrossBandFadeTest {

    @Test
    fun `初始不可见_要先淡入再满强度`() {
        val fade = CrossBandFade(rampSeconds = 0.4f)
        assertEquals(0f, fade.alpha, 0f)
        assertFalse(fade.isVisible)

        fade.aimAt(1f)
        // 第 0 帧：还没推进，仍是"不画" —— 这一条挡的是"新层第一帧就满强度"的老行为
        assertEquals(0f, fade.alpha, 0f)
        fade.advance(0.1f)
        assertTrue(fade.alpha in 0.2f..0.3f)
    }

    @Test
    fun `线性斜坡_走完 rampSeconds 恰好到 1`() {
        val fade = CrossBandFade(rampSeconds = 0.5f)
        fade.aimAt(1f)
        repeat(5) { fade.advance(0.1f) }
        assertEquals(1f, fade.alpha, 1e-6f)
        assertTrue(fade.isSettled)

        // 超过目标不会冲过头（夹到 1）
        fade.advance(1f)
        assertEquals(1f, fade.alpha, 1e-6f)
    }

    @Test
    fun `淡出同样线性_到 0 后不再绘制`() {
        val fade = CrossBandFade(rampSeconds = 0.2f)
        fade.snapTo(1f)
        fade.aimAt(0f)
        fade.advance(0.1f)
        assertEquals(0.5f, fade.alpha, 1e-6f)
        fade.advance(0.1f)
        assertEquals(0f, fade.alpha, 1e-6f)
        assertFalse(fade.isVisible)
    }

    @Test
    fun `同目标重复 aimAt 不重启斜坡`() {
        val fade = CrossBandFade(rampSeconds = 0.4f)
        fade.aimAt(1f)
        fade.advance(0.2f)
        val mid = fade.alpha
        // 每帧都会被调一次 aimAt（调用方是逐帧循环），它不能把 alpha 拉回 0
        repeat(30) { fade.aimAt(1f) }
        assertEquals(mid, fade.alpha, 0f)
    }

    @Test
    fun `时钟跳变与负数帧间隔按 0 处理`() {
        val fade = CrossBandFade(rampSeconds = 0.4f)
        fade.snapTo(1f)
        fade.aimAt(0f)
        fade.advance(Float.NaN)
        fade.advance(-5f)
        fade.advance(Float.POSITIVE_INFINITY)
        assertEquals(1f, fade.alpha, 0f)
    }

    @Test
    fun `超长帧被截断_不会一帧走完整条斜坡`() {
        val fade = CrossBandFade(rampSeconds = 0.45f)
        fade.aimAt(1f)
        // 卡顿 3 s：真实 dt 会一帧把 alpha 推到 1（恢复的第一帧仍是突变）
        fade.advance(3f)
        assertTrue("单帧最大步长 = 0.15s / 0.45s", fade.alpha in 0.32f..0.35f)
        assertFalse(fade.isSettled)
    }

    @Test
    fun `requested ramp 必须为正`() {
        val failure = runCatching { CrossBandFade(rampSeconds = 0f) }.exceptionOrNull()
        assertTrue("0 秒斜坡等于直接跳，会被 require 拦下", failure is IllegalArgumentException)
    }

    @Test
    fun `snapTo 之后不再有斜坡`() {
        val fade = CrossBandFade(rampSeconds = 5f)
        fade.snapTo(1f)
        assertEquals(1f, fade.alpha, 0f)
        assertTrue(fade.isSettled)
        fade.snapTo(0f)
        assertEquals(0f, fade.alpha, 0f)
    }
}
