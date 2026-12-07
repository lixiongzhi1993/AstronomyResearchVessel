package com.spacetraveler.star

import kotlin.math.atan
import kotlin.math.tan

/**
 * 抵达时的**逼近时间线**：光球半径恒定，变的只有"眼睛到天体中心的距离"。
 *
 * ## 为什么不能继续"放大半径"
 *
 * 旧实现（`PortholeSpace.setStarApparentScale` → `StarLayerLayout.placementOf`）把距离钉在
 * 14.3 m、只把半径从 `0.05 R` 放大到 `R`。单眼画面里这等价于逼近 —— 张角序列一样 ——
 * 但**视差不会跟着变**：天体在整段动画里都"贴在 14.3 m 处膨胀"，侧头 0.3 m 它就横移 1.2°，
 * 而真实的天体在起点应该几乎不动（`docs/design/sky-backdrop-and-approach.md` §3.2）。
 *
 * 反过来：**半径与距离同乘一个 `k` 时张角完全不变**。所以只要把动画量从半径换成距离，
 * 张角序列可以做到与旧实现逐帧一致（`StarApproachTest` 锁住这条），改的只有视差。
 *
 * ```
 * 张角 θ = atan(R / d)        旧：R(t) 变、d 恒定
 *                             新：R 恒定、d(t) 变
 * ```
 *
 * ## 距离怎么随时间走
 *
 * `d(1) = arrival`，`d(0) = start`，中间按**旧动画的角径曲线**反推：
 *
 * ```
 * scale(p) = s0 + (1 − s0) · ease(p)      // s0 = arrival / start，即起点角径占终点的比例
 * d(p)     = arrival / scale(p)
 * ```
 *
 * 于是 `θ(p) = atan(R / d(p)) = atan(R · scale(p) / arrival)` —— 与旧实现逐帧相同。
 *
 * 为什么不直接用"对数线性"（§3.7 的建议）：那会改变角径曲线本身，玩家看到的动画会变，
 * 而阶段 E 的验收判据是"角度序列与旧实现一致"（这样才能证明只改了视差）。曲线与视差
 * 是两件事，先只改后者。
 *
 * @param radiusM 光球渲染半径（米，恒定；各层尺寸都由它派生）
 * @param arrivalDistanceM 到站时眼睛到天体中心的距离（米，> 0）
 * @param startDistanceM 起点距离（米，≥ [arrivalDistanceM]；由起点角径反算，可被远平面预算封顶）
 */
data class StarApproach(
    val radiusM: Double,
    val arrivalDistanceM: Double,
    val startDistanceM: Double,
) {

    init {
        require(radiusM > 0.0 && radiusM.isFinite()) { "光球渲染半径必须为正的有限值：$radiusM" }
        require(arrivalDistanceM > 0.0 && arrivalDistanceM.isFinite()) {
            "到站距离必须为正的有限值：$arrivalDistanceM"
        }
        require(startDistanceM >= arrivalDistanceM && startDistanceM.isFinite()) {
            "起点距离不能小于到站距离：start=$startDistanceM arrival=$arrivalDistanceM"
        }
    }

    /** 起点半角（度）：动画第一帧天体在窗面上的大小。 */
    val startHalfAngleDegrees: Double get() = halfAngleDegreesAt(startDistanceM)

    /** 到站半角（度）：动画最后一帧的大小，也是"满尺寸"的定义。 */
    val arrivalHalfAngleDegrees: Double get() = halfAngleDegreesAt(arrivalDistanceM)

    /**
     * 起点距离相对到站距离的倍数（≥ 1）。
     *
     * 1 表示"起点就是到站"（起点被远平面预算压到没有动画空间），日志里据此判断
     * 逼近动画是否真的有效；等价于旧实现里的 `1 / 起点缩放`。
     */
    val distanceRatio: Double get() = startDistanceM / arrivalDistanceM

    /**
     * 某个进度下的眼睛距离（米）。
     *
     * @param progress 0 = 起点（远）、1 = 到站；越界会被夹住（丢帧不会把距离算成负数）
     * @return 单调不增的距离（米）；`progress ≥ 1` 时恒等于 [arrivalDistanceM]
     */
    fun distanceAt(progress: Double): Double {
        if (!progress.isFinite()) return arrivalDistanceM
        val clamped = progress.coerceIn(0.0, 1.0)
        val startScale = arrivalDistanceM / startDistanceM
        val eased = easeOutCubic(clamped)
        val scale = startScale + (1.0 - startScale) * eased
        return arrivalDistanceM / scale
    }

    /**
     * 给定眼睛距离时的半角（度）。
     *
     * 用 `atan` 而不是"角径 ∝ 1/d"：14° 时两者差 3%，而窗面上量到的就是 atan。
     *
     * @param distanceM 眼睛到天体中心的距离（米，> 0）；非正或非有限值返回 90（退化成"贴脸"）
     */
    fun halfAngleDegreesAt(distanceM: Double): Double {
        if (!(distanceM > 0.0) || !distanceM.isFinite()) return 90.0
        return Math.toDegrees(atan(radiusM / distanceM))
    }

    companion object {

        /**
         * 按"到站半角 + 起点缩放"生成一条时间线。
         *
         * @param arrivalHalfAngleDegrees 到站半角（度，> 0，< 90）
         * @param arrivalDistanceM 到站时眼睛到天体中心的距离（米，> 0）
         * @param startScale 起点角径占到站的比例（0–1，不含 0）；0.05 ≈ 0.7° / 14°
         * @param maxStartDistanceM 起点距离上限（米）：远平面预算。起点按角径反算出来的距离
         *   若超过它就被压到这里，代价是起点角径变大（**宁可起点大一点，也不要让天体被裁掉**）
         */
        fun forArrival(
            arrivalHalfAngleDegrees: Double,
            arrivalDistanceM: Double,
            startScale: Double = DEFAULT_START_SCALE,
            maxStartDistanceM: Double = Double.MAX_VALUE,
        ): StarApproach {
            require(arrivalHalfAngleDegrees > 0.0 && arrivalHalfAngleDegrees < 90.0) {
                "到站半角必须在 (0, 90) 度之间：$arrivalHalfAngleDegrees"
            }
            require(arrivalDistanceM > 0.0 && arrivalDistanceM.isFinite()) {
                "到站距离必须为正的有限值：$arrivalDistanceM"
            }
            require(startScale > 0.0 && startScale <= 1.0) { "起点缩放必须在 (0, 1] 之间：$startScale" }
            require(maxStartDistanceM >= arrivalDistanceM) {
                "远平面预算不能小于到站距离：max=$maxStartDistanceM arrival=$arrivalDistanceM"
            }
            val radiusM = tan(Math.toRadians(arrivalHalfAngleDegrees)) * arrivalDistanceM
            val idealStartDistanceM = arrivalDistanceM / startScale
            return StarApproach(
                radiusM = radiusM,
                arrivalDistanceM = arrivalDistanceM,
                startDistanceM = minOf(idealStartDistanceM, maxStartDistanceM),
            )
        }

        /**
         * 起点角径占到站的比例。
         *
         * 0.05 的原值来自旧实现（`STAR_ARRIVAL_ZOOM_START_SCALE`）：14° × 0.05 ≈ 0.7°，
         * 在窗面上是一个"看得见但不占视野"的亮盘。再小（0.02 ≈ 0.28°）就只剩几个像素，
         * 读不出"有个天体正在靠近"。
         */
        const val DEFAULT_START_SCALE = 0.05

        /**
         * 三次缓出：`1 − (1 − p)³`。
         *
         * 与旧放大动画用的是同一条曲线（快起慢收）：开头的"唰"一下最像飞船正在抵近，
         * 收尾放慢才能停在可读的画面上。**改这条曲线等于改观感**，要单独写修改报告。
         */
        private fun easeOutCubic(progress: Double): Double {
            val remaining = 1.0 - progress
            return 1.0 - remaining * remaining * remaining
        }
    }
}
