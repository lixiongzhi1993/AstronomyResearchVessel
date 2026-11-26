package com.spacetraveler.warp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **`PACE` 探针节流闸门的锁**（BUG-0206）。
 *
 * 复现条件是"文本里有连续浮点值、每帧都变"，这里用"键不变而时间前进"来等价表达：
 * 闸门必须对**不变的键**只在心跳时刻放行，而不是每帧放行。
 */
class PaceTraceGateTest {

    private val fiveSeconds = PaceTraceGate.DEFAULT_HEARTBEAT_NANOS

    /** 首次进入接管：第一帧必须打（否则整段节奏一行都没有）。 */
    @Test
    fun `首次接管立刻放行`() {
        val gate = PaceTraceGate()
        assertTrue("首帧必须打", gate.shouldLog("FLIGHT|JUMP_CLUSTER", 0L))
    }

    /** 同一状态、心跳未到：必须全部拦住 —— 这正是原来刷屏的那一段。 */
    @Test
    fun `同一状态心跳未到一律拦住`() {
        val gate = PaceTraceGate()
        gate.shouldLog("FLIGHT|JUMP_CLUSTER", 0L)
        var logged = 0
        // 模拟 4 s 的帧（60 fps ⇒ 240 帧）：一帧都不该放行
        for (frame in 1..240) {
            val now = frame * 16_666_667L
            if (now >= fiveSeconds) break
            if (gate.shouldLog("FLIGHT|JUMP_CLUSTER", now)) logged++
        }
        assertTrue("心跳内不该再打，实际打了 $logged 行", logged == 0)
    }

    /** 状态一变立刻放行，不等心跳（相位 / 档位 / 入场级别切换必须当场可见）。 */
    @Test
    fun `状态变化立刻放行`() {
        val gate = PaceTraceGate()
        gate.shouldLog("FLIGHT|JUMP_CLUSTER", 0L)
        assertTrue("换档必须立刻打", gate.shouldLog("FLIGHT|JUMP_GALACTIC", 100L))
    }

    /** 心跳到点必须放行一行（否则长航段看不到倒计时在走）。 */
    @Test
    fun `心跳到点放行`() {
        val gate = PaceTraceGate()
        gate.shouldLog("FLIGHT|JUMP_CLUSTER", 0L)
        assertFalse("心跳前拦住", gate.shouldLog("FLIGHT|JUMP_CLUSTER", fiveSeconds - 1))
        assertTrue("心跳到点", gate.shouldLog("FLIGHT|JUMP_CLUSTER", fiveSeconds))
        assertFalse("心跳后立刻又拦住", gate.shouldLog("FLIGHT|JUMP_CLUSTER", fiveSeconds + 1))
    }

    /** 离开接管只打一次"结束"，之后一直静默（否则每帧一行"结束"）。 */
    @Test
    fun `离开接管只放行一次`() {
        val gate = PaceTraceGate()
        gate.shouldLog("ARRIVE|JUMP_GALACTIC", 0L)
        assertTrue("结束那一帧要打", gate.shouldLog(null, 100L))
        assertFalse("之后一直静默", gate.shouldLog(null, 200L))
        assertFalse("时钟走很久也静默", gate.shouldLog(null, 100L * fiveSeconds))
    }

    /** 从未接管（例如自由飞行）：一次都不该打。 */
    @Test
    fun `从未接管不打`() {
        val gate = PaceTraceGate()
        assertFalse("首帧不接管", gate.shouldLog(null, 0L))
        assertFalse("之后也不接管", gate.shouldLog(null, fiveSeconds))
    }

    /** 结束之后重新接管：必须立刻打（第二次跃迁要能看到新的节奏）。 */
    @Test
    fun `重新接管立刻放行`() {
        val gate = PaceTraceGate()
        gate.shouldLog("FLIGHT|JUMP_SECTOR", 0L)
        gate.shouldLog(null, 100L)
        assertTrue("重新接管必须打", gate.shouldLog("LOAD|JUMP_SECTOR", 200L))
    }
}
