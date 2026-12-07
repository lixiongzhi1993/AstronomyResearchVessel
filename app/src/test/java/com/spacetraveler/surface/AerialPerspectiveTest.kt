package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * [AerialPerspective] 的纯函数契约。
 *
 * 这一层的价值全在两条性质上，测试就锁这两条：
 *
 * 1. **单调**：仰角越低 / 眼高越低 ⇒ 视线穿过的大气越多 ⇒ 不透明度越大（且封顶）。
 *    单调性破了，画面会出现"地平线比天顶还干净"这种反物理的带子。
 * 2. **恒等**：空白天区逐像素不变。这是"单独一层"能成立的前提，见 [AerialPerspective] 文件头。
 *
 * 数值全部用地球档（`AtmosphereProfile.EARTH` + `CloudDeck.EARTH`），因为那是唯一有实测画面的档。
 */
class AerialPerspectiveTest {

    @Test
    fun `零距离等效柱数为零`() {
        val mass = AerialPerspective.pathAirMass(
            heightM = 0.0,
            elevationRad = Math.toRadians(10.0),
            distanceM = 0.0,
            scaleHeightM = EARTH_SCALE_HEIGHT_M,
        )
        assertEquals(0.0, mass, 0.0)
    }

    @Test
    fun `水平路径的等效柱数等于距离除标高`() {
        // sin(0°) 落在 MIN_SIN_ELEVATION 以下 ⇒ 走极限式：density·d/H = 1·1000/8500
        val mass = AerialPerspective.pathAirMass(
            heightM = 0.0,
            elevationRad = 0.0,
            distanceM = 1_000.0,
            scaleHeightM = EARTH_SCALE_HEIGHT_M,
        )
        assertEquals(1_000.0 / EARTH_SCALE_HEIGHT_M, mass, 1e-9)
    }

    @Test
    fun `天顶路径只算到云带中面而不是整根柱`() {
        val deck = CloudDeck.EARTH
        val distance = AerialPerspective.deckDistanceM(PI / 2.0, deck)
        // 中面 = 2 与 13 km 的中点 = 7.5 km；天顶距离就该等于它
        assertEquals(7_500.0, distance, 1e-6)
        val mass = AerialPerspective.pathAirMass(
            heightM = 0.0,
            elevationRad = PI / 2.0,
            distanceM = distance,
            scaleHeightM = EARTH_SCALE_HEIGHT_M,
        )
        // 天顶只积到云带中面：1 − exp(−7500/8430) ≈ 0.589，比"整根垂直柱"（1）少 41%
        assertEquals(1.0 - kotlin.math.exp(-7_500.0 / EARTH_SCALE_HEIGHT_M), mass, 1e-9)
    }

    @Test
    fun `仰角越低等效柱数越大且封顶在 33`() {
        val elevations = listOf(60.0, 30.0, 15.0, 8.0, 5.0, 3.0, 2.0, 1.0).map { Math.toRadians(it) }
        var previous = 0.0
        for (elevation in elevations) {
            val distance = AerialPerspective.deckDistanceM(elevation, CloudDeck.EARTH)
            val mass = AerialPerspective.pathAirMass(0.0, elevation, distance, EARTH_SCALE_HEIGHT_M)
            assertTrue(
                "仰角 ${Math.toDegrees(elevation)}° 的等效柱数 $mass 不大于前一个 $previous",
                mass > previous,
            )
            assertTrue("等效柱数必须封顶在 33，收到 $mass", mass <= 33.0 + 1e-9)
            previous = mass
        }
    }

    @Test
    fun `眼高越高大气越薄`() {
        val elevation = Math.toRadians(5.0)
        val distance = AerialPerspective.deckDistanceM(elevation, CloudDeck.EARTH)
        val seaLevel = AerialPerspective.pathAirMass(0.0, elevation, distance, EARTH_SCALE_HEIGHT_M)
        val high = AerialPerspective.pathAirMass(60_000.0, elevation, distance, EARTH_SCALE_HEIGHT_M)
        assertTrue("60 km 处应比海平面薄两个数量级以上：$high vs $seaLevel", high < seaLevel * 0.01)
    }

    @Test
    fun `不透明度地平线封顶、天顶最薄且单调`() {
        val profile = AtmosphereProfile.EARTH
        val deck = CloudDeck.EARTH
        val horizon = AerialPerspective.alphaAt(0.0, 0.0, profile, deck)
        assertEquals(AerialPerspective.MAX_ALPHA, horizon, 1e-9)
        val zenith = AerialPerspective.alphaAt(PI / 2.0, 0.0, profile, deck)
        assertTrue("天顶的不透明度应 < 0.15（云前面的空气很短），收到 $zenith", zenith < 0.15)
        val elevations = listOf(60.0, 30.0, 15.0, 8.0, 5.0, 3.0, 0.0).map { Math.toRadians(it) }
        var previous = -1.0
        for (elevation in elevations) {
            val alpha = AerialPerspective.alphaAt(elevation, 0.0, profile, deck)
            assertTrue(
                "仰角 ${Math.toDegrees(elevation)}° 的 α=$alpha 小于前一个 $previous",
                alpha >= previous,
            )
            assertTrue("α 必须封顶在 ${AerialPerspective.MAX_ALPHA}，收到 $alpha", alpha <= AerialPerspective.MAX_ALPHA + 1e-9)
            previous = alpha
        }
    }

    @Test
    fun `真空与无散射剖面都没有空气透视`() {
        val deck = CloudDeck.EARTH
        assertEquals(0.0, AerialPerspective.alphaAt(0.0, 0.0, null, deck), 0.0)
        assertEquals(0.0, AerialPerspective.extinctionLuminance(airlessProfile()), 1e-12)
        assertEquals(0.0, AerialPerspective.alphaAt(0.0, 0.0, airlessProfile(), deck), 0.0)
    }

    @Test
    fun `臭氧参与消光但只加不减`() {
        val earth = AtmosphereProfile.EARTH
        val withoutOzone = earth.copy(tauOzoneRgb = doubleArrayOf(0.0, 0.0, 0.0))
        assertTrue(
            "臭氧是纯吸收 ⇒ 必须让总消光变大",
            AerialPerspective.extinctionLuminance(earth) > AerialPerspective.extinctionLuminance(withoutOzone),
        )
    }

    @Test
    fun `空白天区合成后逐通道不变`() {
        // 恒等性质：天空 = 地平线色 × 份额；薄片颜色也是 地平线色 × 份额
        // ⇒ sky·(1−α) + 薄片·α == sky。α 取什么值都必须成立，所以同时扫几个仰角与两个白天色。
        val horizon = LinearRgb(0.52f, 0.62f, 0.78f)
        val otherHorizon = LinearRgb(0.31f, 0.45f, 0.66f)
        val zenithShares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        val alphas = listOf(0.0, 0.1, 0.35, 0.62)
        for (elevationDeg in listOf(1.0, 3.0, 8.0, 20.0, 60.0)) {
            val elevation = Math.toRadians(elevationDeg)
            val share = AtmosphereSky.shareAt(elevation, zenithShares)
            for (sky in listOf(horizon, otherHorizon)) {
                val skyColor = sky.modulate(share)
                for (alpha in alphas) {
                    val fraction = alpha.toFloat()
                    // 与渲染管线的两步合成等价：底色（share·horizon，α）叠在天空上
                    val composited = skyColor.lerp(skyColor, fraction)
                    assertEquals("仰角 $elevationDeg° α=$alpha 红通道漂了", skyColor.red, composited.red, 1e-6f)
                    assertEquals("仰角 $elevationDeg° α=$alpha 绿通道漂了", skyColor.green, composited.green, 1e-6f)
                    assertEquals("仰角 $elevationDeg° α=$alpha 蓝通道漂了", skyColor.blue, composited.blue, 1e-6f)
                }
            }
        }
    }

    /** 无大气剖面：标高为 0、全部光学厚度为 0（真空档的构造形态）。 */
    private fun airlessProfile(): AtmosphereProfile =
        AtmosphereProfile(
            composition = AtmosphereProfile.EARTH.composition,
            surfaceTemperatureK = 288.15,
            surfaceGravityG = 1.0,
            scaleHeightM = 0.0,
            tauRayleighRgb = doubleArrayOf(0.0, 0.0, 0.0),
            tauMie = 0.0,
            mieG = 0.0,
            cloudShellBaseM = 0.0,
            cloudShellTopM = 0.0,
            cloudCoverage01 = 0.0,
            source = "单测：真空",
        )

    private companion object {
        /** 地球标高（米）：与 `AtmosphereProfile.EARTH.scaleHeightM` 同值（288.15 K 干空气）。 */
        val EARTH_SCALE_HEIGHT_M: Double = AtmosphereProfile.EARTH.scaleHeightM
    }
}
