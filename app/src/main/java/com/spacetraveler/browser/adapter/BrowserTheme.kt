package com.spacetraveler.browser.adapter

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spacetraveler.browser.BrowserPalette
import com.spacetraveler.design.ContrastMath

object BrowserTheme {

    /** 纸感底色：窗口主背景。 */
    val paper = color(BrowserPalette.PAPER)

    /** 纯白：工具栏、卡片。 */
    val surface = color(BrowserPalette.SURFACE)

    /** 下沉一档：标签行、输入框底、列表行悬停。 */
    val sunken = color(BrowserPalette.SUNKEN)

    /** 正文墨色。 */
    val ink = color(BrowserPalette.INK)

    /** 次要文字。 */
    val inkSecondary = color(BrowserPalette.INK_SECONDARY)

    /** 三级文字（提示 / 地址）。 */
    val inkTertiary = color(BrowserPalette.INK_TERTIARY)

    /** 分隔线。 */
    val divider = color(BrowserPalette.DIVIDER)

    /** 强调色。 */
    val accent = color(BrowserPalette.ACCENT)

    /** 压强调色的文字。 */
    val onAccent = color(BrowserPalette.ON_ACCENT)

    /** 需要注意。 */
    val warning = color(BrowserPalette.WARNING)

    /** 危险 / 失败。 */
    val danger = color(BrowserPalette.DANGER)

    /** 工具栏高度。 */
    val toolbarHeight = 76.dp

    /** 标签行高度。 */
    val tabStripHeight = 52.dp

    /** 加载进度条高度（出现 / 消失不改变布局）。 */
    val progressHeight = 2.dp

    /** 内容区左右留白。 */
    val contentPaddingH = 28.dp

    /** 内容区上下留白。 */
    val contentPaddingV = 22.dp

    /** 控件高度（按钮 / 输入框）。 */
    val controlHeight = 48.dp

    /** 控件圆角。 */
    val controlCorner = 10.dp

    /** 标签胶囊圆角（高度的一半）。 */
    val chipCorner = 20.dp

    /** 卡片圆角。 */
    val cardCorner = 14.dp

    /** 页面大标题。 */
    val titlePage = 30.sp

    /** 区块标题。 */
    val titleSection = 16.sp

    /** 正文。 */
    val body = 16.sp

    /** 次要说明。 */
    val caption = 16.sp

    /** 按钮文字。 */
    val buttonLabel = 16.sp

    /** 把 24 位 RGB 变成不透明的 Compose `Color`。 */
    private fun color(rgb: Int): Color =
        Color(
            red = ContrastMath.red(rgb),
            green = ContrastMath.green(rgb),
            blue = ContrastMath.blue(rgb),
            alpha = 255,
        )
}
