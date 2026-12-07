package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.planet.AtmosphereProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云带高度表（[CloudDeck]）的纯函数锁 —— "云到底在多高"的唯一判据。
 *
 * ## 为什么必须有这一条
 *
 * 2026-11-27 之前，`AtmosphereProfile` 算出了逐天体的云壳（火星 15–25 km、
 * 金星 45–70 km），而四条渲染路径全都硬读地球的 2 / 6 / 9 / 13 km。
 * 参数表与画面**各说各话**，且没有任何测试能从"云画在 2 km"反推出"参数表说 15 km"。
 *
 * 这一份把两件事钉住：
 *
 * 1. **地球档逐值不变**：换到 `CloudDeck` 之后，2 / 6 / 9 / 13 km 必须一个数都不差
 *    （否则所有既有画面与单测都会漂）。
 * 2. **换天体只换上下沿、保留相对形状**：火星四层必须落在地球同一组比例上；
 *    重行星的云带整体更低；垂直剖面的两个长度量（半宽 / 软边）随厚度缩放，
 *    否则 25 km 厚的金星云带会被切成四张互不相接的薄片。
 */
class CloudDeckTest {

    /** 温带 1 g（地球）。 */
    private val earth = AtmosphereProfile.EARTH

    /** 干旱档原型（火星）。 */
    private val mars = AtmosphereProfile.MARS

    /** 浓云档原型（金星）。 */
    private val venus = AtmosphereProfile.VENUS

    @Test
    fun `地球档逐值等于 CloudField 的四层常量`() {
        val deck = CloudDeck.of(earth)
        assertEquals("层数", CloudDeck.SHELL_COUNT, deck.altitudesM.size)
        for (index in 0 until CloudDeck.SHELL_COUNT) {
            assertEquals(
                "第 $index 层高度必须逐值等于 CloudField.SHELL_ALTITUDES_M",
                CloudField.SHELL_ALTITUDES_M[index],
                deck.altitudesM[index],
                1e-9,
            )
            assertEquals(
                "第 $index 层不透明度上限必须逐值等于 CloudField.SHELL_ALPHA_MAX",
                CloudField.SHELL_ALPHA_MAX[index],
                deck.alphaMax[index],
                1e-12,
            )
        }
        assertEquals("半宽不变", CloudField.VOLUME_LOBE_HALF_WIDTH_M, deck.lobeHalfWidthM, 1e-9)
        assertEquals("软边不变", CloudField.VOLUME_EDGE_RAMP_M, deck.edgeRampM, 1e-9)
    }

    @Test
    fun `默认地球档的 EARTH 与 of 的结果一致`() {
        val fromProfile = CloudDeck.of(earth)
        for (index in 0 until CloudDeck.SHELL_COUNT) {
            assertEquals(
                "EARTH 与 of(EARTH) 的第 $index 层必须同值",
                CloudDeck.EARTH.altitudesM[index],
                fromProfile.altitudesM[index],
                1e-9,
            )
        }
    }

    @Test
    fun `火星云带落在 15 到 25 公里且四层比例与地球一致`() {
        val deck = CloudDeck.of(mars)
        assertEquals("火星云带下沿", 15_000.0, deck.baseAltitudeM, 1e-6)
        assertEquals("火星云带上沿", 25_000.0, deck.topAltitudeM, 1e-6)
        // 四层在地球云带内的相对位置：0 / 4/11 / 7/11 / 1
        val expectedShares = doubleArrayOf(0.0, 4.0 / 11.0, 7.0 / 11.0, 1.0)
        for (index in 0 until CloudDeck.SHELL_COUNT) {
            val expected = 15_000.0 + expectedShares[index] * 10_000.0
            assertEquals("火星第 $index 层", expected, deck.altitudesM[index], 1e-6)
        }
        // 垂直剖面的长度量随厚度缩放：10 km / 11 km
        assertEquals(
            "半宽按厚度缩放",
            CloudField.VOLUME_LOBE_HALF_WIDTH_M * (10_000.0 / 11_000.0),
            deck.lobeHalfWidthM,
            1e-9,
        )
        assertTrue("火星云带整体比地球高", deck.baseAltitudeM > CloudDeck.EARTH.baseAltitudeM)
    }

    @Test
    fun `重行星的云带更低`() {
        val heavy =
            AtmosphereProfile.of(
                com.spacetraveler.planet.BodyScale(
                    radiusM = com.spacetraveler.planet.BodyScale.EARTH_RADIUS_M,
                    gravityG = 2.0,
                    hasAtmosphere = true,
                    seed = 7L,
                    climate = com.spacetraveler.planet.SurfaceClimate.TEMPERATE,
                ),
            )
        val deck = CloudDeck.of(heavy)
        assertTrue(
            "2 g 温带行星的云带应低于地球：${deck.baseAltitudeM}..${deck.topAltitudeM}",
            deck.topAltitudeM < CloudDeck.EARTH.topAltitudeM,
        )
        assertEquals("2 g 时气柱减半 ⇒ 云壳高度减半", 1_000.0, deck.baseAltitudeM, 1.0)
    }

    @Test
    fun `金星云带在 45 到 70 公里`() {
        val deck = CloudDeck.of(venus)
        assertEquals(45_000.0, deck.baseAltitudeM, 1e-6)
        assertEquals(70_000.0, deck.topAltitudeM, 1e-6)
        assertEquals("厚度比例 25/11", 25.0 / 11.0, deck.thicknessShare, 1e-9)
    }

    @Test
    fun `无大气档退回地球档而不是非法数据`() {
        val deck = CloudDeck.of(AtmosphereProfile.AIRLESS)
        assertEquals(
            "无大气档云量恒 0，高度表退回地球档（不能返回上下沿重合的非法值）",
            CloudDeck.EARTH.baseAltitudeM,
            deck.baseAltitudeM,
            1e-9,
        )
    }

    @Test
    fun `每层云壳在剖面里都有自己的密度峰`() {
        val deck = CloudDeck.of(mars)
        for (index in 0 until CloudDeck.SHELL_COUNT) {
            // 取该层中心 ± 一个半宽的窗口找峰：最底层中心正好落在带边软起落的起点上
            // （`verticalProfile` 在带沿处**定义**为 0），所以不能直接读中心值。
            var peak = 0.0
            var offset = -deck.lobeHalfWidthM
            while (offset <= deck.lobeHalfWidthM) {
                peak = kotlin.math.max(peak, CloudField.verticalProfile(deck.altitudesM[index] + offset, deck))
                offset += 10.0
            }
            println("[CLOUD-DECK] 火星第 $index 层 ${"%.0f".format(deck.altitudesM[index])} m 邻域峰值 ${"%.3f".format(peak)}")
            assertTrue("第 $index 层邻域必须有云：$peak", peak > 0.25)
        }
    }

    @Test
    fun `剖面在整条云带上连续且带外为 0`() {
        val deck = CloudDeck.of(mars)
        var previous = 0.0
        var maxStep = 0.0
        var altitude = deck.baseAltitudeM - 200.0
        while (altitude <= deck.topAltitudeM + 200.0) {
            val density = CloudField.verticalProfile(altitude, deck)
            maxStep = kotlin.math.max(maxStep, kotlin.math.abs(density - previous))
            previous = density
            altitude += 1.0
        }
        println("[CLOUD-DECK] 火星云带 1 m 步长最大跳变 ${"%.5f".format(maxStep)}")
        assertTrue("剖面在 1 m 步长上跳变 $maxStep，云的上下沿会出现台阶", maxStep < 0.005)
        assertEquals("下沿以下必须为 0", 0.0, CloudField.verticalProfile(deck.baseAltitudeM - 1.0, deck), 0.0)
        assertEquals("上沿以上必须为 0", 0.0, CloudField.verticalProfile(deck.topAltitudeM + 1.0, deck), 0.0)
    }

    @Test
    fun `高度份额在带外被夹到端点`() {
        val deck = CloudDeck.of(mars)
        assertEquals(0.0, deck.altitudeShareAt(deck.baseAltitudeM - 5_000.0), 0.0)
        assertEquals(1.0, deck.altitudeShareAt(deck.topAltitudeM + 5_000.0), 0.0)
        assertEquals(0.5, deck.altitudeShareAt(0.5 * (deck.baseAltitudeM + deck.topAltitudeM)), 1e-9)
    }
}
