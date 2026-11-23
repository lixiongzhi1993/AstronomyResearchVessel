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
 * 组合根每帧问一次：要不要预烘、要不要在 **10 s 退出窗口一开始**就提交程序化天、
 * 窗口前要不要挂一颗「远方目标星系」impostor（小光斑长大，不是第二张天球）。
 *
 * 信标仍由 [WarpExitBeacon] 负责；方位用落点 [LandingSite.centerDirection]，
 * 与船头对准目标一致（ED：到站朝向保持航线）。
 */
object WarpSkyHandoff {

    /**
     * 一帧的天空交接动作。
     *
 * @param prefetchGalaxyId 应后台预烘的目标星系；`null` = 不用烘
 * @param commitProceduralGalaxyId 白闪峰值那一帧、应闪光换上的程序化天星系；`null` = 本帧不提交
     * @param approachImpostor 窗口前的远方星系 impostor；`null` = 清掉 / 不显示
     */
    data class Decision(
        val prefetchGalaxyId: String?,
        val commitProceduralGalaxyId: String?,
        val approachImpostor: ApproachImpostor?,
    )

    /**
     * 跃迁途中正前方的目标星系占位（加法 impostor，不是天空球）。
     *
     * @param galaxyId 目标星系 id（形态/色种子）
     * @param direction 天球方向（通常 = 锁定目标或落点中心方向）
     * @param halfAngleDegrees 半角（度），随接近窗口增大
     * @param progress 0..1，供单测与日志
     */
    data class ApproachImpostor(
        val galaxyId: String,
        val direction: Vec3,
        val halfAngleDegrees: Float,
        val progress: Double,
        /**
         * 亮度倍率 `0..1`：显形段的"光斑变暗"就是靠它。
         *
         * 默认 `1` = 满亮（窗口前的远方星系、光点 / 光斑段）。降到 0 时占位完全消失，
         * 底下的 3D 模型正好露出来。
         */
        val brightness: Float = 1f,
    )

    /**
     * 由飞行/跃迁只读快照算出本帧动作。
     *
     * @param currentGalaxyId 飞船当前所在星系（[WarpLocation.galaxyId]）；虚空为 `null`
     * @param destinationGalaxyId 预测落点所属星系；无法定星系时为 `null`（团外虚空等）
     * @param destinationDirection 目标方向（天球）；`null` 则不画 impostor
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
    ): Decision {
        val needsProcedural =
            destinationGalaxyId != null && destinationGalaxyId != homeGalaxyId
        val prefetch = if (needsProcedural) destinationGalaxyId else null

        val commit =
            if (
                needsProcedural &&
                    skySwapDue &&
                    !overshot &&
                    destinationGalaxyId != alreadyAppliedProceduralGalaxyId
            ) {
                destinationGalaxyId
            } else {
                null
            }

        val impostor =
            if (
                needsProcedural &&
                    isInTransit &&
                    !isWithinCaptureWindow &&
                    !overshot &&
                    destinationDirection != null &&
                    destinationGalaxyId != currentGalaxyId
            ) {
                val progress = approachProgress(matchingSecondsLeft)
                ApproachImpostor(
                    galaxyId = destinationGalaxyId!!,
                    direction = destinationDirection.normalized().let {
                        if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
                    },
                    halfAngleDegrees = approachHalfAngleDegrees(progress),
                    progress = progress,
                )
            } else {
                null
            }

        return Decision(
            prefetchGalaxyId = prefetch,
            commitProceduralGalaxyId = commit,
            approachImpostor = impostor,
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
     * impostor 半角（度）：远点小像素 → 近窗口可读盘面，仍远小于到站恒星 14°。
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

    /** impostor 远点半角（度）。 */
    const val IMPOSTOR_MIN_HALF_ANGLE_DEG = 0.18

    /** impostor 近窗口半角（度）：可读星系盘，不抢信标/恒星。 */
    const val IMPOSTOR_MAX_HALF_ANGLE_DEG = 2.2
}
