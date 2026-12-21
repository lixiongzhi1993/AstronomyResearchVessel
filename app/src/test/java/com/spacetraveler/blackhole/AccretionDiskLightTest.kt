package com.spacetraveler.blackhole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 吸积盘辐射模型的回归锁：温度剖面、频移、湍流。
 *
 * 这一层的判据都来自**薄盘物理的定性事实**，不依赖画面观感：
 *
 * | 事实 | 断言 |
 * | --- | --- |
 * | 内缘处 `(1 − √(r_in/r))` 归零 ⇒ 内缘不发光、峰值在内缘之外 | 峰值半径 ≈ 1.361 r_in |
 * | 通量 `∝ r^-3` ⇒ 峰值以外单调下降 | 4.5 → 8.0 R_s 逐段变暗 |
 * | 一侧朝观察者运动 ⇒ 更亮更蓝 | 同半径上的正 / 负余弦，亮度差 > 2 倍 |
 * | 靠近视界 ⇒ 引力红移 | 同余弦下小半径的频移更小 |
 * | 盘面外 ⇒ 什么都不发 | 内外缘之外辐亮度恒 0 |
 */
class AccretionDiskLightTest {

    @Test
    fun `峰值温度落在一又三分之一内缘处`() {
        // 解析：T 的极大值在 y = √(r_in/r) = 6/7 ⇒ r = 49/36 r_in ≈ 1.361 r_in ≈ 4.083 R_s
        val peakRadius = 49.0 / 36.0 * AccretionDiskLight.INNER_RADIUS_RS
        val atPeak = AccretionDiskLight.temperatureK(peakRadius)
        val inside = AccretionDiskLight.temperatureK(AccretionDiskLight.INNER_RADIUS_RS + 0.1)
        val outside = AccretionDiskLight.temperatureK(peakRadius + 1.5)
        assertTrue("峰值处温度应该接近显示峰值（实得 $atPeak）", atPeak > 0.99 * AccretionDiskLight.DISPLAY_PEAK_TEMPERATURE_K)
        assertTrue("内缘附近必须比峰值处冷（内=$inside 峰=$atPeak）", inside < atPeak)
        assertTrue("峰值之外必须降温（外=$outside 峰=$atPeak）", outside < atPeak)
    }

    @Test
    fun `温度剖面在峰值后单调下降`() {
        val radii = listOf(4.2, 5.0, 6.0, 7.0, 8.0)
        val temperatures = radii.map(AccretionDiskLight::temperatureK)
        temperatures.zipWithNext().forEach { (inner, outer) ->
            assertTrue("温度必须随半径下降（$inner -> $outer）", outer < inner)
        }
    }

    @Test
    fun `内外缘之外不发光`() {
        listOf(1.0, 2.9, 3.0, 8.5, 9.0, 100.0).forEach { radius ->
            assertEquals("r = $radius 不该有通量", 0.0, AccretionDiskLight.flux(radius), 0.0)
            assertEquals("r = $radius 不该有温度", 0.0, AccretionDiskLight.temperatureK(radius), 0.0)
            assertEquals("r = $radius 不该有频移", 0.0, AccretionDiskLight.observedShift(radius, 0.0), 0.0)
        }
    }

    @Test
    fun `轨道速度在ISCO处是半个光速`() {
        // β = √(M/(r − R_s))，M = 0.5 R_s：r = 3 R_s ⇒ √(0.5/2) = 0.5
        assertEquals(
            "ISCO 处的轨道速度应为 0.5c",
            0.5,
            AccretionDiskLight.orbitalBeta(AccretionDiskLight.INNER_RADIUS_RS),
            1.0e-9,
        )
        assertTrue(
            "轨道速度必须随半径下降",
            AccretionDiskLight.orbitalBeta(4.0) < AccretionDiskLight.orbitalBeta(3.5),
        )
    }

    @Test
    fun `靠近的一侧明显更亮`() {
        // 同半径、同一湍流相位，只翻多普勒余弦：g⁴ 的差异必须是"一眼能看出"的量级。
        val radius = 4.2
        val azimuth = 0.9
        val approaching = HdrRgb()
        val receding = HdrRgb()
        AccretionDiskLight.radiance(radius, 0.85, azimuth, SEED, approaching)
        AccretionDiskLight.radiance(radius, -0.85, azimuth, SEED, receding)
        val bright = luminance(approaching)
        val dim = luminance(receding)
        assertTrue("朝向侧必须亮得多（朝=$bright 离=$dim）", bright > dim * 2.0)
    }

    @Test
    fun `靠近视界的引力红移更明显`() {
        // 同余弦、同湍流（改为比频移本身）：小半径的 g 更小。
        val inner = AccretionDiskLight.observedShift(3.2, 0.0)
        val outer = AccretionDiskLight.observedShift(8.0, 0.0)
        assertTrue("内侧的频移必须更小（内=$inner 外=$outer）", inner < outer)
        assertTrue("频移必须为正", inner > 0.0)
    }

    @Test
    fun `频移在正负余弦之间不对称`() {
        val approaching = AccretionDiskLight.observedShift(4.0, 0.9)
        val receding = AccretionDiskLight.observedShift(4.0, -0.9)
        assertTrue("多普勒必须造出 ≥ 2 倍的频移差", approaching > receding * 2.0)
    }

    @Test
    fun `同一种子同一套花纹 换种子换花纹`() {
        val level = AccretionDiskLight.patternGain(5.0, 1.1, 0x5EA7L)
        assertEquals("同一种子必须给出同一套花纹", level, AccretionDiskLight.patternGain(5.0, 1.1, 0x5EA7L), 0.0)
        assertNotEquals(
            "换种子必须换花纹",
            level,
            AccretionDiskLight.patternGain(5.0, 1.1, 0x5EA8L),
        )
    }

    @Test
    fun `湍流调制永远不为负`() {
        for (radiusStep in 1..60) {
            val radius = 3.05 + radiusStep * 0.09
            for (angleStep in 0 until 24) {
                val azimuth = angleStep * Math.PI / 12.0
                val gain = AccretionDiskLight.patternGain(radius, azimuth, SEED)
                assertTrue("调制系数不能为负（r=$radius φ=$azimuth -> $gain）", gain >= 0.0)
            }
        }
    }

    @Test
    fun `辐亮度不出现负数与NaN`() {
        val out = HdrRgb()
        for (radiusStep in 1..40) {
            val radius = 3.0 + radiusStep * 0.14
            AccretionDiskLight.radiance(radius, 0.6, 2.4, SEED, out)
            assertTrue("红分量非法：${out.red}", out.red.isFinite() && out.red >= 0.0)
            assertTrue("绿分量非法：${out.green}", out.green.isFinite() && out.green >= 0.0)
            assertTrue("蓝分量非法：${out.blue}", out.blue.isFinite() && out.blue >= 0.0)
        }
    }

    @Test
    fun `多普勒两侧的色相必须分开且落在暗金区间`() {
        // 2026-11-26 负责人定调：吸积盘是**暗金**，不是中性白（旧值 8000 K 被判为"灰白"）。
        // 因此这里的判据从"朝向侧偏蓝"改成"整条盘都是金 / 琥珀，两侧只差在明度与暖度"：
        // - 朝向侧（g>1）：浅金 / 淡黄，B/R 落在 0.22–0.55，且 R > G > B；
        // - 背离侧（g<1）：深橙红，B/R 更低（< 0.22）。
        val radius = 4.2
        val azimuth = 0.9
        val approaching = HdrRgb()
        val receding = HdrRgb()
        AccretionDiskLight.radiance(radius, 0.85, azimuth, SEED, approaching)
        AccretionDiskLight.radiance(radius, -0.85, azimuth, SEED, receding)
        val brightRatio = blueToRed(approaching)
        val dimRatio = blueToRed(receding)
        val brightGreenToRed = approaching.green / approaching.red.coerceAtLeast(1.0e-12)
        val dimGreenToRed = receding.green / receding.red.coerceAtLeast(1.0e-12)
        assertTrue(
            "朝向侧必须是金色（R>G>B，实测 ${approaching.red}/${approaching.green}/${approaching.blue}）",
            approaching.red > approaching.green && approaching.green > approaching.blue,
        )
        assertTrue("朝向侧 B/R 必须落在金色区间（实测 $brightRatio）", brightRatio in 0.20..0.45)
        assertTrue("背离侧必须是深橙红（G/R=$dimGreenToRed）", dimGreenToRed < 0.35)
        assertTrue(
            "两侧暖度必须分得开（朝 G/R=$brightGreenToRed 离 G/R=$dimGreenToRed）",
            brightGreenToRed > dimGreenToRed * 1.8,
        )
    }

    @Test
    fun `调好的观感参数不许悄悄漂移`() {
        // 这三个数是 2026-11-26 按"暗金"重新定标的结果，
        // 改动必须同时更新 AccretionDiskLight 里那张对照表与 preview PNG，不能只改常量。
        assertEquals("画面温度峰值（K）", 3_700.0, AccretionDiskLight.DISPLAY_PEAK_TEMPERATURE_K, 0.0)
        assertEquals("色离度夸张", 1.55, AccretionDiskLight.DISPLAY_CHROMA, 0.0)
        assertEquals("色调映射曝光", 0.95, BlackHoleImage.DEFAULT_EXPOSURE, 0.0)
    }

    @Test
    fun `湍流随时间流转`() {
        // 动画帧的判据：同一个半径 + 同一个方位角，时间推进后花纹必须变；
        // 而 t = 0 必须与"没有时间参数"的历史行为逐位相同（静态烘焙与预览基线不变）。
        val radius = 5.0
        val azimuth = 1.1
        val atZero = AccretionDiskLight.patternGain(radius, azimuth, SEED, timeRs = 0.0)
        assertEquals(
            "t=0 必须与旧行为完全一致",
            AccretionDiskLight.patternGain(radius, azimuth, SEED),
            atZero,
            0.0,
        )
        val later = AccretionDiskLight.patternGain(radius, azimuth, SEED, timeRs = 1.0)
        assertNotEquals("时间推进后花纹必须变化", atZero, later)
        // 差分转动的判据：同一时间步、同一位相，内圈扫过的角度必须大于外圈
        val inner = AccretionDiskLight.orbitalAngularSpeed(4.0)
        val outer = AccretionDiskLight.orbitalAngularSpeed(8.0)
        assertTrue("内圈角速度必须大于外圈（内=$inner 外=$outer）", inner > outer * 2.0)
    }

    /** 亮度（线性 RGB 的简单加权，够用来比较两侧明暗）。 */
    private fun luminance(rgb: HdrRgb): Double = 0.2126 * rgb.red + 0.7152 * rgb.green + 0.0722 * rgb.blue

    /** 蓝红比：色相分离的量化判据（灰度时等于 1）。 */
    private fun blueToRed(rgb: HdrRgb): Double = rgb.blue / rgb.red.coerceAtLeast(1.0e-12)

    private companion object {
        /** 固定种子：钉住"同一种子同一套花纹"。 */
        const val SEED = 0x5EA7L
    }
}
