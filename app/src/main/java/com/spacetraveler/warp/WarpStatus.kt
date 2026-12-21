package com.spacetraveler.warp

/**
 * 跃迁时间线某一瞬间的**结构化状态**（不含任何措辞）。
 *
 * ## 为什么不在 [WarpTransit] 里直接拼一句话
 *
 * 这句话同时出现在驾驶台与 HUD 上，而两种界面语言各要一份措辞。
 * 把"现在在等什么、还要等多久"留成字段，措辞交给
 * `readout.ReadoutTexts.warpStatus` —— 日志仍然取中文那一份
 * （`WarpTransit.statusText()`），于是"玩家看到的"与"日志里记的"不会各写一套判定。
 *
 * ## 字段什么时候有值
 *
 * | 相位 | 有值的字段 |
 * | --- | --- |
 * | [WarpPhase.IDLE] | [targetName]、[targetIsCelestialBody] |
 * | [WarpPhase.ALIGNING] | [targetName]、[secondsLeft]（还剩几秒对准） |
 * | [WarpPhase.CHARGING] | [elapsedSeconds]、[totalSeconds] |
 * | [WarpPhase.TRANSIT] | [targetName]、[secondsLeft]（退出窗口）或 [matchingSecondsLeft]，以及三个门标志 |
 * | [WarpPhase.ARRIVED] / [WarpPhase.MISSED] | [targetName] |
 *
 * @param phase 当前相位
 * @param targetName 显示名（最初锁定的天文结构，不是分级下潜后的子结构）；`null` = 没有目标
 * @param targetIsCelestialBody 锁的是星体（只能锁定、不能跃迁）
 * @param secondsLeft 对准剩余秒数 / 退出窗口剩余秒数；`null` = 这一相位没有这个量
 * @param elapsedSeconds 充能已用秒数
 * @param totalSeconds 充能总秒数
 * @param overshot 已经越过目标（仍在 TRANSIT，等待玩家拉回油门）
 * @param awaitingTargetLoad 抵达后正在加载目标天体
 * @param awaitingDistanceMatch 正在匹配速度与距离
 * @param matchingSecondsLeft 匹配阶段的剩余秒数；`null` = 没有估出剩余时间
 */
data class WarpStatus(
    val phase: WarpPhase,
    val targetName: String? = null,
    val targetIsCelestialBody: Boolean = false,
    val secondsLeft: Double? = null,
    val elapsedSeconds: Double = 0.0,
    val totalSeconds: Double = 0.0,
    val overshot: Boolean = false,
    val awaitingTargetLoad: Boolean = false,
    val awaitingDistanceMatch: Boolean = false,
    val matchingSecondsLeft: Double? = null,
)
