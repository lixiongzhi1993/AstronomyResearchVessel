package com.spacetraveler.hud

import com.spacetraveler.hud.adapter.grabUnlockPose
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrabUnlockHintTest {
    @Test
    fun handLabelStaysBesideTheFistAndFacesTheMovingPlayer() {
        val hand = Vec3(0.15f, 1.35f, -0.5f)
        for (eye in listOf(Vec3(0f, 1.6f, 0f), Vec3(0.4f, 1.45f, -0.9f), hand + Vec3.UP)) {
            val pose = grabUnlockPose(hand, eye)
            val offset = pose.centerM - hand
            assertTrue(offset.length() in 0.07f..0.10f)
            assertTrue(Vec3.dot(offset, pose.upAxis) > 0f)
            assertEquals(1f, Vec3.dot((eye - pose.centerM).normalized(), pose.toEye), 1e-5f)
            assertEquals(0f, Vec3.dot(pose.upAxis, pose.toEye), 1e-5f)
            assertEquals(1f, pose.rightAxis().length(), 1e-5f)
        }
    }
}
