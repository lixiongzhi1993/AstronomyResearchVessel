package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.surface.TerrainStandability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [EgressPlacement]：站立判定 / 落点 / 外移 / 世界平移 / 回舱半径 / 可站立性。
 *
 * 全部是纯函数，喂假几何即可 —— 不需要模拟器，也不需要模型。
 */
class EgressPlacementTest {

    // ---- 站立判定 ----

    @Test
    fun `头心在门内零点四四米算站进去`() {
        assertTrue(
            EgressPlacement.isStandingInPortal(
                headFloor = HorizontalPoint(0.44, 0.0),
                portalCenter = HorizontalPoint(0.0, 0.0),
                insideFloorBand = true,
            ),
        )
    }

    @Test
    fun `头心零点四六米在门外`() {
        assertFalse(
            EgressPlacement.isStandingInPortal(
                headFloor = HorizontalPoint(0.46, 0.0),
                portalCenter = HorizontalPoint(0.0, 0.0),
                insideFloorBand = true,
            ),
        )
    }

    @Test
    fun `不在同一地板带或拿不到头显都不算站进去`() {
        val center = HorizontalPoint(0.0, 0.0)
        assertFalse(
            EgressPlacement.isStandingInPortal(
                headFloor = HorizontalPoint(0.0, 0.0),
                portalCenter = center,
                insideFloorBand = false,
            ),
        )
        assertFalse(
            EgressPlacement.isStandingInPortal(
                headFloor = null,
                portalCenter = center,
                insideFloorBand = true,
            ),
        )
    }

    // ---- 出舱落点 ----

    @Test
    fun `未偏航时中间出舱口投影在飞船正前方前方五米处`() {
        // 中间口局部 (0, +5)，机头 −Z；yaw = 0 时原样加到飞船位置。
        val point = EgressPlacement.landingPoint(
            anchor = HatchAnchors.middle,
            shipWorld = HorizontalPoint(10.0, 20.0),
            yawRadians = 0f,
        )
        assertEquals(10.0, point.xM, 1e-9)
        assertEquals(25.0, point.zM, 1e-9)
    }

    @Test
    fun `偏航九十度把机尾方向转到正 X`() {
        // 右手系绕 +Y 转 +90°：本地 +Z（机尾）→ Stage +X。
        val point = EgressPlacement.landingPoint(
            anchor = HatchAnchors.middle,
            shipWorld = HorizontalPoint(0.0, 0.0),
            yawRadians = (Math.PI / 2).toFloat(),
        )
        assertEquals(5.0, point.xM, 1e-6)
        assertEquals(0.0, point.zM, 1e-6)
    }

    @Test
    fun `左出舱口在本地负 X 而右在正 X`() {
        val left = EgressPlacement.landingPoint(HatchAnchors.left, HorizontalPoint(0.0, 0.0), 0f)
        val right = EgressPlacement.landingPoint(HatchAnchors.right, HorizontalPoint(0.0, 0.0), 0f)
        assertTrue(left.xM < 0.0)
        assertTrue(right.xM > 0.0)
        // 三个口的 Z 相同 ⇒ 都在同一排。
        assertEquals(left.zM, right.zM, 1e-9)
    }

    @Test
    fun `船尾方向随偏航旋转`() {
        assertEquals(0.0, EgressPlacement.tailDirection(0f).xM, 1e-6)
        assertEquals(1.0, EgressPlacement.tailDirection(0f).zM, 1e-6)
        assertEquals(1.0, EgressPlacement.tailDirection((Math.PI / 2).toFloat()).xM, 1e-6)
        assertEquals(0.0, EgressPlacement.tailDirection((Math.PI / 2).toFloat()).zM, 1e-6)
    }

    // ---- 外移 ----

    @Test
    fun `净空够时一步都不外移`() {
        val landing = HorizontalPoint(0.0, 0.0)
        val shift = EgressPlacement.outwardShift(
            landing = landing,
            bellyClearanceM = 2.3,
            hullDistanceM = { 0.0 },
        )
        assertEquals(0.0, shift.shiftM, 0.0)
        assertEquals(OutwardShiftReason.NONE, shift.reason)
        assertTrue(shift.satisfied)
    }

    @Test
    fun `净空不足时沿机身外移到离船体零点六米`() {
        val landing = HorizontalPoint(0.0, 0.0)
        // 假几何：脚下一开始离船体 0.2 m，沿 +Z 每走 1 m 增加 1 m。
        val shift = EgressPlacement.outwardShift(
            landing = landing,
            bellyClearanceM = ShipLandingGearForTest.BELLY_CLEARANCE_M,
            hullDistanceM = { point -> 0.2 + point.zM },
        )
        assertEquals(0.4, shift.shiftM, 1e-9)
        assertEquals(OutwardShiftReason.BELLY_CLEARANCE, shift.reason)
        assertTrue(shift.satisfied)
        assertEquals(0.0, shift.point.xM, 1e-9)
        assertEquals(0.4, shift.point.zM, 1e-9)
    }

    @Test
    fun `外移一再用尽仍不满足时明确标记未满足`() {
        val shift = EgressPlacement.outwardShift(
            landing = HorizontalPoint(0.0, 0.0),
            bellyClearanceM = 0.66,
            hullDistanceM = { 0.1 },
        )
        assertEquals(EgressPlacement.MAX_OUTWARD_SHIFT_M, shift.shiftM, 1e-9)
        assertFalse("1 m 用尽仍不满足必须写进日志，不许静默", shift.satisfied)
        assertTrue(EgressPlacement.outwardShiftLogLine(shift).contains("满足=false"))
    }

    @Test
    fun `外移方向退化为零向量时不移动且标记未满足`() {
        val shift = EgressPlacement.outwardShift(
            landing = HorizontalPoint(0.0, 0.0),
            bellyClearanceM = 0.66,
            hullDistanceM = { 0.0 },
            tail = HorizontalPoint(0.0, 0.0),
        )
        assertEquals(0.0, shift.shiftM, 0.0)
        assertFalse(shift.satisfied)
    }

    // ---- 船体包围盒距离 / 出舱口落点外移（2026-11-24 实测口径） ----

    @Test
    fun `包围盒内距离为零`() {
        assertEquals(0.0, EgressPlacement.hullBoxDistance(HorizontalPoint(0.0, 0.0), 7.09, 8.72), 0.0)
        assertEquals(0.0, EgressPlacement.hullBoxDistance(HorizontalPoint(3.0, -6.0), 7.09, 8.72), 0.0)
    }

    @Test
    fun `包围盒外按最近边算距离`() {
        // 机尾外侧 0.6 m
        assertEquals(0.6, EgressPlacement.hullBoxDistance(HorizontalPoint(0.0, 9.32), 7.09, 8.72), 1e-9)
        // 正侧方：X 超出 1 m、Z 在盒内 ⇒ 距离只看 X
        assertEquals(1.0, EgressPlacement.hullBoxDistance(HorizontalPoint(8.09, 0.0), 7.09, 8.72), 1e-9)
        // 斜角：两轴都超出 ⇒ 欧氏距离
        assertEquals(
            kotlin.math.hypot(0.3, 0.4),
            EgressPlacement.hullBoxDistance(HorizontalPoint(7.39, 9.12), 7.09, 8.72),
            1e-9,
        )
    }

    @Test
    fun `默认不出舱口外移 人站在出舱口圆形正下方`() {
        // 2026-11-24 二次实测：出舱口正下方局部净空 2.4283 m ≥ 2.2 m（BUG-0186）。
        // 之前误用全船最低点 0.6646 m（机头侧龙骨，离出舱口 11 m），把每次出舱都推到机尾外侧 4.4 m。
        val shift = EgressPlacement.hatchLandingShift(HatchAnchors.middle)
        assertEquals(0.0, shift.shiftM, 0.0)
        assertEquals(OutwardShiftReason.NONE, shift.reason)
        assertTrue(shift.satisfied)
        assertEquals(HatchAnchors.middle.zM, shift.point.zM, 1e-9)
        assertEquals(HatchAnchors.middle.xM, shift.point.xM, 1e-9)
    }

    @Test
    fun `局部净空真的不足时仍外移到机尾外侧零点六米`() {
        // 兜底分支：局部净空 < 2.2 m 时（例如起落架陷进地形、或换成更矮的飞船模型），
        // 舱口局部 z=+5.0、机尾 +8.7207 ⇒ 至少外移 4.32 m；步长 0.1 m 落到 4.4 m。
        val shift =
            EgressPlacement.hatchLandingShift(
                HatchAnchors.middle,
                bellyClearanceM = ShipLandingGearForTest.BELLY_CLEARANCE_M,
            )
        assertEquals(OutwardShiftReason.BELLY_CLEARANCE, shift.reason)
        assertTrue("外移必须满足离船体 0.6 m：${shift.shiftM}", shift.satisfied)
        assertTrue("外移量必须小于上限：${shift.shiftM}", shift.shiftM < EgressPlacement.MAX_OUTWARD_SHIFT_M)
        assertEquals(HatchAnchors.middle.zM + shift.shiftM, shift.point.zM, 1e-9)
        assertTrue(
            "外移后离船体必须 ≥ 0.6 m",
            EgressPlacement.hullBoxDistance(
                HorizontalPoint(0.0, shift.point.zM),
                ShipLandingGearForTest.HULL_HALF_WIDTH_M,
                ShipLandingGearForTest.HULL_HALF_LENGTH_M,
            ) >= EgressPlacement.MIN_HULL_DISTANCE_M,
        )
    }

    @Test
    fun `机腹净空够时不挪出舱口`() {
        val shift = EgressPlacement.hatchLandingShift(HatchAnchors.middle, bellyClearanceM = 2.3)
        assertEquals(0.0, shift.shiftM, 0.0)
        assertEquals(OutwardShiftReason.NONE, shift.reason)
    }

    @Test
    fun `外移后的落点反解出的飞船位置让光柱仍落在玩家脚下`() {
        // 用兜底路径（局部净空不足）验反解：这时光柱跟着落点一起外移。
        val shift =
            EgressPlacement.hatchLandingShift(
                HatchAnchors.middle,
                bellyClearanceM = ShipLandingGearForTest.BELLY_CLEARANCE_M,
            )
        val beamAnchor = HatchAnchors.middle.copy(zM = HatchAnchors.middle.zM + shift.shiftM)
        val player = HorizontalPoint(0.0, 0.0)
        val ship = EgressPlacement.shipWorldForLandingPoint(beamAnchor, player, yawRadians = 0f)
        val landing = EgressPlacement.landingPoint(beamAnchor, ship, yawRadians = 0f)
        assertEquals(player.xM, landing.xM, 1e-9)
        assertEquals(player.zM, landing.zM, 1e-9)
        // 反解出的飞船原点必须落在 −Z 方向（机头朝前），且比不外移时更远
        assertTrue(ship.zM < -8.0)
    }

    @Test
    fun `不外移时飞船原点恰好让中间出舱口落在玩家脚下`() {
        // 默认路径：shift = 0 ⇒ 飞船原点 z = −舱口局部 z = −5.0（机头朝 Stage −Z）。
        val shift = EgressPlacement.hatchLandingShift(HatchAnchors.middle)
        val beamAnchor = HatchAnchors.middle.copy(zM = HatchAnchors.middle.zM + shift.shiftM)
        val player = HorizontalPoint(0.0, 0.0)
        val ship = EgressPlacement.shipWorldForLandingPoint(beamAnchor, player, yawRadians = 0f)
        assertEquals(0.0, ship.xM, 1e-9)
        assertEquals(-HatchAnchors.middle.zM, ship.zM, 1e-9)
    }

    @Test
    fun `外移日志带两位小数与原因`() {
        val line = EgressPlacement.outwardShiftLogLine(
            OutwardShift(HorizontalPoint(0.0, 0.0), 0.4, OutwardShiftReason.BELLY_CLEARANCE, true),
        )
        assertEquals("出舱落点外移=0.40m 原因=BELLY_CLEARANCE 满足=true", line)
    }

    // ---- 世界平移 / 回舱 ----

    @Test
    fun `世界平移量等于玩家脚下减光柱落点`() {
        val shift = EgressPlacement.worldShift(
            playerGround = HorizontalPoint(1.0, 2.0),
            spawn = HorizontalPoint(0.0, 5.0),
        )
        assertEquals(1.0, shift.xM, 1e-9)
        assertEquals(-3.0, shift.zM, 1e-9)
    }

    @Test
    fun `世界平移后落点正好落在玩家脚下`() {
        val player = HorizontalPoint(1.0, 2.0)
        val spawn = HorizontalPoint(0.0, 5.0)
        val shifted = spawn + EgressPlacement.worldShift(player, spawn)
        assertEquals(0.0, shifted.distanceTo(player), 1e-9)
    }

    @Test
    fun `回舱半径是包含边界的零点六米`() {
        val spawn = HorizontalPoint(0.0, 0.0)
        assertTrue(EgressPlacement.isAtReturnPoint(HorizontalPoint(0.6, 0.0), spawn))
        assertFalse(EgressPlacement.isAtReturnPoint(HorizontalPoint(0.61, 0.0), spawn))
    }

    // ---- 可站立性 ----

    @Test
    fun `坡度门槛是三十五度含边界`() {
        assertEquals(
            TerrainStandability.STANDABLE,
            EgressPlacement.standability(35.0, hasTerrain = true),
        )
        assertEquals(
            TerrainStandability.TOO_STEEP,
            EgressPlacement.standability(35.1, hasTerrain = true),
        )
    }

    @Test
    fun `没有地形或坡度非有限值都按不可站立处理`() {
        assertEquals(
            TerrainStandability.NO_TERRAIN,
            EgressPlacement.standability(10.0, hasTerrain = false),
        )
        assertEquals(
            TerrainStandability.NO_TERRAIN,
            EgressPlacement.standability(Double.NaN, hasTerrain = true),
        )
    }

    /** 测试里只用一个常量，避免把 `ShipLandingGear` 的整条依赖拖进本用例。 */
    private object ShipLandingGearForTest {
        const val BELLY_CLEARANCE_M = 0.664594

        /** 2026-11-24 实测包围盒半尺寸（`ShipLandingGear.HULL_HALF_*_M` 的同值副本）。 */
        const val HULL_HALF_WIDTH_M = 7.0932525
        const val HULL_HALF_LENGTH_M = 8.7206545
    }
}
