package com.spacetraveler.companion

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpTransit
import org.junit.Assert.*
import org.junit.Test

class FlightAnnouncementsTest {
    private val voice = FlightAnnouncements()
    private val warp = WarpTransit()
    private val target = WarpTarget("a", "A", WarpTargetKind.PLANETARY_SYSTEM, Vec3.FORWARD, 12.0)
    private var now = 0L
    private fun read(tier: ThrottleTier = ThrottleTier.SUPERCRUISE) = voice.update(tier, warp, now)

    @Test fun tiersAndLocks() {
        assertNull(read(ThrottleTier.SUBLIGHT))
        assertEquals("up0", read())
        ThrottleTier.jumpTiers.forEachIndexed { i, tier ->
            assertEquals("up" + (i + 1), read(tier))
            assertNull(read(tier))
        }
        for (level in 7 downTo 1) assertEquals("down$level", read(ThrottleTier.jumpTiers[level-1]))
        assertEquals("down0", read())
        assertEquals("slow", read(ThrottleTier.SUBLIGHT))
        warp.setTarget(target)
        assertEquals("lock", read(ThrottleTier.SUBLIGHT))
        assertNull(read(ThrottleTier.SUBLIGHT))
        warp.setTarget(null)
        assertEquals("stop", read(ThrottleTier.SUBLIGHT))
    }

    @Test fun chargeAndWindowFollowFlightClock() {
        warp.setTarget(target)
        read()
        warp.begin(true)
        assertEquals("prepare", read())
        val events = mutableListOf<String>()
        for (i in 1..185) {
            now += 100
            warp.tick(0.1f, (8.0 - i / 10.0).coerceAtLeast(0.0))
            read(if (i >= 38) ThrottleTier.JUMP_STELLAR else ThrottleTier.SUPERCRUISE)?.let(events::add)
        }
        assertEquals(listOf("digit3", "digit2", "digit1", "up1", "arrival") +
            (10 downTo 1).map { "digit$it" }, events.filterNot { it == "stop" })
    }

    @Test fun capturedArrivalUsesSublightClipOnceEvenAfterWarpReset() {
        warp.setTarget(target)
        warp.begin(false)
        read(ThrottleTier.JUMP_STELLAR)
        repeat(10) { warp.tick(.1f, 0.0) }
        read(ThrottleTier.JUMP_STELLAR)
        warp.reset()
        assertEquals("stop", voice.update(ThrottleTier.SUPERCRUISE, warp, now, docked = true))
        assertNull(read())
        now += 22750
        assertEquals("slow", read(ThrottleTier.SUBLIGHT))
        assertNull(read(ThrottleTier.SUBLIGHT))
        assertEquals("up0", read())
        assertEquals("up1", read(ThrottleTier.JUMP_STELLAR))
        assertEquals("down0", read())
        assertEquals("slow", read(ThrottleTier.SUBLIGHT))
    }

    @Test fun captureAndStopInSameFrameAnnounceOnlyOnce() {
        read(ThrottleTier.JUMP_STELLAR)
        assertEquals("slow", voice.update(ThrottleTier.SUBLIGHT, warp, now, docked = true))
        assertNull(read(ThrottleTier.SUBLIGHT))
    }
    @Test fun waypointAndAbort() {
        warp.setTarget(target)
        read()
        warp.begin(false)
        repeat(15) {
            warp.tick(.1f, 2.0, exitWindowAllowed = false)
            assertNull(read())
        }
        warp.tick(.1f, 2.0)
        assertEquals("arrival", read())
        warp.abort()
        assertEquals("stop", read())
        now += 5000
        assertNull(read())
    }
}
