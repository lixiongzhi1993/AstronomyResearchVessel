package com.spacetraveler.landing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ReactionSpeedLaw] 的判据（纯函数，JVM 可测）。
 *
 * 2026-11-20 用户拍板的口径：**降落与起飞共用同一条限速律**，
 * 速度上限 `max(h / 5 s, 1 m/s)`，保证任何时刻都有 5 秒反应时间。
 * 这条律同时被 `LandingDescent`（降落末段）与起飞流程（5 m → 100 m）使用，
 * 所以把它单独锁起来：改常数时两条流程会一起红，而不是只红一条。
 */
class ReactionSpeedLawTest {

    @Test
    fun `速度上限就是剩余距离除以反应时间`() {
        assertEquals(2.0, ReactionSpeedLaw.speedM(10.0), 1e-12)
        assertEquals(20.0, ReactionSpeedLaw.speedM(100.0), 1e-12)
        assertEquals(ReactionSpeedLaw.REACTION_SECONDS, 5.0, 0.0)
    }

    @Test
    fun `小距离下由一秒每米的下限接管`() {
        // h ≤ 5 m 时 h/5 ≤ 1，一律取下限；否则速度趋近 0，船永远到不了
        assertEquals(1.0, ReactionSpeedLaw.speedM(5.0), 1e-12)
        assertEquals(1.0, ReactionSpeedLaw.speedM(0.5), 1e-12)
        assertEquals(1.0, ReactionSpeedLaw.speedM(0.0), 1e-12)
        assertEquals(1.0, ReactionSpeedLaw.speedM(-3.0), 1e-12)
        assertTrue(ReactionSpeedLaw.speedM(Double.NaN).isFinite())
    }

    @Test
    fun `起飞从五米到一百米约二十秒`() {
        // 5·ln(100/5) + 5 = 14.98 + 5 ≈ 20.0 s（与 2026-11-20 的设计讨论一致）
        val seconds = ReactionSpeedLaw.secondsToCoverM(100.0)
        assertEquals(19.98, seconds, 0.05)
    }

    @Test
    fun `解析时长与逐帧推进一致`() {
        // 60 fps 推进到 0，与解析解的比较（中点积分略慢，容差 10%）
        var heightM = 100.0
        var seconds = 0.0
        val step = 1.0 / 60.0
        while (heightM > 0.0 && seconds < 200.0) {
            heightM = ReactionSpeedLaw.nextHeightM(heightM, step)
            seconds += step
        }
        assertEquals(ReactionSpeedLaw.secondsToCoverM(100.0), seconds, seconds * 0.10)
    }

    @Test
    fun `非法帧时长不推进`() {
        assertEquals(50.0, ReactionSpeedLaw.nextHeightM(50.0, 0.0), 1e-12)
        assertEquals(50.0, ReactionSpeedLaw.nextHeightM(50.0, -1.0), 1e-12)
        assertEquals(0.0, ReactionSpeedLaw.nextHeightM(0.0, 1.0), 1e-12)
    }
}
