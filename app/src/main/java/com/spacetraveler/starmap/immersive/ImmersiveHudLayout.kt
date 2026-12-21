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
 * | 光栅化（`ImmersiveChartTextures.renderHud`） | 把按钮框 / 标签画在哪几个像素 |
 * | 命中判定（[ImmersiveHudPointer]） | 指向点落在哪个按钮的 UV 区间 |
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

    /** 平移面板在 STAR MAP SETTINGS 页里的位置（像素，从顶部算）。 */
    private const val PAN_PAD_TOP_PX: Double = 118.0
    private const val PAN_PAD_BOTTOM_PX: Double = 402.0
    private const val PAN_PAD_LEFT_PX: Double = 46.0
    private const val PAN_PAD_RIGHT_PX: Double = 330.0

    /** 缩放滑块（像素）：竖条，右侧。 */
    private const val ZOOM_TRACK_LEFT_PX: Double = 512.0
    private const val ZOOM_TRACK_RIGHT_PX: Double = 566.0
    private const val ZOOM_TRACK_TOP_PX: Double = 118.0
    private const val ZOOM_TRACK_BOTTOM_PX: Double = 384.0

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

        enum class Search(val label: String) : Target {
            INPUT("名称或编号"), SUBMIT("搜索"), LOCATE("定位"),
        }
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
    data class Region(val rect: Rect, val target: Target) {
        fun contains(u: Double, v: Double): Boolean {
            if (!rect.contains(u, v)) return false
            if ((target as? Target.Button)?.action != ImmersiveHudAction.PAN_PAD) return true
            val x = (u - rect.centerU) * 2 / rect.width
            val y = (v - rect.centerV) * 2 / rect.height
            return x * x + y * y <= 1.0
        }
    }

    /** 三页标签的文字锚点（UV，左对齐基线用）。 */
    fun tabAnchorsU(): List<Double> = listOf(
        TAB_ANCHOR_0_PX / TEXTURE_WIDTH_PX,
        TAB_ANCHOR_1_PX / TEXTURE_WIDTH_PX,
        TAB_ANCHOR_2_PX / TEXTURE_WIDTH_PX,
    )

    enum class RouteCommand(val label: String) {
        LOCAL("当前行星系"), PREV("上一页"), NEXT("下一页"), UP("前移"), DOWN("后移"), ACTION("切换动作"),
    }

    data class Context(
        val firstStop: Int = 0,
        val stopCount: Int = 0,
        val resultCount: Int = 0,
    )

    /**
     * 某一页的**全部**可点区域：先标签页、后按钮。
     *
     * @param page 当前页
     * @param context 航线页状态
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
        ImmersiveHudTab.SEARCH -> searchRegions(context.resultCount)
    }

    const val INPUT_WIDTH_PX = 430
    const val INPUT_HEIGHT_PX = 64
    val inputRect = Rect(22.0 / TEXTURE_WIDTH_PX, 1.0 - (72 + INPUT_HEIGHT_PX).toDouble() / TEXTURE_HEIGHT_PX,
        (22.0 + INPUT_WIDTH_PX) / TEXTURE_WIDTH_PX, 1 - 72.0 / TEXTURE_HEIGHT_PX)

    /** 与平板相同的搜索栏。最多十条，超过五条时排两列，保留整行捏合面积。 */
    fun searchRegions(count: Int): List<Region> = buildList {
        fun addRect(x: Int, y: Int, w: Int, h: Int, target: Target) {
            add(Region(Rect(x / 768.0, 1 - (y + h) / 512.0, (x + w) / 768.0, 1 - y / 512.0), target))
        }
        add(Region(inputRect, Target.Search.INPUT))
        addRect(466, 72, 134, 64, Target.Search.SUBMIT)
        addRect(614, 72, 132, 64, Target.Search.LOCATE)
        val width = if (count > 5) 355 else 724
        for (index in 0 until minOf(count, 10)) {
            addRect(22 + 369 * (index / 5), 148 + 58 * (index % 5), width, 56, Target.Result(index))
        }
    }

    // ------------------------------------------------------------ 设定页

    /** 设定页：左上平移面板、右侧缩放滑块、底部两个按钮。 */
    private fun settingsRegions(): List<Region> = listOf(
        Region(panPadRect(), Target.Button(ImmersiveHudAction.PAN_PAD)),
        Region(zoomTrackRect(), Target.Button(ImmersiveHudAction.ZOOM_SLIDER)),
    ) + buttonRegions(ImmersiveHudTab.SETTINGS)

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
     * 某一页的固定按钮顺序（与光栅化横排顺序一致）。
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
        ImmersiveHudTab.SEARCH -> emptyList()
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
     * @param context 航线页状态
     * @return 区域；目标不在任何一页上时返回 `null`
     */
    fun regionOf(target: Target, context: Context = Context()): Rect? {
        for (page in ImmersiveHudTab.entries) {
            regions(page, context).firstOrNull { it.target == target }?.let { return it.rect }
        }
        return null
    }

    /** 轮盘的外接正方形，圆盘外的四角不接收按下。 */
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
}
