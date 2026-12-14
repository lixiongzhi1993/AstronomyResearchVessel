package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AppearanceCapTest {
    @Test fun savedVolumeMustMatchTheTarget() {
        val saved = SavedAppearance(Long.MIN_VALUE, 4.0 * Math.PI * 1000 / 3)
        assertTrue(saved.matches(10.0))
        assertFalse(saved.matches(11.0))
        assertFalse(saved.matches(Double.NaN))
        assertTrue(runCatching { SavedAppearance(1, Double.POSITIVE_INFINITY) }.isFailure)
    }

    @Test fun coverageAndHysteresis() {
        val cap = AppearanceCap(0.0, 0.0)
        fun visible(deg: Double, active: Boolean = false) = cap.covers(
            DoubleVec3(sin(Math.toRadians(deg)), 0.0, cos(Math.toRadians(deg))), sqrt(.5), active)
        assertTrue(visible(0.0))
        assertTrue(visible(6.0))
        assertFalse(visible(6.7))
        assertTrue(visible(6.7,true))
        assertFalse(visible(7.1,true))
        assertFalse(cap.covers(cap.center, .4, true))
    }

    @Test fun alignedAxes() {
        for (cap in AppearanceCap.bySeed.values) {
            assertEquals(1.0, cap.east.cross(cap.north).dot(cap.center), 1e-10)
        }
    }

    @Test fun ringClosesWithIndependentSeamUVs() {
        val mesh = RingProxy.textured(DoubleVec3(0.0,0.0,1.0),DoubleVec3(1.0,0.0,0.0),1.3,2.2)
        assertArrayEquals(mesh.positions.take(6).toFloatArray(),mesh.positions.takeLast(6).toFloatArray(),1e-5f)
        val uv = checkNotNull(mesh.uv)
        assertEquals(0f,uv[1],0f)
        assertEquals(1f,uv.last(),0f)
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
    }
}
