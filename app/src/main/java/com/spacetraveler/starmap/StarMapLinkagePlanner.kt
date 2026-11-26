package com.spacetraveler.starmap

import com.spacetraveler.warp.WarpLocation
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * 飞船与下一个星图航点的**公共父结构**（LCA）。
 *
 * 它回答的只有一个问题：这次联动要不要先缩小？缩到哪一档？
 * 判据只用星图 id（`chart:group/<PGC>[/g0[/s<n>]]`）的前三层，与规格 §3.1 一致。
 */
enum class StarMapCommonParent {

    /** 不同星系团区域：先缩到可观测宇宙。 */
    UNIVERSE,

    /** 同团、不同行星系：先缩到"这个团完整可见"。 */
    GALAXY_CLUSTER,

    /** 同系、不同天体：先缩到"这个行星系完整可见"（等 G7 天体级航点用）。 */
    PLANETARY_SYSTEM,
}

/**
 * 一次联动的**目标参数**（纯数据，不含动画状态）。
 *
 * @param waypoint 这次要瞄准的那个星图航点
 * @param zoomOutRadiusMpc 缩小段的目标视半径；`null` = 不做缩小段（位置解析不到）
 * @param frameRadiusMpc 取景段的终点视半径；`null` = 不做取景段（结构查不到）
 * @param label 日志里的一行说明（例：`下一航点`）
 */
data class StarMapLinkageGoal(
    val waypoint: StarMapWaypoint,
    val zoomOutRadiusMpc: Double? = null,
    val frameRadiusMpc: Double? = null,
    val label: String = "下一航点",
)

/**
 * 联动序列的**纯逻辑**（零 SDK 依赖，可 JVM 测）。
 *
 * ## 职责边界（ADR-0028 D2）
 *
 * 这里只回答三件事：
 * 1. 起点与下一站的公共父结构是什么（[commonParentOf]）；
 * 2. 缩小 / 取景的目标视半径是多少（[zoomOutRadiusMpc] / [frameRadiusMpc]）；
 * 3. 这一轮该播那几段、每段用什么时长（[stagesOf] / [motionFor]）。
 *
 * **不**持有播放状态：当前播到第几段是宿主的事（一个游标），因为段与段之间的
 * "当前视角"是玩家可能已经拧过的那个值 —— 那属于界面状态，不属于纯函数。
 *
 * ## 为什么每段开始时现算，而不是一次算完四段
 *
 * 取景半径依赖飞船位置（几十秒的跃迁里飞船在动），平移时长依赖上一段的终点半径。
 * 一次性预计算会把这两个量固化成触发时刻的值。
 */
object StarMapLinkagePlanner {

    /**
     * 当前尺度已经比需要的父结构粗到这个比例时，不再缩小。
     *
     * 0.98 = 允许 2% 的"差不多够粗"（视半径跨十几个数量级，2% 肉眼不可见），
     * 避免"为了一点点差异播一段 4.5 s 的缩小"。规格 §3.2 的判据。
     */
    const val ZOOM_OUT_MIN_RATIO: Double = 0.98

    /**
     * 缩小段与取景段的目标视半径接近到这个程度（`|ln(r_out / r_fit)| < 0.05`）时，
     * 跳过独立的缩小段，把变化并进取景。
     *
     * 0.05 ≈ 5%（对数尺度），否则观感是"缩出去又缩回来"，白付 2–4 s。
     * 这是设计判断（规格 §4 约束 3），不是需求原文。
     */
    const val MERGE_INTO_FRAME_LOG_RATIO: Double = 0.05

    /** 平移段的最小位移（视半径的 2%）：焦点已经对准时不播一段"原地抖动"。 */
    const val PAN_MIN_RADII: Double = 0.02

    /** 取景段的最小变化（`|ln(r_fit / r)| < 0.02`）：视半径已经够近时不再取景。 */
    const val FRAME_MIN_LOG_RATIO: Double = 0.02

    /**
     * 跨团取景时，飞船标志落在模型边界的哪个比例处。
     *
     * 0.97 = 留 3% 让标记本体不被裁（规格 §5.2 的 `κ`）。
     */
    const val CROSS_CLUSTER_EDGE_RATIO: Double = 0.97

    /**
     * 飞船标志贴着模型边界时，视半径与 `|飞船 − 目标|` 的比值。
     *
     * `HOME / (边界半径 × 0.97)`；壳半径与开局视半径都是常量，所以这个比值是常量
     * （≈ 1.169），由纯函数现算而不是硬编码 —— 改壳半径或开局视半径时不会漂。
     */
    fun crossClusterFitPerDistance(): Double =
        StarMapView.HOME_VIEW_RADIUS_MPC /
            (StarMapScale.modelBoundaryRadiusMpc() * CROSS_CLUSTER_EDGE_RATIO)

    /**
     * 跨团取景半径：要求"飞船标志与目标同时可见，标志贴在显示边缘"。
     *
     * @param distanceMpc 飞船标志到目标的星图距离（Mpc）
     * @return 视半径（Mpc）；调用方还要夹上下限（见 [frameRadiusMpc]）
     */
    fun crossClusterFitRadiusMpc(distanceMpc: Double): Double =
        distanceMpc * crossClusterFitPerDistance()

    /**
     * 飞船所在层级里**最深的一个星图结构**（行星系 → 星系 → 团，取第一个能解析的）。
     *
     * 与 `StarMapTargets.positionOfLocation` 同一条降级链：开局 `systemId = "Sol"` 不在星图里，
     * 但它上面的"银河系"能解析，不能因此判成"不知道飞船在哪"。
     *
     * @param location 飞行会话的所在层级；`null` = 没有飞行会话
     * @return 结构引用；三级都解析不到时 `null`（那时不缩小，直接平移）
     */
    fun structureOfLocation(location: WarpLocation?): StarMapStructureRef? {
        if (location == null) return null
        return sequenceOf(location.systemId, location.galaxyId, location.clusterId)
            .firstNotNullOfOrNull { StarMapTargets.structureOf(it) }
    }

    /**
     * 公共父结构：起点与下一站在星表里从哪一层开始分叉。
     *
     * | 关系 | 结果 |
     * | --- | --- |
     * | 不同 `pgc` | [StarMapCommonParent.UNIVERSE] |
     * | 同 `pgc`、行星系序号不同（或任一方只到星系） | [StarMapCommonParent.GALAXY_CLUSTER] |
     * | 同 `pgc`、同行星系序号 | [StarMapCommonParent.PLANETARY_SYSTEM] |
     *
     * @return 父结构；任一侧解析不到时 `null`（调用方跳过缩小段）
     */
    fun commonParentOf(
        ship: StarMapStructureRef?,
        waypoint: StarMapWaypoint,
    ): StarMapCommonParent? {
        if (ship == null) return null
        val target = StarMapTargets.structureOf(waypoint.id) ?: return null
        if (ship.pgc != target.pgc) return StarMapCommonParent.UNIVERSE
        val shipOrdinal = ship.starIndex
        val targetOrdinal = target.starIndex
        return if (shipOrdinal != null && shipOrdinal == targetOrdinal) {
            StarMapCommonParent.PLANETARY_SYSTEM
        } else {
            StarMapCommonParent.GALAXY_CLUSTER
        }
    }

    /**
     * 缩小段的目标视半径（焦点不动，只张开视野）。
     *
     * @param catalog 星系群表（算团 / 系的取景半径要用）
     * @param ship 飞船所在的最深结构；`null` = 不知道（不缩小）
     * @param waypoint 下一站
     * @param focusMpc 当前焦点（缩小段以它为中心，所以要按它算取景半径）
     * @return 目标视半径；LCA 或结构查不到时 `null`
     */
    fun zoomOutRadiusMpc(
        catalog: ChartCatalog,
        ship: StarMapStructureRef?,
        waypoint: StarMapWaypoint,
        focusMpc: ChartVector,
    ): Double? {
        return when (commonParentOf(ship, waypoint)) {
            StarMapCommonParent.UNIVERSE -> StarMapView.HOME_VIEW_RADIUS_MPC
            StarMapCommonParent.GALAXY_CLUSTER -> {
                val pgc = ship?.pgc
                if (pgc == null) {
                    null
                } else {
                    StarMapFraming.framingRadiusMpc(
                        catalog = catalog,
                        structure = StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc),
                        fromPointMpc = focusMpc,
                    )
                }
            }
            StarMapCommonParent.PLANETARY_SYSTEM -> {
                if (ship == null) null else StarMapFraming.framingRadiusMpc(catalog, ship, focusMpc)
            }
            null -> null
        }
    }

    /**
     * 取景段的终点视半径。
     *
     * 常规情形 = "目标所在结构刚好占满画面"（[StarMapFraming.framingRadiusMpc]）。
     * **跨团**时改用"飞船标志贴在显示边缘"的公式，并把下限压到"目标结构取景半径
     * 与目标所在团取景半径中的较大者" —— 两个团挨得极近时 `1.169 D` 可能小于团半径，
     * 按团取景才不会把目标结构裁掉（规格 §5.2）。
     *
     * @param catalog 星系群表
     * @param waypoint 下一站
     * @param shipWorldMpc 飞船标志的世界位置；`null` = 不按跨团公式（退回结构取景）
     * @param parent 公共父结构
     * @return 视半径；目标结构查不到时 `null`
     */
    fun frameRadiusMpc(
        catalog: ChartCatalog,
        waypoint: StarMapWaypoint,
        shipWorldMpc: ChartVector?,
        parent: StarMapCommonParent?,
    ): Double? {
        val target = StarMapTargets.structureOf(waypoint.id) ?: return null
        val structural = StarMapFraming.framingRadiusMpc(catalog, target, waypoint.worldMpc)
            ?: return null
        if (parent != StarMapCommonParent.UNIVERSE || shipWorldMpc == null) return structural
        val clusterFloor = StarMapFraming.framingRadiusMpc(
            catalog = catalog,
            structure = StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, target.pgc),
            fromPointMpc = waypoint.worldMpc,
        ) ?: structural
        val floor = max(structural, clusterFloor)
        val fit = crossClusterFitRadiusMpc((waypoint.worldMpc - shipWorldMpc).length())
        return fit.coerceIn(floor, StarMapView.HOME_VIEW_RADIUS_MPC)
    }

    /**
     * 当前尺度是否比需要的父结构更细（= 要先缩小）。
     *
     * @param viewRadiusMpc 当前视半径
     * @param zoomOutRadiusMpc 缩小段的目标视半径
     */
    fun needsZoomOut(viewRadiusMpc: Double, zoomOutRadiusMpc: Double?): Boolean {
        if (zoomOutRadiusMpc == null || !zoomOutRadiusMpc.isFinite()) return false
        if (!viewRadiusMpc.isFinite() || viewRadiusMpc <= 0.0) return false
        return viewRadiusMpc < zoomOutRadiusMpc * ZOOM_OUT_MIN_RATIO
    }

    /**
     * 这一轮联动的**段列表**（按播放顺序，可被跳过 / 合并）。
     *
     * @param view 触发时的视角
     * @param goal 目标参数
     * @return 段列表；`LOCK` 恒在最后（它是"圈变绿"的状态变化）
     */
    fun stagesOf(view: StarMapView, goal: StarMapLinkageGoal): List<StarMapLinkageStage> {
        val stages = ArrayList<StarMapLinkageStage>(4)
        val mergeIntoFrame = goal.frameRadiusMpc != null &&
            goal.zoomOutRadiusMpc != null &&
            goal.zoomOutRadiusMpc > 0.0 &&
            abs(ln(goal.zoomOutRadiusMpc / goal.frameRadiusMpc)) < MERGE_INTO_FRAME_LOG_RATIO
        if (needsZoomOut(view.viewRadiusMpc, goal.zoomOutRadiusMpc) && !mergeIntoFrame) {
            stages += StarMapLinkageStage.ZOOM_OUT
        }
        stages += StarMapLinkageStage.PAN
        if (goal.frameRadiusMpc != null) stages += StarMapLinkageStage.FRAME
        stages += StarMapLinkageStage.LOCK
        return stages
    }

    /**
     * 某一段此刻该不该播、播什么。
     *
     * 每段开始时调一次（不要一次算完四段）：返回值里的 `startView` 就是此刻的视角，
     * 玩家在上一段途中拧过的手腕不会被抹掉。
     *
     * @param stage 段
     * @param view 此刻的视角（= 上一段的终点）
     * @param goal 目标参数
     * @return 这一段要播的动画；`null` = 这一段跳过（或 [StarMapLinkageStage.LOCK] 本身）
     */
    fun motionFor(
        stage: StarMapLinkageStage,
        view: StarMapView,
        goal: StarMapLinkageGoal,
    ): StarMapMotion? {
        return when (stage) {
            StarMapLinkageStage.ZOOM_OUT -> {
                val radius = goal.zoomOutRadiusMpc
                if (!needsZoomOut(view.viewRadiusMpc, radius) || radius == null) {
                    null
                } else {
                    StarMapLinkage.zoomOutMotion(view, radius, labelOf(stage, goal))
                }
            }
            StarMapLinkageStage.PAN -> {
                val distance = (goal.waypoint.worldMpc - view.focusMpc).length()
                if (distance < PAN_MIN_RADII * view.viewRadiusMpc) {
                    null
                } else {
                    StarMapLinkage.panMotion(view, goal.waypoint.worldMpc, labelOf(stage, goal))
                }
            }
            StarMapLinkageStage.FRAME -> {
                val radius = goal.frameRadiusMpc
                if (radius == null || !radius.isFinite() || radius <= 0.0) {
                    null
                } else if (view.viewRadiusMpc > 0.0 &&
                    abs(ln(radius / view.viewRadiusMpc)) < FRAME_MIN_LOG_RATIO
                ) {
                    null
                } else {
                    StarMapLinkage.frameMotion(
                        from = view,
                        toFocusMpc = goal.waypoint.worldMpc,
                        toRadiusMpc = radius,
                        label = labelOf(stage, goal),
                    )
                }
            }
            StarMapLinkageStage.LOCK -> null
        }
    }

    /** 日志 / 读数里的一段说明：`缩小 → 下一航点（行星系）`。 */
    private fun labelOf(stage: StarMapLinkageStage, goal: StarMapLinkageGoal): String =
        "${stage.label} → ${goal.label}（${goal.waypoint.tier.name}）"
}
