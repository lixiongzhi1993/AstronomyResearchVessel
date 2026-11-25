package com.spacetraveler.autopilot

import com.spacetraveler.landing.ReactionSpeedLaw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 横向扫掠限速律的回归锁。
 *
 * ## 这几条在锁什么
 *
 * 它存在的唯一理由是"横向速度不该直接套反应律"，所以断言必须落在两件事上：
 *
 * 1. **必须真的压住极端残差**（3 000 km 弧长不许给出 625 km/s）；
 * 2. **日常情况一位都不许变**（残差几百米时与 [ReactionSpeedLaw] 完全一致）。
 *
 * 第 2 条比第 1 条重要：这条律是"保险带"，一旦它在低空也生效，降落就会被拖慢，
 * 而降落剖面（23.4 s 落到 5 m）是模拟器实测过的标定值。
 */
class LateralSweepLawTest {

    /** 地球半径（米）：与产品里 `bodyRadiusM` 的实际量级一致。 */
    private val earthRadiusM = 6_371_000.0

    @Test
    fun `可见地面直径随高度单调增大`() {
        val low = LateralSweepLaw.visibleGroundDiameterM(200_000.0, earthRadiusM)
        val high = LateralSweepLaw.visibleGroundDiameterM(3_000_000.0, earthRadiusM)
        assertTrue("更高必须看得更远（低 $low 高 $high）", high > low)

        // 200 km 高度：地平线半径 ≈ √(2Rh) ≈ 1 609 km ⇒ 直径 ≈ 3 218 km
        assertEquals(3_218_000.0, low, 20_000.0)
        // 3 000 km 高度：地平线半径 ≈ 6 871 km ⇒ 直径 ≈ 13 742 km
        assertEquals(13_742_000.0, high, 60_000.0)
    }

    @Test
    fun `两百公里高度的上限约一百六十公里每秒`() {
        val capMps = LateralSweepLaw.maxSpeedM(200_000.0, earthRadiusM)
        assertEquals(160_900.0, capMps, 1_000.0)
        // 这个数必须显著低于反应律在 3 000 km 残差下的读数（625 km/s），否则它没意义
        assertTrue("必须真的压住：$capMps", capMps < ReactionSpeedLaw.speedM(3_000_000.0) / 2.0)
    }

    @Test
    fun `残差很大时被扫掠上限压住`() {
        val capped = LateralSweepLaw.cappedSpeedM(
            remainingM = 3_123_400.0,
            altitudeM = 200_000.0,
            bodyRadiusM = earthRadiusM,
        )
        val uncapped = ReactionSpeedLaw.speedM(3_123_400.0)
        assertTrue("反应律本来会给 ${uncapped}m/s", uncapped > 600_000.0)
        assertEquals(160_900.0, capped, 1_000.0)
    }

    @Test
    fun `残差不大时与反应律逐位一致`() {
        listOf(300.0, 900.0, 5_000.0, 120_000.0).forEach { remainingM ->
            val capped =
                LateralSweepLaw.cappedSpeedM(remainingM, altitudeM = 200_000.0, bodyRadiusM = earthRadiusM)
            assertEquals(
                "残差 ${remainingM}m 时扫掠上限不该生效",
                ReactionSpeedLaw.speedM(remainingM),
                capped,
                1e-9,
            )
        }
    }

    @Test
    fun `低空时扫掠上限比反应律松所以不改变降落剖面`() {
        // 5 m 高度：扫掠上限 ≈ 798 m/s，而反应律只给 1 m/s
        val sweepM = LateralSweepLaw.maxSpeedM(5.0, earthRadiusM)
        assertTrue("低空扫掠上限应远大于反应律（实际 $sweepM）", sweepM > 700.0)
        assertEquals(
            ReactionSpeedLaw.speedM(5.0),
            LateralSweepLaw.cappedSpeedM(5.0, altitudeM = 5.0, bodyRadiusM = earthRadiusM),
            1e-9,
        )
    }

    @Test
    fun `天体半径未知时退回反应律`() {
        val remainingM = 3_123_400.0
        assertEquals(
            ReactionSpeedLaw.speedM(remainingM),
            LateralSweepLaw.cappedSpeedM(remainingM, 200_000.0, Double.NaN),
            1e-9,
        )
    }

    @Test
    fun `几何非法时上限是 NaN 而不是零`() {
        assertTrue(
            "未知不等于 0：0 会把船钉在原地",
            LateralSweepLaw.maxSpeedM(Double.NaN, earthRadiusM).isNaN(),
        )
        assertTrue(LateralSweepLaw.maxSpeedM(0.0, earthRadiusM).isNaN())
        assertTrue(LateralSweepLaw.maxSpeedM(200_000.0, 0.0).isNaN())
        assertFalse(LateralSweepLaw.maxSpeedM(200_000.0, earthRadiusM).isNaN())
    }
}
