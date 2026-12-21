package com.spacetraveler.math

import com.spacetraveler.celestial.photometry.StellarConstants
import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.universe.CelestialDepthCompression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **角径只有一份公式**（审查 R12，2026-12-05）。
 *
 * 修前项目里有 5 份并行实现：
 *
 * | 位置 | 口径 |
 * | --- | --- |
 * | `math.AngularSize` | `asin`（自称唯一） |
 * | `universe.SunAngularSize.halfAngleDegreesOfRatio` | `asin`（第二份） |
 * | `universe.CelestialDepthCompression.halfAngleRadOf` | `asin`（第三份） |
 * | `universe.CelestialDepthCompression.clampOutsideEye` | `atan`（错，见 BUG-0282） |
 * | `surface` 内联 | 又一份 |
 *
 * 现在三处都委托 [AngularSize]，本测试就是那条锁：**同一输入必须给出逐位相同的输出**。
 * 只要有人再抄一份公式并漂移一个常量，这里立刻红。
 */
class AngularSizeTest {

    /** 一组覆盖远距 / 近距 / 贴表面的半径比。 */
    private val ratios = doubleArrayOf(1e-6, 0.001, 0.00465047, 0.05, 0.3, 0.5, 0.9, 0.999999, 1.0)

    @Test
    fun `弧度与度只差一次换算`() {
        for (ratio in ratios) {
            assertEquals(
                Math.toDegrees(AngularSize.radiansOfRatio(ratio)),
                AngularSize.degreesOfRatio(ratio),
                1e-12,
            )
        }
    }

    @Test
    fun `半径比与半径除距离等价`() {
        for (ratio in ratios) {
            val distance = 10.0
            val radius = ratio * distance
            assertEquals(
                AngularSize.radiansOfRatio(ratio),
                AngularSize.radiansOf(distance, radius),
                1e-12,
            )
        }
    }

    @Test
    fun `退化输入返回零而不是NaN`() {
        assertEquals(0.0, AngularSize.radiansOfRatio(Double.NaN), 0.0)
        assertEquals(0.0, AngularSize.radiansOfRatio(0.0), 0.0)
        assertEquals(0.0, AngularSize.radiansOfRatio(-0.5), 0.0)
        assertEquals(0.0, AngularSize.radiansOf(Double.NaN, 1.0), 0.0)
        assertEquals(0.0, AngularSize.radiansOf(1.0, Double.NaN), 0.0)
        assertEquals(0.0, AngularSize.radiansOf(1.0, 0.0), 0.0)
        assertEquals(0.0, AngularSize.degreesOf(0.0, 1.0), 0.0)
    }

    @Test
    fun `贴表面时角径到九十度而不是四十五度`() {
        // atan 的天花板是 45°；asin 的才是 90°。这是 BUG-0282 的判据。
        assertEquals(90.0, AngularSize.degreesOfRatio(1.0), 1e-9)
        assertEquals(90.0, AngularSize.degreesOfRatio(1.5), 1e-9)
        assertTrue(AngularSize.degreesOfRatio(0.5) > 29.9)
    }

    @Test
    fun `太阳角径入口与唯一算法逐位一致`() {
        // R12 的第一处收口：SunAngularSize 只是 math.AngularSize 的 Float 便捷入口。
        for (ratio in ratios) {
            assertEquals(
                AngularSize.degreesOfRatio(ratio).toFloat(),
                SunAngularSize.halfAngleDegreesOfRatio(ratio),
                0f,
            )
        }
        assertEquals(0f, SunAngularSize.halfAngleDegreesOfRatio(Double.NaN), 0f)
        assertEquals(0f, SunAngularSize.halfAngleDegreesOfRatio(-1.0), 0f)
    }

    @Test
    fun `深度压缩的半角与唯一算法逐位一致`() {
        // R12 的第二处收口：CelestialDepthCompression.halfAngleRadOf 委托 math.AngularSize。
        val pairs = arrayOf(
            0.00465047 to 1.0,
            0.00465047 to 0.5,
            0.5 to 1.0,
            3.0 to 1.0,
        )
        for ((radius, distance) in pairs) {
            assertEquals(
                AngularSize.radiansOf(distance, radius),
                CelestialDepthCompression.halfAngleRadOf(radius, distance),
                0.0,
            )
        }
    }

    @Test
    fun `太阳在一天文单位处的半角由太阳半径常量唯一决定`() {
        // `asin(0.00465047) = 0.26645327°`；常量 `HALF_ANGLE_AT_ONE_AU_DEG` 是它保留 5 位的值。
        // 改 `StellarConstants.SUN_RADIUS_IN_AU` 必须同步改这里的期望，否则两处会各说各话。
        val exact = SunAngularSize.halfAngleDegreesOfAu(StellarConstants.SUN_RADIUS_IN_AU, 1.0)
        assertEquals(0.26645327, exact.toDouble(), 1e-7)
        assertEquals(SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG, exact, 1e-4f)
    }
}
