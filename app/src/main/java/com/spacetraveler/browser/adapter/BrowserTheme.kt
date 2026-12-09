package com.spacetraveler.browser.adapter

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spacetraveler.browser.BrowserPalette
import com.spacetraveler.design.ContrastMath

/**
 * 浏览器窗口的**Compose 侧设计语言**：把 [BrowserPalette] 的数值变成 `Color`，
 * 再把尺寸 / 字号集中到一处。
 *
 * ## 版式（2026-12-07 重构）
 *
 * ```
 * ┌──────────────────────────────────────────────────────────┐
 * │ [←][→][⟳][⌂]   [ 地址 / 搜索                    ] [前往] │ 工具栏 64dp（白）
 * ├──────────────────────────────────────────────────────────┤
 * │ [流媒体播放] [站点A] [站点B] [＋]                         │ 标签行 52dp（纸底）
 * ├──────────────────────────────────────────────────────────┤
 * │                     内容区                                │
 * └──────────────────────────────────────────────────────────┘
 * ```
 *
 * 三层用**亮度递进**分层（白工具栏 → 纸底标签行 → 纸底内容），
 * 不加投影、不加描边：空间屏上的阴影在真实房间光环境里会变成一坨灰，
 * 而参考图里本来就是平面化的干净设计。
 *
 * ## 尺寸为什么是这个数量级
 *
 * 窗口默认 1280×800 dp。这块面在离眼 1.75 m 处约 1.0 m 宽，
 * 64 dp 工具栏 ≈ 5 cm，与"一米宽屏幕上的常规工具栏"比例一致（对照手机 56 dp）。
 *
 * @see com.spacetraveler.browser.BrowserPalette 色值与非 Compose 的对比度工具
 */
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
    val toolbarHeight = 64.dp

    /** 标签行高度。 */
    val tabStripHeight = 52.dp

    /** 加载进度条高度（出现 / 消失不改变布局）。 */
    val progressHeight = 2.dp

    /** 内容区左右留白。 */
    val contentPaddingH = 28.dp

    /** 内容区上下留白。 */
    val contentPaddingV = 22.dp

    /** 控件高度（按钮 / 输入框）。 */
    val controlHeight = 40.dp

    /** 控件圆角。 */
    val controlCorner = 10.dp

    /** 标签胶囊圆角（高度的一半）。 */
    val chipCorner = 20.dp

    /** 卡片圆角。 */
    val cardCorner = 14.dp

    /** 页面大标题。 */
    val titlePage = 30.sp

    /** 区块标题。 */
    val titleSection = 15.sp

    /** 正文。 */
    val body = 16.sp

    /** 次要说明。 */
    val caption = 13.sp

    /** 按钮文字。 */
    val buttonLabel = 15.sp

    /** 把 24 位 RGB 变成不透明的 Compose `Color`。 */
    private fun color(rgb: Int): Color =
        Color(
            red = ContrastMath.red(rgb),
            green = ContrastMath.green(rgb),
            blue = ContrastMath.blue(rgb),
            alpha = 255,
        )
}
