package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.adapter.averageRgb
import com.spacetraveler.surface.adapter.discSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanetFlybyTest {
    @Test fun atlasTrianglesStayInsideOneFace() {
        val body = BodyScale(radiusM = 3389500.0, gravityG = 0.38, hasAtmosphere = false, seed = 918292L)
        for (level in listOf(SphereProxy.COARSE_SUBDIVISION, SphereProxy.FINE_SUBDIVISION)) {
            val mesh = SphereProxy.build(level, TerrainHeightField.forBody(body), body,
                DoubleVec3(0.0, 0.0, 1.0), shadeOnly = true)
            val faces = mutableSetOf<Int>()
            for (i in mesh.indices.indices step 3) {
                fun slot(k: Int) = (mesh.uvs[mesh.indices[i + k] * 2] * 6).toInt()
                faces.add(slot(0))
                assertEquals(slot(0), slot(1))
                assertEquals(slot(0), slot(2))
            }
            assertEquals((0..5).toSet(), faces)
        }
    }

    @Test fun hiddenDiscAndHaloCannotReachTheEyeFromParkingHeight() {
        for (radius in listOf(0.5f, 100f, 10000f)) {
            assertTrue(discSpan(false, radius) in 0.0001f..0.01f)
            assertEquals(2 * radius, discSpan(true, radius), 0f)
        }
    }

    @Test fun longitudeInterpolationKeepsColorChannelsIndependent() {
        assertEquals(0xff7f7f7f.toInt(), averageRgb(0xffff00ff.toInt(), 0xff00ff00.toInt()))
    }
}
