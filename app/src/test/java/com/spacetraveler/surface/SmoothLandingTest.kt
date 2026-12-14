package com.spacetraveler.surface

import com.spacetraveler.universe.CelestialRenderPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin

class SmoothLandingTest {
    private val base = CelestialRenderPlacement(100.0, 30.0, 17.46, 140.0)

    @Test fun fullAngle90PreservesSilhouette() {
        val disc = SmoothLanding.discPlacement(base, 45.0)
        assertEquals(90.0, 2 * Math.toDegrees(asin(disc.renderRadiusM / disc.renderDistanceM)), 1e-9)
        assertEquals(base.renderDistanceM, disc.renderDistanceM, 0.0)
    }

    @Test fun touchdownKeepsProjectionFinite() {
        val disc = SmoothLanding.discPlacement(base, 90.0)
        assertTrue(disc.renderRadiusM < disc.renderDistanceM)
        assertEquals(89.0, disc.halfAngleDegrees, 0.0)
    }

    @Test fun contactIsIndependentOfLatitudeAndSeed() {
        assertFalse(SmoothLanding.GENERATE_WORLD)
        for (seed in listOf(1L, -42L)) {
            val field = TerrainHeightField.flat(seed, 6371000.0)
            assertEquals(0.0, field.contactHeightM(0.0, 1.0, 0.0), 0.0)
            assertEquals(0.0, field.contactHeightM(0.6, 0.0, -0.8), 0.0)
        }
    }
}
