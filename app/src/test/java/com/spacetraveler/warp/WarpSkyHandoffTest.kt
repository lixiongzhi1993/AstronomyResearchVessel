package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.HomeGalaxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跃迁天空交接：窗口提交程序化天、途中 impostor。 */
class WarpSkyHandoffTest {

    @Test
    fun `目标非母星系时预烘`() {
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = HomeGalaxy.ID,
                destinationGalaxyId = "galaxy:Other",
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = false,
                overshot = false,
                matchingSecondsLeft = 30.0,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertEquals("galaxy:Other", d.prefetchGalaxyId)
        assertNull(d.commitProceduralGalaxyId)
        assertNotNull(d.approachImpostor)
    }

    @Test
    fun `窗口打开时提交程序化天并清 impostor`() {
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = HomeGalaxy.ID,
                destinationGalaxyId = "galaxy:Other",
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = true,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertEquals("galaxy:Other", d.commitProceduralGalaxyId)
        assertNull("窗口期不再挂远方 impostor", d.approachImpostor)
    }

    @Test
    fun `已换上同一星系则不再提交`() {
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = HomeGalaxy.ID,
                destinationGalaxyId = "galaxy:Other",
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = true,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = "galaxy:Other",
            )
        assertNull(d.commitProceduralGalaxyId)
    }

    @Test
    fun `母星系落点不交程序化天`() {
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = null,
                destinationGalaxyId = HomeGalaxy.ID,
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = true,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertNull(d.prefetchGalaxyId)
        assertNull(d.commitProceduralGalaxyId)
        assertNull(d.approachImpostor)
    }

    @Test
    fun `匹配段缩短时 impostor 半角增大`() {
        val far = WarpSkyHandoff.approachHalfAngleDegrees(WarpSkyHandoff.approachProgress(40.0))
        val near = WarpSkyHandoff.approachHalfAngleDegrees(WarpSkyHandoff.approachProgress(2.0))
        assertTrue("靠近窗口应更大：$far -> $near", near > far)
    }
}
