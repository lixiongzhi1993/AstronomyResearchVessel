package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleLever.DOWNSHIFT_ZONE_END as MIN
import com.spacetraveler.drive.ThrottleLever.TRAVEL_ZONE_END as MAX
import com.spacetraveler.drive.ThrottleLever.ZERO_SPEED_POSITION as CENTER
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.flight.SystemCruiseBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按真实顺序把座舱输出交给飞控，读回实际纵向速度，覆盖机械卡位与判档之间的等待期。 */
class ThrottleResponseTest {
    private class Rig(tier: ThrottleTier, val fps: Int = 60) {
        val session = FlightSession().apply { setTier(tier) }
        private val deck = CockpitControlDeck()
        private var frames = 0
        val speed get() = session.state.value.velocity.forwardKmPerSecond
        val lever get() = session.throttleLever()

        fun tick(hand: Float?) {
            val dt = 1f / fps
            val step = deck.step(hand, null, null, session.tier(), lever, ++frames * dt.toDouble(), dt)
            session.setCockpitThrottleLever(step.lever, step.speedLever)
            session.advanceBy(dt)
        }

        fun hold(hand: Float?, seconds: Int) = repeat(fps * seconds) { tick(hand) }
    }

    @Test
    fun `低速双向全程杆走六秒速度晚约两秒半松手后继续追杆`() {
        for (fps in listOf(30, 60, 72, 90, 120)) {
            val rig = Rig(ThrottleTier.SUBLIGHT, fps)
            rig.hold(MAX, 4)
            assertEquals(MAX, rig.lever, 0f)
            assertTrue(rig.speed in 90.0..110.0)
            rig.hold(null, 2)
            assertEquals(200.0, rig.speed, 1.0)
            for (target in listOf(MIN, MAX)) {
                val reverse = target == MIN
                val firstHalf = if (reverse) 4 else 2
                rig.hold(target, firstHalf)
                assertEquals(CENTER, rig.lever, 1e-5f)
                assertTrue(if (reverse) rig.speed > 0 else rig.speed < 0)
                rig.hold(target, 6 - firstHalf)
                assertEquals(target, rig.lever, 0f)
                val limit = if (reverse) -100.0 else 200.0
                var frames = 0
                while (rig.speed / limit < 0.995 && frames < 4 * fps) {
                    rig.tick(null)
                    frames++
                }
                val lag = frames.toDouble() / fps
                assertTrue("$fps fps 目标 $target 迟滞 $lag 秒", lag in 2.35..2.65)
                assertEquals(limit, rig.speed, 1.0)
            }
        }
    }

    @Test
    fun `超巡有意停在Min会倒车且按当前行星系上限的五分之一定标`() {
        for (band in listOf(SystemCruiseBand.DEFAULT, SystemCruiseBand.forSpanAu(4.0), SystemCruiseBand.forSpanAu(0.01))) {
            val rig = Rig(ThrottleTier.SUPERCRUISE)
            rig.session.setSupercruiseBand(band)
            rig.hold(MAX, 6)
            assertEquals(band.max, rig.speed, band.max * 0.001)
            rig.hold(MIN, 6)
            assertEquals(MIN, rig.lever, 0f)
            assertTrue(rig.speed > -band.max / 5)
            rig.hold(null, 3)
            assertEquals(-band.max / 5, rig.speed, band.max * 0.001)
            assertEquals(-1f, ThrottleLever.longitudinalFraction(ThrottleTier.SUPERCRUISE, MIN, band), 1e-6f)
            assertEquals(ThrottleTier.SUPERCRUISE, rig.session.tier())
        }
    }

    @Test
    fun `超巡从不同起速直拉DN直到退入低速并自动回中全程无倒车`() {
        for (start in listOf(MAX, 0.7f, CENTER)) {
            val rig = Rig(ThrottleTier.SUPERCRUISE)
            rig.hold(start, 6)
            repeat(10 * rig.fps) {
                rig.tick(0f)
                assertTrue("起始杆位 $start 第 $it 帧倒车 ${rig.speed}", rig.speed >= 0.0)
            }
            assertEquals(ThrottleTier.SUBLIGHT, rig.session.tier())
            assertEquals(CENTER, rig.lever, 0f)
            assertEquals(0.0, rig.speed, 0.0)
            rig.tick(null)
            rig.hold(MIN, 3)
            assertEquals(-100.0, rig.speed, 1.0)
        }
    }

    @Test
    fun `巡航途中量程改变仍按新上限反推且急刹不倒车`() {
        val rig = Rig(ThrottleTier.SUPERCRUISE)
        val small = SystemCruiseBand.forSpanAu(4.0)
        rig.hold(MAX, 6)
        rig.hold(0f, 1)
        rig.session.setSupercruiseBand(small)
        repeat(9 * rig.fps) {
            rig.tick(0f)
            assertTrue(rig.speed in 0.0..small.max)
        }
        assertEquals(ThrottleTier.SUBLIGHT, rig.session.tier())
        rig.tick(null)
        rig.session.setTier(ThrottleTier.SUPERCRUISE)
        rig.hold(MIN, 3)
        assertEquals(-0.2, rig.speed / small.max, 0.001)
        val smaller = SystemCruiseBand.forSpanAu(0.1)
        rig.session.setSupercruiseBand(smaller)
        assertEquals(-0.2, rig.speed / smaller.max, 0.001)
    }

    @Test
    fun `跃迁通过机械中点仍前进到Min才停`() {
        val rig = Rig(ThrottleTier.JUMP_STELLAR)
        rig.hold(MAX, 9)
        assertEquals(1.0, rig.speed / ThrottleTier.JUMP_STELLAR.maxKmPerSecond, 0.001)
        rig.hold(MIN, 6)
        assertEquals(MIN, rig.lever, 0f)
        assertTrue(rig.speed > 0.0)
        rig.hold(null, 3)
        assertEquals(0.0, rig.speed, 0.0)
    }
}
