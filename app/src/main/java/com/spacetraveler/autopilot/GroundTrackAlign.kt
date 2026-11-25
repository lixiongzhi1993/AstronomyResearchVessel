package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * **落点方位对准**的纯几何：两点之间的大圆距离，以及"沿大圆朝目标走一步"。
 *
 * ## 为什么需要它（BUG-0191）
 *
 * 航线航点里写了 `(纬度, 经度)`，但接近与降落两处从来没有读过它 —— 船到哪颗天体
 * 就在**它当时正下方**那块地降落。实测 `LAND|地球|0.0|25.0` 停在 `−7.55° / 135.81°`，
 * 与请求点差 111° 经度。
 *
 * 修法不是"瞬移到目标点"，而是把它做成一段**看得见的连续运动学**：
 * 接近段先在高空横向对准落点（速度仍受 `ReactionSpeedLaw` 约束），对上了再垂直下降。
 * 于是需要两件可断言的几何：还剩多少米、这一帧朝哪儿挪。
 *
 * ## 坐标系与单位
 *
 * - 输入输出都是**天体固定系 / 系内局部**的单位方向（本项目里两者同基，见 `SkyToBodyFrame`）；
 * - 距离单位是米，`radiusM` 是天体半径（米）；
 * - 角度内部用弧度，只有对外读数用度。
 *
 * ## 它不做什么
 *
 * - 不决定速度（速度律在 `SurfaceApproach` 的调用点，仍走 `ReactionSpeedLaw`）；
 * - 不改船位、不改姿态、不认识天体标签 —— 只回答"方向怎么转"。
 */
object GroundTrackAlign {

    /** 判零阈值（方向向量长度平方）：与 `SurfaceGeometry` 同一量级。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /**
     * 两个方向之间的夹角（度）。
     *
     * @param fromUnit 起始方向（不必单位化）
     * @param toUnit 目标方向（不必单位化）
     * @return `[0, 180]` 度；任一输入退化时返回 0（"当作已对准"，不让读数把流程卡死）
     */
    fun angularSeparationDegrees(fromUnit: DoubleVec3, toUnit: DoubleVec3): Double {
        val a = fromUnit.normalized()
        val b = toUnit.normalized()
        if (a.lengthSquared() < DEGENERATE_EPSILON || b.lengthSquared() < DEGENERATE_EPSILON) {
            return 0.0
        }
        val dot = DoubleVec3.dot(a, b).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot))
    }

    /**
     * 沿地表大圆的剩余距离（米）。
     *
     * 用"夹角 × 半径"而不是弦长：降落关心的是**地面上还要走多远**，
     * 弦长在接近 180° 时会把 20 000 km 报成 12 700 km。
     *
     * @param fromUnit 当前位置方向（单位）
     * @param toUnit 目标落点方向（单位）
     * @param radiusM 球半径（米）；非正 / 非有限时返回 [Double.NaN]（"不知道"）
     */
    fun arcDistanceM(fromUnit: DoubleVec3, toUnit: DoubleVec3, radiusM: Double): Double {
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return Double.NaN
        val degrees = angularSeparationDegrees(fromUnit, toUnit)
        return Math.toRadians(degrees) * radiusM
    }

    /**
     * 从 [fromUnit] 沿大圆朝 [toUnit] 走 [stepM] 米后的方向。
     *
     * ## 为什么用精确旋转而不是"线性插值再归一"
     *
     * 线性插值 `(from + to·t).normalized()` 在 90° 附近会让角速度前慢后快，
     * 也就是"对准到一半突然加速"；落点对准要跨几十度，必须用球面旋转（Rodrigues）。
     *
     * ## 边界
     *
     * - `stepM` ≥ 剩余弧长 ⇒ 直接返回 [toUnit]（不越过目标，避免来回穿）；
     * - 同向 / 反向：同向返回目标；反向（180°）没有唯一大圆，绕一个人为选的垂直轴转，
     *   仍然只转这一帧的那一步（下一帧重新判方向）；
     * - 任一输入退化 / `radiusM` 非法 ⇒ 原样返回起始方向（不动，而不是给一个随机方向）。
     *
     * @param fromUnit 当前方向（不必单位化）
     * @param toUnit 目标方向（不必单位化）
     * @param stepM 这一帧要走的距离（米）；≤ 0 / 非有限时不动
     * @param radiusM 球半径（米，> 0）
     * @return 走一步之后的**单位**方向
     */
    fun stepToward(
        fromUnit: DoubleVec3,
        toUnit: DoubleVec3,
        stepM: Double,
        radiusM: Double,
    ): DoubleVec3 {
        val from = fromUnit.normalized()
        val to = toUnit.normalized()
        if (from.lengthSquared() < DEGENERATE_EPSILON) return to
        if (to.lengthSquared() < DEGENERATE_EPSILON) return from
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return from
        if (!stepM.isFinite() || stepM <= 0.0) return from

        val dot = DoubleVec3.dot(from, to).coerceIn(-1.0, 1.0)
        val separationRad = acos(dot)
        if (!(separationRad > 0.0)) return to
        val maxStepRad = stepM / radiusM
        if (maxStepRad >= separationRad) return to

        // 旋转轴 = from × to；两者共线时它退化为零向量（同向已在上面的 `!> 0` 分支返回，
        // 只剩 180° 反向这一种），此时挑一个与 from 垂直的轴兜底。
        var axis = DoubleVec3.cross(from, to)
        if (axis.lengthSquared() < DEGENERATE_EPSILON) {
            val helper = if (abs(from.x) < 0.9) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
            axis = DoubleVec3.cross(from, helper)
        }
        val axisUnit = axis.normalized()
        if (axisUnit.lengthSquared() < DEGENERATE_EPSILON) return to
        val tangent = DoubleVec3.cross(axisUnit, from)
        return (from * cos(maxStepRad) + tangent * sin(maxStepRad)).normalized()
    }
}
