package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [FrameBudgetGate] 的纯状态机锁 —— BUG-0349 / BUG-0355 共有的形态：
 * **按墙上时间节流的重活，单次耗时超过节流阈值 ⇒ 判据每帧都成立 ⇒ 自锁闭环**。
 *
 * 这个闸的验收不是"间隔看起来合理"，而是下面这条可断言的不变式：
 *
 * > 单次耗时 `c` 之后，下一次允许执行前必须再经过 `max(最小间隔, 3c)`；
 * > 于是重活占比永远 ≤ `c / (c + 3c) = 25%`（按最坏情况算），不会随 `c` 增大而变差。
 *
 * 也就是说：**越慢越要少做**，而不是"越慢越每帧都做"。
 */
class FrameBudgetGateTest {

    @Test
    fun `忙帧只延后一次且保留首次补齐和复位语义`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        assertTrue(gate.admitUpdate(frameBusy = true))
        gate.recordCost(0.002f)
        assertFalse(gate.admitUpdate(frameBusy = false))
        gate.forceDue()
        assertTrue(gate.admitUpdate(frameBusy = true))
        gate.recordCost(0.002f)
        gate.advance(0.11f)
        assertFalse(gate.admitUpdate(frameBusy = true))
        gate.advance(0.02f)
        assertTrue(gate.admitUpdate(frameBusy = true))
        gate.recordCost(0.002f)
        gate.advance(0.11f)
        assertFalse(gate.admitUpdate(frameBusy = true))
        gate.reset()
        assertTrue(gate.admitUpdate(frameBusy = true))
    }

    @Test
    fun `首次永远到期`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        assertTrue("第一次必须允许执行", gate.isDue())
        assertTrue("没执行过时只受最小间隔约束", gate.requiredIntervalSeconds() == 0.1f)
    }

    @Test
    fun `按帧时间累加到期 与墙钟无关`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.002f)
        gate.advance(0.033f)
        gate.advance(0.033f)
        assertFalse("0.066 s < 0.1 s，不该到期", gate.isDue())
        gate.advance(0.040f)
        assertTrue("0.106 s ≥ 0.1 s，必须到期", gate.isDue())
    }

    @Test
    fun `单次耗时超过最小间隔时按三倍成本放慢`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.171f)
        assertEquals(
            "171 ms 一次 ⇒ 下一次必须等 3×171 ms（否则重活占比不再有上界）",
            0.513f,
            gate.requiredIntervalSeconds(),
            1e-4f,
        )
        gate.advance(0.2f)
        assertFalse("0.2 s 远不够 0.513 s —— 这正是修 BUG-0355 的那条判据", gate.isDue())
        gate.advance(0.32f)
        assertTrue("累计超过 0.513 s 后必须到期", gate.isDue())
    }

    @Test
    fun `间隔取最小间隔与三倍成本的较大者`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.001f)
        assertEquals("1 ms 的工作不该把节奏拖慢到 0.1 s 以下", 0.1f, gate.requiredIntervalSeconds(), 1e-6f)
        gate.recordCost(0.05f)
        assertEquals("50 ms 工作 ⇒ 3×50 ms > 0.1 s", 0.15f, gate.requiredIntervalSeconds(), 1e-6f)
    }

    @Test
    fun `超预算只记账不改判定`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.02f)
        assertTrue("20 ms > 8 ms 预算", gate.isOverBudget())
        assertEquals(
            "预算本身不参与节流判定，只用来告警（3×20 ms < 最小间隔 ⇒ 仍是 0.1 s）",
            0.1f,
            gate.requiredIntervalSeconds(),
            1e-6f,
        )

        gate.recordCost(0.004f)
        assertFalse("4 ms 未超预算", gate.isOverBudget())
    }

    @Test
    fun `recordCost 会清零累计时间`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.01f)
        gate.advance(0.09f)
        gate.recordCost(0.01f)
        assertFalse("刚执行过，累计时间已清零，不该立刻又到期", gate.isDue())
    }

    @Test
    fun `非法帧时间被忽略`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.01f)
        gate.advance(0f)
        gate.advance(-1f)
        gate.advance(Float.NaN)
        gate.advance(Float.POSITIVE_INFINITY)
        assertFalse("暂停 / 恢复的首帧不许把闸推过阈值", gate.isDue())
    }

    @Test
    fun `非法的成本按零计`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(Float.NaN)
        assertEquals("非有限成本不该让间隔变成 NaN", 0.1f, gate.requiredIntervalSeconds(), 1e-6f)
        gate.recordCost(-5f)
        assertEquals("负成本按 0 计", 0.1f, gate.requiredIntervalSeconds(), 1e-6f)
        assertFalse("成本 0 不超预算", gate.isOverBudget())
    }

    @Test
    fun `forceDue 让下一帧立刻到期`() {
        // 本项目的用例：遮罩两片，首帧只建了前片，后片必须在下一帧补上。
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.15f)
        assertFalse("按自然间隔此时不该到期", gate.isDue())
        gate.forceDue()
        assertTrue("补齐用的强制到期必须立即生效", gate.isDue())
    }

    @Test
    fun `reset 回到未执行状态`() {
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        gate.recordCost(0.2f)
        gate.reset()
        assertTrue("退出疾驰档后重新进入，第一次必须放行", gate.isDue())
        assertEquals("reset 也要把成本清零", 0.1f, gate.requiredIntervalSeconds(), 1e-6f)
        assertFalse("成本清零后不该报超预算", gate.isOverBudget())
    }

    @Test
    fun `自锁闭环在机制上不可能发生`() {
        // 复现 BUG-0355 的输入序列：每次执行 171 ms、每帧 0.2 s。
        // 旧判据（since >= 0.1）会判"每帧到期"；闸必须判出"绝大多数帧不必执行"。
        val gate = FrameBudgetGate(minimumIntervalSeconds = 0.1f, budgetSeconds = 0.008f)
        var executedFrames = 0
        repeat(10) {
            gate.advance(0.2f)
            if (gate.isDue()) {
                executedFrames++
                gate.recordCost(0.171f)
            }
        }
        assertTrue(
            "10 帧里最多只该执行 4 次（实际 $executedFrames）",
            executedFrames <= 4,
        )
    }
}
