package com.spacetraveler.gesture

/**
 * **一个离散手势的持续状态**（每只手、每种手势一份；纯数据，可 JVM 逐帧重放）。
 *
 * 捏合（[PinchHold]）与握拳（[GripHold]）共用这一份结构：两者都只需要
 * "现在是否成立 / 上一次有效信号在何时 / 这次从何时开始"。
 *
 * @param held 当前是否处于"成立"状态
 * @param lastValidSeconds 最近一次收到有效信号的时刻（秒）；`NaN` = 还没有过
 * @param startedAtSeconds 本次成立的起点（秒）；不成立时为 `NaN`
 */
data class HoldState(
    val held: Boolean = false,
    val lastValidSeconds: Double = Double.NaN,
    val startedAtSeconds: Double = Double.NaN,
) {
    /** 已经成立了多久（秒）；不成立时为 `0`。 */
    fun heldSeconds(nowSeconds: Double): Double =
        if (held && lastValidSeconds.isFinite()) (nowSeconds - startedAtSeconds).coerceAtLeast(0.0) else 0.0
}

/**
 * 一次推进的结果：新状态 + 两个边沿（只有翻转时才为 `true`）。
 */
data class HoldStep(
    val state: HoldState,
    val started: Boolean = false,
    val ended: Boolean = false,
) {
    val held: Boolean get() = state.held
}

/**
 * 捏合的**稳定器**：双阈值滞回 + 短时丢帧容忍。
 *
 * ## 为什么必须有（2026-12-11 真机，用户报「铃铛掐捏拿起来很容易掉回去」）
 *
 * 旧实现把每帧的分类结果（`HandGesture.PINCH`）直接当持有判据：只要一帧判不出捏合，
 * 持有立刻结束、铃铛当场解算吸附并掉回北极。真机上捏合比值会在单阈值 0.45 附近
 * 逐帧穿越，于是"拿起来 → 掉回去 → 再拿起来"。
 *
 * ## 三条规则（都来自公开实现，不是自创）
 *
 * 1. **进入严、退出松（滞回）**
 *    - Unity XR Interaction Toolkit 的 `ReleaseThresholdButtonReader`：Press `1.0` / Release `0.9`，
 *      注释原文 "keeps the pinch true until moving the fingers much further away than the pinch
 *      activation threshold"（[XRI 3.4.1 Hands Interaction Demo]）。
 *    - Ultraleap 官方文档建议 `0.8` 进入 / `0.7` 退出，并明说"不做滞回就会在阈值附近快速
 *      反复 detect / un-detect"。
 *    - 几何阈值（Huba Benzar 实测 + WebXR 示例）：`25 mm` 进入 / `40 mm` 退出（1.6×）、
 *      `18 mm` 进入 / `26 mm` 退出（1.44×）。
 *    - 本项目取 **1.5× 距离、1.38× 比值**，落在上述区间内。
 * 2. **短时丢帧容忍（grace）**
 *    - WebXR 示例用 `100 ms` 丢帧容忍，超时才 `cancel`；Relu Spatial 用约 `400 ms`。
 *    - 抓握拖动期间"晚一点松手"的代价远小于"手里东西掉了"，所以取 **200 ms**（点选）
 *      与 **300 ms**（已持有）两档。
 * 3. **边沿只在翻转时产生**
 *    - 逐帧布尔会在一次持续捏合里产生几十次"动作"；只在 `started` / `ended` 时动作。
 *
 * ## 判定优先级：平台值优先，几何兜底
 *
 * 有平台 `pinchValue` 时（真机手部追踪）用它：它是运行时会话算好的连续量，比我们自己
 * 从关节估更稳。没有时（手柄 / 调试注入）退回几何距离。
 *
 * ## 不做什么
 *
 * - 不做"多帧计数"：帧率会变（本机合成手帧约 24 fps、真机更高），按帧算等于按帧率改手感。
 * - 不做"预测 / 平滑延迟"：抖动由滞回吸收，加延迟会让松手发粘。
 */
object PinchHold {

    /** 平台强度的进入阈值：`pinchValue ≥ 0.80`（Ultraleap 推荐值）。 */
    const val PLATFORM_ENTER_STRENGTH: Float = 0.80f

    /** 平台强度的退出阈值：`pinchValue < 0.60`（1.33× 的松手余量）。 */
    const val PLATFORM_EXIT_STRENGTH: Float = 0.60f

    /** 几何进入比值上限：与 `HandGestureClassifier.PINCH_MAX_RATIO` 同一口径。 */
    const val GEOMETRY_ENTER_RATIO: Float = 0.45f

    /** 几何进入距离上限（米）：与 `HandGestureClassifier.PINCH_MAX_DISTANCE_M` 同一口径。 */
    const val GEOMETRY_ENTER_DISTANCE_M: Float = 0.020f

    /** 几何退出比值下限：`0.45 × 1.38 ≈ 0.62`。 */
    const val GEOMETRY_EXIT_RATIO: Float = 0.62f

    /** 几何退出距离下限（米）：`20 mm × 1.5 = 30 mm`。 */
    const val GEOMETRY_EXIT_DISTANCE_M: Float = 0.030f

    /** 未持有时的丢帧容忍（秒）：点选类，短一点更跟手。 */
    const val PICK_LOSS_GRACE_SECONDS: Double = 0.20

    /** 已持有时的丢帧容忍（秒）：抓握拖动类，宁可晚 0.3 s 松手也不掉。 */
    const val HOLD_LOSS_GRACE_SECONDS: Double = 0.30

    /**
     * 推进一帧。
     *
     * @param previous 上一帧状态（第一帧传默认值）
     * @param signal 本帧的捏合信号
     * @param nowSeconds 单调时钟（秒）；非有限值按"本帧不推进"处理
     * @param lossGraceSeconds 本次推进允许的丢帧时长（秒）；见两个默认值
     * @return 新状态与两个边沿
     */
    fun next(
        previous: HoldState,
        signal: HandPinchSignal,
        nowSeconds: Double,
        lossGraceSeconds: Double = if (previous.held) HOLD_LOSS_GRACE_SECONDS else PICK_LOSS_GRACE_SECONDS,
    ): HoldStep {
        if (!nowSeconds.isFinite() || !lossGraceSeconds.isFinite() || lossGraceSeconds < 0.0) {
            return HoldStep(previous)
        }
        // ① 本帧没有有效信号：已持有的靠 grace 撑住，超时才结束
        if (!signal.valid) {
            if (!previous.held) return HoldStep(previous)
            val lastValid = previous.lastValidSeconds
            val withinGrace = lastValid.isFinite() && nowSeconds - lastValid <= lossGraceSeconds
            return if (withinGrace) {
                HoldStep(previous)
            } else {
                HoldStep(
                    HoldState(held = false, lastValidSeconds = lastValid),
                    ended = true,
                )
            }
        }

        val alive = previous.copy(lastValidSeconds = nowSeconds)
        // ② 两路信号取"谁更宽松"，不是二选一：
        //    平台值可能只给 0.7（进入阈值 0.8 差一点），而几何已经贴住；
        //    反过来平台值可信时几何抖动也不该把持有打断。所以进入取「或」、退出取「或」。
        val ratio = signal.ratio
        val distance = signal.tipToTipM
        val enters =
            signal.platformStrength >= PLATFORM_ENTER_STRENGTH ||
                (signal.hasGeometry &&
                    ratio <= GEOMETRY_ENTER_RATIO &&
                    distance <= GEOMETRY_ENTER_DISTANCE_M)
        val releases =
            (signal.platformStrength > 0f && signal.platformStrength < PLATFORM_EXIT_STRENGTH) ||
                (signal.hasGeometry &&
                    (ratio >= GEOMETRY_EXIT_RATIO || distance >= GEOMETRY_EXIT_DISTANCE_M))
        return if (previous.held) {
            if (releases) {
                HoldStep(alive.copy(held = false, startedAtSeconds = Double.NaN), ended = true)
            } else {
                HoldStep(alive)
            }
        } else {
            if (enters) {
                HoldStep(alive.copy(held = true, startedAtSeconds = nowSeconds), started = true)
            } else {
                HoldStep(alive)
            }
        }
    }

    /** 一行读数（调试通道 / 日志用）：`held=1.42s` / `—`。 */
    fun describe(state: HoldState, nowSeconds: Double): String =
        if (state.held) "held=%.2fs".format(state.heldSeconds(nowSeconds)) else "—"
}
