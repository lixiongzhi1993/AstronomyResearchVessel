package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.warp.LandingSite
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/** 后台预加载门控语义。 */
class ArrivalBodyPreloadTest {

    @Test
    fun `无请求时门不开`() {
        val preload = ArrivalBodyPreload(Executors.newSingleThreadExecutor())
        val landing = fakeLanding("sys-a")
        assertFalse(preload.isReadyForGate(landing))
    }

    @Test
    fun `Idle状态可读`() {
        val preload = ArrivalBodyPreload(Executors.newSingleThreadExecutor())
        assertTrue(preload.stateOf() is ArrivalBodyPreload.State.Idle)
    }

    private fun fakeLanding(systemId: String): LandingSite {
        val system =
            WarpTarget(
                id = systemId,
                name = "Test",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = Vec3.FORWARD,
                distanceLightYears = 1.0,
            )
        return LandingSite(
            system = system,
            centerDirection = Vec3.FORWARD,
            distanceFromCenterAu = 0.1,
            location = WarpLocation(systemId = systemId),
        )
    }
}
