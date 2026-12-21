package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeCrosshairLink]：望远镜准星与导航系统"单向通知 + 结果反馈"的状态锁。
 *
 * ## 钉住的用户口径（2026-12-02 原话）
 *
 * > 望远镜锁定目标时是向导航系统发送锁定目标的信息，如果导航系统判断需要锁定此目标，
 * > 则执行锁定，并将锁定成功信息反馈给望远镜，望远镜准心变绿。同理如果锁定失败，
 * > 或者被导航系统切换了锁定目标，则望远镜准心变黄，望远镜不会跟随导航系统去瞄准新目标。
 *
 * 三条规则各一组用例：**回执才变绿**、**改锁就回黄**、**不跟随**（状态机不含角度）。
 */
class TelescopeCrosshairLinkTest {

    @Test
    fun `默认是黄色未锁定`() {
        val link = TelescopeCrosshairLink()
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertFalse(link.isLocked)
        assertNull(link.lockedTargetId)
        assertNull(link.lockedLabel)
    }

    @Test
    fun `只有回执成功才变绿`() {
        val link = TelescopeCrosshairLink()
        // 玩家点了准星 → rig 只"通知导航"，本状态机在回执前必须仍是黄
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertTrue(link.confirmLock("sol/mars", "火星"))
        assertEquals(TelescopeCrosshairState.LOCKED, link.state)
        assertTrue(link.isLocked)
        assertEquals("sol/mars", link.lockedTargetId)
        assertEquals("火星", link.lockedLabel)
    }

    @Test
    fun `导航拒绝回执时保持黄色`() {
        val link = TelescopeCrosshairLink()
        assertFalse(link.rejectLock())
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertNull(link.lockedTargetId)
    }

    @Test
    fun `已锁定后导航拒绝回执退回黄色`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertTrue(link.rejectLock())
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertNull(link.lockedTargetId)
        assertNull(link.lockedLabel)
    }

    @Test
    fun `重复回执同一个目标不算变化`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertFalse(link.confirmLock("sol/mars", "火星"))
        assertEquals(TelescopeCrosshairState.LOCKED, link.state)
    }

    @Test
    fun `回执换成另一个目标算变化`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertTrue(link.confirmLock("sol/jupiter", "木星"))
        assertEquals("sol/jupiter", link.lockedTargetId)
        assertEquals("木星", link.lockedLabel)
    }

    @Test
    fun `空 id 的回执不锁`() {
        val link = TelescopeCrosshairLink()
        assertFalse(link.confirmLock("", "空"))
        assertFalse(link.isLocked)
    }

    @Test
    fun `导航清锁时回黄`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertEquals(TelescopeNavDrift.NAV_CLEARED, link.observeNavigation(null))
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertNull(link.lockedTargetId)
    }

    @Test
    fun `导航改锁别的目标时回黄且不跟随`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        // 玩家（或平板星图）在别处把导航改锁到土星：望远镜只回黄，不改指向
        assertEquals(TelescopeNavDrift.NAV_SWITCHED, link.observeNavigation("sol/saturn"))
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertNull(link.lockedTargetId)
        // 关键：不跟随 —— 状态机不记录、也不接受"被塞进来的新目标"
        assertNull(link.lockedTargetId)
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
    }

    @Test
    fun `导航仍锁同一个目标时保持绿色`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertEquals(TelescopeNavDrift.STILL_LOCKED, link.observeNavigation("sol/mars"))
        assertEquals(TelescopeCrosshairState.LOCKED, link.state)
    }

    @Test
    fun `未锁定时对账是空操作`() {
        val link = TelescopeCrosshairLink()
        assertEquals(TelescopeNavDrift.NOT_LOCKED, link.observeNavigation("sol/mars"))
        assertEquals(TelescopeCrosshairState.AIMING, link.state)
        assertEquals(TelescopeNavDrift.NOT_LOCKED, link.observeNavigation(null))
    }

    @Test
    fun `手动解除锁定回黄`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        assertTrue(link.release())
        assertFalse(link.isLocked)
        // 已经黄了再解一次不算变化
        assertFalse(link.release())
    }

    @Test
    fun `名字：未锁定看瞄准谁，锁定看锁的是谁`() {
        val link = TelescopeCrosshairLink()
        assertEquals("土星", link.displayLabel("土星"))
        assertNull(link.displayLabel(null))

        link.confirmLock("sol/mars", "火星")
        // 锁着的时候准星飘到别的星上：名字仍是被锁的那个（否则会读成"锁了土星"）
        assertEquals("火星", link.displayLabel("土星"))
        // 锁定目标没有名字时退回瞄准名，总比一片空白好
        val anonymous = TelescopeCrosshairLink()
        anonymous.confirmLock("sol/unknown", null)
        assertEquals("土星", anonymous.displayLabel("土星"))
    }

    @Test
    fun `锁定后瞄准名变化不影响锁定目标`() {
        val link = TelescopeCrosshairLink()
        link.confirmLock("sol/mars", "火星")
        link.displayLabel("木星")
        assertEquals("sol/mars", link.lockedTargetId)
        assertEquals(TelescopeCrosshairState.LOCKED, link.state)
    }
}
