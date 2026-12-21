package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HoloportIndicatorPose]：把一次瞄准结果翻成"弧从哪开始、落点在哪、高差多少"。
 *
 * 为什么要测：适配层（`HoloportIndicator`）只该写字，几何错在这里会直接表现为
 * "弧悬空 / 落点圈埋进地里 / 被拒时什么都不画"，而这三样在截图里都很难与
 * "地形本来就起伏"区分开。
 */
class HoloportIndicatorPoseTest {

    private val origin = Vec3(1.0f, 0.5f, -2.0f)

    private fun aim(
        landing: HorizontalPoint?,
        distanceM: Double,
        requestedM: Double,
        shortened: Boolean = false,
        block: HoloportBlock = if (landing == null) HoloportBlock.TOO_STEEP else HoloportBlock.NONE,
    ) = HoloportAim(
        origin = HorizontalPoint(origin.x.toDouble(), origin.z.toDouble()),
        landing = landing,
        distanceM = distanceM,
        requestedDistanceM = requestedM,
        shortened = shortened,
        block = block,
        arcHeightM = Holoport.arcHeightOf(distanceM),
    )

    @Test
    fun `可用时弧画到落点且落点圈存在`() {
        val landing = HorizontalPoint(1.0, -5.0)
        val pose =
            HoloportIndicatorPose.of(
                aim = aim(landing, distanceM = 3.0, requestedM = 3.0),
                originStageM = origin,
                yawRadians = 0f,
                landingGroundYM = 0.2,
            )
        assertTrue(pose.usable)
        assertTrue(pose.hasLandingRing)
        // yaw = 0 → 正前方 = Stage −Z
        assertEquals(0.0, pose.landingOffsetM.xM, 1e-6)
        assertEquals(-3.0, pose.landingOffsetM.zM, 1e-6)
        // 落点高差 = 落点地面 − 弧起点地面
        assertEquals(-0.3, pose.landingHeightM, 1e-6)
        val ring = pose.landingRingStageM()
        assertNotNull(ring)
        assertEquals(1.0f, ring!!.x, 1e-6f)
        assertEquals(0.2f, ring.y, 1e-6f)
        assertEquals(-5.0f, ring.z, 1e-6f)
    }

    @Test
    fun `落点被拒时按推杆量画红弧且没有落点圈`() {
        val pose =
            HoloportIndicatorPose.of(
                aim = aim(landing = null, distanceM = 0.0, requestedM = 5.0),
                originStageM = origin,
                yawRadians = 0f,
                landingGroundYM = null,
            )
        assertFalse(pose.usable)
        assertFalse(pose.hasLandingRing)
        assertNull(pose.landingRingStageM())
        // 仍然按"想去的距离"画弧：玩家要能看见推杆有反应
        assertEquals(0.0, pose.landingOffsetM.xM, 1e-6)
        assertEquals(-5.0, pose.landingOffsetM.zM, 1e-6)
        assertEquals(0.0, pose.landingHeightM, 1e-9)
        assertEquals(Holoport.arcHeightOf(5.0), pose.apexHeightM, 1e-9)
    }

    @Test
    fun `要求距离超过上限时红弧按上限画`() {
        val pose =
            HoloportIndicatorPose.of(
                aim = aim(landing = null, distanceM = 0.0, requestedM = 50.0),
                originStageM = origin,
                yawRadians = 0f,
                landingGroundYM = null,
            )
        assertEquals(Holoport.MAX_DISTANCE_M, pose.landingOffsetM.lengthM, 1e-6)
    }

    @Test
    fun `落点缺地面高度时按起点高度算`() {
        val landing = HorizontalPoint(0.0, -2.0)
        val pose =
            HoloportIndicatorPose.of(
                aim = aim(landing, distanceM = 2.0, requestedM = 2.0),
                originStageM = origin,
                yawRadians = 0f,
                landingGroundYM = null,
            )
        assertEquals(0.0, pose.landingHeightM, 1e-9)
        assertEquals(origin.y, pose.landingRingStageM()!!.y, 1e-6f)
    }

    @Test
    fun `偏航 90 度时落点偏移指向负 X`() {
        // 起点 (1, −2)，朝 −X 走 4 m → 落点 (−3, −2)
        val landing = HorizontalPoint(-3.0, -2.0)
        val pose =
            HoloportIndicatorPose.of(
                aim = aim(landing, distanceM = 4.0, requestedM = 4.0),
                originStageM = origin,
                yawRadians = (Math.PI / 2).toFloat(),
                landingGroundYM = 0.5,
            )
        assertEquals(-4.0, pose.landingOffsetM.xM, 1e-6)
        assertEquals(0.0, pose.landingOffsetM.zM, 1e-6)
        assertEquals(4.0, pose.landingOffsetM.lengthM, 1e-6)
    }
}
