package com.spacetraveler.avatar

/**
 * 仅在追踪空间比较同侧原始关节。手腕静止时手指仍会动，另一只手更新也不代表本侧更新。
 * 只淘汰整组位置和旋转逐值完全相等的长串重复帧，不拿运动距离或握持时长判丢手。
 */
internal class HandSampleGuard {
    private val last = arrayOfNulls<HandFrame>(HandSide.entries.size)
    private val changedAt = LongArray(HandSide.entries.size)

    fun accept(frame: HandFrame, nowNanos: Long): Boolean {
        if (!frame.isTracked) return false
        if (frame.source != HandSource.HAND_TRACKING) return true
        val i = frame.side.ordinal
        if (last[i]?.joints != frame.joints) {
            last[i] = frame
            changedAt[i] = nowNanos
        }
        return nowNanos - changedAt[i] < 1_500_000_000L
    }

    fun reset() = last.fill(null)
}
