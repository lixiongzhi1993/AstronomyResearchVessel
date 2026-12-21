package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopePointing]：两级指向的纯函数锁（方案 §5.5）。
 *
 * 这组用例守住四条产品口径：
 * - 0.5° 死区内镜筒**零写入**；
 * - 超过死区后单调追上、每帧位移有上限、不过这冲；
 * - 静默 0.5 s 后用更慢的时间常数对齐；
 * - `F < 0.1°` 时冻结，退档后直接恢复 PUSH。
 */
class TelescopePointingTest {

    private val forward = TelescopeMountAngles(0.0, 0.0)
    private val frameSeconds = 1.0 / 72.0

    @Test
    fun `死区内且玩家正在操作时零写入`() {
        val logical = TelescopeMountAngles(Math.toRadians(0.4), 0.0)
        val frame =
            TelescopePointing.update(
                logical = logical,
                physical = forward,
                state = TelescopePointingState.HOLD,
                deltaSeconds = frameSeconds,
                idleSeconds = 0.0,
                fieldDegrees = 30.0,
            )
        assertFalse(frame.wrote)
        assertEquals(TelescopePointingState.HOLD, frame.state)
        assertEquals(forward, frame.physical)
        assertEquals(0.4, frame.deltaDegrees, 1e-9)
    }

    @Test
    fun `超过死区后进入 PUSH 且单调收敛`() {
        val logical = TelescopeMountAngles(Math.toRadians(10.0), 0.0)
        var physical = forward
        var state = TelescopePointingState.HOLD
        var previousDelta = 10.0
        var first = true
        repeat(400) {
            val frame =
                TelescopePointing.update(
                    logical = logical,
                    physical = physical,
                    state = state,
                    deltaSeconds = frameSeconds,
                    idleSeconds = 0.0,
                    fieldDegrees = 30.0,
                )
            if (frame.wrote) {
                assertTrue("Δ 必须单调变小", frame.deltaDegrees <= previousDelta + 1e-9)
                val step = previousDelta - frame.deltaDegrees
                assertTrue("单帧位移不得超过上限：$step", step <= TelescopePointing.MAX_STEP_DEGREES + 1e-9)
                previousDelta = frame.deltaDegrees
            }
            physical = frame.physical
            state = frame.state
            if (first) {
                assertTrue(frame.wrote)
                assertEquals(TelescopePointingState.PUSH, frame.state)
                first = false
            }
        }
        assertEquals(0.0, previousDelta, TelescopePointing.ARRIVE_DEGREES)
        assertEquals(TelescopePointingState.HOLD, state)
    }

    @Test
    fun `静默零点五秒后用更慢的时间常数对齐`() {
        val logical = TelescopeMountAngles(Math.toRadians(0.3), 0.0)
        val first =
            TelescopePointing.update(
                logical = logical,
                physical = forward,
                state = TelescopePointingState.HOLD,
                deltaSeconds = frameSeconds,
                idleSeconds = 1.0,
                fieldDegrees = 30.0,
            )
        assertEquals(TelescopePointingState.SETTLE, first.state)
        assertTrue(first.wrote)

        var physical = first.physical
        var state = first.state
        var delta = first.deltaDegrees
        repeat(600) {
            val frame =
                TelescopePointing.update(
                    logical = logical,
                    physical = physical,
                    state = state,
                    deltaSeconds = frameSeconds,
                    idleSeconds = 1.0,
                    fieldDegrees = 30.0,
                )
            physical = frame.physical
            state = frame.state
            delta = frame.deltaDegrees
        }
        assertEquals(0.0, delta, TelescopePointing.ARRIVE_DEGREES)
        assertEquals(TelescopePointingState.HOLD, state)
    }

    @Test
    fun `空放大段冻结指向且不推进缓动`() {
        val logical = TelescopeMountAngles(Math.toRadians(10.0), 0.0)
        val frozen =
            TelescopePointing.update(
                logical = logical,
                physical = forward,
                state = TelescopePointingState.PUSH,
                deltaSeconds = frameSeconds,
                idleSeconds = 0.0,
                fieldDegrees = 0.01,
            )
        assertFalse(frozen.wrote)
        assertEquals(forward, frozen.physical)
        assertEquals(TelescopePointingState.PUSH, frozen.state)
        assertEquals(10.0, frozen.deltaDegrees, 1e-9)

        // 退档回 1° ⇒ 同一个 Δ 直接进 PUSH 并开始追
        val resumed =
            TelescopePointing.update(
                logical = logical,
                physical = frozen.physical,
                state = frozen.state,
                deltaSeconds = frameSeconds,
                idleSeconds = 0.0,
                fieldDegrees = 1.0,
            )
        assertTrue(resumed.wrote)
        assertEquals(TelescopePointingState.PUSH, resumed.state)
        assertTrue(resumed.deltaDegrees < 10.0)
    }

    @Test
    fun `俯仰永远不超过正七十度`() {
        val logical = TelescopeMountAngles(0.0, Math.toRadians(85.0))
        var physical = forward
        var state = TelescopePointingState.HOLD
        repeat(400) {
            val frame =
                TelescopePointing.update(
                    logical = logical,
                    physical = physical,
                    state = state,
                    deltaSeconds = frameSeconds,
                    idleSeconds = 0.0,
                    fieldDegrees = 30.0,
                )
            physical = frame.physical
            state = frame.state
            assertTrue(
                "俯仰 ${Math.toDegrees(physical.pitchRadians)}° 越界",
                physical.pitchRadians <= Math.toRadians(TelescopePointing.PITCH_MAX_DEGREES) + 1e-9,
            )
        }
        assertEquals(TelescopePointing.PITCH_MAX_DEGREES, Math.toDegrees(physical.pitchRadians), 0.05)
    }

    @Test
    fun `掉帧十秒也只转一帧上限`() {
        val logical = TelescopeMountAngles(Math.toRadians(60.0), 0.0)
        val frame =
            TelescopePointing.update(
                logical = logical,
                physical = forward,
                state = TelescopePointingState.PUSH,
                deltaSeconds = 10.0,
                idleSeconds = 0.0,
                fieldDegrees = 30.0,
            )
        assertTrue("单帧位移必须被夹住", 60.0 - frame.deltaDegrees <= TelescopePointing.MAX_STEP_DEGREES + 1e-6)
    }
}
