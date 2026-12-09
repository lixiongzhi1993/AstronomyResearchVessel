package com.spacetraveler.musicbox.playback

import com.spacetraveler.musicbox.record.RecordPlaybackMode

/**
 * 曲目顺序求解（需求第 6 条的"播放模式"）。
 *
 * ## 三种模式的实际顺序
 *
 * | 模式 | 5 首歌时的顺序 |
 * | --- | --- |
 * | [RecordPlaybackMode.SINGLE_LOOP] | `1 1 1 1 …` |
 * | [RecordPlaybackMode.SHUFFLE] | 随机，但**不立即重复当前** |
 * | [RecordPlaybackMode.PING_PONG_ALL] | `1 2 3 4 5 4 3 2 1 2 3 …`（折返） |
 *
 * ## 折返为什么不能写成取模
 *
 * `index = (index + 1) % n` 得到 `1 2 3 4 5 1 2`，那是"循环"不是"折返"。
 * 折返需要一个方向位：到端点时翻转方向，**端点只播一次**。
 *
 * ## 随机怎么保证可复现
 *
 * 注入 [randomIndex]（`(bound) -> [0, bound)`），默认用进程内随机源；
 * 单测注入固定序列即可断言"不连续重复"。这样同一个 bug 能复现，不需要靠种子撞运气。
 */
class TrackSequencer(
    trackCount: Int,
    var mode: RecordPlaybackMode = RecordPlaybackMode.DEFAULT,
    private val randomIndex: (Int) -> Int = { bound -> if (bound <= 1) 0 else (Math.random() * bound).toInt().coerceIn(0, bound - 1) },
) {

    /** 曲目数（录音或删曲目后可变；至少 1）。 */
    var trackCount: Int = trackCount.coerceAtLeast(1)
        set(value) {
            field = value.coerceAtLeast(1)
            currentIndex = currentIndex.coerceIn(0, field - 1)
        }

    /** 当前曲目下标（0 起）。 */
    var currentIndex: Int = 0
        private set

    /** 折返方向：`+1` 向下、`-1` 向上。 */
    private var direction: Int = 1

    /** 定位到某首（玩家把铃铛放在某条带上时）。 */
    fun jumpTo(index: Int) {
        currentIndex = index.coerceIn(0, trackCount - 1)
        // 折返方向保持不动：从中间跳到端点后再"下一个"应该继续往端点外走
    }

    /**
     * 下一首。
     *
     * @return 下一首下标（`SINGLE_LOOP` 返回当前）
     */
    fun next(): Int {
        currentIndex = when (mode) {
            RecordPlaybackMode.SINGLE_LOOP -> currentIndex
            RecordPlaybackMode.SHUFFLE -> shuffledNext()
            RecordPlaybackMode.PING_PONG_ALL -> pingPongNext()
        }
        return currentIndex
    }

    /** 重置到第一首、方向朝下（换唱片 / 重新放上铃铛时）。 */
    fun reset() {
        currentIndex = 0
        direction = 1
    }

    private fun shuffledNext(): Int {
        if (trackCount <= 1) return 0
        // 在"除当前以外"的曲目里均匀取：`r` 落在当前之后的偏移上，避免重抽循环
        val offset = randomIndex(trackCount - 1).coerceIn(0, trackCount - 2)
        val candidate = (currentIndex + 1 + offset) % trackCount
        return candidate
    }

    private fun pingPongNext(): Int {
        if (trackCount <= 1) return 0
        var candidate = currentIndex + direction
        if (candidate !in 0 until trackCount) {
            direction = -direction
            candidate = currentIndex + direction
        }
        return candidate.coerceIn(0, trackCount - 1)
    }

    /** 当前方向（调试读数 / 测试断言用）。 */
    val directionSign: Int get() = direction
}
