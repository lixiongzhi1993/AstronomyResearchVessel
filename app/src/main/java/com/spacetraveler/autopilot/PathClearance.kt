package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.asin

/**
 * 直线路径上被挡住的那颗天体。
 *
 * ## 与 [SkyObstruction] 的区别（为什么不能复用它）
 *
 * [SkyObstruction] 是"本帧**占视野最大**的那颗"，服务的是"我在谁旁边"这类判定；
 * 它**不看路径**。于是一颗在船后方的太阳（半角 76°）会压过一颗正好挡在
 * "船 → 目标"连线上的小行星，旧控制器就会去躲那颗根本没挡路的星。
 *
 * 本类判定的是三维几何：**线段/射线到球心的最近距离**是否小于 `半径 + 余量`。
 * 命中才算遮挡，与天体看起来多大无关。
 *
 * @param label 显示名（只进日志）
 * @param centerAu 天体中心（系内局部，AU）
 * @param radiusAu 天体半径（AU）
 * @param clearanceAu 最近点到球面的有符号余量（AU）：`负 = 路径穿球`、`正 = 还差这么多才碰到`
 * @param nearestFraction 最近点在本段上的参数：0 = 船处，1 = 航点处（射线时为"沿射线走了多远 / 全长"）
 * @param halfAngleRad 从船看该天体的物理半角（弧度，`asin(R/d)`；船在球内按 `π/2`）
 * @param distanceAu 船到球心的距离（AU）
 */
data class PathBlocker(
    val label: String,
    val centerAu: DoubleVec3,
    val radiusAu: Double,
    val clearanceAu: Double,
    val nearestFraction: Double,
    val halfAngleRad: Double,
    val distanceAu: Double,
)

/**
 * **直线路径遮挡**：巡航换航点 / 跃迁出航前，"船 → 目标"这条直线到底穿不穿天体。
 *
 * ## 为什么需要它（2026-11-30 需求）
 *
 * 负责人要求两件事：
 * 1. 巡航时当前行星系里**直线路径上**有天体挡着，要能检测到并自动绕行；
 * 2. 跃迁要**先绕行、射线清空之后才允许充能**。
 *
 * 旧实现只有 [WaypointClearance] 的"视野最大天体 + 干扰带"判定，它能处理
 * "船贴着太阳、下一个航点在地球"这种**起点就在盘面里**的情形，但处理不了
 * "中间横着一颗行星/卫星"的情形：那颗中间天体往往半角很小，永远选不成"视野最大"，
 * 于是控制器照直飞、撞上它的干扰壳才被迫停手。
 *
 * ## 数学
 *
 * 线段 `P(t) = ship + u·t`（`u` 单位方向，`t ∈ [0, L]`）。
 * 到球心 `C` 的最近点参数 `t* = clamp((C − ship)·u, 0, L)`，
 * 最近距离 `d = |C − P(t*)|`；**命中 = `d < R + margin`**。
 *
 * 输出有符号余量 `d − R`，供调用方做**滞回**：进入用负值（真穿球），
 * 退出要等到明显大于 0，否则贴着边界会一帧一帧地进出。
 *
 * ## 单位与坐标系
 *
 * 全部是**系内局部坐标**（原点 = 中心天体，AU），与 `SkyBodyDatum` 同一套。
 * 不做归一化假设：方向参数会自己归一化，长度参数按调用方给的单位。
 */
object PathClearance {

    /** 判零阈值（与 [WaypointClearance] 同一量级）。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /**
     * 默认的"擦身余量"（相对天体半径的比例）。
     *
     * 5% 的依据：`WaypointClearance` 的规避余量是 3° 盘面外角，在 1 AU 处约
     * 0.05 AU 的横向距离；按半径比例表达的等价量级就是"再让开 5% 半径"。
     * 再小会在盘面边缘抖，再大则无谓地多绕（小行星的 5% 只有几百公里）。
     *
     * @param radiusAu 天体半径（AU）
     * @return 余量（AU）
     */
    fun defaultMarginAu(radiusAu: Double): Double =
        if (radiusAu.isFinite() && radiusAu > 0.0) radiusAu * 0.05 else 0.0

    /**
     * 线段 `ship → target` 上的全部遮挡天体（按余量从坏到好排序）。
     *
     * @param shipAu 船位（AU）
     * @param targetAu 航点（AU）；与船位重合时返回空表
     * @param bodies 参与判定的天体（主星 + 行星 + 卫星）
     * @param extraMarginAu 在每个天体半径之外再留的余量（AU，可为 0）
     * @return 命中列表（可能为空）；顺序 = 余量升序（最挡路的在前）
     */
    fun blockersAlongSegment(
        shipAu: DoubleVec3,
        targetAu: DoubleVec3,
        bodies: List<SkyBodyDatum>,
        extraMarginAu: Double = 0.0,
    ): List<PathBlocker> {
        val span = targetAu - shipAu
        val length = span.length()
        if (!length.isFinite() || length < DEGENERATE_EPSILON) return emptyList()
        val unit = span / length
        val margin = if (extraMarginAu.isFinite()) extraMarginAu.coerceAtLeast(0.0) else 0.0
        val hits = ArrayList<PathBlocker>(3)
        for (body in bodies) {
            val blocker = blockerOf(shipAu, unit, length, body, margin) ?: continue
            hits += blocker
        }
        hits.sortWith(compareBy { it.clearanceAu })
        return hits
    }

    /**
     * 射线（跃迁出航方向）上的全部遮挡天体。
     *
     * @param shipAu 船位（AU）
     * @param directionUnit 射线方向（不必单位化；退化时返回空表）
     * @param bodies 参与判定的天体
     * @param maxDistanceAu 只看到这么远（AU）：更远的天体在跃迁开始前不会被"路过"，
     *   而且远处天体的位置误差会放大成假遮挡
     * @param extraMarginAu 半径之外的余量（AU）
     * @return 命中列表（余量升序）
     */
    fun blockersAlongRay(
        shipAu: DoubleVec3,
        directionUnit: DoubleVec3,
        bodies: List<SkyBodyDatum>,
        maxDistanceAu: Double,
        extraMarginAu: Double = 0.0,
    ): List<PathBlocker> {
        val direction = directionUnit.normalized()
        if (direction.lengthSquared() < DEGENERATE_EPSILON) return emptyList()
        if (!maxDistanceAu.isFinite() || maxDistanceAu <= 0.0) return emptyList()
        val margin = if (extraMarginAu.isFinite()) extraMarginAu.coerceAtLeast(0.0) else 0.0
        val hits = ArrayList<PathBlocker>(3)
        for (body in bodies) {
            val blocker = blockerOf(shipAu, direction, maxDistanceAu, body, margin) ?: continue
            hits += blocker
        }
        hits.sortWith(compareBy { it.clearanceAu })
        return hits
    }

    /**
     * 最挡路的那一颗（余量最小）；没有命中时返回 `null`。
     *
     * @param blockers [blockersAlongSegment] / [blockersAlongRay] 的结果
     */
    fun worstOf(blockers: List<PathBlocker>): PathBlocker? = blockers.firstOrNull()

    /**
     * "朝目标但不穿盘面"的规避方向；只在 [blocker] 真的挡路时给值。
     *
     * 直接复用 [WaypointClearance.clearingDirectionUnit]：它在球面上取"离目标最近、
     * 又不进禁止球冠"的那一步，所以航迹一帧只转最小角度，不会把整段航线推翻。
     *
     * @param shipAu 船位（AU）
     * @param towardTargetUnit 船 → 瞄准点方向（不必单位化）
     * @param blocker 要躲的天体
     * @param marginDegrees 盘面外余量（度）
     * @return 规避方向（单位，系内局部）；几何退化时返回 `null`（调用方保持原方向）
     */
    fun detourDirectionUnit(
        shipAu: DoubleVec3,
        towardTargetUnit: DoubleVec3,
        blocker: PathBlocker,
        marginDegrees: Double = WaypointClearance.CLEARANCE_MARGIN_DEGREES,
    ): DoubleVec3? {
        val away = WaypointClearance.radialOutUnit(shipAu, blocker.centerAu) ?: return null
        return WaypointClearance.clearingDirectionUnit(
            towardTargetUnit = towardTargetUnit,
            awayFromBodyUnit = away,
            halfAngleRad = blocker.halfAngleRad,
            marginDegrees = marginDegrees,
        )
    }

    /**
     * 单颗天体在给定射线 / 线段上的几何量（**不设阈值**，余量可为正也可为负）。
     *
     * 为什么要把"几何"与"是否算遮挡"分开：滞回判定需要看"同一颗天体现在安全了多少"，
     * 若只拿命中列表就看不到"余量 0.3 AU"这类安全值，也就没法判断该不该放行。
     *
     * @param shipAu 船位
     * @param directionUnit 前进方向（不必单位化）
     * @param maxDistanceAu 最近点参数上限（线段 = 长度，射线 = 视距上限）
     * @param body 天体
     * @return 几何量；天体退化 / 方向退化时 `null`
     */
    fun blockerFor(
        shipAu: DoubleVec3,
        directionUnit: DoubleVec3,
        maxDistanceAu: Double,
        body: SkyBodyDatum,
    ): PathBlocker? {
        if (!(body.radiusAu > 0.0) || !body.radiusAu.isFinite()) return null
        val unit = directionUnit.normalized()
        if (unit.lengthSquared() < DEGENERATE_EPSILON) return null
        if (!maxDistanceAu.isFinite() || maxDistanceAu < 0.0) return null
        val offset = body.centerAu - shipAu
        if (!offset.x.isFinite() || !offset.y.isFinite() || !offset.z.isFinite()) return null
        val along = offset.dot(unit)
        // 天体在船后方（沿射线为负）：射线不会路过它。线段同理 —— clamp 到 0 之后
        // 最近点就是船位，只有"船已经在球内"才会命中，那时也是真实情况。
        val clamped = along.coerceIn(0.0, maxDistanceAu)
        val nearest = shipAu + unit * clamped
        val distanceAu = (body.centerAu - nearest).length()
        if (!distanceAu.isFinite()) return null
        val centerDistanceAu = offset.length()
        val halfAngleRad =
            if (centerDistanceAu <= body.radiusAu) {
                Math.PI / 2.0
            } else {
                asin((body.radiusAu / centerDistanceAu).coerceIn(0.0, 1.0))
            }
        val fraction =
            if (maxDistanceAu > DEGENERATE_EPSILON) (clamped / maxDistanceAu).coerceIn(0.0, 1.0) else 0.0
        return PathBlocker(
            label = body.label,
            centerAu = body.centerAu,
            radiusAu = body.radiusAu,
            clearanceAu = distanceAu - body.radiusAu,
            nearestFraction = fraction,
            halfAngleRad = halfAngleRad,
            distanceAu = centerDistanceAu,
        )
    }

    /**
     * 单颗天体的命中判定（[blockerFor] + 余量阈值）。
     *
     * @param marginAu 半径之外的余量
     * @return 命中时返回 [PathBlocker]；没命中 / 天体退化时 `null`
     */
    private fun blockerOf(
        shipAu: DoubleVec3,
        unit: DoubleVec3,
        maxDistanceAu: Double,
        body: SkyBodyDatum,
        marginAu: Double,
    ): PathBlocker? {
        val blocker = blockerFor(shipAu, unit, maxDistanceAu, body) ?: return null
        if (blocker.clearanceAu >= marginAu) return null
        return blocker
    }
}

/**
 * 一帧的"跃迁出航绕行"决策（纯数据，日志与断言都读它）。
 *
 * @param active `true` = 正在绕行：调用方必须**禁止升跃迁档**，并按 [aimDirectionUnit] 转向
 * @param aimDirectionUnit 本帧该朝哪飞（单位，系内局部）；`active = false` 时为 `null`
 * @param blocker 正在绕的那颗天体；`active = false` 时为 `null`
 * @param justStarted 本帧刚从"清空"进入"绕行"（只用于打一行日志）
 * @param justCleared 本帧刚从"绕行"回到"清空"（只用于打一行日志）
 * @param isEscape 本帧是**离场段**（径向背离）还是规避段（贴盘面边缘）。
 *   离场段出现在"挡路天体物理半角 > 解锁角"时：贴盘面边缘切出的方向不是径向背离，
 *   船头进不了逃逸锥 ⇒ 升档锁死 ⇒ 亚光速飞不出干扰带（BUG-0192 第五次复现）。
 *   组合根据此把升档放行判据换成"船头离背离方向 ≤ 30°"。
 */
data class DepartureDecision(
    val active: Boolean,
    val aimDirectionUnit: DoubleVec3? = null,
    val blocker: PathBlocker? = null,
    val justStarted: Boolean = false,
    val justCleared: Boolean = false,
    val isEscape: Boolean = false,
)

/**
 * **跃迁出航绕行**的状态机：射线被挡住就绕，清空之后才放行充能。
 *
 * ## 为什么要状态（而不是每帧独立判定）
 *
 * 进/出用两个不同阈值构成滞回：
 * - 进入：`余量 < 0`（真的穿球）；
 * - 退出：`余量 > 退出余量`（默认 2 × 半径的 5%，见 [PathClearance.defaultMarginAu]）。
 *
 * 没有滞回时，船在盘面边缘每帧都会"进 / 出"，档位锁与转向意图同帧互相打回，
 * 表现就是原地抖动（与 BUG-0192 的极限环同一类）。
 *
 * ## 锁定的是哪一颗
 *
 * 进入时记下那颗天体的标签。只要它的余量没有回到安全值，就一直绕它 ——
 * 不去追"当前最挡路的那颗"。否则两颗天体交替成为 worst 时，规避方向会来回翻。
 *
 * ## 两段式：离场（径向背离）→ 规避（贴盘面边缘）
 *
 * [WaypointClearance]（BUG-0192）已经确立了"先径向离场飞出干扰带，再贴盘面规避"的
 * 两段口径。旧版本状态机只做了规避段：挡路天体半角 > 解锁角时，[PathClearance.detourDirectionUnit]
 * 给出的"贴盘面边缘切出"方向**不是径向背离**，船头进不了逃逸锥，升档被锁死 ⇒
 * 亚光速（200 km/s）贴着恒星永远飞不出干扰带（2026-12-12 真机复现：`s2` 恒星旁锁定
 * `s6` 黑洞，出航射线穿过恒星，`余量=-0.001245AU 偏差=85.5° 档位=亚光速` 死锁）。
 *
 * 现在按半角分两段：半角 > [rearmHalfAngleRad] 走径向背离（`isEscape = true`），
 * 半角收进解锁角但仍穿盘面时走贴盘面边缘。退出判据（余量回安全值）两段共用。
 *
 * ## 它不做什么
 *
 * 不发任何意图、不读会话：输入是"船位 + 方向 + 天体表"，输出是"该朝哪飞"。
 * 转向 / 档位 / 杆位仍由组合根按产品入口写，见 `first-principles.mdc` §四。
 */
class DepartureCourse {

    companion object {
        /**
         * 离场段门槛默认值（弧度）：挡路天体物理半角超过它就径向背离，而不是贴盘面规避。
         *
         * 60° 与 `SurfaceProximity.CRUISE_REARM_HALF_ANGLE_RAD`（升档锁的解锁角）**同源**：
         * 半角 > 60° 时升档仍锁着，贴盘面规避出不了逃逸锥（BUG-0192 根因 C 的同一形态）；
         * 所以必须在这一段先径向离场。用 `val` 而非 `const` 是因为 `Math.toRadians` 非编译期常量。
         */
        val DEFAULT_REARM_HALF_ANGLE_RAD: Double = Math.toRadians(60.0)
    }

    /** 正在绕的那颗天体的标签；`null` = 当前没有绕行。 */
    var activeBlockerLabel: String? = null
        private set

    /** 已经绕行的连续段数（调试读数）。 */
    var legsFlown: Int = 0
        private set

    /**
     * 推进一帧。
     *
     * @param shipAu 船位（系内局部，AU）
     * @param departureDirectionUnit 跃迁出航方向（系内局部，不必单位化）
     * @param bodies 当前行星系的天体表
     * @param maxDistanceAu 射线视距上限（AU）
     * @param enterMarginAu 进入阈值（AU）：余量小于它就算挡路；传 0 = 只有真穿球才绕
     * @param exitMarginFraction 退出阈值（以**正在绕的那颗天体半径**为单位）：
     *   余量回到 `半径 × 该比例` 之外才放行。10% 对地球（6371 km）是 637 km 的净空，
     *   对小卫星（100 km）只有 10 km —— 用绝对 AU 会让小卫星要绕出几百倍半径才放行。
     * @param rearmHalfAngleRad 离场段门槛（弧度）：挡路天体半角超过它就径向背离（见类注释）。
     * @return 本帧决策
     */
    fun advance(
        shipAu: DoubleVec3,
        departureDirectionUnit: DoubleVec3,
        bodies: List<SkyBodyDatum>,
        maxDistanceAu: Double,
        enterMarginAu: Double = 0.0,
        exitMarginFraction: Double = 0.10,
        rearmHalfAngleRad: Double = DEFAULT_REARM_HALF_ANGLE_RAD,
    ): DepartureDecision {
        val direction = departureDirectionUnit.normalized()
        val startMargin = if (enterMarginAu.isFinite()) enterMarginAu.coerceAtLeast(0.0) else 0.0
        val exitFraction =
            if (exitMarginFraction.isFinite()) exitMarginFraction.coerceIn(0.0, 1.0) else 0.10
        val blocked = PathClearance.blockersAlongRay(shipAu, direction, bodies, maxDistanceAu, startMargin)
        val latchedLabel = activeBlockerLabel
        if (latchedLabel != null) {
            // 锁定同一颗天体：用它自己的退出阈值判，而不是看本帧 worst 刷新
            val latchedBody = bodies.firstOrNull { it.label == latchedLabel }
            val latched =
                latchedBody?.let { PathClearance.blockerFor(shipAu, direction, maxDistanceAu, it) }
            val exitMarginAu = (latched?.radiusAu ?: 0.0) * exitFraction
            if (latched == null || latched.clearanceAu > exitMarginAu) {
                activeBlockerLabel = null
                return DepartureDecision(active = false, justCleared = true)
            }
            return depart(shipAu, direction, latched, rearmHalfAngleRad)
        }
        val worst = PathClearance.worstOf(blocked) ?: return DepartureDecision(active = false)
        activeBlockerLabel = worst.label
        legsFlown++
        return depart(shipAu, direction, worst, rearmHalfAngleRad).copy(justStarted = true)
    }

    /**
     * 已锁定 [blocker] 时本帧该朝哪飞：半角 > [rearmHalfAngleRad] 径向背离（离场段），
     * 否则贴盘面边缘（规避段）。径向背离几何退化（船与球心重合）时退回规避段。
     */
    private fun depart(
        shipAu: DoubleVec3,
        direction: DoubleVec3,
        blocker: PathBlocker,
        rearmHalfAngleRad: Double,
    ): DepartureDecision {
        val isEscape = blocker.halfAngleRad > rearmHalfAngleRad
        val aim =
            if (isEscape) {
                WaypointClearance.radialOutUnit(shipAu, blocker.centerAu)
                    ?: PathClearance.detourDirectionUnit(shipAu, direction, blocker)
            } else {
                PathClearance.detourDirectionUnit(shipAu, direction, blocker)
            }
        return DepartureDecision(
            active = true,
            aimDirectionUnit = aim,
            blocker = blocker,
            isEscape = isEscape,
        )
    }

    /** 明确清空（换目标 / 离开行星系 / 退出跃迁意图）：下一次从头判定。 */
    fun reset() {
        activeBlockerLabel = null
    }
}
