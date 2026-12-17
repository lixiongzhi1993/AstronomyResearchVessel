package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import kotlin.math.pow

/**
 * 跃迁途中的**天空交接**决策（纯数据，无 SDK）。
 *
 * ## 行业依据（方案 A：单主球 + 闪光换底）
 *
 * - Elite Dangerous：超空间是加载段，目标星系天球在途中生成，退出时切到新 skybox；
 *   隧道尽头是目标星光点放大（论坛/公开玩法形状，不抄数值）。
 * - Firewatch / Campo Santo：双贴图溶合在细节错位时会鬼影，程序化或单贴图切换更稳。
 * - Halo 5 升降梯：多层 skybox 用遮挡段藏硬切，不靠半透明叠球。
 * - 本项目已定案（`sky-backdrop-and-approach.md` §1.3）：只能「藏」不能「溶」——
 *   禁止双全天球 60% 半透明嵌套。
 *
 * ## 本对象回答什么
 *
 * 按航段决定是否预烘、是否在白闪峰值提交新天空，以及远处立体模型的初始半角。
 *
 * 信标仍由 [WarpExitBeacon] 负责；方位用落点 [LandingSite.centerDirection]，
 * 与船头对准目标一致（ED：到站朝向保持航线）。
 */
object WarpSkyHandoff {

    /** 第一个可见角承接远处立体星系，最后一帧精确接到光斑的起始角。 */
    fun windowPointAngle(baseAngle: Float, secondsLeft: Double, durationSeconds: Double): Float {
        if (durationSeconds <= 0.0 || !durationSeconds.isFinite() || !secondsLeft.isFinite()) return baseAngle
        val span = 1.0 - WarpApproachTimeline.STAR_POINT_END_SECONDS / WarpApproachTimeline.WINDOW_SECONDS
        val t = ((1.0 - secondsLeft / durationSeconds) / span).coerceIn(0.0, 1.0).toFloat()
        return baseAngle + (WarpApproachTimeline.GLARE_START_HALF_ANGLE_DEG - baseAngle) * t * t
    }

    /** 团航段展示整个团，预选的成员星系留到下一程。同星系短跳跳过星系表演。 */
    fun presentationId(clusterId: String?, destinationGalaxyId: String?, currentGalaxyId: String?): String? =
        clusterId ?: destinationGalaxyId?.takeIf { it != currentGalaxyId }

    /** 疾驰退出后只叠少量滚动色光，白闪抬升时收掉。 */
    fun arrivalCurtain(visual: WarpApproachVisual?): Float =
        if (visual == null || visual.skySwapDue) 0f
        else (0.45f + 0.55f * visual.pointFillFraction) * (1f - visual.flashCover)

    data class Decision(
        val prefetchGalaxyId: String?,
        val commitProceduralGalaxyId: String?,
        /** 远处同一颗三维星系的半角。进入表演后由时间线接管。 */
        val distantHalfAngleDeg: Float?,
        val commitClusterId: String? = null,
    )

    /**
     * 由飞行/跃迁只读快照算出本帧动作。
     *
     * @param currentGalaxyId 飞船当前所在星系（[WarpLocation.galaxyId]）；虚空为 `null`
     * @param destinationGalaxyId 预测落点所属星系；无法定星系时为 `null`（团外虚空等）
     * @param destinationDirection 目标方向（天球）；`null` 则不画 远方模型
     * @param homeGalaxyId 母星系（母星系档）；默认银河系
     * @param isInTransit 是否已在跃迁途中
     * @param isWithinCaptureWindow 10 s 退出窗口是否已开
     * @param skySwapDue 本帧是否到了**白闪峰值那一帧**（`WarpApproachTimeline` 的 `SKY_SWAP` 段）：
     *   换天必须藏在这一帧里，而不是窗口一开就换 —— 窗口期窗外还在演"光点 → 光斑 → 模型贴脸"
     * @param overshot 是否已越过目标（越过则不再交接落点天）
     * @param matchingSecondsLeft 距离匹配剩余秒；`null` = 不在匹配段
     * @param alreadyAppliedProceduralGalaxyId 窗外已绑的程序化天星系；未绑为 `null`
     */
    fun decide(
        currentGalaxyId: String?,
        destinationGalaxyId: String?,
        destinationDirection: Vec3?,
        homeGalaxyId: String,
        isInTransit: Boolean,
        isWithinCaptureWindow: Boolean,
        skySwapDue: Boolean = false,
        overshot: Boolean,
        matchingSecondsLeft: Double?,
        alreadyAppliedProceduralGalaxyId: String?,
        clusterId: String? = null,
    ): Decision {
        val needsProcedural =
            destinationGalaxyId != null && destinationGalaxyId != homeGalaxyId
        val prefetch = if (needsProcedural) destinationGalaxyId else null

        val commit =
            if (
                clusterId == null && needsProcedural &&
                    skySwapDue &&
                    !overshot &&
                    destinationGalaxyId != alreadyAppliedProceduralGalaxyId
            ) {
                destinationGalaxyId
            } else {
                null
            }

        val distantHalfAngleDeg = if (
            isInTransit && !isWithinCaptureWindow && !skySwapDue && !overshot &&
            destinationDirection != null && presentationId(clusterId, destinationGalaxyId, currentGalaxyId) != null
        ) {
            approachHalfAngleDegrees(approachProgress(matchingSecondsLeft))
        } else null

        return Decision(
            prefetchGalaxyId = prefetch,
            commitProceduralGalaxyId = commit,
            distantHalfAngleDeg = distantHalfAngleDeg,
            commitClusterId = clusterId?.takeIf { skySwapDue && !overshot },
        )
    }

    /**
     * 窗口前接近进度：匹配段越短越接近 1；尚未匹配则保持低进度。
     *
     * @param matchingSecondsLeft 匹配剩余秒；`null` = 仍在远途
     */
    fun approachProgress(matchingSecondsLeft: Double?): Double {
        if (matchingSecondsLeft == null || !matchingSecondsLeft.isFinite()) {
            return EARLY_TRANSIT_PROGRESS
        }
        if (matchingSecondsLeft <= 0.0) return 0.95
        // matching=10 s → ~0.5；matching→0 → →1（缓入，避免线性跳变）
        val raw = 1.0 / (1.0 + matchingSecondsLeft / MATCHING_HALF_LIFE_SECONDS)
        return raw.coerceIn(EARLY_TRANSIT_PROGRESS, 0.95)
    }

    /**
     * 远方模型 半角（度）：远点小像素 → 近窗口光点，仍远小于到站恒星 14°。
     *
     * @param progress 0..1
     */
    fun approachHalfAngleDegrees(progress: Double): Float {
        val t = progress.coerceIn(0.0, 1.0).pow(1.4)
        return (IMPOSTOR_MIN_HALF_ANGLE_DEG +
            (IMPOSTOR_MAX_HALF_ANGLE_DEG - IMPOSTOR_MIN_HALF_ANGLE_DEG) * t)
            .toFloat()
    }

    /** 远途默认进度：已能看见一个点，但还没「靠近」。 */
    const val EARLY_TRANSIT_PROGRESS = 0.12

    /** 匹配剩余衰减常数（秒）：约等于半程进度对应的剩余时间。 */
    const val MATCHING_HALF_LIFE_SECONDS = 10.0

    /** 远方模型 远点半角（度）。 */
    const val IMPOSTOR_MIN_HALF_ANGLE_DEG = 0.18

    /** 远方模型 近窗口半角（度）：维持点状，结构在窗口内再展开。 */
    const val IMPOSTOR_MAX_HALF_ANGLE_DEG = 0.30
}
