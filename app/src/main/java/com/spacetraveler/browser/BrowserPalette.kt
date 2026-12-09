package com.spacetraveler.browser

import com.spacetraveler.design.ContrastMath

/**
 * 浏览器界面的**配色权威**（纯数值，不依赖任何 Compose / Android 类型）。
 *
 * ## 为什么单独一份，而不是复用 `TabletColors`
 *
 * 用户 2026-12-07 需求第 6 条原话：「当前浏览器应该采用如图所示的底色，而不是暗蓝色」。
 * 平板外壳是深色玻璃面板（贴在 3D 场景的暗背上），浏览器窗口却是一块**浮在真实房间里的
 * 平面屏**——深底会让它读成一整块发光的板子，暖白纸感才符合"网页/文档"的心理模型。
 *
 * 两套语义不同的底色强行共用一套 token，只会得到"两边都不对"：
 * 平板那边变浅会失去玻璃感，浏览器这边被拉深又回到用户明确否掉的样子。
 *
 * ## 拿色值之前先看对比度
 *
 * 判据在 [BrowserPaletteTest]（正文 ≥ 7:1、次要 / 提示 ≥ 4.5:1、白字压强调色 ≥ 4.5:1），
 * 算法在 `design/ContrastMath`。改色值先跑那个测试，不要凭肉眼判断"看起来够黑"。
 *
 * 单位与坐标系都不涉及：这里只有颜色。
 */
object BrowserPalette {

    /** 纸感底色（暖白，略偏米黄）：浏览器窗口与首页的主背景。 */
    const val PAPER: Int = 0xF6F4EE

    /** 卡片 / 工具栏的纯白：比纸底亮一档，靠亮度差分层，不靠描边。 */
    const val SURFACE: Int = 0xFFFFFF

    /** 下沉区（标签行、输入框底、悬停态）：比纸底暗一档。 */
    const val SUNKEN: Int = 0xEFEBE2

    /** 正文墨色。 */
    const val INK: Int = 0x1F2124

    /** 次要文字（副标题、说明）。 */
    const val INK_SECONDARY: Int = 0x54585E

    /** 三级文字（提示、占位、网址）。与纸底对比度 5.2:1，不要为了"更淡"再往下调。 */
    const val INK_TERTIARY: Int = 0x63676D

    /** 分隔线：几乎只能感觉到的一条。 */
    const val DIVIDER: Int = 0xE4DFD4

    /**
     * 强调色（主操作、选中标签、链接）。
     *
     * `#2D67F5` 而不是更亮的 `#2F6BFF`：后者压白字的对比度只有 4.499（差 0.001 就没过 AA），
     * 在空间屏的降对比画面里会读起来发虚。这个值压白字 4.81:1。
     */
    const val ACCENT: Int = 0x2D67F5

    /** 压住强调色的文字（白）。 */
    const val ON_ACCENT: Int = 0xFFFFFF

    /** 需要注意（不能接管 / 加载失败但不致命）。 */
    const val WARNING: Int = 0xB4690E

    /** 危险（删除、播放失败）。 */
    const val DANGER: Int = 0xC0392B

    /** 纸底与某个前景色的对比度（问卷用；判据写在测试里）。 */
    fun contrastWithPaper(foreground: Int): Double = ContrastMath.contrastRatio(foreground, PAPER)
}
