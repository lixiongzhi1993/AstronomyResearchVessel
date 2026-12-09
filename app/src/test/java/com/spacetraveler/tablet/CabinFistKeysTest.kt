package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抓握键的**控制手**口径锁（BUG-0330 / BUG-0328 候选 A）。
 *
 * ## 为什么这条用例存在
 *
 * 座舱三件套曾经写死 `isFist(HandSide.RIGHT)`，判定点也按右手取。于是：
 * - 只用**左手**握拳贴三件套 ⇒ 抓握键恒为 false，一条 `COCKPIT-GRAB` 都不会出现；
 * - 玩家用左手时，判定点仍是**另一只手**的掌心 —— 方向固定朝另一侧偏，
 *   与"关节坐标系不同"在日志上无法区分（真机 `GRAB-ARB` 的 `换手=` 一直在涨，正是这件事）。
 *
 * 这里锁四件事：左手能独立成立抓握键、抓握手与抓握键同源、换手那一帧当帧松开、
 * 以及**握拳抖动不掉键**（BUG-0334：真机握拳会在 FIST / 手枪指向之间闪 50–250 ms）。
 */
class CabinFistKeysTest {

    /** 合成一帧指定手势的手。 */
    private fun handOf(gesture: HandGesture, side: HandSide): HandFrame =
        HandGestureSynthesis.frame(gesture, side = side)

    /** 假时钟：让"握拳保持"可被确定性验证（产品里用 `System.nanoTime`）。 */
    private class FakeClock(private var seconds: Double = 0.0) {
        fun now(): Double = seconds

        fun advance(delta: Double) {
            seconds += delta
        }
    }

    /** 一帧的时长（秒）：与本机实测 ~24 fps 同一量级。 */
    private val frameSeconds = 0.042

    /** 新建一套绑定假时钟的抓握键。 */
    private fun keysWith(clock: FakeClock): CabinFistKeys = CabinFistKeys(clockSeconds = clock::now)

    /** 吃一帧并推进假时钟。 */
    private fun step(keys: CabinFistKeys, clock: FakeClock, right: HandFrame?, left: HandFrame?) {
        clock.advance(frameSeconds)
        keys.update(rightFrame = right, leftFrame = left)
    }

    private val rightOpen: HandFrame = handOf(HandGesture.OPEN_PALM, HandSide.RIGHT)
    private val leftFist: HandFrame = handOf(HandGesture.FIST, HandSide.LEFT)
    private val rightFist: HandFrame = handOf(HandGesture.FIST, HandSide.RIGHT)

    @Test
    fun `只用左手握拳时抓握键成立`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) { step(keys, clock, right = rightOpen, left = leftFist) }
        assertEquals("控制手必须是真正握拳的那只", HandSide.LEFT, keys.controllerSide)
        assertTrue(keys.grabKey)
        // 旧实现读的是这一条：右手没握拳 ⇒ 座舱永远不认抓握
        assertFalse(keys.isFist(HandSide.RIGHT))
    }

    @Test
    fun `抓握手与抓握键同源`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        val hands = listOf(rightOpen, leftFist)
        repeat(8) { step(keys, clock, right = rightOpen, left = leftFist) }
        assertEquals("判定点必须来自控制手，不能自己挑手", HandSide.LEFT, keys.grabHand(hands)?.side)
    }

    @Test
    fun `双手都握拳时右优先`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) { step(keys, clock, right = rightFist, left = leftFist) }
        assertEquals("项目主手口径：双手同时握拳取右手", HandSide.RIGHT, keys.controllerSide)
        assertTrue(keys.grabKey)
    }

    @Test
    fun `换手那一帧抓握键不成立`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        // 两只手都握拳 ⇒ 右优先（主手口径）
        repeat(8) { step(keys, clock, right = rightFist, left = leftFist) }
        assertEquals(HandSide.RIGHT, keys.controllerSide)
        // 右手松开、左手仍然握着 ⇒ 控制手在右手保持窗口过去后由左手接管
        var sawHandoff = false
        repeat(40) {
            step(keys, clock, right = rightOpen, left = leftFist)
            if (keys.controllerHandoff) {
                sawHandoff = true
                assertFalse("换手当帧必须松开（物体跟着上一只手的偏移，不松会瞬移）", keys.grabKey)
                assertNull("换手当帧不给抓握手", keys.grabHand(listOf(rightOpen, leftFist)))
            }
        }
        assertTrue("左手接管必须记一次换手", sawHandoff)
        assertEquals(HandSide.LEFT, keys.controllerSide)
    }

    /**
     * 真机握拳会在 FIST 与手枪指向之间闪 50–250 ms（2026-12-09：3 s 里 8 次握拳进入）。
     *
     * 抓握键必须扛住这种抖动：否则推杆"推到一半被放开、再抓住时起点重算"，
     * 玩家感受就是"推杆推不动"。
     */
    @Test
    fun `握拳抖动不掉抓握键`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) { step(keys, clock, right = rightFist, left = null) }
        assertTrue(keys.grabKey)
        // 掉 5 帧（≈0.21 s，真机抖动窗口内）后立刻回到握拳
        repeat(5) { step(keys, clock, right = rightOpen, left = null) }
        assertTrue("0.25 s 内的手形抖动不能松手", keys.grabKey)
        repeat(3) { step(keys, clock, right = rightFist, left = null) }
        assertTrue(keys.grabKey)
    }

    /** 真正松手（持续张开）必须松开，保持不能变成"放不下"。 */
    @Test
    fun `持续张开后抓握键会松开`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) { step(keys, clock, right = rightFist, left = null) }
        assertTrue(keys.grabKey)
        // 0.25 s 保持 + 余量：约 10 帧
        repeat(12) { step(keys, clock, right = rightOpen, left = null) }
        assertFalse("张开超过保持窗口必须松开", keys.grabKey)
        assertNull(keys.controllerSide)
    }

    @Test
    fun `两只手都没握拳时没有抓握键`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) {
            step(
                keys,
                clock,
                right = rightOpen,
                left = handOf(HandGesture.OPEN_PALM, HandSide.LEFT),
            )
        }
        assertNull(keys.controllerSide)
        assertFalse(keys.grabKey)
        // 注意：`grabHand` 在没有控制手时仍会按"右优先"给一只手（位置读数用），
        // 抓握判定必须**只用 `grabKey` 闸住**，不要拿"有没有手"当"抓没抓住"。
        assertNull("没有手部数据时没有抓握手", keys.grabHand(emptyList()))
    }
}
