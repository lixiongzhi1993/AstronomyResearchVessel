package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * [PortalPlacement]：传送门默认摆放位的纯函数。
 *
 * 这组断言钉住三条口径（`design/egress.md` §3.2）：
 * 1. 默认位在**玩家正前方 1.2 m** 的地板上；
 * 2. 圆盘必须整个落在地板内（外沿留 5 cm）；
 * 3. 朝向退化时用 Stage 正前方（−Z），不许抛异常、也不许把门摆到身后。
 */
class PortalPlacementTest {

    /** 一块 4 × 4 m 的地板，中心在原点，地面 y = 0.39（模拟器实测地板高度，KB C51）。 */
    private val floorCenter = HorizontalPoint(0.0, 0.0)
    private val floorHalfWidthM = 2.0
    private val floorHalfDepthM = 2.0
    private val floorYM = 0.39

    private fun spotFor(
        playerX: Double = 0.0,
        playerZ: Double = 0.0,
        forwardX: Double = 0.0,
        forwardZ: Double = -1.0,
    ): PortalSpot =
        PortalPlacement.defaultSpot(
            playerFloor = HorizontalPoint(playerX, playerZ),
            forward = HorizontalPoint(forwardX, forwardZ),
            floorCenter = floorCenter,
            floorHalfWidthM = floorHalfWidthM,
            floorHalfDepthM = floorHalfDepthM,
            floorYM = floorYM,
        )

    @Test
    fun `默认位在玩家正前方一点二米`() {
        val spot = spotFor()
        assertEquals(0.0, spot.centerM.xM, 1e-6)
        assertEquals(-PortalPlacement.DEFAULT_DISTANCE_FROM_PLAYER_M, spot.centerM.zM, 1e-6)
        assertEquals(floorYM, spot.floorYM, 1e-9)
        assertEquals(PortalPlacement.DEFAULT_DISTANCE_FROM_PLAYER_M, spot.distanceFromPlayerM, 1e-6)
        assertFalse("没贴边就不该标成夹进地板", spot.clampedIntoFloor)
    }

    @Test
    fun `朝向退化时用 Stage 正前方 不抛异常`() {
        val spot = spotFor(forwardX = 0.0, forwardZ = 0.0)
        assertEquals(
            "退化朝向必须退回 −Z（1.2 m）",
            -PortalPlacement.DEFAULT_DISTANCE_FROM_PLAYER_M,
            spot.centerM.zM,
            1e-6,
        )
        assertEquals(0.0, spot.centerM.xM, 1e-6)
    }

    @Test
    fun `太靠边时夹进地板并留出外径余量`() {
        // 玩家贴右墙、朝 +X：期望位在 x = 1.9 + 1.2 = 3.1，地板只剩 2.0
        val spot = spotFor(playerX = 1.9, forwardX = 1.0, forwardZ = 0.0)
        val limit =
            floorHalfWidthM - EgressPlacement.PORTAL_OUTER_RADIUS_M -
                PortalPlacement.FLOOR_EDGE_MARGIN_M
        assertEquals(limit, spot.centerM.xM, 1e-6)
        assertEquals(0.0, spot.centerM.zM, 1e-6)
        assertTrue("夹过就必须标出来（日志要显示门为什么不在正前方）", spot.clampedIntoFloor)
    }

    @Test
    fun `地板比圆盘还窄时夹到地板中心`() {
        // 半宽 0.50 m < 外径 0.60 m：夹到中心，且不产生 NaN / 负区间
        val spot =
            PortalPlacement.defaultSpot(
                playerFloor = HorizontalPoint(0.0, 0.0),
                forward = HorizontalPoint(0.0, -1.0),
                floorCenter = HorizontalPoint(0.0, 0.0),
                floorHalfWidthM = 0.5,
                floorHalfDepthM = 0.5,
                floorYM = 0.0,
            )
        assertEquals(0.0, spot.centerM.xM, 1e-6)
        assertEquals(0.0, spot.centerM.zM, 1e-6)
        assertTrue(spot.clampedIntoFloor)
    }

    @Test
    fun `地板偏置时按地板中心夹 不按世界原点夹`() {
        // 地板中心在 (5, 5)，半宽 2.0：玩家在 (5, 5) 朝 −Z，期望 z = 3.8（在地板内，不夹）
        val spot =
            PortalPlacement.defaultSpot(
                playerFloor = HorizontalPoint(5.0, 5.0),
                forward = HorizontalPoint(0.0, -1.0),
                floorCenter = HorizontalPoint(5.0, 5.0),
                floorHalfWidthM = 2.0,
                floorHalfDepthM = 2.0,
                floorYM = 0.0,
            )
        assertEquals(5.0, spot.centerM.xM, 1e-6)
        assertEquals(3.8, spot.centerM.zM, 1e-6)
        assertFalse(spot.clampedIntoFloor)
    }

    @Test
    fun `地板只比圆盘大一点时仍然夹进可用区间`() {
        // 半宽 1.0 → 可用 ±(1.0 − 0.60 − 0.05) = ±0.35：期望 z = 5 − 1.2 会被夹到 5 − 0.35
        val spot =
            PortalPlacement.defaultSpot(
                playerFloor = HorizontalPoint(5.0, 5.0),
                forward = HorizontalPoint(0.0, -1.0),
                floorCenter = HorizontalPoint(5.0, 5.0),
                floorHalfWidthM = 1.0,
                floorHalfDepthM = 1.0,
                floorYM = 0.0,
            )
        assertEquals(5.0, spot.centerM.xM, 1e-6)
        assertEquals(4.65, spot.centerM.zM, 1e-6)
        assertTrue(spot.clampedIntoFloor)
    }

    @Test
    fun `偏航把本地负Z转到玩家朝向`() {
        // 朝 −Z：偏航 0（Stage 默认前向）
        assertEquals(0.0, PortalPlacement.yawOfForward(HorizontalPoint(0.0, -1.0)).toDouble(), 1e-6)
        // 朝 +X：yaw = atan2(−1, 0) = −π/2
        assertEquals(
            -Math.PI / 2.0,
            PortalPlacement.yawOfForward(HorizontalPoint(1.0, 0.0)).toDouble(),
            1e-6,
        )
        // 通用校验：R_y(yaw) · (0, 0, −1) 必须等于单位化后的朝向
        val forward = HorizontalPoint(0.6, -0.8)
        val yaw = PortalPlacement.yawOfForward(forward)
        val rotatedX = -sin(yaw.toDouble())
        val rotatedZ = -cos(yaw.toDouble())
        assertTrue(abs(rotatedX - 0.6) < 1e-6)
        assertTrue(abs(rotatedZ + 0.8) < 1e-6)
    }

    @Test
    fun `偏航在朝向退化时返回零`() {
        assertEquals(0.0, PortalPlacement.yawOfForward(HorizontalPoint(0.0, 0.0)).toDouble(), 1e-9)
    }

    @Test
    fun `日志行带上夹进地板与离人距离`() {
        val spot = spotFor(playerX = 1.9, forwardX = 1.0, forwardZ = 0.0)
        val line = PortalPlacement.describe(spot)
        assertTrue(line, line.contains("夹进地板=true"))
        assertTrue(line, line.contains("离人="))
    }
}
