package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 观测画面**显示风格**的纯函数锁。
 *
 * 这些数值决定"目镜与支架屏画成什么样"，两块屏共用同一份口径
 * （`TelescopeImageRig` / `TelescopePanelRig`），所以这里锁的是**协议**：
 * 层表、光晕门槛、星芒名额、径向衰减。
 */
class TelescopeImageStyleTest {

    private fun spot(
        intensity: Double,
        isBody: Boolean = false,
        x: Double = 0.0,
    ): TelescopeSkySpot =
        TelescopeSkySpot(
            x = x,
            y = 0.0,
            radius = 0.01,
            red = 1.0,
            green = 1.0,
            blue = 1.0,
            intensity = intensity,
            isBody = isBody,
        )

    @Test
    fun `暗星只有热核与核心两层`() {
        val layers = TelescopeImageStyle.layersOf(spot(TelescopeImageStyle.HALO_MIN_INTENSITY - 0.01))
        assertEquals(2, layers.size)
        // 由内到外：热核（0.45×）→ 核心（1.0×）
        assertEquals(TelescopeImageStyle.HOT_CORE_RADIUS_SCALE, layers[0].radiusScale, 0.0)
        assertEquals(TelescopeImageStyle.HOT_CORE_RIM_ALPHA, layers[0].edgeAlpha, 0.0)
        assertEquals(TelescopeImageStyle.CORE_RADIUS_SCALE, layers[1].radiusScale, 0.0)
        assertEquals(1.0, layers[1].centerAlpha, 0.0)
        assertEquals(TelescopeImageStyle.CORE_RIM_ALPHA, layers[1].edgeAlpha, 0.0)
        assertTrue("热核必须在核心之内", layers[0].radiusScale < layers[1].radiusScale)
    }

    @Test
    fun `亮星多一层由内向外的光晕`() {
        val layers = TelescopeImageStyle.layersOf(spot(0.9))
        assertEquals(3, layers.size)
        val halo = layers[2]
        assertEquals(TelescopeImageStyle.HALO_RADIUS_SCALE, halo.radiusScale, 0.0)
        assertEquals(TelescopeImageStyle.HALO_ALPHA, halo.centerAlpha, 1e-12)
        assertEquals(0.0, halo.edgeAlpha, 0.0)
        assertTrue("光晕必须比核心大", halo.radiusScale > layers[1].radiusScale)
        assertTrue("光晕必须一路衰减到 0", halo.edgeAlpha < halo.centerAlpha)
        // 2026-12-03：光晕从 2.8× 收到 1.9×（2.8× 在支架屏上是 11.8 mm 的灰球 = 用户说的"糊"）
        assertTrue("光晕不能超过核心的 2.2 倍", halo.radiusScale <= 2.2)
    }

    @Test
    fun `天体不论亮度都带光晕且不带热核`() {
        val layers = TelescopeImageStyle.layersOf(spot(0.0, isBody = true))
        assertEquals(2, layers.size)
        assertEquals(TelescopeImageStyle.CORE_RADIUS_SCALE, layers[0].radiusScale, 0.0)
        assertEquals(TelescopeImageStyle.HALO_RADIUS_SCALE, layers[1].radiusScale, 0.0)
    }

    @Test
    fun `星点尺寸随亮度单调变大`() {
        // 用户 2026-12-03：「星空很模糊不真实」—— 所有星点同一个半径是一张星图，不是星空。
        var previous = Double.NEGATIVE_INFINITY
        for (step in 0..10) {
            val factor = TelescopeImageStyle.starSizeFactor(step / 10.0)
            assertTrue("必须单调不减（${step / 10.0}）", factor >= previous - 1e-12)
            previous = factor
        }
        assertEquals(TelescopeImageStyle.MIN_STAR_SIZE_FACTOR, TelescopeImageStyle.starSizeFactor(0.0), 1e-12)
        assertEquals(TelescopeImageStyle.MAX_STAR_SIZE_FACTOR, TelescopeImageStyle.starSizeFactor(1.0), 1e-12)
        // 非法 / 越界输入夹住，不返回 NaN
        assertEquals(TelescopeImageStyle.MIN_STAR_SIZE_FACTOR, TelescopeImageStyle.starSizeFactor(Double.NaN), 1e-12)
        assertEquals(TelescopeImageStyle.MAX_STAR_SIZE_FACTOR, TelescopeImageStyle.starSizeFactor(9.0), 1e-12)
        // 亮星至少是暗星的 2 倍：否则层次读不出来
        assertTrue(TelescopeImageStyle.starSizeFactor(1.0) >= TelescopeImageStyle.starSizeFactor(0.0) * 2.0)
    }

    @Test
    fun `星芒名额只给最亮的几颗`() {
        val intensities = listOf(0.1, 0.95, 0.7, 0.2, 0.8, 0.3, 0.6, 0.4, 0.5)
        val ranks = TelescopeImageStyle.spikeRanks(intensities)
        assertEquals(intensities.size, ranks.size)
        // 0.95 最亮 → 第 0 名；0.8 → 第 1；0.7 → 第 2；0.6 → 3；其余不画
        assertEquals(0, ranks[1])
        assertEquals(1, ranks[4])
        assertEquals(2, ranks[2])
        assertEquals(3, ranks[6])
        assertEquals(-1, ranks[8])
        // 名额之外
        assertEquals(-1, ranks[0])
        assertEquals(-1, ranks[3])
        assertEquals(-1, ranks[5])
    }

    @Test
    fun `星芒名额上限与 MAX_SPIKE_SPOTS 一致`() {
        val intensities = (0 until 20).map { 1.0 - it * 0.01 }
        val ranks = TelescopeImageStyle.spikeRanks(intensities)
        assertEquals(TelescopeImageStyle.MAX_SPIKE_SPOTS, ranks.count { it >= 0 })
    }

    @Test
    fun `星芒要同时满足名额与亮度门槛`() {
        val bright = spot(0.9)
        val dim = spot(0.2)
        assertTrue(TelescopeImageStyle.hasSpikes(bright, 0))
        assertFalse("名额之外没有星芒", TelescopeImageStyle.hasSpikes(bright, TelescopeImageStyle.MAX_SPIKE_SPOTS))
        assertFalse("低于门槛没有星芒", TelescopeImageStyle.hasSpikes(dim, 0))
        assertFalse("天体不画星芒", TelescopeImageStyle.hasSpikes(spot(1.0, isBody = true), 0))
        assertFalse("没参与排名按不画处理", TelescopeImageStyle.hasSpikes(bright, -1))
    }

    @Test
    fun `径向衰减两端点与单调性`() {
        assertEquals(1.0, TelescopeImageStyle.radialFalloff(0.0, 0.3), 0.0)
        assertEquals(0.3, TelescopeImageStyle.radialFalloff(1.0, 0.3), 1e-12)
        var previous = 1.0
        for (step in 1..10) {
            val value = TelescopeImageStyle.radialFalloff(step / 10.0, 0.3)
            assertTrue("必须单调不增（${step / 10.0}）", value <= previous + 1e-12)
            previous = value
        }
        // 超界夹住：不给负数 / 大于 1 的半径制造 >1 或负亮度
        assertEquals(1.0, TelescopeImageStyle.radialFalloff(-2.0, 0.3), 0.0)
        assertEquals(0.3, TelescopeImageStyle.radialFalloff(9.0, 0.3), 1e-12)
    }

    @Test
    fun `矩形显示区中心最亮四角最暗`() {
        val halfWidth = 0.093
        val halfHeight = 0.056
        assertEquals(
            1.0,
            TelescopeImageStyle.rectFalloff(0.0, 0.0, halfWidth, halfHeight),
            1e-12,
        )
        assertEquals(
            TelescopeImageStyle.FULL_FRAME_CORNER_ALPHA,
            TelescopeImageStyle.rectFalloff(halfWidth, halfHeight, halfWidth, halfHeight),
            1e-12,
        )
        // 边中点比角上亮、比中心暗
        val edgeMid = TelescopeImageStyle.rectFalloff(halfWidth, 0.0, halfWidth, halfHeight)
        assertTrue(edgeMid > TelescopeImageStyle.FULL_FRAME_CORNER_ALPHA)
        assertTrue(edgeMid < 1.0)
    }

    @Test
    fun `读数包含全部关键常量`() {
        val text = TelescopeImageStyle.describe()
        assertTrue(text.contains("光晕"))
        assertTrue(text.contains("星芒"))
        assertTrue(text.contains("视场光阑"))
    }

    @Test
    fun `同一颗星在目镜与支架屏上的相对大小一致`() {
        // 用户 2026-12-03：「目镜显示的画面和支架显示屏内容统一」。
        // 两块屏的差别只能在 fieldRadiusM（目镜 = 圆盘半径 18 mm，支架屏 = 面板半对角线）。
        val eyeField = 0.018
        val panelField = com.spacetraveler.telescope.TelescopePanelLayout.fieldRadiusM()
        for (normalized in listOf(0.002, 0.01, 0.05, 0.4)) {
            for (intensity in listOf(0.0, 0.2, 0.45, 1.0)) {
                val eye = TelescopeImageStyle.displayRadiusM(normalized, eyeField, isBody = false, intensity = intensity)
                val panel = TelescopeImageStyle.displayRadiusM(normalized, panelField, isBody = false, intensity = intensity)
                // 归一化到各自的视场半径后必须相等（同一张画，只换物理尺寸）
                assertEquals(eye / eyeField, panel / panelField, 1e-12)
            }
        }
    }

    @Test
    fun `天体不乘显示增益_保留真实角径`() {
        // 天体的 radius 已经是"真实角径 × 倍率"。乘增益 = 伪造角径（原则 1）。
        val normalized = 0.05
        val field = 0.018
        val body = TelescopeImageStyle.displayRadiusM(normalized, field, isBody = true, intensity = 0.9)
        val star = TelescopeImageStyle.displayRadiusM(normalized, field, isBody = false, intensity = 0.9)
        assertEquals(normalized * field, body, 1e-12)
        assertTrue("星点必须比同角径的天体大（点源增益）", star > body)
        // 增益必须 > 1 且不至于把点源画成一片（≤ 3×）
        assertTrue(TelescopeImageStyle.POINT_SOURCE_DISPLAY_GAIN > 1.0)
        assertTrue(TelescopeImageStyle.POINT_SOURCE_DISPLAY_GAIN <= 3.0)
        // 天体的大小与亮度无关（不能按 intensity 放大）
        assertEquals(body, TelescopeImageStyle.displayRadiusM(normalized, field, isBody = true, intensity = 0.0), 1e-12)
    }

    @Test
    fun `最小可见半径是视场半径的固定比例`() {
        // 口径来自目镜 0.35 mm / 18 mm；支架屏必须同比例，否则同一颗暗星两块屏上大小不同。
        // 最暗星再乘 MIN_STAR_SIZE_FACTOR（2026-12-03 的尺寸谱）。
        assertEquals(0.35 / 18.0, TelescopeImageStyle.MIN_VISIBLE_RADIUS_RATIO, 5e-4)
        val eyeField = 0.018
        val panelField = com.spacetraveler.telescope.TelescopePanelLayout.fieldRadiusM()
        val eye = TelescopeImageStyle.displayRadiusM(0.0, eyeField, isBody = false, intensity = 0.0)
        val panel = TelescopeImageStyle.displayRadiusM(0.0, panelField, isBody = false, intensity = 0.0)
        assertEquals(0.00035 * TelescopeImageStyle.MIN_STAR_SIZE_FACTOR, eye, 1e-6)
        assertEquals(TelescopeImageStyle.MIN_VISIBLE_RADIUS_RATIO * TelescopeImageStyle.MIN_STAR_SIZE_FACTOR * panelField, panel, 1e-12)
        // 极小 / 非法半径都要落到同一个下限，不能返回 0（0 会被光栅化漏掉）
        assertEquals(eye, TelescopeImageStyle.displayRadiusM(-5.0, eyeField, isBody = false, intensity = 0.0), 1e-12)
        assertEquals(eye, TelescopeImageStyle.displayRadiusM(Double.NaN, eyeField, isBody = false, intensity = 0.0), 1e-12)
        assertEquals(0.0, TelescopeImageStyle.displayRadiusM(0.01, 0.0, isBody = false, intensity = 0.5), 0.0)
    }
}
