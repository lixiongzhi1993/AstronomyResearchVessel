package com.spacetraveler.gesture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GripHold] 的口径锁：**与 [PinchHold] 同一套双阈值滞回 + 丢帧容忍**。
 *
 * 这一组用例对应 2026-12-11 用户决定「握拳与捏合统一用 PinchHold 那套滞回，
 * 避免抓握也在边界逐帧翻转」。旧实现是"分类器单阈值 + 0.25 s 松手保持"：
 * 只兜住退出侧，进入侧抖一帧就是"根本没抓住"（推杆推不动）。
 *
 * 锁的三件事：
 * 1. 进入用连续量（四指蜷起根数）与分类器严格判据，退出比进入松一根；
 * 2. 手部数据整段丢失时按 grace 撑住（已持有更长），超时才结束；
 * 3. 同帧被捏合 / 剑指占住时**立刻**松手，两种语义不叠加。
 */
class GripHoldTest {

    /** 握拳信号：四指全蜷 + 分类器判 FIST。 */
    private fun fist(curled: Int = 4, classifierFist: Boolean = true) =
        HandGripSignal(valid = true, curledCount = curled, fist = classifierFist)

    /** 半蜷的过渡姿势：分类器已经不判 FIST，但四指里还有两三根蜷着。 */
    private fun transitional(curled: Int) =
        HandGripSignal(valid = true, curledCount = curled, fist = false)

    @Test
    fun `进入 - 分类器判 FIST 且至少三指蜷起 才成立 且只产生一次 started`() {
        val first = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        assertTrue(first.started)
        assertTrue(first.held)

        val second = GripHold.next(first.state, fist(), nowSeconds = 1.1)
        assertFalse(second.started)
        assertTrue(second.held)
    }

    @Test
    fun `进入 - 只蜷两指或分类器没判 FIST 都不成立（严格闸）`() {
        val twoFingers = GripHold.next(HoldState(), fist(curled = 2), nowSeconds = 1.0)
        assertFalse("两指蜷起不该算握拳", twoFingers.held)

        val notFist = GripHold.next(HoldState(), fist(classifierFist = false), nowSeconds = 1.0)
        assertFalse("分类器没判 FIST 不该算握拳", notFist.held)
    }

    @Test
    fun `滞回 - 成立后掉到两指蜷起仍保持 掉到一指才释放`() {
        var state = GripHold.next(HoldState(), fist(), nowSeconds = 1.0).state
        // 过渡姿势（分类器已经不判 FIST）：不该把玩家手里的推杆松掉
        val holdTwo = GripHold.next(state, transitional(2), nowSeconds = 1.1)
        assertTrue("半蜷的过渡姿势应当保持抓握", holdTwo.held)
        assertFalse(holdTwo.ended)
        state = holdTwo.state

        val holdThree = GripHold.next(state, transitional(3), nowSeconds = 1.2)
        assertTrue(holdThree.held)

        val released = GripHold.next(state, transitional(1), nowSeconds = 1.3)
        assertFalse("只剩一指蜷起应当释放", released.held)
        assertTrue(released.ended)
    }

    @Test
    fun `滞回 - 释放后再握拳可以重新成立（不残留上一次的 started）`() {
        val entered = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        val released = GripHold.next(entered.state, transitional(0), nowSeconds = 1.1)
        assertTrue(released.ended)

        val again = GripHold.next(released.state, fist(), nowSeconds = 1.2)
        assertTrue(again.started)
        assertTrue(again.held)
    }

    @Test
    fun `丢帧 - 未持有时按 PICK grace（0_15 s）不触发任何边沿`() {
        val lost = HandGripSignal(valid = false)
        val step = GripHold.next(HoldState(), lost, nowSeconds = 1.0)
        assertFalse(step.held)
        assertFalse(step.started)
        assertFalse(step.ended)
    }

    @Test
    fun `丢帧 - 已持有时 0_20 s 仍保持 超 0_25 s 才结束`() {
        val entered = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        val lost = HandGripSignal(valid = false)

        val withinGrace = GripHold.next(entered.state, lost, nowSeconds = 1.20)
        assertTrue("0.20 s 仍在 0.25 s 容忍内", withinGrace.held)
        assertFalse(withinGrace.ended)

        val expired = GripHold.next(entered.state, lost, nowSeconds = 1.30)
        assertFalse(expired.held)
        assertTrue(expired.ended)
    }

    @Test
    fun `丢帧 - 未持有的一端不因为短暂没手就抓住`() {
        // 已经在过渡姿势里等了一会儿，然后一帧没手：不该忽然算成立
        val step = GripHold.next(HoldState(), HandGripSignal.NONE, nowSeconds = 5.0)
        assertFalse(step.held)
        assertFalse(step.started)
    }

    @Test
    fun `语义互斥 - 同帧捏合成立时立刻松手 并产生 ended`() {
        val entered = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        val pinched = fist().copy(blockedByOtherGesture = true)
        val step = GripHold.next(entered.state, pinched, nowSeconds = 1.1)
        assertFalse("捏合与握拳不许同时成立", step.held)
        assertTrue(step.ended)
    }

    @Test
    fun `语义互斥 - 未持有时被挡住不产生 started`() {
        val blocked = fist().copy(blockedByOtherGesture = true)
        val step = GripHold.next(HoldState(), blocked, nowSeconds = 1.0)
        assertFalse(step.held)
        assertFalse(step.started)
    }

    @Test
    fun `语义互斥 - 松开捏合后重新握拳可以成立`() {
        val entered = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        val pinched = GripHold.next(entered.state, fist().copy(blockedByOtherGesture = true), nowSeconds = 1.1)
        val again = GripHold.next(pinched.state, fist(), nowSeconds = 1.2)
        assertTrue(again.started)
        assertTrue(again.held)
    }

    @Test
    fun `时钟非有限 - 不推进也不产生边沿`() {
        val step = GripHold.next(HoldState(), fist(), nowSeconds = Double.NaN)
        assertFalse(step.held)
        assertFalse(step.started)
        assertFalse(step.ended)
    }

    @Test
    fun `贪心越界 - 蜷起根数超出 0 到 4 时按上界夹住`() {
        // 分类器若将来多报一根，不该因此判成"没握拳"
        val tooMany = HandGripSignal(valid = true, curledCount = 9, fist = true)
        val step = GripHold.next(HoldState(), tooMany, nowSeconds = 1.0)
        assertTrue(step.held)
    }

    @Test
    fun `两只手各自独立 - 左手释放不影响右手`() {
        val left = GripHold.next(HoldState(), fist(), nowSeconds = 1.0).state
        val right = GripHold.next(HoldState(), fist(), nowSeconds = 1.0).state
        val leftReleased = GripHold.next(left, transitional(0), nowSeconds = 1.1)
        assertFalse(leftReleased.held)
        val rightStill = GripHold.next(right, fist(), nowSeconds = 1.1)
        assertTrue(rightStill.held)
    }

    @Test
    fun `读数 - 描述串在成立时给出秒数 不成立时给破折号`() {
        val entered = GripHold.next(HoldState(), fist(), nowSeconds = 1.0)
        val text = GripHold.describe(entered.state, 1.5)
        assertTrue("成立时应带秒数: $text", text.contains("s"))
        assertFalse(text == "—")

        val released = GripHold.next(entered.state, transitional(0), nowSeconds = 1.6)
        assertTrue(GripHold.describe(released.state, 1.7) == "—")
    }
}
