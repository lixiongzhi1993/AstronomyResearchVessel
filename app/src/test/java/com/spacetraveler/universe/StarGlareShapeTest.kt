package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.glareIntensityAt
import com.spacetraveler.universe.adapter.streakIntensityAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星点晕圈贴图曲线与亮度映射的自检。
 *
 * 这些是"装到模拟器才看得出来"的形状问题（硬边方块、暗星消失）的数值前置条件，
 * 放在单测里可以先卡住一半：曲线不单调、边缘不为零、亮度映射跨度不对，
 * 都不必等到看截图。
 */
class StarGlareShapeTest {

    @Test
    fun `中心强度为 1`() {
        assertEquals(1f, glareIntensityAt(0f), 0.02f)
    }

    @Test
    fun `边界归零`() {
        assertEquals(0f, glareIntensityAt(1f), 0f)
        assertEquals(0f, glareIntensityAt(1.5f), 0f)
    }

    @Test
    fun `从中心到边界单调不增`() {
        var previous = glareIntensityAt(0f)
        var radius = 0f
        while (radius < 1f) {
            radius += 0.01f
            val current = glareIntensityAt(radius)
            assertTrue(
                "半径 $radius 处强度上升了：$previous -> $current",
                current <= previous + 1e-4f,
            )
            previous = current
        }
    }

    @Test
    fun `半程处的能量低于中心的一成`() {
        // 若这条不成立，晕圈会像一个均匀圆盘而不是光晕
        assertTrue(glareIntensityAt(0.5f) < 0.1f)
    }
}

/**
 * 星尘拖尾贴图形状的自检。
 *
 * 与星点晕圈的区别只有一条关键的：**沿长度方向是均匀的**，
 * 所以这里只验横跨宽度方向的曲线（中间 1、两侧 0、单调）。
 */
class StarDustStreakShapeTest {

    @Test
    fun `中心线强度为 1`() {
        assertEquals(1f, streakIntensityAt(0.5f), 1e-4f)
    }

    @Test
    fun `两侧边缘归零`() {
        assertEquals(0f, streakIntensityAt(0f), 1e-4f)
        assertEquals(0f, streakIntensityAt(1f), 1e-4f)
        // 越界按 clamp，不应出现负值或跳变
        assertEquals(0f, streakIntensityAt(-0.5f), 1e-4f)
        assertEquals(0f, streakIntensityAt(1.5f), 1e-4f)
    }

    @Test
    fun `从中心线到边缘单调不增`() {
        var previous = streakIntensityAt(0.5f)
        var offset = 0f
        while (offset < 0.5f) {
            offset += 0.01f
            val current = streakIntensityAt(0.5f + offset)
            assertTrue("偏移 $offset 处强度上升了：$previous -> $current", current <= previous + 1e-4f)
            previous = current
        }
    }

    @Test
    fun `大部分宽度都足够亮 拖尾不会被掐成亮点`() {
        // 晕圈曲线在半径 0.5 处已掉到 0.1 以下；拖尾贴图必须是"宽平台"，
        // 否则 0.18 m 长的四边形看起来还是只有一个亮点
        assertTrue("半宽处应仍有 0.4 以上，实际 ${streakIntensityAt(0.75f)}", streakIntensityAt(0.75f) > 0.4f)
    }
}
