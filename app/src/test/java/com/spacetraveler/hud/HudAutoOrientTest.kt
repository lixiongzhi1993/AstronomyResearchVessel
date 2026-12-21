package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 整组自动朝向的状态机（用户 2026-12-03 需求第 3 条）。
 *
 * 用户原话拆成可断言的五条：
 * 1. 视线落在左右边界线之内 ⇒ 方位不变；
 * 2. 偏出边界**超过 1 s** 才开始转（不是一偏出就转）；
 * 3. 开始转之后以固定角速度追视线，**追到正前方**才停；
 * 4. 停下之后不自动再转，直到视线**再次**偏出边界；
 * 5. 手动模式（`enabled = false`）不产生任何写值。
 */
class HudAutoOrientTest {

    /** 一次 update 的固定帧长（秒）：60 fps。 */
    private val frameSeconds = 1f / 60f

    private fun HudAutoOrient.up(
        gaze: Float,
        deck: Float = 0f,
        now: Double,
        enabled: Boolean = true,
        delta: Float = frameSeconds,
    ): Float? = update(gaze, deck, enabled, now, delta)

    @Test
    fun `边界由槽位方位加半个面板张角给出`() {
        // 30° 槽位 + 8° 半张角 = 38°（用户 2026-12-07：整组 76° 全角，落在中央 90° 内）
        assertEquals(38f, HUD_DECK_HALF_SPAN_DEGREES, 0.01f)
        val span = hudDeckSpanDegrees(10f)
        assertEquals(-28f, span.leftEdgeDegrees, 0.01f)
        assertEquals(48f, span.rightEdgeDegrees, 0.01f)
        assertTrue(hudGazeInsideDeckSpan(45f, 10f))
        assertFalse(hudGazeInsideDeckSpan(55f, 10f))
    }

    @Test
    fun `视线在边界之内方位不变`() {
        val orient = HudAutoOrient()
        var now = 0.0
        repeat(180) {
            now += frameSeconds
            assertNull("30° 在边界（±38°）内，不该转", orient.up(gaze = 30f, now = now))
            assertFalse(orient.following)
        }
    }

    @Test
    fun `偏出边界不满一秒不转`() {
        val orient = HudAutoOrient()
        assertNull(orient.up(gaze = 80f, now = 0.0))
        assertNull("0.9 s 还不够", orient.up(gaze = 80f, now = 0.9))
        assertFalse(orient.following)
    }

    @Test
    fun `偏出一秒后开始以固定角速度追随`() {
        val orient = HudAutoOrient()
        orient.up(gaze = 80f, now = 0.0)
        assertNull("刚好到闸门的那一帧开始追随，但先转一步见下条", orient.up(gaze = 80f, now = 0.9))
        // 1.0 s 这一帧触发：90°/s × 1/60 s = 1.5°
        assertEquals(1.5f, orient.up(gaze = 80f, now = 1.0)!!, 0.01f)
        assertTrue(orient.following)
        // 再来一秒：still 每帧 1.5°
        assertEquals(3f, orient.up(gaze = 80f, deck = 1.5f, now = 1.0 + frameSeconds)!!, 0.01f)
    }

    @Test
    fun `一直追到正前方才停且之后不再自转`() {
        val orient = HudAutoOrient()
        var deck = 0f
        var now = 0.0
        orient.up(gaze = 80f, now = now)
        now = 1.0
        var guard = 0
        while (orient.up(gaze = 80f, deck = deck, now = now)?.let { deck = it; true } == true) {
            now += frameSeconds
            guard++
            assertTrue("追随必须在 2 s 内追平 80°（90°/s）", guard < 200)
        }
        assertFalse("追平后必须结束跟随", orient.following)
        assertTrue("停在正前方附近：deck=$deck", kotlin.math.abs(deck - 80f) <= 0.75f + 1.5f)
        // 停下之后即使视线继续停在原处，也不该再写方位
        assertNull(orient.up(gaze = 80f, deck = deck, now = now + 1.0))
    }

    @Test
    fun `追平后视线再次偏出边界会重新触发`() {
        val orient = HudAutoOrient()
        var deck = 80f
        orient.up(gaze = 80f, deck = deck, now = 0.0)
        assertNull("在边界内不转", orient.up(gaze = 80f, deck = deck, now = 0.5))
        orient.up(gaze = 140f, deck = deck, now = 1.0)
        assertNull("刚偏出，仍在 1 s 闸门内", orient.up(gaze = 140f, deck = deck, now = 1.5))
        val rotated = orient.up(gaze = 140f, deck = deck, now = 2.0)
        assertTrue("第二次偏出必须能再触发", rotated != null)
        deck = rotated!!
        assertTrue(deck > 80f)
    }

    @Test
    fun `手动模式下不产生任何写值`() {
        val orient = HudAutoOrient()
        orient.up(gaze = 170f, now = 0.0, enabled = true)
        assertNull(
            "切到手动后连追随都要停",
            orient.up(gaze = 170f, now = 2.0, enabled = false),
        )
        assertFalse(orient.following)
        assertNull(
            "手动模式不累加偏出计时",
            orient.up(gaze = 170f, now = 3.0, enabled = true),
        )
    }

    @Test
    fun `边界跨正负一百八十度时不会判错`() {
        // 整组在 170°，视线 −170°：真实角差只有 20°，必须算"在边界内"
        assertTrue(hudGazeInsideDeckSpan(gazeAzimuthDegrees = -170f, deckAzimuthDegrees = 170f))
        val orient = HudAutoOrient()
        assertNull(
            "跨 ±180° 的 20° 偏差别当成 340°",
            orient.up(gaze = -170f, deck = 170f, now = 0.0),
        )
    }
}
