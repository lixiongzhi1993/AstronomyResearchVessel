package com.spacetraveler.avatar.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HandGestureTracker]：进入 / 退出 / 抖动过滤。
 *
 * 全部按帧推进，不依赖时间：72 Hz 与 90 Hz 的差异由调用方换算，规则本身不该变。
 */
class HandGestureTrackerTest {

    private fun frame(gesture: HandGesture) = HandGestureSynthesis.frame(gesture)

    @Test
    fun `新手势要连续三帧才稳定`() {
        val tracker = HandGestureTracker(enterFrames = 3, leaveFrames = 2)
        assertEquals(HandGesture.NONE, tracker.update(frame(HandGesture.FIST)))
        assertEquals(HandGesture.NONE, tracker.update(frame(HandGesture.FIST)))
        assertEquals(HandGesture.NONE, tracker.gesture)
        assertEquals(HandGesture.FIST, tracker.update(frame(HandGesture.FIST)))
        assertTrue(tracker.changed)
    }

    @Test
    fun `单帧抖动不会改变稳定手势`() {
        val tracker = HandGestureTracker(enterFrames = 3, leaveFrames = 2)
        repeat(3) { tracker.update(frame(HandGesture.GUN_AIM)) }
        assertEquals(HandGesture.GUN_AIM, tracker.gesture)
        // 一帧张掌 / 一帧空，都不足以退出
        tracker.update(frame(HandGesture.OPEN_PALM))
        assertEquals(HandGesture.GUN_AIM, tracker.gesture)
        tracker.update(null)
        assertEquals(HandGesture.GUN_AIM, tracker.gesture)
    }

    @Test
    fun `连续两帧离开才退出`() {
        val tracker = HandGestureTracker(enterFrames = 3, leaveFrames = 2)
        repeat(3) { tracker.update(frame(HandGesture.FIST)) }
        tracker.update(null)
        assertEquals(HandGesture.FIST, tracker.gesture)
        tracker.update(null)
        assertEquals(HandGesture.NONE, tracker.gesture)
        assertTrue(tracker.changed)
    }

    @Test
    fun `手枪指向切确认只需要两帧`() {
        val tracker = HandGestureTracker(enterFrames = 3, leaveFrames = 2)
        repeat(3) { tracker.update(frame(HandGesture.GUN_AIM)) }
        assertEquals(HandGesture.GUN_AIM, tracker.gesture)
        tracker.update(frame(HandGesture.GUN_CONFIRM))
        assertEquals(HandGesture.GUN_AIM, tracker.gesture)
        tracker.update(frame(HandGesture.GUN_CONFIRM))
        assertEquals(HandGesture.GUN_CONFIRM, tracker.gesture)
    }

    @Test
    fun `reset 后要重新连续确认`() {
        val tracker = HandGestureTracker(enterFrames = 3, leaveFrames = 2)
        repeat(3) { tracker.update(frame(HandGesture.PINCH)) }
        assertEquals(HandGesture.PINCH, tracker.gesture)
        tracker.reset()
        assertEquals(HandGesture.NONE, tracker.gesture)
        tracker.update(frame(HandGesture.PINCH))
        assertEquals(HandGesture.NONE, tracker.gesture)
    }

    @Test
    fun `changed 只在翻转那一帧为真`() {
        val tracker = HandGestureTracker(enterFrames = 2, leaveFrames = 1)
        tracker.update(frame(HandGesture.OPEN_PALM))
        assertFalse(tracker.changed)
        tracker.update(frame(HandGesture.OPEN_PALM))
        assertTrue(tracker.changed)
        tracker.update(frame(HandGesture.OPEN_PALM))
        assertFalse(tracker.changed)
    }
}
