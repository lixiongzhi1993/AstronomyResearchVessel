package com.spacetraveler.porthole

import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.universe.RenderTier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyPlacementGateTest {
    @Test fun smallPointsSkipOnlyTheUnneededPlacement() {
        assertTrue(skipProxyPlacement(0.2f, requestedSphere = false, preparing = false))
        assertFalse(skipProxyPlacement(0.2f, requestedSphere = true, preparing = false))
        assertFalse(skipProxyPlacement(0.2f, requestedSphere = false, preparing = true))
        val cutoff = MIN_DISC_HALF_ANGLE_DEG.toFloat()
        assertFalse(skipProxyPlacement(cutoff, false, false))
        assertTrue(skipProxyPlacement(Math.nextDown(cutoff), false, false))
        assertFalse(skipProxyPlacement(Float.NaN, false, false))
    }

    @Test fun noEligibleDiscSphereOrPreparationIsLost() {
        val boundary = SurfaceBandSpec.T0_T1_BOUNDARY_DEG
        val values = listOf(0f, 0.05f, 1.199f, 1.2f, 1.21f, 2f, 11.99f, 12f, 90f)
        for (half in values) for (physical in values) {
            for (tier in RenderTier.entries + null) {
                val requested = tier != null &&
                    (tier.ordinal >= RenderTier.LOW.ordinal || half >= SPHERE_STAR_MIN_HALF_ANGLE_DEG)
                for (preparing in listOf(false, true)) {
                    for (smooth in listOf(false, true)) {
                        val low = !(smooth && physical >= boundary) && requested
                        val oldDiscEligible = !preparing && !low && half >= MIN_DISC_HALF_ANGLE_DEG
                        val oldSphereEligible = preparing || low || half >= boundary
                        if (oldDiscEligible || oldSphereEligible) {
                            assertFalse(skipProxyPlacement(half, requested, preparing))
                        }
                    }
                }
            }
        }
    }
}
