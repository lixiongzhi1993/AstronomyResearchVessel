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
     * 中心距 [distanceAu] 处的半径 [radiusAu] 天体对应的角半径。
     *
     * @param distanceAu 观察者到天体中心的距离（AU，与 [radiusAu] 同单位）
     * @param radiusAu 天体半径（AU）
     * @return 角半径（度，0..90）
     */
    fun degreesOf(distanceAu: Double, radiusAu: Double): Double {
        if (!(radiusAu > 0.0) || !(distanceAu > 0.0) || !distanceAu.isFinite()) return 0.0
        val ratio = (radiusAu / distanceAu).coerceIn(0.0, 1.0)
        return Math.toDegrees(asin(ratio))
    }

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
