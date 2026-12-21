package com.spacetraveler.planet

import com.spacetraveler.celestial.appearance.CloudField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逐天体大气剖面（缺口 #20 / `P2-B6`）的纯函数锁。
 *
 * ## 这里钉的是什么
 *
 * 1. **标高是算出来的，不是四档常量**：地球 / 火星 / 金星三条都与公开值差 5% 内；
 *    同一气候档、重力翻倍 ⇒ 标高减半（`H ∝ 1/g`）。
 * 2. **无大气档不会长出天空**：标高 0、光学厚度 0、云量 0。
 * 3. **云壳高度与渲染侧的常量对得上**：地球档必须与 `CloudField.SHELL_ALTITUDES_M`
 *    首尾逐值相同 —— 否则"参数表说 13 km、画在 2 km"这类漂移没人发现。
 * 4. **参数表可追溯**：每一项都带非空出处。
 */
class AtmosphereProfileTest {

    /** 地球：`g = 1`。 */
    private val earth =
        BodyScale(
            radiusM = BodyScale.EARTH_RADIUS_M,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = 1L,
            climate = SurfaceClimate.TEMPERATE,
        )

    /** 火星：`g = 0.379`，干旱档。 */
    private val mars =
        BodyScale(
            radiusM = 3_389_500.0,
            gravityG = 0.379,
            hasAtmosphere = true,
            seed = 2L,
            climate = SurfaceClimate.ARID,
        )

    /** 金星：`g = 0.907`，浓云档。 */
    private val venus =
        BodyScale(
            radiusM = 6_051_800.0,
            gravityG = 0.907,
            hasAtmosphere = true,
            seed = 3L,
            climate = SurfaceClimate.CLOUDED,
        )

    @Test
    fun `标高对上公开值且在 5 个百分点以内`() {
        val earthH = AtmosphereProfile.of(earth).scaleHeightM
        val marsH = AtmosphereProfile.of(mars).scaleHeightM
        val venusH = AtmosphereProfile.of(venus).scaleHeightM
        println("[ATMOS] 地球 H=${"%.0f".format(earthH)} 火星 H=${"%.0f".format(marsH)} 金星 H=${"%.0f".format(venusH)}")
        assertWithin(earthH, 8_500.0, "地球标高（公开值 8.5 km）")
        assertWithin(marsH, 11_100.0, "火星标高（公开值 11.1 km）")
        assertWithin(venusH, 15_900.0, "金星标高（公开值 15.9 km）")
    }

    @Test
    fun `同一气候档重力翻倍标高减半`() {
        val normal = AtmosphereProfile.of(earth)
        val heavier =
            AtmosphereProfile.of(
                earth.copy(gravityG = 2.0),
            )
        assertEquals(
            "H ∝ 1/g：重力翻倍 ⇒ 标高减半",
            normal.scaleHeightM / 2.0,
            heavier.scaleHeightM,
            1.0,
        )
        // 气柱也跟着减半：更重的行星头顶上的空气更少，天空更暗
        assertEquals(
            "τ 按 g原型/g 缩放",
            normal.tauMie / 2.0,
            heavier.tauMie,
            1e-9,
        )
    }

    @Test
    fun `干旱档尘埃厚度远大于温带档`() {
        val arid = AtmosphereProfile.of(mars)
        val temperate = AtmosphereProfile.of(earth)
        assertTrue("火星尘埃光学厚度应显著大于地球：${arid.tauMie} vs ${temperate.tauMie}", arid.tauMie > temperate.tauMie * 5.0)
        assertTrue(
            "火星 Rayleigh 应显著小于地球（气太薄）：${arid.tauRayleighRgb.toList()}",
            arid.tauRayleighRgb[2] < temperate.tauRayleighRgb[2],
        )
        assertEquals("火星成分是二氧化碳", AtmosphereComposition.CARBON_DIOXIDE, arid.composition)
    }

    @Test
    fun `云壳高度按标高缩放且地球档与渲染常量同值`() {
        val temperate = AtmosphereProfile.of(earth)
        assertEquals(
            "地球云壳下沿必须等于 CloudField 的第一层",
            CloudField.SHELL_ALTITUDES_M.first(),
            temperate.cloudShellBaseM,
            1e-9,
        )
        assertEquals(
            "地球云壳上沿必须等于 CloudField 的最后一层",
            CloudField.SHELL_ALTITUDES_M.last(),
            temperate.cloudShellTopM,
            1e-9,
        )
        // 云在固定气压面上：标高更高的天体云更高
        val arid = AtmosphereProfile.of(mars)
        assertTrue("火星云带比地球高：${arid.cloudShellTopM} vs ${temperate.cloudShellTopM}", arid.cloudShellTopM > temperate.cloudShellTopM)
        val heavy = AtmosphereProfile.of(earth.copy(gravityG = 4.0))
        assertTrue(
            "重力大的天体云壳更低：${heavy.cloudShellTopM} vs ${temperate.cloudShellTopM}",
            heavy.cloudShellTopM < temperate.cloudShellTopM,
        )
    }

    @Test
    fun `无大气档没有可散射的大气`() {
        val airless =
            AtmosphereProfile.of(
                earth.copy(hasAtmosphere = false, climate = SurfaceClimate.AIRLESS),
            )
        assertEquals(0.0, airless.scaleHeightM, 0.0)
        assertEquals(0.0, airless.tauMie, 0.0)
        assertTrue("无大气不应标记为可散射", !airless.hasScattering)
        assertEquals(AtmosphereComposition.NONE, airless.composition)
        assertEquals("无大气档密度恒 0", 0.0, airless.densityAtAltitude(0.0), 0.0)
        assertEquals(0.0, airless.cloudCoverage01, 0.0)
    }

    @Test
    fun `密度按标高指数衰减`() {
        val profile = AtmosphereProfile.of(earth)
        assertEquals("海平面密度为 1", 1.0, profile.densityAtAltitude(0.0), 1e-12)
        assertEquals("一个标高后为 1/e", 1.0 / Math.E, profile.densityAtAltitude(profile.scaleHeightM), 1e-12)
        assertEquals("负高度按海平面", 1.0, profile.densityAtAltitude(-500.0), 1e-12)
        assertTrue(
            "60 km 处应接近真空：${profile.densityAtAltitude(60_000.0)}",
            profile.densityAtAltitude(60_000.0) < 0.001,
        )
    }

    @Test
    fun `臭氧光学厚度按通道递减且随气柱缩放`() {
        val earthOzone = AtmosphereProfile.EARTH.tauOzoneRgb
        println("[ATMOS] 地球臭氧 τ=(${"%.4f".format(earthOzone[0])}, ${"%.4f".format(earthOzone[1])}, ${"%.4f".format(earthOzone[2])})")
        assertTrue("Chappuis 带峰在 600 nm ⇒ R > G > B", earthOzone[0] > earthOzone[1] && earthOzone[1] > earthOzone[2])
        assertEquals("AIRS 无臭氧", 0.0, AtmosphereProfile.AIRLESS.tauOzoneRgb.max(), 0.0)
        // 臭氧柱与 Rayleigh / Mie 同一条 1/g：重力翻倍 ⇒ 减半
        val heavier = AtmosphereProfile.of(earth.copy(gravityG = 2.0))
        assertEquals(
            "臭氧 τ 按 g原型/g 缩放",
            earthOzone[0] / 2.0,
            heavier.tauOzoneRgb[0],
            1e-12,
        )
    }

    @Test
    fun `参数表每一条都带出处`() {
        for (profile in listOf(AtmosphereProfile.EARTH, AtmosphereProfile.MARS, AtmosphereProfile.VENUS, AtmosphereProfile.AIRLESS)) {
            assertTrue("出处不能为空：$profile", profile.source.isNotBlank())
            assertTrue("标高的来源必须提到公式或数据：${profile.source}", profile.source.length > 8)
        }
    }

    /** 断言 [actual] 落在 [expected] 的 5% 以内。 */
    private fun assertWithin(actual: Double, expected: Double, what: String) {
        val tolerance = expected * 0.05
        assertTrue(
            "$what：实测 ${"%.0f".format(actual)}，期望 ${"%.0f".format(expected)} ± ${"%.0f".format(tolerance)}",
            kotlin.math.abs(actual - expected) <= tolerance,
        )
    }
}
