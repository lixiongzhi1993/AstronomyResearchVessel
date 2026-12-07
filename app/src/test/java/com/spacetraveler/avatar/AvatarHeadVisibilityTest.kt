package com.spacetraveler.avatar

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarHeadVisibility]：头的显隐只由"眼睛离头中心多远"决定。
 *
 * 用户 2026-12-05 的原话是「视线远离头的位置时，头应该可见，即玩家视线在头附近一定范围内
 * 时看不见头即可」。所以这里锁的是**一条距离判据**，不是"第一人称一律藏"：
 * 前者在形象走远 / 松杆对齐 / 将来联机看别人形象时都不会翻车，后者会。
 */
class AvatarHeadVisibilityTest {

    private val headCenter = Vec3(0f, 1.38f, 0f)

    @Test
    fun `眼睛就在头附近时藏头`() {
        // 重合时眼高 1.62 m、头心 1.38 m ⇒ 相距 0.24 m
        val eye = Vec3(0f, 1.62f, 0f)
        assertTrue(AvatarHeadVisibility.hidden(eye, headCenter, fallbackHidden = false))
    }

    @Test
    fun `眼睛离开头中心超过阈值就显示头`() {
        val eye = Vec3(0f, 1.62f, -0.80f)
        assertFalse(AvatarHeadVisibility.hidden(eye, headCenter, fallbackHidden = true))
    }

    @Test
    fun `阈值边界两侧恰好翻转`() {
        val inside = headCenter + Vec3(0f, 0f, -(AvatarHeadVisibility.HIDE_RADIUS_M - 0.01f))
        val outside = headCenter + Vec3(0f, 0f, -(AvatarHeadVisibility.HIDE_RADIUS_M + 0.01f))
        assertTrue(AvatarHeadVisibility.hidden(inside, headCenter, fallbackHidden = false))
        assertFalse(AvatarHeadVisibility.hidden(outside, headCenter, fallbackHidden = true))
    }

    @Test
    fun `缺数据时走调用方给的降级值`() {
        assertTrue(AvatarHeadVisibility.hidden(null, headCenter, fallbackHidden = true))
        assertFalse(AvatarHeadVisibility.hidden(headCenter, null, fallbackHidden = false))
        assertTrue(AvatarHeadVisibility.hidden(null, null, fallbackHidden = true))
    }

    @Test
    fun `读数里带距离与阈值`() {
        val line = AvatarHeadVisibility.describe(Vec3(0f, 1.62f, 0f), headCenter, hidden = true)
        assertTrue(line, line.contains("藏"))
        assertTrue(line, line.contains("0.50m"))
    }
}
