package com.spacetraveler.universe

import com.spacetraveler.universe.AsteroidBelt
import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.adapter.ORBIT_LINE_HALF_WIDTH_DEG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `AsteroidBelt` / `AsteroidBelts` 的**主带规格锁**（阶段 2.4 小行星带）。
 *
 * 主带是太阳系的 authored 数据（2.1–3.3 AU），生成系统不产带。这里锁住四件事：
 * 带圈半径的均分、径向密度的软边、只映射到太阳系、以及线宽不越出"锁定线"判据。
 */
class AsteroidBeltTest {

    @Test
    fun `主带内外缘与圈数`() {
        val belt = AsteroidBelts.MAIN_BELT
        assertEquals(2.1, belt.innerAu, 1e-9)
        assertEquals(3.3, belt.outerAu, 1e-9)
        assertEquals(24, belt.ringCount)
        assertEquals("圈数决定半径条数", 24, belt.radii.size)
        assertEquals("第一圈贴内缘", 2.1, belt.radii.first(), 1e-9)
        assertEquals("最后一圈贴外缘", 3.3, belt.radii.last(), 1e-9)
        // 均分：相邻圈距恒定
        val spacing = belt.radii[1] - belt.radii[0]
        for (i in 1 until belt.radii.size) {
            assertEquals("圈距必须均分（第 $i 圈）", spacing, belt.radii[i] - belt.radii[i - 1], 1e-9)
        }
    }

    @Test
    fun `径向密度软边且中间恒为 1`() {
        val belt = AsteroidBelts.MAIN_BELT
        // 外缘硬界外是 0（渐隐区内平滑上升，不是阶跃）
        assertEquals("带外无尘埃", 0.0, belt.densityOf(1.5), 0.0)
        assertEquals("带内缘之下是 0", 0.0, belt.densityOf(2.1), 0.0)
        // 渐隐区内部严格单调上升（软边，不是硬阶跃）
        val fadeInner = AsteroidBelt.EDGE_FADE_AU
        assertTrue(
            "内缘渐隐区应单调上升",
            belt.densityOf(2.1 + fadeInner * 0.25) < belt.densityOf(2.1 + fadeInner * 0.75),
        )
        // 中间（离开两缘渐隐区）恒为 1
        assertEquals("带心密度满", 1.0, belt.densityOf(2.6), 1e-9)
        assertEquals("带心密度满", 1.0, belt.densityOf(2.2 + fadeInner), 1e-9)
        // 外缘渐隐区单调下降（半径越大密度越低）、外缘硬界之外是 0
        val outerNear = belt.densityOf(3.3 - fadeInner * 0.75) // 3.1875，靠内、密度高
        val outerFar = belt.densityOf(3.3 - fadeInner * 0.25) // 3.2625，靠外、密度低
        assertTrue("外缘渐隐区应单调下降", outerNear > outerFar)
        assertEquals("外缘之外无尘埃", 0.0, belt.densityOf(3.3), 0.0)
    }

    @Test
    fun `只有太阳系有主带`() {
        assertNotNull(AsteroidBelts.beltOf(SolarSystem.ID))
        assertNull("生成系统不产带", AsteroidBelts.beltOf("Whirlpool-S1"))
        assertNull("随机 id 不产带", AsteroidBelts.beltOf("cluster:abc-S7"))
    }

    @Test
    fun `带圈线宽不越出锁定线判据`() {
        // 渲染层用"半宽 > 轨道线半宽"判锁定线（showOrbitRings 的 lockedCount）。
        // 带圈一旦更宽就会被误判成"锁定"，导致样式翻转日志失真。
        assertTrue(
            "带圈半宽必须 ≤ 轨道线半宽（实际 ${AsteroidBelts.MAIN_BELT.halfWidthDegrees}）",
            AsteroidBelts.MAIN_BELT.halfWidthDegrees <= ORBIT_LINE_HALF_WIDTH_DEG,
        )
    }
}
