package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class ControllerLabelPoseTest {
    private val eye = Vec3(0f, 1.65f, 0f)
    private val grip = Vec3(-.2f, 1.4f, -.55f)

    @Test fun translationFollowsTheHandInRoomSpaceAndTextFacesThePlayer() {
        val offset = Vec3(3f, -1f, -2f)
        for (left in listOf(true, false)) {
            val first = controllerLabelPose(eye, grip, Vec3.FORWARD, Vec3.UP, left)!!
            val next = controllerLabelPose(eye + offset, grip + offset, Vec3.FORWARD, Vec3.UP, left)!!
            assertTrue((first.centerM + offset).distanceTo(next.centerM) < .0001f)
            assertTrue(first.toEye.distanceTo(next.toEye) < .0001f)
            assertTrue(first.centerM.distanceTo(grip) < .09f)
            assertEquals(1f, first.rightAxis().length(), 1e-5f)
            assertTrue(first.upAxis.y > .5f)
            assertTrue(first.toEye.z > .5f)
        }
    }

    @Test fun menuStaysJustOutsideTheLeftThumbWithoutChangingFlightLegends() {
        for (x in listOf(-.332f, -.19f, -.055f)) {
            val hand = Vec3(x, 1.49f, -.56f)
            val menu = controllerMenuPose(eye, hand, Vec3.FORWARD, Vec3.UP)!!
            val thumb = hand + Vec3.UP * .032f + Vec3.FORWARD * .015f
            val delta = menu.centerM - thumb
            // At most 2 cm from the thumb sideways, without covering the button.
            val innerEdge = Vec3.dot(delta, menu.rightAxis()) + .160f / 2f
            assertTrue(innerEdge in -.020f..-.010f)
            assertTrue(Vec3.dot(delta, menu.upAxis) in -.060f..-.030f)
            assertTrue(Vec3.dot(delta, menu.toEye) > 0f)
            assertTrue(menu.centerM.distanceTo(hand) < .125f)
            val normal = controllerLabelPose(eye, hand, Vec3.FORWARD, Vec3.UP, true)!!
            assertTrue(Vec3.dot(normal.centerM - thumb, normal.rightAxis()) > 0f)
        }
    }

    @Test fun menuFollowsTrackedGripAndStillFacesTheEyeWhenHandTurns() {
        val shift = Vec3(3.7f, 1.2f, -5f)
        for (aim in listOf(Vec3.FORWARD, Vec3(-.6f, 0f, -.8f), Vec3(.8f, 0f, -.6f))) {
            val first = controllerMenuPose(eye, grip, aim, Vec3.UP)!!
            val next = controllerMenuPose(eye + shift, grip + shift, aim, Vec3.UP)!!
            assertTrue((first.centerM + shift).distanceTo(next.centerM) < .0001f)
            assertTrue(first.toEye.distanceTo(next.toEye) < .0001f)
            assertEquals(1f, first.toEye.length(), 1e-5f)
            assertEquals(1f, first.rightAxis().length(), 1e-5f)
            assertTrue(Vec3.dot(first.toEye, eye - first.centerM) > 0f)
        }
    }

    @Test fun menuDropsInvalidOrOutOfRangeGrips() {
        for (point in listOf(eye, Vec3(0f, .5f, -3f), Vec3(Float.NaN, 0f, 0f))) {
            assertNull(controllerMenuPose(eye, point, Vec3.FORWARD, Vec3.UP))
        }
    }

    @Test fun cockpitWarningsFollowTheLeverOnTheRightAndTheStickAbove() {
        val delta = Vec3(4f, .32f, -2f)
        for (throttle in listOf(true, false)) {
            val pose = cockpitHintPose(eye, grip, throttle)!!
            val next = cockpitHintPose(eye + delta, grip + delta, throttle)!!
            val offset = pose.centerM - grip
            assertTrue((pose.centerM + delta).distanceTo(next.centerM) < .0001f)
            if (throttle) assertTrue(Vec3.dot(offset, pose.rightAxis()) > .08f)
            else assertTrue(Vec3.dot(offset, pose.upAxis) > .06f)
            assertTrue(Vec3.dot(eye - grip, pose.toEye) > 0f)
            assertNull(cockpitHintPose(eye, eye, throttle))
        }
    }

    @Test fun padWarningClearsTheTopOfTheDirectionPanel() {
        for (left in listOf(true, false)) {
            val pose = controllerLabelPose(eye, grip, Vec3.FORWARD, Vec3.UP, left)!!
            val prompt = pose.controllerHintPose()
            assertTrue(Vec3.dot(prompt.centerM - pose.centerM, pose.upAxis) > (.105f + .025f) / 2f)
            assertEquals(pose.toEye, prompt.toEye)
        }
    }

    @Test fun invalidExtremelyNearAndDistantHandsDontLeaveFloatingText() {
        for (point in listOf(eye, Vec3(0f, .5f, -3f), Vec3(Float.NaN, 0f, 0f))) {
            assertNull(controllerLabelPose(eye, point, Vec3.FORWARD, Vec3.UP, true))
        }
    }
}
