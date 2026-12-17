package com.spacetraveler.star

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertTrue
import org.junit.Test

class StarBillboardRotationTest {
    @Test
    fun rollingInFrontOfStarKeepsTextureUprightInSky() {
        val roll = FlightQuat.fromAxisAngle(Vec3.FORWARD, 1.2f)
        val disc = starBillboardRotation(roll, -Vec3.FORWARD)
        assertNear(roll.rotate(Vec3.UP), disc.rotate(Vec3.UP))
    }

    @Test
    fun turningPreservesSkyOrientationAndFacesActualEyeEvenAtPoles() {
        val turn = FlightQuat.fromLocalEuler(1.3f, -0.7f, 0.4f)
        for (normal in listOf(Vec3(0.3f, -0.2f, 0.9f).normalized(), Vec3.UP, -Vec3.UP, Vec3.FORWARD)) {
            val initial = starBillboardRotation(FlightQuat.IDENTITY, normal)
            val eyeDirection = turn.rotate(normal)
            val disc = starBillboardRotation(turn, eyeDirection)
            assertNear(eyeDirection, disc.rotate(-Vec3.FORWARD))
            assertNear(turn.rotate(initial.rotate(Vec3.UP)), disc.rotate(Vec3.UP))
        }
    }

    private fun assertNear(expected: Vec3, actual: Vec3) {
        assertTrue("expected $expected, got $actual", expected.distanceTo(actual) < 1e-5f)
    }
}
