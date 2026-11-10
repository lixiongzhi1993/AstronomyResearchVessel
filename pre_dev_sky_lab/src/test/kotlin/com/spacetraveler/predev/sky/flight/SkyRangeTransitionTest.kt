package com.spacetraveler.predev.sky.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天空球范围切换机的单测。
 *
 * 三个策略各自的"契约"：
 * - [SkyTransitionMode.PHYSICAL]：不换星表、不闪光；弥散天在边界 ± 半宽内连续过渡；
 * - [SkyTransitionMode.COVER_FLASH]：恰好换一次表，且换表那一帧闪光不透明度为 1；
 * - [SkyTransitionMode.HARD_CUT]：越过边界当帧换表、无遮挡（只作对照）。
 *
 * 另外钉住一条纪律：**一次穿越只换一次表**。连续来回穿边界不能让闪光反复触发，
 * 否则 demo 里会出现"贴边飞行时天空一直闪"。
 */
class SkyRangeTransitionTest {

    private val boundary = 55_000.0

    /** 物理模式：边界处混合权重正好 0.5，两端取到 0 / 1。 */
    @Test
    fun `物理模式在边界处混合权重为半边`() {
        val transition = SkyRangeTransition(
            mode = SkyTransitionMode.PHYSICAL,
            boundaryDistanceLightYears = boundary,
            blendHalfWidthLightYears = 8_000.0,
        )
        assertEquals(0.0, transition.update(boundary - 8_000.0, 1.0 / 60.0).domeBlend, 1e-9)
        assertEquals(0.5, transition.update(boundary, 1.0 / 60.0).domeBlend, 1e-9)
        assertEquals(1.0, transition.update(boundary + 8_000.0, 1.0 / 60.0).domeBlend, 1e-9)
    }

    /** 物理模式从不变更 epoch，也不产生闪光：星点是三维的，本来就不需要换表。 */
    @Test
    fun `物理模式不换星表不闪光`() {
        val transition = SkyRangeTransition(SkyTransitionMode.PHYSICAL, boundary)
        var sawVoidBlend = false
        repeat(200) { step ->
            val distance = boundary - 10_000.0 + step * 100.0
            val tick = transition.update(distance, 1.0 / 60.0)
            assertEquals(0, tick.starEpoch)
            assertEquals(0.0, tick.coverOpacity, 1e-9)
            assertEquals(SkyTransitionPhase.IDLE, tick.phase)
            assertFalse(tick.swapNow)
            assertTrue("混合权重必须在 0–1：${tick.domeBlend}", tick.domeBlend in 0.0..1.0)
            if (tick.domeBlend > 0.0) sawVoidBlend = true
        }
        assertTrue("跨过渐变区后应该已经部分进入虚空", sawVoidBlend)
    }

    /** 硬切：越界当帧换表，只报一次 `swapNow`。 */
    @Test
    fun `硬切越界当帧换表且只报一次`() {
        val transition = SkyRangeTransition(SkyTransitionMode.HARD_CUT, boundary)
        assertFalse(transition.update(boundary - 1.0, 1.0 / 60.0).swapNow)
        val crossing = transition.update(boundary + 1.0, 1.0 / 60.0)
        assertTrue("越界当帧应报换表", crossing.swapNow)
        assertEquals(1, crossing.starEpoch)
        assertTrue(crossing.outsideSkyRange)
        assertEquals(1.0, crossing.domeBlend, 1e-9)

        val next = transition.update(boundary + 2.0, 1.0 / 60.0)
        assertFalse("同侧继续飞不应重复换表", next.swapNow)
        assertEquals(1, next.starEpoch)
    }

    /** 闪光模式完整时序：上升 → 盖满换表 → 下降 → 空闲，全程只换一次表。 */
    @Test
    fun `闪光模式走完上升保持下降并只换一次表`() {
        val transition = SkyRangeTransition(SkyTransitionMode.COVER_FLASH, boundary)
        val frameSeconds = 1.0 / 60.0
        val ticks = (0 until 40).map { step ->
            // 前 2 帧还在边界内，之后越过；之后不再回头。
            val distance = if (step < 2) boundary - 500.0 else boundary + 500.0
            transition.update(distance, frameSeconds)
        }

        val swapTicks = ticks.filter { it.swapNow }
        assertEquals("一次穿越只能换一次表", 1, swapTicks.size)
        val swapTick = swapTicks.single()
        assertEquals("换表必须发生在盖满的那一帧", 1.0, swapTick.coverOpacity, 1e-9)
        assertTrue("换表后星表世代 +1", swapTick.starEpoch == 1)
        assertTrue("换表后已在大范围外", swapTick.outsideSkyRange)

        val last = ticks.last()
        assertEquals("闪光结束后应回到空闲", SkyTransitionPhase.IDLE, last.phase)
        assertEquals(0.0, last.coverOpacity, 1e-9)
        assertEquals(1, last.starEpoch)
    }

    /** 闪光过程中不允许"还没盖满就换天"：换表前闪光不透明度必须已经到 1。 */
    @Test
    fun `换表前闪光已完全盖住画面`() {
        val transition = SkyRangeTransition(SkyTransitionMode.COVER_FLASH, boundary)
        val frameSeconds = 1.0 / 60.0
        var sawSwap = false
        repeat(30) { step ->
            val distance = boundary + if (step < 1) -1.0 else 1.0
            val tick = transition.update(distance, frameSeconds)
            if (!sawSwap && tick.swapNow) {
                assertEquals(1.0, tick.coverOpacity, 1e-9)
                sawSwap = true
            }
        }
        assertTrue("30 帧内应完成换表", sawSwap)
    }

    /** 闪光期间再次穿越边界应被忽略，等这一轮结束（防止贴边飞行时无限闪）。 */
    @Test
    fun `闪光期间重复穿越不追加换表`() {
        val transition = SkyRangeTransition(SkyTransitionMode.COVER_FLASH, boundary)
        val frameSeconds = 1.0 / 60.0
        // 先触发闪光，然后在上升沿内反复来回穿边界。
        repeat(3) { transition.update(boundary + 1.0, frameSeconds) }
        repeat(10) { step ->
            transition.update(boundary + if (step % 2 == 0) 1.0 else -1.0, frameSeconds)
        }
        val swapCount = (0 until 20).count { _ ->
            transition.update(boundary + 1.0, frameSeconds).swapNow
        }
        assertEquals("往返穿边界不应追加换表", 1, transition.starEpoch)
        assertEquals(0, swapCount)
    }

    /** 重置回到出厂状态：demo 的 R 键依赖它。 */
    @Test
    fun `重置回到初始状态`() {
        val transition = SkyRangeTransition(SkyTransitionMode.COVER_FLASH, boundary)
        repeat(10) { transition.update(boundary + 1.0, 1.0 / 60.0) }
        assertTrue(transition.starEpoch > 0)
        transition.reset()
        assertEquals(SkyTransitionPhase.IDLE, transition.phase)
        assertEquals(0, transition.starEpoch)
        assertEquals(0.0, transition.coverOpacity, 1e-9)
        assertFalse(transition.outsideSkyRange)
    }

    /** 非有限 / 负的 deltaSeconds 不能推进状态机（掉帧或时钟回拨时不应跳阶段）。 */
    @Test
    fun `非法帧时长不推进状态机`() {
        val transition = SkyRangeTransition(SkyTransitionMode.COVER_FLASH, boundary)
        transition.update(boundary + 1.0, 0.0)
        val tick = transition.update(boundary + 1.0, Double.NaN)
        assertEquals(SkyTransitionPhase.COVER_RISE, tick.phase)
        assertEquals(0.0, tick.coverOpacity, 1e-9)
    }

    /** 三阶 smoothstep 的端点与单调性。 */
    @Test
    fun `smoothstep 端点与中点`() {
        assertEquals(0.0, SkyRangeTransition.smoothstep(0.0, 1.0, -1.0), 1e-12)
        assertEquals(0.5, SkyRangeTransition.smoothstep(0.0, 1.0, 0.5), 1e-12)
        assertEquals(1.0, SkyRangeTransition.smoothstep(0.0, 1.0, 2.0), 1e-12)
        var previous = -1.0
        (0..100).forEach { index ->
            val value = SkyRangeTransition.smoothstep(0.0, 1.0, index / 100.0)
            assertTrue("必须单调不减", value >= previous)
            previous = value
        }
    }
}
