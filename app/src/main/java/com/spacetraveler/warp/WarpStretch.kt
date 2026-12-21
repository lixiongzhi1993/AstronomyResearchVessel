package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier

/** 天球和窗外星尘共用同一条连续档位曲线。音频静音时视觉仍按录音的时长运行。 */
internal class WarpStretch {
    private var start = 0f
    private var target = 0
    private var elapsed = 0f
    private var duration = 0f
    var level = 0f
        private set
    val strength: Float get() = level / ThrottleTier.jumpTiers.size

    fun advance(tier: ThrottleTier, inTransit: Boolean, dt: Float) {
        val next = if (inTransit && tier.isJump) tier.ordinal - ThrottleTier.JUMP_STELLAR.ordinal + 1 else 0
        if (next != target) {
            // 自动驾驶可能不到两秒又换挡，接续当前画面，不能跳到上一档的终值。
            start = level
            duration = when {
                next == 0 -> EXIT_SECONDS
                next > target -> UPSHIFT_SECONDS
                else -> DOWNSHIFT_SECONDS
            }
            target = next
            elapsed = 0f
        }
        if (elapsed >= duration || !dt.isFinite() || dt <= 0f) return
        elapsed = minOf(duration, elapsed + dt)
        val t = elapsed / duration
        val progress = t * (2f - t)
        level = if (t >= 1f) target.toFloat() else start + (target - start) * progress
    }

    companion object {
        // res/raw/sfx_warp_upshift.ogg 和 sfx_downshift.ogg 的播放时长。
        const val UPSHIFT_SECONDS = 5f
        const val DOWNSHIFT_SECONDS = 6f
        const val EXIT_SECONDS = 0.32f
    }
}
