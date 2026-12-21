package com.spacetraveler.hud

/**
 * 航线链上一个点的种类（hud-1 第 5–7 行）。
 *
 * 表现与三维星图同一套语义（用户 2026-12-03："航线链条显示规则与星图航线表现形式相同"）：
 *
 * | 种类 | 画法 |
 * | --- | --- |
 * | [SHIP] | 飞船标志（星图上同一个标志的简化版：实心三角 + 短尾） |
 * | [NEXT] | 当前锁定的下一个导航点：**空心圆环** |
 * | [AHEAD] | 后续航点：**实心绿点** |
 * | [PASSED] | 已抵达 / 已跳过的航点：**暗淡灰点** |
 */
enum class HudRouteStopKind {

    /** 飞船当前位置（不是航点，占一个格位）。 */
    SHIP,

    /** 当前锁定的下一个航点（空心圆环）。 */
    NEXT,

    /** 后续航点（实心绿点）。 */
    AHEAD,

    /** 已经过 / 已跳过的航点（暗淡灰点）。 */
    PASSED,
}

/**
 * 航线链上的一个格位。
 *
 * @param kind 画法
 * @param waypointIndex 对应草稿下标（0 起）；[HudRouteStopKind.SHIP] 时等于"当前站下标"
 *   （= 已完成数，便于日志核对"飞船标志走到第几格"）
 * @param name 天体标签（第 8 行航点信息用；飞船格位为空串）
 */
data class HudRouteStop(
    val kind: HudRouteStopKind,
    val waypointIndex: Int,
    val name: String,
)

/**
 * hud-1 要画的航线链（已排好序、已截窗）。
 *
 * @param stops 从"窗口最左"到"窗口最右"的格位（含飞船标志），最多
 *   [HudRouteChainLayout.VISIBLE_SLOT_COUNT] 个
 * @param windowStart 窗口第一个格位在**整条链**里的序号（日志判读用）
 * @param totalSlots 整条链的格位数（航点数 + 1 个飞船标志）
 */
data class HudRouteChain(
    val stops: List<HudRouteStop>,
    val windowStart: Int,
    val totalSlots: Int,
) {

    /** 一行式读法（`hud status` 判读用）：`▶飞船 → ◯第3站 → ●第4站 …`。 */
    fun readout(): String =
        stops.joinToString(" ") { stop ->
            when (stop.kind) {
                HudRouteStopKind.SHIP -> "▶飞船"
                HudRouteStopKind.NEXT -> "◯${stop.name}"
                HudRouteStopKind.AHEAD -> "●${stop.name}"
                HudRouteStopKind.PASSED -> "○${stop.name}"
            }
        }
}

/**
 * 由航点名字 + 执行游标拼一条航线链（纯函数，可单测）。
 *
 * ## 为什么飞船标志要单独占一格
 *
 * 用户原话："第一个点与星图上飞船标志相同，虚线连接向当前锁定的下一个导航点，
 * 锁定的导航点使用空心圆环表示"。飞船与"下一个航点"必须是两个不同的格位，
 * 否则"虚线连向"就没有起点。而"每抵达一个航点，飞船标志前移一个位置，
 * 目标锁定光圈同样前移一位"也正好对应 `shipSlot == currentIndex` 这一定义。
 *
 * ## `finished` 的语义
 *
 * 航线全部跑完（抵达最后一个航点）⇒ 调用方要传 `finished = true`，本函数返回 `null`：
 * 用户明确要求"航线全部跑完抵达最后一个航点时，航线清除"。
 *
 * @param waypointNames 航点天体标签（草稿顺序）
 * @param currentIndex 当前正在飞的航点下标（0 起）；没有在跑时用 `-1`
 * @param skippedWaypointIndices 已跳过的航点下标
 * @param finished 是否已走完全程（`true` ⇒ 不显示航线）
 * @return 航线链；没有航点 / 已走完 / `currentIndex < 0` 时 `null`
 */
fun hudRouteChainOf(
    waypointNames: List<String>,
    currentIndex: Int,
    skippedWaypointIndices: Set<Int> = emptySet(),
    finished: Boolean = false,
): HudRouteChain? {
    if (finished || waypointNames.isEmpty() || currentIndex < 0) return null
    val shipSlot = currentIndex.coerceIn(0, waypointNames.size)
    val totalSlots = waypointNames.size + 1
    val windowStart =
        (shipSlot - HudRouteChainLayout.SHIP_LOOK_BACK_SLOTS)
            .coerceIn(0, (totalSlots - HudRouteChainLayout.VISIBLE_SLOT_COUNT).coerceAtLeast(0))
    val stops = ArrayList<HudRouteStop>(HudRouteChainLayout.VISIBLE_SLOT_COUNT)
    for (slot in windowStart until minOf(windowStart + HudRouteChainLayout.VISIBLE_SLOT_COUNT, totalSlots)) {
        if (slot == shipSlot) {
            stops.add(HudRouteStop(HudRouteStopKind.SHIP, waypointIndex = currentIndex, name = ""))
            continue
        }
        // 飞船格之后的第一个航点 = 当前锁定的下一个航点（空心圆环）；
        // 其余按"在飞船之前还是之后"分已过 / 后续。
        val waypointIndex = if (slot < shipSlot) slot else slot - 1
        val kind =
            when {
                waypointIndex == currentIndex -> HudRouteStopKind.NEXT
                waypointIndex < currentIndex || waypointIndex in skippedWaypointIndices ->
                    HudRouteStopKind.PASSED
                else -> HudRouteStopKind.AHEAD
            }
        stops.add(HudRouteStop(kind, waypointIndex, waypointNames.getOrElse(waypointIndex) { "?" }))
    }
    return HudRouteChain(stops = stops, windowStart = windowStart, totalSlots = totalSlots)
}

/**
 * 航线链在 panel 上的**蛇形格位布局**（归一化坐标，像素排版与命中判定共用这一份）。
 *
 * ## 换行规则（用户原话）
 *
 * > "航点排列第 5 行从左往右，第 6 行从右往左，第 7 行从左往右，如此就近连接回环"
 *
 * 于是第 2 行（面板第 6 行）的第一格在**右端**，正好在上一行最后一格的正下方 ——
 * 折线是"垂直向下 + 反向"的公交车式蛇形，不会出现一条横跨整屏的回扫线。
 *
 * ## 为什么窗口最多 15 格
 *
 * 3 行 × 5 格。超过 15 个航点时按"飞船附近"截窗（见 [hudRouteChainOf] 的 windowStart），
 * 不在屏上的航点不画 —— 画的格位必须与命中判定的格位是同一份数。
 */
object HudRouteChainLayout {

    /** 每行最多几个点。 */
    const val POINTS_PER_ROW = 5

    /** 航线占几行（第 5/6/7 行，0 起 = 4..6）。 */
    const val ROW_COUNT = 3

    /** 一屏最多几个格位（含飞船标志）。 */
    const val VISIBLE_SLOT_COUNT = POINTS_PER_ROW * ROW_COUNT

    /** 航线第一行在面板里的行号（0 起）= 第 5 行。 */
    const val FIRST_ROW = 4

    /** 航线左侧留白（归一化）：留出竖条与一点呼吸位。 */
    private const val CONTENT_LEFT_U = 0.075f

    /** 航线右侧留白（归一化）。 */
    private const val CONTENT_RIGHT_U = 0.925f

    /** 飞船标志默认停在窗口第几格（前面留几个已过航点）。 */
    const val SHIP_LOOK_BACK_SLOTS = 2

    /**
     * 第 [slotInWindow] 个格位的中心（归一化）。
     *
     * @param slotInWindow 窗口内序号（0 起）
     * @return 归一化点；越界时返回 `null`
     */
    fun pointOf(slotInWindow: Int): HudPanelPoint? {
        if (slotInWindow !in 0 until VISIBLE_SLOT_COUNT) return null
        val row = slotInWindow / POINTS_PER_ROW
        val columnInRow = slotInWindow % POINTS_PER_ROW
        // 奇数行反向：第 6 行从右往左
        val column = if (row % 2 == 0) columnInRow else POINTS_PER_ROW - 1 - columnInRow
        val u = CONTENT_LEFT_U + (CONTENT_RIGHT_U - CONTENT_LEFT_U) * column / (POINTS_PER_ROW - 1)
        val centerPx = HudDeckLayout.rowTopPx(FIRST_ROW + row) + HudDeckLayout.ROW_HEIGHT_PX / 2f
        return HudPanelPoint(u = u, v = centerPx / HudDeckLayout.textureHeightPx)
    }

    /** 一格的最大半径（归一化，横向）：画点与命中容差都用它。 */
    const val POINT_RADIUS_U = 0.032f

    /** 一格的最大半径（归一化，纵向）；贴图比例 640:512，纵向要按宽高比放大。 */
    const val POINT_RADIUS_V = 0.040f

    /**
     * 落点命中的格位（窗口内序号）。
     *
     * 命中半径取"格位间距的一半"以内的一圈：`u` 方向相邻约 0.21，
     * 取 0.06 既不会点到隔壁，也容得下 1–2° 的头动误差。
     *
     * @param point 归一化落点
     * @param slotCount 本帧实际画出的格位数（1..[VISIBLE_SLOT_COUNT]）
     * @return 窗口内序号；没落在任何格位上 → `null`
     */
    fun slotAt(point: HudPanelPoint, slotCount: Int): Int? {
        val limit = slotCount.coerceIn(0, VISIBLE_SLOT_COUNT)
        for (slot in 0 until limit) {
            val center = pointOf(slot) ?: continue
            if (kotlin.math.abs(point.u - center.u) <= HIT_HALF_WIDTH_U &&
                kotlin.math.abs(point.v - center.v) <= HIT_HALF_HEIGHT_V
            ) {
                return slot
            }
        }
        return null
    }

    /** 命中半宽（归一化）：约 0.06 u ≈ 38 px，足够区分 5 个点。 */
    private const val HIT_HALF_WIDTH_U = 0.06f

    /** 命中半高（归一化）：约 0.055 v ≈ 28 px，比行高的一半略小。 */
    private const val HIT_HALF_HEIGHT_V = 0.055f
}
