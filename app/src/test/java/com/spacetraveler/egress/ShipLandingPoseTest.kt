package com.spacetraveler.egress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ShipLandingPose]：**驾驶舱 5 m 不参与飞船摆放**。
 *
 * 这组用例的价值在于：任何人以后想把"5 m"塞进飞船高度计算，都必须先删掉这里
 * 一条断言并解释为什么 —— 那正是 2026-11-24 之前的旧口径。
 */
class ShipLandingPoseTest {

    @Test
    fun `飞船原点高度只由地形接触面决定`() {
        val pose = ShipLandingPose.of(contactHeightM = 123.4)
        // 偏移 = 模型接地点抬高（0.222845 m）× 显示缩放（默认 1.25）
        assertEquals(123.4 + 0.222845 * 1.25, pose.originHeightM, 1e-6)
        assertEquals(0.0f, pose.yawRadians, 0f)
        assertEquals(0.0f, pose.pitchRadians, 0f)
        assertEquals(0.0f, pose.rollRadians, 0f)
    }

    @Test
    fun `显式缩放等于一回到模型真实米制`() {
        // 缩放是**显示**取舍，不是模型事实：传 1.0 必须回到量出来的 0.222845 m 偏移。
        val pose = ShipLandingPose.of(contactHeightM = 123.4, scale = 1.0)
        assertEquals(123.4 + 0.222845, pose.originHeightM, 1e-6)
    }

    @Test
    fun `改变接触面高度时偏移量是常数而不是比例`() {
        // 若有人把 5 m 乘进来，两个高度的差就不再是严格的 100 m。
        val low = ShipLandingPose.of(0.0).originHeightM
        val high = ShipLandingPose.of(100.0).originHeightM
        assertEquals(100.0, high - low, 1e-9)
    }

    @Test
    fun `起落架接触高度就是地形接触面且不从五米派生`() {
        // 定义上起落架踩在地面上，所以它等于接触面；5 m 是驾驶舱的高度，另一个量。
        assertEquals(42.0, ShipLandingPose.gearContactHeightM(42.0), 0.0)
        assertEquals(0.0, ShipLandingPose.gearContactHeightM(0.0), 0.0)
    }

    @Test
    fun `偏航原样透传而俯仰滚转恒为零`() {
        val pose = ShipLandingPose.of(contactHeightM = 10.0, yawRadians = 1.25f)
        assertEquals(1.25f, pose.yawRadians, 0f)
        assertEquals(0.0f, pose.pitchRadians, 0f)
        assertEquals(0.0f, pose.rollRadians, 0f)
    }

    @Test
    fun `只让最低点贴地时前腿悬空约二十三厘米`() {
        // 默认按显示缩放（1.25）：悬空高度同比放大到约 0.288 m，仍然是"船头微微抬起"
        assertEquals(0.230051 * 1.25, ShipLandingPose.noseGearFloatM(), 1e-5)
        assertEquals(0.017040 * 1.25, ShipLandingPose.rightGearFloatM(), 1e-5)
        assertTrue(ShipLandingPose.noseGearFloatM() < 0.5)
        assertFalse(ShipLandingPose.noseGearFloatM() < 0.0)
    }
}
