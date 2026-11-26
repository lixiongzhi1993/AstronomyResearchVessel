package com.spacetraveler.warp

/**
 * **"变化才记"探针的节流闸门**（纯状态机，可 JVM 测）。
 *
 * ## 为什么需要它（BUG-0206 的直接后果）
 *
 * 节奏探针的文本里带 `%.1f` 的秒数与科学计数法的光年数，**每帧都不一样**：
 * 一条 100 s 的航段实测打出 1000+ 行 `PACE`（70 s / 1080 行），把 logcat 环缓冲冲掉，
 * 真正要查的 `WARP-PHASE` / `TIER-SWITCH` 被淹没。
 *
 * 所以"变化"只能认**语义状态**（相位 / 档位 / 入场级别……），不能认整串文本；
 * 而"进度"按固定心跳补一行，保证不看每帧也能看出倒计时在走。
 *
 * ## 判据
 *
 * | 情形 | 输出 |
 * | --- | --- |
 * | 首次进入接管（`key` 从 `null` 变成非空） | `true` |
 * | 语义状态变化（`key` 变了） | `true` |
 * | 状态没变、距上次输出不足 [heartbeatNanos] | `false` |
 * | 状态没变、距离上次输出 ≥ [heartbeatNanos] | `true` |
 * | 从接管变成不接管（`key` 变成 `null`） | `true`（只一次；之后一直 `false`） |
 * | 一直不接管（`key` 恒为 `null`） | `false` |
 *
 * @param heartbeatNanos 心跳间隔（纳秒）。默认 [DEFAULT_HEARTBEAT_NANOS]。
 */
class PaceTraceGate(private val heartbeatNanos: Long = DEFAULT_HEARTBEAT_NANOS) {

    /** 上一次输出的状态签名；`null` = 上一帧不接管。 */
    private var lastKey: String? = null

    /** 是否处于"接管中"（用它区分"从未开始"与"上次输出是 `null`"，避免用 `Long.MIN_VALUE` 做减法溢出）。 */
    private var started = false

    /** 上一次输出时的单调时钟（纳秒）；只在 [started] 为 `true` 时有意义。 */
    private var lastLogNanos: Long = 0L

    /**
     * 这一帧该不该打一行。
     *
     * @param key 语义状态签名；`null` = 不接管（离开接管）
     * @param nowNanos 单调时钟（纳秒，调用方传 `System.nanoTime()`）
     * @return `true` = 调用方应当输出一行
     */
    fun shouldLog(key: String?, nowNanos: Long): Boolean {
        if (key == null) {
            // 从接管变成不接管：打一行"结束"；一直不接管：什么都不打
            val wasStarted = started
            started = false
            lastKey = null
            return wasStarted
        }
        val changed = !started || key != lastKey
        // 短路很重要：没开始时 lastLogNanos 还是 0，直接减会得到一个巨大的假间隔
        val heartbeatDue = !changed && nowNanos - lastLogNanos >= heartbeatNanos
        if (!changed && !heartbeatDue) return false
        started = true
        lastKey = key
        lastLogNanos = nowNanos
        return true
    }

    companion object {
        /**
         * 默认心跳 5 s。
         *
         * 依据（BUG-0206 实测）：一条 30–120 s 的航段在 5 s 心跳下是 6–24 行，
         * 既能看出倒计时在走，又不会盖掉其它探针；原来每帧一行是 10–20 行/秒。
         */
        const val DEFAULT_HEARTBEAT_NANOS: Long = 5_000_000_000L
    }
}
