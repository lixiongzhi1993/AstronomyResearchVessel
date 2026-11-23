// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyFeatureModelTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 宏观结构在**连续密度模型**里的效果。
 *
 * 这些断言锁的是"结构真的进入了光线步进用的函数"，而不是只存在于数据类里：
 * 环要在环半径上亮、伪环要沿方位有亮暗段、臂刺要在径向窗口内成为第二条螺线、
 * m=1 不对称要一侧更亮、flare 要让外盘同一标高更亮、盒状核球要改变等相线形状。
 */
class GalaxyFeatureModelTest {

    /** 以银河系配方为底，只替换结构列表，避免结构之间互相干扰。 */
    private fun modelWith(vararg features: GalaxyFeature): GalaxyModel =
        GalaxyModel(GalaxyParameters.milkyWay(seed = 7L).copy(features = features.toList()))

    @Test
    fun `内环在环半径处比两侧亮`() {
        val ring = RingFeature(
            kind = GalaxyFeatureKind.INNER_RING,
            radiusKpc = 8.0,
            widthKpc = 0.8,
            axisRatio = 1.0,
            positionAngleDegrees = 0.0,
            harmonic = 0,
            youngStarShare = 0.4,
            strength = 0.8,
            variant = "R 内环（闭合）",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val model = modelWith(ring)

        assertTrue("环脊应有明显权重：${model.ringProfile(8.0, 0.0)}", model.ringProfile(8.0, 0.0) > 0.6)
        assertTrue("远离环应接近 0：${model.ringProfile(9.6, 0.0)}", model.ringProfile(9.6, 0.0) < 0.05)
    }

    @Test
    fun `椭圆环沿短轴方向在更小半径处成环`() {
        val ring = RingFeature(
            kind = GalaxyFeatureKind.INNER_RING,
            radiusKpc = 8.0,
            widthKpc = 0.8,
            axisRatio = 0.6,
            positionAngleDegrees = 0.0,
            harmonic = 0,
            strength = 0.8,
            variant = "椭圆内环",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val model = modelWith(ring)

        assertTrue("长轴方向应在 8 kpc 成环", model.ringProfile(8.0, 0.0) > 0.6)
        assertTrue(
            "短轴方向应在 8×0.6=4.8 kpc 成环：${model.ringProfile(4.8, PI / 2)}",
            model.ringProfile(4.8, PI / 2) > 0.6,
        )
    }

    @Test
    fun `断裂伪环沿方位有亮弧与暗段`() {
        val ring = RingFeature(
            kind = GalaxyFeatureKind.OUTER_RING,
            radiusKpc = 10.0,
            widthKpc = 0.8,
            axisRatio = 1.0,
            positionAngleDegrees = 0.0,
            harmonic = 1,
            strength = 0.9,
            variant = "R1' 外伪环",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val model = modelWith(ring)
        val weights = (0 until 720).map { model.ringProfile(10.0, Math.toRadians(it * 0.5)) }

        assertTrue("伪环的亮弧应接近满权重：${weights.max()}", weights.max() > 0.6)
        assertTrue("伪环必须有真正的暗段：${weights.min()}", weights.min() < 0.20)
    }

    @Test
    fun `短羽贴在尘带附近而不是绕盘等分`() {
        val branch = ArmBranchFeature(
            count = 8,
            startRadiusKpc = 6.0,
            endRadiusKpc = 12.0,
            pitchDegrees = 40.0,
            phaseOffsetDegrees = 15.0,
            widthKpc = 0.35,
            strength = 1.0,
            variant = "臂刺（spur）",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val parameters = GalaxyParameters.milkyWay(7L).copy(
            armPitchDriftDegrees = 0.0,
            armBendRadians = 0.0,
            armFeathering = 0.0,
            secondaryArmCount = 0,
            secondaryArmContrast = 0.0,
            features = listOf(branch),
        )
        val model = GalaxyModel(parameters)
        assertEquals("径向窗口之前不应有短羽", 0.0, model.branchProfile(4.0, 0.0), 1.0e-9)
        var attached = false
        var radius = 6.4
        while (radius <= 11.4) {
            val arm = peakAzimuth { model.armProfile(radius, it) }
            val interarm = GalaxyModel.wrapToPi(arm + PI / 2.0)
            assertTrue(
                "臂间中点不该有短羽：r=$radius w=${model.branchProfile(radius, interarm)}",
                model.branchProfile(radius, interarm) < 0.12,
            )
            val dust = GalaxyModel.wrapToPi(arm - Math.toRadians(parameters.dustArmOffsetDegrees))
            var sector = 0.0
            var delta = -0.5
            while (delta <= 0.5) {
                sector = maxOf(sector, model.branchProfile(radius, GalaxyModel.wrapToPi(dust + delta)))
                delta += 0.02
            }
            if (sector > 0.35) attached = true
            radius += 0.45
        }
        assertTrue("径向窗口里至少有一条短羽贴在尘带上", attached)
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

    @Test
    fun `m=1 不对称让相位方向的一侧明显更亮`() {
        val lopsided = LopsidednessFeature(
            amplitude = 0.25,
            phaseDegrees = 0.0,
            radialGrowth = 1.5,
            variant = "强 m=1 不对称",
            source = GalaxyFeatureSource.RANDOM,
            reference = "测试用",
        )
        val model = modelWith(lopsided)
        val bright = model.lopsidedFactor(8.0, 0.0)
        val dark = model.lopsidedFactor(8.0, PI)

        assertTrue("亮侧应 > 2：$bright", bright > 2.0)
        assertTrue("暗侧应 < 0.5（且不能为负）：$dark", dark in 0.0..0.5)
    }

    @Test
    fun `外盘增厚让盘缘同一标高处的密度更高`() {
        val plain = GalaxyModel(GalaxyParameters.milkyWay(seed = 7L).copy(features = emptyList()))
        val flared = modelWith(
            DiskFlareFeature(
                strength = 0.8,
                variant = "外盘增厚",
                source = GalaxyFeatureSource.RANDOM,
                reference = "测试用",
            ),
        )

        val plainDensity = plain.diskDensity(12.0, 1.2, 0.0)
        val flaredDensity = flared.diskDensity(12.0, 1.2, 0.0)
        // 单看薄盘，同一标高应亮约 3.9 倍；但 1.2 kpc 处厚盘占主导，
        // 而 flare 只把厚盘加厚 1.24 倍，所以合成后约 1.7 倍。
        assertTrue(
            "flare 后盘缘同一标高应更亮：$flaredDensity vs $plainDensity",
            flaredDensity > plainDensity * 1.4,
        )
    }

    @Test
    fun `盒状核球的斜向等相线比普通椭球更鼓`() {
        val base = GalaxyParameters.milkyWay(seed = 7L).copy(
            bulgeEffectiveRadiusKpc = 1.2,
            bulgeFlattening = 1.0,
            features = emptyList(),
        )
        val plain = GalaxyModel(base)
        val boxy = GalaxyModel(
            base.copy(
                features = listOf(
                    BoxyBulgeFeature(
                        exponent = 4.0,
                        peanutAmplitude = 0.0,
                        variant = "盒状核球",
                        source = GalaxyFeatureSource.RANDOM,
                        reference = "测试用",
                    ),
                ),
            ),
        )
        val diagonal = 2.4 / sqrt(2.0)

        val plainDiagonal = plain.bulgeDensity(diagonal, 0.0, diagonal)
        val boxyDiagonal = boxy.bulgeDensity(diagonal, 0.0, diagonal)
        assertTrue(
            "盒状核球在 45° 方向应比普通椭球亮：$boxyDiagonal vs $plainDiagonal",
            boxyDiagonal > plainDiagonal * 1.3,
        )
    }

    @Test
    fun `花生状核球沿棒方向更厚`() {
        val base = GalaxyParameters.milkyWay(seed = 7L).copy(
            bulgeEffectiveRadiusKpc = 1.2,
            bulgeFlattening = 0.7,
            features = emptyList(),
        )
        val peanut = GalaxyModel(
            base.copy(
                features = listOf(
                    BoxyBulgeFeature(
                        exponent = 2.0,
                        peanutAmplitude = 0.5,
                        variant = "花生状核球",
                        source = GalaxyFeatureSource.RANDOM,
                        reference = "测试用",
                    ),
                ),
            ),
        )
        val barAngle = Math.toRadians(base.barAngleDegrees)
        val planarRadius = 2.0
        val barX = planarRadius * cos(barAngle)
        val barZ = planarRadius * sin(barAngle)
        val perpendicularX = -planarRadius * sin(barAngle)
        val perpendicularZ = planarRadius * cos(barAngle)

        val atBarEnd = peanut.bulgeDensity(barX, 0.8, barZ)
        val atPerpendicular = peanut.bulgeDensity(perpendicularX, 0.8, perpendicularZ)
        assertTrue(
            "花生核球在棒端方向应更厚：$atBarEnd vs $atPerpendicular",
            atBarEnd > atPerpendicular,
        )
    }
}
