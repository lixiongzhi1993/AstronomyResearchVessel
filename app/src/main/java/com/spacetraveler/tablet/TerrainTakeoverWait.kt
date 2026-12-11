package com.spacetraveler.tablet

/**
 * T3 接管等待「整份计划基本就绪」的**计时器**（BUG-0359 / BUG-0350）。
 *
 * ## 它做什么
 *
 * 首次接管要求"计划 ≥ 90% 上屏"（见 `com.spacetraveler.surface.TerrainTakeoverGate`）。
 * 本对象只回答一个问题：**这次等待已经持续了多久**，供组合根判"是不是计划在打转、
 * 该走停滞兜底了"（`TERRAIN_TAKEOVER_STALL_SECONDS`）。
 *
 * ## 为什么单独成一个类
 *
 * 组合根 `PortholeEditorHost` 的结构规模是有棘轮的（`HostBudgetTest`）：
 * 每加一个 `var` 都是一次"这个类又多了一个可写状态"的可见决定。计时器有两个私有字段
 * （起点 + 天体标签），搬进同包的小类之后组合根只多一个 `val` 句柄，且**这段逻辑可以在
 * JVM 里单测**（喂假时钟即可），不需要起 Stage。
 *
 * ## 三条规则
 *
 * 1. **换天体清零**：上一颗天体等过的时间不算到这一颗头上，否则新天体一进场就会
 *    立刻满足停滞条件，把"整份计划就绪"这道门开局作废。
 * 2. **达标清零**：本帧已经够块数 ⇒ 清零并返回 0（下一次换级重新计时）。
 * 3. **纯逻辑**：时间由调用方传入（`nowNanos`），不读 `System.nanoTime()`，可测。
 */
internal class TerrainTakeoverWait {

    /** 本次等待的起点（`nanoTime`）；`0L` = 没有在等。 */
    private var startedNanos: Long = 0L

    /** [startedNanos] 属于哪一颗天体；`null` = 没有在等。 */
    private var waitingBodyLabel: String? = null

    /**
     * 推进一帧并返回本次等待已持续的秒数。
     *
     * @param bodyLabel 当前天体 label
     * @param residentChunks 已上屏地形块数
     * @param requiredChunks 首次接管的门槛块数（≤ 0 表示没有计划，按"没在等"处理）
     * @param nowNanos 本帧时钟（`System.nanoTime()`）
     * @return 已等待秒数；本帧已达标 / 没有计划时返回 `0.0` 且清零
     */
    fun elapsedSeconds(
        bodyLabel: String,
        residentChunks: Int,
        requiredChunks: Int,
        nowNanos: Long,
    ): Double {
        if (waitingBodyLabel != bodyLabel) {
            // 换天体：上一颗的等待不能顺延（理由见文件头规则 1）
            waitingBodyLabel = bodyLabel
            startedNanos = 0L
        }
        if (requiredChunks <= 0 || residentChunks >= requiredChunks) {
            startedNanos = 0L
            return 0.0
        }
        if (startedNanos == 0L) startedNanos = nowNanos
        return (nowNanos - startedNanos) * NANOS_TO_SECONDS
    }

    /** 忘掉这次等待（离开贴地带 / 接管成功 / 换天体）。 */
    fun reset() {
        startedNanos = 0L
        waitingBodyLabel = null
    }
}
