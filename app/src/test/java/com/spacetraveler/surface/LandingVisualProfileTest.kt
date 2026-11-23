package com.spacetraveler.surface

import com.spacetraveler.atmosphere.DeepAtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.LandingSurfaceKind
import com.spacetraveler.planet.LandingVisualProfiles
import com.spacetraveler.planet.PlanetSurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 降落视觉档（阶段 L0）的行为锁：接触面语义 + 位移开关 + 半径一致性。
 *
 * 2026-11-23 起，气巨 / 冰巨的接触面从"参考壳 × 1.02"改成**流体层顶（10 bar）**：
 * 该半径就是名义半径，1 bar 在它上方 85 km（木星）/ 70 km（冰巨），
 * 由 `atmosphere/DeepAtmosphereProfile` 给出深度轴。
 */
class LandingVisualProfileTest {

    private val earthRadiusM = BodyScale.EARTH_RADIUS_M

    /** 木星级半径（米）：11.2 R⊕。 */
    private val jupiterRadiusM = earthRadiusM * 11.2

    @Test
    fun `岩质行星的最低带等于固体半径且有位移`() {
        val profile = LandingVisualProfiles.rocky(earthRadiusM)
        assertEquals(LandingSurfaceKind.ROCKY, profile.kind)
        assertEquals(earthRadiusM, profile.referenceRadiusM, 0.0)
        assertEquals(earthRadiusM, profile.surfaceRadiusM, 0.0)
        assertTrue(profile.displacementEnabled)
    }

    @Test
    fun `气巨接触面就是流体层顶且禁止位移`() {
        val profile = LandingVisualProfiles.fluidTop(jupiterRadiusM)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, profile.kind)
        assertEquals(jupiterRadiusM, profile.referenceRadiusM, 0.0)
        assertEquals(
            "流体层顶与参考壳重合：1 bar 在它上方，不是它之外",
            jupiterRadiusM,
            profile.surfaceRadiusM,
            1e-6,
        )
        assertFalse("气巨不能有山", profile.displacementEnabled)
    }

    @Test
    fun `木星流体层顶到 1 bar 的高程落在 Galileo 量级`() {
        // Galileo：0.4 → 24 bar 共约 160 km ⇒ 10 bar → 1 bar 约 80–90 km
        val profile = DeepAtmosphereProfile.forPlanet(PlanetSurfaceKind.GAS_GIANT)
        assertTrue(
            "1 bar 高程应约 85 km，实际 ${profile.oneBarAltitudeM / 1_000.0} km",
            profile.oneBarAltitudeM / 1_000.0 in 70.0..95.0,
        )
        assertEquals("流体层顶处是 10 bar", 10.0, profile.pressureBarAt(0.0), 1e-9)
        assertEquals(
            "1 bar 高程处必须是 1 bar",
            1.0,
            profile.pressureBarAt(profile.oneBarAltitudeM),
            1e-9,
        )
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
        val ice = LandingVisualProfiles.forPlanet(PlanetSurfaceKind.ICE_GIANT, earthRadiusM)
        assertEquals(LandingSurfaceKind.ROCKY, rocky.kind)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, gas.kind)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, ice.kind)
        assertEquals(earthRadiusM, rocky.surfaceRadiusM, 0.0)
        assertEquals(
            "气巨的接触面就是名义半径（流体层顶），不再乘 1.02",
            earthRadiusM,
            gas.surfaceRadiusM,
            1e-6,
        )
        assertEquals(earthRadiusM, ice.surfaceRadiusM, 1e-6)
    }
}
