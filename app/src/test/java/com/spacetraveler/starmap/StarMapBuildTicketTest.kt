package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [StarMapBuildTicket] 的不变式。
 *
 * 这四条错一条，表现都是"点云停在旧帧"或"旧结果覆盖新网格"，在主线程上都看不出原因，
 * 所以必须在 JVM 上锁住。
 */
class StarMapBuildTicketTest {

    @Test
    fun `空闲时申请发出新票据并进入在飞`() {
        val ticket = StarMapBuildTicket().issue()

        assertEquals(1L, ticket.issuedSerial)
        assertEquals(1L, ticket.runningSerial)
        assertTrue(ticket.isRunning)
    }

    @Test
    fun `在飞时再申请保持单飞`() {
        val running = StarMapBuildTicket().issue()

        val again = running.issue()

        assertEquals(running, again)
        assertEquals(1L, again.issuedSerial)
    }

    @Test
    fun `只有当前那张的结果算数`() {
        val first = StarMapBuildTicket().issue()
        val second = first.complete(first.runningSerial).issue()

        assertFalse(second.isCurrent(first.runningSerial))
        assertTrue(second.isCurrent(second.runningSerial))
    }

    @Test
    fun `结账后在飞置空并推进已应用`() {
        val ticket = StarMapBuildTicket().issue()

        val done = ticket.complete(ticket.runningSerial)

        assertFalse(done.isRunning)
        assertEquals(1L, done.lastAppliedSerial)
        assertFalse(done.isCurrent(ticket.runningSerial))
    }

    @Test
    fun `过期票据结账不影响正在飞的那张`() {
        val running = StarMapBuildTicket().issue()

        val stale = running.complete(running.runningSerial + 7)

        assertEquals(running, stale)
        assertTrue(stale.isRunning)
    }

    @Test
    fun `放弃只放行下一张不伪造已应用`() {
        val running = StarMapBuildTicket().issue()

        val abandoned = running.abandon()

        assertFalse(abandoned.isRunning)
        assertEquals(0L, abandoned.lastAppliedSerial)
        assertEquals(2L, abandoned.issue().issuedSerial)
    }

    @Test
    fun `已应用的票据不能重复应用`() {
        val ticket = StarMapBuildTicket().issue()
        val done = ticket.complete(ticket.runningSerial)

        assertFalse(done.isCurrent(ticket.runningSerial))
    }
}
