package com.spacetraveler.cockpit

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.cockpit.adapter.CockpitHandSampler
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.math.Vec3
import com.spacetraveler.tablet.CabinHandProbe
import com.spacetraveler.tablet.GrabOwnerSnapshot
import org.junit.Assert.*
import org.junit.Test

class FlightGripTest {
    private val stick = GrabCatalog.joystickLever.id
    private val throttle = GrabCatalog.throttleLever.id

    @Test fun eachLeverCanJoinTheOtherButNeverStealIt() {
        for ((first, second) in listOf(stick to throttle, throttle to stick)) {
            val owner = GrabOwnerSnapshot()
            owner.set(null)
            assertEquals(first, FlightGrip.select(null, first, null, null, true))
            assertEquals(second, FlightGrip.select(null, second, first, null, true))
            owner.claim(first)
            owner.claim("tablet")
            assertEquals(first, owner.get())
            assertEquals(second, FlightGrip.select(null, second, first, owner.get(), true))
            assertNull(FlightGrip.select(null, first, first, owner.get(), true))
            assertEquals(first, FlightGrip.select(first, second, second, owner.get(), true))
            assertNull(FlightGrip.select(first, first, second, owner.get(), false))
            assertEquals(second, FlightGrip.select(second, null, null, first, true))
            assertNull(FlightGrip.select(null, second, null, "tablet", true))
            assertNull(FlightGrip.select(null, second, null, "console", true))
            assertNull(FlightGrip.select(null, first, null, null, false))
        }
    }

    @Test fun syntheticHandsKeepTheirOwnSideAndPose() {
        val probe = CabinHandProbe()
        probe.set(CabinHandProbe.Pose(Vec3(-0.5f, 1f, 0f)), HandSide.LEFT)
        probe.set(CabinHandProbe.Pose(Vec3(0.5f, 1f, 0f), fist = false))
        val hands = CockpitHandSampler.of(requireNotNull(probe.frames())) { it == HandSide.LEFT }
        assertEquals(2, hands.size)
        assertTrue(hands.single { it.side == CockpitHandSample.Side.LEFT }.fist)
        assertFalse(hands.single { it.side == CockpitHandSample.Side.RIGHT }.fist)
        probe.clear()
        assertNull(probe.frames())
    }

    @Test fun detentsShakeBeforeFlashingAndKeepBothAxesLive() {
        val tier = ThrottleTier.SUPERCRUISE
        for (end in listOf(0f, 1f)) {
            val deck = CockpitControlDeck()
            var step = deck.step(end, 0.4f, 0.6f, tier, 0.5f, 0.0, 0.05f)
            // 手已经越界，先走满正常行程，滑架抵达卡位后才震动。
            val travelSeconds = if (end == 0f) 2 else 4
            repeat(travelSeconds * 20) {
                assertFalse(step.shaking)
                assertNull(ThrottleFeedback.bar(step.lever, tier))
                step = deck.step(end, 0.4f, 0.6f, tier, step.lever, (it + 1) * 0.05, 0.05f)
            }
            assertTrue(step.shaking)
            assertNull(ThrottleFeedback.bar(step.lever, tier))
            repeat(22) { step = deck.step(end, 0.4f, 0.6f, tier, step.lever, travelSeconds + (it + 1) * 0.05, 0.05f) }
            assertEquals(if (end == 0f) ThrottleFeedback.Bar.REAR else ThrottleFeedback.Bar.FRONT,
                ThrottleFeedback.bar(step.lever, tier))
            assertEquals(0.4f, requireNotNull(step.channels).pitch, 1e-5f)
            assertEquals(0.6f, requireNotNull(step.channels).yaw, 1e-5f)
        }
        assertNull(ThrottleFeedback.bar(0f, ThrottleTier.SUBLIGHT))
        assertTrue(ThrottleFeedback.brightness(0.0) > ThrottleFeedback.brightness(0.8))
        assertEquals(ThrottleFeedback.brightness(0.0), ThrottleFeedback.brightness(1.6), 1e-6f)
        assertTrue(ThrottleFeedback.gain(0.5f) in 0.01f..0.07f)
        assertTrue(ThrottleFeedback.gain(0.9f) < ThrottleFeedback.gain(0.6f))
        for (d in listOf(1f, 1.1f, Float.NaN)) assertEquals(0f, ThrottleFeedback.gain(d), 0f)
    }
}
