package com.spacetraveler.gesture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PinchHold] 的口径锁：**双阈值滞回 + 丢帧容忍 + 只在翻转时产生边沿**。
 *
 * 这一组用例对应 2026-12-11 真机上报的「铃铛掐捏拿起来很容易掉回去」：
 * 单阈值判定下，捏合比值在阈值附近逐帧穿越就会让持有反复失效；滞回与 grace
 * 是两条独立的修法，所以这里分别锁住，避免以后只留一条。
 */
class PinchHoldTest {
    @Test
    fun conflictingSignalsDoNotRetriggerOnEveryOtherFrame() {
        for (signal in listOf(geometry(0.3f).copy(platformStrength = 0.4f), geometry(0.9f).copy(platformStrength = 0.9f))) {
            var state = HoldState()
            repeat(10) { frame ->
                val step = PinchHold.next(state, signal, frame * 0.02)
                assertTrue(step.held)
                assertTrue(step.started == (frame == 0))
                state = step.state
            }
            assertTrue(PinchHold.next(state, geometry(0.9f), 0.3).ended)
        }
    }


    /** 几何信号：比值与距离同时给出（距离 = 比值 × 掌宽，掌宽取 0.041 m 的真机实测值）。 */
    private fun geometry(ratio: Float): HandPinchSignal {
        val width = 0.041f
        return HandPinchSignal(
            valid = true,
            platformStrength = 0f,
            tipToTipM = ratio * width,
            palmWidthM = width,
        )
    }

    private fun platform(strength: Float): HandPinchSignal =
        HandPinchSignal(valid = true, platformStrength = strength, tipToTipM = Float.NaN, palmWidthM = Float.NaN)

    @Test
    fun `几何 - 比值到 0_45 才进入 且只产生一次 started`() {
        var state = HoldState()
        val first = PinchHold.next(state, geometry(0.30f), nowSeconds = 1.0)
        assertTrue(first.started)
        assertTrue(first.held)
        state = first.state

        val second = PinchHold.next(state, geometry(0.30f), nowSeconds = 1.1)
        assertFalse(second.started)
        assertTrue(second.held)
    }

    @Test
    fun `几何 - 进入后在 0_45 与 0_62 之间穿越不释放（滞回）`() {
        val entered = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0)
        var state = entered.state
        // 单阈值实现会在 0.45 以上当场释放；这里必须继续持有
        listOf(0.48f, 0.55f, 0.46f, 0.60f, 0.50f).forEachIndexed { index, ratio ->
            val step = PinchHold.next(state, geometry(ratio), nowSeconds = 1.1 + index * 0.1)
            assertTrue("比值 $ratio 不该释放", step.held)
            assertFalse(step.ended)
            state = step.state
        }
    }

    @Test
    fun `几何 - 比值超过 0_62 才释放 且只产生一次 ended`() {
        var state = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0).state
        val released = PinchHold.next(state, geometry(0.70f), nowSeconds = 1.1)
        assertFalse(released.held)
        assertTrue(released.ended)
        state = released.state

        val again = PinchHold.next(state, geometry(0.75f), nowSeconds = 1.2)
        assertFalse(again.held)
        assertFalse(again.ended)
    }

    @Test
    fun `几何 - 距离超 30mm 也释放（压住掌宽异常大的手）`() {
        val state = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0).state
        val wide = HandPinchSignal(valid = true, tipToTipM = 0.032f, palmWidthM = 0.090f)
        val step = PinchHold.next(state, wide, nowSeconds = 1.1)
        assertFalse(step.held)
        assertTrue(step.ended)
    }

    @Test
    fun `丢帧 - 200ms 内保持 超时才结束`() {
        val entered = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0)
        val lost = HandPinchSignal(valid = false)
        // 150 ms：在 grace 内
        val grace = PinchHold.next(entered.state, lost, nowSeconds = 1.15)
        assertTrue(grace.held)
        assertFalse(grace.ended)
        // 持有期间按 HOLD grace（0.30 s）：250 ms 仍然保持
        val heldLonger = PinchHold.next(entered.state, lost, nowSeconds = 1.25)
        assertTrue(heldLonger.held)
        // 350 ms：超出 0.30 s
        val expired = PinchHold.next(entered.state, lost, nowSeconds = 1.35)
        assertFalse(expired.held)
        assertTrue(expired.ended)
    }

    @Test
    fun `平台强度 - 0_85 进入 0_55 退出`() {
        val entered = PinchHold.next(HoldState(), platform(0.85f), nowSeconds = 1.0)
        assertTrue(entered.started)
        // 0.70 仍在退出阈之上
        assertTrue(PinchHold.next(entered.state, platform(0.70f), nowSeconds = 1.1).held)
        // 0.55 低于 0.60 → 释放
        val released = PinchHold.next(entered.state, platform(0.55f), nowSeconds = 1.2)
        assertFalse(released.held)
        assertTrue(released.ended)
    }

    @Test
    fun `平台强度只到 0_70 但几何已经贴住 - 仍然进入（两路取或）`() {
        val mixed =
            HandPinchSignal(
                valid = true,
                platformStrength = 0.70f,
                tipToTipM = 0.008f,
                palmWidthM = 0.041f,
            )
        val step = PinchHold.next(HoldState(), mixed, nowSeconds = 1.0)
        assertTrue(step.started)
    }

    @Test
    fun `平台强度掉到 0（没给）时几何仍可保持`() {
        val entered = PinchHold.next(HoldState(), platform(0.90f), nowSeconds = 1.0)
        val mixed =
            HandPinchSignal(
                valid = true,
                platformStrength = 0f,
                tipToTipM = 0.008f,
                palmWidthM = 0.041f,
            )
        val step = PinchHold.next(entered.state, mixed, nowSeconds = 1.1)
        assertTrue(step.held)
    }

    @Test
    fun `时钟非有限 - 不推进也不产生边沿`() {
        val step = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = Double.NaN)
        assertFalse(step.held)
        assertFalse(step.started)
    }

    @Test
    fun `两只手各自独立 - 左手释放不影响右手`() {
        val left = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0).state
        val right = PinchHold.next(HoldState(), geometry(0.30f), nowSeconds = 1.0).state
        val leftReleased = PinchHold.next(left, geometry(0.80f), nowSeconds = 1.1)
        assertFalse(leftReleased.held)
        val rightStill = PinchHold.next(right, geometry(0.30f), nowSeconds = 1.1)
        assertTrue(rightStill.held)
    }
}
