// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyAppearanceTransferTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 外观模型这一轮的结构关系：逐步衰减、年龄序、棒前缘尘带、环不再另加一层光。
 *
 * 只锁关系，不锁绝对亮度。亮度会随曝光变，前后顺序不该变。
 */
class GalaxyAppearanceTransferTest {

    @Test
    fun `近处的光不被身后的尘埃整柱乘暗`() {
        val depth = OrderedExtinction.acceptedOpticalDepth(1.0, 1.0)
        val nearWeight = OrderedExtinction.midpointWeight(1.0, 0.0, 1.0)
        val afterDust = OrderedExtinction.decay(1.0, depth, 1.0)
        val farWeight = OrderedExtinction.midpointWeight(afterDust, 0.0, 1.0)
        assertTrue(
            "穿过尘埃之后的光应明显暗于尘埃前方：近 $nearWeight 远 $farWeight",
            nearWeight > farWeight * 2.0,
        )
        assertTrue("透射率下限必须拦住继续变黑", OrderedExtinction.acceptedOpticalDepth(0.30, 5.0) == 0.0)
    }

    @Test
    fun `年轻星和电离区夹在老星脊与尘埃带之间`() {
        val model = GalaxyModel(GalaxyParameters.milkyWay(7L))
        val radiusKpc = 9.0
        val armAzimuth = peakAzimuth { model.armProfile(radiusKpc, it) }
        val dustAzimuth = peakAzimuth { model.dustArmProfile(radiusKpc, it) }
        val youngAzimuth = peakAzimuth {
            model.populationWeight(radiusKpc, it, GalaxyModel.YOUNG_PHASE_FRACTION)
        }
        val hiiAzimuth = peakAzimuth {
            model.populationWeight(radiusKpc, it, GalaxyModel.HII_PHASE_FRACTION)
        }
        val toDust = GalaxyModel.wrapToPi(dustAzimuth - armAzimuth)
        val toYoung = GalaxyModel.wrapToPi(youngAzimuth - armAzimuth)
        val toHii = GalaxyModel.wrapToPi(hiiAzimuth - armAzimuth)
        assertTrue("年轻星应和尘埃在臂脊的同一侧", toYoung * toDust > 0.0)
        assertTrue(
            "年轻星应比尘埃更靠近臂脊：${toYoung} vs $toDust",
            kotlin.math.abs(toYoung) < kotlin.math.abs(toDust) * 0.7,
        )
        assertTrue("电离区应和尘埃在同一侧", toHii * toDust > 0.0)
        assertTrue(
            "电离区应比年轻星更靠近尘埃",
            kotlin.math.abs(toHii) > kotlin.math.abs(toYoung) &&
                kotlin.math.abs(toHii) < kotlin.math.abs(toDust) * 0.9,
        )
    }

    @Test
    fun `棒前缘尘带不在棒脊上`() {
        val parameters = GalaxyParameters.milkyWay(7L)
        val model = GalaxyModel(parameters)
        val halfLength = parameters.barHalfLengthKpc
        val along = halfLength * 0.55
        val angle = Math.toRadians(parameters.barAngleDegrees)
        val alongX = along * cos(angle)
        val alongZ = along * sin(angle)
        val acrossX = -sin(angle)
        val acrossZ = cos(angle)
        val spine = model.barDustLaneWeight(alongX, alongZ)
        var crest = spine
        var crestOffset = 0.0
        var offset = -2.0
        while (offset <= 2.0) {
            val weight = model.barDustLaneWeight(
                alongX + acrossX * offset,
                alongZ + acrossZ * offset,
            )
            if (weight > crest) {
                crest = weight
                crestOffset = offset
            }
            offset += 0.05
        }
        assertTrue("尘带脊应离开棒长轴，实际偏移 $crestOffset kpc", kotlin.math.abs(crestOffset) > 0.2)
        assertTrue("尘带脊应亮于棒脊：$crest vs $spine", crest > spine + 0.3)
    }

    @Test
    fun `环调制盘密度而不是在盘外再加一层`() {
        val ring = RingFeature(
            kind = GalaxyFeatureKind.INNER_RING,
            radiusKpc = 8.0,
            widthKpc = 0.45,
            strength = 1.0,
            youngStarShare = 0.4,
            variant = "闭合内环",
            source = GalaxyFeatureSource.GENOME,
            reference = "测试用环，不对应某颗星系",
        )
        val parameters = GalaxyParameters(
            seed = 1L,
            armCount = 0,
            armBoost = 0.0,
            secondaryArmCount = 0,
            barGain = 0.0,
            features = listOf(ring),
        )
        val model = GalaxyModel(parameters)
        val onRing = DoubleArray(3)
        val offRing = DoubleArray(3)
        model.accumulateEmissivity(8.0, 0.0, 0.0, onRing)
        model.accumulateEmissivity(9.2, 0.0, 0.0, offRing)
        val onLuminance = 0.2126 * onRing[0] + 0.7152 * onRing[1] + 0.0722 * onRing[2]
        val offLuminance = 0.2126 * offRing[0] + 0.7152 * offRing[1] + 0.0722 * offRing[2]
        assertTrue(
            "环上应亮于环外：环上 $onLuminance 环外 $offLuminance",
            onLuminance > offLuminance * 1.15,
        )
    }

    /** 在一圈方位角上找权重最大的角度（弧度）。 */
    private fun peakAzimuth(weightAt: (Double) -> Double): Double {
        var best = 0.0
        var bestWeight = -1.0
        var index = 0
        while (index < 720) {
            val azimuth = index * 0.5 * PI / 180.0
            val weight = weightAt(azimuth)
            if (weight > bestWeight) {
                bestWeight = weight
                best = azimuth
            }
            index++
        }
        return best
    }
}
