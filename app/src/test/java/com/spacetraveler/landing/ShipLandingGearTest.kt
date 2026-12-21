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
        // 模型原始米制（scale = 1）：离地高度是模型事实，不该随显示缩放变。
        assertEquals(0.230051, ShipLandingGear.floatHeightM(ShipLandingGear.front, scale = 1.0), 1e-5)
        // 右主腿只高 1.7 cm，几乎看不出来；真正明显的是机头抬起约 2°。
        assertEquals(0.017040, ShipLandingGear.floatHeightM(ShipLandingGear.rightMain, scale = 1.0), 1e-5)
        assertTrue(ShipLandingGear.floatHeightM(ShipLandingGear.leftMain, scale = 1.0) == 0.0)
        // 默认按显示缩放：离地高度同比放大（1.25 倍 ⇒ 0.2876 m）
        assertEquals(
            ShipLandingGear.floatHeightM(ShipLandingGear.front, scale = 1.0) * ShipLandingGear.DISPLAY_SCALE,
            ShipLandingGear.floatHeightM(ShipLandingGear.front),
            1e-6,
        )
    }

    @Test
    fun `全船机腹净空不足两米二 但出舱口正下方站得直`() {
        // 两个不同的量，不要混用（BUG-0186）：
        // 全船最低点 0.6646 m 落在机头侧龙骨（x=+0.294 / z=−6.539），离出舱口 11 m 以上；
        // 出舱口（z=+5.0）正下方 0.7 m 邻域内船体最低 Y=2.2055 m ⇒ 局部净空 2.4283 m。
        assertEquals(0.664594, ShipLandingGear.BELLY_CLEARANCE_M, 1e-6)
        assertTrue(
            "全船净空必须低于 2.2 m（这是模型事实；它**不**用于出舱判据）",
            ShipLandingGear.BELLY_CLEARANCE_M < 2.2,
        )
        assertEquals(2.205476, ShipLandingGear.HATCH_HULL_LOCAL_Y_M, 1e-6)
        assertEquals(2.428321, ShipLandingGear.HATCH_LOCAL_CLEARANCE_M, 1e-6)
        assertEquals(
            "局部净空 = 局部船体最低 Y − 三腿最低 Y",
            ShipLandingGear.HATCH_HULL_LOCAL_Y_M - ShipLandingGear.lowestContactLocalY,
            ShipLandingGear.HATCH_LOCAL_CLEARANCE_M,
            1e-5,
        )
        assertTrue(
            "出舱口局部净空必须 ≥ 2.2 m，否则人会卡在机腹下（measure_hatch_clearance.py）",
            ShipLandingGear.HATCH_LOCAL_CLEARANCE_M >= 2.2,
        )
        assertEquals(0.7, ShipLandingGear.HATCH_STAND_RADIUS_M, 1e-9)
    }

    @Test
    fun `原点高度让最低接地点正好贴合接触面`() {
        // 接地点贴合 = 原点从接触面再抬高 0.222845 × 显示缩放。
        // 模型原始米制（scale = 1）是这条公式的基准值，必须单独锁住，否则缩放写错也无从发现。
        assertEquals(0.222845, ShipLandingGear.originHeightM(0.0, scale = 1.0), 1e-6)
        assertEquals(1000.222845, ShipLandingGear.originHeightM(1000.0, scale = 1.0), 1e-6)
        // 负高度（海面以下的地形）也要连续：差一个常数，不会有分支跳变。
        assertEquals(-49.777155, ShipLandingGear.originHeightM(-50.0, scale = 1.0), 1e-6)
        // 默认按 DISPLAY_SCALE 放大：同一接触面上原点抬得更高，偏移同比放大。
        val expected = 0.222845 * ShipLandingGear.DISPLAY_SCALE
        assertEquals(expected, ShipLandingGear.originHeightM(0.0), 1e-6)
        assertEquals(1000.0 + expected, ShipLandingGear.originHeightM(1000.0), 1e-6)
    }

    @Test
    fun `显示缩放让净空与包围盒同比放大`() {
        // 1.25 倍是本轮"适当放大飞船"的唯一开关（负责人 2026-11-24）：
        // 净空 / 包围盒 / 接地点偏移全部由它派生，不能各算各的。
        assertEquals(1.25, ShipLandingGear.DISPLAY_SCALE, 1e-9)
        assertEquals(
            ShipLandingGear.HATCH_LOCAL_CLEARANCE_M * ShipLandingGear.DISPLAY_SCALE,
            ShipLandingGear.hatchClearanceM(),
            1e-9,
        )
        assertEquals(
            ShipLandingGear.HULL_HALF_WIDTH_M * ShipLandingGear.DISPLAY_SCALE,
            ShipLandingGear.hullHalfWidthM(),
            1e-9,
        )
        assertEquals(
            ShipLandingGear.HULL_HALF_LENGTH_M * ShipLandingGear.DISPLAY_SCALE,
            ShipLandingGear.hullHalfLengthM(),
            1e-9,
        )
        // 站立判据在放大后仍然成立（并且更宽松），否则外移兜底会被意外触发。
        assertTrue(ShipLandingGear.hatchClearanceM() >= 2.2)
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
