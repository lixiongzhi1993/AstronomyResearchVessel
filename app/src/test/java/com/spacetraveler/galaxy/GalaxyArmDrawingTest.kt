// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyArmDrawingTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.tan

/**
 * 旋臂画法：螺距、拖尾宽度、壳层弧。
 *
 * 只锁几何关系。亮度绝对值会随曝光变，脊线跟着半径怎么走不该变。
 */
class GalaxyArmDrawingTest {

    @Test
    fun `恒定螺距时臂脊的方位变化等于 ln 比除以 tan`() {
        val pitchDegrees = 14.0
        val model = GalaxyModel(quietArms(pitchDegrees))
        val inner = 6.0
        val outer = 12.0
        val innerAzimuth = peakAzimuth { model.armProfile(inner, it) }
        val expected = -ln(outer / inner) / tan(Math.toRadians(pitchDegrees))
        val predicted = GalaxyModel.wrapToPi(innerAzimuth + expected)
        var best = 0.0
        var delta = -0.25
        while (delta <= 0.25) {
            best = maxOf(best, model.armProfile(outer, GalaxyModel.wrapToPi(predicted + delta)))
            delta += 0.01
        }
        assertTrue("外圈臂脊应落在螺距预言的方位附近，权重 $best", best > 0.8)
        val interarm = model.armProfile(outer, GalaxyModel.wrapToPi(predicted + PI / 2.0))
        assertTrue("预言方位的垂直方向应是臂间：$interarm", interarm < 0.15)
    }

    @Test
    fun `拖尾侧比前缘更宽`() {
        val model = GalaxyModel(quietArms(14.0).copy(armTrailingWidthRatio = 2.4))
        val radius = 9.0
        val ridge = peakAzimuth { model.armProfile(radius, it) }
        val leading = halfWidth(model, radius, ridge, -1.0)
        val trailing = halfWidth(model, radius, ridge, 1.0)
        assertTrue("下游拖尾应宽于朝向尘埃的前缘：$trailing vs $leading", trailing > leading * 1.6)
    }

    @Test
    fun `壳层是固定半径的弧而不是螺线`() {
        val shell = TidalTailFeature(
            count = 2,
            startRadiusKpc = 13.0,
            lengthKpc = 4.0,
            widthKpc = 0.7,
            phaseDegrees = 0.0,
            pitchDegrees = 30.0,
            strength = 1.0,
            interleavedArc = true,
            variant = "壳层",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val model = GalaxyModel(
            quietArms(14.0).copy(
                diskRadiusKpc = 12.0,
                armStartRadiusKpc = 3.0,
                armCount = 0,
                armBoost = 0.0,
                barGain = 0.0,
                features = listOf(shell),
            ),
        )
        val innerOnArc = brightness(model, 14.0, 0.0)
        val innerOpposite = brightness(model, -14.0, 0.0)
        val outerOnArc = brightness(model, -16.0, 0.0)
        val outerOpposite = brightness(model, 16.0, 0.0)
        assertTrue("内层壳应亮在相位 0：$innerOnArc vs $innerOpposite", innerOnArc > innerOpposite * 4.0)
        assertTrue("外层壳应亮在相反相位：$outerOnArc vs $outerOpposite", outerOnArc > outerOpposite * 4.0)
    }

    /** 一条没有弯折、没有漂移、没有次级臂的双臂盘，用来读螺距。 */
    private fun quietArms(pitchDegrees: Double): GalaxyParameters = GalaxyParameters(
        seed = 1L,
        armCount = 2,
        secondaryArmCount = 0,
        secondaryArmContrast = 0.0,
        armPitchDegrees = pitchDegrees,
        armPitchDriftDegrees = 0.0,
        armBendRadians = 0.0,
        armFeathering = 0.0,
        armStartRadiusKpc = 4.0,
        diskRadiusKpc = 16.0,
        armWidthKpc = 0.9,
        armWidthGrowth = 0.0,
        armTrailingWidthRatio = 1.0,
        armBoost = 2.0,
        features = emptyList(),
    )

    /** 权重降到 0.5 时离开臂脊的方位差（弧度）。[sign] 为正是方位角更大的一侧。 */
    private fun halfWidth(model: GalaxyModel, radiusKpc: Double, ridge: Double, sign: Double): Double {
        var delta = 0.0
        while (delta < 0.8) {
            val weight = model.armProfile(radiusKpc, GalaxyModel.wrapToPi(ridge + sign * delta))
            if (weight < 0.5) return delta
            delta += 0.005
        }
        return delta
    }

    private fun peakAzimuth(sample: (Double) -> Double): Double {
        var best = 0.0
        var peak = -1.0
        var degrees = 0.0
        while (degrees < 360.0) {
            val azimuth = Math.toRadians(degrees)
            val weight = sample(azimuth)
            if (weight > peak) {
                peak = weight
                best = azimuth
            }
            degrees += 0.5
        }
        return best
    }

    private fun brightness(model: GalaxyModel, xKpc: Double, zKpc: Double): Double {
        val color = DoubleArray(3)
        model.accumulateEmissivity(xKpc, 0.0, zKpc, color, 1.0)
        return color[0] + color[1] + color[2]
    }
}
