package com.spacetraveler.browser

import com.spacetraveler.design.ContrastMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器配色的**对比度回归锁**。
 *
 * 判据来自 WCAG 2.1 AA / AAA：
 * - 正文（`INK`）与纸底 ≥ 7:1（AAA 正文）；
 * - 次要 / 提示文字与纸底 ≥ 4.5:1（AA 正文）；
 * - 白字压强调色 ≥ 4.5:1（按钮文字）。
 *
 * 这些数不是"好看"的问题：空间屏离眼 1.75 m、透过光学模组看到的是**降对比**的画面，
 * 灰字在纸底上会直接读不出来。改色值先跑这个测试。
 */
class BrowserPaletteTest {

    @Test
    fun 正文与纸底的对比度达到三A标准() {
        val ratio = BrowserPalette.contrastWithPaper(BrowserPalette.INK)
        assertTrue("正文对比度 $ratio 应 ≥ 7.0", ratio >= 7.0)
    }

    @Test
    fun 次要文字与纸底的对比度达到双A标准() {
        val ratio = BrowserPalette.contrastWithPaper(BrowserPalette.INK_SECONDARY)
        assertTrue("次要文字对比度 $ratio 应 ≥ 4.5", ratio >= 4.5)
    }

    @Test
    fun 三级提示文字与纸底的对比度仍然可读() {
        val ratio = BrowserPalette.contrastWithPaper(BrowserPalette.INK_TERTIARY)
        assertTrue("三级文字对比度 $ratio 应 ≥ 4.5", ratio >= 4.5)
    }

    @Test
    fun 强调色上的白字达到双A标准() {
        val ratio = ContrastMath.contrastRatio(BrowserPalette.ON_ACCENT, BrowserPalette.ACCENT)
        assertTrue("白字压强调色对比度 $ratio 应 ≥ 4.5", ratio >= 4.5)
    }

    @Test
    fun 纸底确实比暗蓝底亮得多() {
        // 用户明确否掉的旧底色（`TabletColors.appBackground = 0x10151F`）作为反例：
        // 如果哪天有人把浏览器底色改回深色，这条会失败。
        val paper = ContrastMath.relativeLuminance(BrowserPalette.PAPER)
        val oldDark = ContrastMath.relativeLuminance(0x10151F)
        assertTrue("纸底亮度 $paper 应远高于旧暗蓝底 $oldDark", paper > 0.7 && oldDark < 0.02)
    }

    @Test
    fun 对比度与顺序无关且同色为一() {
        val forward = ContrastMath.contrastRatio(BrowserPalette.INK, BrowserPalette.PAPER)
        val backward = ContrastMath.contrastRatio(BrowserPalette.PAPER, BrowserPalette.INK)
        assertEquals(forward, backward, 1e-9)
        assertEquals(1.0, ContrastMath.contrastRatio(0x123456, 0x123456), 1e-9)
    }
}
