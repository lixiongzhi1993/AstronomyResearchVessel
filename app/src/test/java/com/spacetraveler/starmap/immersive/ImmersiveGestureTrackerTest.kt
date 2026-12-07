package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ImmersiveGestureTracker]：握持会话的帧间边沿锁。
 *
 * 锁三件事：
 *
 * 1. **抓取目标只在握上那一帧求一次**（拖动中途不再重判，否则会中途取消选中）；
 * 2. 抓取开始 / 松手各只报一次（组合根据此调 `endGrip`，不能每帧都调）；
 * 3. `current == null`（没有手部输入）等价于松手，且清掉基准（下次握手不跳）。
 */
class ImmersiveGestureTrackerTest {

    private fun hand(positionM: Vec3, gripHeld: Boolean = true) =
        ImmersiveHand(gripHeld = gripHeld, positionM = positionM)

    private fun input(positionM: Vec3, gripHeld: Boolean = true) =
        ImmersiveGestureInput(right = hand(positionM, gripHeld))

    @Test
    fun `第一帧握持只建立基准 不产生增量`() {
        val tracker = ImmersiveGestureTracker()
        val step = tracker.step(input(Vec3(0f, 0f, 0f))) { ImmersiveGrabTarget.SELECTED_STRUCTURE }
        assertTrue("握上那一帧必须报 started", step.started)
        assertNull("基准帧不能有增量", step.delta)
        assertFalse(step.released)
        assertEquals(ImmersiveGrabTarget.SELECTED_STRUCTURE, step.target)
        assertTrue(tracker.isHolding)
    }

    @Test
    fun `抓取目标只在开始帧求一次`() {
        val tracker = ImmersiveGestureTracker()
        var calls = 0
        val resolveTarget: () -> ImmersiveGrabTarget = {
            calls++
            ImmersiveGrabTarget.EMPTY
        }
        tracker.step(input(Vec3(0f, 0f, 0f)), resolveTarget)
        tracker.step(input(Vec3(0.02f, 0f, 0f)), resolveTarget)
        tracker.step(input(Vec3(0.04f, 0f, 0f)), resolveTarget)
        assertEquals("拖动中途重判会把选中切掉", 1, calls)
    }

    @Test
    fun `拖动帧输出位移且沿用开始帧的目标`() {
        val tracker = ImmersiveGestureTracker()
        tracker.step(input(Vec3(0f, 0f, 0f))) { ImmersiveGrabTarget.SELECTED_STRUCTURE }
        val step = tracker.step(input(Vec3(0.03f, 0f, 0f))) { ImmersiveGrabTarget.EMPTY }
        val delta = step.delta ?: error("第二帧必须有增量")
        assertEquals(0.03f, delta.panM.x, 1e-5f)
        assertFalse(step.started)
        assertEquals(
            "目标必须在整个握持段内保持开始帧的结果",
            ImmersiveGrabTarget.SELECTED_STRUCTURE,
            step.target,
        )
    }

    @Test
    fun `松开握持只报一次 released`() {
        val tracker = ImmersiveGestureTracker()
        tracker.step(input(Vec3(0f, 0f, 0f)))
        tracker.step(input(Vec3(0.01f, 0f, 0f)))
        val released = tracker.step(input(Vec3(0.01f, 0f, 0f), gripHeld = false))
        assertTrue(released.released)
        assertNull(released.target)
        assertFalse(tracker.isHolding)

        val next = tracker.step(input(Vec3(0.01f, 0f, 0f), gripHeld = false))
        assertFalse("松手不能每帧都报", next.released)
    }

    @Test
    fun `没有手部输入时等价于松手并清基准`() {
        val tracker = ImmersiveGestureTracker()
        tracker.step(input(Vec3(0f, 0f, 0f)))
        val gone = tracker.step(null)
        assertTrue(gone.released)
        assertNull(gone.target)
        assertFalse(tracker.isHolding)

        // 下一段握持仍只建立基准，不产生"从远处飞回"的大位移
        val restart = tracker.step(input(Vec3(0.5f, 0f, 0f)))
        assertTrue(restart.started)
        assertNull(restart.delta)
    }

    @Test
    fun `全程没握持时不报任何边沿`() {
        val tracker = ImmersiveGestureTracker()
        var calls = 0
        val step = tracker.step(
            current = input(Vec3(0f, 0f, 0f), gripHeld = false),
            targetIfPressed = {
                calls++
                ImmersiveGrabTarget.EMPTY
            },
        )
        assertFalse(step.started)
        assertFalse(step.released)
        assertNull(step.target)
        assertNull(step.delta)
        assertEquals("没握上就不该算抓取判定", 0, calls)
        assertFalse(tracker.isHolding)
    }

    @Test
    fun `双手握持输出缩放倍率`() {
        val tracker = ImmersiveGestureTracker()
        val start = ImmersiveGestureInput(
            left = hand(Vec3(-0.2f, 0f, 0f)),
            right = hand(Vec3(0.2f, 0f, 0f)),
        )
        tracker.step(start)
        val moved = ImmersiveGestureInput(
            left = hand(Vec3(-0.3f, 0f, 0f)),
            right = hand(Vec3(0.3f, 0f, 0f)),
        )
        val step = tracker.step(moved)
        val delta = step.delta ?: error("双手拉开必须有增量")
        assertEquals(0.6 / 0.4, delta.scaleFactor, 1e-6)
        assertEquals(ImmersiveGestureSource.TWO_HANDS, delta.source)
    }

    @Test
    fun `reset 之后再次握持从基准帧开始`() {
        val tracker = ImmersiveGestureTracker()
        tracker.step(input(Vec3(0f, 0f, 0f)))
        tracker.reset()
        assertFalse(tracker.isHolding)
        val step = tracker.step(input(Vec3(1f, 0f, 0f)))
        assertTrue(step.started)
        assertNull(step.delta)
    }
}
