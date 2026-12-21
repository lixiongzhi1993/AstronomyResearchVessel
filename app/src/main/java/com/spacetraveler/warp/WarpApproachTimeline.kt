package com.spacetraveler.warp

import com.spacetraveler.math.StructureApproachGeometry
import kotlin.math.atan
import kotlin.math.tan

/**
 * 跃迁逼近的六段（`galaxy-model-and-approach.md` §3）。
 *
 * | 段 | 剩余秒 | 画面 |
 * | --- | --- | --- |
 * | [STAR_POINT] | 10.0 → 6.0 | 正前方一个光点，角径随距离变大 |
 * | [GLARE_COVER] | 6.0 → 3.0 | 同一颗三维星系从光点连续长到显形尺寸 |
 * | [MODEL_REVEAL] | 3.0 → 2.4 | 立体星系的曝光从峰值降到正常 |
 * | [IN_FACE] | 2.4 → 0.6 | 模型**原地放大**到边缘出框（距离固定），同时增强径向拖迹到 [IN_FACE_STRETCH] |
 * | [STREAK_FLASH] | 0.6 → 0.05 | 星点沿视线拉成光束（继续拉到 [STREAK_STRETCH]）+ 白光抬盖 |
 * | [SKY_SWAP] | 0.05 → 0 | 白闪峰值那一帧换天、隐藏模型 |
 *
 * 后三段（[IN_FACE] / [STREAK_FLASH] / [SKY_SWAP]）是**一套"换底"表演**：模型原地放大把视野铺满、
 * 拉线把注意力拽到中心、白闪把换天那一下藏起来。所以它们只在**本段真的会换天**时播；
 * 不换天的到站（窗外天空不变）走 [PASS_THROUGH] 占住同一段时间
 * —— 否则就是"白闪之后什么都没变"，玩家读成同一次抵达重播（BUG-0159）。
 *
 * @property labelZh 中文名（日志 `WARP-APPROACH` 用）
 */
enum class WarpApproachStage(val labelZh: String) {
    STAR_POINT("光点"),
    GLARE_COVER("立体放大"),
    MODEL_REVEAL("曝光回落"),
    IN_FACE("原地放大"),
    STREAK_FLASH("拉线闪白"),
    SKY_SWAP("换天"),

    /**
     * 不换天的到站：模型在显形距离上**原地放大**，直到本段时钟走完。
     *
     * 占的是 [IN_FACE] 起的那段时间（默认 2.4 s → 0）；不拉线、不白闪、不换天。
     * 形态上与"会换天"的到站**明显不同**（没有白光收尾），这就是两层之间的可辨识差异。
     */
    PASS_THROUGH("过站"),
}

/**
 * 某一帧的逼近视觉参数（纯数据，渲染层照着画）。
 *
 * 所有角度是**半角**（度），所有距离是**米**，方位由调用方另给 —— 本类不知道目标在天上哪个方向。
 *
 * @param stage 当前所处的段
 * @param secondsLeft 逼近时钟剩余秒（10 → 0）；窗口没开时为 [WarpApproachTimeline.NO_CLOCK]
 * @param modelVisible 模型是否可见（建好之后才可能为真）
 * @param modelDistanceM 模型中心到眼睛的距离（米）：当前背景球半径
 * @param modelScale 模型的均匀放大倍率（`1` = 原始盘半径；第 ④ 段从 1 涨到 [WarpApproachTimeline.IN_FACE_SCALE]）
 * @param pointFillFraction 点云填充进度 `0..1`：适配层按它逐层放出更暗的星点（见 `GalaxyPointLod`）
 * @param modelExposure 模型曝光倍率（第 ③ 段从 2.5 降到 1.0）
 * @param modelStretch 模型径向拖迹的强度（"向后拉伸扭曲"：放大段 1→[IN_FACE_STRETCH]、拉线段再拉到 [STREAK_STRETCH]）
 * @param flashCover 白光遮盖 `0..1`（第 ⑤ 段抬盖；换天那一帧为 1）
 * @param skySwapDue 这一帧是否该提交换天（只有第 ⑥ 段为真）
 */
data class WarpApproachVisual(
    val stage: WarpApproachStage,
    val secondsLeft: Double,
    val modelVisible: Boolean,
    val modelDistanceM: Float,
    val modelScale: Float,
    val pointFillFraction: Float,
    val modelExposure: Float,
    val modelStretch: Float,
    val flashCover: Float,
    val skySwapDue: Boolean,
)

/**
 * 跃迁逼近的**纯函数时间线**：把"还剩几秒退出窗口"换算成每一段该画什么。
 *
 * ## 为什么是纯函数
 *
 * 六段的边界（10 / 6 / 3 / 2.4 / 0.6 / 0.05）是**设计值**，不是手感参数；
 * 它们决定"模型什么时候出现""白闪什么时候打"。写进渲染循环里就再也测不了 ——
 * 模拟器 Stage 的帧循环在头姿静止时只有约 1 Hz（KB C31），靠截图看边界必然错过。
 * 做成纯函数之后 `WarpApproachTimelineTest` 能把每条边界钉在两帧之内。
 *
 * ## 时钟从哪来
 *
 * 就是那 10 秒退出窗口（`WarpTransit.COUNTDOWN_SECONDS`）。航点（团 / 星系）与终点
 * （行星系）共用同一个时钟：航点不打开"手动退出"的语义，但那 10 秒仍然是
 * "飞船停在目标门口"的 10 秒，正好当逼近时钟用。
 *
 * 盘心始终在当前背景球面，半角在参考空间中计算。适配层用实际眼距与参考眼距之比
 * 同步缩放盘面和点云，各深度层在同一视角下展开。
 */
object WarpApproachTimeline {

    /** 逼近时钟总长（秒），与退出窗口同值。 */
    const val WINDOW_SECONDS = 10.0

    /** 光点段结束（秒）。 */
    const val STAR_POINT_END_SECONDS = 6.0

    /** 立体放大段结束（秒），此后曝光逐渐回落。 */
    const val GLARE_END_SECONDS = 3.0

    /** 显形段结束（秒）：此后开始原地放大。 */
    const val REVEAL_END_SECONDS = 2.4

    /** 贴脸段（原地放大）结束（秒）：此后开始拉线与白闪。 */
    const val FACE_END_SECONDS = 0.6

    /** 白闪结束（秒）：最后这几十毫秒是换天窗口。 */
    const val FLASH_END_SECONDS = 0.05

    /**
     * 没有逼近时钟时的占位秒数（窗口还没开）。
     *
     * 用 10.0 而不是 0：0 会被读成"已经到了、该换天"。
     */
    const val NO_CLOCK = WINDOW_SECONDS

    /** 网格参考尺寸。停靠和离别仍用原标尺，跃迁的实际距离由天空球提供。 */
    const val MODEL_DISK_RADIUS_M = StructureApproachGeometry.REFERENCE_RADIUS_M
    const val MODEL_REVEAL_DISTANCE_M = StructureApproachGeometry.REFERENCE_DISTANCE_M
    const val IN_FACE_FOV_DEGREES = StructureApproachGeometry.FULL_ANGLE_DEG
    const val IN_FACE_HALF_ANGLE_DEG = IN_FACE_FOV_DEGREES / 2f
    val IN_FACE_SCALE = StructureApproachGeometry.terminalRadiusM / MODEL_DISK_RADIUS_M

    /** 光点长到这个半角后继续放大到原始盘面尺寸。 */
    const val GLARE_START_HALF_ANGLE_DEG = 2.6f

    /** 模型刚显形时的过曝倍率（第 ③ 段起点）。 */
    const val REVEAL_EXPOSURE = 2.5f

    /** 显形结束后的正常曝光。 */
    const val NORMAL_EXPOSURE = 1f

    /** 拖迹强度上限。只影响预建径向拖迹的亮度，点云纵深独立控制。 */
    const val STREAK_STRETCH = 8f

    /** 放大段先显出弱拖迹，再由白闪段接力。 */
    const val IN_FACE_STRETCH = 2.4f

    /**
     * 当前处于哪一段。
     *
     * @param secondsLeft 逼近时钟剩余秒（`durationSeconds` → 0）；`null` 或非有限值按满格处理
     * @param durationSeconds 本次逼近的总时长（秒）。六段的**比例**不变，
     *   所以 5 s 与 10 s 的观感一致，只是整体压缩（需求 2：表演时间 5–10 s 可配）
     * @param endsWithSkySwap 本段到站时**是否会换天**。`false`（窗外天空不变）
     *   时，[IN_FACE] 之后的三段换成 [PASS_THROUGH]：没有换天却照播白闪，玩家看到的是
     *   "闪了一下、什么都没变"，与同一次抵达的重播无法区分（BUG-0159）
     */
    fun stageOf(
        secondsLeft: Double?,
        durationSeconds: Double = WINDOW_SECONDS,
        endsWithSkySwap: Boolean = true,
    ): WarpApproachStage {
        val t = clampSeconds(secondsLeft, durationSeconds)
        val scale = scaleOf(durationSeconds)
        return when {
            t > STAR_POINT_END_SECONDS * scale -> WarpApproachStage.STAR_POINT
            t > GLARE_END_SECONDS * scale -> WarpApproachStage.GLARE_COVER
            t > REVEAL_END_SECONDS * scale -> WarpApproachStage.MODEL_REVEAL
            // 判据放在"原地放大"之前：不换天的那一趟不进放大表演（放大是给白闪铺路的）
            !endsWithSkySwap -> WarpApproachStage.PASS_THROUGH
            t > FACE_END_SECONDS * scale -> WarpApproachStage.IN_FACE
            t > FLASH_END_SECONDS * scale -> WarpApproachStage.STREAK_FLASH
            else -> WarpApproachStage.SKY_SWAP
        }
    }

    /**
     * 本帧该画成什么样。
     *
     * @param secondsLeft 逼近时钟剩余秒（`null` = 窗口还没开，按满格处理）
     * @param modelReady 模型尚未就绪时只保留信标，不放大图集贴片。
     * @param haloHalfAngleDeg 光点当前半角，省略时按时钟从最小光点起步
     * @param skyRadiusM 背景球的实际半径（米）
     * @param durationSeconds 本次逼近的总时长（秒）；六段按比例缩放，见 [stageOf]
     * @param endsWithSkySwap 本段到站是否会换天；`false` 时后三段换成 [WarpApproachStage.PASS_THROUGH]
     *   （放大但不拉线、不白闪、不换天），见 [stageOf]
     */
    fun visualAt(
        secondsLeft: Double?,
        modelReady: Boolean,
        haloHalfAngleDeg: Float? = null,
        durationSeconds: Double = WINDOW_SECONDS,
        endsWithSkySwap: Boolean = true,
        skyRadiusM: Float = StructureApproachGeometry.DEFAULT_SKY_RADIUS_M,
        cluster: Boolean = false,
    ): WarpApproachVisual {
        val scale = scaleOf(durationSeconds)
        val t = clampSeconds(secondsLeft, durationSeconds)
        val stage = stageOf(t, durationSeconds, endsWithSkySwap)
        val modelDistance = skyRadiusM.takeIf { it.isFinite() && it > 0f } ?: StructureApproachGeometry.DEFAULT_SKY_RADIUS_M
        if (cluster) {
            // 团是目的星系的上一级。只展开成员，收尾淡出，仍在原交接帧提交团内天空。
            val remaining = (t / scale).toFloat()
            val point = stage == WarpApproachStage.STAR_POINT
            val swap = stage == WarpApproachStage.SKY_SWAP
            val grow = smooth((6f - remaining) / 4.1f)
            val halfAngle = if (point) {
                haloHalfAngleDeg ?: WarpSkyHandoff.windowPointAngle(
                    WarpSkyHandoff.IMPOSTOR_MIN_HALF_ANGLE_DEG.toFloat(), t, WINDOW_SECONDS * scale,
                )
            } else lerpAngle(GLARE_START_HALF_ANGLE_DEG, CLUSTER_HALF_ANGLE_DEG, grow)
            return WarpApproachVisual(
                stage = if (point || swap) stage else WarpApproachStage.PASS_THROUGH,
                secondsLeft = t,
                modelVisible = modelReady && !swap,
                modelDistanceM = modelDistance,
                modelScale = scaleForHalfAngle(halfAngle),
                pointFillFraction = grow,
                modelExposure = smooth((remaining - FLASH_END_SECONDS.toFloat()) / 0.75f),
                modelStretch = 1f,
                flashCover = 0f,
                skySwapDue = swap,
            )
        }
        val modelScale =
            when (stage) {
                WarpApproachStage.STAR_POINT -> scaleForHalfAngle(
                    haloHalfAngleDeg ?: WarpSkyHandoff.windowPointAngle(
                        WarpSkyHandoff.IMPOSTOR_MIN_HALF_ANGLE_DEG.toFloat(), t, WINDOW_SECONDS * scale,
                    ),
                )
                WarpApproachStage.GLARE_COVER -> {
                    val progress = progressBetween(t, STAR_POINT_END_SECONDS * scale, GLARE_END_SECONDS * scale)
                    lerpScale(scaleForHalfAngle(GLARE_START_HALF_ANGLE_DEG), 1f, easeIn(progress))
                }
                WarpApproachStage.MODEL_REVEAL -> 1f
                WarpApproachStage.IN_FACE -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = FACE_END_SECONDS * scale,
                        )
                    // 缓入：先慢慢离开"窗口里一颗"，最后一段才迅速铺满视野
                    growthScale(progress)
                }
                WarpApproachStage.STREAK_FLASH,
                WarpApproachStage.SKY_SWAP -> IN_FACE_SCALE
                // 不换天过站：同样原地放大，只是不白闪、不换天（BUG-0159 的区分靠闪光/换天）
                WarpApproachStage.PASS_THROUGH -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = 0.0,
                        )
                    growthScale(progress)
                }
            }
        // 按角度填充，避免 tan 在接近 75° 时把大部分补点挤到白闪前几帧。
        val reveal = halfAngleForDistance(MODEL_REVEAL_DISTANCE_M)
        val pointFillFraction = ((halfAngleForScale(modelScale) - reveal) / (IN_FACE_HALF_ANGLE_DEG - reveal))
            .coerceIn(0f, 1f)
        val exposure =
            when (stage) {
                WarpApproachStage.GLARE_COVER -> {
                    val progress = progressBetween(t, STAR_POINT_END_SECONDS * scale, GLARE_END_SECONDS * scale)
                    lerpScale(NORMAL_EXPOSURE, REVEAL_EXPOSURE, easeIn(progress))
                }
                WarpApproachStage.MODEL_REVEAL -> {
                    val progress =
                        progressBetween(
                            t,
                            from = GLARE_END_SECONDS * scale,
                            to = REVEAL_END_SECONDS * scale,
                        )
                    REVEAL_EXPOSURE + (NORMAL_EXPOSURE - REVEAL_EXPOSURE) * progress.coerceIn(0f, 1f)
                }
                else -> NORMAL_EXPOSURE
            }
        val modelVisible = modelReady && stage != WarpApproachStage.SKY_SWAP

        // ---- 拉线与白闪：第 ⑤ 段抬盖，第 ⑥ 段满盖并换天 ----
        // 拉伸**从放大段就开始**（2026-12-11）：场景切换要靠"向后拉伸 + 红移"完成，
        // 而不是"放大完了再被拽走"。过站（不换天）不参与，它没有换天要遮。
        val stretch =
            when (stage) {
                WarpApproachStage.IN_FACE -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = FACE_END_SECONDS * scale,
                        )
                    lerpScale(1f, IN_FACE_STRETCH, easeIn(progress))
                }
                WarpApproachStage.STREAK_FLASH -> {
                    val progress =
                        progressBetween(
                            t,
                            from = FACE_END_SECONDS * scale,
                            to = FLASH_END_SECONDS * scale,
                        )
                    lerpScale(IN_FACE_STRETCH, STREAK_STRETCH, easeOut(progress))
                }
                WarpApproachStage.SKY_SWAP -> STREAK_STRETCH
                else -> 1f
            }
        val flashCover =
            when (stage) {
                WarpApproachStage.STREAK_FLASH ->
                    progressBetween(
                        t,
                        from = FACE_END_SECONDS * scale,
                        to = FLASH_END_SECONDS * scale,
                    ).coerceIn(0f, 1f)
                WarpApproachStage.SKY_SWAP -> 1f
                else -> 0f
            }

        return WarpApproachVisual(
            stage = stage,
            secondsLeft = t,
            modelVisible = modelVisible,
            modelDistanceM = modelDistance,
            modelScale = modelScale,
            pointFillFraction = pointFillFraction,
            modelExposure = exposure,
            modelStretch = stretch,
            flashCover = flashCover,
            skySwapDue = stage == WarpApproachStage.SKY_SWAP,
        )
    }

    /**
     * 盘半径与距离 → 半角（度）。
     *
     * @param distanceM 模型中心到眼睛的距离（米，`> 0`）；非正值按极小距离夹紧
     */
    fun halfAngleForDistance(distanceM: Float): Float {
        val safe = distanceM.coerceAtLeast(MINIMUM_DISTANCE_M)
        return Math.toDegrees(atan((MODEL_DISK_RADIUS_M / safe).toDouble())).toFloat()
    }

    /**
     * 原地放大到某个倍率时，盘面在显形距离上占的半角（度）。
     *
     * @param scale 均匀放大倍率（`>= 0`）；负值按 0 处理
     * @param distanceM 观察距离（米，默认显形距离）；非正值按极小距离夹紧
     */
    fun halfAngleForScale(
        scale: Float,
        distanceM: Float = MODEL_REVEAL_DISTANCE_M,
    ): Float {
        val safeDistance = distanceM.coerceAtLeast(MINIMUM_DISTANCE_M)
        val safeScale = scale.coerceAtLeast(0f)
        val radius = MODEL_DISK_RADIUS_M * safeScale
        return Math.toDegrees(atan((radius / safeDistance).toDouble())).toFloat()
    }

    /**
     * 想要某个半角 → 需要站多近（米）。
     *
     * @param halfAngleDeg 目标半角（度，`0 < θ < 90`）
     */
    fun distanceForHalfAngle(halfAngleDeg: Float): Float {
        val clamped = halfAngleDeg.coerceIn(0.01f, 89f)
        return (MODEL_DISK_RADIUS_M / tan(Math.toRadians(clamped.toDouble()))).toFloat()
    }

    /**
     * 想要某个半角 → 原地放大需要多少倍率（[halfAngleForScale] 的逆运算）。
     *
     * 与 [distanceForHalfAngle] 的分工：那个算"站多近"，这个算"在显形距离上放多大"。
     * 2026-12-11 起贴脸只放大、不靠近，所以日志与测试要用的是这一个。
     *
     * @param halfAngleDeg 目标半角（度，`0 < θ < 90`；越界夹紧）
     * @param distanceM 观察距离（米，默认显形距离）；非正值按极小距离夹紧
     * @param diskRadiusM 盘半径（米，默认 [MODEL_DISK_RADIUS_M]）
     * @return 倍率（≥ 0）；半角非法时返回下限 `0`
     */
    fun scaleForHalfAngle(
        halfAngleDeg: Float,
        distanceM: Float = MODEL_REVEAL_DISTANCE_M,
        diskRadiusM: Float = MODEL_DISK_RADIUS_M,
    ): Float {
        if (!halfAngleDeg.isFinite() || halfAngleDeg <= 0f) return 0f
        val safeDistance = distanceM.coerceAtLeast(MINIMUM_DISTANCE_M)
        val safeRadius = if (diskRadiusM.isFinite() && diskRadiusM > 0f) diskRadiusM else MODEL_DISK_RADIUS_M
        val clamped = halfAngleDeg.coerceIn(0.01f, 89f)
        return (safeDistance * tan(Math.toRadians(clamped.toDouble())) / safeRadius).toFloat()
    }

    /**
     * 时钟秒数夹到 `0..durationSeconds`；`null` / 非有限值给满格。
     *
     * @param secondsLeft 逼近时钟剩余秒
     * @param durationSeconds 本次逼近的总时长（秒，`> 0`）
     */
    fun clampSeconds(
        secondsLeft: Double?,
        durationSeconds: Double = WINDOW_SECONDS,
    ): Double {
        val duration = if (durationSeconds.isFinite() && durationSeconds > 0.0) {
            durationSeconds
        } else {
            WINDOW_SECONDS
        }
        if (secondsLeft == null || !secondsLeft.isFinite()) return duration
        return secondsLeft.coerceIn(0.0, duration)
    }

    /**
     * 六段边界的缩放系数：`本次总时长 ÷ WINDOW_SECONDS`。
     *
     * 六段的秒数是按 10 s 定的**设计值**；需求 2 要求表演时长可配（5–10 s），
     * 所以按比例缩放而不是重算边界 —— 5 s 与 10 s 的段落顺序与相对节奏必须一致，
     * 否则"短表演"会把白闪挤到模型显形之前。
     */
    private fun scaleOf(durationSeconds: Double): Double {
        val duration = if (durationSeconds.isFinite() && durationSeconds > 0.0) {
            durationSeconds
        } else {
            WINDOW_SECONDS
        }
        return duration / WINDOW_SECONDS
    }

    /** 距离换算的下限（米）：`atan(∞)` 会让半角停在 90°，但除法必须先避开 0。 */
    private const val MINIMUM_DISTANCE_M = 1e-3f

    /**
     * 一段区间里的线性进度 `0..1`。
     *
     * 时钟是**倒计时**，所以 `from` 必须大于 `to`：`from` = 这一段开始的秒数，
     * `to` = 这一段结束的秒数。
     */
    private fun progressBetween(secondsLeft: Double, from: Double, to: Double): Float {
        if (from <= to) return 1f
        return ((from - secondsLeft) / (from - to)).toFloat().coerceIn(0f, 1f)
    }

    /** 缓出：开头快、结尾慢（光斑长大用）。 */
    private fun easeOut(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return 1f - (1f - p) * (1f - p)
    }

    /** 按投影视角匀速展开，中间 64% 匀速，两端各用 18% 加减速，终点无速度跳变。 */
    private fun growthScale(progress: Float): Float {
        if (progress <= 0f) return 1f
        if (progress >= 1f) return IN_FACE_SCALE
        val ramp = 0.18f
        val remaining = 1f - progress
        val angleProgress = when {
            progress < ramp -> progress * progress / (2f * ramp)
            remaining < ramp -> 1f - ramp - remaining * remaining / (2f * ramp)
            else -> progress - ramp * 0.5f
        } / (1f - ramp)
        val start = halfAngleForDistance(MODEL_REVEAL_DISTANCE_M)
        return scaleForHalfAngle(lerpAngle(start, IN_FACE_HALF_ANGLE_DEG, angleProgress)).coerceIn(1f, IN_FACE_SCALE)
    }

    const val CLUSTER_HALF_ANGLE_DEG = 22f

    /** 团整体角径收窄，成员贴片仍保持原先的视角尺寸。 */
    val clusterMemberScale = IN_FACE_SCALE / scaleForHalfAngle(CLUSTER_HALF_ANGLE_DEG)

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun easeIn(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p
    }

    /** 两个半角之间插值（度）。 */
    private fun lerpAngle(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress.coerceIn(0f, 1f)

    /** 两个放大倍率之间插值（倍率 > 1，线性插值即可；缓动已在调用处做过）。 */
    private fun lerpScale(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress.coerceIn(0f, 1f)
}
