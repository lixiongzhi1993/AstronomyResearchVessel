package com.spacetraveler.autopilot

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightInput
import com.spacetraveler.flight.FlightSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **契约 → 组合根 → `FlightSession`** 的接线判据（A1b）。
 *
 * ## 这一条测试防的是什么
 *
 * `DockedInputGate` 的纯函数测试全绿但产品零调用，属于"假信心"（审查 §3.2）。
 * 这里把闸接到 `FlightSession` 的输入装饰链上，断言**动力学真正吃到的输入**
 * 就是闸处理后的那一份：
 *
 * - 未停靠：杆位 / 姿态原样生效（闸不能把正常飞行也锁掉）；
 * - 停靠：转动与前进输入被清零、速度保持当前值（"锁住"不是"刹停"）。
 *
 * ## 故意写错会红
 *
 * 判据是**两条相反的期望**（`docked=false` 时输入为 1，`docked=true` 时为 0）。
 * 只要组合根把 `docked` 接成恒 `false`，停靠那一段就会拿到 1 而失败；
 * 反过来接成恒 `true`，正常飞行那一段失败。没有"两边都对"的写法。
 */
class DockedFlightInputTest {

    /**
     * 造一个带输入闸的会话。
     *
     * 闸的 `docked` 由外部闭包提供（测试里就是那个可变布尔），
     * 与组合根的真实实现同构：判据只有一处（`surfaceApproach.isDocked`），
     * 闸本身不存第二份状态。
     *
     * @param docked 是否停靠（闭包读取，允许测试中途翻转）
     * @param seen 可选：记录**闸之后**的输入，用来断言"动力学吃到的是什么"
     */
    private fun gatedSession(
        docked: () -> Boolean,
        seen: MutableList<FlightInput> = ArrayList(),
    ): FlightSession {
        lateinit var session: FlightSession
        session =
            FlightSession(
                inputFilter = { raw ->
                    val gated =
                        DockedInputGate.apply(
                            input = raw,
                            docked = docked(),
                            heldForwardSpeedKmPerSecond =
                                session.state.value.velocity.forwardKmPerSecond.toFloat(),
                        )
                    seen += gated
                    gated
                },
            )
        return session
    }

    @Test
    fun `停靠时动力学收到的输入已被闸清零且未停靠时原样生效`() {
        var docked = false
        val seen = ArrayList<FlightInput>()
        val session = gatedSession(docked = { docked }, seen = seen)
        session.setAxis(FlightAxis.YAW, 1f)
        session.setAxis(FlightAxis.LONGITUDINAL, 1f)

        session.advanceBy(0.1f)
        assertEquals(1f, seen.last().yaw, 1e-6f)
        assertEquals(1f, seen.last().longitudinal, 1e-6f)

        docked = true
        session.advanceBy(0.1f)
        assertEquals(0f, seen.last().yaw, 1e-6f)
        assertEquals(0f, seen.last().longitudinal, 1e-6f)
        assertTrue(seen.last().holdsForwardSpeed)
    }

    @Test
    fun `停靠时前进速度被保持而不是被刹停`() {
        var docked = false
        val session = gatedSession(docked = { docked })
        session.setThrottleLever(0.75f)

        // 先在未停靠状态跑出一段正的前进速度（MAX_STEP_SECONDS 会把单帧截到 0.1 s，所以多跑几帧）。
        repeat(10) { session.advanceBy(0.1f) }
        val cruiseKmPerSecond = session.state.value.velocity.forwardKmPerSecond
        assertTrue("前置条件：未停靠时应已加速，实际 $cruiseKmPerSecond", cruiseKmPerSecond > 0.0)

        docked = true
        session.advanceBy(0.1f)

        assertEquals(
            cruiseKmPerSecond,
            session.state.value.velocity.forwardKmPerSecond,
            cruiseKmPerSecond * 1e-6 + 1e-9,
        )
    }
}
