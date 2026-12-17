package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.HomeGalaxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跃迁天空交接：窗口提交程序化天、途中 远方模型。 */
class WarpSkyHandoffTest {

    @Test
    fun `压缩航段也从巡航角径连续接到光斑`() {
        for (duration in listOf(10.0, 2.5)) {
            assertEquals(1.25f, WarpSkyHandoff.windowPointAngle(1.25f, duration, duration), 0.0001f)
            assertEquals(WarpApproachTimeline.GLARE_START_HALF_ANGLE_DEG,
                WarpSkyHandoff.windowPointAngle(1.25f, duration * 0.6, duration), 0.0001f)
        }
    }

    @Test
    fun `团用自身模型而同星系短跳不重复播放贴脸`() {
        assertEquals("cluster", WarpSkyHandoff.presentationId("cluster", null, "home"))
        assertEquals("cluster", WarpSkyHandoff.presentationId("cluster", "other", "home"))
        assertEquals("other", WarpSkyHandoff.presentationId(null, "other", "home"))
        assertNull(WarpSkyHandoff.presentationId(null, "other", "other"))
    }

    @Test
    fun `团航段只预烘成员星系且白闪才交接团内天空`() {
        fun decide(galaxy: String?, flash: Boolean, overshot: Boolean = false) = WarpSkyHandoff.decide(
            currentGalaxyId = "home", destinationGalaxyId = galaxy, destinationDirection = Vec3.FORWARD,
            homeGalaxyId = "home", isInTransit = true, isWithinCaptureWindow = flash, skySwapDue = flash,
            overshot = overshot, matchingSecondsLeft = null, alreadyAppliedProceduralGalaxyId = null,
            clusterId = "group",
        )
        for (galaxy in listOf(null, "member")) {
            val distant = decide(galaxy, false)
            assertTrue(distant.distantHalfAngleDeg!! in 0.18f..0.30f)
            assertNull(distant.commitClusterId)
            val peak = decide(galaxy, true)
            assertEquals(galaxy, peak.prefetchGalaxyId)
            assertNull(peak.commitProceduralGalaxyId)
            assertEquals("group", peak.commitClusterId)
            assertNull(decide(galaxy, true, overshot = true).commitClusterId)
        }
    }

    @Test
    fun `短跳和长跳都用同一颗三维光点单调放大到换天`() {
        for (duration in listOf(5.0, 10.0)) {
            var previous = 0f
            for (step in 0..1000) {
                val left = duration * (1.0 - step / 1000.0)
                val point = WarpSkyHandoff.windowPointAngle(0.18f, left, duration)
                val visual = WarpApproachTimeline.visualAt(left, true, point, duration, skyRadiusM = 1000f)
                assertEquals(!visual.skySwapDue, visual.modelVisible)
                assertEquals(1000f, visual.modelDistanceM, 1e-5f)
                if (visual.flashCover > 0f) {
                    assertEquals(75f, WarpApproachTimeline.halfAngleForScale(visual.modelScale), 1e-4f)
                    assertEquals(1f, visual.pointFillFraction, 1e-5f)
                }
                assertTrue("缩回 t=$left", visual.modelScale >= previous - 1e-5f)
                if (step == 0) assertEquals(0.18f, WarpApproachTimeline.halfAngleForScale(visual.modelScale), 1e-4f)
                previous = visual.modelScale
            }
            assertEquals(WarpApproachTimeline.IN_FACE_SCALE, previous, 1e-4f)
        }
    }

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
        assertNotNull(d.distantHalfAngleDeg)
    }

    @Test
    fun `白闪峰值那一帧才提交程序化天并清 远方模型`() {
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = HomeGalaxy.ID,
                destinationGalaxyId = "galaxy:Other",
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = true,
                skySwapDue = true,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertEquals("galaxy:Other", d.commitProceduralGalaxyId)
        assertNull("窗口期不再挂远方 远方模型", d.distantHalfAngleDeg)
    }

    @Test
    fun `窗口刚开但还没到白闪峰值时不提交`() {
        // P3 的语义变化：窗口一开**不再**换天。窗外先演"光点 → 光斑 → 模型贴脸"，
        // 换天必须藏到最后那一帧白闪里（否则模型还没出现，天已经换了）
        val d =
            WarpSkyHandoff.decide(
                currentGalaxyId = HomeGalaxy.ID,
                destinationGalaxyId = "galaxy:Other",
                destinationDirection = Vec3.FORWARD,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = true,
                isWithinCaptureWindow = true,
                skySwapDue = false,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertNull("窗口期但未到换天帧，不应提交", d.commitProceduralGalaxyId)
        assertNull("窗口期也不该退回远方 远方模型（那时是光斑 / 模型在演）", d.distantHalfAngleDeg)
        assertEquals("但预烘要一直在", "galaxy:Other", d.prefetchGalaxyId)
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
                skySwapDue = true,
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
                skySwapDue = true,
                overshot = false,
                matchingSecondsLeft = null,
                alreadyAppliedProceduralGalaxyId = null,
            )
        assertNull(d.prefetchGalaxyId)
        assertNull(d.commitProceduralGalaxyId)
        assertNull(d.distantHalfAngleDeg)
    }

    @Test
    fun `匹配段缩短时 远方模型 半角增大`() {
        val far = WarpSkyHandoff.approachHalfAngleDegrees(WarpSkyHandoff.approachProgress(40.0))
        val near = WarpSkyHandoff.approachHalfAngleDegrees(WarpSkyHandoff.approachProgress(2.0))
        assertTrue("靠近窗口应更大：$far -> $near", near > far)
    }
}
