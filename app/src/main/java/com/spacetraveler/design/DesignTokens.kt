package com.spacetraveler.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 平板设计语言的颜色（token）。
 *
 * ## 为什么在 `design/` 而不是 `tablet/`
 *
 * 这套颜色同时被两处使用：**平板外壳**（主屏、导航）和**平板上运行的应用页面**
 * （`window/pages` 的舷窗编辑器）。放在 `tablet/` 下会让应用页面反向依赖平板模块，
 * 形成 `window ⇄ tablet` 循环；放在中立的 `design/` 后，两边都只单向依赖它。
 * 加第三个应用时同样只依赖这里，不需要认识平板外壳。
 *
 * 参考 iOS 深色模式的分层做法：**背景最暗、分组卡片稍亮、控件再亮一档**，
 * 靠亮度差表达层级，不靠描边。
 *
 * 为什么不直接用 `PicoTheme` 的颜色：那套是平台给 2D 窗口用的浅色主题，
 * 这面板贴在 3D 场景里的深色背板上，浅底会把它变成一块发光的板子。
 */
object TabletColors {

    /** 主屏壁纸顶部：偏蓝的深夜色。 */
    val wallpaperTop = Color(0xFF0B1526)

    /** 主屏壁纸底部：接近黑，和舱内的暗部接上。 */
    val wallpaperBottom = Color(0xFF05070C)

    /** 壁纸中景的淡蓝雾（主屏大标题后面那层光）。 */
    val wallpaperGlow = Color(0xFF1B3B6B)

    /** 应用页底色：比壁纸亮一档，形成"从主屏走进应用"的层。 */
    val appBackground = Color(0xFF10151F)

    /** 分组卡片底色。 */
    val surface = Color(0xFF1A2130)

    /** 卡片里被选中/强调的块。 */
    val surfaceElevated = Color(0xFF232C3D)

    /** 卡片上按下去的瞬时色（比 surfaceElevated 再亮一点）。 */
    val surfacePressed = Color(0xFF2C3749)

    /** 发丝线：分隔行用，几乎只能感觉到。 */
    val hairline = Color(0x1FFFFFFF)

    /** 卡片外描边（用于在暗底上勾出轮廓）。 */
    val cardStroke = Color(0x14FFFFFF)

    /** 主要文字。 */
    val textPrimary = Color(0xFFF3F6FB)

    /** 次要文字（行右侧的当前值、说明）。 */
    val textSecondary = Color(0xFF9AA5B8)

    /** 三级文字（占位、页脚）。 */
    val textTertiary = Color(0xFF68748A)

    /** 系统蓝：主要动作、选中态。 */
    val accent = Color(0xFF0A84FF)

    /** 强调色按下去的那一档。 */
    val accentPressed = Color(0xFF0868CC)

    /** 成功 / 已就绪。 */
    val success = Color(0xFF32D74B)

    /** 需要注意（待确定、未吸附）。 */
    val warning = Color(0xFFFF9F0A)

    /** 危险动作（取消保存）。 */
    val danger = Color(0xFFFF453A)

    /** 编辑中的舷窗（与渲染层青色的语义一致）。 */
    val stateEditing = Color(0xFF4FD1E0)

    /** 已图形确定、等待融合。 */
    val stateConfirmed = Color(0xFFFFC14D)

    /** 真实舷窗。 */
    val stateReal = Color(0xFF32D74B)

    /** 窗内星空的底色（预览用）。 */
    val spaceInside = Color(0xFF0A1626)
}

/**
 * 平板界面的尺寸与字号。
 *
 * 统一放在这里，避免每个页面各写一套：尺寸一乱就会把内容顶出可视区
 * （这是空间面板最难排查的问题 —— 看不到"滚动条"）。
 *
 * ## 为什么这套数比"手机 / 平板 App 的常规值"小得多
 *
 * 面板的 dp 不是屏幕像素：平台用 `LocalPhysicalLengthConverter` 量到的换算是
 * **1 dp = 0.8 mm**（实测日志 `TABLET: 屏幕物理尺寸 60.8 x 41.6 cm`，即 760 × 520 dp），
 * 而 iPad 上 1 pt ≈ 0.19 mm —— **同样一个数字，在这里物理上是 4.2 倍大**。
 *
 * 还有一层更隐蔽的换算：平台给面板注入的 `LocalDensity` 是 **2.0**，
 * 所以必须先做 [com.spacetraveler.tablet.TabletPanelDensity] 的重置，
 * 这里写的 sp / dp 才真的是"1 dp = 1 面板像素 = 0.8 mm"（见 KB C32）。
 *
 * 面板挂在离玩家 1.10 m 处：
 *
 * | 字号 | 物理高度 | 1.10 m 处张角 | 等价于 iPad（40 cm 观看） |
 * | --- | --- | --- | --- |
 * | 9 sp（说明） | 7.2 mm | 0.37° | 12 pt 说明 |
 * | 11 sp（正文） | 8.8 mm | 0.46° | 17 pt 正文 |
 * | 14 sp（标题） | 11.2 mm | 0.58° | 22 pt 大标题 |
 * | 19 sp（HUD 数字） | 15.2 mm | 0.79° | 30 pt 巨标题 |
 *
 * 上一版是 12 / 15 / 17 / 26 sp，**整体偏大 1.35–1.5 倍**（说明文字用成了 iPad 的正文，
 * 正文用成了标题），同屏信息量只有 iPad 横屏的约 55% —— 这是"显示内容太少"的量化原因。
 *
 * **改这里的数之前先看这张表**：所有值都是按"1.10 m 观看"折算过的，
 * 顺手调大 2 sp 就等于把 iPad 的正文放大 15%。
 *
 * 触摸目标不受影响：36 dp = **28.8 mm**（iPad 的 44 pt 只有 8.4 mm），仍然远大于手指。
 */
object TabletMetrics {

    /** 页面左右留白。 */
    val pagePadding = 13.dp

    /** 分组卡片圆角。 */
    val cardCorner = 10.dp

    /** 分组卡片内左右留白（卡片里的文字从这条线上起）。 */
    val cardPadding = 11.dp

    /** 一行设置项的高度（36 dp = 28.8 mm，仍是手指的 3 倍宽）。 */
    val rowHeight = 36.dp

    /** 两行文字的行高度（例如画质档位行：标题 + 一句代价说明）。 */
    val rowTallHeight = 48.dp

    /** 按钮高度。 */
    val buttonHeight = 36.dp

    /** 按钮圆角。 */
    val buttonCorner = 8.dp

    /**
     * 主屏图标网格的列数。
     *
     * 6 列：面板宽 760 dp、左右各 13 dp 留白、列间距 9 dp 时，单格约 115 dp，
     * 图标 42 dp 居中后两侧各留 36 dp —— 与 iPad 横屏（5 列 × 110 pt）的密度同档，
     * 但图标相对格子更小，桌面才不会读成"应用列表"。
     */
    const val homeGridColumns = 6

    /**
     * 主屏图标边长。
     *
     * 42 dp = 33.6 mm：格子 115 dp 时图标占 36%，是"桌面图标"的比例。
     * 上一版的 56 dp 在 4.2 倍的 dp 上相当于 22 cm 见方的图标 —— 看着像一块大瓷砖。
     */
    val iconSize = 42.dp

    /** 应用图标圆角：连续圆角约等于边长的 25%（42 dp × 0.25 ≈ 10 dp）。 */
    val iconCorner = 10.dp

    /** 图标与下方名字的间距。 */
    val iconLabelGap = 4.dp

    /** 主屏图标之间的横向间距（列间距）。 */
    val iconCellGap = 9.dp

    /** 主屏图标之间的纵向间距（行间距）。 */
    val homeRowGap = 10.dp

    /** 顶部状态条高度。 */
    val statusBarHeight = 14.dp

    /** 顶部返回栏高度。 */
    val navBarHeight = 36.dp

    /** 页面标题字号。 */
    val titlePage = 14.sp

    /** 行标题（正文）。 */
    val rowTitle = 11.sp

    /** 行右侧的当前值。 */
    val rowValue = 10.sp

    /** 说明 / 页脚（比正文小一档，不是"再小一点的正文"）。 */
    val caption = 9.sp

    /** 按钮文字。 */
    val buttonLabel = 11.sp

    /** 应用图标下的名字。 */
    val iconLabel = 9.sp

    /** 状态条文字（装饰性的身份信息，与说明同档）。 */
    val statusBar = 9.sp

    /** 图标角标（数字很小，再大就会盖住图标）。 */
    val badgeText = 7.sp

    /** 导航栏的「›」箭头。 */
    val navChevron = 12.sp

    /** 导航栏的「‹」返回符号（比文字大一号才好点中）。 */
    val navBackGlyph = 15.sp

    /**
     * HUD 主读数（速度）。
     *
     * 19 sp = 15.2 mm：HUD 是驾驶台上唯一"扫一眼就要读到"的数字，
     * 允许比标题大两档；再大就会挤掉同一行的档位与航程。
     */
    val displayNumeric = 19.sp
}
