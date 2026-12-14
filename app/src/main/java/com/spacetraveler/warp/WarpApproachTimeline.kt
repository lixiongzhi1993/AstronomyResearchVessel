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
 * | [IN_FACE] | 2.4 → 0.6 | 模型**原地放大**到边缘出框（距离固定），同时沿视线向后拉伸到 [IN_FACE_STRETCH] |
 * | [STREAK_FLASH] | 0.6 → 0.05 | 星点沿视线拉成光束（继续拉到 [STREAK_STRETCH]）+ 白光抬盖 |
 * | [SKY_SWAP] | 0.05 → 0 | 白闪峰值那一帧换天、隐藏模型 |
 *
 * 后三段（[IN_FACE] / [STREAK_FLASH] / [SKY_SWAP]）是**一套"换底"表演**：模型原地放大把视野铺满、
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
 * @param haloHalfAngleDeg 光点 / 贴片占位的半角（第 ①② 段用；模型就绪后由模型接管）
 * @param glareHalfAngleDeg 径向光斑的半角（第 ②③ 段用；0 = 不画）
 * @param glareIntensity 光斑亮度 `0..1`（第 ③ 段从 1 降到 0）
 * @param modelVisible 模型是否可见（建好之后才可能为真）
 * @param modelDistanceM 模型中心到眼睛的距离（米）：**原地放大**之后固定在显形距离，不再收缩
 * @param modelScale 模型的均匀放大倍率（`1` = 原始盘半径；第 ④ 段从 1 涨到 [WarpApproachTimeline.IN_FACE_SCALE]）
 * @param pointFillFraction 点云填充进度 `0..1`：适配层按它逐层放出更暗的星点（见 `GalaxyPointLod`）
 * @param modelExposure 模型曝光倍率（第 ③ 段从 2.5 降到 1.0）
 * @param modelStretch 模型沿视线的拉伸倍率（"向后拉伸扭曲"：放大段 1→[IN_FACE_STRETCH]、拉线段再拉到 [STREAK_STRETCH]）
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
 * ## 与模型半径的关系
 *
 * 盘半径固定 [MODEL_DISK_RADIUS_M]（米），**距离固定、靠放大倍率改变张角**。
 *
 * ## 为什么是"原地放大"而不是"收缩距离"（2026-12-11 需求变更）
 *
 * 旧做法把模型从 9.2 m 收到 2.4 m：距离一近，底盘的 2D 贴片就被拉成一张糊脸的海报，
 * VR 里侧头即穿帮。现在距离恒为 [MODEL_REVEAL_DISTANCE_M]，只把模型放大到
 * [IN_FACE_SCALE] 倍；三维星点云本身提供视差，适配层再按 [WarpApproachVisual.pointFillFraction]
 * 逐层放出更暗的星点（`GalaxyPointLod`），看起来是"星系在远处一点点长出来"。
 *
 * 换天前后的"速度感"与"变模糊"不再由贴脸承担，改由跃迁特效
 * （`WarpShearVision` 的向后拉伸 + `WarpRedshiftCurtain` 的红移）完成。
 */
object WarpApproachTimeline {

    /** 逼近时钟总长（秒），与退出窗口同值。 */
    const val WINDOW_SECONDS = 10.0

    /** 光点段结束（秒）：此后来的是光斑而不是点。 */
    const val STAR_POINT_END_SECONDS = 6.0

    /** 光斑遮挡段结束（秒）：此后模型开始显形。 */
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
     * 原地放大的**终态视野**（度，全角）—— 2026-12-11 负责人定的第二版上限。
     *
     * 旧版是 3.8 倍（半角约 51°，全角约 102°）。负责人要求"星系团 / 星系在放大式贴脸表演的
     * 最大放大尺度为，放大到占据 **145 度视野**"，所以终态按全角 145° 反推：
     *
     * ```
     * 半角 θ = 145° / 2 = 72.5°
     * 盘半径（米）= 显形距离 × tan θ = 9.2 × tan(72.5°) ≈ 29.18 m
     * 倍率 = 29.18 / 3.0 ≈ 9.73
     * ```
     *
     * 这个视野已经**远大于舷窗**（名义舷窗 1.2 × 0.8 m、眼距约 0.9 m，对角半角约 39°），
     * 也就是说终态时窗里只剩模型中心那一块 —— 那正是"糊满视野、为换天铺路"要的形态。
     *
     * ## 为什么不再收缩距离（2026-12-11 第一版变更，仍有效）
     *
     * 旧做法把距离从 9.2 m 收到 2.4 m，2D 底盘贴图被拉爆，VR 里是一张贴纸。
     * 现在距离固定、只放大模型：星点云的**视差**由"点云本身的三维分布"承担，
     * 而底盘贴片保持 9.2 m 处的采样密度。换天那一下由扭曲 + 红移遮住。
     */
    const val IN_FACE_FOV_DEGREES = 145f

    /** 原地放大的终态半角（度）：[IN_FACE_FOV_DEGREES] 的一半。 */
    const val IN_FACE_HALF_ANGLE_DEG = IN_FACE_FOV_DEGREES / 2f

    /**
     * 模型**原地放大**的终态倍率：由 [IN_FACE_HALF_ANGLE_DEG] 反推（≈ 9.73）。
     *
     * 写成 `val` 而不是 `const`：它必须跟着半角 / 盘半径 / 显形距离一起算，
     * 手写一个 9.73 会在任何一处参数改动后悄悄失配。
     */
    val IN_FACE_SCALE: Float = scaleForHalfAngle(IN_FACE_HALF_ANGLE_DEG)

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
     * 原地放大段结束时模型沿视线被拉到几倍（2026-12-11 新跃迁特效）。
     *
     * 需求："让前面的场景画面向飞船后面拉伸扭曲，营造速度感"，并且
     * "星系 / 星系团场景切换即为使用扭曲特效将其向后拉伸"。
     *
     * 所以拉伸**从放大段就开始**（旧版只在最后 0.55 s 的 [STREAK_FLASH] 里拉到 8 倍，
     * 观感是"放大完了突然被拽走"，没有"被越拉越快地吸走"的过程）。这里取 2.4：
     *
     * - 星点云的厚度沿视线被拉长 2.4 倍，盘缘的星点向船尾方向拖成短条；
     * - 与 [IN_FACE_SCALE]（≈ 9.7 倍，终态全角 145°）的同时放大一起施加 ⇒
     *   画面中央向外扩、深度向后拉，两者叠加才是"我在高速穿过它"，而不是"它在靠近我"；
     * - 再往上（>3）盘面会被拉成一根管，放大段还不到拉线那一步。
     */
    const val IN_FACE_STRETCH = 2.4f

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
     * @param modelReady 模型是否已经建好并摆进场景；`false` 时第 ③ 段起只能继续给光斑
     *   （降级：贴片原地放大，见 §3 的"模型没就绪"边界）
     * @param haloHalfAngleDeg 光点 / 贴片当前半角（第 ① 段由调用方按距离算，第 ② 段起由本类接管）
     * @param durationSeconds 本次逼近的总时长（秒）；六段按比例缩放，见 [stageOf]
     * @param endsWithSkySwap 本段到站是否会换天；`false` 时后三段换成 [WarpApproachStage.PASS_THROUGH]
     *   （放大但不拉线、不白闪、不换天），见 [stageOf]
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

        // ---- 模型：建好之后第 ③ 段显形、第 ④ 段**原地放大**（距离固定） ----
        // 距离不再收缩：旧做法把 2D 底盘贴图拉到 2.4 m，VR 里是一张贴纸。
        val modelDistance = MODEL_REVEAL_DISTANCE_M
        val modelScale =
            when (stage) {
                WarpApproachStage.MODEL_REVEAL -> 1f
                WarpApproachStage.IN_FACE -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = FACE_END_SECONDS * scale,
                        )
                    // 缓入：先慢慢离开"窗口里一颗"，最后一段才迅速铺满视野
                    lerpScale(1f, IN_FACE_SCALE, easeIn(progress))
                }
                WarpApproachStage.STREAK_FLASH,
                WarpApproachStage.SKY_SWAP -> IN_FACE_SCALE
                // 过站（团航点）：同样原地放大，只是不白闪、不换天（BUG-0159 的区分靠闪光/换天）
                WarpApproachStage.PASS_THROUGH -> {
                    val progress =
                        progressBetween(
                            t,
                            from = REVEAL_END_SECONDS * scale,
                            to = 0.0,
                        )
                    lerpScale(1f, IN_FACE_SCALE, easeIn(progress))
                }
                else -> 1f
            }
        val pointFillFraction = ((modelScale - 1f) / (IN_FACE_SCALE - 1f)).coerceIn(0f, 1f)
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
            // 光点段用调用方给的角度（随距离匹配段长大）；光斑一起接管之后由 glare 字段表达
            haloHalfAngleDeg = if (stage == WarpApproachStage.STAR_POINT) haloHalfAngleDeg else 0f,
            glareHalfAngleDeg = glareHalfAngle,
            glareIntensity = glareIntensity,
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

    /** 缓入：开头慢、结尾快（最后糊脸用）。 */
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
