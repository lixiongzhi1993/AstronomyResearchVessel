package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import com.spacetraveler.readout.ReadoutTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabHold] 的回归锁：**单手一件**与**句柄保持**（2026-12-12 真机反馈第 1、2 条）。
 *
 * 背景：六个抓握模块共用同一个握拳键、各自判几何，于是
 * - 抓着 B 经过 A 时，A 也会起抓（BUG-0329 复现第 2 次）；
 * - 快速拖动时手一帧跨过判定壳，按几何续持就掉（句柄没有保持到手势退出）。
 *
 * 两条不变式：
 * 1. `ownerPartId != null && ownerPartId != 本部位` 时**不许起抓**；
 * 2. 一旦 `GRABBED`，**只有 `gripHeld = false` 才放开**，与几何 / `hitPartId` 无关。
 */
class GrabHoldTest {

    private val tablet = GrabCatalog.tablet.id
    private val portholeGlass = GrabCatalog.portholeGlass.id

    @Test
    fun unlockCountdownFollowsTheCurrentHandAndDisappearsOnTheGrabFrame() {
        val hold = GrabHold()
        val id = GrabCatalog.joystick.id
        val hand = Vec3(0.2f, 1.1f, -0.5f)
        hold.update(id, false, 10.0, handM = hand)
        assertNull(hold.charge)
        for ((elapsed, seconds) in listOf(0.0 to 3, 0.999 to 3, 1.0 to 2, 1.999 to 2, 2.0 to 1, 2.999 to 1)) {
            val point = hand + Vec3.RIGHT * (elapsed.toFloat() * 0.01f)
            val state = hold.update(id, true, 11.0 + elapsed, handM = point)
            assertEquals(GrabHold.Phase.CHARGING, state.phase)
            assertEquals(GrabHold.Charge(point, seconds), hold.charge)
            assertEquals("解锁:${seconds}秒", ReadoutTexts.Chinese.grabUnlock(seconds))
        }
        assertEquals(GrabHold.Phase.GRABBED, hold.update(id, true, 14.0, handM = hand).phase)
        assertNull(hold.charge)
        hold.release()
        assertNull(hold.charge)
    }

    @Test
    fun missingHandCoordinatesDoNotChangeTheChargePhase() {
        val hold = GrabHold()
        hold.update(GrabCatalog.console.id, true, 0.0)
        assertEquals(GrabHold.Charge(null, 3), hold.charge)
        hold.forceGrab(GrabCatalog.console.id)
        assertNull(hold.charge)
    }

    @Test
    fun cancelledAndInstantGrabsNeverKeepAStaleCountdown() {
        val hold = GrabHold()
        val id = GrabCatalog.console.id
        fun step(part: String?, time: Double, grip: Boolean = true) {
            hold.update(part, grip, time, handM = Vec3.FORWARD)
        }
        step(id, 0.0)
        step(id, 2.2)
        assertEquals(1, hold.charge?.secondsLeft)
        step(null, 2.3)
        assertNull(hold.charge)
        step(id, 2.4)
        assertEquals(3, hold.charge?.secondsLeft)
        step(id, 2.5, grip = false)
        assertNull(hold.charge)
        step(id, 3.0)
        step(GrabCatalog.throttle.id, 5.1)
        assertEquals(3, hold.charge?.secondsLeft)
        step(GrabCatalog.throttleLever.id, 5.2)
        assertEquals(GrabHold.Phase.GRABBED, hold.state().phase)
        assertNull(hold.charge)
    }

    @Test
    fun `empty hand can begin a grab as before`() {
        val hold = GrabHold()
        val state = hold.update(tablet, gripHeld = true, nowSeconds = 0.0, ownerPartId = null)
        assertEquals(GrabHold.Phase.GRABBED, state.phase)
        assertEquals(tablet, state.partId)
        assertTrue("平板是即时抓握，当帧就是 GRABBED", state.mode == GrabMode.INSTANT)
    }

    @Test
    fun `another module holding an object blocks the beginning of a second grab`() {
        val hold = GrabHold()
        val state =
            hold.update(
                hitPartId = portholeGlass,
                gripHeld = true,
                nowSeconds = 0.0,
                // 另一件（平板）已在手上：这就是"抓着 B 经过 A"的那一帧
                ownerPartId = tablet,
            )
        assertEquals("已经有人拿着东西时不许起抓", GrabHold.Phase.IDLE, state.phase)
        assertNull(state.partId)
    }

    @Test
    fun `blocked frame keeps the same part blocked on later frames`() {
        val hold = GrabHold()
        var now = 0.0
        repeat(5) {
            now += 0.016
            val state = hold.update(portholeGlass, true, now, ownerPartId = tablet)
            assertEquals(GrabHold.Phase.IDLE, state.phase)
        }
        // 持有者松手后（ownerPartId = null）才允许起抓
        val state = hold.update(portholeGlass, true, now + 0.016, ownerPartId = null)
        assertEquals(GrabHold.Phase.GRABBED, state.phase)
    }

    @Test
    fun `charging is abandoned when another module becomes the holder`() {
        val hold = GrabHold(selfLockSeconds = 3.0)
        // 自锁定部位开始蓄力（舷窗外框是 SELF_LOCKING）
        val charging =
            hold.update(GrabCatalog.porthole.id, true, 0.0, ownerPartId = null)
        assertEquals(GrabHold.Phase.CHARGING, charging.phase)
        // 同帧别处已经授予了别人：让位（先到者赢）
        val yielded =
            hold.update(GrabCatalog.porthole.id, true, 0.5, ownerPartId = tablet)
        assertEquals(GrabHold.Phase.IDLE, yielded.phase)
    }

    @Test
    fun `grabbed handle persists while the geometry is lost but the gesture is held`() {
        val hold = GrabHold()
        hold.update(tablet, true, 0.0, ownerPartId = null)
        // 快速拖动：本帧手没有碰到任何部位（hitPartId = null），握拳仍在
        val state = hold.update(null, true, 0.016, ownerPartId = null)
        assertEquals("抓握期内几何短暂判不中不得丢句柄", GrabHold.Phase.GRABBED, state.phase)
        assertEquals(tablet, state.partId)
        // 换到另一个部位上（手掠过另一件）：仍然只拿原来那件
        val grazing = hold.update(portholeGlass, true, 0.032, ownerPartId = null)
        assertEquals(GrabHold.Phase.GRABBED, grazing.phase)
        assertEquals(tablet, grazing.partId)
        // 只有手势退出才放开
        val released = hold.update(null, false, 0.048, ownerPartId = null)
        assertEquals(GrabHold.Phase.IDLE, released.phase)
    }

    @Test
    fun `owner equal to own part does not block the self-locking charge`() {
        val hold = GrabHold(selfLockSeconds = 1.0)
        hold.update(GrabCatalog.porthole.id, true, 0.0, ownerPartId = null)
        // 组合根把本模块自己的 partId 当持有者回传：不得把自己拦掉
        val mid = hold.update(GrabCatalog.porthole.id, true, 0.5, ownerPartId = GrabCatalog.porthole.id)
        assertEquals(GrabHold.Phase.CHARGING, mid.phase)
        val done = hold.update(GrabCatalog.porthole.id, true, 1.1, ownerPartId = GrabCatalog.porthole.id)
        assertEquals(GrabHold.Phase.GRABBED, done.phase)
    }
}
