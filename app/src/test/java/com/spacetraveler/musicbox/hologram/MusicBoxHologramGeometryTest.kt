package com.spacetraveler.musicbox.hologram

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全息预览几何判定的回归锁。
 *
 * 锁的是三件"容易被后来的改动悄悄改掉"的事：
 * 1. 球心在屏幕正前方 40 cm（需求给的是**球心**，不是近侧表面）；
 * 2. 拖离原位 5 cm 才变实体（4.9 cm 仍是全息）；
 * 3. 放回要求同时满足"12 cm 内 + 正面半球"（在平板背后不算放回）。
 */
class MusicBoxHologramGeometryTest {

    /** 屏幕中心固定取原点、法线取 Stage 正前方（-Z），读数直观。 */
    private val screen = Vec3(0f, 1.2f, -0.8f)
    private val normal = Vec3(0f, 0f, -1f)

    @Test
    fun `slot center is 40 cm in front of the screen along its normal`() {
        val center = HologramGeometry.slotCenterM(screen, normal)
        assertEquals(0f, center.x, 1e-4f)
        assertEquals(1.2f, center.y, 1e-4f)
        // 法线是 -Z，所以球心在屏幕前方 = z 更小 0.40
        assertEquals(-1.2f, center.z, 1e-4f)
        assertEquals(0.40f, center.distanceTo(screen), 1e-4f)
    }

    @Test
    fun `detach happens at five centimeters`() {
        // 阈值两侧各留 0.1 mm：浮点减法在 0.40/0.05 这种十进制值上会出现
        // 0.049999997（"刚好 5 cm 却没脱开"），测试不能建立在"浮点恰好相等"上。
        val justInside = screen + normal * (HologramGeometry.SCREEN_TO_BODY_M - 0.0499f)
        val justOutside = screen + normal * (HologramGeometry.SCREEN_TO_BODY_M + 0.0501f)
        assertFalse(HologramGeometry.shouldDetach(justInside, screen, normal))
        assertTrue(HologramGeometry.shouldDetach(justOutside, screen, normal))
    }

    @Test
    fun `put back requires both proximity and the front hemisphere`() {
        val slot = HologramGeometry.slotCenterM(screen, normal)
        // 原位附近：可以放回
        assertTrue(HologramGeometry.canPutBack(slot + Vec3(0f, 0.10f, 0f), screen, normal))
        // 同在 12 cm 内，但跑到平板背后（+Z 侧）：不算放回
        val behind = screen + Vec3(0f, 0f, 0.06f)
        assertFalse(HologramGeometry.canPutBack(behind, screen, normal))
        // 前方但太远：不算放回
        val tooFar = slot + normal * 0.20f
        assertFalse(HologramGeometry.canPutBack(tooFar, screen, normal))
    }

    @Test
    fun `open animation runs from 20 percent to full in 350 ms`() {
        assertEquals(HologramGeometry.OPEN_START_SCALE, HologramGeometry.scaleOf(0f), 1e-4f)
        assertEquals(1f, HologramGeometry.scaleOf(1f), 1e-4f)
        var fraction = 0f
        // 以 1/60 s 步进推 0.35 s，应该刚好到 1
        repeat(21) { fraction = HologramGeometry.advanceFraction(fraction, opening = true, deltaSeconds = 1f / 60f) }
        assertEquals(1f, fraction, 1e-3f)
        // 关闭同样能在 0.35 s 内回到 0
        repeat(21) { fraction = HologramGeometry.advanceFraction(fraction, opening = false, deltaSeconds = 1f / 60f) }
        assertEquals(0f, fraction, 1e-3f)
    }

    @Test
    fun `degenerate normal falls back to stage forward instead of NaN`() {
        val center = HologramGeometry.slotCenterM(screen, Vec3.ZERO)
        assertFalse(center.x.isNaN())
        assertFalse(center.z.isNaN())
        // 兜底是 Stage 正前方（-Z）
        assertEquals(screen.z - HologramGeometry.SCREEN_TO_BODY_M, center.z, 1e-4f)
    }
}
