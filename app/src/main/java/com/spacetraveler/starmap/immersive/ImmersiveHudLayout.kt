package com.spacetraveler.starmap.immersive

/**
 * 立方体外 HUD 的**归一化版式**：贴图 UV 上的可点区域（2026-12-04 需求第 9、10 条）。
 *
 * ## 为什么版式必须放在领域层
 *
 * 同一块面板有三处消费者：
 *
 * | 消费者 | 需要什么 |
 * | --- | --- |
 * | 光栅化（`ImmersiveChartTextures.renderHud`） | 把按钮框 / 标签 / 键盘画在哪几个像素 |
 * | 命中判定（[ImmersiveHudPointer]） | 指向点落在哪个按钮 / 键 / 结果行的 UV 区间 |
 * | 悬停高光（实体层） | 命中区域的矩形 |
 *
 * 三边各写一套坐标，就会出现"看着在按钮上、点下去没反应"——这类错位很难靠截图发现。
 * 所以版式只在这里定义一次。
 *
 * ## 坐标系
 *
 * - `u` 向右、`v` 向上，原点在面板**左下角**；`(0,0)` = 左下角，`(1,1)` = 右上角。
 * - 与 `unitQuad()` 的 UV 一致：贴图第 0 行（顶部）是 `v = 1`。
 * - 面板物理尺寸见 `ImmersiveHud.PANEL_WIDTH_M` / `PANEL_HEIGHT_M`（约 0.28 m × 0.19 m，
 *   为 2026-12-04 用户要求"缩小为当前尺寸的 2/3"）。
 */
object ImmersiveHudLayout {

    /** 贴图宽（像素）。 */
    const val TEXTURE_WIDTH_PX: Int = 768

    /** 贴图高（像素）。 */
    const val TEXTURE_HEIGHT_PX: Int = 512

    /** 左右留白（像素）。 */
    private const val PADDING_PX: Double = 22.0

    /** 按钮高度（像素）。 */
    private const val BUTTON_HEIGHT_PX: Double = 62.0

    /** 按钮之间的横向间隔（像素）。 */
    private const val BUTTON_GAP_PX: Double = 20.0

    /** 标签页文字左边（像素）。 */
    private const val TAB_ANCHOR_0_PX: Double = 22.0

    /** 第二个标签页左边（像素）。 */
    private const val TAB_ANCHOR_1_PX: Double = 150.0

    /** 第三个标签页左边（像素）。 */
    private const val TAB_ANCHOR_2_PX: Double = 278.0

    /** 标签页可点区域的上 / 下边界（像素，从顶部算）。 */
    private const val TAB_HIT_TOP_PX: Double = 8.0
    private const val TAB_HIT_BOTTOM_PX: Double = 60.0

    /** 三个标签页可点区域的右边界（像素）。 */
    private const val TAB_HIT_SPLIT_1_PX: Double = 146.0
    private const val TAB_HIT_SPLIT_2_PX: Double = 274.0
    private const val TAB_HIT_RIGHT_PX: Double = 402.0

    /** 键盘行（从顶部算的行号 → 字符）。 */
    private val KEY_ROWS: List<String> = listOf(
        "ABCDEFGHIJ",
        "KLMNOPQRST",
        "UVWXYZ0123",
        "456789",
    )

    /** 键盘网格的像素范围（从顶部算）。 */
    private const val KEYBOARD_TOP_PX: Double = 122.0
    private const val KEYBOARD_BOTTOM_PX: Double = 412.0

    /** 搜索页查询行的下边界（像素，从顶部算）：键盘与结果列表都从这里往下排。 */
    private const val SEARCH_LIST_TOP_PX: Double = 122.0

    /** 搜索页最多列出多少条结果。 */
    const val SEARCH_RESULT_ROWS: Int = 5

    /** 搜索页结果行高（像素）。 */
    private const val SEARCH_RESULT_ROW_PX: Double = 54.0

    /** 平移面板在 STAR MAP SETTINGS 页里的位置（像素，从顶部算）。 */
    private const val PAN_PAD_TOP_PX: Double = 118.0
    private const val PAN_PAD_BOTTOM_PX: Double = 402.0
    private const val PAN_PAD_LEFT_PX: Double = 44.0
    private const val PAN_PAD_RIGHT_PX: Double = 330.0

    /** 缩放滑块（像素）：竖条，右侧。 */
    private const val ZOOM_TRACK_LEFT_PX: Double = 512.0
    private const val ZOOM_TRACK_RIGHT_PX: Double = 566.0
    private const val ZOOM_TRACK_TOP_PX: Double = 128.0
    private const val ZOOM_TRACK_BOTTOM_PX: Double = 406.0

    /**
     * 一块矩形（归一化 UV）。
     *
     * @param minU 左边界（0–1）
     * @param minV 下边界（0–1）
     * @param maxU 右边界（0–1）
     * @param maxV 上边界（0–1）
     */
    data class Rect(
        val minU: Double,
        val minV: Double,
        val maxU: Double,
        val maxV: Double,
    ) {

        /** 宽（UV）。 */
        val width: Double get() = maxU - minU

        /** 高（UV）。 */
        val height: Double get() = maxV - minV

        /** 中心 u（UV）。 */
        val centerU: Double get() = (minU + maxU) * 0.5

        /** 中心 v（UV）。 */
        val centerV: Double get() = (minV + maxV) * 0.5

        /**
         * 某个 UV 点是否落在矩形内（含边界）。
         *
         * @param u 横向 UV
         * @param v 纵向 UV
         */
        fun contains(u: Double, v: Double): Boolean = u >= minU && u <= maxU && v >= minV && v <= maxV
    }

    /** HUD 上可点的一件东西。 */
    sealed interface Target {

        /** 页签：切到另一页。 */
        data class Tab(val tab: ImmersiveHudTab) : Target

        /** 动作按钮。 */
        data class Button(val action: ImmersiveHudAction) : Target

        /** 虚拟键盘的一个字符键。 */
        data class Key(val character: Char) : Target

        /** 搜索结果行右侧的「查看」按钮。 */
        data class Result(val index: Int) : Target
        data class Stop(val index: Int) : Target
        data class RouteButton(val command: RouteCommand) : Target
    }

    /**
     * 一块可点区域。
     *
     * @param rect 归一化 UV 区域
     * @param target 点中后要做什么
     */
    data class Region(val rect: Rect, val target: Target)

    /** 两页标签的文字锚点（UV，左对齐基线用）。 */
    fun tabAnchorsU(): List<Double> = listOf(
        TAB_ANCHOR_0_PX / TEXTURE_WIDTH_PX,
        TAB_ANCHOR_1_PX / TEXTURE_WIDTH_PX,
        TAB_ANCHOR_2_PX / TEXTURE_WIDTH_PX,
    )

    /**
     * 搜索页当前显示"键盘"还是"结果列表"。
     *
     * 同一块面板要放键盘 + 结果 + 字，物理尺寸只有 28×19 cm；分成两态比把字压成 5 px 可读。
     */
    enum class SearchMode {

        /** 输入中：显示虚拟键盘。 */
        KEYBOARD,

        /** 已搜索：显示结果行。 */
        RESULTS,
    }

    /**
     * 命中判定 / 渲染共用的页面上下文。
     *
     * @param mode 搜索页的显示态（其它页忽略）
     * @param resultCount 搜索结果条数（0..[SEARCH_RESULT_ROWS]）
     */
    enum class RouteCommand(val label: String) {
        LOCAL("当前行星系"), PREV("上一页"), NEXT("下一页"), UP("前移"), DOWN("后移"), ACTION("切换动作"),
    }

    data class Context(
        val mode: SearchMode = SearchMode.KEYBOARD,
        val resultCount: Int = 0,
        val firstStop: Int = 0,
        val stopCount: Int = 0,
    )

    /**
     * 某一页的**全部**可点区域：先标签页、后按钮 / 键。
     *
     * @param page 当前页
     * @param context 搜索页状态
     */
    fun regions(page: ImmersiveHudTab, context: Context = Context()): List<Region> =
        tabRegions() + bodyRegions(page, context)

    /**
     * 标签页区域：三个标签各一块。
     *
     * 可点区域做得比文字宽一点（手柄指向抖动 ±2° 在 0.5 m 外就是 ±2 cm）。
     */
    fun tabRegions(): List<Region> {
        val top = 1.0 - TAB_HIT_TOP_PX / TEXTURE_HEIGHT_PX
        val bottom = 1.0 - TAB_HIT_BOTTOM_PX / TEXTURE_HEIGHT_PX
        val rects = listOf(
            Rect(PADDING_PX / TEXTURE_WIDTH_PX, bottom, TAB_HIT_SPLIT_1_PX / TEXTURE_WIDTH_PX, top),
            Rect(TAB_HIT_SPLIT_1_PX / TEXTURE_WIDTH_PX, bottom, TAB_HIT_SPLIT_2_PX / TEXTURE_WIDTH_PX, top),
            Rect(TAB_HIT_SPLIT_2_PX / TEXTURE_WIDTH_PX, bottom, TAB_HIT_RIGHT_PX / TEXTURE_WIDTH_PX, top),
        )
        return ImmersiveHudTab.entries.mapIndexed { index, tab ->
            Region(rect = rects[index], target = Target.Tab(tab))
        }
    }

    /** 某一页正文里的可点区域。 */
    private fun bodyRegions(page: ImmersiveHudTab, context: Context): List<Region> = when (page) {
        ImmersiveHudTab.SETTINGS -> settingsRegions()
        ImmersiveHudTab.ROUTE -> routeRegions(context)
        ImmersiveHudTab.SEARCH -> searchRegions(context)
    }

    // ------------------------------------------------------------ 设定页

    /** 设定页：左上平移面板、右侧缩放滑块、底部两个按钮。 */
    private fun settingsRegions(): List<Region> {
        val result = ArrayList<Region>(8)
        // 平移面板：十字四块
        val left = PAN_PAD_LEFT_PX / TEXTURE_WIDTH_PX
        val right = PAN_PAD_RIGHT_PX / TEXTURE_WIDTH_PX
        val top = 1.0 - PAN_PAD_TOP_PX / TEXTURE_HEIGHT_PX
        val bottom = 1.0 - PAN_PAD_BOTTOM_PX / TEXTURE_HEIGHT_PX
        val centerU = (left + right) * 0.5
        val centerV = (top + bottom) * 0.5
        val quarterWidth = (right - left) * 0.25
        val quarterHeight = (top - bottom) * 0.25
        result += Region(
            Rect(centerU - quarterWidth, centerV + quarterHeight, centerU + quarterWidth, top),
            Target.Button(ImmersiveHudAction.PAN_UP),
        )
        result += Region(
            Rect(centerU - quarterWidth, bottom, centerU + quarterWidth, centerV - quarterHeight),
            Target.Button(ImmersiveHudAction.PAN_DOWN),
        )
        result += Region(
            Rect(left, centerV - quarterHeight, centerU - quarterWidth, centerV + quarterHeight),
            Target.Button(ImmersiveHudAction.PAN_LEFT),
        )
        result += Region(
            Rect(centerU + quarterWidth, centerV - quarterHeight, right, centerV + quarterHeight),
            Target.Button(ImmersiveHudAction.PAN_RIGHT),
        )
        // 缩放滑块：整条轨道一块；命中后按落点高度连续设定缩放
        result += Region(
            Rect(
                ZOOM_TRACK_LEFT_PX / TEXTURE_WIDTH_PX,
                1.0 - ZOOM_TRACK_BOTTOM_PX / TEXTURE_HEIGHT_PX,
                ZOOM_TRACK_RIGHT_PX / TEXTURE_WIDTH_PX,
                1.0 - ZOOM_TRACK_TOP_PX / TEXTURE_HEIGHT_PX,
            ),
            Target.Button(ImmersiveHudAction.ZOOM_SLIDER),
        )
        // 底部按钮
        result += bottomButtons(
            listOf(ImmersiveHudAction.ALIGN_CHART, ImmersiveHudAction.RESET_CHART),
        )
        return result
    }

    /** 航线页：底部两个按钮（清除 / 删除）。 */
    const val ROUTE_ROWS = 5

    fun routeStart(nodes: List<ImmersiveRouteNode>, selected: String?): Int {
        val selectedIndex = nodes.indexOfFirst { it.stop.id == selected }
        val active = nodes.indexOfFirst { it.state == ImmersiveRouteStopState.NEXT }
        return (if (selectedIndex >= 0) selectedIndex else active.coerceAtLeast(0)) / ROUTE_ROWS * ROUTE_ROWS
    }

    fun routeRegions(context: Context): List<Region> = buildList {
        fun addRect(x: Int, y: Int, w: Int, h: Int, target: Target) {
            add(Region(Rect(x / 768.0, 1 - (y + h) / 512.0, (x + w) / 768.0, 1 - y / 512.0), target))
        }
        for (i in 0 until ROUTE_ROWS) {
            val index = context.firstStop + i
            if (index < context.stopCount) addRect(22, 78 + i * 55, 505, 54, Target.Stop(index))
        }
        RouteCommand.entries.forEachIndexed { i, command ->
            addRect(540, 74 + i * 56, 206, 50, Target.RouteButton(command))
        }
        addAll(buttonRegions(ImmersiveHudTab.ROUTE))
    }

    // ------------------------------------------------------------ 搜索页

    /** 搜索页：键盘态是 30 个字符键 + 3 个功能键；结果态是 5 行结果 + 重输。 */
    private fun searchRegions(context: Context): List<Region> {
        if (context.mode == SearchMode.RESULTS) return searchResultRegions(context.resultCount)
        return searchKeyboardRegions()
    }

    private fun searchKeyboardRegions(): List<Region> {
        val result = ArrayList<Region>(40)
        val topPx = KEYBOARD_TOP_PX
        val bottomPx = KEYBOARD_BOTTOM_PX
        val rowCount = KEY_ROWS.size
        val rowHeightPx = (bottomPx - topPx) / rowCount
        for ((rowIndex, row) in KEY_ROWS.withIndex()) {
            val rowTop = topPx + rowIndex * rowHeightPx
            val rowBottom = rowTop + rowHeightPx
            val slot = (TEXTURE_WIDTH_PX - PADDING_PX * 2.0) / 10.0
            for ((columnIndex, character) in row.withIndex()) {
                val leftPx = PADDING_PX + columnIndex * slot
                result += Region(
                    Rect(
                        leftPx / TEXTURE_WIDTH_PX,
                        1.0 - rowBottom / TEXTURE_HEIGHT_PX,
                        (leftPx + slot * 0.92) / TEXTURE_WIDTH_PX,
                        1.0 - rowTop / TEXTURE_HEIGHT_PX,
                    ),
                    Target.Key(character),
                )
            }
        }
        // 末行右侧：退格 / 清空 / 搜索
        val bottomRowTop = topPx + (rowCount - 1) * rowHeightPx
        val bottomRowBottom = bottomPx
        val slot = (TEXTURE_WIDTH_PX - PADDING_PX * 2.0) / 10.0
        val functionKeys = listOf(
            ImmersiveHudAction.SEARCH_BACKSPACE,
            ImmersiveHudAction.SEARCH_CLEAR,
            ImmersiveHudAction.SEARCH_RUN,
        )
        // 末行有 6 个字符键，剩 4 个槽位放三个功能键
        for ((index, action) in functionKeys.withIndex()) {
            val leftPx = PADDING_PX + (6 + index) * slot * 1.06
            result += Region(
                Rect(
                    leftPx / TEXTURE_WIDTH_PX,
                    1.0 - bottomRowBottom / TEXTURE_HEIGHT_PX,
                    (leftPx + slot * 1.0) / TEXTURE_WIDTH_PX,
                    1.0 - bottomRowTop / TEXTURE_HEIGHT_PX,
                ),
                Target.Button(action),
            )
        }
        return result
    }

    private fun searchResultRegions(resultCount: Int): List<Region> {
        val result = ArrayList<Region>(SEARCH_RESULT_ROWS + 4)
        val count = resultCount.coerceIn(0, SEARCH_RESULT_ROWS)
        val rowWidthPx = (TEXTURE_WIDTH_PX - PADDING_PX * 2.0)
        val viewWidthPx = 118.0
        for (index in 0 until count) {
            val rowTop = SEARCH_LIST_TOP_PX + index * SEARCH_RESULT_ROW_PX
            val rowBottom = rowTop + SEARCH_RESULT_ROW_PX
            val leftPx = PADDING_PX + rowWidthPx - viewWidthPx
            result += Region(
                Rect(
                    leftPx / TEXTURE_WIDTH_PX,
                    1.0 - rowBottom / TEXTURE_HEIGHT_PX,
                    (leftPx + viewWidthPx) / TEXTURE_WIDTH_PX,
                    1.0 - rowTop / TEXTURE_HEIGHT_PX,
                ),
                Target.Result(index),
            )
        }
        // 底部：重输 / 再搜
        result += bottomButtons(
            listOf(ImmersiveHudAction.SEARCH_BACK_TO_KEYS, ImmersiveHudAction.SEARCH_RUN),
        )
        return result
    }

    /**
     * 把缩放在 HUD 上的落点高度换算成滑块位置。
     *
     * 轨道顶端（像素 [ZOOM_TRACK_TOP_PX]）= 1（放到最大），底端 = 0（缩到最小）。
     * 点击 / 拖动滑块时按这个值换算倍率，松手后滑块回中但缩放不撤回。
     *
     * @param v 命中点的归一化纵向 UV（0 = 面板底边）
     * @return 0..1 的滑块位置
     */
    fun zoomThumbAt(v: Double): Float {
        val topV = 1.0 - ZOOM_TRACK_TOP_PX / TEXTURE_HEIGHT_PX
        val bottomV = 1.0 - ZOOM_TRACK_BOTTOM_PX / TEXTURE_HEIGHT_PX
        if (topV <= bottomV) return 0.5f
        return ((v - bottomV) / (topV - bottomV)).toFloat().coerceIn(0f, 1f)
    }

    // ------------------------------------------------------------ 公共

    /** 底部等宽横排按钮。 */
    private fun bottomButtons(actions: List<ImmersiveHudAction>): List<Region> {
        if (actions.isEmpty()) return emptyList()
        val width = TEXTURE_WIDTH_PX.toDouble()
        val height = TEXTURE_HEIGHT_PX.toDouble()
        val total = actions.size
        val slot = (width - PADDING_PX * 2.0 - BUTTON_GAP_PX * (total - 1)) / total
        val topPx = height - BUTTON_HEIGHT_PX - PADDING_PX
        val bottomPx = topPx + BUTTON_HEIGHT_PX
        return actions.mapIndexed { index, action ->
            val leftPx = PADDING_PX + index * (slot + BUTTON_GAP_PX)
            Region(
                rect = Rect(
                    minU = leftPx / width,
                    minV = 1.0 - bottomPx / height,
                    maxU = (leftPx + slot) / width,
                    maxV = 1.0 - topPx / height,
                ),
                target = Target.Button(action),
            )
        }
    }

    /**
     * 某一页的固定按钮顺序（与光栅化横排顺序一致；搜索页的键不在此列）。
     *
     * @param page 当前页
     */
    fun actionsOf(page: ImmersiveHudTab): List<ImmersiveHudAction> = when (page) {
        ImmersiveHudTab.SETTINGS -> listOf(
            ImmersiveHudAction.ALIGN_CHART,
            ImmersiveHudAction.RESET_CHART,
        )
        ImmersiveHudTab.ROUTE -> listOf(
            ImmersiveHudAction.CLEAR_ROUTE,
            ImmersiveHudAction.DELETE_WAYPOINT,
        )
        ImmersiveHudTab.SEARCH -> listOf(
            ImmersiveHudAction.SEARCH_BACK_TO_KEYS,
            ImmersiveHudAction.SEARCH_RUN,
        )
    }

    /**
     * 某一页底部按钮的命中区域（与 [actionsOf] 同序）。
     *
     * 光栅化按同一份区域画框，所以"画在哪"与"点得中哪里"不会分叉。
     *
     * @param page 当前页
     */
    fun buttonRegions(page: ImmersiveHudTab): List<Region> = bottomButtons(actionsOf(page))

    /**
     * 按目标反查它的区域（画悬停高光要用）。
     *
     * @param target 命中目标
     * @param context 搜索页状态
     * @return 区域；目标不在任何一页上时返回 `null`
     */
    fun regionOf(target: Target, context: Context = Context()): Rect? {
        for (page in ImmersiveHudTab.entries) {
            regions(page, context).firstOrNull { it.target == target }?.let { return it.rect }
        }
        return null
    }

    /**
     * 键盘字符键的**文字锚点**（光栅化用）：与命中区域同一个矩形，左上角。
     *
     * @return 每个字符 → 区域；渲染层按它把字画进键里
     */
    fun keyRegions(): List<Pair<Char, Rect>> {
        val result = ArrayList<Pair<Char, Rect>>(KEY_ROWS.sumOf { it.length })
        for (region in searchKeyboardRegions()) {
            val target = region.target
            if (target is Target.Key) result += target.character to region.rect
        }
        return result
    }

    /** 键盘行文字（光栅化逐行排版用）。 */
    fun keyRows(): List<String> = KEY_ROWS

    /** 平移面板矩形（光栅化画十字用；命中区域与它同源）。 */
    fun panPadRect(): Rect = Rect(
        PAN_PAD_LEFT_PX / TEXTURE_WIDTH_PX,
        1.0 - PAN_PAD_BOTTOM_PX / TEXTURE_HEIGHT_PX,
        PAN_PAD_RIGHT_PX / TEXTURE_WIDTH_PX,
        1.0 - PAN_PAD_TOP_PX / TEXTURE_HEIGHT_PX,
    )

    /** 缩放滑块轨道矩形（光栅化画槽与滑块用）。 */
    fun zoomTrackRect(): Rect = Rect(
        ZOOM_TRACK_LEFT_PX / TEXTURE_WIDTH_PX,
        1.0 - ZOOM_TRACK_BOTTOM_PX / TEXTURE_HEIGHT_PX,
        ZOOM_TRACK_RIGHT_PX / TEXTURE_WIDTH_PX,
        1.0 - ZOOM_TRACK_TOP_PX / TEXTURE_HEIGHT_PX,
    )

    /** 搜索页结果行的左侧起点（光栅化画名字用）。 */
    fun searchResultRowRect(index: Int): Rect {
        val rowTop = SEARCH_LIST_TOP_PX + index * SEARCH_RESULT_ROW_PX
        val rowBottom = rowTop + SEARCH_RESULT_ROW_PX
        return Rect(
            PADDING_PX / TEXTURE_WIDTH_PX,
            1.0 - rowBottom / TEXTURE_HEIGHT_PX,
            (TEXTURE_WIDTH_PX - PADDING_PX) / TEXTURE_WIDTH_PX,
            1.0 - rowTop / TEXTURE_HEIGHT_PX,
        )
    }

    /** 搜索框（查询行）矩形：光栅化画输入框与光标。 */
    fun searchFieldRect(): Rect = Rect(
        PADDING_PX / TEXTURE_WIDTH_PX,
        1.0 - (SEARCH_LIST_TOP_PX - 12.0) / TEXTURE_HEIGHT_PX,
        (TEXTURE_WIDTH_PX - PADDING_PX) / TEXTURE_WIDTH_PX,
        1.0 - 66.0 / TEXTURE_HEIGHT_PX,
    )
}
