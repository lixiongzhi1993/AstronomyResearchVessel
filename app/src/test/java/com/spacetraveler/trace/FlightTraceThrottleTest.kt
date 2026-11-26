package com.spacetraveler.trace

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 节流判据 [FlightTrace.passThrottle] 的回归锁。
 *
 * ## 为什么需要
 *
 * 闸门是逐帧判定的，一旦进入"每帧都拒/每帧都刷回"的病态状态，不节流就会把 logcat
 * 环形缓冲冲掉（2026-11-25 实测 `FLOOR_RESET pass=true` 3.5 分钟 2 332 行，见
 * [`docs/bugs/BUG-0195`] 同轮发现）。节流本身没被任何测试守过，改动一行就可能静默失效。
 *
 * ## 边界
 *
 * 只测**判定**，不测输出格式（[FlightTrace] 的 `emit` 走 Android `Log`，JVM 单测不可用）。
 * 每个用例用互不相同的 key，避免与其它用例共享游标。
 */
class FlightTraceThrottleTest {

    /** 1 秒窗口内第二次调用必须被拒。 */
    @Test
    fun `同一键在窗口内只放行一次`() {
        val key = "test.throttle.window"
        val first = FlightTrace.passThrottle(key, 1.0, nowNanos = 1_000_000_000L)
        val second = FlightTrace.passThrottle(key, 1.0, nowNanos = 1_500_000_000L)
        assertTrue("第一次必须放行", first)
        assertFalse("同一窗口内的第二次必须被拒", second)
    }

    /** 越过窗口后必须重新放行（节流不是"只报一次"）。 */
    @Test
    fun `越过窗口后重新放行`() {
        val key = "test.throttle.after-window"
        assertTrue(FlightTrace.passThrottle(key, 1.0, nowNanos = 0L))
        assertFalse(FlightTrace.passThrottle(key, 1.0, nowNanos = 900_000_000L))
        assertTrue(FlightTrace.passThrottle(key, 1.0, nowNanos = 1_100_000_000L))
    }

    /** 不同 key 各自独立（地板刷回与其它闸门不能互相吃掉）。 */
    @Test
    fun `不同键互不影响`() {
        val first = "test.throttle.key-a"
        val second = "test.throttle.key-b"
        assertTrue(FlightTrace.passThrottle(first, 1.0, nowNanos = 0L))
        assertTrue(FlightTrace.passThrottle(second, 1.0, nowNanos = 0L))
    }

    /** 窗口 ≤ 0 表示不节流（每帧都放行）。 */
    @Test
    fun `窗口为零表示不节流`() {
        val key = "test.throttle.no-window"
        repeat(5) {
            assertTrue(FlightTrace.passThrottle(key, 0.0, nowNanos = 0L))
        }
    }
}
