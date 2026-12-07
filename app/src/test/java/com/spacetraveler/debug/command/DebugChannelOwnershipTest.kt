package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 调试指令端口归属状态机的回归锁（审查 R10，2026-12-05）。
 *
 * ## 为什么这里必须有测试
 *
 * 这套状态机要防的是一类**只在 Stage 交接的几百毫秒里**才会出现的缺陷：
 * 两个 Stage 同时监听同一个端口时，发出去的 `board` / `land` 会落在即将销毁的那一侧，
 * 表现为"指令回了 ok，但画面没变"。实机复现要掐准交接窗口，人眼也看不出来，
 * 所以必须把它压缩成纯函数，用用例把不变式钉住：
 *
 * 1. 同一时刻**最多一个**活跃所有者；
 * 2. 排队者不含重复项，先来先得；
 * 3. 交还非活跃者只影响排队队列，不影响活跃者；
 * 4. 比较用**同一性**（`===`），两个 Stage 恰好同名也不会被误认。
 */
class DebugChannelOwnershipTest {

    /** 模拟一个 Stage 的消费者 token（真实代码里是 `DebugCommandInbox` 实例）。 */
    private class FakeConsumer(val name: String)

    @Test
    fun `空窗期没有活跃所有者`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()

        assertNull(ownership.activeOwner())
        assertTrue(ownership.waitingOwners().isEmpty())
    }

    @Test
    fun `第一个 claim 立刻活跃`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")

        assertEquals(ChannelClaim.ACTIVE, ownership.claim(cabin))
        assertSame(cabin, ownership.activeOwner())
    }

    @Test
    fun `重复 claim 幂等且不进排队`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")
        ownership.claim(cabin)

        assertEquals(ChannelClaim.ALREADY_ACTIVE, ownership.claim(cabin))
        assertSame(cabin, ownership.activeOwner())
        assertTrue(ownership.waitingOwners().isEmpty())
    }

    @Test
    fun `后来者排队，前一个交还时晋升`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")
        val surface = FakeConsumer("surface")
        ownership.claim(cabin)

        assertEquals(ChannelClaim.QUEUED, ownership.claim(surface))
        assertSame(cabin, ownership.activeOwner())
        assertEquals(listOf(surface), ownership.waitingOwners())

        assertSame(surface, ownership.release(cabin))
        assertSame(surface, ownership.activeOwner())
        assertTrue(ownership.waitingOwners().isEmpty())
    }

    @Test
    fun `最后一人交还后进入空窗期`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")
        ownership.claim(cabin)

        assertNull(ownership.release(cabin))
        assertNull(ownership.activeOwner())
    }

    @Test
    fun `交还排队者只退出队列，不影响活跃者`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")
        val surfA = FakeConsumer("surface-a")
        val surfB = FakeConsumer("surface-b")
        ownership.claim(cabin)
        ownership.claim(surfA)
        ownership.claim(surfB)

        assertNull(ownership.release(surfA))
        assertSame(cabin, ownership.activeOwner())
        assertEquals(listOf(surfB), ownership.waitingOwners())
    }

    @Test
    fun `排队遵循先来先得且不重复`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("cabin")
        val first = FakeConsumer("first")
        val second = FakeConsumer("second")
        ownership.claim(cabin)
        ownership.claim(first)
        ownership.claim(second)
        // 重复 claim 不应把 first 挪到队尾，也不应出现两条
        ownership.claim(first)

        assertEquals(listOf(first, second), ownership.waitingOwners())
        assertSame(first, ownership.release(cabin))
    }

    @Test
    fun `比较用同一性而不是内容相等`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()
        val cabin = FakeConsumer("same-name")
        val impostor = FakeConsumer("same-name")
        ownership.claim(cabin)

        // 同名不同实例：不是 ALREADY_ACTIVE，而是排队
        assertEquals(ChannelClaim.QUEUED, ownership.claim(impostor))
        assertSame(cabin, ownership.activeOwner())
    }

    @Test
    fun `describe 能区分空窗期与活跃`() {
        val ownership = DebugChannelOwnership<FakeConsumer>()

        assertTrue(ownership.describe().contains("空窗期"))

        ownership.claim(FakeConsumer("cabin"))
        assertTrue(ownership.describe().contains("活跃"))
    }
}
