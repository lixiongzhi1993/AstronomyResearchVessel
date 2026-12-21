package com.spacetraveler.portal

import kotlin.math.abs
import kotlin.math.ceil

/**
 * `door walk` 用的**假设眼位轨迹**（调试专用，见 `DebugCommand.DoorWalk`）。
 *
 * ## 为什么两扇门共用这一份
 *
 * 舱内门与舱外门验的是同一条判定链（`PortalDoorTick` → `PortalTraversal`），
 * 若各写一份轨迹，"步长 / 最少帧数 / 最小距离"就会漂成两套，取证日志之间不可比。
 * 这里只放**纯数据推进**，不碰 SDK、不碰 Stage —— JVM 可直接测。
 *
 * ## 语义
 *
 * 沿门的**正面偏移**线性推进：`+` 是正面（舱内门的 `A1`、舱外门的 `B2`）侧，`−` 是背面。
 * 每一帧取一次偏移，`frame` 的自增写在 [offsetAtNext] 里 —— 调用方漏掉自增也不会让轨迹卡住。
 *
 * @param fromOffsetM 起始的正面偏移（米，通常取真实 / 假设眼位的当前偏移）
 * @param toOffsetM 终点的正面偏移（米）
 * @param frames 走完要多少帧（≥ 1）
 */
class PortalDoorWalkTrajectory(
    private val fromOffsetM: Double,
    private val toOffsetM: Double,
    private val frames: Int,
) {

    /** 已经取过几帧。 */
    private var frame: Int = 0

    /** 走完要多少帧（只用于日志，不参与推进）。 */
    val frameCount: Int get() = frames

    /** 还有没有下一帧。 */
    fun hasNext(): Boolean = frame <= frames

    /** 取下一帧的正面偏移（米），并把游标前进一帧。 */
    fun offsetAtNext(): Double {
        val t = if (frames <= 0) 1.0 else (frame.toDouble() / frames).coerceIn(0.0, 1.0)
        frame += 1
        return fromOffsetM + t * (toOffsetM - fromOffsetM)
    }

    companion object {

        /**
         * 每一帧推进的距离（米）。
         *
         * 0.10 m：与"人每帧走 10 cm"同量级（60 fps 下约 6 m/s，是快步），
         * 一次 1.2 m 的走位落在 12 帧上 —— 足够让跨越那一帧的插值有意义，
         * 又不会因为步长太小而要跑几十帧（帧级的采样历史才有意义）。
         */
        const val STEP_M: Double = 0.10

        /** 至少走这么多帧：再少的话跨越前后各只有一两帧，消抖门槛（2 cm）就压不住。 */
        const val MIN_FRAMES: Int = 6

        /** 允许的最小距离（米）：低于它基本等于原地，不会产生跨越。 */
        const val MIN_DISTANCE_M: Double = 0.05

        /**
         * 从当前正面偏移出发，向**背面**推进 [distanceM] 米（负数 = 反方向）。
         *
         * @return `null` = 距离非法（非有限数 / 小于 [MIN_DISTANCE_M]），调用方应拒绝这条指令
         */
        fun towardBack(fromOffsetM: Double, distanceM: Double): PortalDoorWalkTrajectory? {
            if (!distanceM.isFinite() || abs(distanceM) < MIN_DISTANCE_M) return null
            val to = fromOffsetM - distanceM
            val frames = ceil(abs(distanceM) / STEP_M).toInt().coerceAtLeast(MIN_FRAMES)
            return PortalDoorWalkTrajectory(fromOffsetM = fromOffsetM, toOffsetM = to, frames = frames)
        }
    }
}
