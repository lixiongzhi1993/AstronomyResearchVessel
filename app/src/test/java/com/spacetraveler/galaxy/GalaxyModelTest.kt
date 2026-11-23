// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyModelTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 星系密度模型的结构自检。
 *
 * 这些断言只锁**结构关系**（旋臂存在、棒是长的、核球比盘外亮），
 * 不锁具体亮度数值——数值会随美术调参变化，结构关系不应该变。
 */
class GalaxyModelTest {

    private val parameters = GalaxyParameters.milkyWay(seed = 7L)
    private val model = GalaxyModel(parameters)

    @Test
    fun `旋臂在臂脊处接近 1 且在臂间接近 0`() {
        val radiusKpc = 9.0
        val samples = (0 until 360).map { degrees ->
            model.armProfile(radiusKpc, Math.toRadians(degrees.toDouble()))
        }
        val maximum = samples.max()
        val minimum = samples.min()
        assertTrue("臂脊权重应接近 1，实际 $maximum", maximum > 0.85)
        assertTrue("臂间权重应接近 0，实际 $minimum", minimum < 0.05)
    }

    @Test
    fun `旋臂覆盖的角比例在合理范围`() {
        val radiusKpc = 9.0
        val samples = (0 until 720).map { index ->
            model.armProfile(radiusKpc, Math.toRadians(index * 0.5))
        }
        val covered = samples.count { it > 0.5 }.toDouble() / samples.size
        // 2 条主臂 + 4 条弱臂：臂脊附近应占 6%–40% 的圆周，不能铺满（那样就没有"臂"了）。
        assertTrue("臂脊覆盖比例异常：$covered", covered in 0.06..0.40)
    }

    @Test
    fun `盘密度随半径与标高单调下降`() {
        val inner = model.diskDensity(4.0, 0.0, 0.0)
        val outer = model.diskDensity(12.0, 0.0, 0.0)
        assertTrue("盘密度应随半径下降：$inner vs $outer", inner > outer)

        val midplane = model.diskDensity(8.0, 0.0, 0.0)
        val above = model.diskDensity(8.0, 1.0, 0.0)
        assertTrue("盘密度应随标高下降：$midplane vs $above", midplane > above)
    }

    @Test
    fun `棒沿长轴比横轴更亮`() {
        val angle = Math.toRadians(parameters.barAngleDegrees)
        val alongX = 3.2 * cos(angle)
        val alongZ = 3.2 * sin(angle)
        val along = model.barDensity(alongX, 0.0, alongZ)
        val acrossX = -3.2 * sin(angle)
        val acrossZ = 3.2 * cos(angle)
        val across = model.barDensity(acrossX, 0.0, acrossZ)
        assertTrue("棒的长轴密度应大于横轴：$along vs $across", along > across * 3.0)
    }

    @Test
    fun `核球在外盘处已经结束`() {
        val bulgeAtCenter = model.bulgeDensity(0.0, 0.0, 0.0)
        val bulgeAtDisk = model.bulgeDensity(9.0, 0.0, 0.0)
        assertTrue("核球中心应显著亮于 9 kpc 处", bulgeAtCenter > bulgeAtDisk * 100.0)
        assertTrue("核球在 9 kpc 处应被截断为零", bulgeAtDisk == 0.0)
    }

    @Test
    fun `旋臂上的发光明显高于同一半径的臂间`() {
        // 在 R = 9 kpc 上找臂脊与臂间，比较"同一条视线"的发光强度。
        val radiusKpc = 9.0
        var armAngle = 0.0
        var armWeight = 0.0
        var gapAngle = 0.0
        var gapWeight = 1.0
        for (index in 0 until 720) {
            val angle = Math.toRadians(index * 0.5)
            val weight = model.armProfile(radiusKpc, angle)
            if (weight > armWeight) {
                armWeight = weight
                armAngle = angle
            }
            if (weight < gapWeight) {
                gapWeight = weight
                gapAngle = angle
            }
        }
        val armEmissivity = DoubleArray(3)
        val gapEmissivity = DoubleArray(3)
        model.accumulateEmissivity(radiusKpc * cos(armAngle), 0.0, radiusKpc * sin(armAngle), armEmissivity)
        model.accumulateEmissivity(radiusKpc * cos(gapAngle), 0.0, radiusKpc * sin(gapAngle), gapEmissivity)
        val armLuminance = 0.2126 * armEmissivity[0] + 0.7152 * armEmissivity[1] + 0.0722 * armEmissivity[2]
        val gapLuminance = 0.2126 * gapEmissivity[0] + 0.7152 * gapEmissivity[1] + 0.0722 * gapEmissivity[2]
        assertTrue(
            "臂脊亮度应至少是臂间的 1.8 倍：$armLuminance vs $gapLuminance",
            armLuminance > gapLuminance * 1.8,
        )
        // 臂脊里年轻星族占主导，蓝色应明显强于臂间。
        val armBlueRatio = armEmissivity[2] / armEmissivity[0]
        val gapBlueRatio = gapEmissivity[2] / gapEmissivity[0]
        assertTrue("臂脊应比臂间更蓝：$armBlueRatio vs $gapBlueRatio", armBlueRatio > gapBlueRatio * 1.5)
    }

    /**
     * 尘埃不许把旋臂压成"黑线"。
     *
     * 现象来源：用户看到旋臂是一条黑线而不是亮带。根因有两条——
     * 1. 尘埃暗纹的角偏移只有 6°，暗纹落在臂脊 1.2σ 处，把一条亮带**劈成两半**；
     * 2. 吸收系数与尘埃团块叠加后视线光学深度过大，臂内透射率掉到 0.1 以下。
     *
     * 修正后的结构关系是"亮带 + 旁边的暗纹"，所以这个测试锁四件事：
     * - 臂脊处的透射率必须接近 1（暗纹不能压在臂脊上）；
     * - 暗纹处的透射率要明显低于 1（尘埃得看得见，不能形同不存在）；
     * - 暗纹处也不能压到 [MINIMUM_DUST_TRANSMISSION] 以下（不能是纯黑）；
     * - 含尘埃后臂脊仍显著亮于臂间。
     */
    @Test
    fun `尘埃不能让旋臂比臂间更暗`() {
        val radiusKpc = 9.0
        var armAngle = 0.0
        var armWeight = 0.0
        var gapAngle = 0.0
        var gapWeight = 1.0
        var laneAngle = 0.0
        var laneWeight = 0.0
        for (index in 0 until 720) {
            val angle = Math.toRadians(index * 0.5)
            val weight = model.armProfile(radiusKpc, angle)
            if (weight > armWeight) {
                armWeight = weight
                armAngle = angle
            }
            if (weight < gapWeight) {
                gapWeight = weight
                gapAngle = angle
            }
            val lane = model.dustArmProfile(radiusKpc, angle)
            if (lane > laneWeight) {
                laneWeight = lane
                laneAngle = angle
            }
        }

        val armTransmission = verticalTransmission(radiusKpc * cos(armAngle), radiusKpc * sin(armAngle))
        val gapTransmission = verticalTransmission(radiusKpc * cos(gapAngle), radiusKpc * sin(gapAngle))
        val laneTransmission = verticalTransmission(radiusKpc * cos(laneAngle), radiusKpc * sin(laneAngle))

        val armEmissivity = DoubleArray(3)
        val gapEmissivity = DoubleArray(3)
        model.accumulateEmissivity(radiusKpc * cos(armAngle), 0.0, radiusKpc * sin(armAngle), armEmissivity)
        model.accumulateEmissivity(radiusKpc * cos(gapAngle), 0.0, radiusKpc * sin(gapAngle), gapEmissivity)
        val armLuminance = luminance(armEmissivity) * armTransmission
        val gapLuminance = luminance(gapEmissivity) * gapTransmission

        assertTrue(
            "暗纹不能压在臂脊上：臂脊透射率应为 1 附近，实际 %.3f".format(armTransmission),
            armTransmission > 0.90,
        )
        assertTrue(
            "尘埃暗纹应看得见：暗纹透射率应 < 0.90，实际 %.3f".format(laneTransmission),
            laneTransmission < 0.90,
        )
        assertTrue(
            "尘埃暗纹不能压成纯黑：应 > %.2f，实际 %.3f".format(MINIMUM_DUST_TRANSMISSION, laneTransmission),
            laneTransmission > MINIMUM_DUST_TRANSMISSION,
        )
        assertTrue(
            "含尘埃后臂脊仍应至少是臂间的 2 倍：%.4f vs %.4f".format(armLuminance, gapLuminance),
            armLuminance > gapLuminance * 2.0,
        )
    }

    /** 沿 Y 方向穿过整层（±3 kpc）积分尘埃光学深度，返回 `exp(-τ)`。 */
    private fun verticalTransmission(xKpc: Double, zKpc: Double): Double {
        val steps = 600
        val halfHeightKpc = 3.0
        val stepSize = 2.0 * halfHeightKpc / steps
        var opticalDepth = 0.0
        for (step in 0 until steps) {
            val yKpc = -halfHeightKpc + (step + 0.5) * stepSize
            opticalDepth += model.dustDensity(xKpc, yKpc, zKpc) * stepSize * parameters.dustTauPerKpc
        }
        return kotlin.math.exp(-opticalDepth)
    }

    /** Rec.709 亮度。 */
    private fun luminance(color: DoubleArray): Double =
        0.2126 * color[0] + 0.7152 * color[1] + 0.0722 * color[2]

    private companion object {
        /**
         * 暗纹处允许的最低透射率。
         *
         * 0.40 = 最多挡掉 60% 的星光。真照片里最厚的尘埃带也只到这个量级；
         * 再低就已经是"黑线"而不是"暗纹"，而这正是要防的那个错误。
         */
        const val MINIMUM_DUST_TRANSMISSION = 0.40
    }
}
