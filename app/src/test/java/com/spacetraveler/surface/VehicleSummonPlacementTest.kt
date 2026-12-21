package com.spacetraveler.surface

import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [VehicleSummonPlacement] 的判据锁。
 *
 * 钉死两件事：
 * 1. 落点在玩家**正前方**（四个正方向逐一验，避免"X / Z 搞反"这类只在戴上设备后才发现的错）；
 * 2. 机头**对着玩家**（差 180° 就是背对玩家，画面看起来像没有召唤）。
 */
class VehicleSummonPlacementTest {

    /** 角度比较的容差（弧度）：1e-4 ≈ 0.006°，远小于任何肉眼可辨的偏差。 */
    private val tolerance = 1e-4f

    @Test
    fun `面向 -Z 时载具落在正前方且车头朝玩家`() {
        val spot = VehicleSummonPlacement.spotFor(forwardX = 0f, forwardZ = -1f)
        assertEquals(0.0, spot.offsetXM, 1e-9)
        assertEquals(-VehicleSummonPlacement.DISTANCE_M, spot.offsetZM, 1e-9)
        // 载具在玩家前方 −Z，车头要朝 +Z（玩家方向）⇒ yaw = π
        assertClose(PI.toFloat(), spot.yawRadians)
    }

    @Test
    fun `面向 +X 时落点在 +X 且车头朝 -X`() {
        val spot = VehicleSummonPlacement.spotFor(forwardX = 1f, forwardZ = 0f)
        assertEquals(VehicleSummonPlacement.DISTANCE_M, spot.offsetXM, 1e-9)
        assertEquals(0.0, spot.offsetZM, 1e-9)
        assertClose((PI / 2).toFloat(), spot.yawRadians)
    }

    @Test
    fun `面向 +Z 时落点在背后且车头朝 -Z`() {
        val spot = VehicleSummonPlacement.spotFor(forwardX = 0f, forwardZ = 1f)
        assertEquals(0.0, spot.offsetXM, 1e-9)
        assertEquals(VehicleSummonPlacement.DISTANCE_M, spot.offsetZM, 1e-9)
        assertClose(0f, spot.yawRadians)
    }

    @Test
    fun `非单位前向按方向归一，距离不变`() {
        val spot = VehicleSummonPlacement.spotFor(forwardX = 0f, forwardZ = -3.7f)
        val length = kotlin.math.sqrt(spot.offsetXM * spot.offsetXM + spot.offsetZM * spot.offsetZM)
        assertEquals(VehicleSummonPlacement.DISTANCE_M, length, 1e-6)
    }

    @Test
    fun `抬头看天（水平分量为零）退回默认正前方`() {
        val spot = VehicleSummonPlacement.spotFor(forwardX = 0f, forwardZ = 0f)
        assertEquals(0.0, spot.offsetXM, 1e-9)
        assertEquals(-VehicleSummonPlacement.DISTANCE_M, spot.offsetZM, 1e-9)
        assertClose(0f, spot.yawRadians)
    }

    @Test
    fun `非法距离退回默认值而不是把载具叠在玩家身上`() {
        val zero = VehicleSummonPlacement.spotFor(0f, -1f, distanceM = 0.0)
        val nan = VehicleSummonPlacement.spotFor(0f, -1f, distanceM = Double.NaN)
        assertEquals(-VehicleSummonPlacement.DISTANCE_M, zero.offsetZM, 1e-9)
        assertEquals(-VehicleSummonPlacement.DISTANCE_M, nan.offsetZM, 1e-9)
    }

    /** 角度相等（容差内）；比"差值直接等于 0"稳，四元数 / 反正切都有浮点末位噪声。 */
    private fun assertClose(expected: Float, actual: Float) {
        assertTrue(
            "期望 $expected 弧度，实际 $actual 弧度（差 ${abs(expected - actual)}）",
            abs(expected - actual) <= tolerance,
        )
    }
}
