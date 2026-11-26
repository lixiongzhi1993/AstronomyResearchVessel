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
            "未知不等于 0：半径未知会把船钉在原地",
            LateralSweepLaw.maxSpeedM(200_000.0, Double.NaN).isNaN(),
        )
        assertTrue(LateralSweepLaw.maxSpeedM(Double.NaN, earthRadiusM).isNaN())
        assertTrue(LateralSweepLaw.maxSpeedM(200_000.0, 0.0).isNaN())
        assertFalse(LateralSweepLaw.maxSpeedM(200_000.0, earthRadiusM).isNaN())
    }

    @Test
    fun `船在地形里时上限是有限小值而不是未定义`() {
        // BUG-0194 第二条根因：读数 ≤ 0（船已在地形 / 海面内部）以前返回 NaN，
        // 调用方退回反应律，3 949 km 残差给出 789 km/s —— 等于没有上限。
        val belowGroundCapM = LateralSweepLaw.maxSpeedM(-73.0, earthRadiusM)
        assertFalse("在地形里不是'未知'，不能是 NaN", belowGroundCapM.isNaN())
        assertEquals("≈ 357 m/s（1 m 高度上的可见地面直径 ÷ 20 s）", 357.0, belowGroundCapM, 1.0)
        assertTrue("必须远低于反应律的 789 km/s", belowGroundCapM < 1_000.0)
    }

    @Test
    fun `船在地形里时横向速度不退回反应律`() {
        val remainingM = 3_949_000.0
        val capped =
            LateralSweepLaw.cappedSpeedM(
                remainingM = remainingM,
                altitudeM = -73.0,
                bodyRadiusM = earthRadiusM,
            )
        assertTrue(
            "反应律本来会给 ${ReactionSpeedLaw.speedM(remainingM)}m/s",
            ReactionSpeedLaw.speedM(remainingM) > 700_000.0,
        )
        assertTrue("落点对准必须被压到几百米每秒以内（实际 $capped）", capped < 1_000.0)
    }

    /**
     * **反解**（BUG-0197）：2 190 km 的横距在 500 m 高度上要 274 s；要让它在 60 s 内扫完，
     * 需要约 10.4 km 的高度。这条锁住"爬多高"是算出来的，不是拍出来的。
     */
    @Test
    fun `两千一百九十公里在六十秒预算下约需十点四公里高度`() {
        val altitudeM = LateralSweepLaw.alignAltitudeM(2_190_000.0, earthRadiusM)
        assertEquals(10_400.0, altitudeM, 500.0)

        // 反解的正确性判据：这个高度上的扫掠上限 × 预算 ≥ 横距。
        val capMps = LateralSweepLaw.maxSpeedM(altitudeM, earthRadiusM)
        assertTrue(
            "反解高度上的上限 ${capMps}m/s 应能在 ${LateralSweepLaw.ALIGN_SWEEP_BUDGET_SECONDS}s 内走完",
            capMps * LateralSweepLaw.ALIGN_SWEEP_BUDGET_SECONDS >= 2_190_000.0 * 0.98,
        )
        // 再低一档就不够：构造上必须"刚好"。
        assertTrue(
            "低 20% 的高度不应满足预算",
            LateralSweepLaw.maxSpeedM(altitudeM * 0.8, earthRadiusM) *
                LateralSweepLaw.ALIGN_SWEEP_BUDGET_SECONDS < 2_190_000.0,
        )
    }

    @Test
    fun `反解高度随横距单调增大且短横距很小`() {
        val near = LateralSweepLaw.alignAltitudeM(20_000.0, earthRadiusM)
        val mid = LateralSweepLaw.alignAltitudeM(500_000.0, earthRadiusM)
        val far = LateralSweepLaw.alignAltitudeM(5_000_000.0, earthRadiusM)
        assertTrue("横距越大要爬得越高：$near / $mid / $far", near < mid && mid < far)
        // 20 km：h ≈ (20 km / 6)² / (2R) ≈ 8.7 m —— 低空横移本来就只要 2.5 s，不该爬。
        assertTrue("20 km 的横距只需米级高度，实际 $near m", near in 0.0..100.0)
    }

    @Test
    fun `反解在几何非法时返回 NaN`() {
        assertTrue(LateralSweepLaw.alignAltitudeM(Double.NaN, earthRadiusM).isNaN())
        assertTrue(LateralSweepLaw.alignAltitudeM(0.0, earthRadiusM).isNaN())
        assertTrue(LateralSweepLaw.alignAltitudeM(-1.0, earthRadiusM).isNaN())
        assertTrue(LateralSweepLaw.alignAltitudeM(1_000.0, Double.NaN).isNaN())
        assertTrue(LateralSweepLaw.alignAltitudeM(1_000.0, 0.0).isNaN())
        assertTrue(LateralSweepLaw.alignAltitudeM(1_000.0, earthRadiusM, 0.0).isNaN())
    }
}
