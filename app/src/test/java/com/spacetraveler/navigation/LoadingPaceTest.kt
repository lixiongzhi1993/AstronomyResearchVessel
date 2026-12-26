package com.spacetraveler.navigation

import org.junit.Assert.*
import org.junit.Test

class LoadingPaceTest {
    private fun pace(distance: Double = 80.0, elapsed: Double = 2.0,
                     cosine: Double = 1.0, pending: Boolean = true, base: Double = 10.0) =
        LoadingPace.seconds(base, distance, 1.0, elapsed, 36.0, cosine, pending)

    @Test fun keepTimeForAnOverdueNearbyAtlasWithoutBlockingFlight() {
        assertEquals(24.0, pace(distance = 25.0, elapsed = 34.0), 0.000001)
        assertEquals(17.5, pace(distance = 25.0, elapsed = 38.0), 0.000001)
        assertEquals(10.0, pace(distance = 25.0, elapsed = 42.0), 0.0)
        assertEquals(10.0, pace(distance = 25.0, elapsed = 34.0, pending = false), 0.0)
        assertEquals(10.0, pace(distance = 25.0, elapsed = 34.0, cosine = -0.1), 0.0)
        assertEquals(10.0, pace(distance = 1000.0, elapsed = 34.0), 0.0)
    }

    @Test fun onlySlowWhenClosingWithRealWorkAndInsufficientTime() {
        assertEquals(10.0, pace(elapsed = 0.0), 0.0)
        assertEquals(17.0, pace(elapsed = 1.0), 0.0)
        assertEquals(24.0, pace(), 0.0)
        assertEquals(10.0, pace(distance = 1e6), 0.0)
        assertEquals(10.0, pace(distance = 1.0), 0.0)
        assertEquals(10.0, pace(cosine = -1.0), 0.0)
        assertEquals(10.0, pace(cosine = Double.NaN), 0.0)
        assertEquals(10.0, pace(elapsed = 46.0), 0.0)
        assertEquals(10.0, pace(pending = false), 0.0)
        assertEquals(60.0, pace(base = 60.0), 0.0)
    }
}
