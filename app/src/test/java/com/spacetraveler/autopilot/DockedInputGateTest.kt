package com.spacetraveler.autopilot

import com.spacetraveler.flight.FlightInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 停靠输入闸的回归锁。
 *
 * 锁的是"锁死"这条需求（2026-11-20 拍板）里**容易漏掉的几条通道**：
 * 转动、平移、档位、档位化飞行的绝对目标速度、跃迁。只清 `longitudinal` 是不够的。
 */
class DockedInputGateTest {

    private val fullStickInput = FlightInput(
        yaw = 1f,
        pitch = -1f,
        roll = 0.5f,
        strafeRight = 1f,
        strafeUp = -1f,
        longitudinal = 1f,
        throttle = 1f,
        targetForwardSpeedKmPerSecond = 300f,
        forwardAccelerationFraction = 1f,
        forwardSpeedRangeKmPerSecond = 600f,
        brakeFraction = 0.75f,
        holdsForwardSpeed = false,
    )

    @Test
    fun `未停靠时原样返回同一个输入对象`() {
        assertSame(fullStickInput, DockedInputGate.apply(fullStickInput, docked = false))
    }

    @Test
    fun `停靠时所有转动与平移归零`() {
        val gated = DockedInputGate.apply(fullStickInput, docked = true, heldForwardSpeedKmPerSecond = 0f)

        assertEquals(0f, gated.yaw, 0f)
        assertEquals(0f, gated.pitch, 0f)
        assertEquals(0f, gated.roll, 0f)
        assertEquals(0f, gated.strafeRight, 0f)
        assertEquals(0f, gated.strafeUp, 0f)
        assertEquals(0f, gated.longitudinal, 0f)
    }

    @Test
    fun `停靠时前进速度被钉在停靠那一刻的值`() {
        // 停靠瞬间还有 0.4 km/s 的残余前进速度：锁住 = 保持这个速度，不是偷偷刹停、也不是继续加速。
        val gated = DockedInputGate.apply(fullStickInput, docked = true, heldForwardSpeedKmPerSecond = 0.4f)

        assertEquals(0.4f, gated.targetForwardSpeedKmPerSecond ?: Float.NaN, 0f)
        assertEquals(0f, gated.forwardAccelerationFraction ?: Float.NaN, 0f)
        assertEquals(0f, gated.brakeFraction ?: Float.NaN, 0f)
        assertTrue(gated.holdsForwardSpeed)
        assertEquals(0f, gated.throttle, 0f)
    }

    @Test
    fun `档位与跃迁在停靠时都被挡住`() {
        assertFalse(DockedInputGate.allowsTierChange(docked = true))
        assertFalse(DockedInputGate.allowsWarpJump(docked = true))
        assertFalse(DockedInputGate.allowsAttitudeChange(docked = true))
        assertTrue(DockedInputGate.allowsTierChange(docked = false))
        assertTrue(DockedInputGate.allowsWarpJump(docked = false))
    }

    @Test
    fun `降落与起飞按钮在停靠时互换`() {
        assertFalse(DockedInputGate.allowsLandingRequest(docked = true))
        assertTrue(DockedInputGate.allowsTakeoffRequest(docked = true))
        assertTrue(DockedInputGate.allowsLandingRequest(docked = false))
        assertFalse(DockedInputGate.allowsTakeoffRequest(docked = false))
    }

    @Test
    fun `停靠时中止接近被拒因为那会留下模式 FLIGHT 加阶段 DOCKED`() {
        assertFalse(DockedInputGate.allowsLandingCancel(docked = true))
        assertTrue(DockedInputGate.allowsLandingCancel(docked = false))
    }
}
