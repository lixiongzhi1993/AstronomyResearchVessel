package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.LandingSurfaceKind
import com.spacetraveler.planet.LandingVisualProfiles
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 冰巨（天王星 / 海王星）的着色锁（阶段 2.3）。
 *
 * 冰巨与气巨的**几何**完全相同（云顶当表面 + 纬向条带 + 无固体地表），
 * 唯一的区别是配色：冰巨青蓝、气巨暖棕。这里锁三件事：
 *
 * 1. 冰巨映射到 `ICE_GIANT` 预设，且仍是 `SurfaceKind.GAS`（条带几何），
 *    不能落到 `SurfaceKind.ICE`（那是冰壳 / 裂隙的**固体**天体画法）；
 * 2. 冰巨色板青蓝主导（`蓝 ≥ 绿 ≥ 红`），与气巨的 `红 ≥ 绿 ≥ 蓝` 方向相反；
 * 3. 冰巨的降落视觉档仍是云顶（禁位移），不是岩质地表。
 */
class IceGiantSurfacePainterTest {

    /** 海王星级：3.88 R⊕，表面重力 1.14 g。 */
    private val neptune = BodyScale.fromRadiusEarth(3.88, 1.14, hasAtmosphere = true, seed = 20_260_204L)

    @Test
    fun `冰巨映射到冰巨预设且仍是条带几何`() {
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ICE_GIANT, neptune)
        assertEquals("冰巨必须用冰巨预设", PlanetPreset.ICE_GIANT, appearance.preset)
        assertEquals(
            "冰巨是气态条带几何，不能落到固体冰壳",
            SurfaceKind.GAS,
            appearance.kind,
        )
    }

    @Test
    fun `冰巨色板青蓝主导`() {
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ICE_GIANT, neptune)
        appearance.palette.forEach { color ->
            assertTrue(
                "冰巨色板每一段都应蓝主导，得到 (${color.r}, ${color.g}, ${color.b})",
                color.b >= color.g - 1e-9 && color.g >= color.r - 1e-9,
            )
        }
    }

    @Test
    fun `球面代理冰巨比气巨更蓝`() {
        val direction = DoubleVec3(0.0, 0.2, 0.98).normalized()
        val sun = DoubleVec3(0.0, 0.0, 1.0)
        val ice = SphereProxy.bandedShellColorAt(neptune, sun, direction, PlanetSurfaceKind.ICE_GIANT)
        val gas = SphereProxy.bandedShellColorAt(neptune, sun, direction, PlanetSurfaceKind.GAS_GIANT)
        assertTrue("冰巨在该方向应蓝主导，得到 (${ice.red}, ${ice.green}, ${ice.blue})", ice.blue > ice.red)
        assertTrue("气巨在该方向应暖主导，得到 (${gas.red}, ${gas.green}, ${gas.blue})", gas.red > gas.blue)
    }

    @Test
    fun `冰巨视觉档仍是云顶且禁止位移`() {
        val profile = LandingVisualProfiles.forPlanet(PlanetSurfaceKind.ICE_GIANT, neptune.radiusM)
        assertEquals(LandingSurfaceKind.CLOUD_DECK, profile.kind)
        assertEquals(
            "冰巨接触面 = 流体层顶（10 bar），与名义半径重合",
            neptune.radiusM,
            profile.surfaceRadiusM,
            1e-6,
        )
        assertFalse("冰巨不能有山（禁位移）", profile.displacementEnabled)
    }
}
