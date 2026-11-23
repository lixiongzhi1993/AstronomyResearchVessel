package com.spacetraveler.landing

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ShipLandingGear] 与 [LandingFootprint] 的**实测值锁**。
 *
 * 这些数不是"设计参数"，是 `starship_v1_rigged.glb` 在 `LandingGear_Deploy` 末帧量出来的。
 * 所以断言的意义是：**模型 / 绑定 / 脚本一旦漂移，测试立刻失败**，而不是等到
 * 模拟器里看到"船浮在半空"或"降落盘半径不对"。
 *
 * 重跑脚本：`python docs/resources/starship_v1_rigged/tools/measure_landing_pose.py`
 */
class ShipLandingGearTest {

    @Test
    fun `最低接地点是左主腿且高度为负零点二二米`() {
        // 负 Y 说明接地点在模型原点下方；摆飞船时要抬高 0.222845 m。
        assertEquals(-0.222845, ShipLandingGear.lowestContactLocalY, 1e-6)
        assertEquals(ShipLandingGear.leftMain, ShipLandingGear.contacts.minBy { it.yM })
    }

    @Test
    fun `三点不共面：前腿比最低点高约零点二三米`() {
        assertEquals(0.230051, ShipLandingGear.floatHeightM(ShipLandingGear.front), 1e-5)
        // 右主腿只高 1.7 cm，几乎看不出来；真正明显的是机头抬起约 2°。
        assertEquals(0.017040, ShipLandingGear.floatHeightM(ShipLandingGear.rightMain), 1e-5)
        assertTrue(ShipLandingGear.floatHeightM(ShipLandingGear.leftMain) == 0.0)
    }

    @Test
    fun `机腹净空不足两米二所以人站不到机腹下`() {
        assertEquals(0.664594, ShipLandingGear.BELLY_CLEARANCE_M, 1e-6)
        assertTrue(
            "净空必须低于 2.2 m，否则 design/egress.md §2.3 的外移规则就没有触发场景",
            ShipLandingGear.BELLY_CLEARANCE_M < 2.2,
        )
    }

    @Test
    fun `原点高度让最低接地点正好贴合接触面`() {
        // 接地点贴合 = 原点从接触面再抬高 0.222845 m。
        assertEquals(1000.222845, ShipLandingGear.originHeightM(1000.0), 1e-6)
        assertEquals(0.222845, ShipLandingGear.originHeightM(0.0), 1e-6)
        // 负高度（海面以下的地形）也要连续：差一个常数，不会有分支跳变。
        assertEquals(-49.777155, ShipLandingGear.originHeightM(-50.0), 1e-6)
    }

    @Test
    fun `足迹半径与实测真值一致且不再是旧缩放值`() {
        assertEquals(4.022084, LandingFootprint.radiusM, 1e-3)
        // 旧值 3.333 m 来自 14.40 倍缩放，必须彻底消失。
        assertTrue("旧缩放值 3.333 回潮了", abs(LandingFootprint.radiusM - 3.333) > 0.5)
    }

    @Test
    fun `整机是真实米制且不再需要缩放`() {
        assertEquals(14.186505, ShipLandingGear.MODEL_WIDTH_M, 1e-6)
        assertEquals(6.058021, ShipLandingGear.MODEL_HEIGHT_M, 1e-6)
        assertEquals(17.441309, ShipLandingGear.MODEL_LENGTH_M, 1e-6)
        // 高 6.058 m > 5 m：所以"起落架高度 5 m"在物理上不可能成立（旧口径作废的根因）。
        assertTrue(ShipLandingGear.MODEL_HEIGHT_M > 5.0)
    }

    @Test
    fun `外接圆公式仍能退化判零`() {
        // 与 LandingSiteTest 的几何用例互补：这里只锁"共线 → 无穷"，避免有人把判零阈值删了。
        val radius = LandingFootprint.circumradiusM(0.0, 0.0, 1.0, 1.0, 2.0, 2.0)
        assertTrue(radius.isInfinite())
        assertFalse(radius.isFinite())
    }
}
