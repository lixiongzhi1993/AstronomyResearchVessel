package com.spacetraveler.hud

/**
 * 四面板**单块面板内部**的排版几何（像素 → 归一化）。
 *
 * ## 与 [HudPanelLayout] 的关系
 *
 * [HudPanelLayout] 是旧单面板（640×576，5 行读数 + 滑块 + 行星区）的排版；
 * 本类是四面板时代的排版（640×512，标题 + 最多 [MAX_LINE_COUNT] 行）。
 * 两套**不共用像素常量**：旧面板高度不同，硬套会让行高对不上。
 *
 * ## 为什么是 8 行（2026-12-03 起）
 *
 * hud-1 要放「当前位置（2 行）/ 瞄准目标（2 行）/ 航线链（3 行）/ 航点信息（1 行）」，
 * 正好 8 行；hud-3 只用到前 2 行，其余留空；hud-2 / hud-4 是图形页，行只当网格用。
 * 四屏统一 8 行网格，切换内容时版面不会跳。
 *
 * ## 为什么行位置只有这一份
 *
 * 光栅化按像素画行、注视按归一化判行。两地各写一份"第 2 行在哪个 y"，
 * 就会出现"看着第 2 行、锁到的却是第 1 颗"——这类错在画面上完全看不出来。
 * 所以 [HudDeckRasterizer] 与这里的命中判定都从本对象取数。
 *
 * ## 像素原点
 *
 * 左上角为 (0, 0)，y 向下增长（与 `android.graphics.Bitmap` 一致）。
 * 归一化后 `v = 0` 是上边缘、`v = 1` 是下边缘（与 [HudPanelPoint] 同一约定）。
 */
object HudDeckLayout {

    /** 贴图高（像素）。 */
    private const val HEIGHT_PX = HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX.toFloat()

    /** 内容左边界（像素）：左侧竖条画在它左边 14 px。 */
    const val CONTENT_LEFT_PX = 26f

    /** 右侧留白（像素）。 */
    const val PANEL_RIGHT_PADDING_PX = 24f

    /** 标签列宽（像素）：两字标签 + 间隙。 */
    const val LABEL_COLUMN_PX = 78f

    /** 标题基线（像素）。 */
    const val TITLE_BASELINE_PX = 36f

    /** 标题下分隔线的 y（像素）。 */
    const val RULE_Y_PX = 46f

    /** 第一行的顶边（像素）。 */
    const val ROWS_TOP_PX = 50f

    /**
     * 行高（像素）。
     *
     * `50 + 8 × 57 = 506`，贴图 512 还剩 6 px 底边 —— 8 行刚好放满。
     * 改行数必须同时改 [HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX]，否则最后一行会被裁掉。
     */
    const val ROW_HEIGHT_PX = 57f

    /** 一块面板最多几行读数。多出来的内容不会画（也不会被命中）。 */
    const val MAX_LINE_COUNT = 8

    /**
     * 第 [index] 行的矩形（归一化，**整行宽**）。
     *
     * 整行宽而不是只有文字：玩家不会去分辨"这行字占哪几列"，
     * 按字框判定会让命中率明显下降（头动注视误差约 1–2°）。
     *
     * @param index 行号（0 起）
     * @return 归一化矩形；越界时返回空矩形（不命中任何点）
     */
    fun lineRect(index: Int): HudPanelRect {
        if (index < 0 || index >= MAX_LINE_COUNT) return EMPTY
        val top = ROWS_TOP_PX + index * ROW_HEIGHT_PX
        return HudPanelRect(
            u0 = 0f,
            v0 = top / HEIGHT_PX,
            u1 = 1f,
            v1 = (top + ROW_HEIGHT_PX) / HEIGHT_PX,
        )
    }

    /**
     * 落点在第几行。
     *
     * @param point 面板内的归一化落点
     * @return 行号（0..[MAX_LINE_COUNT]−1）；落在标题区 / 分隔线 / 底部留白时 `null`
     */
    fun lineIndexAt(point: HudPanelPoint): Int? {
        for (index in 0 until MAX_LINE_COUNT) {
            if (lineRect(index).contains(point)) return index
        }
        return null
    }

    /** 一行在贴图上的像素顶部（光栅化用；与 [lineRect] 同一份常量）。 */
    fun rowTopPx(index: Int): Float = ROWS_TOP_PX + index * ROW_HEIGHT_PX

    /** 贴图高度（像素）。 */
    val textureHeightPx: Float
        get() = HEIGHT_PX

    /** 空矩形：越界下标返回它，`contains` 恒为 false。 */
    private val EMPTY = HudPanelRect(u0 = 0f, v0 = 0f, u1 = -1f, v1 = -1f)
}
