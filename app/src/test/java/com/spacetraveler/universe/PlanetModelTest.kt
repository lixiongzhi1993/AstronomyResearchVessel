package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.SplitMix64
import com.spacetraveler.universe.StellarModel
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星物理量的单测（`celestial-generation-params.md` §2 与 §5 的 T9–T13）。
 *
 * 重点在**边界**：Chen & Kipping 的四段幂律有一段是退化的（11.1–14.3 R⊕
 * 一个半径对应多个质量），这一段必须返回 `null` 而不是硬算一个数出来。
 */
class PlanetModelTest {

    // ── T9：1 R⊕ 反查出约 0.97 M⊕ ──

    @Test
    fun `一个地球半径反查出约 0_97 个地球质量`() {
        val mass = PlanetModel.massEarthFromRadiusOrNull(1.0)
        assertTrue("1 R⊕ 反查失败了", mass != null)
        assertEquals(0.97, mass!!, 0.02)
    }

    @Test
    fun `半径反查的质量随半径递增`() {
        var previous = 0.0
        listOf(0.4, 0.6, 0.8, 1.0, 1.22, 1.3, 2.0, 5.0, 10.0).forEach { radius ->
            val mass = PlanetModel.massEarthFromRadiusOrNull(radius)
            assertTrue("${radius} R⊕ 反查失败", mass != null)
            assertTrue("${radius} R⊕ 的质量 ${mass} 没有比上一个大", mass!! > previous)
            previous = mass
        }
    }

    // ── 退化区必须拒绝反查 ──

    @Test
    fun `退化区的半径不反查质量`() {
        // 第三段斜率是负的：气巨的半径几乎不随质量变化，一对多无法反查
        assertNull(PlanetModel.massEarthFromRadiusOrNull(PlanetModel.DEGENERATE_RADIUS_MIN_EARTH))
        assertNull(PlanetModel.massEarthFromRadiusOrNull(12.0))
        assertNull(PlanetModel.massEarthFromRadiusOrNull(14.29))
    }

    @Test
    fun `半径为零或负数时不反查`() {
        assertNull(PlanetModel.massEarthFromRadiusOrNull(0.0))
        assertNull(PlanetModel.massEarthFromRadiusOrNull(-1.0))
    }

    // ── T10：气巨一律走独立抽样，质量恒为正 ──

    @Test
    fun `气巨质量抽样恒为正且在褐矮星边界内`() {
        val random = SplitMix64(fnv1a64("giant-mass"))
        repeat(500) {
            val mass = PlanetModel.sampleGiantMassEarth(random)
            assertTrue("气巨质量 $mass 应为正", mass > 0.0)
            assertTrue(
                "气巨质量 $mass 超出 0.3–13 M_J",
                mass >= PlanetModel.MIN_GIANT_MASS_JUPITER * PlanetModel.JUPITER_MASS_EARTH - 1e-6 &&
                    mass <= PlanetModel.BROWN_DWARF_LIMIT_JUPITER * PlanetModel.JUPITER_MASS_EARTH + 1e-6,
            )
        }
    }

    // ── T11：表面重力 ──

    @Test
    fun `地球半径的质量给出一倍左右的重力`() {
        val mass = PlanetModel.massEarthFromRadiusOrNull(1.0)!!
        val gravity = PlanetModel.surfaceGravityG(mass, 1.0)
        // 0.97 而不是 1.00：Chen & Kipping 在 1 R⊕ 处给的就是 0.97 M⊕，
        // 这是模型的固有偏差，不是算错。放宽到 ±5% 而不是 ±2%。
        assertEquals(1.0, gravity, 0.05)
    }

    @Test
    fun `重力等于质量除以半径平方`() {
        assertEquals(4.0, PlanetModel.surfaceGravityG(16.0, 2.0), 1e-9)
        assertEquals(0.0, PlanetModel.surfaceGravityG(0.0, 1.0), 0.0)
        assertEquals(0.0, PlanetModel.surfaceGravityG(1.0, 0.0), 0.0)
    }

    // ── T12：教科书值，地球平衡温度约 255 K ──

    @Test
    fun `地球的平衡温度约 255 K`() {
        val kelvin =
            PlanetModel.equilibriumTemperatureK(
                starTemperatureK = 5772.0,
                starRadiusSolar = 1.0,
                semiMajorAxisAu = 1.0,
                albedo = PlanetModel.ALBEDO_ROCKY,
            )
        // 手算 5772 × √(0.00465047/2) × 0.7^0.25 ≈ 254.3 K；教科书给 255 K（含温室前的均值）
        assertTrue("算出 $kelvin K，偏出 254–255.5 K", kelvin in 254.0..255.5)
    }

    @Test
    fun `反照率越高温度越低`() {
        fun temperature(albedo: Double) =
            PlanetModel.equilibriumTemperatureK(5772.0, 1.0, 1.0, albedo)
        // 反照率越大 → 反射越多 → 越冷：冰质 0.6 < 气巨 0.5 < 岩质 0.3
        assertTrue(temperature(PlanetModel.ALBEDO_ICY) < temperature(PlanetModel.ALBEDO_GAS_GIANT))
        assertTrue(temperature(PlanetModel.ALBEDO_GAS_GIANT) < temperature(PlanetModel.ALBEDO_ROCKY))
    }

    @Test
    fun `距离越远温度越低`() {
        val near = PlanetModel.equilibriumTemperatureK(5772.0, 1.0, 0.5, 0.3)
        val far = PlanetModel.equilibriumTemperatureK(5772.0, 1.0, 5.0, 0.3)
        assertTrue("$near 应高于 $far", near > far)
    }

    @Test
    fun `温度公式的非法入参返回零`() {
        assertEquals(0.0, PlanetModel.equilibriumTemperatureK(0.0, 1.0, 1.0, 0.3), 0.0)
        assertEquals(0.0, PlanetModel.equilibriumTemperatureK(5772.0, 0.0, 1.0, 0.3), 0.0)
        assertEquals(0.0, PlanetModel.equilibriumTemperatureK(5772.0, 1.0, 0.0, 0.3), 0.0)
    }

    // ── T13：雪线与宜居带按 √L 缩放 ──

    @Test
    fun `雪线随光度开方缩放`() {
        assertEquals(2.7, PlanetModel.snowLineAu(1.0), 1e-9)
        assertEquals(1.35, PlanetModel.snowLineAu(0.25), 1e-9)
        // O 型星（40 M☉，L = 4.05e5）的雪线在 1720 AU 量级，而不是写死的 2.7 AU
        val hot = PlanetModel.snowLineAu(StellarModel.luminositySolar(40.0))
        assertTrue("40 M☉ 的雪线 $hot AU 太低，说明没按光度缩放", hot > 1000.0)
    }

    @Test
    fun `宜居带按光度开方缩放且内外有序`() {
        assertEquals(0.95, PlanetModel.habitableZoneInnerAu(1.0), 1e-9)
        assertEquals(1.37, PlanetModel.habitableZoneOuterAu(1.0), 1e-9)
        // 地球正好落在太阳的宜居带里 —— 这是整套参数的自检点
        assertTrue(1.0 in PlanetModel.habitableZoneInnerAu(1.0)..PlanetModel.habitableZoneOuterAu(1.0))
        // M 型星（0.35 M☉）的宜居带在 0.17 AU 附近
        val luminosity = StellarModel.luminositySolar(0.35)
        assertEquals(0.95 * sqrt(luminosity), PlanetModel.habitableZoneInnerAu(luminosity), 1e-9)
    }

    @Test
    fun `雪线与宜居带的非法光度返回零`() {
        assertEquals(0.0, PlanetModel.snowLineAu(0.0), 0.0)
        assertEquals(0.0, PlanetModel.habitableZoneInnerAu(-1.0), 0.0)
        assertEquals(0.0, PlanetModel.habitableZoneOuterAu(0.0), 0.0)
    }
}
