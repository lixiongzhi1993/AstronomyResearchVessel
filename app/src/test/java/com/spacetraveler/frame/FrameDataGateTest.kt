package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 帧数据契约的**回归锁**：后台结果只有在「代际还对 + 键还是想要的那一个」时才许采纳。
 *
 * 这些用例拦的是三类真实缺陷形态：
 * 1. 换星系后上一张天图回来，被当成新星系的天（窗外画了别处的天空）；
 * 2. 玩家已经切到别的取景，旧的贴图结果把新结果覆盖掉（菜单文字停在上一个选择）；
 * 3. 想要的键一变，链路被"在途标记"永久堵死（再也提交不上新的）。
 */
class FrameDataGateTest {

    @Test
    fun `代际与键都对时采纳`() {
        val gate = FrameDataGate()
        gate.want("galaxy-a|r0|h0")
        val ticket = gate.begin("galaxy-a|r0|h0")
        assertEquals(0L, ticket)
        assertTrue(gate.finish(ticket!!, "galaxy-a|r0|h0"))
        assertFalse(gate.isInFlight)
    }

    @Test
    fun `单飞：在途时第二次申请返回 null`() {
        val gate = FrameDataGate()
        gate.want("k1")
        assertEquals(0L, gate.begin("k1"))
        assertNull(gate.begin("k1"))
        assertNull(gate.begin("k2"))
        assertEquals("k1", gate.inFlight)
    }

    @Test
    fun `想要的键变了就不采纳，但在途标记必须清掉`() {
        val gate = FrameDataGate()
        gate.want("k1")
        val ticket = gate.begin("k1")!!
        // 玩家在结果回来之前换了取景
        gate.want("k2")
        assertFalse(gate.finish(ticket, "k1"))
        assertFalse(gate.isInFlight)
        // 新键必须能立刻提交（否则旧结果把链路堵死）
        assertEquals(ticket, gate.begin("k2"))
    }

    @Test
    fun `换场景后旧结果一律丢弃`() {
        val gate = FrameDataGate()
        gate.want("k1")
        val ticket = gate.begin("k1")!!
        val nextEpoch = gate.invalidate()
        assertEquals(1L, nextEpoch)
        assertFalse(gate.finish(ticket, "k1"))
        // 旧结果不得影响新代际的在途状态
        assertFalse(gate.isInFlight)
        gate.want("k1")
        val fresh = gate.begin("k1")!!
        assertTrue(fresh > ticket)
        assertTrue(gate.finish(fresh, "k1"))
    }

    @Test
    fun `旧代际的结果不会清掉新代际的在途`() {
        val gate = FrameDataGate()
        gate.want("old")
        val stale = gate.begin("old")!!
        gate.invalidate()
        gate.want("new")
        val current = gate.begin("new")!!
        // 旧结果晚到：既不能采纳，也不能把新在途标记清掉
        assertFalse(gate.finish(stale, "old"))
        assertEquals("new", gate.inFlight)
        assertTrue(gate.finish(current, "new"))
    }

    @Test
    fun `还没声明想要什么时不采纳`() {
        val gate = FrameDataGate()
        val ticket = gate.begin("k1")!!
        assertFalse(gate.finish(ticket, "k1"))
    }

    @Test
    fun `生产失败后可以立刻重试且不推进代际`() {
        val gate = FrameDataGate()
        gate.want("k1")
        val ticket = gate.begin("k1")!!
        gate.abandon(ticket)
        assertFalse(gate.isInFlight)
        assertEquals(0L, gate.epoch)
        assertEquals(ticket, gate.begin("k1"))
    }

    @Test
    fun `旧代际的 abandon 不影响新在途`() {
        val gate = FrameDataGate()
        gate.want("old")
        val stale = gate.begin("old")!!
        gate.invalidate()
        gate.want("new")
        gate.begin("new")
        gate.abandon(stale)
        assertEquals("new", gate.inFlight)
    }

    @Test
    fun `拒绝候选时保留旧图和输入签名且允许重试`() {
        val gate = FrameDataGate()
        var current = "old"
        val retired = mutableListOf<String>()
        gate.want("new")
        fun deliver(handleValid: Boolean, materialAccepts: Boolean) {
            gate.publish(
                checkNotNull(gate.begin("new")), "new",
                bind = { handleValid && materialAccepts },
                discard = { retired.add("new") },
                commit = {
                    retired.add(current)
                    current = "new"
                },
            )
        }
        deliver(false, true)
        deliver(true, false)
        assertEquals("old", current)
        assertFalse(gate.isInFlight)
        assertEquals(listOf("new", "new"), retired)
        deliver(true, true)
        assertEquals("new", current)
        assertEquals(listOf("new", "new", "old"), retired)
    }

    @Test
    fun `面板已收起或换页则拒绝候选且不触碰材质`() {
        val gate = FrameDataGate()
        for (key in listOf("", "another")) {
            gate.want("pending")
            val ticket = checkNotNull(gate.begin("pending"))
            gate.want(key)
            var discarded = false
            gate.publish(ticket, "pending", { error("不可换绑") }, { discarded = true }, { error("不可推进签名") })
            assertTrue(discarded)
            assertFalse(gate.isInFlight)
        }
    }
}
