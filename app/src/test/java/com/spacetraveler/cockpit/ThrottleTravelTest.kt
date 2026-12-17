package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.adapter.ThrottleScale
import com.spacetraveler.drive.ThrottleStroke
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThrottleTravelTest {
    private val min = ThrottleLever.DOWNSHIFT_ZONE_END
    private val max = ThrottleLever.TRAVEL_ZONE_END

    @Test
    fun `刻度全长等于滑架中心行程 各档与指针对齐`() {
        val center = ThrottleScale.scaleYmm(0.5f)
        val front = ThrottleScale.scaleYmm(1f)
        val rear = ThrottleScale.scaleYmm(0f)
        assertEquals(140f, rear - front, 0.001f)
        assertEquals(-64.4f, ThrottleScale.scaleYmm(max) - center, 0.001f)
        assertEquals(65.8f, ThrottleScale.scaleYmm(min) - center, 0.001f)
        assertEquals(ThrottleScale.scaleYmm(min), ThrottleScale.tickYmm(ThrottleScale.tickRange.first), 0f)
        assertEquals(center, ThrottleScale.tickYmm(0), 0f)
        assertEquals(ThrottleScale.scaleYmm(max), ThrottleScale.tickYmm(ThrottleScale.tickRange.last), 0f)
        // GLB 的槽半长 117 mm，滑块半长 39 mm，两端都须留下 8 mm 净空。
        assertEquals(8f, 117f - 39f - (center - front), 0.001f)
        assertEquals(8f, 117f - 39f - (rear - center), 0.001f)
    }

    @Test
    fun `后段十格前段二十格 双向手推每零点二秒指针对准下一格`() {
        assertEquals(-10..20, ThrottleScale.tickRange)
        val center = ThrottleScale.scaleYmm(ThrottleLever.ZERO_SPEED_POSITION)
        for (direction in listOf(1, -1)) {
            val target = if (direction == 1) max else min
            var lever = if (direction == 1) min else max
            val ticks = if (direction == 1) ThrottleScale.tickRange else ThrottleScale.tickRange.reversed()
            for (tick in ticks) {
                if (tick != ticks.first) lever = ThrottleTravel.follow(lever, target, 0.2f)
                val pointerMm = CockpitThrottleMotion.slideOffsetM(lever) * 1000f
                assertEquals("方向 $direction 刻度 $tick", pointerMm, ThrottleScale.tickYmm(tick) - center, 0.001f)
            }
        }
    }

    @Test
    fun `双向全程六秒且从后端两秒从前端四秒过零`() {
        for (fps in listOf(30, 60, 72, 90, 120)) {
            for (direction in listOf(1, -1)) {
                val target = if (direction == 1) max else min
                var lever = if (direction == 1) min else max
                for (frame in 1..6 * fps) {
                    lever = ThrottleTravel.follow(lever, target, 1f / fps)
                    val seconds = if (direction == 1) frame.toFloat() / fps - 2f else 4f - frame.toFloat() / fps
                    val fraction = seconds / if (seconds < 0) 2f else 4f
                    val expected = 0.5f + fraction * (if (fraction < 0) 0.47f else 0.46f)
                    assertEquals("$fps fps 第 $frame 帧", expected, lever, 0.00004f)
                    assertEquals(ThrottleStroke.position(fraction), lever, 0.00004f)
                }
                assertEquals(target, lever, 0f)
            }
        }
    }

    @Test
    fun `近距离不越手 反向立刻改向 跨零保留剩余时间`() {
        assertEquals(0.501f, ThrottleTravel.follow(0.5f, 0.501f, 0.05f), 0f)
        assertEquals(0.5046f, ThrottleTravel.follow(0.4953f, max, 0.06f), 1e-6f)
        assertEquals(0.4953f, ThrottleTravel.follow(0.5046f, min, 0.06f), 1e-6f)
        assertEquals(0.7f, ThrottleTravel.follow(0.7f, 1f, Float.NaN), 0f)
    }

    @Test
    fun `手越界先走完对应半程再卡位 出档不跳过正常行程`() {
        for (hand in listOf(0f, 1f)) {
            val deck = CockpitControlDeck()
            val edge = if (hand == 0f) min else max
            fun frame(target: Float) =
                deck.step(target, null, null, ThrottleTier.SUPERCRUISE, 0.5f, 1.0, 0.0625f)
            repeat(if (hand == 0f) 31 else 63) { assertFalse(frame(hand).shaking) }
            assertEquals(edge, frame(hand).lever, 0f)
            repeat(15) {
                val held = frame(hand)
                assertTrue(held.shaking)
                assertEquals(edge, held.lever, 0f)
            }
            assertEquals(hand, frame(hand).lever, 0f)
            val opposite = 1f - hand
            if (hand == 1f) repeat(7) { assertTrue(frame(opposite).lever > max) }
            assertEquals(edge, frame(opposite).lever, 0f)
            assertTrue(frame(opposite).lever in min..max)
        }
    }

    @Test
    fun `低速档拉到底也是两秒才顶住退档挡块`() {
        val deck = CockpitControlDeck()
        fun frame() = deck.step(0f, null, null, ThrottleTier.SUBLIGHT, 0.5f, 1.0, 0.1f)
        repeat(20) { assertFalse(frame().shaking) }
        val blocked = frame()
        assertEquals(min, blocked.lever, 0f)
        assertTrue(blocked.shaking)
    }
}
