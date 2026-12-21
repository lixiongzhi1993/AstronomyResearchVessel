package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HudHandPlacementTest {
    private val placement = HudHandPlacement()
    private val eye = Vec3(0f, 1.6f, 0f)
    private val palm = Vec3(0.1f, 1.4f, -0.2f)
    private val quarter = (Math.PI * 0.5).toFloat()
    private fun hand(
        side: HandSide = HandSide.RIGHT,
        position: Vec3 = palm,
        yaw: Float = 0f,
        pitch: Float = 0f,
    ) = HandFrame(
        side = side,
        joints = mapOf(
            HandJointKind.PALM to HandJointPose(position, FlightQuat.IDENTITY),
            HandJointKind.WRIST to HandJointPose(position, FlightQuat.fromLocalEuler(yaw, pitch, 0.75f)),
        ),
        source = HandSource.HAND_TRACKING,
    )

    private fun step(
        hands: List<HandFrame> = listOf(hand()),
        side: HandSide = HandSide.RIGHT,
        right: Boolean = false,
        left: Boolean = false,
    ) = placement.update(hands, side, leftPinch = left, rightPinch = right, eyeM = eye)

    @Test fun openingPinchAndTrackingRecoveryNeedReleaseBeforeConfirmation() {
        assertFalse(step(right = true))
        assertFalse(step(right = true))
        assertFalse(step())
        assertTrue(step(right = true))
        assertFalse(step(right = true))
        placement.reset()
        assertNull(placement.pose)
        assertFalse(step(right = true))
        assertFalse(step())
        assertFalse(step(emptyList()))
        assertNull(placement.pose)
        assertFalse(step(right = true))
        assertFalse(step())
        assertTrue(step(right = true))
    }

    @Test fun onlySelectedHandDrivesBothPoseAndPinch() {
        val left = hand(HandSide.LEFT, Vec3(-0.2f, 1f, -0.4f))
        val hands = listOf(left, hand())
        assertFalse(step(hands))
        assertFalse(step(hands, left = true))
        assertEquals(palm + Vec3.FORWARD * 0.20f, placement.pose!!.centerM)
        assertFalse(step(hands, HandSide.LEFT, left = true))
        assertFalse(step(hands, HandSide.LEFT, right = true))
        assertEquals(Vec3(-0.2f, 1f, -0.6f), placement.pose!!.centerM)
        assertTrue(step(hands, HandSide.LEFT, left = true))
        assertFalse(step(listOf(left)))
        assertNull(placement.pose)
    }

    @Test fun closeToBodyYawFollowsWristAndHeightFollowsPalmEvenWhenPitched() {
        assertFalse(step())
        assertNotNull(placement.pose)
        assertTrue(step(listOf(hand(yaw = quarter, pitch = 0.7f)), right = true))
        val pose = requireNotNull(placement.pose)
        assertEquals(quarter, pose.yawRadians, 1e-5f)
        assertEquals(-0.1f, pose.centerM.x, 1e-5f)
        assertEquals(palm.y, pose.centerM.y, 1e-5f)
        assertEquals(palm.z, pose.centerM.z, 1e-5f)
        step(listOf(hand(pitch = quarter)))
        assertEquals(pose.yawRadians, placement.pose!!.yawRadians, 1e-5f)
    }

    @Test fun invalidSamplesNeverPlaceOrReusePreviousPose() {
        for (bad in listOf(Vec3(0f, 1f, -6f), Vec3(Float.NaN, 0f, 0f))) {
            step()
            assertFalse(step(listOf(hand(position = bad)), right = true))
            assertNull(placement.pose)
        }
    }
}
