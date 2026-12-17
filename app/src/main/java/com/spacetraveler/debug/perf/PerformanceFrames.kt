package com.spacetraveler.debug.perf

/** 一帧的代价对齐到下一次回调的间隔。帧线程只往原生数组追加，排序与编码留给采样线程。 */
internal class PerformanceFrames {
    private var previousNanos = 0L
    private var previousBodyNanos = 0L
    private var data = LongArray(256 * STRIDE)
    private var size = 0

    /** 首帧只立基线。前后台切换、换 Stage 都不能把空窗记成长帧。 */
    @Synchronized
    fun record(frameNanos: Long, bodyNanos: Long) {
        val interval = frameNanos - previousNanos
        if (previousNanos > 0 && interval > 0) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = frameNanos
            data[size++] = interval
            data[size++] = previousBodyNanos
        }
        previousNanos = frameNanos
        previousBodyNanos = bodyNanos
    }

    /** 取走这一秒的完整样本，保留跨窗口的前一帧。 */
    @Synchronized
    fun drain(): LongArray = data.copyOf(size).also { size = 0 }

    companion object {
        /** 单调帧时间、帧间隔、上一帧帧体，单位均为 ns。 */
        const val STRIDE = 3
    }
}

/** 当前窗口及整段测试的帧率，Low 的窗口与调试通道一致。 */
internal data class PerformanceRates(
    val current: Double,
    val minimum: Double,
    val maximum: Double,
    val average: Double,
    val low1: Double?,
    val low01: Double?,
    val tailCount: Int,
    val count: Long,
    val worstMs: Double,
)

/** 采样线程独占。用完整间隔累计平均帧率，长帧不截断，也不平均各窗口的 FPS。 */
internal class PerformanceStatistics {
    private val tail = LongArray(4096)
    private var count = 0L
    private var elapsedNanos = 0L
    private var minimum = Double.POSITIVE_INFINITY
    private var maximum = 0.0

    /** 近一秒 FPS 取完整间隔均值的倒数，极值来自各非空采样窗口。 */
    fun add(batch: LongArray): PerformanceRates? {
        if (batch.isEmpty()) return null
        var duration = 0L
        var worst = 0L
        for (i in batch.indices step PerformanceFrames.STRIDE) {
            val interval = batch[i + 1]
            tail[(count % tail.size).toInt()] = interval
            count++
            duration += interval
            worst = maxOf(worst, interval)
        }
        elapsedNanos += duration
        val current = 1e9 * (batch.size / PerformanceFrames.STRIDE) / duration
        minimum = minOf(minimum, current)
        maximum = maxOf(maximum, current)
        val sorted = tail.copyOf(minOf(count, tail.size.toLong()).toInt())
        sorted.sort()
        return PerformanceRates(
            current, minimum, maximum, 1e9 * count / elapsedNanos,
            lowFps(sorted, 100), lowFps(sorted, 1000), sorted.size, count, worst / 1e6,
        )
    }
}

/** 最慢 ceil(n / divisor) 个间隔的均值取倒数，样本不足一个完整百分位时留空。 */
internal fun lowFps(sortedNanos: LongArray, divisor: Int): Double? {
    if (sortedNanos.size < divisor) return null
    val take = (sortedNanos.size + divisor - 1) / divisor
    var total = 0L
    for (index in sortedNanos.size - take until sortedNanos.size) total += sortedNanos[index]
    return 1e9 * take / total
}
