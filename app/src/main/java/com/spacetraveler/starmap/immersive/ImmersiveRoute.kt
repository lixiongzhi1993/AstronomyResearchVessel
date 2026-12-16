package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3

/**
 * 沉浸星图「航线编辑」页的**数据模型**（2026-12-03 负责人需求第 7、9 条）。
 *
 * ## 与飞行域的分工
 *
 * 本类只回答"这一站画成什么颜色 / 能不能删 / 飞船在哪个位置"，
 * **不**发起跃迁、**不**改飞行会话。真正的航线执行仍在 `autopilot` / `warp`；
 * 星图是只读镜像（与旧星图的 `StarMapFlightFeed` 同一条纪律）。
 *
 * ## 站点的四种状态
 *
 * | 状态 | 含义 | 画法（渲染层） |
 * | --- | --- | --- |
 * | [ImmersiveRouteStopState.VISITED] | 已经飞过 | 灰色 |
 * | [ImmersiveRouteStopState.CURRENT] | 飞船当前位置 | 飞船标志 |
 * | [ImmersiveRouteStopState.NEXT] | 下一个目标 | 绿色圆圈（跃迁期间红色） |
 * | [ImmersiveRouteStopState.PENDING] | 后续待前往 | 绿色光点 |
 *
 * @param id 航点 id
 * @param tier 航点层级（信息页第一行）
 * @param name 航点名称
 * @param coordinatesLabel 具体坐标（信息页第二行）
 * @param positionM 航点在星图里的位置（立方体本地坐标，米）；航线图排版另算
 */
data class ImmersiveRouteStop(
    val id: String,
    val tier: ImmersiveTier,
    val name: String,
    val coordinatesLabel: String,
    val positionM: Vec3 = Vec3.ZERO,
    val visible: Boolean = true,
    val canLand: Boolean = false,
)

/** 航线站点的显示状态。 */
enum class ImmersiveRouteStopState {

    /** 已经飞过：灰色。 */
    VISITED,

    /** 飞船当前位置：画飞船标志。 */
    CURRENT,

    /** 下一个目标：绿色圆圈；跃迁期间红色。 */
    NEXT,

    /** 后续待前往：绿色光点。 */
    PENDING,
}

/**
 * 一条航线（不可变）。
 *
 * @param stops 航点（按飞行顺序）
 * @param currentIndex 飞船当前所在站的序号；`-1` = 还没到第一站（飞船在起点）
 * @param inTransit 是否正在飞向 [nextIndex]（跃迁 / 巡航途中）
 */
data class ImmersiveRoute(
    val stops: List<ImmersiveRouteStop> = emptyList(),
    val currentIndex: Int = START_INDEX,
    val inTransit: Boolean = false,
) {

    /** 下一站的序号；`null` = 没有下一站（空航线或已到终点）。 */
    val nextIndex: Int?
        get() {
            if (stops.isEmpty()) return null
            val candidate = currentIndex + 1
            return candidate.takeIf { it in stops.indices }
        }

    /** 是否正在导航飞行（需求第 7 条：飞行期间玩家不能操作星图）。 */
    val isNavigating: Boolean get() = inTransit

    /** 航线是否为空。 */
    val isEmpty: Boolean get() = stops.isEmpty()

    /** id → 序号；找不到返回 `-1`。 */
    fun indexOf(id: String): Int = stops.indexOfFirst { it.id == id }

    /** 序号 → 站点；越界返回 `null`。 */
    fun stopAt(index: Int): ImmersiveRouteStop? = stops.getOrNull(index)

    /**
     * 某一站的显示状态；越界返回 `null`。
     *
     * 起点（`currentIndex = -1`）把第 0 站当作下一站，后面的都是待前往。
     */
    fun stateOf(index: Int): ImmersiveRouteStopState? {
        val stop = stops.getOrNull(index) ?: return null
        // 用 stop 只为越界检查；状态只看序号
        if (index < currentIndex) return ImmersiveRouteStopState.VISITED
        if (index == currentIndex) return ImmersiveRouteStopState.CURRENT
        if (index == nextIndex) return ImmersiveRouteStopState.NEXT
        return ImmersiveRouteStopState.PENDING
    }

    /**
     * 这一站是不是**正在跃迁的目标**（需求第 9 条：飞船标志、目标圈、中间虚线都变红）。
     *
     * @param index 站序号
     */
    fun isTransitTarget(index: Int): Boolean = inTransit && index == nextIndex

    /**
     * 这一站现在能不能删（需求第 9 条）。
     *
     * 正在跃迁时**目标站不能删**（"正在跃迁的航点无法删除，需要先退出跃迁"）；
     * 其它站（含已经飞过的、当前所在站）可以删 —— 删当前站会结束这一段跃迁。
     *
     * @param index 站序号
     */
    fun canDelete(index: Int): Boolean {
        if (index !in stops.indices) return false
        if (!inTransit) return true
        return index != nextIndex
    }

    /**
     * 删除一站，并把前后站点重新连起来（需求第 9 条）。
     *
     * 不可删的站原样返回（`this`），调用方据此把按钮保持置灰。
     * 删除后如果航线空了，游标回到 [START_INDEX]、退出跃迁。
     *
     * @param index 要删除的站序号
     */
    fun delete(index: Int): ImmersiveRoute {
        if (!canDelete(index)) return this
        val remaining = stops.filterIndexed { position, _ -> position != index }
        if (remaining.isEmpty()) return ImmersiveRoute()
        val nextCurrent = when {
            index < currentIndex -> currentIndex - 1
            index == currentIndex -> (currentIndex - 1).coerceAtLeast(START_INDEX)
            else -> currentIndex
        }
        return ImmersiveRoute(
            stops = remaining,
            currentIndex = nextCurrent,
            // 删掉的若是目标站，canDelete 已挡住；删当前站会结束这一段跃迁
            inTransit = inTransit && index != currentIndex,
        )
    }

    /** 在航线末尾追加一个航点（创建航点确认时用）。 */
    fun append(stop: ImmersiveRouteStop): ImmersiveRoute = copy(stops = stops + stop)

    /** 清空航线并停止跃迁（需求第 9 条「清除航线」）。 */
    fun cleared(): ImmersiveRoute = ImmersiveRoute()

    /** 推进到下一站（抵达时由组合根写入；不做时间推进）。 */
    fun arrivedAt(index: Int): ImmersiveRoute {
        if (index !in stops.indices) return this
        return copy(currentIndex = index, inTransit = false)
    }

    /** 开始飞向下一站。 */
    fun beginTransit(): ImmersiveRoute =
        if (nextIndex == null) this else copy(inTransit = true)

    /** 结束跃迁（失败 / 取消时保留站点）。 */
    fun endTransit(): ImmersiveRoute = if (inTransit) copy(inTransit = false) else this

    companion object {

        /** 飞船还没到第一站时的游标值。 */
        const val START_INDEX: Int = -1

        /** 由一组航点建立航线：飞船在起点，尚未起飞。 */
        fun of(stops: List<ImmersiveRouteStop>): ImmersiveRoute = ImmersiveRoute(stops = stops)
    }
}

/**
 * 航线图上的一条虚线（相邻两站之间）。
 *
 * @param fromIndex 起点站序号
 * @param toIndex 终点站序号
 * @param fromM 起点（面板本地坐标，米）
 * @param toM 终点（面板本地坐标，米）
 * @param inTransit 这一段是否正是跃迁中的那一段（红色）
 */
data class ImmersiveRouteSegment(
    val fromIndex: Int,
    val toIndex: Int,
    val fromM: ImmersiveRoutePointM,
    val toM: ImmersiveRoutePointM,
    val inTransit: Boolean,
)

/**
 * 航线图上的一个站点。
 *
 * @param stop 站点数据
 * @param pointM 面板本地坐标（米；x 向右、y 向上，原点在面板中心）
 * @param state 显示状态
 * @param transitTarget 是否是跃迁目标（红色圆圈）
 * @param selectable 能否被点选（删除航点用）
 */
data class ImmersiveRouteNode(
    val stop: ImmersiveRouteStop,
    val pointM: ImmersiveRoutePointM,
    val state: ImmersiveRouteStopState,
    val transitTarget: Boolean,
    val selectable: Boolean,
)

/** 面板本地二维坐标（米）。 */
data class ImmersiveRoutePointM(val xM: Double, val yM: Double)

/**
 * 「航线编辑」页的**弓形连线排版**（需求第 9 条）。
 *
 * ## "弓"字形状怎么落地
 *
 * 站点按飞行顺序蛇形排：第 0 站在左、第 1 站在右、第 2 站回到左……
 * 相邻两站的连线因此左右折返，读起来就是公交站牌那种折线；纵向始终向下推进。
 * 这是**示意排版**，不是地理投影 —— 航点的真实位置在 [ImmersiveRouteStop.positionM]，
 * 需要地理关系时看它。
 *
 * @param nodes 站点（按顺序）
 * @param segments 相邻站点的连线
 * @param shipPointM 飞船标志当前位置（起点在首站上方；途中在两点之间）
 * @param startPointM 航线起点（首站上方一行）
 * @param startSegmentInTransit 起点 → 首站那一段是否在跃迁中（红色）。
 *   站点之间的段落看 [ImmersiveRouteSegment.inTransit]；这一段没有"上一站"，单独标记。
 */
data class ImmersiveRouteDiagram(
    val nodes: List<ImmersiveRouteNode>,
    val segments: List<ImmersiveRouteSegment>,
    val shipPointM: ImmersiveRoutePointM,
    val startPointM: ImmersiveRoutePointM,
    val startSegmentInTransit: Boolean = false,
) {

    companion object {

        /** 空航线：没有节点，飞船在原点。 */
        val EMPTY: ImmersiveRouteDiagram = ImmersiveRouteDiagram(
            nodes = emptyList(),
            segments = emptyList(),
            shipPointM = ImmersiveRoutePointM(0.0, 0.0),
            startPointM = ImmersiveRoutePointM(0.0, 0.0),
            startSegmentInTransit = false,
        )
    }
}

/**
 * 航线图的排版器（纯函数）。
 *
 * @param widthM 左右两列之间的横向跨度（米），默认 0.12 m
 * @param rowHeightM 每站之间的纵向间距（米），默认 0.045 m
 */
object ImmersiveRouteLayout {

    /** 面板里两列的半宽（米）：0.06 m，面板 0.5 m 宽时两侧留足文字空间。 */
    const val DEFAULT_HALF_WIDTH_M: Double = 0.06

    /** 相邻站点的纵向间距（米）：0.045 m 在 0.34 m 高的面板里能放 6–7 站。 */
    const val DEFAULT_ROW_HEIGHT_M: Double = 0.045

    /**
     * 排版一条航线。
     *
     * @param route 航线
     * @param halfWidthM 两列的半宽（米）
     * @param rowHeightM 相邻站点的纵向间距（米）
     * @param transitFraction 跃迁进度（0–1）：飞船标志在当前段上的位置；非跃迁时忽略
     */
    fun layout(
        route: ImmersiveRoute,
        halfWidthM: Double = DEFAULT_HALF_WIDTH_M,
        rowHeightM: Double = DEFAULT_ROW_HEIGHT_M,
        transitFraction: Double = 0.5,
    ): ImmersiveRouteDiagram {
        if (route.stops.isEmpty()) return ImmersiveRouteDiagram.EMPTY
        val nodes = route.stops.mapIndexed { index, stop ->
            ImmersiveRouteNode(
                stop = stop,
                pointM = pointOf(index, halfWidthM, rowHeightM),
                state = route.stateOf(index) ?: ImmersiveRouteStopState.PENDING,
                transitTarget = route.isTransitTarget(index),
                selectable = route.canDelete(index),
            )
        }
        val segments = (0 until nodes.lastIndex).map { index ->
            ImmersiveRouteSegment(
                fromIndex = index,
                toIndex = index + 1,
                fromM = nodes[index].pointM,
                toM = nodes[index + 1].pointM,
                inTransit = route.inTransit && index == route.currentIndex,
            )
        }
        val startPoint = ImmersiveRoutePointM(0.0, rowHeightM)
        val shipPoint = shipPointOf(route, nodes, startPoint, transitFraction)
        return ImmersiveRouteDiagram(
            nodes = nodes,
            segments = segments,
            shipPointM = shipPoint,
            startPointM = startPoint,
            startSegmentInTransit = route.inTransit && route.currentIndex == ImmersiveRoute.START_INDEX,
        )
    }

    /** 第 [index] 站的蛇形位置。 */
    private fun pointOf(index: Int, halfWidthM: Double, rowHeightM: Double): ImmersiveRoutePointM {
        val x = if (index % 2 == 0) -halfWidthM else halfWidthM
        val y = -index * rowHeightM
        return ImmersiveRoutePointM(x, y)
    }

    /** 飞船标志位置：起点 / 当前站 / 当前段上的插值点。 */
    private fun shipPointOf(
        route: ImmersiveRoute,
        nodes: List<ImmersiveRouteNode>,
        startPoint: ImmersiveRoutePointM,
        transitFraction: Double,
    ): ImmersiveRoutePointM {
        val current = route.currentIndex
        if (current < 0) return startPoint
        val currentNode = nodes.getOrNull(current) ?: return startPoint
        val next = route.nextIndex
        if (!route.inTransit || next == null) return currentNode.pointM
        val nextNode = nodes.getOrNull(next) ?: return currentNode.pointM
        val fraction = transitFraction.coerceIn(0.0, 1.0)
        return ImmersiveRoutePointM(
            xM = currentNode.pointM.xM + (nextNode.pointM.xM - currentNode.pointM.xM) * fraction,
            yM = currentNode.pointM.yM + (nextNode.pointM.yM - currentNode.pointM.yM) * fraction,
        )
    }
}
