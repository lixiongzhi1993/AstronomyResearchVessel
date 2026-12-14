package com.spacetraveler.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HandGestureLatch] 的口径锁（JVM，纯函数，无 SDK）。
 *
 * 锁的是需求原话（2026-12-11）：
 * - 「一只手同一时间只能抓握一个物体」；
 * - 「一旦抓握，在手势变化之前抓握目标不会改变」；
 * - 以及由此推出的反例：「手势没变、目标失效时**不许**改抓第二件」。
 */
class HandGestureLatchTest {

    private val idle = HandGestureLatchState()

    @Test
    fun directPinchToFistStillStartsSuppression() {
        val pinch = HandGestureLatch.next(idle, GestureKind.PINCH, "button", 1.0)
        val fist = HandGestureLatch.next(pinch.state, GestureKind.GRAB, "lever", 1.1)
        assertEquals(LatchEvent.SUPPRESSED, fist.event)
        assertEquals(LatchEvent.ADOPTED, HandGestureLatch.next(fist.state, GestureKind.GRAB, "lever", 1.4).event)
    }

    @Test
    fun `没有手势时状态清空`() {
        val result = HandGestureLatch.next(idle, kind = null, routedTargetId = null, nowSeconds = 1.0)

        assertNull(result.state.kind)
        assertNull(result.state.targetId)
        assertEquals(LatchEvent.IDLE, result.event)
    }

    @Test
    fun `手势出现并分配到目标时开始持有`() {
        val result =
            HandGestureLatch.next(
                idle,
                kind = GestureKind.GRAB,
                routedTargetId = "tablet",
                nowSeconds = 10.0,
            )

        assertEquals(GestureKind.GRAB, result.state.kind)
        assertEquals("tablet", result.state.targetId)
        assertEquals(LatchEvent.ADOPTED, result.event)
        assertTrue(result.state.hasTarget)
    }

    @Test
    fun `手势出现但没分配到目标时保持空手`() {
        val result =
            HandGestureLatch.next(idle, kind = GestureKind.GRAB, routedTargetId = null, nowSeconds = 1.0)

        assertEquals(GestureKind.GRAB, result.state.kind)
        assertNull(result.state.targetId)
        assertEquals(LatchEvent.ADOPTED_EMPTY, result.event)
    }

    @Test
    fun `手势不变且本帧仍分配到同一目标时保持`() {
        val held = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", nowSeconds = 1.0).state

        val result =
            HandGestureLatch.next(held, GestureKind.GRAB, routedTargetId = "tablet", nowSeconds = 2.0)

        assertEquals("tablet", result.state.targetId)
        assertEquals(LatchEvent.HELD, result.event)
    }

    @Test
    fun `手势不变但分配目标变了时放掉且不改抓`() {
        val held = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", nowSeconds = 1.0).state

        // 分配层给出另一个目标 ⇒ 说明锁存的那件已经够不到了
        val result =
            HandGestureLatch.next(held, GestureKind.GRAB, routedTargetId = "porthole", nowSeconds = 2.0)

        assertNull(result.state.targetId)
        assertEquals(LatchEvent.RELEASED, result.event)
    }

    @Test
    fun `目标失效后不许改抓第二件`() {
        val held = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", 1.0).state

        val released = HandGestureLatch.next(held, GestureKind.GRAB, routedTargetId = null, nowSeconds = 1.5)
        assertEquals(LatchEvent.RELEASED, released.event)
        assertNull(released.state.targetId)

        // 下一帧分配层给出新的最近者：手势没变 → 仍然空手（必须等手势变化）
        val nextFrame =
            HandGestureLatch.next(
                released.state,
                GestureKind.GRAB,
                routedTargetId = "porthole",
                nowSeconds = 1.6,
            )
        assertNull(nextFrame.state.targetId)
        assertEquals(LatchEvent.IDLE, nextFrame.event)
    }

    @Test
    fun `手势变化后重新分配到新目标`() {
        val held = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", 1.0).state

        val pinch =
            HandGestureLatch.next(held, GestureKind.PINCH, routedTargetId = "record", nowSeconds = 2.0)

        assertEquals(GestureKind.PINCH, pinch.state.kind)
        assertEquals("record", pinch.state.targetId)
        assertEquals(LatchEvent.ADOPTED, pinch.event)
    }

    @Test
    fun `掐捏结束后 0_25 秒内的握拳被抑制`() {
        val pinching = HandGestureLatch.next(idle, GestureKind.PINCH, "record", 1.0).state
        val released = HandGestureLatch.next(pinching, kind = null, routedTargetId = null, nowSeconds = 1.2)
        assertEquals(1.2, released.state.pinchEndedAtSeconds, 1e-6)

        // 真机形态：掐捏松手，握拳键仍保持 0.25 s → 这一帧不许抓任何东西
        val suppressed =
            HandGestureLatch.next(released.state, GestureKind.GRAB, routedTargetId = "musicbox", nowSeconds = 1.3)

        assertEquals(LatchEvent.SUPPRESSED, suppressed.event)
        assertNull(suppressed.state.kind)
        assertNull(suppressed.state.targetId)
    }

    @Test
    fun `抑制窗过后握拳恢复生效`() {
        val pinching = HandGestureLatch.next(idle, GestureKind.PINCH, "record", 1.0).state
        val released = HandGestureLatch.next(pinching, kind = null, routedTargetId = null, nowSeconds = 1.2)

        val grabbing =
            HandGestureLatch.next(released.state, GestureKind.GRAB, routedTargetId = "musicbox", nowSeconds = 1.5)

        assertEquals(LatchEvent.ADOPTED, grabbing.event)
        assertEquals("musicbox", grabbing.state.targetId)
    }

    @Test
    fun `时钟异常时保持原状`() {
        val held = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", 1.0).state

        val result =
            HandGestureLatch.next(held, GestureKind.GRAB, routedTargetId = null, nowSeconds = Double.NaN)

        assertEquals(held, result.state)
        assertEquals(LatchEvent.IDLE, result.event)
    }

    @Test
    fun `两只手互不影响`() {
        // 每只手一份状态：左手掐捏点唱片，右手握拳抓平板，互不覆盖
        val left = HandGestureLatch.next(idle, GestureKind.PINCH, "record", 1.0).state
        val right = HandGestureLatch.next(idle, GestureKind.GRAB, "tablet", 1.0).state

        assertEquals(GestureKind.PINCH, left.kind)
        assertEquals("record", left.targetId)
        assertEquals(GestureKind.GRAB, right.kind)
        assertEquals("tablet", right.targetId)
        assertFalse(left.stateEquals(right))
    }

    /** 两个状态是否是同一只手的同一份状态（测试辅助）。 */
    private fun HandGestureLatchState.stateEquals(other: HandGestureLatchState): Boolean =
        kind == other.kind && targetId == other.targetId

    @Test
    fun `掐捏结束后抑制窗内握拳被降级为无手势`() {
        // 天体唱片机这类消费者只关心手势种类，不参与全局分配，走无状态版本
        val kind =
            HandGestureLatch.suppressGrabAfterPinch(
                kind = GestureKind.GRAB,
                pinchEndedAtSeconds = 10.0,
                nowSeconds = 10.1,
            )

        assertNull("掐捏松手 0.1 s 后的握拳必须被忽略", kind)
    }

    @Test
    fun `抑制窗过后握拳原样返回`() {
        val kind =
            HandGestureLatch.suppressGrabAfterPinch(
                kind = GestureKind.GRAB,
                pinchEndedAtSeconds = 10.0,
                nowSeconds = 10.3,
            )

        assertEquals(GestureKind.GRAB, kind)
    }

    @Test
    fun `抑制只作用于握拳 掐捏与指向不受影响`() {
        assertEquals(
            GestureKind.PINCH,
            HandGestureLatch.suppressGrabAfterPinch(GestureKind.PINCH, 10.0, 10.05),
        )
        assertEquals(
            GestureKind.POINT,
            HandGestureLatch.suppressGrabAfterPinch(GestureKind.POINT, 10.0, 10.05),
        )
        assertNull(HandGestureLatch.suppressGrabAfterPinch(null, 10.0, 10.05))
    }

    @Test
    fun `没掐过或时钟无效时不做抑制`() {
        assertEquals(
            GestureKind.GRAB,
            HandGestureLatch.suppressGrabAfterPinch(GestureKind.GRAB, Double.NaN, 10.0),
        )
        assertEquals(
            GestureKind.GRAB,
            HandGestureLatch.suppressGrabAfterPinch(GestureKind.GRAB, 10.0, Double.NaN),
        )
    }
}
