package com.spacetraveler.starmap

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 航点在星图上的层级（与 [StarMapStructureRef.Kind] 一一对应，只是多了"链"的顺序语义）。
 */
enum class StarMapWaypointTier {

    /** 星系团区域。链上的第一站，也是唯一一个"不会再往下折叠"的层级。 */
    GALAXY_CLUSTER,

    /** 星系。与团中心在星表里是同一个位置（`g0` = 群中心星系）。 */
    GALAXY,

    /** 行星系。链上的最后一站，落到它即结束下潜。 */
    PLANETARY_SYSTEM,
}

/**
 * 锁定目标推出来的一个**预设航点**（= 落点链上的一站）。
 *
 * 链的顺序是"由大到小"：团 → 星系 → 行星系。飞行时会逐站下潜，
 * 所以星图上的"下一个航点"就是这条链上第一个还没抵达的那一站。
 *
 * @param id 与 `WarpTarget.id` 同一套（`chart:group/<PGC>[/g0[/s<n>]]`）
 * @param tier 这一站的层级
 * @param worldMpc 这一站的世界位置（Mpc）。团与星系在本项目里重合，见类注释
 */
data class StarMapWaypoint(
    val id: String,
    val tier: StarMapWaypointTier,
    val worldMpc: ChartVector,
)

/**
 * 星图上的一个航点光点（可能由多个航点折叠而成）。
 *
 * @param id 保留下来的那个航点 id。**浅的那个**（折叠时以祖先为代表）
 * @param tier 保留航点的层级
 * @param worldMpc 展开后的显示位置（Mpc）。折叠时等于祖先位置
 * @param memberIds 被折到这一点的全部航点 id（按链序，含 [id] 自己）
 * @param aimed 瞄准圈此刻是否正指着这一点（这一点换成锁定绿圈，不再画实心点）
 * @param insideModel 是否还在星图模型边界球里；`false` 时不画点，但连线仍画到边界
 * @param positionM 沙盘坐标（米，**旋转前**，相对沙盘中心）
 */
data class StarMapWaypointDot(
    val id: String,
    val tier: StarMapWaypointTier,
    val worldMpc: ChartVector,
    val memberIds: List<String>,
    val aimed: Boolean,
    val insideModel: Boolean,
    val positionM: ChartVector,
) {

    /** 这一点上折叠了几个航点。`> 1` 表示"看起来重合，只画一个点"。 */
    val mergedCount: Int get() = memberIds.size
}

/**
 * 两个显示中的航点之间的一段绿色细虚线。
 *
 * 端点已经按模型边界球裁剪过：一端（或两端）出界时，线在边界处截断，
 * 而不是跟着点一起消失 —— 需求原文："连接到此航点的虚线依然存在直到延伸到星图显示边缘处截断"。
 *
 * @param fromId 起点航点 id（显示用的那个）
 * @param toId 终点航点 id
 * @param fromM 裁剪后的起点（沙盘米，旋转前）；`null` = 整段都在边界外
 * @param toM 裁剪后的终点（沙盘米，旋转前）
 * @param clipped 是否被边界截断过（日志 / 调试读数用）
 */
data class StarMapWaypointSegment(
    val fromId: String,
    val toId: String,
    val fromM: ChartVector,
    val toM: ChartVector,
    val clipped: Boolean,
)

/**
 * 起点段的配色档（纯数据，**不含 SDK 颜色类型**，所以能在 JVM 上钉死）。
 *
 * RGB 与飞船标志同源（规格 §6.5 第 2 条）：
 * - [TRANSIT] 的 RGB 就是飞船标志"途中红"的 RGB，alpha 由网格层固定为 1
 *   （连线走加法混合，半透明等于看不见）；
 * - [DOCKED] 与航点绿同色 —— 非途中时起点段"与后续段同色"。
 *
 * @param red 红通道 `0–1`
 * @param green 绿通道 `0–1`
 * @param blue 蓝通道 `0–1`
 */
enum class StarMapShipLinkTone(
    val red: Double,
    val green: Double,
    val blue: Double,
) {

    /** 途中（巡航 / 跃迁）：与飞船标志同一支红。 */
    TRANSIT(1.00, 0.22, 0.18),

    /** 非途中（停靠 / 静止）：与航点连线的绿同色。 */
    DOCKED(0.35, 1.00, 0.45),
}

/**
 * 起点段：`[飞船标志] → 下一个星图航点` 的那一段虚线（规格 §6.5 / R15）。
 *
 * 它与航点之间的段分开存，因为它的颜色跟飞船状态走，而航点之间的段恒绿。
 * 终点已经按模型边界球裁剪过，与 [StarMapWaypointSegment] 同一套规则。
 *
 * @param fromM 起点（飞船标志的沙盘坐标，米，旋转前）
 * @param toM 终点（被瞄准那一站的沙盘坐标；出界时是边界上的截断点）
 * @param clipped 是否被边界截断过（调试读数用）
 * @param tone 这一帧的配色档（与飞船标志同一个判据）
 */
data class StarMapShipLink(
    val fromM: ChartVector,
    val toM: ChartVector,
    val clipped: Boolean,
    val tone: StarMapShipLinkTone,
)

/**
 * 三对折叠阈值（Mpc）：每一对都取自**当前链上那个结构自己的取景半径**（规格 §6.2）。
 *
 * 为什么不用全局常量：富团与矮星系的取景半径差 6 倍，同一个阈值会让"什么时候裂开"
 * 在不同目标上完全不一样。
 *
 * 语义（`spread = 0` = 折到祖先，`1` = 完全展开）：
 *
 * | 折叠对 | `0` | `1` |
 * | --- | --- | --- |
 * | 星系 → 团 | `r ≥ clusterMpc` | `r ≤ galaxyMpc` |
 * | 行星系 → 星系 | `r ≥ galaxyMpc` | `r ≤ systemMpc` |
 * | 天体 → 行星系 | `r ≥ systemMpc` | `r ≤ systemMpc × 0.35` |
 *
 * @param clusterMpc 团的取景半径（Mpc）
 * @param galaxyMpc 星系的取景半径（Mpc），保证 `< clusterMpc`
 * @param systemMpc 行星系的取景半径（Mpc），保证 `< galaxyMpc`
 */
data class StarMapFoldRadii(
    val clusterMpc: Double = StarMapScale.GALAXY_VIEW_MPC,
    val galaxyMpc: Double = StarMapScale.GALAXY_VIEW_MPC * 0.30,
    val systemMpc: Double = StarMapScale.GALAXY_VIEW_MPC * 0.30 * 0.35,
) {

    companion object {

        /**
         * 旧版（单一窗口 0.40 → 0.12）的等价阈值。
         *
         * 保留它只为一件事：没传 [fold] 的调用点（旧测试、调试摆位）行为不变。
         * 正式路径（宿主）一律传 `foldRadiiOf(catalog, chain)` 的结果。
         */
        val LEGACY = StarMapFoldRadii()
    }
}

/**
 * 一帧的航点布局（点 + 虚线）。
 *
 * @param dots 显示中的航点（含出界的，按 `insideModel` 自行隐藏）
 * @param segments 相邻航点之间的虚线
 * @param nextWaypointId 瞄准圈此刻该指的那一站；`null` = 链为空
 * @param spread 折叠展开度：0 = 全部折到祖先上，1 = 完全展开（取链上最深一层）
 * @param shipLink 起点段（飞船标志 → 下一航点）；没有飞船位置 / 没有下一站时 `null`
 */
data class StarMapWaypointLayout(
    val dots: List<StarMapWaypointDot>,
    val segments: List<StarMapWaypointSegment>,
    val nextWaypointId: String?,
    val spread: Double,
    val shipLink: StarMapShipLink? = null,
) {

    /** 折叠掉的航点数（显示点数之外的那些）。 */
    val mergedAwayCount: Int get() = dots.sumOf { it.mergedCount - 1 }

    companion object {

        /** 没有锁定目标时的空布局：不画任何点与线。 */
        val EMPTY = StarMapWaypointLayout(
            dots = emptyList(),
            segments = emptyList(),
            nextWaypointId = null,
            spread = 0.0,
        )
    }
}

/**
 * **锁定目标 → 星图航点层**的纯逻辑（零 SDK 依赖，可 JVM 测）。
 *
 * ## 为什么要折叠
 *
 * 星图的放大倍率跨 12 个数量级，同一个星系里的三个航点（团 / 星系 / 行星系）
 * 在团级视半径上相距不到一个像素。全都画出来会叠成一坨、还互相抢亮。
 * 所以：**视半径没放大到星系级时，行星系航点折到它所属的星系那一点上**；
 * 放大到星系级、盘面铺开之后，原本重合的那一点自己裂成两个（星系 + 行星系）。
 *
 * 折叠是**连续**的（[spreadAt] 按视半径从 0 到 1），不是"跨过阈值突然分身"：
 * 展开度乘在"祖先 → 自己"的位移上，所以放大过程中光点会从祖先位置平滑滑出去，
 * 与需求原文"航点位置随星图放大同步拉伸距离"是同一条。
 */
object StarMapWaypoints {

    /**
     * 锁定目标 → 落点链（团 → 星系 → 行星系）。
     *
     * 目标本身可能只到团或星系：那时链就到此为止（不存在"往下猜一个行星系"）。
     * 星表里查不到那个群时返回空链（星图不画航点层）。
     *
     * @param locked 飞行会话当前锁定的目标；`null` = 没有锁定
     * @param catalog 星系群表
     */
    fun chainOf(
        locked: com.spacetraveler.universe.WarpTarget?,
        catalog: ChartCatalog,
    ): List<StarMapWaypoint> {
        return pathOf(locked?.id, catalog)
    }

    internal fun pathOf(id: String?, catalog: ChartCatalog): List<StarMapWaypoint> {
        val ref = StarMapTargets.structureOf(id) ?: return emptyList()
        val group = catalog.groupOf(ref.pgc) ?: return emptyList()
        val chain = ArrayList<StarMapWaypoint>(3)
        chain += StarMapWaypoint(
            id = StarMapTargets.clusterIdOf(ref.pgc),
            tier = StarMapWaypointTier.GALAXY_CLUSTER,
            worldMpc = group.positionMpc,
        )
        if (ref.kind == StarMapStructureRef.Kind.GALAXY_CLUSTER) return chain
        // 星表里"群中心星系"就是群的位置（`g0`），所以这两站在数据上重合。
        // 仍然分开记：折叠规则要能表达"星系这一站"，将来换成真实成员表也不用改这里。
        val galaxyId = "${chain.first().id}/g${ref.galaxyIndex}"
        val world = group.positionMpc + StarMapTargets.galaxyOffset(ref.pgc, ref.galaxyIndex)
        chain += StarMapWaypoint(galaxyId, StarMapWaypointTier.GALAXY, world)
        val ordinal = ref.starIndex ?: return chain
        val star = ChartStarField.headStars(ref.pgc, ordinal + 1).getOrNull(ordinal) ?: return chain
        chain += StarMapWaypoint("$galaxyId/s$ordinal", StarMapWaypointTier.PLANETARY_SYSTEM, world + star.offsetMpc)
        return chain
    }

    /**
     * 下一个航点（瞄准圈要指的那一站）。
     *
     * 判据：链上**第一个**不属于"飞船当前所在层级"的航点。
     * 用"不属于"而不是"下标 + 1"：跃迁途中层级可能被外部改（调试传送 / 存档恢复），
     * 下标法会指到一个已经过去的站上。
     *
     * @param chain 落点链
     * @param shipIds 飞船当前层级的三个 id（`WarpLocation` 的 cluster / galaxy / system）
     * @return 下标；链为空时返回 -1
     */
    fun nextIndex(chain: List<StarMapWaypoint>, shipIds: Set<String>): Int {
        if (chain.isEmpty()) return -1
        for (index in chain.indices) {
            if (chain[index].id !in shipIds) return index
        }
        return chain.lastIndex
    }

    /**
     * 这一帧该画哪一条链。
     *
     * 飞行途中飞进「团内虚空」时 WARP 模块会清空锁定（`WARP-TARGET: 清空`），
     * 如果直接用"锁定目标的链"，航线会在最长的那几段中途整条消失。
     * 所以途中没有锁定就**沿用上一条链**；停靠态解锁、或重新锁定（新链非空）时立刻交回真实链。
     *
     * @param previous 上一帧实际画出去的链（调用方持有）
     * @param fresh 这一帧由当前锁定算出来的链（[chainOf] 的产物，可能为空）
     * @param lockedNow 这一帧是否有锁定目标
     * @param inTransit 是否正在巡航 / 跃迁途中
     * @return 这一帧要画的链；返回 `previous` 表示"顶上一条"
     */
    fun retainedChain(
        previous: List<StarMapWaypoint>,
        fresh: List<StarMapWaypoint>,
        lockedNow: Boolean,
        inTransit: Boolean,
    ): List<StarMapWaypoint> {
        if (fresh.isNotEmpty()) return fresh
        if (!lockedNow && inTransit && previous.isNotEmpty()) return previous
        return fresh
    }

    /**
     * 折叠展开度（0–1，由视半径决定）。**旧版口径**（星系对 + 全局常量）。
     *
     * 对数插值：`r >= 分界` 时 0，`r <= 分界 × 0.30` 时 1，中间按 `ln` 线性。
     * 用对数而不是线性，是因为视半径本身跨十几个数量级、玩家看到的"放大感"也是对数的。
     *
     * 正式路径请改用 [spreadAt] 的三参重载（阈值按链上结构自己的取景半径）。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     */
    fun spreadAt(viewRadiusMpc: Double): Double =
        spreadAt(StarMapFoldRadii.LEGACY, StarMapWaypointTier.GALAXY, viewRadiusMpc)

    /**
     * 折叠展开度（0–1）：按"这一站与它的祖先"那一对的阈值算。
     *
     * @param fold 三对阈值（[foldRadiiOf] 的产物）
     * @param tier 这一站的层级（决定用哪一对）
     * @param viewRadiusMpc 视半径（Mpc）
     */
    fun spreadAt(
        fold: StarMapFoldRadii,
        tier: StarMapWaypointTier,
        viewRadiusMpc: Double,
    ): Double {
        if (!viewRadiusMpc.isFinite() || viewRadiusMpc <= 0.0) return 1.0
        val start = when (tier) {
            // 团没有祖先可折，恒"完全展开"（它自己就是最外层）
            StarMapWaypointTier.GALAXY_CLUSTER -> return 1.0
            StarMapWaypointTier.GALAXY -> fold.clusterMpc
            StarMapWaypointTier.PLANETARY_SYSTEM -> fold.galaxyMpc
        }
        val end = when (tier) {
            StarMapWaypointTier.GALAXY_CLUSTER -> fold.clusterMpc
            StarMapWaypointTier.GALAXY -> fold.galaxyMpc
            StarMapWaypointTier.PLANETARY_SYSTEM -> fold.systemMpc
        }
        if (start <= 0.0 || end <= 0.0 || start <= end) {
            // 阈值退化（星表缺数据）时按"已展开"处理：宁可分开画，也不把两个航点叠成一个。
            return 1.0
        }
        if (viewRadiusMpc >= start) return 0.0
        if (viewRadiusMpc <= end) return 1.0
        val span = ln(end / start)
        if (span >= 0.0) return 0.0
        return (ln(viewRadiusMpc / start) / span).coerceIn(0.0, 1.0)
    }

    /**
     * 按当前链算三对折叠阈值（Mpc）。
     *
     * ## 为什么在链变化时算一次
     *
     * 星系取景半径要遍历 4 200 个光点（约 1 ms）。每帧算会白吃主线程预算，
     * 而阈值在一条链的生命周期里不变（规格 §6.2 最后一条）。
     *
     * 阈值夹成严格递减（`cluster > galaxy > system`），否则退化链条
     * （例如星系半径被夹到 0.392、团半径 0.408）会让插值分母为 0。
     *
     * @param catalog 星系群表
     * @param chain 当前落点链
     */
    fun foldRadiiOf(catalog: ChartCatalog, chain: List<StarMapWaypoint>): StarMapFoldRadii {
        val legacy = StarMapFoldRadii.LEGACY
        val cluster = chain.firstOrNull { it.tier == StarMapWaypointTier.GALAXY_CLUSTER }
            ?.let { waypoint ->
                StarMapTargets.pgcOf(waypoint.id)?.let { pgc ->
                    StarMapFraming.framingRadiusMpc(
                        catalog = catalog,
                        structure = StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc),
                        fromPointMpc = waypoint.worldMpc,
                    )
                }
            } ?: legacy.clusterMpc
        val galaxy = chain.firstOrNull { it.tier == StarMapWaypointTier.GALAXY }
            ?.let { waypoint ->
                StarMapTargets.structureOf(waypoint.id)?.let { structure ->
                    StarMapFraming.framingRadiusMpc(catalog, structure, waypoint.worldMpc)
                }
            } ?: legacy.galaxyMpc
        val system = chain.firstOrNull { it.tier == StarMapWaypointTier.PLANETARY_SYSTEM }
            ?.let { waypoint ->
                StarMapTargets.structureOf(waypoint.id)?.let { structure ->
                    StarMapFraming.framingRadiusMpc(catalog, structure, waypoint.worldMpc)
                }
            } ?: legacy.systemMpc
        val clusterSafe = if (cluster.isFinite() && cluster > 0.0) cluster else legacy.clusterMpc
        val galaxySafe = galaxy.coerceIn(Double.MIN_VALUE, clusterSafe * 0.98)
        val systemSafe = system.coerceIn(Double.MIN_VALUE, galaxySafe * 0.98)
        return StarMapFoldRadii(
            clusterMpc = clusterSafe,
            galaxyMpc = galaxySafe,
            systemMpc = systemSafe,
        )
    }

    /**
     * 算一帧的布局。
     *
     * 步骤：① 每个航点按层级找到"当前该折到谁身上"，② 按展开度把位置插值出来，
     * ③ 落到沙盘坐标，④ 相邻两点换算成沙盘米后按最小间距合并（保留浅的那个），
     * ⑤ 相邻显示点之间连线并按模型边界球裁剪，⑥ 起点段（飞船标志 → 被瞄准那一点）。
     *
     * @param chain 落点链（[chainOf] 的产物）
     * @param view 当前视角（提供焦点与放大倍数）
     * @param nextIndex 下一个航点下标（[nextIndex] 的产物）；-1 = 没有
     * @param mergeRadiusM 两个点相距小于这个值（沙盘米）就合并成一个
     * @param fold 三对折叠阈值（[foldRadiiOf] 的产物）；默认值 = 旧版单一窗口
     * @param shipOriginM 飞船标志的沙盘位置（米，旋转前）；`null` = 不画起点段
     * @param shipTone 起点段配色档（与飞船标志同一个判据）；只在 [shipOriginM] 非空时用
     */
    fun layout(
        chain: List<StarMapWaypoint>,
        view: StarMapView,
        nextIndex: Int,
        mergeRadiusM: Double = StarMapSandbox.WAYPOINT_MERGE_RADIUS_M.toDouble(),
        fold: StarMapFoldRadii = StarMapFoldRadii.LEGACY,
        shipOriginM: ChartVector? = null,
        shipTone: StarMapShipLinkTone = StarMapShipLinkTone.DOCKED,
    ): StarMapWaypointLayout {
        if (chain.isEmpty()) return StarMapWaypointLayout.EMPTY
        val nextId = chain.getOrNull(nextIndex)?.id
        // 每个航点展开后的世界位置
        val displayedWorld = ArrayList<ChartVector>(chain.size)
        for (index in chain.indices) {
            val waypoint = chain[index]
            val ancestor = ancestorOf(chain, index)
            val spread = spreadAt(fold, waypoint.tier, view.viewRadiusMpc)
            displayedWorld += if (ancestor == null) {
                waypoint.worldMpc
            } else {
                ancestor.worldMpc + (waypoint.worldMpc - ancestor.worldMpc) * spread
            }
        }
        // 合并：按链序贪心，浅的（先到的）保留
        val dots = ArrayList<StarMapWaypointDot>(chain.size)
        val memberIds = ArrayList<MutableList<String>>(chain.size)
        for (index in chain.indices) {
            val positionM = StarMapSandbox.sandboxPositionM(displayedWorld[index], view)
            var mergedInto = -1
            for (kept in dots.indices) {
                if ((dots[kept].positionM - positionM).length() <= mergeRadiusM) {
                    mergedInto = kept
                    break
                }
            }
            if (mergedInto >= 0) {
                memberIds[mergedInto].add(chain[index].id)
                continue
            }
            dots += StarMapWaypointDot(
                id = chain[index].id,
                tier = chain[index].tier,
                worldMpc = displayedWorld[index],
                memberIds = ArrayList(),
                aimed = false,
                insideModel = positionM.length() <= StarMapSandbox.MODEL_RADIUS_M.toDouble(),
                positionM = positionM,
            )
            memberIds += arrayListOf(chain[index].id)
        }
        val resolved = dots.mapIndexed { index, dot ->
            dot.copy(
                memberIds = memberIds[index],
                aimed = nextId != null && nextId in memberIds[index],
            )
        }
        val segments = buildSegments(resolved)
        val shipLink = buildShipLink(resolved, nextId, shipOriginM, shipTone)
        return StarMapWaypointLayout(
            dots = resolved,
            segments = segments,
            nextWaypointId = nextId,
            spread = chain.lastOrNull()?.let { spreadAt(fold, it.tier, view.viewRadiusMpc) } ?: 0.0,
            shipLink = shipLink,
        )
    }

    /**
     * 起点段：`飞船标志 → 被瞄准的那个显示点`。
     *
     * 终点取"包含被瞄准航点的那个显示点"的位置 —— 它可能已经被折叠合并成祖先、
     * 也可能已经出界；两种情况都用同一个显示位置，线就不会连到一个不存在的点上。
     *
     * @param dots 合并后的显示点
     * @param nextId 被瞄准的航点 id；`null` = 没有下一站
     * @param shipOriginM 飞船标志的沙盘位置；`null` = 不画
     * @param tone 配色档
     * @return 起点段；没有终点 / 起点时 `null`（不是画一条绿线到边界）
     */
    private fun buildShipLink(
        dots: List<StarMapWaypointDot>,
        nextId: String?,
        shipOriginM: ChartVector?,
        tone: StarMapShipLinkTone,
    ): StarMapShipLink? {
        if (shipOriginM == null || nextId == null) return null
        val target = dots.firstOrNull { nextId in it.memberIds } ?: return null
        val clipped = clipSegmentToSphere(shipOriginM, target.positionM, StarMapSandbox.MODEL_RADIUS_M.toDouble())
            ?: return null
        return StarMapShipLink(
            fromM = clipped.first,
            toM = clipped.second,
            clipped = !target.insideModel || shipOriginM.length() > StarMapSandbox.MODEL_RADIUS_M.toDouble(),
            tone = tone,
        )
    }

    /**
     * 某一站当前该折到链上的哪一站（`null` = 不折）。
     *
     * | 这一站 | 折到谁 |
     * | --- | --- |
     * | 团 | 不折 |
     * | 星系 | 团 |
     * | 行星系 | 星系（没有星系时折到团） |
     *
     * **真不真折叠由 [spreadAt] 决定**：展开度为 0 时插值结果正好落在祖先上。
     * 这样"折到谁"与"折多少"分开，退化链条（缺一层）也不会算错。
     */
    private fun ancestorOf(chain: List<StarMapWaypoint>, index: Int): StarMapWaypoint? {
        val tier = chain[index].tier
        if (tier == StarMapWaypointTier.GALAXY_CLUSTER) return null
        val wanted =
            if (tier == StarMapWaypointTier.PLANETARY_SYSTEM) {
                StarMapWaypointTier.GALAXY
            } else {
                StarMapWaypointTier.GALAXY_CLUSTER
            }
        return chain.take(index).lastOrNull { it.tier == wanted }
            ?: chain.take(index).firstOrNull()
    }

    /**
     * 相邻显示点之间连线，按模型边界球裁剪。
     *
     * 连线**不因为端点出界而消失**：需求原文要求线一直画到显示边缘。
     */
    private fun buildSegments(dots: List<StarMapWaypointDot>): List<StarMapWaypointSegment> {
        if (dots.size < 2) return emptyList()
        val radius = StarMapSandbox.MODEL_RADIUS_M.toDouble()
        val segments = ArrayList<StarMapWaypointSegment>(dots.size - 1)
        for (index in 0 until dots.lastIndex) {
            val from = dots[index]
            val to = dots[index + 1]
            val clipped = clipSegmentToSphere(from.positionM, to.positionM, radius) ?: continue
            segments += StarMapWaypointSegment(
                fromId = from.id,
                toId = to.id,
                fromM = clipped.first,
                toM = clipped.second,
                clipped = !from.insideModel || !to.insideModel,
            )
        }
        return segments
    }

    /**
     * 把线段 `a → b` 裁到"以原点为心、半径 [radiusM] 的球"里。
     *
     * 解 `|a + t·(b−a)|² = r²`，取 `t ∈ [0, 1]` 的那一段。两端都在球外且不相交时返回 `null`。
     *
     * @return 裁剪后的两端点；整段在球外时 `null`
     */
    fun clipSegmentToSphere(
        a: ChartVector,
        b: ChartVector,
        radiusM: Double,
    ): Pair<ChartVector, ChartVector>? {
        val d = b - a
        val aa = d.dot(d)
        val cc = a.dot(a) - radiusM * radiusM
        val bb = 2.0 * a.dot(d)
        val aInside = cc <= 0.0
        val bInside = (b.dot(b) - radiusM * radiusM) <= 0.0
        if (aInside && bInside) return a to b
        if (aa <= 1e-18) return if (aInside) a to b else null
        val discriminant = bb * bb - 4.0 * aa * cc
        if (discriminant < 0.0) return null
        val root = sqrt(discriminant)
        val t0 = (-bb - root) / (2.0 * aa)
        val t1 = (-bb + root) / (2.0 * aa)
        val enter = max(t0, 0.0)
        val exit = min(t1, 1.0)
        if (enter > exit) return null
        return (a + d * enter) to (a + d * exit)
    }
}
