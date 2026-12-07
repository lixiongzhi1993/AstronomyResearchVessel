package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成对矩形门的纯函数锁（P4-1 / P4-3 的 JVM 部分）。
 *
 * 这里钉的是**朝向与位姿**，不是画面：四条视线通道（V1–V4）能成立的前提是
 * `A1` / `B2` 真的朝着观察者。2026-11-30 方案 §4.2 明确警告过：
 * 写成"前向对齐"会让 `A1` / `B1` 互换，四条通道全反 —— 这类错误在截图上极难归因，
 * 必须在 JVM 上用断言卡住。
 */
class PairedPortalModelTest {

    /** 浮点比较的容差（米 / 弧度）：坐标都是米级，`1e-6` 远小于任何有意义的偏差。 */
    private val tolerance = 1e-6

    @Test
    fun `资产口径净开口加两梁等于外廓`() {
        // 依据：SOURCE.md 实测外廓 1.700 / 2.200，净开口 1.190 / 1.911，门槛 0.124，上梁 0.165
        assertEquals(
            PairedPortalModel.FRAME_OUTER_WIDTH_M,
            PairedPortalModel.OPENING_WIDTH_M + 2.0 * PairedPortalModel.POST_WIDTH_M,
            tolerance,
        )
        assertEquals(
            PairedPortalModel.FRAME_OUTER_HEIGHT_M,
            PairedPortalModel.THRESHOLD_HEIGHT_M + PairedPortalModel.OPENING_HEIGHT_M +
                PairedPortalModel.HEAD_HEIGHT_M,
            tolerance,
        )
        // 方案 §7.5.1 引用的"净开口中心高 1.0795"就是这个数，别处不要再手写
        assertEquals(1.0795, PairedPortalModel.OPENING_CENTER_ABOVE_FLOOR_M, 1e-4)
    }

    @Test
    fun `舱内门正面朝玩家且落在玩家前方 1_2 米`() {
        val player = HorizontalPoint(0.0, 0.0)
        // 玩家朝 Stage −Z（默认前向）：门应落在 z = −1.2
        val door =
            PairedPortalModel.cabinDoorPose(
                playerFloor = player,
                playerForward = PairedPortalModel.DEFAULT_FORWARD,
                floorYM = 3.45,
            )
        assertEquals(0.0, door.centerM.xM, tolerance)
        assertEquals(-1.2, door.centerM.zM, tolerance)
        assertEquals(3.45, door.floorYM, tolerance)
        // A1 朝玩家 ⇒ 正面法线 = +Z ⇒ 偏航 180°
        assertEquals(0.0, door.frontDirection.xM, tolerance)
        assertEquals(1.0, door.frontDirection.zM, tolerance)
        assertEquals(180.0, door.yawDegrees().toDouble(), 1e-3)
        // 玩家在正面一侧：signedFrontOffset 必须为正
        assertTrue(PairedPortalModel.signedFrontOffsetM(door, player) > 0.0)
    }

    @Test
    fun `舱内门偏航等于玩家偏航加 180 度`() {
        // 玩家朝 +X（右手边）：前向 (1, 0) ⇒ 玩家偏航 = atan2(−1, 0) = −90°
        val player = HorizontalPoint(0.0, 0.0)
        val door =
            PairedPortalModel.cabinDoorPose(
                playerFloor = player,
                playerForward = HorizontalPoint(1.0, 0.0),
                floorYM = 0.0,
            )
        assertEquals(1.2, door.centerM.xM, tolerance)
        assertEquals(0.0, door.centerM.zM, tolerance)
        // 正面 = −前向 = (−1, 0)
        assertEquals(-1.0, door.frontDirection.xM, tolerance)
        assertEquals(0.0, door.frontDirection.zM, tolerance)
        // 玩家偏航 −90°（前向 +X）⇒ 门偏航 = 玩家偏航 + 180° = +90°
        assertEquals(90.0, door.yawDegrees().toDouble(), 1e-3)
    }

    @Test
    fun `舱外门沿船头方向前方 2_0 米且正面朝出舱点`() {
        val egress = HorizontalPoint(2.0, 5.0)
        // 船偏航 0 ⇒ 机头朝 Stage −Z
        val door =
            PairedPortalModel.exteriorDoorPose(
                egressPoint = egress,
                shipYawRadians = 0f,
                contactHeightM = 3.45,
            )
        assertEquals(2.0, door.centerM.xM, tolerance)
        // 2.00 m 是 2026-12-01 定案的距离（净空 2.7777 m，见 measure_hatch_clearance.py）
        assertEquals(5.0 - PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M, door.centerM.zM, tolerance)
        assertEquals(2.0, PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M, tolerance)
        // B2 朝出舱点 ⇒ 正面法线 = +Z（从门指出舱点 = z 增大方向）
        assertEquals(0.0, door.frontDirection.xM, tolerance)
        assertEquals(1.0, door.frontDirection.zM, tolerance)
        // 出舱点在正面一侧
        assertTrue(PairedPortalModel.signedFrontOffsetM(door, egress) > 0.0)
        // A2（背面）朝远离飞船方向 = 继续朝机头 = −Z
        assertEquals(-1.0, door.backDirection.zM, tolerance)
    }

    @Test
    fun `船头偏航 90 度时舱外门落到 Stage 左侧且正面回指出舱点`() {
        val egress = HorizontalPoint(0.0, 0.0)
        val yaw = (Math.PI / 2.0).toFloat()
        val door =
            PairedPortalModel.exteriorDoorPose(
                egressPoint = egress,
                shipYawRadians = yaw,
                contactHeightM = 0.0,
            )
        // 机头 = (−sin90, −cos90) = (−1, 0) ⇒ 门在 x = −2.0
        assertEquals(-2.0, door.centerM.xM, tolerance)
        assertEquals(0.0, door.centerM.zM, tolerance)
        // 正面必须指回出舱点 = (+1, 0)
        assertEquals(1.0, door.frontDirection.xM, tolerance)
        assertEquals(0.0, door.frontDirection.zM, tolerance)
    }

    @Test
    fun `分侧判定在门平面上按符号切并在消抖带内保持上一次`() {
        val door =
            DoorPose(
                centerM = HorizontalPoint(0.0, 0.0),
                floorYM = 0.0,
                yawRadians = (Math.PI).toFloat(), // 正面 = +Z
            )
        val front = HorizontalPoint(0.0, 0.5)
        val back = HorizontalPoint(0.0, -0.5)
        val onPlane = HorizontalPoint(0.0, 0.0)
        assertEquals(DoorFaceSide.FRONT, PairedPortalModel.faceSideOf(door, front, null))
        assertEquals(DoorFaceSide.BACK, PairedPortalModel.faceSideOf(door, back, null))
        // 首次在平面上：没有上一次可保持，按符号（0 算正面）
        assertEquals(DoorFaceSide.FRONT, PairedPortalModel.faceSideOf(door, onPlane, null))
        // 消抖带内保持上一次：即使符号已翻，也不许来回切
        assertEquals(
            DoorFaceSide.BACK,
            PairedPortalModel.faceSideOf(door, HorizontalPoint(0.0, 0.01), DoorFaceSide.BACK),
        )
        assertEquals(
            DoorFaceSide.FRONT,
            PairedPortalModel.faceSideOf(door, HorizontalPoint(0.0, -0.01), DoorFaceSide.FRONT),
        )
        // 越过消抖带就按符号
        assertEquals(
            DoorFaceSide.FRONT,
            PairedPortalModel.faceSideOf(door, HorizontalPoint(0.0, 0.05), DoorFaceSide.BACK),
        )
    }

    @Test
    fun `A2 可达性用竖直净空判定而不是离船体距离`() {
        val door =
            DoorPose(
                centerM = HorizontalPoint(0.0, 0.0),
                floorYM = 0.0,
                yawRadians = (Math.PI).toFloat(), // 正面 = +Z，背面 = −Z
            )
        // 探针点 = 门后 0.5 m
        val behind = PairedPortalModel.a2Reachability(door, clearanceAboveM = 3.34).behindPoint
        assertEquals(0.0, behind.xM, tolerance)
        assertEquals(-0.5, behind.zM, tolerance)
        assertTrue(PairedPortalModel.a2Reachability(door, 3.34).reachable)
        // 模拟器 / 真机的极端情况：机腹压到 1.5 m ⇒ 站不下
        assertTrue(!PairedPortalModel.a2Reachability(door, 1.5).reachable)
        // 拿不到几何：按可达处理（不许因为探测失败少一扇门），但 reason 必须写明
        val unknown = PairedPortalModel.a2Reachability(door, null)
        assertTrue(unknown.reachable)
        assertNotNull(unknown.reason)
        assertTrue(unknown.reason.contains("未量到"))
    }

    @Test
    fun `玩家朝向退化时舱内门退回 Stage 前向`() {
        val door =
            PairedPortalModel.cabinDoorPose(
                playerFloor = HorizontalPoint(0.0, 0.0),
                playerForward = HorizontalPoint(0.0, 0.0),
                floorYM = 0.0,
            )
        assertEquals(0.0, door.centerM.xM, tolerance)
        assertEquals(-1.2, door.centerM.zM, tolerance)
        // 门中心与玩家不重合 ⇒ 偏航仍按"朝玩家"算，不是 0
        assertEquals(180.0, door.yawDegrees().toDouble(), 1e-3)
    }
}
