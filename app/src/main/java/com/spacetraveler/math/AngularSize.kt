package com.spacetraveler.math

import kotlin.math.asin

/**
 * 天体在窗外的**角半径**（度）的唯一算法。
 *
 * ## 为什么必须是 `asin` 而不是 `atan`
 *
 * `atan(R/d)` 的天花板是 45°：贴着一颗大天体（或站在地表）时，真实角半径可以到 90°，
 * 用 `atan` 会让"贴近天体"永远长不满视野，画面自己承认没到位。
 * 真实定义是 `asin(R/d)`，这里只实现这一种。
 *
 * ## 为什么距离必须是双精度
 *
 * 30 AU 处 `Float` 的 ULP ≈ 3.6×10⁻⁶ AU ≈ **540 km**。两颗天体相差 0.0026 AU（月球轨道）
 * 时，先把中心点 Float 化再相减，误差已经占掉分离量的 0.14% —— 角径会随"船在哪个位置"
 * 抖一下（缺口 #33 / §3.1 远距 Float）。所以**相减必须在双精度里做**，
 * 只在最后把角度投影成 Float（渲染侧只认 Float，角度量级 0..90，无精度问题）。
 *
 * ## 边界
 *
 * - `radius ≤ 0` 或 `distance` 非有限/非正：返回 0（调用方另行 coerce 到最小可见角）；
 * - `radius ≥ distance`（船在天体内部 / 贴地）：返回 90°，**不**返回 NaN。
 */
object AngularSize {

    /**
     * 角半径（弧度）的唯一算法：`asin(ratio)`。
     *
     * 这是本文件所有重载的**唯一实现**。`universe` / `surface` / `celestial` / `lighting`
     * 的角径量（日盘、impostor、地表画距、深度压缩）都从这里出发，
     * 不允许再出现第二份 `asin(r/d)` 或 `atan(r/d)`（审查 R12：曾有 5 份并行实现）。
     *
     * @param ratio 半径 / 距离（无量纲）
     * @return 角半径（弧度，`0..π/2`）；非有限或 ≤ 0 时返回 0
     */
    fun radiansOfRatio(ratio: Double): Double {
        if (!ratio.isFinite() || ratio <= 0.0) return 0.0
        return asin(ratio.coerceAtMost(1.0))
    }

    /**
     * 角半径（弧度）：`asin(radius / distance)`。
     *
     * @param distance 观察者到球心（与 [radius] 同单位，必须 > 0）
     * @param radius 球半径（必须 > 0）
     * @return 角半径（弧度，`0..π/2`）；任一入参非有限或非正时返回 0
     */
    fun radiansOf(distance: Double, radius: Double): Double {
        if (!(radius > 0.0) || !radius.isFinite()) return 0.0
        if (!(distance > 0.0) || !distance.isFinite()) return 0.0
        return radiansOfRatio(radius / distance)
    }

    /**
     * 角半径（度）：[radiansOfRatio] 的角度版本，供只吃度的渲染端口使用。
     *
     * @param ratio 半径 / 距离（无量纲）
     * @return 角半径（度，`0..90`）
     */
    fun degreesOfRatio(ratio: Double): Double = Math.toDegrees(radiansOfRatio(ratio))

    /**
     * 中心距 [distanceAu] 处的半径 [radiusAu] 天体对应的角半径。
     *
     * @param distanceAu 观察者到天体中心的距离（AU，与 [radiusAu] 同单位）
     * @param radiusAu 天体半径（AU）
     * @return 角半径（度，0..90）
     */
    fun degreesOf(distanceAu: Double, radiusAu: Double): Double =
        Math.toDegrees(radiansOf(distanceAu, radiusAu))

    /**
     * 以**双精度偏移**给出角半径：`offsetAu = 天体中心 − 观察者`（AU）。
     *
     * 这是产品路径该用的重载 —— 直接传偏移而不是先 Float 化中心点，见类注释。
     *
     * @param offsetAu 观察者到天体中心的偏移（AU，不要求单位长度）
     * @param radiusAu 天体半径（AU）
     * @return 角半径（度，0..90）
     */
    fun degreesOf(offsetAu: DoubleVec3, radiusAu: Double): Double =
        degreesOf(offsetAu.length(), radiusAu)
}
