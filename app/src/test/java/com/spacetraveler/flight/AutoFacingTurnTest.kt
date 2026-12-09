package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 自动朝向四段剖面的回归锁（`flight-controls.md` §2.2）。
 *
 * 四条判据缺一不可：
 *
 * 1. **有上限**：任何一帧的角速度都不超过本轴上限，单帧变化不超过斜坡 —— 不许跳变；
 * 2. **四段真的出现**：长角转向必须读到加速 / 恒速 / 减速 / 锁定；短角转向**不许**出现恒速段；
 * 3. **刹车角是反解的**：刹车开始的剩余角 = `v²/(2a)`，不是固定阈值；
 * 4. **不越死区**：整段仿真收敛到死区边界，不冲过头。
 */
class AutoFacingTurnTest {

    /** 偏航上限（rad/s），与飞控同一个值。 */
    private val yawCap = FlightDynamics.YAW_RATE_RAD_PER_SECOND.toDouble()

    /** 俯仰上限（rad/s）。 */
    private val pitchCap = FlightDynamics.PITCH_RATE_RAD_PER_SECOND.toDouble()

    /** 60 fps。 */
    private val dt = 1.0 / 60.0

    private fun deg(radians: Double): Double = Math.toDegrees(radians)

    @Test
    fun `从静止开始第一帧是加速段且角速度不超过斜坡`() {
        val step = AutoFacingTurn.step(Math.PI, 0.0, yawCap, dt)
        assertEquals(TurnSegment.ACCELERATE, step.segment)
        assertTrue("必须开始转", step.rateRadPerSecond > 0.0)
        assertTrue(
            "单帧变化不能超过 a·dt",
            step.rateRadPerSecond <= AutoFacingTurn.rampAccelerationRadPerSecondSquared * dt + 1e-9,
        )
    }

    @Test
    fun `长角转向会爬到上限并停在上限成为恒速段`() {
        var rate = 0.0
        var sawCruise = false
        repeat(120) {
            val step = AutoFacingTurn.step(Math.PI, rate, yawCap, dt)
            rate = step.rateRadPerSecond
            assertTrue("角速度不许超过本轴上限", rate <= yawCap + 1e-9)
            if (step.segment == TurnSegment.CRUISE) {
                sawCruise = true
                assertEquals("恒速段钉在上限", yawCap, rate, 1e-9)
            }
        }
        assertTrue("180° 转向必须经过恒速段", sawCruise)
        assertEquals("2 s 后仍在上限", yawCap, rate, 1e-9)
    }

    @Test
    fun `刹车角等于当前角速度按斜坡减到零所转过的角度`() {
        val brakingAngle = AutoFacingTurn.brakingAngleForRate(yawCap)
        val expected = yawCap * yawCap / (2.0 * AutoFacingTurn.rampAccelerationRadPerSecondSquared)
        assertEquals(expected, brakingAngle, 1e-12)
        // 物理量核对：偏航上限 0.293 rad/s（2026-12-09 起为原 0.44 的 2/3）
        // 的刹车角约 1.87°（原 4.2°）。上限降了、斜坡加速度没降，所以刹车角按 v² 缩到 4/9。
        assertEquals(1.87, deg(brakingAngle), 0.01)
        // 俯仰上限更低 ⇒ 刹车角更小（这就是"阈值不能用固定角度"的原因）
        assertTrue(AutoFacingTurn.brakingAngleForRate(pitchCap) < brakingAngle)
    }

    @Test
    fun `刹车阈值由剩余角反解而不是固定角度`() {
        val brakingAngle = AutoFacingTurn.brakingAngleForRate(yawCap)
        // 剩余角比刹车角多一点（已在死区之内算起）：还在恒速段
        val cruising = AutoFacingTurn.step(
            remainingRadians = AutoFacingTurn.DEADBAND_RADIANS + brakingAngle + 0.01,
            currentRateRadPerSecond = yawCap,
            axisCapRadPerSecond = yawCap,
            deltaSeconds = dt,
        )
        assertEquals(TurnSegment.CRUISE, cruising.segment)

        // 剩余角比刹车角少一点：必须开始减速
        val braking = AutoFacingTurn.step(
            remainingRadians = AutoFacingTurn.DEADBAND_RADIANS + brakingAngle - 0.01,
            currentRateRadPerSecond = yawCap,
            axisCapRadPerSecond = yawCap,
            deltaSeconds = dt,
        )
        assertEquals(TurnSegment.BRAKE, braking.segment)
        assertTrue("必须真的在减速", braking.rateRadPerSecond < yawCap)
    }

    @Test
    fun `短角转向不出现恒速段`() {
        // 2° 剩余角，扣掉 1° 死区后只剩 1°，爬不到偏航上限
        var rate = 0.0
        var remaining = Math.toRadians(2.0)
        val segments = mutableSetOf<TurnSegment>()
        repeat(120) {
            if (remaining > 0.0) {
                val step = AutoFacingTurn.step(remaining, rate, yawCap, dt)
                rate = step.rateRadPerSecond
                segments += step.segment
                remaining -= rate * dt
            }
        }
        assertFalse("短角转向不该有恒速段", TurnSegment.CRUISE in segments)
        assertTrue("必须经过加速段", TurnSegment.ACCELERATE in segments)
        assertTrue("必须经过减速段", TurnSegment.BRAKE in segments)
        assertTrue("最终必须锁定", TurnSegment.LOCKED in segments)
    }

    @Test
    fun `整段仿真单调收敛到死区且不冲过头`() {
        var rate = 0.0
        var remaining = Math.toRadians(90.0)
        var previousRemaining = remaining
        var lastStep = AutoFacingTurn.step(remaining, rate, yawCap, dt)
        repeat(1200) {
            lastStep = AutoFacingTurn.step(remaining, rate, yawCap, dt)
            rate = lastStep.rateRadPerSecond
            remaining -= rate * dt
            assertTrue("剩余角只能单调减少", remaining <= previousRemaining + 1e-12)
            previousRemaining = remaining
            assertTrue("角速度不许超过上限", rate <= yawCap + 1e-9)
        }
        assertEquals(TurnSegment.LOCKED, lastStep.segment)
        assertTrue("不能冲过死区边界太多", remaining >= -0.005)
        assertTrue("必须停在死区附近", remaining <= AutoFacingTurn.DEADBAND_RADIANS + 0.01)
        assertEquals("锁定后角速度归零", 0.0, rate, 1e-9)
    }

    @Test
    fun `正在背离目标时先把角速度刹到零再反向`() {
        var rate = -0.3
        val first = AutoFacingTurn.step(Math.PI / 3, rate, yawCap, dt)
        assertEquals(TurnSegment.ACCELERATE, first.segment)
        assertTrue("角速度必须朝 0 走", first.rateRadPerSecond > rate)
        assertTrue("第一帧不许越过 0 变成正向", first.rateRadPerSecond < 0.0)
        repeat(60) {
            val step = AutoFacingTurn.step(Math.PI / 3, rate, yawCap, dt)
            rate = step.rateRadPerSecond
        }
        assertTrue("最终必须朝目标转为正", rate > 0.0)
    }

    @Test
    fun `已进入死区且已刹停时报锁定`() {
        val step = AutoFacingTurn.step(
            remainingRadians = AutoFacingTurn.DEADBAND_RADIANS * 0.5,
            currentRateRadPerSecond = 0.0,
            axisCapRadPerSecond = yawCap,
            deltaSeconds = dt,
        )
        assertTrue(step.isLocked)
        assertEquals(0.0, step.rateRadPerSecond, 1e-12)
    }

    @Test
    fun `非法输入一律命令停止而不是返回NaN`() {
        val cases = listOf(
            AutoFacingTurn.step(Double.NaN, 0.1, yawCap, dt),
            AutoFacingTurn.step(1.0, Double.NaN, yawCap, dt),
            AutoFacingTurn.step(1.0, 0.1, 0.0, dt),
            AutoFacingTurn.step(1.0, 0.1, -1.0, dt),
            AutoFacingTurn.step(1.0, 0.1, yawCap, 0.0),
            AutoFacingTurn.step(1.0, 0.1, yawCap, Double.NaN),
        )
        for (step in cases) {
            assertEquals(TurnSegment.LOCKED, step.segment)
            assertEquals(0.0, step.rateRadPerSecond, 0.0)
        }
    }

    @Test
    fun `轴位比例与轴位同号且被夹到正负一`() {
        assertEquals(0.5, AutoFacingTurn.axisFraction(yawCap * 0.5, yawCap), 1e-12)
        assertEquals(-0.5, AutoFacingTurn.axisFraction(-yawCap * 0.5, yawCap), 1e-12)
        assertEquals(1.0, AutoFacingTurn.axisFraction(yawCap * 3.0, yawCap), 0.0)
        assertEquals(-1.0, AutoFacingTurn.axisFraction(-yawCap * 3.0, yawCap), 0.0)
        assertEquals(0.0, AutoFacingTurn.axisFraction(0.1, 0.0), 0.0)
        assertEquals(0.0, AutoFacingTurn.axisFraction(Double.NaN, yawCap), 0.0)
    }

    @Test
    fun `剖面段与角速度的单调关系自洽`() {
        // 剩余角足够大时理想值被上限截断；逐点扫描不许出现 NaN，也不许负角速度
        var remainingDegrees = 0.5
        while (remainingDegrees <= 180.0) {
            val step = AutoFacingTurn.step(
                remainingRadians = Math.toRadians(remainingDegrees),
                currentRateRadPerSecond = 0.0,
                axisCapRadPerSecond = yawCap,
                deltaSeconds = dt,
            )
            assertTrue("角速度不许为负", step.rateRadPerSecond >= 0.0)
            assertFalse("不许出现 NaN", step.rateRadPerSecond.isNaN())
            assertTrue("角速度不许超过上限", step.rateRadPerSecond <= yawCap + 1e-9)
            if (abs(remainingDegrees - 180.0) < 1e-9) {
                assertEquals("最远剩余角一定被上限截断", TurnSegment.ACCELERATE, step.segment)
            }
            remainingDegrees += 0.5
        }
    }
}
