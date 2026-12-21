package com.spacetraveler.autopilot

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航转向律的回归锁（A2）：目标方向（**船体局部**）→ 偏航 / 俯仰轴位。
 *
 * 这一组的价值在于**符号**：+X 是右、+Y 是上、−Z 是前，任何一处反号都会表现为
 * "越飞越远"（模拟器上很难一眼看出是控制律错还是锁定错）。
 */
class ApproachSteeringTest {

    @Test
    fun `目标在正前方时不转`() {
        val command = ApproachSteering.steeringCommandFor(Vec3(0f, 0f, -1f))
        assertTrue(command.isAligned)
    }

    @Test
    fun `目标在右侧时偏航为正且俯仰为零`() {
        val command = ApproachSteering.steeringCommandFor(Vec3(1f, 0f, 0f))
        assertTrue("右侧必须右转（+YAW）", command.yawAxis > 0f)
        assertEquals(0f, command.pitchAxis, 1e-6f)
    }

    @Test
    fun `目标在左侧时偏航为负`() {
        val command = ApproachSteering.steeringCommandFor(Vec3(-1f, 0f, 0f))
        assertTrue(command.yawAxis < 0f)
    }

    @Test
    fun `目标在上方时俯仰为正`() {
        val command = ApproachSteering.steeringCommandFor(Vec3(0f, 1f, 0f))
        assertTrue("上方必须抬头（+PITCH）", command.pitchAxis > 0f)
        assertEquals(0f, command.yawAxis, 1e-6f)
    }

    @Test
    fun `目标在正后方时偏航打满`() {
        val command = ApproachSteering.steeringCommandFor(Vec3(0f, 0f, 1f))
        assertEquals(1f, command.yawAxis, 1e-6f)
    }

    @Test
    fun `误差在死区内时两个轴都为 0`() {
        // 约 0.5° 的偏差：小于 1° 死区
        val command = ApproachSteering.steeringCommandFor(Vec3(0.0087f, 0f, -1f))
        assertTrue(command.isAligned)
    }

    @Test
    fun `非法方向不产生转动`() {
        assertTrue(ApproachSteering.steeringCommandFor(Vec3.ZERO).isAligned)
    }
}
