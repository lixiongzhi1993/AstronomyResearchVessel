package com.spacetraveler.celestial

import com.spacetraveler.celestial.appearance.CloudLatitudeBands
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.appearance.CloudField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin
import kotlin.math.sin

/**
 * 云的**纬度带**（[CloudLatitudeBands]）的纯函数判据。
 *
 * ## 为什么需要这组锁
 *
 * 用户 2026-11-26 反馈"地球云层太密、而且非常均匀"。改法是把云量按纬度分区
 * （赤道辐合带 / 副热带干旱 / 中纬风暴带），但这条曲线同时被四条绘制路径 +
 * T0 圆面的 CPU 着色器使用，任何一处写错都不会编译失败，只会在画面上表现为
 * "某个纬度带突然没有云"或"两极戴黑帽子"。
 *
 * 判据分三层：
 * 1. **曲线形状**：[CloudLatitudeBands.coverageGain] 在 0° / ±30° / ±60° 的取值与
 *    地球纬向平均云量的定性形状一致（赤道与中纬多云、副热带最干）；
 * 2. **连续性**：沿纬度扫一遍，相邻千分之一的增益差必须很小 —— 否则云带边缘会
 *    出现一条直线（云量在纬度上跳变，而云的形状是连续的）；
 * 3. **接线**：`CloudField.clearThresholdAt` 与 `PlanetAppearance.cloudClearThresholdAt`
 *    必须真的把这条曲线用上（否则"改了纯函数、画面没变"）。
 */
class CloudLatitudeBandsTest {

    /** 纬度（度）→ 天体坐标系单位方向的 y 分量（极轴 +Y）。 */
    private fun yOf(latitudeDeg: Double): Double = sin(Math.toRadians(latitudeDeg))

    /** 某个纬度上的增益。 */
    private fun gainAt(latitudeDeg: Double): Double = CloudLatitudeBands.coverageGain(yOf(latitudeDeg))

    /** 赤道最多云、副热带（±30°）最干、中纬（±60°）次多、极区回到中等 —— 定性地复现地球。 */
    @Test
    fun `赤道与中纬多云而副热带最干`() {
        val equator = gainAt(0.0)
        val subtropics = gainAt(30.0)
        val stormTrack = gainAt(60.0)
        val pole = gainAt(90.0)

        assertTrue("赤道必须加云（得到 $equator）", equator > 1.05)
        assertTrue("副热带必须减云（得到 $subtropics）", subtropics < 0.85)
        assertTrue("中纬风暴带必须加云（得到 $stormTrack）", stormTrack > 1.10)
        assertTrue(
            "副热带必须比中纬与赤道都干（副热带 $subtropics / 赤道 $equator / 中纬 $stormTrack）",
            subtropics < equator && subtropics < stormTrack,
        )
        assertTrue(
            "极区不能比副热带更干（两极戴黑帽子）：极区 $pole / 副热带 $subtropics",
            pole > subtropics,
        )
        // 赤道不该比中纬风暴带更白：ITCZ 是窄带，风暴带才是整圈。
        assertTrue("赤道 $equator 不应高于中纬 $stormTrack", equator <= stormTrack + 1e-9)
    }

    /** 南北对称：云带是纬向的，不该有南北半球差。 */
    @Test
    fun `增益南北对称`() {
        for (latitude in 0..90) {
            assertEquals(
                "纬度 ±$latitude 的增益必须相同",
                CloudLatitudeBands.coverageGain(yOf(latitude.toDouble())),
                CloudLatitudeBands.coverageGain(yOf(-latitude.toDouble())),
                0.0,
            )
        }
    }

    /**
     * 沿纬度连续：步长 0.01° 时相邻增益差必须 < 5e-4。
     *
     * 解析上界：`d(gain)/dφ = 6·0.22·sin6φ + 2·0.08·sin2φ`，最大约 1.48/rad
     * = 0.026/度 = 2.6e-4 每 0.01°；放宽到 5e-4 是给浮点与度数换算留余量。
     * 跳变会让云量的"出现门槛"在某个纬度上硬切，云的轮廓沿一条纬线断开（直线边）。
     */
    @Test
    fun `增益沿纬度连续`() {
        var previous = CloudLatitudeBands.coverageGain(yOf(-90.0))
        var latitude = -90.0
        while (latitude <= 90.0) {
            val gain = CloudLatitudeBands.coverageGain(yOf(latitude))
            assertTrue(
                "纬度 $latitude 处增益跳变 ${kotlin.math.abs(gain - previous)} —— 云带会出现直线硬边",
                kotlin.math.abs(gain - previous) < 5e-4,
            )
            previous = gain
            latitude += 0.01
        }
    }

    /** 非法输入不调制（NaN / ∞ 必须回落到 1，否则阈值会变 NaN、整片云消失）。 */
    @Test
    fun `非法方向分量不调制`() {
        assertEquals(1.0, CloudLatitudeBands.coverageGain(Double.NaN), 0.0)
        assertEquals(1.0, CloudLatitudeBands.coverageGain(Double.POSITIVE_INFINITY), 0.0)
        // 超出 [-1, 1] 的方向分量按端点算（调用方可能传未归一化的方向）
        assertEquals(
            CloudLatitudeBands.coverageGain(1.0),
            CloudLatitudeBands.coverageGain(3.7),
            0.0,
        )
    }

    /** 增益被夹在安全区间内，且云量 0 时有效云量恒为 0（无大气的天体不该出现云）。 */
    @Test
    fun `增益与有效云量都有界`() {
        var latitude = -90.0
        while (latitude <= 90.0) {
            val gain = CloudLatitudeBands.coverageGain(yOf(latitude))
            assertTrue("纬度 $latitude 的增益 $gain 越界", gain in CloudLatitudeBands.GAIN_MIN..CloudLatitudeBands.GAIN_MAX)
            val coverage = CloudLatitudeBands.coverageAt(yOf(latitude), 0.9)
            assertTrue("纬度 $latitude 的有效云量 $coverage 越界", coverage in 0.0..1.0)
            latitude += 0.5
        }
        assertEquals(0.0, CloudLatitudeBands.coverageAt(0.0, 0.0), 0.0)
    }

    /**
     * 接线锁：`CloudField.clearThresholdAt` 必须与 `PlanetAppearance.cloudClearThresholdAt`
     * 在同纬度上给出同一个阈值（两条路径共用同一条曲线，否则 T0 与 T2 的云量对不上）。
     */
    @Test
    fun `云场与外观配方的纬度阈值一致`() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 991L)
        for (latitude in -90..90 step 5) {
            val y = yOf(latitude.toDouble())
            assertEquals(
                "纬度 $latitude 的晴空阈值：CloudField 与 PlanetAppearance 必须同值",
                appearance.cloudClearThresholdAt(y),
                CloudField.clearThresholdAt(y, appearance.cloudCoverage),
                1e-12,
            )
        }
    }

    /**
     * 端到端：同一片云场上，赤道方向的云量必须明显高于副热带方向。
     *
     * 用真实采样器（同一个种子、同一份噪声）比较两圈纬线的**平均包络密度**：
     * 只有这条通过，才说明"赤道多云、副热带干"真的落到了画面上，而不只是公式里。
     */
    @Test
    fun `赤道纬线的平均云量高于副热带纬线`() {
        val sampler = CloudField.Sampler(bodySeed = 991L)
        val coverage = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 991L).cloudCoverage
        fun meanDensity(latitudeDeg: Double): Double {
            val y = yOf(latitudeDeg)
            val ring = kotlin.math.sqrt(1.0 - y * y)
            var sum = 0.0
            val count = 360
            for (index in 0 until count) {
                val azimuth = Math.toRadians(index.toDouble())
                sum += sampler.envelopeDensity(
                    kotlin.math.cos(azimuth) * ring,
                    y,
                    kotlin.math.sin(azimuth) * ring,
                    coverage,
                )
            }
            return sum / count
        }
        val equator = meanDensity(0.0)
        val subtropics = meanDensity(30.0)
        assertTrue(
            "赤道纬线平均云量 $equator 应明显高于副热带 ±30° 的 $subtropics（差 ${equator - subtropics}）",
            equator > subtropics + 0.25,
        )
    }

    /** 纬度 → 方向的编码不能悄悄换成 asin：这里只是把上面的 y 定义钉住，防止测试自己写错。 */
    @Test
    fun `纬度方向的 y 分量就是正弦`() {
        assertEquals(0.0, yOf(0.0), 1e-12)
        assertEquals(0.5, yOf(30.0), 1e-12)
        assertEquals(1.0, yOf(90.0), 1e-12)
        assertEquals(30.0, Math.toDegrees(asin(yOf(30.0))), 1e-9)
    }
}
