package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.PairedPortalModel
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
 * 这组断言钉住四条口径（`design/egress.md` §3.2）：
 * 1. 默认位在**玩家正前方 1.2 m** 的地板上（放得下的时候）；
 * 2. 门框四个底角必须整个落在地板内（外沿留 5 cm），按**门框足迹**算，不按圆形半径近似；
 * 3. 门必须仍在玩家**前方**，靠墙时缩短距离，不许夹到身后（BUG-0241）；
 * 4. 朝向退化时用 Stage 正前方（−Z），不许抛异常、也不许把门摆到身后。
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
    fun `贴墙太近时放不下门 不摆也不夹到身后`() {
        // 玩家离右墙 0.1 m、朝墙：门框沿 X 只占 0.15 m 半深，但地板内缩后已无前进空间
        val spot = spotFor(playerX = 1.9, forwardX = 1.0, forwardZ = 0.0)
        assertFalse("放不下时必须报告 fitted=false（调用方据此拒绝摆放）", spot.fitted)
        assertTrue("门必须仍在玩家前方（不许夹到身后）", spot.centerM.xM >= 1.9 - 1e-9)
    }

    @Test
    fun `可走距离被墙截短时按截短距离摆放 且四个底角都在地板内`() {
        // 玩家在 x = 0.9 朝 +X：门框沿 X 的半深 0.15 m ⇒ 中心最多到 2.0 − 0.15 − 0.05 = 1.80
        val spot = spotFor(playerX = 0.9, forwardX = 1.0, forwardZ = 0.0)
        assertEquals(1.80, spot.centerM.xM, 1e-6)
        assertEquals(0.0, spot.centerM.zM, 1e-6)
        assertEquals(0.90, spot.distanceFromPlayerM, 1e-6)
        assertTrue("截短过就必须标出来（日志要显示门为什么不在正前方）", spot.clampedIntoFloor)
        assertTrue(spot.fitted)

        // 门正面朝 −X（朝玩家）⇒ 宽度轴沿 Z，四个底角：x ± 0.15、z ± 0.85
        val halfDepthM = PairedPortalModel.FRAME_DEPTH_M / 2.0
        val halfWidthM = PairedPortalModel.FRAME_OUTER_WIDTH_M / 2.0
        for (sideX in intArrayOf(-1, 1)) {
            for (sideZ in intArrayOf(-1, 1)) {
                val cornerX = spot.centerM.xM + sideX * halfDepthM
                val cornerZ = spot.centerM.zM + sideZ * halfWidthM
                assertTrue("底角 x=$cornerX 越界（半宽 $floorHalfWidthM）", abs(cornerX) <= floorHalfWidthM)
                assertTrue("底角 z=$cornerZ 越界（半深 $floorHalfDepthM）", abs(cornerZ) <= floorHalfDepthM)
            }
        }
    }

    @Test
    fun `正前方朝 −Z 时门宽沿 X 不占纵深 默认一点二米不被误夹`() {
        // 4 × 4 m 地板：门朝向 −Z ⇒ 沿 Z 只占半深 0.15 m，1.2 m 的默认距离绰绰有余
        val spot = spotFor()
        assertTrue(spot.fitted)
        assertFalse("默认距离本来就放得下，不许因为门宽而往里挤", spot.clampedIntoFloor)
        assertEquals(-PortalPlacement.DEFAULT_DISTANCE_FROM_PLAYER_M, spot.centerM.zM, 1e-6)
    }

    @Test
    fun `地板比门框还窄时判为放不下 且不产生 NaN`() {
        // 半深 0.50 m < 门框沿 Z 的半尺寸 0.15 m + 余量 … 仍有余量，但玩家贴着边界；
        // 这里用 0.10 m 的半深造"内缩后为空"的退化情形
        val spot =
            PortalPlacement.defaultSpot(
                playerFloor = HorizontalPoint(0.0, 0.0),
                forward = HorizontalPoint(0.0, -1.0),
                floorCenter = HorizontalPoint(0.0, 0.0),
                floorHalfWidthM = 0.5,
                floorHalfDepthM = 0.1,
                floorYM = 0.0,
            )
        assertEquals(0.0, spot.centerM.xM, 1e-6)
        assertEquals(0.0, spot.centerM.zM, 1e-6)
        assertFalse("放不下就不许摆门", spot.fitted)
        assertTrue(spot.distanceFromPlayerM.isFinite())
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
    fun `地板只比门框深一点时按可用距离摆放`() {
        // 半深 1.0 → 可走距离 = 1.0 − 门框半深 0.15 − 余量 0.05 = 0.80：z = 5 − 0.80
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
        assertEquals(4.2, spot.centerM.zM, 1e-6)
        assertTrue(spot.clampedIntoFloor)
        assertTrue(spot.fitted)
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
    fun `站在侧墙边朝纵深走 门宽会越界 也判放不下`() {
        // 玩家 x = 1.5（可用带 ±1.10 之外）朝 −Z：门宽沿 X（±0.85）⇒ 底角到 2.35，越墙
        val spot = spotFor(playerX = 1.5, forwardZ = -1.0)
        assertFalse("横向越界不许靠侧移让位（R1 横向恒 0），只能拒绝", spot.fitted)
    }

    @Test
    fun `站在可用带内朝纵深走 仍然按一点二米摆`() {
        // x = 1.0（可用带 ±1.10 内）：底角 1.0 ± 0.85 = 0.15 / 1.85，都在 4 m 地板内
        val spot = spotFor(playerX = 1.0, forwardZ = -1.0)
        assertTrue(spot.fitted)
        assertEquals(-PortalPlacement.DEFAULT_DISTANCE_FROM_PLAYER_M, spot.centerM.zM, 1e-6)
        assertFalse(spot.clampedIntoFloor)
    }

    @Test
    fun `日志行带上夹进地板 离人距离 与放得下`() {
        val clampedSpot = spotFor(playerX = 0.9, forwardX = 1.0, forwardZ = 0.0)
        val clampedLine = PortalPlacement.describe(clampedSpot)
        assertTrue(clampedLine, clampedLine.contains("夹进地板=true"))
        assertTrue(clampedLine, clampedLine.contains("离人="))
        assertTrue(clampedLine, clampedLine.contains("放得下=true"))

        val refusedSpot = spotFor(playerX = 1.9, forwardX = 1.0, forwardZ = 0.0)
        val refusedLine = PortalPlacement.describe(refusedSpot)
        assertTrue(refusedLine, refusedLine.contains("放得下=false"))
        assertFalse(refusedLine, refusedSpot.fitted)
    }

    @Test
    fun `门框足迹半尺寸随朝向在宽深之间互换`() {
        // 正面朝 +Z（玩家朝 −Z）⇒ 宽度轴沿 X
        val facingZ = PairedPortalModel.footprintHalfExtents(HorizontalPoint(0.0, 1.0))
        assertEquals(PairedPortalModel.FRAME_OUTER_WIDTH_M / 2.0, facingZ.halfAlongXM, 1e-9)
        assertEquals(PairedPortalModel.FRAME_DEPTH_M / 2.0, facingZ.halfAlongZM, 1e-9)
        // 正面朝 +X ⇒ 宽度轴沿 Z
        val facingX = PairedPortalModel.footprintHalfExtents(HorizontalPoint(1.0, 0.0))
        assertEquals(PairedPortalModel.FRAME_DEPTH_M / 2.0, facingX.halfAlongXM, 1e-9)
        assertEquals(PairedPortalModel.FRAME_OUTER_WIDTH_M / 2.0, facingX.halfAlongZM, 1e-9)
        // 45° 时两轴都大于纯宽 / 纯深（旋转矩形的 AABB 会变大）
        val diagonal = PairedPortalModel.footprintHalfExtents(
            HorizontalPoint(1.0 / Math.sqrt(2.0), 1.0 / Math.sqrt(2.0)),
        )
        assertTrue(diagonal.halfAlongXM > facingX.halfAlongXM)
        assertTrue(diagonal.halfAlongZM > facingZ.halfAlongZM)
    }
}
