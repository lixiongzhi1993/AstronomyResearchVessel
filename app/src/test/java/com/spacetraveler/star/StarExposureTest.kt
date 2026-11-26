package com.spacetraveler.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恒星表面曝光（视觉光照自适应）的回归锁。
 *
 * 负责人 2026-11-26 的口径：**离得越远看起来越亮，越近越暗** —— 近看要能看清
 * 米粒与黑子。这条曲线一旦反向（远暗近亮）或不再单调，就会出现"贴脸时一片白"。
 */
class StarExposureTest {

    @Test
    fun `远景（角径不超过 2 度）保持满亮度`() {
        listOf(0.001f, 0.26f, 1f, 2f).forEach { halfAngle ->
            assertEquals("半角 ${halfAngle}° 应满亮度", 1f, StarExposure.surfaceGain(halfAngle), 1e-6f)
        }
    }

    @Test
    fun `近景（角径不小于 25 度）落到下限`() {
        listOf(25f, 30f, 90f).forEach { halfAngle ->
            assertEquals(
                "半角 ${halfAngle}° 应压到下限",
                StarExposure.CLOSE_SURFACE_GAIN,
                StarExposure.surfaceGain(halfAngle),
                1e-6f,
            )
        }
    }

    @Test
    fun `增益随角径单调下降 —— 越近越暗`() {
        var previous = StarExposure.surfaceGain(2f)
        var halfAngle = 2.5f
        while (halfAngle <= 25f) {
            val gain = StarExposure.surfaceGain(halfAngle)
            assertTrue("半角 ${halfAngle}° 的增益 $gain 不应高于更远一档的 $previous", gain <= previous + 1e-6f)
            assertTrue(
                "增益必须留在 [CLOSE_SURFACE_GAIN, 1] 区间",
                gain in StarExposure.CLOSE_SURFACE_GAIN..1f,
            )
            previous = gain
            halfAngle += 0.5f
        }
    }

    @Test
    fun `到站 14 度压到约 0_63 —— 与设计文档表一致`() {
        assertEquals(0.63f, StarExposure.surfaceGain(14f), 0.02f)
    }

    @Test
    fun `非有限输入不产生 NaN —— 退回满亮度`() {
        assertEquals(1f, StarExposure.surfaceGain(Float.NaN), 0f)
        assertEquals(1f, StarExposure.surfaceGain(Float.POSITIVE_INFINITY), 1e-6f)
        assertEquals(1f, StarExposure.surfaceGain(-5f), 0f)
    }
}
