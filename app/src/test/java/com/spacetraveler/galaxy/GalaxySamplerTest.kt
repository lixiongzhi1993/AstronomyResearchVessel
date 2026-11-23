// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxySamplerTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采样器的结构自检：**旋臂里的星必须比臂间更密**，且尘埃与恒星互不干扰。
 *
 * 这些断言背后的观感判据来自用户反馈："旋臂应该是更加密集的恒星组成的更亮的光带"。
 * 密度差是"亮带"的物理来源，不能只靠把臂间的弥散光调暗。
 */
class GalaxySamplerTest {

    /** 一颗被采样出来的星：只保留判据需要的量。 */
    private data class SampledStar(val radiusKpc: Double, val azimuthRadians: Double)

    /** 把所有盘面星收集成列表，便于统计。 */
    private fun sampleDiskStars(seed: Long, count: Int): List<SampledStar> {
        val sampler = GalaxySampler(GalaxyModel(GalaxyParameters.milkyWay(seed)))
        val stars = ArrayList<SampledStar>(count)
        sampler.emitDiskStars(
            count,
            GalaxySpriteSink { xKpc, _, zKpc, _, _, _, _ ->
                stars.add(SampledStar(Math.hypot(xKpc, zKpc), Math.atan2(zKpc, xKpc)))
            },
        )
        return stars
    }

    @Test
    fun `旋臂里的星明显比臂间更密`() {
        val seed = 7L
        val parameters = GalaxyParameters.milkyWay(seed)
        val model = GalaxyModel(parameters)
        val stars = sampleDiskStars(seed, 60_000)

        // 只看主盘（臂从 armStartRadius 起，盘在 diskRadius 处截断），
        // 统计"臂权重大于 0.5"与"小于 0.15"两区的星数，除以各区覆盖的角比例后再比。
        var inArm = 0
        var inGap = 0
        var armAngleFraction = 0.0
        var gapAngleFraction = 0.0
        val rings = 240
        val sampleAngles = 720
        for (ring in 0 until rings) {
            val radiusKpc = 4.5 + (12.0 - 4.5) * ring / (rings - 1.0)
            var armAngles = 0
            var gapAngles = 0
            for (index in 0 until sampleAngles) {
                val angle = 2.0 * Math.PI * index / sampleAngles
                val weight = model.armProfile(radiusKpc, angle)
                if (weight > 0.5) armAngles++
                if (weight < 0.15) gapAngles++
            }
            armAngleFraction += armAngles.toDouble() / sampleAngles / rings
            gapAngleFraction += gapAngles.toDouble() / sampleAngles / rings
        }

        for (star in stars) {
            if (star.radiusKpc < 4.5 || star.radiusKpc > 12.0) continue
            val weight = model.armProfile(star.radiusKpc, star.azimuthRadians)
            if (weight > 0.5) inArm++
            if (weight < 0.15) inGap++
        }

        val armDensity = inArm / armAngleFraction
        val gapDensity = inGap / gapAngleFraction
        assertTrue(
            "旋臂里的星面密度应至少是臂间的 2 倍：臂 %.0f / 臂间 %.0f（%d vs %d 颗）".format(
                armDensity, gapDensity, inArm, inGap,
            ),
            armDensity > gapDensity * 2.0,
        )
    }

    @Test
    fun `尘埃采样不改变恒星分布`() {
        // A/B 对照的前提：开关尘埃不能挪动星点。早先两条采样共用一条随机流，
        // 关掉尘埃会让星场整体错位，"尘埃压暗了多少"根本没法测。
        val seed = 7L
        val withDust = sampleDiskStarsAfterDust(seed, 20_000, dustClouds = 20_000)
        val withoutDust = sampleDiskStarsAfterDust(seed, 20_000, dustClouds = 0)
        assertEquals("尘埃团块数量不应影响恒星位置", withoutDust, withDust)
    }

    /** 先按给定数量采尘埃（或跳过），再采盘面星。 */
    private fun sampleDiskStarsAfterDust(seed: Long, starCount: Int, dustClouds: Int): List<SampledStar> {
        val sampler = GalaxySampler(GalaxyModel(GalaxyParameters.milkyWay(seed)))
        if (dustClouds > 0) {
            sampler.emitDustClouds(dustClouds, GalaxyDustSink { _, _, _, _, _ -> })
        }
        val stars = ArrayList<SampledStar>(starCount)
        sampler.emitDiskStars(
            starCount,
            GalaxySpriteSink { xKpc, _, zKpc, _, _, _, _ ->
                stars.add(SampledStar(Math.hypot(xKpc, zKpc), Math.atan2(zKpc, xKpc)))
            },
        )
        return stars
    }
}
