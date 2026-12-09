package com.spacetraveler.tablet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `InstallRetryGate` 的纯函数锁（BUG-0312）。
 *
 * 缺陷形态：帧循环里的失败分支没有节流，同一份输入被重解 ≈90 次/秒，
 * 真机 4 分钟刷出 22 795 行日志。这里的用例把"冷却期"这个口径钉住：
 * 失败后 3 s 内不许再试，3 s 后必须允许，换输入（`reset`）必须立刻允许。
 */
class InstallRetryGateTest {
    /** 3 s 冷却，与 `TELESCOPE_RETRY_NANOS` / `COCKPIT_RETRY_NANOS` 同值。 */
    private val cooldownNanos = 3_000_000_000L

    /** 可控时钟：用例只推进它，不依赖真实时间。 */
    private var nowNanos = 1_000_000L

    private fun gate() = InstallRetryGate(cooldownNanos) { nowNanos }

    @Test
    fun `全新闸门立即可重试`() {
        val gate = gate()
        assertTrue("首次装配必须立刻允许，否则装配永远不会发生", gate.canRetry())
    }

    @Test
    fun `失败后三秒内不再重试三秒后放行`() {
        val gate = gate()
        gate.postFailure()

        // 冷却期内每帧都问一次（真机 90 帧/秒）：必须一直是 false，且查询本身不改变状态
        repeat(90) {
            assertFalse("冷却期第 $it 帧不该允许重试", gate.canRetry())
            nowNanos += 11_000_000L // ≈90 fps
        }
        assertFalse("≈1 秒时仍应在冷却", gate.canRetry())

        nowNanos += 2_500_000_000L // 累计 ≈3.5 秒
        assertTrue("冷却结束后必须放行，否则装不上的东西永远不再尝试", gate.canRetry())
    }

    @Test
    fun `reset 让冷却立刻结束`() {
        val gate = gate()
        gate.postFailure()
        assertFalse(gate.canRetry())

        // 换房间数据 / 拆场景重建：新输入下旧的失败结论作废
        gate.reset()
        assertTrue("换输入后必须立刻允许重解，不能等满 3 s", gate.canRetry())
    }

    @Test
    fun `冷却期重复 postFailure 不会累积超过一个周期`() {
        val gate = gate()
        gate.postFailure()
        nowNanos += cooldownNanos / 2
        // 理论上冷却期内不会被调用；即便被调用，也只从"此刻"重新计一个周期（不会叠加成 6 s）
        gate.postFailure()
        nowNanos += cooldownNanos - 1
        assertFalse("距新的失败时刻还差 1 ns，仍在冷却", gate.canRetry())
        nowNanos += 2
        assertTrue("一个周期后必须放行", gate.canRetry())
    }

    @Test
    fun `诊断读数区分冷却中与可重试`() {
        val gate = gate()
        assertEquals("可重试", gate.describe())
        gate.postFailure()
        assertTrue("冷却中必须能读出还剩多久", gate.describe().startsWith("冷却中"))
    }

    @Test
    fun `失败原因随失败写入_装上或换输入后清掉`() {
        val gate = gate()
        assertEquals("没失败过就没有原因", null, gate.lastFailureReason())

        gate.postFailure("望远镜放不下：最宽墙 2.06 m 已被舷窗占满 · 挪开舷窗或换更大的房间")
        assertEquals(
            "原因要能被 hud-4 页脚原样读出",
            "望远镜放不下：最宽墙 2.06 m 已被舷窗占满 · 挪开舷窗或换更大的房间",
            gate.lastFailureReason(),
        )

        // 装上（或换房间重解成功）后原因必须消失，否则页脚会一直挂着旧结论
        gate.reset()
        assertEquals("reset 必须清掉原因", null, gate.lastFailureReason())
    }

    @Test
    fun `空原因不写成空串`() {
        val gate = gate()
        gate.postFailure("   ")
        assertEquals("空白原因按「不解释」处理，不能变成空页脚", null, gate.lastFailureReason())
    }
}
