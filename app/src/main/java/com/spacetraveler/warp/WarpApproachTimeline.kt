package com.spacetraveler.warp

import kotlin.math.atan
import kotlin.math.tan

/**
 * 跃迁逼近的六段（`galaxy-model-and-approach.md` §3）。
 *
 * | 段 | 剩余秒 | 画面 |
 * | --- | --- | --- |
 * | [STAR_POINT] | 10.0 → 6.0 | 正前方一个光点，角径随距离变大 |
 * | [GLARE_COVER] | 6.0 → 3.0 | 程序化径向光斑盖住目标，后台建模型 |
 * | [MODEL_REVEAL] | 3.0 → 2.4 | 光斑变暗到 0，底下的模型从过曝降到正常 |
 * | [IN_FACE] | 2.4 → 0.6 | 模型盘面涨到边缘出框（完全贴脸） |
 * | [STREAK_FLASH] | 0.6 → 0.05 | 星点沿视线拉成光束 + 白光抬盖 |
 * | [SKY_SWAP] | 0.05 → 0 | 白闪峰值那一帧换天、隐藏模型 |
 *
 * 后三段（[IN_FACE] / [STREAK_FLASH] / [SKY_SWAP]）是**一套"换底"表演**：贴脸把视野糊满、
 * 拉线把注意力拽到中心、白闪把换天那一下藏起来。所以它们只在**本段真的会换天**时播；
 * 不换天的到站（航点层级是团，窗外天空不变）走 [PASS_THROUGH] 占住同一段时间
 * —— 否则就是"白闪之后什么都没变"，玩家读成同一次抵达重播（BUG-0159）。
 *
 * @property labelZh 中文名（日志 `WARP-APPROACH` 用）
 */
enum class WarpApproachStage(val labelZh: String) {
    STAR_POINT("光点"),
    GLARE_COVER("光斑遮挡"),
    MODEL_REVEAL("模型显现"),
    IN_FACE("贴脸"),
    STREAK_FLASH("拉线闪白"),
    SKY_SWAP("换天"),

    /**
     * 不换天的到站：模型停在显形距离上，直到本段时钟走完。
     *
     * 占的是 [IN_FACE] 起的那段时间（默认 2.4 s → 0）；不贴脸、不拉线、不白闪、不换天。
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
 * @param haloHalfAngleDeg 光点 / 贴片占位的半角（第 ①② 段用；模型就绪后由模型接管）
 * @param glareHalfAngleDeg 径向光斑的半角（第 ②③ 段用；0 = 不画）
 * @param glareIntensity 光斑亮度 `0..1`（第 ③ 段从 1 降到 0）
 * @param modelVisible 模型是否可见（建好之后才可能为真）
 * @param modelDistanceM 模型中心到眼睛的距离（米，第 ④ 段从远收到近）
 * @param modelExposure 模型曝光倍率（第 ③ 段从 2.5 降到 1.0）
 * @param modelStretch 模型沿视线的拉伸倍率（第 ⑤ 段的"拉线"用；1 = 不拉伸）
 * @param flashCover 白光遮盖 `0..1`（第 ⑤ 段抬盖；换天那一帧为 1）
 * @param skySwapDue 这一帧是否该提交换天（只有第 ⑥ 段为真）
 */
data class WarpApproachVisual(
    val stage: WarpApproachStage,
    val secondsLeft: Double,
    val haloHalfAngleDeg: Float,
    val glareHalfAngleDeg: Float,
    val glareIntensity: Float,
    val modelVisible: Boolean,
    val modelDistanceM: Float,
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
 * ## 与模型半径的关系
 *
 * 盘半径固定 [MODEL_DISK_RADIUS_M]（米），**靠改距离**改变张角 ——
 * 缩放不产生视差，侧头时会被一眼看出是贴纸（§2.3）。所以这里给的是距离，
 * 不是缩放系数；`halfAngleForDistance` / `distanceForHalfAngle` 是同一个换算的两向。
 */
object WarpApproachTimeline {

    /** 逼近时钟总长（秒），与退出窗口同值。 */
    const val WINDOW_SECONDS = 10.0

    /** 光点段结束（秒）：此后来的是光斑而不是点。 */
    const val STAR_POINT_END_SECONDS = 6.0

    /** 光斑遮挡段结束（秒）：此后模型开始显形。 */
    const val GLARE_END_SECONDS = 3.0

    /** 显形段结束（秒）：此后开始贴脸逼近。 */
    const val REVEAL_END_SECONDS = 2.4

    /** 贴脸段结束（秒）：此后开始拉线与白闪。 */
    const val FACE_END_SECONDS = 0.6

    /** 白闪结束（秒）：最后这几十毫秒是换天窗口。 */
    const val FLASH_END_SECONDS = 0.05

    /**
     * 没有逼近时钟时的占位秒数（窗口还没开）。
     *
     * 用 10.0 而不是 0：0 会被读成"已经到了、该换天"。
     */
    const val NO_CLOCK = WINDOW_SECONDS

    /** 模型盘半径（米）：贴脸时那一盘要铺满整扇舷窗（§2.3）。 */
    const val MODEL_DISK_RADIUS_M = 3.0f

    /**
     * 模型在"显形"那一刻的距离（米）。
     *
     * 18° 半角：约窗面对角半角的一半 —— 玩家先看见一个**在窗里**的星系，
     * 而不是一出现就糊满整扇窗（那样读起来像"已经贴脸了还在涨"）。
     * 3.0 m 盘半径 → `3.0 / tan(18°) ≈ 9.2 m`，正好落在 10 m 天球之内，
     * 不会被天球背景挡在后面。
     */
    const val MODEL_REVEAL_DISTANCE_M = 9.2f

    /**
     * 模型"完全贴脸"的距离（米）。
     *
     * 3.0 m 盘半径在 2.4 m 处半角约 **51°**，而名义舷窗（1.2 × 0.8 m，眼距约 0.9 m）
     * 的对角半角约 39° —— 1.3 倍，边缘**出框**。这就是"完全贴脸"的可判定定义。
     */
    const val MODEL_FACE_DISTANCE_M = 2.4f

    /**
     * 光斑遮挡的半角相对模型盘面的倍率。
     *
     * 必须 **> 1**：光斑要能盖住模型出现的那个洞，否则第 ③ 段会看到模型
     * 在光斑边缘"长出来"（pop-in）。
     */
    const val GLARE_COVER_RATIO = 1.15f

    /** 光斑在第 ② 段起点的半角（度）：略大于光点阶段末尾的贴片，接得上。 */
    const val GLARE_START_HALF_ANGLE_DEG = 2.6f

    /** 模型刚显形时的过曝倍率（第 ③ 段起点）。 */
    const val REVEAL_EXPOSURE = 2.5f

    /** 显形结束后的正常曝光。 */
    const val NORMAL_EXPOSURE = 1f

    /** 拉线时模型沿视线的拉伸倍率（§2.4 A 档：非均匀缩放，零建件）。 */
    const val STREAK_STRETCH = 8f

    /**
     * 当前处于哪一段。
     *
     * @param secondsLeft 逼近时钟剩余秒（`durationSeconds` → 0）；`null` 或非有限值按满格处理
     * @param durationSeconds 本次逼近的总时长（秒）。六段的**比例**不变，
     *   所以 5 s 与 10 s 的观感一致，只是整体压缩（需求 2：表演时间 5–10 s 可配）
     * @param endsWithSkySwap 本段到站时**是否会换天**。`false`（目标层级是团，窗外天空不变）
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
            // 判据放在"贴脸"之前：不换天的那一趟连贴脸也不做（贴脸是给白闪铺路的）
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
     * @param modelReady 模型是否已经建好并摆进场景；`false` 时第 ③ 段起只能继续给光斑
     *   （降级：贴片贴脸，见 §3 的"模型没就绪"边界）
     * @param haloHalfAngleDeg 光点 / 贴片当前半角（第 ① 段由调用方按距离算，第 ② 段起由本类接管）
     * @param durationSeconds 本次逼近的总时长（秒）；六段按比例缩放，见 [stageOf]
     * @param endsWithSkySwap 本段到站是否会换天；`false` 时后三段换成 [WarpApproachStage.PASS_THROUGH]
     *   （不贴脸、不白闪、不换天），见 [stageOf]
     */
    fun visualAt(
        secondsLeft: Double?,
        modelReady: Boolean,
        haloHalfAngleDeg: Float = GLARE_START_HALF_ANGLE_DEG,
        durationSeconds: Double = WINDOW_SECONDS,
        endsWithSkySwap: Boolean = true,
    ): WarpApproachVisual {
        val scale = scaleOf(durationSeconds)
        val t = clampSeconds(secondsLeft, durationSeconds)
        val stage = stageOf(t, durationSeconds, endsWithSkySwap)
        val coverHalfAngle = halfAngleForDistance(MODEL_REVEAL_DISTANCE_M) * GLARE_COVER_RATIO

        // ---- 光斑：第 ② 段从接得上光点的角度涨到盖住模型，第 ③ 段亮度降到 0 ----
        val glareHalfAngle =
            when (stage) {
                WarpApproachStage.STAR_POINT -> 0f
                WarpApproachStage.GLARE_COVER -> {
                    val progress =
                        progressBetween(
                            t,
                            from = STAR_POINT_END_SECONDS * scale,
                            to = GLARE_END_SECONDS * scale,
                        )
                    lerpAngle(GLARE_START_HALF_ANGLE_DEG, coverHalfAngle, easeOut(progress))
                }
                WarpApproachStage.MODEL_REVEAL -> {
                    // 显形期间光斑不再长大，只变暗（长大 + 变暗同时做会像"往外炸开"）
                    coverHalfAngle
                }
                WarpApproachStage.IN_FACE,
                WarpApproachStage.STREAK_FLASH -> {
                    0f
                }
                WarpApproachStage.SKY_SWAP -> 0f
                // 过站：光斑早已变暗到 0，窗外只剩模型本身
                WarpApproachStage.PASS_THROUGH -> 0f
            }
        val glareIntensity =
            when (stage) {
                WarpApproachStage.STAR_POINT -> 0f
                WarpApproachStage.GLARE_COVER -> 1f
                WarpApproachStage.MODEL_REVEAL -> {
                    val progress =
                        progressBetween(
                            t,
                            from = GLARE_END_SECONDS * scale,
                            to = REVEAL_END_SECONDS * scale,
                        )
                    1f - progress.coerceIn(0f, 1f)
                }
                else -> 0f
            }

        // ---- 模型：建好之后第 ③ 段显形、第 ④ 段收到贴脸距离 ----
        val modelDistance =
            when (stage) {
                WarpApproachStage.MODEL_REVEAL -> MODEL_REVEAL_DISTANCE_M
                WarpApproachStage.IN_FACE -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = FACE_END_SECONDS * scale,
                        )
                    // 缓入：先慢慢离开"窗口里一颗"，最后一段才猛地糊脸
                    val eased = easeIn(progress)
                    MODEL_REVEAL_DISTANCE_M +
                        (MODEL_FACE_DISTANCE_M - MODEL_REVEAL_DISTANCE_M) * eased
                }
                WarpApproachStage.STREAK_FLASH, WarpApproachStage.SKY_SWAP -> MODEL_FACE_DISTANCE_M
                // 过站：模型停在显形那个距离上不动（不贴脸），直到本段时钟走完
                WarpApproachStage.PASS_THROUGH -> MODEL_REVEAL_DISTANCE_M
                else -> MODEL_REVEAL_DISTANCE_M
            }
        val exposure =
            when (stage) {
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
        val modelVisible =
            modelReady &&
                when (stage) {
                    WarpApproachStage.STAR_POINT, WarpApproachStage.GLARE_COVER -> false
                    WarpApproachStage.MODEL_REVEAL,
                    WarpApproachStage.IN_FACE,
                    WarpApproachStage.STREAK_FLASH -> true
                    WarpApproachStage.SKY_SWAP -> false
                    // 过站：模型一直留在窗外（显形距离），到段末由组合根收走
                    WarpApproachStage.PASS_THROUGH -> true
                }

        // ---- 拉线与白闪：第 ⑤ 段抬盖，第 ⑥ 段满盖并换天 ----
        val stretch =
            if (stage == WarpApproachStage.STREAK_FLASH) {
                val progress =
                    progressBetween(
                        t,
                        from = FACE_END_SECONDS * scale,
                        to = FLASH_END_SECONDS * scale,
                    )
                1f + (STREAK_STRETCH - 1f) * easeOut(progress)
            } else if (stage == WarpApproachStage.SKY_SWAP) {
                STREAK_STRETCH
            } else {
                1f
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
            // 光点段用调用方给的角度（随距离匹配段长大）；光斑一起接管之后由 glare 字段表达
            haloHalfAngleDeg = if (stage == WarpApproachStage.STAR_POINT) haloHalfAngleDeg else 0f,
            glareHalfAngleDeg = glareHalfAngle,
            glareIntensity = glareIntensity,
            modelVisible = modelVisible,
            modelDistanceM = modelDistance,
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
     * 想要某个半角 → 需要站多近（米）。
     *
     * @param halfAngleDeg 目标半角（度，`0 < θ < 90`）
     */
    fun distanceForHalfAngle(halfAngleDeg: Float): Float {
        val clamped = halfAngleDeg.coerceIn(0.01f, 89f)
        return (MODEL_DISK_RADIUS_M / tan(Math.toRadians(clamped.toDouble()))).toFloat()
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

    /** 缓入：开头慢、结尾快（最后糊脸用）。 */
    private fun easeIn(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p
    }

    /** 两个半角之间插值（度）。 */
    private fun lerpAngle(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress.coerceIn(0f, 1f)
}
