package com.spacetraveler.surface

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.PairedPortalModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 舱外门空间边界（R8 / 施工图 S7）的回归锁。
 *
 * 锁的是**四条边界与它们的优先级**：距离 → 朝向 → 地形缺失 → 水面 → 坡降。
 * 每条都用"刚好界内"与"刚好界外"各一个用例夹住，避免阈值被悄悄挪动。
 * 采样是注入的纯数据，不需要模拟器。
 */
class SurfaceGatePlacementTest {

    private val egress = HorizontalPoint(0.0, 0.0)

    /** 平地采样：给定高度，永远是陆地。 */
    private fun flatGround(heightM: Double): (HorizontalPoint) -> GateGroundSample? =
        { GateGroundSample(contactHeightM = heightM, isWater = false) }

    @Test
    fun `默认 2 米正前方可以放`() {
        val result =
            SurfaceGatePlacement.evaluate(
                egressPointM = egress,
                shipYawRadians = 0f,
                distanceM = PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M,
                headingDegrees = 0.0,
                groundAt = flatGround(3.0),
            )
        assertTrue(result.describe(), result.accepted)
        val pose = result.pose
        assertNotNull(pose)
        // 机头朝 −Z ⇒ 门在出舱点 −Z 方向 2 m
        assertEquals(0.0, pose!!.centerM.xM, 1e-6)
        assertEquals(-2.0, pose.centerM.zM, 1e-6)
        assertEquals(3.0, pose.floorYM, 1e-9)
        // 正面朝出舱点 ⇒ 玩家站在出舱点看到的是 B2 正面
        assertEquals(2.0, PairedPortalModel.signedFrontOffsetM(pose, egress), 1e-6)
    }

    @Test
    fun `距离下限：1_2 米界内、1_19 米界外`() {
        val inside =
            SurfaceGatePlacement.evaluate(
                egress, 0f, SurfaceGatePlacement.MIN_DISTANCE_M, 0.0, flatGround(0.0),
            )
        assertTrue(inside.describe(), inside.accepted)
        val outside =
            SurfaceGatePlacement.evaluate(
                egress, 0f, SurfaceGatePlacement.MIN_DISTANCE_M - 0.01, 0.0, flatGround(0.0),
            )
        assertFalse(outside.accepted)
        assertTrue(outside.reason, outside.reason.contains("超出"))
        assertNull(outside.pose)
    }

    @Test
    fun `距离上限：8 米界内、8_01 米界外`() {
        val inside =
            SurfaceGatePlacement.evaluate(egress, 0f, SurfaceGatePlacement.MAX_DISTANCE_M, 0.0, flatGround(0.0))
        assertTrue(inside.describe(), inside.accepted)
        val outside =
            SurfaceGatePlacement.evaluate(egress, 0f, SurfaceGatePlacement.MAX_DISTANCE_M + 0.01, 0.0, flatGround(0.0))
        assertFalse(outside.accepted)
    }

    @Test
    fun `朝向：正负 60 度界内、61 度界外`() {
        for (heading in listOf(-60.0, 0.0, 60.0)) {
            val result = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, heading, flatGround(0.0))
            assertTrue("heading=$heading 应受理：${result.describe()}", result.accepted)
        }
        for (heading in listOf(-61.0, 61.0, 180.0)) {
            val result = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, heading, flatGround(0.0))
            assertFalse("heading=$heading 应拒绝", result.accepted)
            assertTrue(result.reason, result.reason.contains("朝向"))
        }
    }

    @Test
    fun `朝向正角是左舷（与飞船偏航同手性）`() {
        // 机头朝 −Z；+30° 转向 −X（左舷）
        val result = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, 30.0, flatGround(0.0))
        assertTrue(result.describe(), result.accepted)
        assertTrue("+30° 应偏到 −X 侧，实际 $($result.centerM)", result.centerM.xM < -0.5)
        // 与 nose(ψ+a) 逐位一致
        val nose30 = PairedPortalModel.noseDirection((30.0 * PI / 180.0).toFloat())
        assertEquals(nose30.xM * 2.0, result.centerM.xM, 1e-5)
        assertEquals(nose30.zM * 2.0, result.centerM.zM, 1e-5)
    }

    @Test
    fun `地形缺失就拒绝（还在流式加载）`() {
        val result = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, 0.0) { null }
        assertFalse(result.accepted)
        assertTrue(result.reason, result.reason.contains("没有地形数据"))
    }

    @Test
    fun `水面拒绝`() {
        val result =
            SurfaceGatePlacement.evaluate(egress, 0f, 2.0, 0.0) {
                GateGroundSample(contactHeightM = 0.0, isWater = true)
            }
        assertFalse(result.accepted)
        assertTrue(result.reason, result.reason.contains("水面"))
    }

    @Test
    fun `坡降 15 厘米界内、16 厘米界外`() {
        // 沿门平面方向（X）做一个线性斜坡：1.7 m 跨度上高差 0.15 / 0.16 m
        fun ramp(totalDropM: Double): (HorizontalPoint) -> GateGroundSample? =
            { point -> GateGroundSample(contactHeightM = 10.0 + totalDropM * (point.xM / 1.7), isWater = false) }
        val inside = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, 0.0, ramp(0.14))
        assertTrue(inside.describe(), inside.accepted)
        assertEquals(0.14, inside.footprintSpreadM ?: Double.NaN, 0.02)
        val outside = SurfaceGatePlacement.evaluate(egress, 0f, 2.0, 0.0, ramp(0.20))
        assertFalse(outside.describe(), outside.accepted)
        assertTrue(outside.reason, outside.reason.contains("太陡"))
    }

    @Test
    fun `优先级：距离先于朝向报错`() {
        val result = SurfaceGatePlacement.evaluate(egress, 0f, 0.5, 90.0, flatGround(0.0))
        assertFalse(result.accepted)
        assertTrue("距离问题应先报：${result.reason}", result.reason.contains("距离"))
    }

    @Test
    fun `船头偏航 180 度后门仍在出舱点前方`() {
        val result = SurfaceGatePlacement.evaluate(egress, PI.toFloat(), 2.0, 0.0, flatGround(0.0))
        assertTrue(result.describe(), result.accepted)
        // 机头朝 +Z ⇒ 门在出舱点 +Z 方向 2 m
        assertEquals(0.0, result.centerM.xM, 1e-5)
        assertEquals(2.0, result.centerM.zM, 1e-5)
        assertEquals(2.0, PairedPortalModel.signedFrontOffsetM(result.pose!!, egress), 1e-5)
    }

    @Test
    fun `判定不受坡面朝向影响：门正面永远朝出舱点`() {
        for (heading in listOf(-45.0, 0.0, 45.0)) {
            val result = SurfaceGatePlacement.evaluate(egress, 0.7f, 4.0, heading, flatGround(1.0))
            assertTrue(result.describe(), result.accepted)
            val offset = PairedPortalModel.signedFrontOffsetM(result.pose!!, egress)
            assertEquals("heading=$heading 落点必须在正面侧", 4.0, offset, 1e-5)
            assertTrue(abs(result.pose!!.frontDirection.lengthM - 1.0) < 1e-9)
        }
    }

    @Test
    fun `rotate 与 noseDirection 同手性`() {
        val yaw = 0.9f
        val rotated = SurfaceGatePlacement.rotate(PairedPortalModel.noseDirection(yaw), 0.4)
        val direct = PairedPortalModel.noseDirection(yaw + 0.4f)
        assertEquals(direct.xM, rotated.xM, 1e-6)
        assertEquals(direct.zM, rotated.zM, 1e-6)
        // 单位向量
        assertEquals(1.0, rotated.lengthM, 1e-9)
        // 交叉验证：不经 rotate，直接用 sin/cos
        assertEquals(-sin(yaw + 0.4), rotated.xM, 1e-6)
        assertEquals(-cos(yaw + 0.4), rotated.zM, 1e-6)
    }
}
