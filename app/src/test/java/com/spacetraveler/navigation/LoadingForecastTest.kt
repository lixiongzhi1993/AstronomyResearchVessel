package com.spacetraveler.navigation

import org.junit.Assert.*
import org.junit.Test

class LoadingForecastTest {
    @Test fun forecastUsesSameCorridorAndIgnoresRecedingTarget() {
        val boundary = 1.0 / kotlin.math.sin(Math.toRadians(1.2))
        val far = boundary * kotlin.math.exp(3.0)
        assertEquals(30.0, LoadingPace.secondsToBoundary(10.0, far, 1.0, 1.0)!!, 1e-9)
        assertEquals(40.0, LoadingPace.secondsToBoundary(10.0, far, 1.0, .75)!!, 1e-9)
        assertEquals(0.0, LoadingPace.secondsToBoundary(10.0, boundary / 2, 1.0, 1.0)!!, 0.0)
        assertNull(LoadingPace.secondsToBoundary(10.0, far, 1.0, -.5))
        assertNull(LoadingPace.secondsToBoundary(10.0, Double.NaN, 1.0, 1.0))
    }
}
