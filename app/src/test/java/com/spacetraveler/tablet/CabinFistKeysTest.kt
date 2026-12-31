package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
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
    private fun pad(side: HandSide, grip: Boolean = false, trigger: Boolean = false): HandFrame {
        val point = Vec3(if (side == HandSide.LEFT) -.2f else .2f, 1.4f, -.55f)
        val wrist = HandJointPose(point, FlightQuat.IDENTITY)
        return HandFrame(side, mapOf(HandJointKind.WRIST to wrist), HandSource.CONTROLLER,
            if (grip) 1f else 0f, controllerTrigger = trigger)
    }

    @Test fun oppositeHandsCanGrabAndPinchAtTheSameTimeWithoutDebounce() {
        for (side in HandSide.entries) {
            val keys = CabinFistKeys()
            val hands = HandSide.entries.map { pad(it, it == side, it != side) }
            val right = hands.first { it.side == HandSide.RIGHT }
            val left = hands.first { it.side == HandSide.LEFT }
            val grip = hands.first { it.side == side }
            val trigger = hands.first { it.side != side }
            assertEquals(HandGesture.PINCH, keys.update(right, left))
            assertEquals(side, keys.controllerSide)
            assertTrue(keys.grabKey)
            assertEquals(grip, keys.grabHand(hands))
            assertNull(keys.heldPinchPoint(side, hands))
            assertEquals(trigger.side, keys.pinchSide)
            val pinch = keys.heldPinchPoint(trigger.side, hands)!!
            assertEquals(.04f, pinch.distanceTo(trigger.wrist!!.positionM), 1e-5f)
            assertEquals(HandGesture.NONE, keys.update(pad(HandSide.RIGHT), pad(HandSide.LEFT)))
            assertFalse(keys.primaryPinch)
            assertFalse(keys.grabKey)
        }
    }

    @Test fun controllerHandoffReleasesThePreviousGrabAndResetsOnSourceChange() {
        val keys = CabinFistKeys()
        val left = pad(HandSide.LEFT, grip = true)
        val right = pad(HandSide.RIGHT, grip = true)
        assertEquals(HandGesture.FIST, keys.update(null, left))
        keys.update(right, null)
        assertTrue(keys.controllerHandoff)
        assertNull(keys.grabHand(listOf(right)))
        keys.update(right, null)
        assertTrue(keys.grabKey)
        assertEquals(right, keys.grabHand(listOf(right)))
        keys.reset()
        assertFalse(keys.grabKey)
        assertFalse(keys.primaryPinch)
        assertNull(keys.controllerSide)
    }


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

    @Test
    fun shortLossFreezesOnlyTheControllingHandAndNeverStartsAnotherGrab() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        step(keys, clock, rightOpen, leftFist)
        repeat(5) {
            step(keys, clock, rightOpen, null)
            assertTrue(keys.grabKey)
            assertEquals(leftFist, keys.grabHand(listOf(rightOpen)))
            assertEquals(2, keys.gripFrames(listOf(rightOpen)).size)
        }
        step(keys, clock, rightOpen, leftFist)
        assertFalse(keys.controllerHandoff)
        repeat(7) { step(keys, clock, rightOpen, null) }
        assertFalse(keys.grabKey)
        assertTrue(keys.gripFrames(emptyList()).isEmpty())
        step(keys, clock, rightFist, null)
        keys.update(rightPoint, null, retaining = false)
        assertFalse(keys.grabKey)
    }

    @Test
    fun continuousOrIntermittentlyNoisyFistSurvivesButStuckSwordExpires() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(1200) {
            step(keys, clock, if (it > 800 && it % 5 != 0) rightPoint else rightFist, null)
            assertTrue(keys.grabKey)
        }
        repeat(16) { step(keys, clock, rightPoint, null) }
        assertFalse(keys.grabKey)
        step(keys, clock, rightFist, null)
        assertTrue(keys.grabKey)
        step(keys, clock, rightOpen, null)
        assertFalse(keys.grabKey)
    }

    @Test
    fun stalePlatformPinchCannotSwallowClearFist() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        fun stuck(frame: HandFrame) = frame.copy(source = com.spacetraveler.avatar.HandSource.HAND_TRACKING, gripAmount = 1f)
        repeat(6) { step(keys, clock, stuck(handOf(HandGesture.PINCH, HandSide.RIGHT)), null) }
        assertTrue(keys.primaryPinch)
        repeat(8) { step(keys, clock, stuck(rightFist), null) }
        assertTrue(keys.grabKey)
        assertFalse(keys.primaryPinch)
        step(keys, clock, stuck(rightOpen), null)
        assertFalse(keys.primaryPinch)
    }

    @Test fun musicReleaseAndLossUseOnlyTheOriginalHand() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        step(keys, clock, rightOpen, leftFist)
        assertEquals(leftFist, keys.musicHand(listOf(rightOpen, leftFist), false))
        step(keys, clock, rightOpen, null)
        assertEquals(leftFist, keys.musicHand(listOf(rightOpen), true))
        repeat(8) { step(keys, clock, rightOpen, null) }
        assertNull(keys.musicHand(listOf(rightOpen), true))
        val leftOpen = handOf(HandGesture.OPEN_PALM, HandSide.LEFT)
        step(keys, clock, rightOpen, leftFist)
        keys.musicHand(listOf(rightOpen, leftFist), false)
        step(keys, clock, rightFist, leftOpen)
        assertEquals(leftOpen, keys.musicHand(listOf(rightFist, leftOpen), true))
    }

    @Test fun heldMusicAndChartBlockHigherPriorityNewHitsUntilRelease() {
        val owner = GrabOwnerSnapshot()
        owner.beginFrame(null, "musicbox.record", false)
        owner.claim("tablet")
        assertEquals("musicbox.record", owner.get())
        assertFalse(owner.chartAvailable())
        owner.beginFrame(null, null, true)
        owner.claim("porthole")
        assertTrue(owner.chartAvailable())
        owner.beginFrame(null, null, false)
        owner.claim("tablet")
        owner.claim("console")
        assertEquals("tablet", owner.get())
    }

    private val rightOpen: HandFrame = handOf(HandGesture.OPEN_PALM, HandSide.RIGHT)

    /** 剑指 / 手枪指向：食指伸直、其余三根蜷着 —— 真机握拳抖动的实际形态（3 根 ≥ 保持阈值 2）。 */
    private val rightPoint: HandFrame = handOf(HandGesture.SWORD, HandSide.RIGHT)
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
     * 真机握拳会在 FIST 与**手枪指向 / 剑指**之间闪 50–250 ms（2026-12-09：3 s 里 8 次握拳进入）。
     *
     * 抓握键必须扛住这种抖动：否则推杆"推到一半被放开、再抓住时起点重算"，
     * 玩家感受就是"推杆推不动"。
     *
     * ## 为什么抖动用 `SWORD` 而不是 `OPEN_PALM`（2026-12-11 口径变更）
     *
     * `GripHold` 的口径是「保持看蜷起的**根数** ≥ [GripHold.HOLD_MIN_CURLED]（2 根），
     * 0.25 s 丢帧容忍只兜**没有手部数据**」——见 `gesture/GripHold.kt` 的阈值表。
     * 真机抖动是食指伸直（剑指 / 手枪指向），另外三根仍蜷着 ⇒ 3 根 ≥ 2，应当继续held。
     * 整只张开（0 根）是**真的松手**，它的判据在 `持续张开后抓握键会松开` 里，
     * 若把这个用例也写成 `OPEN_PALM`，就等于要求"张开手 0.25 s 内也不许松"——
     * 那与新的双阈值口径冲突，会让"放不下"变成合法行为。
     */
    @Test
    fun `握拳抖动不掉抓握键`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        repeat(8) { step(keys, clock, right = rightFist, left = null) }
        assertTrue(keys.grabKey)
        // 掉 5 帧（≈0.21 s，真机抖动窗口内）的剑指姿势后立刻回到握拳
        repeat(5) { step(keys, clock, right = rightPoint, left = null) }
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

    /**
     * 左手掐捏、右手张开 —— 两只手都用的玩家最常见的形态。
     *
     * 旧实现只认主手（右手）的捏合：右手在视野里时，左手怎么捏都不生效，
     * 唱片机永远收不到捏合（2026-12-11 真机反馈）。
     */
    @Test
    fun `左手掐捏时捏合成立 且判定点用左手`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        val leftPinch = handOf(HandGesture.PINCH, HandSide.LEFT)
        val hands = listOf(rightOpen, leftPinch)
        repeat(8) { step(keys, clock, right = rightOpen, left = leftPinch) }

        assertTrue("任意一侧掐捏都必须成立（玩家两只手都用）", keys.primaryPinch)
        assertEquals(HandSide.LEFT, keys.pinchSide)
        assertEquals("谁捏用谁的手：不能拿右手的点去判左手的捏", HandSide.LEFT, keys.gestureHand(hands)?.side)
    }

    @Test
    fun `拖轮盘时只跟起手侧的捏合点 丢手或松手不换手`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        val left = handOf(HandGesture.PINCH, HandSide.LEFT)
        val right = handOf(HandGesture.PINCH, HandSide.RIGHT)
        repeat(8) { step(keys, clock, right, left) }
        assertEquals(requireNotNull(left.pinchPointM), keys.heldPinchPoint(HandSide.LEFT, listOf(right, left)))
        assertNull(keys.heldPinchPoint(HandSide.LEFT, listOf(right)))
        val open = handOf(HandGesture.OPEN_PALM, HandSide.LEFT)
        repeat(12) { step(keys, clock, right, open) }
        assertTrue(keys.primaryPinch)
        assertNull(keys.heldPinchPoint(HandSide.LEFT, listOf(right, open)))
    }

    /** 右手掐捏时仍按右手（主手口径不变），避免"修正左手"把右手改坏。 */
    @Test
    fun `右手掐捏时捏合成立 且判定点用右手`() {
        val clock = FakeClock()
        val keys = keysWith(clock)
        val rightPinch = handOf(HandGesture.PINCH, HandSide.RIGHT)
        val hands = listOf(rightPinch, handOf(HandGesture.OPEN_PALM, HandSide.LEFT))
        repeat(8) { step(keys, clock, right = rightPinch, left = handOf(HandGesture.OPEN_PALM, HandSide.LEFT)) }

        assertTrue(keys.primaryPinch)
        assertEquals(HandSide.RIGHT, keys.pinchSide)
        assertEquals(HandSide.RIGHT, keys.gestureHand(hands)?.side)
    }
}
