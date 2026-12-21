package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R1 配对不变式的回归锁（施工图 S4-1 / S4-3）。
 *
 * 锁的东西只有一句：**每扇门都精确立在它落点正前方 `d` 米、正面朝落点**。
 * 两半各自在本地坐标系里成立 —— 房间与出舱口之间没有标定映射，
 * 所以不锁"两扇门同一个坐标"，只锁这条关系（理由见 `PairedPortalPairing` 的类注释）。
 *
 * 随机 200 组 + 变异检查：构造出来的位姿必须成立；故意把门转 180° / 挪走 /
 * 换错落点之后必须**不成立**（否则"通过"只是因为判据太松）。
 */
class PairedPortalPairingTest {

    @Test
    fun `舱内门随机 200 组：距离等于约定值且落点在正面`() {
        val random = Random(20261202)
        repeat(RANDOM_CASES) {
            val playerFloor = HorizontalPoint(random.nextDouble(-6.0, 6.0), random.nextDouble(-6.0, 6.0))
            val yaw = random.nextDouble(0.0, 2.0 * PI)
            val forward = HorizontalPoint(-sin(yaw), -cos(yaw))
            val door =
                PairedPortalModel.cabinDoorPose(
                    playerFloor = playerFloor,
                    playerForward = forward,
                    floorYM = random.nextDouble(-1.0, 3.0),
                )
            val pairing = PairedPortalPairing.cabin(door, playerFloor, PairedPortalModel.CABIN_DOOR_DISTANCE_M)
            assertTrue("随机第 $it 组应成立：${pairing.describe()}", pairing.ok)
            assertEquals(PairedPortalModel.CABIN_DOOR_DISTANCE_M, pairing.signedOffsetM, PairedPortalPairing.DISTANCE_TOLERANCE_M)
            assertEquals(0.0, pairing.lateralOffsetM, PairedPortalPairing.LATERAL_TOLERANCE_M)
        }
    }

    @Test
    fun `舱外门随机 200 组：距离等于约定值且落点在正面`() {
        val random = Random(20261203)
        repeat(RANDOM_CASES) {
            val egress = HorizontalPoint(random.nextDouble(-6.0, 6.0), random.nextDouble(-6.0, 6.0))
            val shipYaw = random.nextDouble(-PI, PI).toFloat()
            val door =
                PairedPortalModel.exteriorDoorPose(
                    egressPoint = egress,
                    shipYawRadians = shipYaw,
                    contactHeightM = random.nextDouble(-100.0, 3000.0),
                )
            val pairing = PairedPortalPairing.exterior(door = door, egressPointM = egress)
            assertTrue("随机第 $it 组应成立：${pairing.describe()}", pairing.ok)
            assertEquals(PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M, pairing.signedOffsetM, PairedPortalPairing.DISTANCE_TOLERANCE_M)
            assertEquals(0.0, pairing.lateralOffsetM, PairedPortalPairing.LATERAL_TOLERANCE_M)
        }
    }

    @Test
    fun `舱外门距离随船头偏航旋转而旋转`() {
        val egress = HorizontalPoint(1.0, -2.0)
        val door = PairedPortalModel.exteriorDoorPose(egressPoint = egress, shipYawRadians = 0f, contactHeightM = 0.0)
        val pairing = PairedPortalPairing.exterior(door = door, egressPointM = egress)
        // 偏航 0 ⇒ 机头朝 Stage −Z ⇒ 门在出舱点 −Z 方向 2.0 m 处
        assertEquals(egress.xM, door.centerM.xM, PairedPortalPairing.LATERAL_TOLERANCE_M)
        assertEquals(egress.zM - PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M, door.centerM.zM, PairedPortalPairing.DISTANCE_TOLERANCE_M)
        assertTrue(pairing.ok)
    }

    @Test
    fun `门转 180 度后配对不成立（变异检查）`() {
        val playerFloor = HorizontalPoint(0.0, 0.0)
        val door = PairedPortalModel.cabinDoorPose(playerFloor, PairedPortalModel.DEFAULT_FORWARD, floorYM = 0.0)
        val flipped =
            door.copy(yawRadians = (door.yawRadians + PI.toFloat()))
        val pairing = PairedPortalPairing.cabin(flipped, playerFloor, PairedPortalModel.CABIN_DOOR_DISTANCE_M)
        assertFalse("门转 180° 后落点必须在背面侧，不能判成立", pairing.ok)
        assertFalse(pairing.facingOk)
        assertEquals(DoorFaceSide.BACK, pairing.anchorSide)
    }

    @Test
    fun `门挪走 10 厘米后配对不成立（变异检查）`() {
        val playerFloor = HorizontalPoint(0.0, 0.0)
        val door = PairedPortalModel.cabinDoorPose(playerFloor, PairedPortalModel.DEFAULT_FORWARD, floorYM = 0.0)
        // 沿正面法线再往外 10 cm ⇒ 距离变成 1.3 m
        val moved = door.copy(centerM = door.centerM + door.frontDirection * 0.1)
        val pairing = PairedPortalPairing.cabin(moved, playerFloor, PairedPortalModel.CABIN_DOOR_DISTANCE_M)
        assertFalse(pairing.ok)
        assertFalse(pairing.distanceOk)
        assertTrue(pairing.facingOk)
    }

    @Test
    fun `门横向偏 1 厘米后配对不成立（变异检查）`() {
        val playerFloor = HorizontalPoint(0.0, 0.0)
        val door = PairedPortalModel.cabinDoorPose(playerFloor, PairedPortalModel.DEFAULT_FORWARD, floorYM = 0.0)
        val front = door.frontDirection
        val lateral = HorizontalPoint(xM = 0.0 - front.zM, zM = front.xM)
        val shifted = door.copy(centerM = door.centerM + lateral * 0.01)
        val pairing = PairedPortalPairing.cabin(shifted, playerFloor, PairedPortalModel.CABIN_DOOR_DISTANCE_M)
        assertFalse("横向偏 1 cm 超过容差（10 µm），必须判不成立", pairing.ok)
        assertFalse(pairing.centered)
    }

    @Test
    fun `拿错落点（用玩家脚下判舱外门）必须不成立`() {
        val egress = HorizontalPoint(0.0, 0.0)
        val door = PairedPortalModel.exteriorDoorPose(egressPoint = egress, shipYawRadians = 0f, contactHeightM = 0.0)
        // 用门自己的中心当落点：距离 0，与应有 2.0 m 不符
        val pairing = PairedPortalPairing.exterior(door = door, egressPointM = door.centerM)
        assertFalse(pairing.ok)
        assertEquals(0.0, pairing.signedOffsetM, PairedPortalPairing.DISTANCE_TOLERANCE_M)
    }

    @Test
    fun `describe 里能看到距离与侧`() {
        val playerFloor = HorizontalPoint(0.5, -0.5)
        val door = PairedPortalModel.cabinDoorPose(playerFloor, PairedPortalModel.DEFAULT_FORWARD, floorYM = 0.0)
        val text = PairedPortalPairing.cabin(door, playerFloor, PairedPortalModel.CABIN_DOOR_DISTANCE_M).describe()
        assertTrue("日志要带应有距离：$text", text.contains("应1.200m"))
        assertTrue("日志要带侧：$text", text.contains("FRONT"))
        assertTrue("日志要带结论：$text", text.contains("配对=成立"))
    }

    private companion object {
        /** 每组随机用例的数量（施工图 S4-1 要求 200 组）。 */
        const val RANDOM_CASES = 200
    }
}

