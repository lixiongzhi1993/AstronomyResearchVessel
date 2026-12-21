package com.spacetraveler.hud

import com.spacetraveler.navigation.HudPlanetRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 面板排版（行 / 滑块 / 行星区）与命中判定的单测。
 *
 * ## 这条测试锁的是什么
 *
 * 画在贴图上的行与判注视的行必须是**同一组数**。错了不会崩，只会
 * "看着第 2 行、锁到的却是第 3 颗"—— 这类错误只能靠几何断言拦下来。
 * 所以这里逐条守住：
 * 1. 5 行基础读数 + 1 条滑块带 + 3 行行星区，**全部落在贴图内**且互不重叠；
 * 2. 每块区域的中点判给正确的目标；
 * 3. 滑块位置与方位角互逆（拖动与画拇指共用同一对函数）。
 */
class HudPanelLayoutTest {

    /** 三行行星，用于验证"行号 → 目标 id"的映射。 */
    private val planets =
        listOf(
            HudPlanetRow("p1", "岩石行星 I", "轨道 0.42 AU", locked = true),
            HudPlanetRow("p2", "气巨 II", "轨道 1.10 AU", locked = false),
            HudPlanetRow("p3", "冰巨 III", "轨道 2.30 AU", locked = false),
        )

    @Test
    fun `五个基础读数行连续且互不重叠`() {
        var previousBottom = 0f
        for (index in 0 until HudPanelSpec.BASE_ROW_COUNT) {
            val rect = HudPanelLayout.baseRowRect(index)
            assertTrue("行 $index 的左边界应是 0", rect.u0 == 0f)
            assertTrue("行 $index 的右边界应是 1", rect.u1 == 1f)
            assertTrue("行 $index 必须在贴图内（v0=${rect.v0}）", rect.v0 >= 0f && rect.v0 <= 1f)
            assertTrue("行 $index 必须在贴图内（v1=${rect.v1}）", rect.v1 >= 0f && rect.v1 <= 1f)
            assertTrue("行 $index 不得与上一行重叠", rect.v0 >= previousBottom - 1e-6f)
            previousBottom = rect.v1
        }
    }

    @Test
    fun `滑块带落在基础行与行星区之间`() {
        val lastRowBottom = HudPanelLayout.baseRowRect(HudPanelSpec.BASE_ROW_COUNT - 1).v1
        val slider = HudPanelLayout.sliderRect()
        val firstPlanetTop = HudPanelLayout.planetRowRect(0).v0
        assertTrue("滑块必须在最后一行之下（$lastRowBottom vs ${slider.v0}）", slider.v0 >= lastRowBottom - 1e-6f)
        assertTrue("第一行行星必须在滑块之下（${slider.v1} vs $firstPlanetTop）", firstPlanetTop >= slider.v1 - 1e-6f)
        assertTrue("滑块左右必须在内容区内", slider.u1 > slider.u0 && slider.u1 <= 1f)
    }

    @Test
    fun `三行行星区全部落在贴图内`() {
        var previousBottom = 0f
        for (index in 0 until HudPanelSpec.MAX_PLANET_ROWS) {
            val rect = HudPanelLayout.planetRowRect(index)
            assertTrue("行星行 $index 的下边界不能超出贴图（${rect.v1}）", rect.v1 <= 1f)
            assertTrue("行星行 $index 不得重叠", rect.v0 >= previousBottom - 1e-6f)
            previousBottom = rect.v1
        }
    }

    @Test
    fun `每块区域的中点判给正确的目标`() {
        for (index in 0 until HudPanelSpec.BASE_ROW_COUNT) {
            val rect = HudPanelLayout.baseRowRect(index)
            val hit = HudPanelLayout.hitTest(HudPanelPoint(0.5f, (rect.v0 + rect.v1) / 2f), planets)
            assertEquals("第 ${index + 1} 行中点应判给读数行 $index", HudHit.BaseRow(index), hit)
        }
        val slider = HudPanelLayout.sliderRect()
        val sliderHit = HudPanelLayout.hitTest(HudPanelPoint((slider.u0 + slider.u1) / 2f, (slider.v0 + slider.v1) / 2f), planets)
        assertTrue("滑块中点应判给滑块", sliderHit is HudHit.Slider)
        assertEquals("滑块中点应正好是一半", 0.5f, (sliderHit as HudHit.Slider).fraction, 1e-3f)

        for (index in planets.indices) {
            val rect = HudPanelLayout.planetRowRect(index)
            val hit = HudPanelLayout.hitTest(HudPanelPoint(0.5f, (rect.v0 + rect.v1) / 2f), planets)
            assertEquals(
                "第 ${index + 1} 行行星必须带上目标 id",
                HudHit.PlanetRow(index = index, targetId = planets[index].id),
                hit,
            )
        }
    }

    @Test
    fun `整行都可命中而不只是文字那一列`() {
        val rect = HudPanelLayout.baseRowRect(0)
        val v = (rect.v0 + rect.v1) / 2f
        assertEquals(HudHit.BaseRow(0), HudPanelLayout.hitTest(HudPanelPoint(0.02f, v), planets))
        assertEquals(HudHit.BaseRow(0), HudPanelLayout.hitTest(HudPanelPoint(0.98f, v), planets))
    }

    @Test
    fun `没画出那么多行星行时下方不再命中`() {
        val rect = HudPanelLayout.planetRowRect(2)
        val v = (rect.v0 + rect.v1) / 2f
        assertNull(
            "只画了 1 行行星时，第 3 行位置不该命中任何东西",
            HudPanelLayout.hitTest(HudPanelPoint(0.5f, v), planets.take(1)),
        )
        assertNotNull("画了 3 行时第 3 行必须能命中", HudPanelLayout.hitTest(HudPanelPoint(0.5f, v), planets))
    }

    @Test
    fun `空白处不命中`() {
        // 最后一行行星的下边界是 574/576，贴图最底部那 2 px 不属于任何行
        assertNull("贴图最底部不该命中", HudPanelLayout.hitTest(HudPanelPoint(0.5f, 0.999f), planets))
        // 贴图外
        assertNull("面板外不命中", HudPanelLayout.hitTest(HudPanelPoint(1.5f, 0.5f), planets))
    }

    @Test
    fun `滑块位置在轨道两端被钳住`() {
        val rect = HudPanelLayout.sliderRect()
        assertEquals(0f, HudPanelLayout.sliderFractionAt(rect.u0 - 0.2f), 1e-6f)
        assertEquals(1f, HudPanelLayout.sliderFractionAt(rect.u1 + 0.2f), 1e-6f)
    }

    @Test
    fun `滑块的左右两端就是方位角的上下限`() {
        assertEquals(
            HudPanelSpec.AZIMUTH_MIN_DEGREES,
            HudPanelSpec.azimuthOfFraction(HudPanelLayout.sliderFractionAt(HudPanelLayout.sliderRect().u0)),
            1e-3f,
        )
        assertEquals(
            HudPanelSpec.AZIMUTH_MAX_DEGREES,
            HudPanelSpec.azimuthOfFraction(HudPanelLayout.sliderFractionAt(HudPanelLayout.sliderRect().u1)),
            1e-3f,
        )
    }
}
