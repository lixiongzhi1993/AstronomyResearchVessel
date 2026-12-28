package com.spacetraveler.warp

import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.FlightVelocity
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.porthole.GalaxyBandPose
import com.spacetraveler.universe.GalaxySkyPlacement
import org.junit.Assert.*
import org.junit.Test

class WarpSceneryTest {
    private val effect = checkNotNull(WarpScenery.of(Vec3.FORWARD, 1f))

    @Test fun skyPolesStayFixedAndSideRaysBendBackWithoutChangingDepth() {
        val source = floatArrayOf(0f,0f,-1f, 0f,0f,1f, 1f,0f,0f)
        val output = FloatArray(9)
        effect.panorama(source, output)
        assertEquals(-1f, output[2], 1e-6f)
        assertEquals(1f, output[5], 1e-6f)
        assertTrue(output[8] > 0f)
        assertEquals(1f, output[6]*output[6]+output[8]*output[8], 1e-6f)
        assertNull(WarpScenery.of(Vec3.ZERO, 1f))
        assertNull(WarpScenery.of(Vec3.FORWARD, Float.NaN))
        assertNull(WarpScenery.of(Vec3.FORWARD, 0f))
    }

    @Test fun flightAndDustHaveOneAxisInAllLocalFrames() {
        val pose = GalaxyBandPose()
        val disk = GalaxySkyPlacement("chart:group/1014/g0")
        val anchor = FlightQuat.fromLocalEuler(.18f, -.71f, .27f)
        val skyToRoom = FlightQuat.fromLocalEuler(-1.5f, .32f, -.75f)
        for (yaw in listOf(2.63f, .67f, 0f, -1.89f)) {
            pose.update(yaw, disk.pole, disk.orientation)
            for (v in listOf(FlightVelocity.ZERO, FlightVelocity(4.64e17), FlightVelocity(1e20),
                FlightVelocity(1.0, 2.0, -1.0), FlightVelocity(-42.0))) {
                val state = FlightState(modelAttitude = anchor, skyRotation = skyToRoom, velocity = v)
                val flow = anchor.rotate(state.velocityInBodyKmPerSecond()).normalized()
                val expected = if (v == FlightVelocity.ZERO) state.headingInRoom() else flow
                val sweep = WarpScenery.of(WarpScenery.axisOf(state), .625f)!!
                for (layer in listOf(FlightQuat.IDENTITY, pose.starsToSky, pose.bandToSky)) {
                    val local = sweep.inLayer(layer)
                    val room = skyToRoom * layer
                    assertTrue((room.rotate(local.axis) - expected).length() < 2e-6f)
                    val p = local.axis
                    val projected = FloatArray(3)
                    local.panorama(floatArrayOf(p.x,p.y,p.z), projected)
                    val pole = Vec3(projected[0],projected[1],projected[2])
                    assertTrue((room.rotate(pole) - expected).length() < 2e-6f)
                    // A rendered trail must stay in the great-circle plane of the star and the motion axis.
                    val quad = floatArrayOf(1f,-.001f,-.001f, 1f,-.001f,.001f, 1f,.001f,.001f, 1f,.001f,-.001f)
                    val result = IntArray(16)
                    local.trails(quad, IntArray(16), result, false)
                    val normal = Vec3.cross(room.rotate(Vec3(1f,0f,0f)), expected).normalized()
                    for (i in 0..3) {
                        val f = i * 4
                        val vertex = Vec3(Float.fromBits(result[f]), Float.fromBits(result[f+1]), Float.fromBits(result[f+2]))
                        val offset = Vec3(0f, quad[3*i+1], quad[3*i+2])
                        assertEquals(0f, Vec3.dot(normal, room.rotate(vertex - offset)), 2e-6f)
                    }
                }
            }
        }
    }

    @Test fun blackHoleLensUsesLocalLayerAxesAfterLeavingWarp() {
        val center = DoubleVec3(.72, -.36, -.55)
        val lens = GravitationalLens.of(center, .2)!!
        val rotation = FlightQuat.fromLocalEuler(.36f, 1.19f, -.95f)
        assertSame(lens, lens.inLayer(FlightQuat.IDENTITY))
        assertFalse(lens.matches(lens.inLayer(rotation)))
        assertTrue(lens.matches(lens.inLayer(rotation).inLayer(rotation.conjugate())))
    }

    @Test fun smallStarsRemainReadableAtShallowIncidenceWithoutAFrontPoleDiscontinuity() {
        val quad = floatArrayOf(1f,-.001f,-.001f, 1f,-.001f,.001f, 1f,.001f,.001f, 1f,.001f,-.001f)
        var span = 0f
        for (angle in listOf(0, 1, 6, 12, 30, 60, 90)) {
            val theta = Math.toRadians(angle.toDouble())
            val axis = Vec3(kotlin.math.cos(theta).toFloat(), 0f, -kotlin.math.sin(theta).toFloat())
            val original = IntArray(16)
            for (i in 0..3) for (c in 0..2) original[4*i+c] = quad[3*i+c].toRawBits()
            val out = IntArray(16)
            WarpScenery.of(axis, .625f)!!.trails(quad, original, out, false)
            val next = Float.fromBits(out[6])-Float.fromBits(out[2])
            assertTrue(next > span)
            if (angle == 0) assertArrayEquals(original, out)
            if (angle == 12) assertTrue(next > .006f)
            if (angle == 90) assertEquals(.017f, next, 1e-6f)
            assertEquals(.002f, Float.fromBits(out[9])-Float.fromBits(out[1]), 1e-6f)
            span = next
        }
    }

    @Test fun realQuadStretchesAlongFlightAndFadesWithNoCumulativeSmear() {
        val quad = floatArrayOf(1f,-.001f,-.001f, 1f,-.001f,.001f, 1f,.001f,.001f, 1f,.001f,-.001f)
        val original = IntArray(16) { -1 }
        val output = IntArray(16)
        effect.trails(quad, original, output, false)
        assertTrue(Float.fromBits(output[6])-Float.fromBits(output[2]) > .02f)
        assertEquals(.002f, Float.fromBits(output[9])-Float.fromBits(output[1]), 1e-6f)
        assertEquals(-1, output[3])
        assertEquals(0, output[7])
        val copy = output.copyOf()
        repeat(100) { effect.trails(quad, original, output, false) }
        assertArrayEquals(copy, output)
        effect.trails(quad, original, output, true)
        assertEquals(-1, output[7])
        assertArrayEquals(IntArray(16) { -1 }, original)
    }
}
