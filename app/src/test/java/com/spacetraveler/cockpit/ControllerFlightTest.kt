package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.interaction.PadReading
import org.junit.Assert.*
import org.junit.Test

class ControllerFlightTest {
    private val deck = CockpitControlDeck()
    private var lever = .5f
    private var now = 0.0

    private fun advance(y: Float, frames: Int, tier: ThrottleTier = ThrottleTier.SUBLIGHT, dt: Float = .02f) {
        repeat(frames) {
            now += dt
            val target = PadFrame(left = PadReading(y = y)).leverTarget(lever, dt)
            lever = deck.step(target, null, null, tier, lever, now, dt).lever
        }
    }

    @Test fun aCyclesSameModesAsDeckAndRightStickAlwaysMatchesTheLabels() {
        fun test(mode: CockpitStickMode, expected: CockpitStickChannels) {
            assertEquals(mode, deck.stickMode)
            assertEquals(expected, deck.step(null, controllerPitch(mode, 1f), 1f, ThrottleTier.SUBLIGHT,
                .5f, now, .02f).channels)
            deck.cycleMode(now)
            now += 1.0
        }
        test(CockpitStickMode.TURN, CockpitStickChannels(pitch = -1f, yaw = 1f))
        test(CockpitStickMode.ROLL, CockpitStickChannels(pitch = -1f, roll = 1f))
        test(CockpitStickMode.STRAFE, CockpitStickChannels(strafeUp = 1f, strafeRight = 1f))
        assertEquals(CockpitStickMode.TURN, deck.stickMode)
    }

    @Test fun releasePreservesLeverAndDoesNotDriveAFlightAxis() {
        advance(1f, 75)
        val saved = lever
        assertTrue(saved in 0.6f..0.8f)
        advance(.02f, 100)
        assertEquals(saved, lever, 0f)
        assertNull(PadFrame().leverTarget(lever, .02f))
        assertNull(PadFrame(left = PadReading(y = 1f)).leverTarget(lever, Float.NaN))
        advance(-1f, 50)
        assertTrue(lever < saved)
    }

    @Test fun analogTravelIsProportionalToTimeAndStickDeflection() {
        val slow = PadFrame(left = PadReading(y = .55f))
        val fast = PadFrame(left = PadReading(y = 1f))
        val a = fast.leverTarget(.5f, .05f)!!
        assertTrue(slow.leverTarget(.5f, .05f)!! < a)
        assertEquals(fast.leverTarget(a, .05f)!!, fast.leverTarget(.5f, .1f)!!, .00001f)
    }

    @Test fun frontStopRequiresDwellAndReverseInputLeavesOverdrive() {
        advance(1f, 225)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, lever, .00001f)
        advance(1f, 40)
        assertTrue(ThrottleLever.isOverdrive(lever))
        advance(-1f, 85)
        assertTrue(lever < ThrottleLever.TRAVEL_ZONE_END)
    }

    @Test fun rearStopRespectsTierAndDwell() {
        advance(-1f, 180)
        assertEquals(ThrottleLever.DOWNSHIFT_ZONE_END, lever, .00001f)
        advance(-1f, 15, ThrottleTier.SUPERCRUISE)
        assertFalse(ThrottleLever.isInDownshiftZone(lever))
        advance(-1f, 50, ThrottleTier.SUPERCRUISE)
        assertTrue(ThrottleLever.isInDownshiftZone(lever))
    }

    @Test fun speedKeyLabelsRemainVisibleForEveryTierAndMode() {
        for (tier in ThrottleTier.entries) for (mode in CockpitStickMode.entries) {
            val zh = controllerLegends(false, mode, tier, 1f)
            assertEquals("Y · 速度:Max", zh.speedMax)
            assertEquals("X · 速度:Min", zh.speedMin)
            assertEquals("B · 速度:0", zh.speedZero)
            val en = controllerLegends(true, mode, tier, .03f)
            assertEquals("Y · Speed:Max", en.speedMax)
            assertEquals("X · Speed:Min", en.speedMin)
            assertEquals("B · Speed:0", en.speedZero)
        }
    }

    @Test fun hintsCoverAllTenDirectionsAndEndZonesInBothLanguages() {
        val zh = CockpitStickMode.entries.map { controllerLegends(false, it, ThrottleTier.SUBLIGHT, .5f) }
        assertEquals(setOf("俯", "仰", "左偏", "右偏", "左滚转", "右滚转", "上平移", "下平移", "左平移", "右平移"),
            zh.flatMap { listOf(it.forward, it.back, it.left, it.right) }.toSet())
        assertEquals("模式：滚转模式", zh[1].mode)
        assertEquals("加速", zh[0].throttleUp)
        assertEquals("减速", zh[0].throttleDown)
        assertEquals("无限加速档", controllerLegends(false, CockpitStickMode.TURN, ThrottleTier.SUBLIGHT, .96f).throttleUp)
        assertEquals("退档", controllerLegends(false, CockpitStickMode.TURN, ThrottleTier.SUPERCRUISE, .03f).throttleDown)
        assertEquals("Mode: Strafe", controllerLegends(true, CockpitStickMode.STRAFE, ThrottleTier.SUBLIGHT, .5f).mode)
        assertEquals("Downshift", controllerLegends(true, CockpitStickMode.TURN, ThrottleTier.SUPERCRUISE, .02f).throttleDown)
    }
}
