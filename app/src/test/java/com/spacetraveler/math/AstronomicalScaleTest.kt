package com.spacetraveler.math

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天文换算常数与角径算法的回归锁（缺口 #33）。
 *
 * 这些数值一旦各写一份，误差不会当场暴露，而是"存档读回来偏一点 / 远日行星角径抖一下"，
 * 事后极难归因。所以这里锁的是**关系式**，不是记住某一个数字。
 */
class AstronomicalScaleTest {

    @Test
    fun `光年的天文单位数与米数必须互洽`() {
        // AU_PER_LY 与 METERS_PER_LY / METERS_PER_AU 必须一致到 1e-9 相对误差。
        // 旧值 63241.0 会让这条差 1.2e-6（1 ly 处 1.1×10⁵ km）—— 它必须失败。
        val derived = AstronomicalScale.METERS_PER_LY / AstronomicalUnit.METERS_PER_AU
        assertEquals(
            "AU_PER_LY 应与「米/米」推导一致",
            derived,
            AstronomicalScale.AU_PER_LY,
            derived * 1e-9,
        )
        assertEquals("光速 × 儒略年", 9.4607304725808e15, AstronomicalScale.METERS_PER_LY, 1.0)
    }

    @Test
    fun `秒差距与光年的换算自洽`() {
        assertEquals("1 pc ≈ 3.2616 ly", 3.2616, AstronomicalScale.LY_PER_PC, 1e-4)
        assertEquals("1 Mpc = 1e6 pc", AstronomicalScale.LY_PER_PC * 1e6, AstronomicalScale.LY_PER_MPC, 1e-3)
        assertEquals("倒数是精确的", 1.0, AstronomicalScale.LY_PER_MPC * AstronomicalScale.MPC_PER_LY, 1e-12)
        assertEquals(
            "AU_PER_MPC 必须是两条换乘的乘积",
            AstronomicalScale.AU_PER_LY * AstronomicalScale.LY_PER_MPC,
            AstronomicalScale.AU_PER_MPC,
            AstronomicalScale.AU_PER_MPC * 1e-15,
        )
    }

    @Test
    fun `星图别名与真值逐位一致`() {
        assertEquals(AstronomicalScale.AU_PER_LY, com.spacetraveler.starmap.StarMapScale.AU_PER_LY, 0.0)
        assertEquals(AstronomicalScale.LY_PER_MPC, com.spacetraveler.starmap.StarMapScale.LY_PER_MPC, 0.0)
        assertEquals(
            AstronomicalUnit.KM_PER_AU,
            com.spacetraveler.starmap.StarMapScale.KM_PER_AU,
            0.0,
        )
    }

    @Test
    fun `角径在远距必须用双精度相减`() {
        // 船在 30.0000123 AU，天体在 30.0026123 AU（分离 0.0026 AU ≈ 月球轨道）。
        // 双精度相减得到 0.0026；Float 中心点相减会被量化为 1.9e-6 的整数倍 ⇒ 相对误差 >0.01%。
        val ship = DoubleVec3(30.0000123, 0.0, 0.0)
        val body = DoubleVec3(30.0026123, 0.0, 0.0)
        val radiusAu = 1e-4 // ≈ 1.5 万 km，月球量级

        val exact = AngularSize.degreesOf(body - ship, radiusAu)
        val floated = AngularSize.degreesOf(
            DoubleVec3((body.x.toFloat() - ship.x.toFloat()).toDouble(), 0.0, 0.0),
            radiusAu,
        )
        val analytic = Math.toDegrees(kotlin.math.asin(radiusAu / 0.0026))
        assertEquals("精确相减应等于解析值", analytic, exact, 1e-9)

        val relative = abs(floated - exact) / exact
        assertTrue(
            "Float 相减的相对误差应 >0.01%（否则这条锁没有意义），实际 $relative",
            relative > 1e-4,
        )
    }

    @Test
    fun `角径边界不产生 NaN`() {
        assertEquals("半径为零", 0.0, AngularSize.degreesOf(1.0, 0.0), 0.0)
        assertEquals("距离为零", 0.0, AngularSize.degreesOf(0.0, 1.0), 0.0)
        assertEquals("船在天体内部要封顶 90°", 90.0, AngularSize.degreesOf(0.5, 1.0), 1e-9)
        assertEquals("非有限距离", 0.0, AngularSize.degreesOf(Double.NaN, 1.0), 0.0)
    }
}
