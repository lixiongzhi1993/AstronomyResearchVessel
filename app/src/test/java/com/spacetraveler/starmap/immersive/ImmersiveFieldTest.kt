package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveFieldTest {
    private fun volume(tier: ImmersiveTier) = ImmersiveSceneFog.of(
        tier, ImmersiveFog.palette(tier, null), Vec3.ZERO, 0.75, 1f, 71L,
    )

    @Test
    fun stableSamplesReuseGeometryAcrossMotionAndFade() {
        val fog = volume(ImmersiveTier.OBSERVABLE_UNIVERSE)
        val field = ImmersiveField()
        field.prepare(fog)
        val clouds = field.clouds
        val stars = field.stars
        assertEquals(384, stars.size)
        assertEquals(56, clouds.size)
        assertTrue(stars.any { it.center.z > 0.3f } && stars.any { it.center.z < -0.3f })
        assertTrue(stars.any { it.opacity > 0.75f } && stars.any { it.opacity < 0.4f })
        field.prepare(fog.copy(centerM = Vec3.UP, opacity = 0.02f, radiusM = 0.4))
        assertSame(stars, field.stars)
        assertSame(clouds, field.clouds)
        field.prepare(fog.copy(seed = 72L))
        assertNotEquals(stars, field.stars)
        field.prepare(fog)
        assertEquals(stars, field.stars)
    }

    @Test
    fun allShapesStayWithinBudgetAndSelectedFogFitsEvenAtCorners() {
        val field = ImmersiveField()
        for (tier in ImmersiveTier.entries) {
            val fog = volume(tier)
            field.prepare(fog)
            assertTrue(field.clouds.size in 1..56 && field.stars.size <= 384)
            field.prepare(fog.copy(fitInside = true))
            assertTrue(field.stars.isEmpty())
            for (p in field.clouds) {
                assertTrue(p.center.length() + 1.415f * p.radius <= 1f)
                assertTrue(p.opacity in 0f..1f)
            }
        }
    }

    @Test
    fun clipAfterZoomAndPanAndSuppressNearEyeOverdraw() {
        val eye = Vec3(0f, 0f, 1.5f)
        val view = ImmersiveFieldView(eye, Vec3(0.1f, 0f, 0f), 2f, 0.75f)
        assertEquals(0f, view.radius(Vec3(0.33f, 0f, 0f), 0.1f), 0f)
        assertEquals(0.025f, view.radius(Vec3(0.30f, 0f, 0f), 0.1f), 1e-6f)
        assertEquals(0.1f, view.radius(Vec3.ZERO, 0.1f), 0f)
        val inside = ImmersiveFieldView(Vec3.ZERO, Vec3.ZERO, 1f, 0.75f)
        assertEquals(0f, inside.radius(Vec3.ZERO, 0.4f), 0f)
        assertTrue(inside.radius(Vec3(0.1f, 0f, 0f), 0.4f) < 0.05f)
    }

    @Test
    fun tinyHeadMovementsDoNotReuploadTheField() {
        fun view(y: Float = 0f, zoom: Float = 1f, half: Float = 0.75f) =
            ImmersiveFieldView(Vec3(0f, y, 1.4f), Vec3.ZERO, zoom, half)
        val first = view()
        assertTrue(first.needsProjection(null))
        assertFalse(view(0.002f).needsProjection(first))
        assertTrue(view(0.1f).needsProjection(first))
        assertTrue(view(zoom = 1.1f).needsProjection(first))
        assertTrue(view(half = 0.85f).needsProjection(first))
    }

    @Test
    fun starCoreAndHaloAreSymmetricAndFadeToZero() {
        val pixels = ImmersiveGlow.argb()
        val side = ImmersiveGlow.SIDE_PX
        fun alpha(x: Int) = pixels[side / 2 * side + x] ushr 24
        assertEquals(255, alpha(side / 2))
        assertTrue(alpha(15) in 5..80)
        assertEquals(0, alpha(0))
        for (x in 1 until side / 2) {
            assertTrue(alpha(x - 1) <= alpha(x))
            assertEquals(alpha(x), alpha(side - 1 - x))
        }
    }

    @Test
    fun expandingFittedVolumeUsesTransformsWhileFarFromTheEye() {
        fun at(r: Float) = ImmersiveFieldView(Vec3(0f, 0f, 1.2f), Vec3.ZERO, r, 0.75f, fitted = true)
        assertFalse(at(0.30f).needsProjection(at(0.20f)))
        assertTrue(at(0.60f).needsProjection(at(0.20f)))
        assertTrue(at(0.80f).needsProjection(at(0.20f)))
    }

    @Test
    fun layerCacheSurvivesPanningAndDirectSelectionExcludesItsDot() {
        val session = ImmersiveChartSession()
        val params = session.params
        session.select(session.microwaveBackground)
        session.expand()
        session.worldReady()
        repeat(10) { session.advance(0.3) }
        val star = ImmersiveStructure("a", ImmersiveTier.GALAXY_CLUSTER, "a", Vec3(0.1f, 0f, 0f), 0.01)
        val items = listOf(star, star.copy(id = "b", centerM = Vec3(0.4f, 0f, 0f)))
        val cache = ImmersiveSceneBuilder.ContentCache()
        fun scene() = ImmersiveSceneBuilder.build(session.state, items, Vec3.UP, cache = cache)
        val first = scene()
        session.scaleBy(2.0)
        session.dragChartBy(Vec3(0.1f, 0f, 0f))
        assertSame(first.dots, scene().dots)
        session.select(star)
        assertEquals(1, scene().dots.size)
        assertEquals(1.5, params.cubeEdgeM, 0.0)
    }

    @Test
    fun spiralSpriteContainsBothDiffuseDiskAndBrightCore() {
        val pixels = ImmersiveGlow.galaxyArgb(128)
        assertEquals(255, pixels[64 * 128 + 64] ushr 24)
        assertEquals(0, pixels.first() ushr 24)
        assertTrue((pixels[64 * 128 + 94] ushr 24) in 8..140)
        assertTrue(pixels.contentEquals(ImmersiveGlow.galaxyArgb(128)))
    }
}
