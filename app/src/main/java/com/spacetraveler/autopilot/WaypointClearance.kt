package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 参与"视野遮挡"判定的一个天体。
 *
 * @param label 显示名（只进日志 / 读数，不参与数学）
 * @param centerAu 天体中心（系内局部坐标，AU）
 * @param radiusAu 天体半径（AU，与近域碰撞用的同一个数）
 */
data class SkyBodyDatum(
    val label: String,
    val centerAu: DoubleVec3,
    val radiusAu: Double,
)

/**
 * 本帧占视野最大的那颗天体（= 挡住指向的那一颗）。
 *
 * @param label 显示名
 * @param centerAu 天体中心（系内局部）
 * @param radiusAu 天体半径（AU）
 * @param halfAngleRad 物理半角（弧度，`asin(R/d)`；船在天体内部时按 `π/2` 处理）
 */
data class SkyObstruction(
    val label: String,
    val centerAu: DoubleVec3,
    val radiusAu: Double,
    val halfAngleRad: Double,
)

/**
 * 巡航途中"别把船头指进天体盘面"的纯几何（BUG-0192 的结构性修法）。
 *
 * ## 它解决什么（2026-11-25 第三次复现）
 *
 * 多级跃迁抵达太阳系后，船停在主星干扰范围内（半角 75.8°，离表面约 3.3 万 km），
 * 而下一个航点（地球）的直线方向**穿过日面**。旧的导航控制器只做一件事：
 * 沿"船 → 目标"直线指向。于是：
 *
 * 1. 船头指进日面 ⇒ 逃逸锥判否（`船头·背离 = −0.81`）⇒ 升档锁死；
 * 2. 亚光速 190 km/s 要飞 74 000 km 才能让半角从 72.5° 降到解锁角 60°（约 370 s）；
 * 3. `face escape` 手动进入逃逸锥后，下一帧导航控制器又把船头拧回目标 ⇒ 又锁死；
 * 4. 180 s 无进展超时，航点被判"不可达"跳过。
 *
 * 结构修法分两段，**都在本对象里，可纯 JVM 单测**：
 *
 * | 段 | 触发 | 朝哪飞 |
 * | --- | --- | --- |
 * | 离场（ESCAPE） | 遮挡天体半角 > 解锁角 60°，且遮挡天体**不是**航点 | 径向背离遮挡天体 |
 * | 规避（DETOUR） | 已出干扰带，但"船 → 瞄准点"的直线仍穿过遮挡盘面 | 贴着盘面边缘切出的方向 |
 *
 * ## 为什么"遮挡天体不是航点"是硬条件
 *
 * 逼近目标天体本身时（例如降落地球），遮挡天体就是航点 —— 这时"径向背离"正好是反方向，
 * 会把船推离目标、永远落不了地。那一段由 `WaypointAim` 的 80° 安全锥与
 * 到达交接（进入接近壳）负责，不归本对象管。
 *
 * ## 为什么不需要锁存状态
 *
 * 离场段的退出条件是"半角 ≤ 60°"，本身就是 12.5° 宽的滞回（进入 72.5°、退出 60°），
 * 不依赖船头朝向。旧实现用"船头是否在逃逸锥内"当条件，转身就会掉出去（那正是
 * `face escape` 被下一帧覆盖的机制），所以这里**不看船头**。
 */
object WaypointClearance {

    /**
     * 规避方向的余量（度）：瞄准方向至少要离开遮挡盘边缘这么多。
     *
     * 3° 的来源：转向死区 1.0°（`ApproachSteering`）+ 帧间位移造成的视差（近星处一帧
     * 亚光速 200 km/s × 16 ms = 3.2 km，在 0.005 AU 处约 0.09°）+ 1° 浮点余量。
     * 再小会在盘面边缘抖动，再大则无谓地多绕。
     */
    const val CLEARANCE_MARGIN_DEGREES = 3.0

    /** 判零阈值（与 `WaypointAim` / `GroundTrackAlign` 同一量级）。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /**
     * "两个中心是同一颗天体"的判据容差（AU）。
     *
     * 1e-6 AU ≈ 150 km：远小于任何两颗天体之间的距离（最小的是密近双星，也在 10⁴ km 以上），
     * 又大于 `Float` 在 1 AU 处的 ULP（约 9 km）与坐标搬运带来的末位误差。
     */
    private const val SAME_BODY_TOLERANCE_AU = 1e-6

    /**
     * 挑出本帧**占视野最大**的天体（物理半角最大者）。
     *
     * @param shipAu 船位（系内局部，AU）
     * @param bodies 参与判定的天体（主星 + 行星 + 卫星）
     * @return 遮挡天体；`bodies` 为空或全部退化时返回 `null`
     */
    fun obstructerOf(shipAu: DoubleVec3, bodies: List<SkyBodyDatum>): SkyObstruction? {
        var best: SkyObstruction? = null
        for (body in bodies) {
            if (!(body.radiusAu > 0.0) || !body.radiusAu.isFinite()) continue
            val distanceAu = (body.centerAu - shipAu).length()
            if (!distanceAu.isFinite()) continue
            val halfAngleRad =
                if (distanceAu <= body.radiusAu) {
                    // 船在天体内部（只可能出现在调试摆位里）：视为铺满视野
                    Math.PI / 2.0
                } else {
                    asin((body.radiusAu / distanceAu).coerceIn(0.0, 1.0))
                }
            if (best == null || halfAngleRad > best.halfAngleRad) {
                best = SkyObstruction(body.label, body.centerAu, body.radiusAu, halfAngleRad)
            }
        }
        return best
    }

    /** 两个中心是否指同一颗天体（见 [SAME_BODY_TOLERANCE_AU]）。 */
    fun isSameBody(firstCenterAu: DoubleVec3, secondCenterAu: DoubleVec3): Boolean =
        (firstCenterAu - secondCenterAu).length() <= SAME_BODY_TOLERANCE_AU

    /** 船相对天体中心的**径向背离**方向（单位）；船与中心重合时返回 `null`。 */
    fun radialOutUnit(shipAu: DoubleVec3, bodyCenterAu: DoubleVec3): DoubleVec3? {
        val out = shipAu - bodyCenterAu
        if (out.lengthSquared() < DEGENERATE_EPSILON) return null
        return out.normalized()
    }

    /**
     * 本帧要不要飞"径向离场"段，要飞就返回朝哪飞。
     *
     * 三个条件必须同时成立：①有遮挡天体；②遮挡天体**不是**航点（否则是在逼近目标本身）；
     * ③遮挡天体半角**大于**解锁角（说明还在干扰带里，直线指向必然持续锁死升档）。
     *
     * @param shipAu 船位（系内局部，AU）
     * @param obstruction [obstructerOf] 的结果
     * @param targetCenterAu 当前航点的天体中心（AU）
     * @param rearmHalfAngleRad 解锁角（弧度）：遮挡天体半角大于它才需要离场
     * @return 离场方向（单位，系内局部）；不需要离场时返回 `null`
     */
    fun escapeDirectionOf(
        shipAu: DoubleVec3,
        obstruction: SkyObstruction?,
        targetCenterAu: DoubleVec3,
        rearmHalfAngleRad: Double,
    ): DoubleVec3? {
        if (obstruction == null) return null
        if (isSameBody(obstruction.centerAu, targetCenterAu)) return null
        if (!(obstruction.halfAngleRad > rearmHalfAngleRad)) return null
        return radialOutUnit(shipAu, obstruction.centerAu)
    }

    /**
     * "朝目标但不穿盘面"的方向。
     *
     * ## 几何
     *
     * 设 `a` = 背离遮挡天体的单位向量，"禁止区"是 `d·a < −cos(θ)` 的球冠
     * （θ = 半角 + 余量）。目标方向 `u` 若已在禁止区外，原样返回；否则取
     * `u` 在 `a` 的垂面内的分量 `p`，沿 `(a, p)` 张成的平面走到球冠边界：
     *
     * ```
     * d = −cos(θ)·a + sin(θ)·p̂
     * ```
     *
     * 这是"离目标最近、又不进盘面"的那个方向（球面上的一步旋转），所以航迹在一帧内
     * 只转最小的角度，不会为了躲一颗小行星把整段航线推翻。
     *
     * @param towardTargetUnit 船 → 瞄准点的方向（不必单位化）
     * @param awayFromBodyUnit 船 → 背离遮挡天体（不必单位化）
     * @param halfAngleRad 遮挡天体物理半角（弧度）
     * @param marginDegrees 盘面外余量（度）
     * @return 规避方向（单位）；输入退化时返回 `null`（调用方保持原方向）
     */
    fun clearingDirectionUnit(
        towardTargetUnit: DoubleVec3,
        awayFromBodyUnit: DoubleVec3,
        halfAngleRad: Double,
        marginDegrees: Double = CLEARANCE_MARGIN_DEGREES,
    ): DoubleVec3? {
        val target = towardTargetUnit.normalized()
        val away = awayFromBodyUnit.normalized()
        if (target.lengthSquared() < DEGENERATE_EPSILON) return null
        if (away.lengthSquared() < DEGENERATE_EPSILON) return null
        val halfAngle = if (halfAngleRad.isFinite()) halfAngleRad.coerceIn(0.0, Math.PI) else 0.0
        val margin = Math.toRadians(if (marginDegrees.isFinite()) marginDegrees else CLEARANCE_MARGIN_DEGREES)
        val limit = (halfAngle + margin).coerceIn(0.0, Math.PI)
        val boundaryDot = -cos(limit)
        // 已在禁止区外：直接瞄目标（最常见的路径，也保证"没遮挡时行为与旧版逐位相同"）
        if (target.dot(away) >= boundaryDot) return target
        // 目标方向在垂面内的分量；退化（目标方向几乎与 a 共线）时随便取一个垂向
        val perpendicular = target - away * target.dot(away)
        val perpendicularUnit =
            if (perpendicular.lengthSquared() < DEGENERATE_EPSILON) {
                anyPerpendicularUnit(away) ?: return null
            } else {
                perpendicular.normalized()
            }
        val direction = away * boundaryDot + perpendicularUnit * sin(limit)
        if (direction.lengthSquared() < DEGENERATE_EPSILON) return null
        return direction.normalized()
    }

    /**
     * 与 [axis] 垂直的任意单位向量（取绝对值最小的坐标轴做叉积，最稳定）。
     *
     * @param axis 单位向量
     * @return 垂向；[axis] 退化时返回 `null`
     */
    private fun anyPerpendicularUnit(axis: DoubleVec3): DoubleVec3? {
        if (axis.lengthSquared() < DEGENERATE_EPSILON) return null
        val helper =
            when {
                kotlin.math.abs(axis.x) <= kotlin.math.abs(axis.y) &&
                    kotlin.math.abs(axis.x) <= kotlin.math.abs(axis.z) -> DoubleVec3.AXIS_X
                kotlin.math.abs(axis.y) <= kotlin.math.abs(axis.z) -> DoubleVec3(0.0, 1.0, 0.0)
                else -> DoubleVec3(0.0, 0.0, 1.0)
            }
        val perpendicular = DoubleVec3.cross(axis, helper)
        if (perpendicular.lengthSquared() < DEGENERATE_EPSILON) return null
        return perpendicular.normalized()
    }

    /**
     * 两个方向之间的夹角（度）；任一退化时返回 `NaN`（只用于读数，不参与判定）。
     */
    fun angleDegreesBetween(first: DoubleVec3, second: DoubleVec3): Double {
        val a = first.normalized()
        val b = second.normalized()
        if (a.lengthSquared() < DEGENERATE_EPSILON || b.lengthSquared() < DEGENERATE_EPSILON) {
            return Double.NaN
        }
        return Math.toDegrees(acos(a.dot(b).coerceIn(-1.0, 1.0)))
    }

    /** 单位向量的模长（单测断言用；正常运行路径不需要）。 */
    internal fun lengthOf(direction: DoubleVec3): Double = sqrt(direction.lengthSquared())
}
