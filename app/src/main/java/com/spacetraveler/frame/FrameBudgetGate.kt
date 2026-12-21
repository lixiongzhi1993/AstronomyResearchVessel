package com.spacetraveler.frame

import kotlin.math.max

/**
 * "重活"的**预算闸**：同时约束**频率**（最少间隔）与**幅度**（单次耗时反推间隔）。
 *
 * ## 为什么需要它（不是过度抽象）
 *
 * 项目里已经出现过两次同一形态的缺陷：**按墙上时间节流的重活，单次耗时超过节流阈值**
 * ⇒ 阈值每帧都被撑过 ⇒ 节流形同虚设、每帧都做，帧率锁死在"单次耗时"上。
 *
 * - BUG-0349：T2 窗面 CPU 光栅抽帧失效（240 ms 级工作配 100 ms 节流）；
 * - BUG-0355：红移水幕重建（171 ms 工作配 100 ms 节流）。
 *
 * 按 [`bug-knowledge-base.mdc`](../../../../.cursor/rules/bug-knowledge-base.mdc) 的"复现 > 2 次
 * 必须结构性修复"，这里把**判据**抽成纯状态机：以后任何"按时间节流的重活"都用同一个闸，
 * 而不是每处再写一遍 `if (since >= interval)`。
 *
 * ## 判据
 *
 * ```
 * 下一次允许的时刻 = 上次结束 + max(最小间隔, 上次实测耗时 × 间隔倍数)
 * ```
 *
 * 间隔倍数取 3：单次成本翻三倍之前，重活占比不会比设计时更差。它的作用不是"好看"，
 * 而是让"越慢越要重建 / 越重建越慢"这条正反馈**在机制上不可能发生**。
 *
 * ## 线程与所有权
 *
 * 单线程使用（组合根的帧循环）；不是线程安全的，也不需要是。
 *
 * @param minimumIntervalSeconds 最小间隔（秒），通常就是设计写的重建频率
 * @param budgetSeconds 单次耗时预算（秒）；超过只做记账与告警判据，不中断已开始的工作
 * @param intervalMultiple 间隔倍数（`上次耗时 × 本值`）
 */
class FrameBudgetGate(
    private val minimumIntervalSeconds: Float,
    private val budgetSeconds: Float,
    private val intervalMultiple: Float = 3f,
) {

    /** 自上次执行以来累计的帧时间（秒）。见 [advance]。 */
    private var elapsedSeconds = 0f

    /** 上一次执行实测耗时（秒）；`0` = 还没执行过。 */
    private var lastCostSeconds = 0f

    /** 是否执行过至少一次。 */
    private var hasRun = false
    private var forced = false
    private var deferred = false

    /** 每帧调用一次。仅常规刷新可以借用上一份数据一帧，首建、强制补齐和上次已让步的刷新优先。 */
    fun admitUpdate(frameBusy: Boolean): Boolean {
        if (!isDue()) return false
        if (hasRun && frameBusy && !forced && !deferred) {
            deferred = true
            return false
        }
        return true
    }

    /**
     * 推进一帧的时间。
     *
     * 用**帧时间累加**而不是读墙钟：调用方已经有一份"本帧过了多久"（并且做过上限截断，
     * 见 `FlightSession` 的 `MAX_STEP_SECONDS`）。累加值与真实墙钟会有偏差，
     * 但闸只需要"单调、与帧节奏同源"，不需要绝对准确 —— 用两个时间源反而会互相打脸。
     *
     * @param deltaSeconds 本帧秒数；非正 / 非有限时忽略（暂停、恢复的首帧）
     */
    fun advance(deltaSeconds: Float) {
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return
        elapsedSeconds += deltaSeconds
    }

    /** 现在是否该执行（首次永远该执行）。 */
    fun isDue(): Boolean = !hasRun || elapsedSeconds >= requiredIntervalSeconds()

    /**
     * 下一次允许执行前必须经过的间隔（秒）。
     *
     * = `max(最小间隔, 上次实测耗时 × 间隔倍数)`。没执行过时只受最小间隔约束。
     */
    fun requiredIntervalSeconds(): Float =
        max(minimumIntervalSeconds, lastCostSeconds * intervalMultiple)

    /**
     * 记录一次执行的实测耗时，并清零累计时间。
     *
     * @param costSeconds 本次耗时（秒）；非正 / 非有限按 0 计
     */
    fun recordCost(costSeconds: Float) {
        lastCostSeconds = if (costSeconds > 0f && costSeconds.isFinite()) costSeconds else 0f
        elapsedSeconds = 0f
        hasRun = true
        forced = false
        deferred = false
    }

    /** 上一次执行是否超了预算（日志告警用；不改变判定）。 */
    fun isOverBudget(): Boolean = lastCostSeconds > budgetSeconds

    /**
     * 把闸放成"**下一帧立即到期**"，忽略本次的间隔约束。
     *
     * 只用于"还有一件必须补齐的事"这一类情形（本项目的用例：遮罩有两片，
     * 首帧只建了前片，后片必须在下一帧补上，否则画面只有半边水幕）。
     * 不是"想快点就催一下"的口子 —— 常规节奏一律走 [recordCost] 之后的自然间隔。
     */
    fun forceDue() {
        elapsedSeconds = requiredIntervalSeconds()
        forced = true
    }

    /** 上一次实测耗时（秒）。 */
    fun lastCostSeconds(): Float = lastCostSeconds

    /** 单次耗时预算（秒）。 */
    fun budgetSeconds(): Float = budgetSeconds

    /** 放回"还没执行过"的状态（退出疾驰档 / 换世界时调）。 */
    fun reset() {
        elapsedSeconds = 0f
        lastCostSeconds = 0f
        hasRun = false
        forced = false
        deferred = false
    }
}
