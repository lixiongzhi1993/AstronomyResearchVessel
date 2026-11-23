package com.spacetraveler.porthole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 「圆面没接管」日志的**去重键**：只取原因串里括号前的类别。
 *
 * 回归对象是 BUG-0183：原因串里带逐帧变的夹角 / 半角数值，按整串去重时等于每帧一条，
 * 5 s 内 537 行把 logcat 环缓冲冲掉，连"接管过"的那一行都留不下来。
 */
class SkyDiscSkipLogCategoryTest {

    @Test
    fun `括号里的逐帧数字不参与去重`() {
        val first = "注视锥外（最近窗法线夹角=47.0° 天体半角=0.03°）"
        val second = "注视锥外（最近窗法线夹角=46.2° 天体半角=0.03°）"
        // 修前口径（整串比较）必然判"不同" —— 这条断言保证"红→绿"是真的发生了。
        assertNotEquals(first, second)
        assertEquals(discSkipLogCategory(first), discSkipLogCategory(second))
        assertEquals("注视锥外", discSkipLogCategory(first))
    }

    @Test
    fun `类别不同时仍然各打一行`() {
        val outOfCone = "注视锥外（最近窗法线夹角=47.0° 天体半角=0.03°）"
        val tooSmall = "角径过小（半角=0.80° < 1.20°，该由 impostor 画）"
        assertNotEquals(discSkipLogCategory(outOfCone), discSkipLogCategory(tooSmall))
    }

    @Test
    fun `没有括号的原因串原样比较`() {
        assertEquals("T2 窗面接管", discSkipLogCategory("T2 窗面接管"))
        assertEquals("T3 地形接管", discSkipLogCategory("T3 地形接管"))
        assertEquals("宇宙世界根未建", discSkipLogCategory("宇宙世界根未建"))
    }

    @Test
    fun `多个括号只取第一个之前的类别（半角过小这类原因里有两个括号）`() {
        val reason = "角径过小（半角=0.80° < 1.20°（T0→T1 边界），该由 impostor 画）"
        assertEquals("角径过小", discSkipLogCategory(reason))
    }
}
