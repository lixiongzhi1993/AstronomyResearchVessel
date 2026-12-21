package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.StarDustLengthTable
import org.junit.Assert.*
import org.junit.Test

class WarpStretchTest {
    @Test fun everyJumpChangesSkyAndDustOverItsSoundCue() {
        val visual = WarpStretch()
        val jumps = ThrottleTier.jumpTiers
        val lengths = mutableListOf<Float>()
        for (tier in jumps) {
            val start = visual.level
            visual.advance(tier, true, 0f)
            assertEquals(start, visual.level, 0f)
            visual.advance(tier, true, 2.5f)
            assertTrue(visual.level > start && visual.level < start + 1f)
            visual.advance(tier, true, 2.5f)
            assertEquals(start + 1f, visual.level, 0f)
            val source = floatArrayOf(1f, 0f, 0f)
            val output = FloatArray(3)
            requireNotNull(WarpScenery.of(Vec3.FORWARD, visual.strength)).panorama(source, output)
            lengths += output[2]
            for (level in 1..5) {
                assertEquals(StarDustLengthTable.shearLengthMeters(tier, level),
                    StarDustLengthTable.interpolatedLengthMeters(visual.level, level), 0.0001f)
            }
        }
        assertTrue(lengths.zipWithNext().all { (a,b) -> b > a })
        visual.advance(jumps[3], true, 3f)
        assertTrue(visual.level > 4 && visual.level < jumps.size)
        visual.advance(jumps[3], true, 3f)
        assertEquals(4f, visual.level, 0f)
    }

    @Test fun compressionAlsoChangesContinuouslyOverEachShift() {
        assertEquals(1f, WarpLens.visualRatio(0f), 0f)
        ThrottleTier.jumpTiers.forEachIndexed { i, tier ->
            val before = WarpLens.visualRatio(i.toFloat())
            val after = WarpLens.visualRatio(i + 1f)
            assertEquals(WarpLens.ratio(tier), after, 0.00001f)
            assertEquals((before + after) * 0.5f, WarpLens.visualRatio(i + 0.5f), 0.00001f)
        }
    }

    @Test fun interruptedShiftsFollowTheDisplayedLevelAndStopOnExit() {
        val visual = WarpStretch()
        visual.advance(ThrottleTier.JUMP_GROUP, true, 2f)
        val before = visual.level
        visual.advance(ThrottleTier.JUMP_SECTOR, true, 0f)
        assertEquals(before, visual.level, 0f)
        visual.advance(ThrottleTier.JUMP_SECTOR, true, 0.05f)
        assertTrue(visual.level < before && visual.level > 2)
        visual.advance(ThrottleTier.SUPERCRUISE, false, Float.NaN)
        assertTrue(visual.strength.isFinite())
        visual.advance(ThrottleTier.SUPERCRUISE, false, 0.4f)
        assertEquals(0f, visual.level, 0f)
    }

    @Test fun waypointPerformanceKeepsStretchUntilTheActualTransitEnds() {
        val visual = WarpStretch()
        visual.advance(ThrottleTier.JUMP_GROUP, inTransit = true, dt = 5f)
        repeat(480) {
            visual.advance(ThrottleTier.JUMP_INTERGALACTIC, inTransit = true, dt = 1f/60)
            assertTrue(visual.level in 4f..5f)
        }
        assertEquals(4f, visual.level, 0f)
        repeat(420) {
            visual.advance(ThrottleTier.JUMP_SECTOR, inTransit = true, dt = 1f/60)
            assertTrue(visual.level in 2f..4f)
        }
        assertEquals(2f, visual.level, 0f)
        visual.advance(ThrottleTier.SUPERCRUISE, inTransit = false, dt = WarpStretch.EXIT_SECONDS)
        assertEquals(0f, visual.level, 0f)
    }

    @Test fun clusterHandoffNeverDropsTheCurtainBetweenTiersFourAndTwo() {
        var fade = 1f
        for (step in 0..600) {
            val field = WarpApproachTimeline.visualAt((600-step)/60.0, true, cluster = true)
            val visual = field.takeIf { step !in 280..390 }
            val target = WarpRedshiftCurtain.target(true, false, WarpSkyHandoff.arrivalCurtain(visual), false)
            fade = WarpRedshiftCurtain.fadeStep(fade, target, 1f/60)
            assertTrue(fade >= 0.47f)
        }
        assertEquals(1f, WarpRedshiftCurtain.target(true, true, 0f, false), 0f)
        assertEquals(0f, WarpRedshiftCurtain.target(false, false, 1f, false), 0f)
    }
}
