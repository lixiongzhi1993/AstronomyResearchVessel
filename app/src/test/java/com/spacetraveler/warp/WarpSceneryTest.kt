package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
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
