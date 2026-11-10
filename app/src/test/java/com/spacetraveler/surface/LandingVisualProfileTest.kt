package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 降落视觉档（阶段 L0）的行为锁：云顶语义 + 位移开关 + 半径一致性。 */
class LandingVisualProfileTest {

    private val earthRadiusM = BodyScale.EARTH_RADIUS_M

    @Test
    fun `岩质行星的最低带等于固体半径且有位移`() {
        val profile = LandingVisualProfiles.rocky(earthRadiusM)
        assertEquals(LandingSurfaceKind.ROCKY, profile.kind)
        assertEquals(earthRadiusM, profile.referenceRadiusM, 0.0)
        assertEquals(earthRadiusM, profile.surfaceRadiusM, 0.0)
        assertTrue(profile.displacementEnabled)
    }

    @Test
    fun `气巨最低带在参考壳之外且禁止位移`() {
        val jupiterRadiusM = earthRadiusM * 11.2
        val profile = LandingVisualProfiles.cloudDeck(jupiterRadiusM)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, profile.kind)
        assertEquals(jupiterRadiusM, profile.referenceRadiusM, 0.0)
        assertEquals(
            jupiterRadiusM * LandingVisualProfiles.CLOUD_DECK_RADIUS_SCALE,
            profile.surfaceRadiusM,
            1e-6,
        )
        assertTrue("云顶必须在参考面之外", profile.surfaceRadiusM > profile.referenceRadiusM)
        assertFalse("气巨不能有山", profile.displacementEnabled)
    }

    @Test
    fun `木星级云顶抬升量落在公开数量级内`() {
        val jupiterRadiusM = earthRadiusM * 11.2
        val liftKm =
            (LandingVisualProfiles.cloudDeck(jupiterRadiusM).surfaceRadiusM - jupiterRadiusM) / 1_000.0
        // 1.02 倍在木星半径上约 1,400 km：与"可见云顶相对 1 bar 面"的量级一致
        assertTrue("抬升量应约 1400 km，实际 $liftKm", liftKm in 1_000.0..2_000.0)
    }

    @Test
    fun `恒星与黑洞都禁止位移`() {
        val star = LandingVisualProfiles.photosphere(6.96e8)
        assertEquals(LandingSurfaceKind.PHOTOSPHERE, star.kind)
        assertEquals(6.96e8, star.surfaceRadiusM, 0.0)
        assertFalse(star.displacementEnabled)

        val hole = LandingVisualProfiles.accretionShadow(1.0e4)
        assertEquals(LandingSurfaceKind.ACCRETION_SHADOW, hole.kind)
        assertFalse(hole.displacementEnabled)
    }

    @Test
    fun `表面类别到视觉档的映射与枚举一致`() {
        val rocky = LandingVisualProfiles.forPlanet(PlanetSurfaceKind.ROCKY, earthRadiusM)
        val gas = LandingVisualProfiles.forPlanet(PlanetSurfaceKind.GAS_GIANT, earthRadiusM)
        assertEquals(LandingSurfaceKind.ROCKY, rocky.kind)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, gas.kind)
        assertEquals(earthRadiusM, rocky.surfaceRadiusM, 0.0)
        assertEquals(
            earthRadiusM * LandingVisualProfiles.CLOUD_DECK_RADIUS_SCALE,
            gas.surfaceRadiusM,
            1e-6,
        )
    }
}
