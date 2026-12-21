package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.musicbox.hologram.HologramGeometry
import com.spacetraveler.surface.AppearanceCap
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

class BodyReliefTest {
    @Test fun diameterBudget() {
        assertEquals(0.20f, HologramGeometry.BODY_DIAMETER_M, 0f)
        assertEquals(1024, BodyRelief.widthFor(HologramGeometry.BODY_DIAMETER_M))
        assertEquals(1024, BodyRelief.widthFor(BodySizeTier.FOCUSED_DIAMETER_M))
        val levels = (0 until BodySizeTier.TIER_COUNT).map { BodyRelief.widthFor(BodySizeTier.diameterMOf(it)) }
        assertEquals(listOf(128, 256, 512), levels.distinct())
        assertEquals(levels.sorted(), levels)
        assertEquals(8192, BodyRelief.SIZE)
    }

    @Test fun displacementMatchesColorCoordinatesAndClosesSeams() {
        // 只升起东北象限。镜像、上下颠倒、色图与高度图错开都会失败。
        val heights = ByteArray(BodyRelief.SIZE) {
            if (it % 128 >= 64 && it / 128 < 32) 255.toByte() else 0
        }
        for (width in listOf(128, 256, 512, 1024)) {
            val mesh = BodyRelief.sphere(heights, width)
            val stride = mesh.uvs.indices.step(2).indexOfFirst { mesh.uvs[it] == 0f } + 1
            fun radius(i: Int): Float {
                val p = mesh.positions
                return sqrt(p[i*3]*p[i*3] + p[i*3+1]*p[i*3+1] + p[i*3+2]*p[i*3+2])
            }
            for (i in 0 until mesh.vertexCount) {
                val u = mesh.uvs[2*i]
                val v = mesh.uvs[2*i+1]
                if (u in 0.6f..0.9f && v in 0.6f..0.9f) {
                    assertTrue(mesh.positions[3*i] > 0 && mesh.positions[3*i+1] > 0)
                    assertEquals(1f, radius(i), 1e-5f)
                }
                if (u in 0.1f..0.4f && v in 0.1f..0.9f) {
                    assertEquals(1f - BodyRelief.DEPTH_RATIO, radius(i), 1e-5f)
                }
                if (i % stride == 0) assertEquals(radius(i), radius(i + stride - 1), 1e-6f)
                if (v == 1f) assertEquals(radius(0), radius(i), 1e-6f)
                if (v == 0f) assertEquals(radius(mesh.vertexCount - 1), radius(i), 1e-6f)
            }
        }
    }

    @Test fun capDoesNotStretchOverTheFarSide() {
        val globe = IntArray(128 * 64) { 0xff000000.toInt() }
        BodyRelief.overlayCap(globe, 128, AppearanceCap(0.0, 0.0), IntArray(64 * 64) { -1 })
        assertEquals(-1, globe[32 * 128 + 64])
        assertEquals(0xff000000.toInt(), globe[32 * 128])
        assertEquals(0xff000000.toInt(), globe[0])
    }

    @Test fun generatedHeightIsDeterministicAndDoesNotChangeAlbedo() {
        for (preset in listOf(PlanetPreset.EARTHLIKE, PlanetPreset.GAS_GIANT, PlanetPreset.ICE_GIANT)) {
            val appearance = PlanetAppearance.of(preset, 777L)
            fun bake(): ByteArray {
                val heights = IntArray(BodyRelief.SIZE)
                val withHeight = BodyBake.bakeAlbedo(appearance, 128, relief = heights)
                assertArrayEquals(BodyBake.bakeAlbedo(appearance, 128), withHeight)
                return BodyRelief.reduce(128) { heights[it] }
            }
            val heights = bake()
            assertTrue(heights.distinct().size > 20)
            assertArrayEquals(heights, bake())
        }
    }

    @Test fun coverUsesStoredSurface() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 12)
        val red = IntArray(128 * 64) { 0xffff0000.toInt() }
        val icon = BodyBake.bakeIcon(appearance, 33, albedo = red, width = 128)
        assertEquals(0, icon.first())
        val center = icon[16 * 33 + 16]
        assertTrue(center ushr 16 and 255 > 0)
        assertEquals(0, center and 65535)
    }
}
