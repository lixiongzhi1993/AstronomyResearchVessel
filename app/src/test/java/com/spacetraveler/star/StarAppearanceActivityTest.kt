package com.spacetraveler.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `温度 → 光球对流活跃度` 的回归锁。
 *
 * 这一条是 2026-11-26 用户反馈「恒星外观像斑驳的球」之后加的：同样是光球，
 * O/B 型外层是辐射区（没有对流米粒），M 型对流更深、星斑更大。
 * 断言只看**趋势与锚点**，不看中间档的具体数值 —— 那些是观感参数。
 */
class StarAppearanceActivityTest {

    @Test
    fun `太阳温度逐位落在验收过的默认值上`() {
        // 5,772 K 是结点表里的锚点：必须与两个默认常量完全相同，
        // 否则"默认路径"与"生产路径（传太阳温度）"会画出两种表面
        val sun = StarAppearance.activityOfTemperatureK(SUN_TEMPERATURE_K)
        assertEquals(
            "太阳档米粒幅度必须等于默认值",
            StarAppearance.DEFAULT_GRANULATION_AMPLITUDE,
            sun.granulationAmplitude,
            0f,
        )
        assertEquals(
            "太阳档黑子覆盖率必须等于默认值",
            StarAppearance.DEFAULT_SPOT_COVERAGE,
            sun.spotCoverage,
            0f,
        )
    }

    @Test
    fun `温度缺失时按太阳档处理`() {
        val fallback = StarAppearance.activityOfTemperatureK(Double.NaN)
        assertEquals(StarAppearance.DEFAULT_GRANULATION_AMPLITUDE, fallback.granulationAmplitude, 0f)
        assertEquals(StarAppearance.DEFAULT_SPOT_COVERAGE, fallback.spotCoverage, 0f)
        // 0 / 负数同样兜底（SkyBody 的基色可能来自"温度未知"的调试天体）
        assertEquals(fallback, StarAppearance.activityOfTemperatureK(0.0))
        assertEquals(fallback, StarAppearance.activityOfTemperatureK(-100.0))
    }

    @Test
    fun `热星米粒与黑子都更少，冷星更多`() {
        val hot = StarAppearance.activityOfTemperatureK(20_000.0) // B 型：辐射外层
        val sun = StarAppearance.activityOfTemperatureK(SUN_TEMPERATURE_K)
        val cool = StarAppearance.activityOfTemperatureK(3_200.0) // M 型：深对流
        assertTrue(
            "热星米粒 ${hot.granulationAmplitude} 应少于太阳 ${sun.granulationAmplitude}",
            hot.granulationAmplitude < sun.granulationAmplitude,
        )
        assertTrue(
            "冷星米粒 ${cool.granulationAmplitude} 应多于太阳 ${sun.granulationAmplitude}",
            cool.granulationAmplitude > sun.granulationAmplitude,
        )
        assertTrue("热星不该有黑子（没有对流区浮起磁通量管）", hot.spotCoverage == 0f)
        assertTrue(
            "冷星星斑 ${cool.spotCoverage} 应多于太阳 ${sun.spotCoverage}",
            cool.spotCoverage > sun.spotCoverage,
        )
    }

    @Test
    fun `活跃度随温度单调：米粒不随温度非单调跳变`() {
        // 结点表是按温度升序排列的，插值之后整条曲线必须**单调不增**
        var previous = StarAppearance.activityOfTemperatureK(2_000.0).granulationAmplitude
        var temperatureK = 2_000.0
        while (temperatureK <= 40_000.0) {
            val current = StarAppearance.activityOfTemperatureK(temperatureK).granulationAmplitude
            assertTrue(
                "温度 $temperatureK K 处米粒幅度出现回升（$previous -> $current）",
                current <= previous + 1e-6f,
            )
            previous = current
            temperatureK += 100.0
        }
    }

    @Test
    fun `每一档都在可渲染范围内`() {
        var temperatureK = 1_000.0
        while (temperatureK <= 50_000.0) {
            val activity = StarAppearance.activityOfTemperatureK(temperatureK)
            assertTrue(
                "温度 $temperatureK K 的米粒幅度 ${activity.granulationAmplitude} 越界",
                activity.granulationAmplitude in 0f..1f,
            )
            assertTrue(
                "温度 $temperatureK K 的黑子覆盖率 ${activity.spotCoverage} 越界",
                activity.spotCoverage in 0f..1f,
            )
            temperatureK *= 1.25
        }
    }

    private companion object {
        /** 太阳有效温度（K）。与 `CenterBodySurface` 的缺省值同一个物理量。 */
        const val SUN_TEMPERATURE_K = 5_772.0
    }
}
