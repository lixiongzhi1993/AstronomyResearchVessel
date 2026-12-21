package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.interaction.GrabArbiter
import com.spacetraveler.interaction.GrabDecision
import com.spacetraveler.interaction.GrabDecisionReason
import com.spacetraveler.interaction.GrabIntentWindow
import com.spacetraveler.interaction.GrabOffer

/**
 * 抓握仲裁的**影子探针**（`docs/design/interaction-arbitration.md` §8 P0）。
 *
 * 只测量、不改变行为：把 6 个抓握模块本帧的候选交给 [GrabArbiter]，记下"按距离该抓谁"
 * 与"按帧序实际会抓谁"的偏离，以及模糊帧、换手次数。切换期（P1）用这些数字判断
 * "按距离重排"到底会改掉多少帧的归属，而不是凭手感猜。
 *
 * ## 为什么先影子后切换
 *
 * 跨模块重排会改变真机抓握手感，一旦回归很难归因。先只统计，拿到基线再决定是否接线，
 * 是 `research-before-decide.mdc` 在交互层的直接应用：能测的先测。
 *
 * ## 线程
 *
 * 只在帧循环里调（主线程）；不持锁、不做 IO。
 */
class GrabArbitrationProbe(
    private val tag: String = TAG_GRAB_ARBITRATION,
    private val logIntervalSeconds: Double = LOG_INTERVAL_SECONDS,
) {

    /** 已观测帧数（每帧 +1，不论有没有候选）。 */
    private var frameCount: Long = 0

    /**
     * "自由帧"数：手上没有东西、但至少有一个够得到的候选。
     *
     * D1（顺序偏离率）只在自由帧上有意义 —— 有持有者时连续性优先本来就不做比较，
     * 把那些帧算进分母会把偏离率稀释成一个永远很小的数。
     */
    private var freeFrames: Long = 0

    /** 自由帧里"距离赢家 ≠ 帧序赢家"的帧数。 */
    private var orderDivergentFrames: Long = 0

    /** 自由帧里前两名差距 < 1 cm 的帧数。 */
    private var ambiguousFrames: Long = 0

    /** 赢家变化次数（含"没有 → 有"）。 */
    private var winnerChanges: Long = 0

    /** 上一帧的赢家（连续性、迟滞与换手计数的依据）。 */
    private var lastWinnerPartId: String? = null

    /**
     * 意图窗口：只在空手时累积"最近几百毫秒一直更靠近谁"，用于抹掉合拢瞬间的手抖。
     *
     * 它**不会**在持有期间参与裁决（连续性优先先返回），也不会翻越明显更近的候选
     * （[GrabArbiter.INTENT_TOLERANCE_M]）。
     */
    private val intentWindow = GrabIntentWindow()

    /** 意图窗口赢家在"自由帧"里被采纳的次数（读数用，判断该机制是否真有收益）。 */
    private var intentAdoptedFrames: Long = 0

    /**
     * 持有者**本帧不够得到**的帧数（连续性判据失效的帧）。
     *
     * 这些帧是"手里的东西突然不属于自己"的直接证据：真机上多由手部追踪丢帧、
     * 快速移动、物体被遮住造成。它们既可能让 3 s 蓄力归零（玩家体感"按住没反应"），
     * 也可能让即时抓握突然脱手。
     */
    private var holderUnreachableFrames: Long = 0

    /**
     * 持有者短暂失效（连续 ≤ [SHORT_DROPOUT_FRAMES] 帧）的次数。
     *
     * 与上面那个"帧数"分开记：**次数多、帧数少**说明是脉冲式抖动，一个 2–3 帧的
     * 松手宽限就能挡掉；**帧数多**说明是真的走开了，宽限挡不住也不该挡。
     * 用这条读数决定 P1 要不要给各模块加宽限，而不是凭手感猜。
     */
    private var holderShortDropouts: Long = 0

    /** 当前连续失效的帧数（掉线脉冲的时长）。 */
    private var holderDropoutRunFrames: Long = 0

    /** 最近一次日志时刻（秒）；`NaN` = 还没打过。 */
    private var lastLogSeconds: Double = Double.NaN

    /** 最近一帧的结论（调试读数用）。 */
    private var lastDecision: GrabDecision? = null

    /**
     * 观测一帧。
     *
     * @param offers 本帧全部候选（模块自己的 `insideReach` 已算好）
     * @param holdingPartId 当前正被蓄力 / 抓住的部位（跨模块唯一）；`null` = 手上没有东西
     * @param nowSeconds 单调时钟（秒，墙钟口径：与点击寿命一致，不受暂停影响）
     * @param deltaSeconds 距上一帧秒数；意图累积按它衰减并累积（`<= 0` 只衰减）
     */
    fun onFrame(
        offers: List<GrabOffer>,
        holdingPartId: String?,
        nowSeconds: Double,
        deltaSeconds: Float = 0f,
    ) {
        frameCount++
        // 空手时才累积意图：持有期间不该让"别的东西"在背后悄悄攒分
        if (holdingPartId == null) {
            intentWindow.observe(offers, deltaSeconds)
        } else {
            intentWindow.reset()
        }
        val decision =
            GrabArbiter.arbitrate(
                offers = offers,
                currentPartId = holdingPartId,
                previousPartId = lastWinnerPartId,
                intentWinnerPartId = intentWindow.winner(),
            )
        lastDecision = decision
        if (holdingPartId == null && decision.partId != null) {
            freeFrames++
            val orderWinner = decision.orderWinnerPartId
            if (orderWinner != null && orderWinner != decision.partId) orderDivergentFrames++
            if (decision.ambiguous) ambiguousFrames++
            if (decision.reason == GrabDecisionReason.INTENT_WINDOW) intentAdoptedFrames++
        }
        observeHolderContinuity(holdingPartId, decision.reason)
        if (decision.partId != lastWinnerPartId) {
            winnerChanges++
            lastWinnerPartId = decision.partId
        }
        maybeLog(nowSeconds)
    }

    /**
     * 记"持有者还在不在连续性里"这笔账。
     *
     * @param holdingPartId 本帧手上拿的部位（`null` = 空手，脉冲结束结算）
     * @param reason 本帧仲裁原因；`CONTINUITY` = 持有者仍够得到
     */
    private fun observeHolderContinuity(holdingPartId: String?, reason: GrabDecisionReason) {
        val stillHolding = holdingPartId != null && reason == GrabDecisionReason.CONTINUITY
        if (holdingPartId != null && !stillHolding) {
            holderUnreachableFrames++
            holderDropoutRunFrames++
            return
        }
        // 手已松开或连续性恢复：结算这一串脉冲
        if (holderDropoutRunFrames in 1..SHORT_DROPOUT_FRAMES) holderShortDropouts++
        holderDropoutRunFrames = 0
    }

    /** 一行读数（`grab arbitration status` 追加）。 */
    fun statusLine(): String {
        val decision = lastDecision
        return buildString {
            append("GRAB-ARB: 帧=").append(frameCount)
            append(" 自由帧=").append(freeFrames)
            append(" 顺序偏离=").append(percent(orderDivergentFrames, freeFrames))
            append(" 模糊=").append(percent(ambiguousFrames, freeFrames))
            append(" 意图采纳=").append(percent(intentAdoptedFrames, freeFrames))
            append(" 换手=").append(winnerChanges)
            append(" 持有失效帧=").append(holderUnreachableFrames)
            append(" 闪断=").append(holderShortDropouts)
            append(" 当前=").append(decision?.partId ?: "—")
            append(" 原因=").append(decision?.reason?.name ?: "—")
            append(
                " 前两名差=" +
                    String.format(
                        java.util.Locale.US,
                        "%.1fcm",
                        (decision?.runnerUpGapM?.minus(decision.bestGapM ?: 0f) ?: Float.NaN) * 100f,
                    ),
            )
        }
    }

    /** 清零（调试指令 `grab arbitration reset`，用于干净的实验段）。 */
    fun reset() {
        frameCount = 0
        freeFrames = 0
        orderDivergentFrames = 0
        ambiguousFrames = 0
        intentAdoptedFrames = 0
        winnerChanges = 0
        lastWinnerPartId = null
        intentAdoptedFrames = 0
        holderUnreachableFrames = 0
        holderShortDropouts = 0
        holderDropoutRunFrames = 0
        lastLogSeconds = Double.NaN
        lastDecision = null
        intentWindow.reset()
    }

    /** 限频打一行（默认 10 s）；第一次调用只记时刻，避免开局刷屏。 */
    private fun maybeLog(nowSeconds: Double) {
        if (lastLogSeconds.isNaN()) {
            lastLogSeconds = nowSeconds
            return
        }
        if (nowSeconds - lastLogSeconds < logIntervalSeconds) return
        lastLogSeconds = nowSeconds
        Log.i(tag, statusLine())
    }

    private companion object {
        /** 日志标签：与 `CABIN-GESTURE` 同一套筛选习惯。 */
        const val TAG_GRAB_ARBITRATION: String = "SpaceTraveler"

        /** 读数间隔（秒）：10 s 一次，够看清趋势又不刷屏。 */
        const val LOG_INTERVAL_SECONDS: Double = 10.0

        /**
         * "闪断"上限帧数：3 帧。
         *
         * 60 Hz 下 3 帧 = 50 ms，短于人能察觉的"脱手"时长，也明显短于自锁定抓握的
         * 3 s 蓄力窗：这类失效几乎一定是追踪丢帧 / 遮挡，而不是玩家松手。
         * 长于它就该按"真的走开了"处理。
         */
        const val SHORT_DROPOUT_FRAMES: Long = 3
    }
}

/**
 * 百分比读数：分母为 0 时返回 `"0.0%"`（不返回 `NaN%`）。
 *
 * @param numerator 命中数
 * @param denominator 总数
 */
private fun percent(numerator: Long, denominator: Long): String {
    if (denominator <= 0L) return "0.0%"
    return String.format(java.util.Locale.US, "%.1f%%", numerator * 100.0 / denominator)
}
