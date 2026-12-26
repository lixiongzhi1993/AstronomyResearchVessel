package com.spacetraveler.surface

/**
 * 仅调整已备份的像素驻留上限。和两秒的维护周期同频，压力上升立即收缩，
 * 低压持续六次才回升一级。不会改变图集尺寸、提交频率、磁盘预算或飞行速度。
 */
internal class PixelCacheBudget(private val ceiling: Long) {
    private var level = 0
    private var clearSamples = 0

    val limit: Long get() = when (level) {
        2 -> ceiling / 8
        1 -> ceiling / 2
        else -> ceiling
    }

    fun sample(usedHeap: Long, maxHeap: Long, swapBytes: Long?): Long {
        if (maxHeap <= 0L || usedHeap < 0L) return limit
        val fraction = usedHeap.toDouble() / maxHeap
        val swap = (swapBytes ?: 0L).coerceAtLeast(0L)
        val pressure = when {
            fraction >= 0.85 || swap >= maxHeap / 4 -> 2
            fraction >= 0.72 || swap >= maxHeap / 8 -> 1
            else -> 0
        }
        if (pressure > level) {
            level = pressure
            clearSamples = 0
        } else if (level > 0 && fraction < 0.65 && swap < maxHeap / 16) {
            if (++clearSamples >= 6) {
                level--
                clearSamples = 0
            }
        } else {
            clearSamples = 0
        }
        return limit
    }
}
