package com.spacetraveler.portal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PortalTraversalGate] 的回归锁（BUG-0236）。
 *
 * 缺陷形态：穿行锁只有"置位"，Stage 切换失败时没有任何出口 ⇒ 一次偶发失败把门永久锁死。
 * 这里把两条出口（明确失败 / 超时）与一次性提交（U9）都锁成断言。
 *
 * 时间一律注入，不读时钟 —— 断言因此可复现，不需要 `Thread.sleep`。
 */
class PortalTraversalGateTest {

    private val start = 1_000_000_000L
    private val timeout = PortalTraversalGate.DEFAULT_TIMEOUT_NANOS

    @Test
    fun `首次请求受理并进入 PENDING`() {
        val gate = PortalTraversalGate()

        assertEquals(PortalTraversalRequest.ACCEPTED, gate.request(start))
        assertEquals(PortalTraversalPhase.PENDING, gate.phase)
        assertFalse(gate.acceptsTraversal)
    }

    @Test
    fun `PENDING 期间的第二次请求被拒且不重置起点`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        assertEquals(PortalTraversalRequest.ALREADY_PENDING, gate.request(start + 500_000_000L))
        // 起点没被第二次请求刷新：否则连点会把超时无限推后（等于没有超时）
        assertEquals(500L, gate.pendingMillis(start + 500_000_000L))
    }

    @Test
    fun `切换失败立刻解锁并能再次请求_BUG-0236`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        assertTrue(gate.onFailed())
        assertEquals(PortalTraversalPhase.IDLE, gate.phase)
        assertTrue(gate.acceptsTraversal)
        // 修复前这一步永远不会发生：锁没有复位路径
        assertEquals(PortalTraversalRequest.ACCEPTED, gate.request(start + 1L))
    }

    @Test
    fun `超时之前不复位`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        assertFalse(gate.tick(start + timeout - 1L))
        assertEquals(PortalTraversalPhase.PENDING, gate.phase)
    }

    @Test
    fun `超时正好到点就复位_BUG-0236`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        assertTrue(gate.tick(start + timeout))
        assertEquals(PortalTraversalPhase.IDLE, gate.phase)
        assertTrue(gate.acceptsTraversal)
    }

    @Test
    fun `回调丢失时超时是唯一出口`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        // 不调 onFailed / onStageOpened（模拟 rig 收不到任何结果事件）
        assertTrue(gate.tick(start + timeout))
        assertEquals(PortalTraversalRequest.ACCEPTED, gate.request(start + timeout + 1L))
    }

    @Test
    fun `提交之后不接受新请求`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        gate.onStageOpened()

        assertEquals(PortalTraversalPhase.COMMITTED, gate.phase)
        assertEquals(PortalTraversalRequest.ALREADY_COMMITTED, gate.request(start + 1L))
    }

    @Test
    fun `提交之后失败与超时都不得回退_U9`() {
        val gate = PortalTraversalGate()

        gate.request(start)
        gate.onStageOpened()

        assertFalse(gate.onFailed())
        assertFalse(gate.tick(start + timeout * 10))
        assertEquals(PortalTraversalPhase.COMMITTED, gate.phase)
    }

    @Test
    fun `空闲时 tick 不报复位`() {
        val gate = PortalTraversalGate()

        // 空闲帧不该刷"已复位"日志（否则日志里读不出真复位）
        assertFalse(gate.tick(start))
        assertEquals(0L, gate.pendingMillis(start))
    }

    @Test
    fun `自定义超时被遵守`() {
        val gate = PortalTraversalGate(timeoutNanos = 200_000_000L)

        gate.request(start)
        assertFalse(gate.tick(start + 199_000_000L))
        assertTrue(gate.tick(start + 200_000_000L))
    }
}
