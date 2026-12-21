package com.spacetraveler.tablet

import com.spacetraveler.room.RoomScanPhase

/**
 * 房间扫描「无墙态自愈」的节拍器（BUG-0313，2026-12-08 真机）。
 *
 * ## 它解决什么
 *
 * 房间扫描只在启动时跑一次，而空间网格来自**这一场会话里看过的地方**。玩家开局面朝门时，
 * 唯一一面竖面就是门扇（`DOOR` 语义，不能装舷窗）⇒ 相位停在 `NO_WALL` ⇒ 组合根
 * 不建飞行会话 ⇒ `advanceFlight()` 整段不跑：HUD 面板没有内容、手部采样不启动、
 * 平板抓握判定停摆。玩家走动再多也不会自己恢复，只能去平板上点「重新扫描」
 * —— 而失败态提示在平板里，他这时根本看不到。
 *
 * 实测（真机 05:04 → 05:11）：手动 `room retry` 一次，相位转 `READY`，HUD 与手势**立刻全部恢复**。
 * 所以这里只补"什么时候该自动再扫一次"，不改任何几何判据。
 *
 * ## 为什么单独一个类
 *
 * 「多久后重扫、退避到多少、最多几次」是纯策略，与 SDK、帧循环、房间几何都无关，
 * 所以搬出组合根（`HostBudgetRules` 的可变字段闸也要求这样），用注入时钟在 JVM 里钉住。
 * 组合根只剩下"该扫了就调 `retryRoomScan()`"这一句。
 *
 * ## 退避口径
 *
 * 第 n 次重扫的间隔 = `firstDelay × n`，封顶 [maxDelayNanos]；
 * 最多 [maxAttempts] 次，用完就停手（交给平板上「重新扫描 / 使用演示房间」两个出口）。
 * 只有**走到了 `READY`** 才清零 —— `SCANNING` 也清零的话，每次重扫都会把退避重置回
 * 最短间隔，等于绕过了封顶。
 */
class RoomScanSelfHeal(
    /** 第一次自动重扫的延迟（纳秒）；见 `PortholeEditorHostTuning.ROOM_SELF_HEAL_FIRST_DELAY_NANOS`。 */
    private val firstDelayNanos: Long = ROOM_SELF_HEAL_FIRST_DELAY_NANOS,
    /** 两次自动重扫之间的最长间隔（纳秒）。 */
    private val maxDelayNanos: Long = ROOM_SELF_HEAL_MAX_DELAY_NANOS,
    /** 最多自动重扫几次。 */
    private val maxAttempts: Int = ROOM_SELF_HEAL_MAX_ATTEMPTS,
) {

    /** 下一次允许重扫的时刻（纳秒）；0 = 还没排期（下一次调用只负责排期）。 */
    private var nextAttemptAtNanos: Long = 0L

    /** 已经自动重扫过几次（**只在 `READY` 时清零**）。 */
    private var attemptsMade: Int = 0

    /**
     * 推进一次节拍。
     *
     * @param phase 当前房间扫描相位（只有 `NO_WALL` 会被自愈）
     * @param nowNanos 当前时刻（纳秒），由调用方给 —— 为了能在 JVM 里用假时钟测
     * @return `true` = 现在应当发起一次重扫；调用方负责真正调用 `retryRoomScan()`
     */
    fun tick(phase: RoomScanPhase, nowNanos: Long): Boolean {
        if (phase == RoomScanPhase.READY) {
            reset()
            return false
        }
        // 没权限 / 正在扫都不由这里发起：前者要玩家去系统里授权，后者重复请求会被忽略。
        if (phase != RoomScanPhase.NO_WALL) return false
        if (attemptsMade >= maxAttempts) return false
        if (nextAttemptAtNanos == 0L) {
            nextAttemptAtNanos = nowNanos + firstDelayNanos
            return false
        }
        if (nowNanos < nextAttemptAtNanos) return false
        attemptsMade += 1
        nextAttemptAtNanos = nowNanos + (firstDelayNanos * attemptsMade).coerceAtMost(maxDelayNanos)
        return true
    }

    /** 清零（走到 `READY` 时调用；`room demo` 这类玩家决定也应调用）。 */
    fun reset() {
        nextAttemptAtNanos = 0L
        attemptsMade = 0
    }

    /** 已经用过几次自动重扫（只用于日志与读数）。 */
    fun attemptsUsed(): Int = attemptsMade

    /** 下一次自动重扫的时刻（纳秒，`System.nanoTime` 口径）；0 = 没排期（只用于日志）。 */
    fun nextAttemptAtNanosOrZero(): Long = nextAttemptAtNanos
}
