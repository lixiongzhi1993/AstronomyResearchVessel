package com.spacetraveler.musicbox.playback

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayheadMathTest {
    @Test fun fullCircleDoesNotWrapToEmpty() {
        assertEquals(0f, PlayheadMath.fillSweepRad(0f), 0f)
        assertEquals(PlayheadMath.TWO_PI, PlayheadMath.fillSweepRad(1f), 0f)
        assertEquals(.2f, PlayheadMath.fillStartLongitudeRad(.2f, 1f), 1e-5f)
        assertEquals(PlayheadMath.TWO_PI * .75f, PlayheadMath.fillStartLongitudeRad(0f, .25f), 1e-5f)
    }

    @Test fun scrubOnlyUsesHorizontalViewerRightAtPinch() {
        val held = RecordScrub("a", Vec3.ZERO, Vec3(1f, .6f, 0f), .25f)
        held.drag(Vec3(.4f, .3f, 0f))
        assertEquals(.25f, held.progress, 1e-5f)
        held.drag(Vec3(.2f, -.2f, .125f))
        assertEquals(.75f, held.progress, 1e-5f)
        held.drag(Vec3.ZERO)
        assertEquals(.25f, held.progress, 1e-5f)
    }

    @Test fun endpointOvershootDoesNotAccumulate() {
        val held = RecordScrub("a", Vec3.ZERO, Vec3.FORWARD, 0f)
        held.drag(Vec3.RIGHT * .25f)
        assertEquals(1f, held.progress, 0f)
        held.drag(Vec3.RIGHT)
        assertEquals(1f, held.progress, 0f)
        held.drag(Vec3.RIGHT * .975f)
        assertEquals(.9f, held.progress, 1e-5f)
        held.drag(Vec3.ZERO)
        assertEquals(0f, held.progress, 0f)
        held.drag(Vec3.RIGHT * .05f)
        assertEquals(.2f, held.progress, 1e-5f)
    }

    @Test fun invalidProgressIsSafe() {
        assertEquals(0f, PlayheadMath.progressOf(null), 0f)
        assertEquals(0f, PlayheadMath.progressOf(Float.NaN), 0f)
        assertEquals(1f, PlayheadMath.progressOf(1.7f), 0f)
        assertEquals(0f, PlayheadMath.progressOf(-.2f), 0f)
    }
}
