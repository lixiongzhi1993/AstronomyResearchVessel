package com.spacetraveler.windows

import com.spacetraveler.interaction.PAD_DEAD_ZONE
import com.spacetraveler.interaction.PadFrame
import kotlin.math.abs

/** 仅传递两支手柄的标准游戏按键和模拟量。没有位姿、文本、文件或控制台命令。 */
internal data class SpatialPad(
    val connected: Boolean,
    val buttons: Int = 0,
    val lx: Float = 0f, val ly: Float = 0f, val rx: Float = 0f, val ry: Float = 0f,
    val lt: Float = 0f, val rt: Float = 0f,
) {
    fun axes() = floatArrayOf(lx, ly, rx, ry, lt, rt)
    val neutral get() = buttons == 0 && lx == 0f && ly == 0f && rx == 0f && ry == 0f && lt == 0f && rt == 0f

    /** Fixed schema for the selected local Win32 view. No input text, pose or URI. */
    fun message(): String = if (connected) "pad1 $buttons $lx $ly $rx $ry $lt $rt" else "pad1 off"

    companion object {
        val NONE = SpatialPad(false)

        /** 忽略飞行中和无追踪的帧。PSP 的上推为正，Android 的摇杆 Y 向下为正。 */
        fun from(frame: PadFrame): SpatialPad {
            if (!frame.connected || frame.flightEnabled) return NONE
            val l = frame.left
            val r = frame.right
            fun bit(key: Boolean?, n: Int) = if (key == true) 1 shl n else 0
            val keys = bit(r?.a, 0) or bit(r?.bPressed, 1) or bit(l?.xPressed, 2) or bit(l?.yPressed, 3) or
                bit(l?.grip, 4) or bit(r?.grip, 5) or bit(l?.stickPressed, 8) or bit(r?.stickPressed, 9)
            return SpatialPad(true, keys, stick(l?.x), -stick(l?.y), stick(r?.x), -stick(r?.y),
                trigger(l?.triggerValue), trigger(r?.triggerValue))
        }

        private fun stick(value: Float?) = value?.takeIf { it.isFinite() && abs(it) > PAD_DEAD_ZONE }
            ?.coerceIn(-1f, 1f) ?: 0f

        private fun trigger(value: Float?) = value?.takeIf { it.isFinite() && it > .035f }?.coerceAtMost(1f) ?: 0f
    }
}

/** 同一姿势只按心跳频率续期。按键抬起以及追踪丢失不能被限频吞掉。 */
internal class SpatialPadStream {
    private var previous: SpatialPad? = null
    private var sentAt = 0L

    fun offer(pad: SpatialPad, nowMs: Long): Boolean {
        if (pad == previous && (!pad.connected || nowMs - sentAt < 120L)) return false
        previous = pad
        sentAt = nowMs
        return true
    }

    fun reset() { previous = null }
}
