package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.FlightVelocity
import com.spacetraveler.flight.ThrottleLever
import com.spacetraveler.flight.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 驾驶 HUD 快照的读数单测（只测"文本与符号"，不测数值精度）。
 *
 * ## 为什么单独守这一层
 *
 * 负责人 2026-11-01 明确：「速度显示倒退时的速度应该显示为负值」。
 * 这是一个**只在后退时才会暴露**的缺陷：`speedKmPerSecond` 是合速度（模长），
 * 永远非负，所以正着开、倒着开在 HUD 上一模一样。单测比人眼可靠。
 */
class FlightTelemetryTest {

    /** 只有前进分量的状态。 */
    private fun stateWithForward(forwardKmPerSecond: Double) =
        FlightState(velocity = FlightVelocity(forwardKmPerSecond = forwardKmPerSecond))

    @Test
    fun `后退时读数带负号`() {
        val telemetry =
            buildFlightTelemetry(
                state = stateWithForward(-120.0),
                targetFinder = null,
                throttleLeverPosition = 0.2f,
                tier = ThrottleTier.SUBLIGHT,
            )
        assertEquals("倒退时显示速度必须是负前进分量", -120.0, telemetry.displaySpeedKmPerSecond, 1e-9)
        assertTrue("读数必须带负号，实际 ${telemetry.speedReadout}", telemetry.speedReadout.startsWith("-"))
    }

    @Test
    fun `前进时读数仍是合速度`() {
        val telemetry =
            buildFlightTelemetry(
                state = stateWithForward(240.0),
                targetFinder = null,
                throttleLeverPosition = 0.7f,
                tier = ThrottleTier.SUBLIGHT,
            )
        assertEquals(240.0, telemetry.displaySpeedKmPerSecond, 1e-9)
        assertTrue("前进不该出现负号，实际 ${telemetry.speedReadout}", !telemetry.speedReadout.startsWith("-"))
    }

    @Test
    fun `静止时读数是 0`() {
        val telemetry =
            buildFlightTelemetry(
                state = FlightState(),
                targetFinder = null,
                throttleLeverPosition = ThrottleLever.ZERO_SPEED_POSITION,
                tier = ThrottleTier.SUBLIGHT,
            )
        assertEquals("0 km/s", telemetry.speedReadout)
    }
}
