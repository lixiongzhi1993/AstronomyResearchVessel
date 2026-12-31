package com.spacetraveler.windows

/** 官方包和同签名的 PSP 实验包独立校验，官方游戏编号只交给官方包。 */
internal enum class GameNativeAccess(val official: Boolean = false, val spatial: Boolean = false) {
    ABSENT, UNVERIFIED, READY(official = true), SPATIAL(spatial = true), BOTH(true, true);

    val available get() = official || spatial

    companion object {
        fun resolve(officialVerified: Boolean, spatialVerified: Boolean, installed: Boolean): GameNativeAccess = when {
            officialVerified && spatialVerified -> BOTH
            spatialVerified -> SPATIAL
            officialVerified -> READY
            installed -> UNVERIFIED
            else -> ABSENT
        }
    }
}

/** 只允许十进制的正整数 Steam App ID，绝不传命令行、来宾路径、账号或凭据。 */
internal fun steamAppId(text: String): Int? =
    text.takeIf { it.length in 1..10 && it.all { char -> char in '0'..'9' } }?.toIntOrNull()?.takeIf { it > 0 }

/**
 * 由飞船 Stage 自己的暂停和恢复配对，避免把发出启动请求当成游戏已经启动。
 * 启动失败、主动返回和重复回调都只能恢复同一份暂存一次。
 */
internal class GameNativeVisit {
    private var restore: (() -> Unit)? = null
    private var leftStage = false
    private var waitsForWindow = false

    val active: Boolean get() = restore != null

    /** 首次交接先保存舱内状态，启动异常立即回滚。 */
    fun begin(pause: () -> (() -> Unit), paired: Boolean = false, launch: () -> Unit) {
        if (active) throw ProgramException(ProgramIssue.BUSY)
        restore = pause()
        waitsForWindow = paired
        leftStage = false
        try {
            launch()
        } catch (failure: Exception) {
            finish()
            throw failure
        }
    }

    fun paused() {
        if (active) leftStage = true
    }

    fun resumed() {
        // PSP 可同时恢复两个窗口，支持关窗通知时应等到对应的游戏真正退出。
        if (leftStage && !waitsForWindow) finish()
    }

    fun finish() {
        val resume = restore ?: return
        restore = null
        waitsForWindow = false
        leftStage = false
        resume()
    }
}
