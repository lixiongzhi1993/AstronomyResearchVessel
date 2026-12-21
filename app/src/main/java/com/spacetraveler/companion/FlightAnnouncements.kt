package com.spacetraveler.companion

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTransit
import kotlin.math.ceil

/** 只观察实际飞行状态。每帧最多一个提示，跳帧不补播旧数字。 */
class FlightAnnouncements {
    private var tier: ThrottleTier? = null
    private var target: String? = null
    private var preparing = false
    private var warned = false
    private var window = false
    private var lastDigit = 11
    private var speechUntil = 0L

    fun update(tierNow: ThrottleTier, warp: WarpTransit, nowMs: Long, docked: Boolean = false): String? {
        val oldTier = tier
        tier = tierNow
        val id = warp.navigationTarget?.id
        val changed = id != target
        target = id
        val charging = warp.preparingJump
        val start = charging && (!preparing || changed)
        val end = preparing && !charging
        preparing = charging
        val left = warp.countdownSeconds
        val wasOpen = window
        window = left != null && warp.phase == WarpPhase.TRANSIT
        val lead = warp.exitLeadSeconds
        val near = lead != null && lead in 0.0..3.6
        val cancelled = changed || end || (warned && !window && !near)
        if (cancelled || start || docked) {
            warned = false
            lastDigit = 11
            speechUntil = 0
        }
        // 捕获先清空跃迁，自动驾驶可能在本帧稍后才停车。取消倒计时，等实际退档再报。
        if (docked) return if (tierNow == ThrottleTier.SUBLIGHT) "slow" else "stop"
        if (start) {
            // 对齐 0.6s + 充能 3s。提示以 1.2 倍速播放后给三个读数留出间隔。
            speechUntil = nowMs + 1600
            return "prepare"
        }
        if (charging) {
            if (warp.phase != WarpPhase.CHARGING || nowMs < speechUntil) return null
            val remaining = WarpTransit.CHARGE_SECONDS - warp.phaseElapsedSeconds
            return digit(ceil(remaining / 0.75f).toInt().coerceIn(1, 3))
        }
        if (near || window) {
            if (!warned) {
                warned = true
                speechUntil = nowMs + 3450
                return "arrival"
            }
            if (!window || left == null || nowMs < speechUntil) return null
            return digit(ceil(left).toInt().coerceIn(1, 10))
        }
        if (oldTier != null && tierNow != oldTier) {
            if (tierNow == ThrottleTier.SUBLIGHT) return "slow"
            val level = tierNow.ordinal - ThrottleTier.SUPERCRUISE.ordinal
            return (if (tierNow > oldTier) "up" else "down") + level
        }
        if (wasOpen && warp.phase == WarpPhase.MISSED) return "digit0"
        if (changed && id != null && warp.phase == WarpPhase.IDLE) return "lock"
        return if (cancelled) "stop" else null
    }

    private fun digit(value: Int): String? {
        if (value >= lastDigit) return null
        lastDigit = value
        return "digit$value"
    }
}
