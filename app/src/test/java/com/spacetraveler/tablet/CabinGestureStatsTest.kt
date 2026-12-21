package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.hud.adapter.TriggerClickOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手势计数表的**纯函数锁**（2026-12-09，用户要求采集手势数量与响应率）。
 *
 * 锁的是**口径**而不是数值：同一帧手部数据到底应该算成"没手"、"系统说捏了但我们没判出"、
 * 还是"判出了但被剑指压掉"，这三种在真机日志里长得一模一样（都是没动作），
 * 只有计数表分开记才不会又回到"感觉不灵敏"的猜法。
 */
class CabinGestureStatsTest {

    /** 造一帧手部数据（关节内容不参与计数，只要来源与捏合强度）。 */
    private fun handFrame(source: HandSource, gripAmount: Float): HandFrame =
        HandFrame(
            side = HandSide.RIGHT,
            joints = emptyMap(),
            source = source,
            gripAmount = gripAmount,
        )

    @Test
    fun `没有手的帧只记空帧_不算任何手势`() {
        val stats = CabinGestureStats()
        stats.onHandSample(emptyList())
        stats.onHandSample(emptyList())
        assertEquals(2, stats.sampledFrames)
        assertEquals(2, stats.framesEmpty)
        assertEquals(0, stats.framesWithHand)
        assertEquals("空帧里不该冒出系统捏合帧", 0, stats.systemPinchFrames)
    }

    @Test
    fun `系统报捏合与我们的分类器判出捏合要分开记`() {
        val stats = CabinGestureStats()
        // 平台说正在捏（gripAmount=0.9），但我们的几何判据没判出来
        stats.onHandSample(listOf(handFrame(HandSource.HAND_TRACKING, 0.9f)))
        stats.onRawGesture(HandGesture.NONE)
        // 平台说捏着，我们也判出来了
        stats.onHandSample(listOf(handFrame(HandSource.HAND_TRACKING, 0.8f)))
        stats.onRawGesture(HandGesture.PINCH)
        assertEquals(2, stats.framesWithHand)
        assertEquals(2, stats.systemPinchFrames)
        assertEquals("两帧里只有一帧判出捏合", 1, stats.rawPinchFrames)
    }

    @Test
    fun `同一次捏合按住不放只算一次手势_松开再捏算第二次`() {
        val stats = CabinGestureStats()
        stats.onStableGesture(HandGesture.PINCH)
        stats.onStableGesture(HandGesture.PINCH)
        stats.onStableGesture(HandGesture.PINCH)
        stats.onStableGesture(HandGesture.NONE)
        stats.onStableGesture(HandGesture.PINCH)
        assertTrue("两段捏合应记两次：${stats.summaryLine()}", stats.summaryLine().contains("捏合=2"))
    }

    @Test
    fun `响应率是认领除以注入_认领后没目标要折算进有效率`() {
        val stats = CabinGestureStats()
        repeat(4) { stats.onInject() }
        stats.onClaim("四面板HUD")
        stats.onClaim("四面板HUD")
        stats.onClaim("四面板HUD")
        stats.onDrop("HUD无目标")
        assertEquals(0.75f, stats.responseRate, 0.001f)
        // 三次认领里有一次落在空白处：玩家视角只有两次真的发生了动作
        assertEquals(0.5f, stats.effectiveRate, 0.001f)
    }

    @Test
    fun `没人认领就过期算丢弃_不算认领`() {
        val stats = CabinGestureStats()
        stats.onClickOutcome(TriggerClickOutcome.INJECTED, "未标注")
        stats.onClickOutcome(TriggerClickOutcome.EXPIRED, "未标注")
        assertEquals(1, stats.injected)
        assertEquals(0, stats.claimed)
        assertEquals(1, stats.dropped)
        assertTrue(stats.summaryLine().contains("过期未认领=1"))
    }

    @Test
    fun `本帧超龄但仍然有效要单独计数_它是旧口径把点击丢掉的证据`() {
        val stats = CabinGestureStats()
        stats.onClickOutcome(TriggerClickOutcome.INJECTED, "未标注")
        stats.onClickOutcome(TriggerClickOutcome.LATE_ACCEPTED, "四面板HUD")
        stats.onClickOutcome(TriggerClickOutcome.CLAIMED, "四面板HUD")
        assertEquals(1, stats.lateWithinFrame)
        assertEquals(1, stats.claimed)
        assertEquals(1f, stats.responseRate, 0.001f)
    }

    @Test
    fun `剑指压制与注入是两条独立的账`() {
        val stats = CabinGestureStats()
        stats.onStableGesture(HandGesture.PINCH)
        stats.onSwordSuppressed()
        assertEquals(0, stats.injected)
        assertEquals(1, stats.swordSuppressed)
    }
}
