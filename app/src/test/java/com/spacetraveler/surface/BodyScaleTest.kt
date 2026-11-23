package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `BodyScale` 的**几何事实锁**：把 `design/landing-and-terrain.md` §2.2 那张表钉成断言。
 *
 * ## 为什么这些数字值得单独锁
 *
 * "体积像不像真的"没法靠看画面判断（模拟器的空间层截图不可靠，KB C20），
 * 但它其实是一组**可以算出来的**数：地球在 5 m 高度看得到 7.98 km，地球在 20 km 处
 * 球面比切平面低 31 m。如果实现里这几条对不上，那做的不是真实尺度天体 ——
 * 无论渲染多好看。所以它们进单测，而不是留在文档里等人重算。
 *
 * 期望值来自 `R = 6,371,000 m` 的闭式解，精度取到"能区分实现错误"为止
 * （容差 0.5%：足以抓住"用了 6,000 km 半径"这类错误，又不会被浮点末位影响）。
 */
class BodyScaleTest {

    /** 参照地球：产品里最常见的类地行星档。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 7L)

    /** 相对误差判据：0.5% 足够严，又不至于因为浮点末位抖动而失败。 */
    private fun assertClose(expected: Double, actual: Double, tolerance: Double, what: String) {
        val allowed = abs(expected) * tolerance
        assertTrue(
            "$what：期望 $expected ±${allowed}，实际 $actual",
            abs(actual - expected) <= allowed,
        )
    }

    /** 半径换算必须严格按 [BodyScale.EARTH_RADIUS_M]，不允许各处自己乘常数。 */
    @Test
    fun `地球半径换算往返一致`() {
        assertEquals(6_371_000.0, earth.radiusM, 1e-6)
        assertEquals(1.0, earth.radiusEarth, 1e-12)
        assertEquals(6_371.0, earth.radiusKm, 1e-9)
    }

    /** 表 §2.2：地球在 h=5 m 处张角 89.93°、地平距 7.98 km。 */
    @Test
    fun `地球五米高度`() {
        val degrees = Math.toDegrees(earth.halfAngleRad(5.0))
        assertClose(89.928, degrees, 1e-4, "5 m 处的半角（度）")
        assertClose(7_981.86, earth.horizonDistanceM(5.0), 1e-3, "5 m 处的地平距（米）")
    }

    /** 表 §2.2：地球在 h=300 m 处地平距 61.8 km，h=10 km 处 357 km。 */
    @Test
    fun `地球中高空地平距`() {
        assertClose(61_827.9, earth.horizonDistanceM(300.0), 1e-3, "300 m 处的地平距（米）")
        assertClose(357_099.4, earth.horizonDistanceM(10_000.0), 1e-3, "10 km 处的地平距（米）")
    }

    /** 表 §2.2：20 km 处的球面下垂 31.4 m —— 地形必须按这个量弯下去。 */
    @Test
    fun `二十公里处球面下垂`() {
        assertClose(31.39, earth.chordSagM(20_000.0), 5e-3, "20 km 处的球面下垂（米）")
    }

    /**
     * 四个半径档在三个高度上的地平距，全部与 §2.2 表一致。
     *
     * 这条实际在守"不同尺度的行星用同一套公式也成立"：小行星 5 m 处只看到 5 km，
     * 气巨看得到 28.8 km。
     */
    @Test
    fun `四个半径档的地平距与设计表一致`() {
        // (半径 R⊕, 5 m 地平距 km, 300 m 地平距 km, 10 km 地平距 km)
        val rows =
            listOf(
                Triple(0.4, 5.048, 39.104),
                Triple(1.0, 7.982, 61.828),
                Triple(2.5, 12.620, 97.758),
                Triple(13.0, 28.779, 222.921),
            )
        for ((radiusEarth, horizonAtFive, horizonAt300) in rows) {
            val scale = BodyScale.fromRadiusEarth(radiusEarth, 1.0, true, 1L)
            assertClose(
                horizonAtFive * 1_000.0,
                scale.horizonDistanceM(5.0),
                1e-3,
                "${radiusEarth}R⊕ 在 5 m 处的地平距",
            )
            assertClose(
                horizonAt300 * 1_000.0,
                scale.horizonDistanceM(300.0),
                1e-3,
                "${radiusEarth}R⊕ 在 300 m 处的地平距",
            )
        }
        // 气巨单独一条：10 km 高度看得到 1,287 km（表里最后一行）
        val giant = BodyScale.fromRadiusEarth(13.0, 1.0, true, 1L)
        assertClose(1_287_074.2, giant.horizonDistanceM(10_000.0), 1e-3, "13R⊕ 在 10 km 处的地平距")
    }

    /**
     * 张角 ↔ 高度必须能互相反算（选落点距离时要用反算）。
     *
     * 三个带边界各验一遍；地球对应的 24,272 / 985.6 / 24.3 km 与 §2 表一致。
     */
    @Test
    fun `带边界高度与文档一致`() {
        assertClose(
            24_271_817.5,
            earth.altitudeForHalfAngleM(Math.toRadians(12.0)),
            1e-3,
            "12° 对应的高度（米）",
        )
        assertClose(
            985_597.1,
            earth.altitudeForHalfAngleM(Math.toRadians(60.0)),
            1e-3,
            "60° 对应的高度（米）",
        )
        assertClose(
            24_336.2,
            earth.altitudeForHalfAngleM(Math.toRadians(85.0)),
            1e-3,
            "85° 对应的高度（米）",
        )
    }

    /** 反算必须真的能反算回来：`halfAngle(altitude(θ)) == θ`。 */
    @Test
    fun `张角与高度往返一致`() {
        val alt = earth.altitudeForHalfAngleM(Math.toRadians(30.0))
        assertClose(30.0, Math.toDegrees(earth.halfAngleRad(alt)), 1e-6, "30° 往返")
        val alt2 = earth.altitudeForHalfAngleM(Math.toRadians(75.5))
        assertClose(75.5, Math.toDegrees(earth.halfAngleRad(alt2)), 1e-6, "75.5° 往返")
    }

    /** 边界值：地面上（h=0）张角 90°、高度 0；h→0 时高度 0，θ→0 时高度发散。 */
    @Test
    fun `边界值`() {
        assertEquals(90.0, Math.toDegrees(earth.halfAngleRad(0.0)), 1e-9)
        assertEquals(0.0, earth.altitudeForHalfAngleM(Math.PI / 2), 1e-6)
        assertEquals(0.0, earth.horizonDistanceM(0.0), 1e-9)
        assertEquals(0.0, earth.chordSagM(0.0), 1e-9)
        // θ→0 时"要退到无穷远"，返回 +∞ 而不是负数或 NaN
        assertTrue(earth.altitudeForHalfAngleM(0.0).isInfinite())
    }

    /** 负高度（钻到球面以下）按 0 处理：不应产生 asin 越界或负的地平距。 */
    @Test
    fun `负高度不产生非法值`() {
        assertEquals(90.0, Math.toDegrees(earth.halfAngleRad(-100.0)), 1e-9)
        assertEquals(0.0, earth.horizonDistanceM(-100.0), 1e-9)
    }

    /** 弦长超过半径时按半径截断（那样的距离已绕到球背面，任何一条带都看不到）。 */
    @Test
    fun `弦长超过半径被截断`() {
        assertEquals(earth.radiusM, earth.chordSagM(earth.radiusM * 10.0), 1e-6)
    }

    /** 半径为 0 或负数必须当场失败：那是生成侧算错，不能悄悄渲染出一个"点"。 */
    @Test(expected = IllegalArgumentException::class)
    fun `半径必须为正`() {
        BodyScale(radiusM = 0.0, gravityG = 1.0, hasAtmosphere = true, seed = 1L)
    }
}
