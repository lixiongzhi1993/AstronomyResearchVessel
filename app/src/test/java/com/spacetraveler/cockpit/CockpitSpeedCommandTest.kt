package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 三个速度按钮的命令状态（用户 2026-12-09 需求第 1 条）。
 *
 * 四条判据：
 *
 * 1. 落点：Min = 退档档位边界、0 = 零速点、Max = 越界档下沿；
 * 2. 跃迁档下 Min / 0 置灰（不接受命令、也不自己跑），Max 一直可用；
 * 3. 杆是**滑过去**的，不是瞬移（单帧位移 ≤ 滑行速度 × dt）；
 * 4. 超巡的「速度 0」到位后在零速点附近抖动（幅度小、正负交替）。
 */
class CockpitSpeedCommandTest {

    /** 60 fps。 */
    private val dt = 1f / 60f

    @Test
    fun `三个按钮的落点分别是退档边界 零速点 越界档下沿`() {
        val command = CockpitSpeedCommand()

        assertTrue(command.activate(CockpitSpeedCommand.Button.MIN, ThrottleTier.SUPERCRUISE))
        val min = runUntilDone(command, from = ThrottleLever.ZERO_SPEED_POSITION, tier = ThrottleTier.SUPERCRUISE)
        assertEquals(ThrottleLever.DOWNSHIFT_ZONE_END, min, 1e-4f)

        assertTrue(command.activate(CockpitSpeedCommand.Button.MAX, ThrottleTier.SUBLIGHT))
        val max = runUntilDone(command, from = ThrottleLever.ZERO_SPEED_POSITION, tier = ThrottleTier.SUBLIGHT)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, max, 1e-4f)

        assertTrue(command.activate(CockpitSpeedCommand.Button.ZERO, ThrottleTier.SUBLIGHT))
        val zero = runUntilDone(command, from = 0.9f, tier = ThrottleTier.SUBLIGHT)
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, zero, 1e-4f)
    }

    @Test
    fun `跃迁档下 Min 与 0 置灰 Max 仍可用`() {
        val command = CockpitSpeedCommand()
        assertFalse(command.enabled(CockpitSpeedCommand.Button.MIN, ThrottleTier.JUMP_STELLAR))
        assertFalse(command.enabled(CockpitSpeedCommand.Button.ZERO, ThrottleTier.JUMP_OBSERVABLE))
        assertTrue(command.enabled(CockpitSpeedCommand.Button.MAX, ThrottleTier.JUMP_STELLAR))

        assertFalse("置灰按钮不接受命令", command.activate(CockpitSpeedCommand.Button.MIN, ThrottleTier.JUMP_STELLAR))
        assertNull(command.active)
        assertNull(
            "没有命令时不给目标杆位",
            command.nextDesired(0.5f, ThrottleTier.JUMP_STELLAR, nowSeconds = 1.0, deltaSeconds = dt),
        )
    }

    @Test
    fun `执行途中切到跃迁档会撤销命令`() {
        val command = CockpitSpeedCommand()
        assertTrue(command.activate(CockpitSpeedCommand.Button.ZERO, ThrottleTier.SUPERCRUISE))
        val first = command.nextDesired(0.9f, ThrottleTier.SUPERCRUISE, nowSeconds = 0.0, deltaSeconds = dt)
        assertNotNull("命令已接受，本帧必须有目标", first)

        assertNull(
            "档位变成跃迁档后置灰 = 撤销，不让杆去一个不存在的语义",
            command.nextDesired(0.9f, ThrottleTier.JUMP_STELLAR, nowSeconds = 0.1, deltaSeconds = dt),
        )
        assertNull(command.active)
    }

    @Test
    fun `杆是滑过去而不是瞬移`() {
        val command = CockpitSpeedCommand()
        assertTrue(command.activate(CockpitSpeedCommand.Button.MIN, ThrottleTier.SUPERCRUISE))
        val start = ThrottleLever.ZERO_SPEED_POSITION
        val next = command.nextDesired(start, ThrottleTier.SUPERCRUISE, nowSeconds = 0.0, deltaSeconds = dt)!!
        val step = start - next
        assertEquals(
            "单帧位移必须是滑行速度 × dt",
            CockpitSpeedCommand.SLIDE_PER_SECOND * dt,
            step,
            1e-5f,
        )
        assertTrue("一帧不可能到点", next > ThrottleLever.DOWNSHIFT_ZONE_END)
    }

    @Test
    fun `低速档的速度0到位后就结束命令`() {
        val command = CockpitSpeedCommand()
        assertTrue(command.activate(CockpitSpeedCommand.Button.ZERO, ThrottleTier.SUBLIGHT))
        val end = runUntilDone(command, from = 0.8f, tier = ThrottleTier.SUBLIGHT)
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, end, 1e-4f)
        assertNull("亚光速零速是真实存在的，到位即结束", command.active)
    }

    @Test
    fun `超巡的速度0到位后在零速点附近抖动`() {
        val command = CockpitSpeedCommand()
        assertTrue(command.activate(CockpitSpeedCommand.Button.ZERO, ThrottleTier.SUPERCRUISE))
        // 先滑到零速点附近
        var position = 0.8f
        repeat(120) {
            position = command.nextDesired(position, ThrottleTier.SUPERCRUISE, nowSeconds = it * dt.toDouble(), deltaSeconds = dt)
                ?: position
        }
        assertNotNull("超巡下命令必须保持激活（一直抖）", command.active)
        assertEquals(
            "抖动中心是零速点",
            ThrottleLever.ZERO_SPEED_POSITION,
            position,
            CockpitSpeedCommand.ZERO_JITTER_AMPLITUDE * 1.5f,
        )

        // 相位差半个周期（0.25 s @ 2 Hz）应当落在零速点的另一侧
        val opposite =
            command.nextDesired(
                current = ThrottleLever.ZERO_SPEED_POSITION,
                tier = ThrottleTier.SUPERCRUISE,
                nowSeconds = (1.0 / (4.0 * CockpitSpeedCommand.ZERO_JITTER_HZ)),
                deltaSeconds = dt,
            )!!
        assertTrue("抖幅必须很小（看不见杆在抖）", abs(opposite - ThrottleLever.ZERO_SPEED_POSITION) < 0.01f)
    }

    @Test
    fun `抓住推杆会撤销按钮命令`() {
        val command = CockpitSpeedCommand()
        assertTrue(command.activate(CockpitSpeedCommand.Button.MAX, ThrottleTier.SUBLIGHT))
        command.cancel()
        assertNull(command.active)
        assertNull(command.nextDesired(0.6f, ThrottleTier.SUBLIGHT, nowSeconds = 1.0, deltaSeconds = dt))
    }

    /** 一直推进到命令结束，返回最后的杆位。 */
    private fun runUntilDone(command: CockpitSpeedCommand, from: Float, tier: ThrottleTier): Float {
        var position = from
        var nowSeconds = 0.0
        repeat(600) { // 10 s 上限：任何按钮都该在 1.2 s 内到点
            if (command.active == null) return position
            position = command.nextDesired(position, tier, nowSeconds, dt) ?: return position
            nowSeconds += dt
        }
        return position
    }
}
