package com.spacetraveler.gesture

import com.spacetraveler.avatar.gesture.HandGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [GestureKind] 的口径锁：**一只手同一时刻只有一种状态**，且优先级是「掐捏 > 指向 > 握拳」。
 *
 * 这些用例锁的是需求原话（2026-12-11）而不是当时的实现细节：
 * - 「同一只手同时只能有一种状态：处于无手势，或者某一种手势」；
 * - 掐捏结束后 0.25 s 内的握拳不能再抓（`CabinFistKeys` 的松手保持会制造这种串扰）。
 */
class GestureKindTest {

    @Test
    fun `分类器手势映射到分配层种类`() {
        assertEquals(GestureKind.GRAB, GestureKind.of(HandGesture.FIST))
        assertEquals(GestureKind.PINCH, GestureKind.of(HandGesture.PINCH))
        assertEquals(GestureKind.POINT, GestureKind.of(HandGesture.GUN_AIM))
        assertEquals(GestureKind.POINT, GestureKind.of(HandGesture.GUN_CONFIRM))
    }

    @Test
    fun `张掌剑指与无数据不参与分配`() {
        // 张掌是"松开"语义；剑指只做 HUD 显隐的模式切换（手势规范 §二）
        assertNull(GestureKind.of(HandGesture.OPEN_PALM))
        assertNull(GestureKind.of(HandGesture.SWORD))
        assertNull(GestureKind.of(HandGesture.NONE))
    }

    @Test
    fun `掐捏与握拳同时成立时取掐捏`() {
        val kind = GestureKind.resolve(fistHeld = true, pinching = true)

        assertEquals(GestureKind.PINCH, kind)
    }

    @Test
    fun `指向与握拳同时成立时取指向`() {
        val kind = GestureKind.resolve(fistHeld = true, pinching = false, pointing = true)

        assertEquals(GestureKind.POINT, kind)
    }

    @Test
    fun `只有握拳时才是抓握`() {
        val kind = GestureKind.resolve(fistHeld = true, pinching = false, pointing = false)

        assertEquals(GestureKind.GRAB, kind)
    }

    @Test
    fun `什么手势都没有时不分配`() {
        assertNull(GestureKind.resolve(fistHeld = false, pinching = false, pointing = false))
    }
}
