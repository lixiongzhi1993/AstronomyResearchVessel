package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸星图手势（需求第 1–3 条）的回归锁。
 *
 * 锁四件事：
 * 1. **没有旋转**：解算器只输出位移、倍率、间距变化，没有四元数 / 角度；
 * 2. 单手握持只平移，位移方向是"内容跟着手走"；
 * 3. 双手握持输出中点平移 + 间距倍率 + 间距变化（挤压进程要用）；
 * 4. 抓取数变化那一帧、死区内、间距过小时不产生噪声增量。
 */
class ImmersiveGestureTest {

    private fun hand(x: Float, y: Float = 0f, z: Float = 0f, grip: Boolean = true): ImmersiveHand =
        ImmersiveHand(gripHeld = grip, positionM = Vec3(x, y, z))

    private fun input(
        left: ImmersiveHand? = null,
        right: ImmersiveHand? = null,
    ): ImmersiveGestureInput = ImmersiveGestureInput(left = left, right = right)

    @Test
    fun `上一帧没有输入时不产生增量`() {
        val current = input(right = hand(0.1f))
        assertNull(ImmersiveGesture.resolve(null, current))
    }

    @Test
    fun `单手握持只平移 不缩放`() {
        val previous = input(right = hand(0f))
        val current = input(right = hand(0.1f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        assertEquals(0.1f, delta.panM.x, 1e-6f)
        assertEquals(1.0, delta.scaleFactor, 1e-9)
        assertEquals(0.0, delta.spanDeltaM, 1e-9)
        assertEquals(ImmersiveGestureSource.SINGLE_HAND, delta.source)
        assertTrue(delta.isActive)
    }

    @Test
    fun `位移在死区内不产生增量`() {
        val previous = input(right = hand(0f))
        val current = input(right = hand(0.0004f))
        assertNull(ImmersiveGesture.resolve(previous, current))
    }

    @Test
    fun `抓取数变化那一帧不产生跳变`() {
        val oneHand = input(right = hand(0f))
        val twoHands = input(left = hand(0.2f), right = hand(0.4f))
        assertNull(ImmersiveGesture.resolve(oneHand, twoHands))
    }

    @Test
    fun `松手那一帧不产生跳变`() {
        val gripped = input(right = hand(0f))
        val released = input(right = hand(0f, grip = false))
        assertNull(ImmersiveGesture.resolve(gripped, released))
    }

    @Test
    fun `双手拉开时输出间距倍率与中点平移`() {
        val previous = input(left = hand(0f), right = hand(0.4f))
        val current = input(left = hand(-0.1f), right = hand(0.5f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        // 对称拉开：中点不动，只有间距变化
        assertEquals(0.0f, delta.panM.x, 1e-6f)
        assertEquals(1.5, delta.scaleFactor, 1e-6)
        assertEquals(0.2, delta.spanDeltaM, 1e-6)
        assertEquals(ImmersiveGestureSource.TWO_HANDS, delta.source)
    }

    @Test
    fun `双手向内挤时间距变化为负`() {
        val previous = input(left = hand(0.1f), right = hand(0.5f))
        val current = input(left = hand(0.2f), right = hand(0.4f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        assertEquals(0.0f, delta.panM.x, 1e-6f)
        assertEquals(0.5, delta.scaleFactor, 1e-6)
        assertEquals(-0.2, delta.spanDeltaM, 1e-6)
    }

    @Test
    fun `间距变化小于百分之一时视为没有缩放`() {
        val previous = input(left = hand(0f), right = hand(0.4f))
        // 双手对称各挪 0.1 mm：中点不变，间距从 0.4000 到 0.4002（比例 1.0005 < 1%）
        val current = input(left = hand(-0.0001f), right = hand(0.4001f))
        assertNull(ImmersiveGesture.resolve(previous, current))
    }

    @Test
    fun `间距过小时不计算倍率也避免除零`() {
        val previous = input(left = hand(0f), right = hand(0.2f))
        val current = input(left = hand(0f), right = hand(0.05f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        assertEquals(1.0, delta.scaleFactor, 1e-9)
        assertEquals(-0.15, delta.spanDeltaM, 1e-6)
    }

    @Test
    fun `单帧倍率被夹在 0_5 到 2_0`() {
        val previous = input(left = hand(0f), right = hand(0.4f))
        val current = input(left = hand(0.15f), right = hand(0.25f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        // 0.1 / 0.4 = 0.25 ⇒ 夹到 0.5
        assertEquals(ImmersiveGesture.MIN_SCALE_FACTOR_PER_FRAME, delta.scaleFactor, 1e-9)
    }

    @Test
    fun `双手中途少了一只手时不产生增量`() {
        val previous = input(left = hand(0f), right = hand(0.4f))
        val current = input(right = hand(0.4f))
        // 抓取数从 2 变 1 ⇒ 建立新基准，不产生增量
        assertNull(ImmersiveGesture.resolve(previous, current))
    }

    @Test
    fun `只有左手握持也能平移`() {
        val previous = input(left = hand(0f))
        val current = input(left = hand(0f, y = 0.2f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        assertEquals(0.2f, delta.panM.y, 1e-6f)
        assertEquals(ImmersiveGestureSource.SINGLE_HAND, delta.source)
    }

    @Test
    fun `两只手都按住且整体移动 中点也跟着走`() {
        val previous = input(left = hand(0f), right = hand(0.4f))
        // 两只手一起向上 0.1 m：中点 +0.1，间距不变 ⇒ 只平移不缩放
        val current = input(left = hand(0f, y = 0.1f), right = hand(0.4f, y = 0.1f))
        val delta = ImmersiveGesture.resolve(previous, current)!!
        assertEquals(0.1f, delta.panM.y, 1e-6f)
        assertEquals(1.0, delta.scaleFactor, 1e-9)
        assertNotNull(delta)
    }
}
