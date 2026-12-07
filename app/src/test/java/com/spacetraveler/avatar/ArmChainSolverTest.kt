package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * [ArmChainSolver]：两骨 IK 的几何判据。
 *
 * 这些判据对应玩家看到的两条硬要求（用户 2026-12-05）：
 *
 * | 要求 | 这里的断言 |
 * | --- | --- |
 * | 胳膊和手两处连接正确 | 算出的腕点 / 肘点必须落在给定的目标上（或夹在可达边界内），不许断开 |
 * | 够不着时也不要裂开 | 目标超出可达距离 ⇒ `clamped = true`，腕点恰好落在 `reach × 0.999` 的球面上 |
 *
 * 全部是纯函数（没有 SDK），所以能一直在 JVM 上跑。
 */
class ArmChainSolverTest {

    /** 与交付件量级一致的一条链：上臂 0.144 m、前臂 0.122 m，静止时沿 −Y 垂下。 */
    private val geometry =
        ArmChainGeometry(
            shoulderM = Vec3(0f, 0.7676f, 0f),
            upperArmLengthM = 0.1441f,
            forearmLengthM = 0.1216f,
            restUpperArmDirection = Vec3(0f, -1f, 0f),
            restForearmDirection = Vec3(0f, -1f, 0f),
        )

    private val identity = FlightQuat(0f, 0f, 0f, 1f)

    @Test
    fun `可达范围内的目标落在腕点上且不夹取`() {
        // 肩前下方 0.20 m：明显短于总长 0.2657 m，必然可达
        val target = geometry.shoulderM + Vec3(0.10f, -0.15f, -0.08f)
        val pose = ArmChainSolver.solve(geometry, target, identity)
        assertNotNull(pose)
        pose!!
        assertFalse(pose.clamped)
        assertEquals("腕点必须落在目标上", 0f, pose.wristM.distanceTo(target), 1e-4f)
    }

    @Test
    fun `两段长度守恒`() {
        val target = geometry.shoulderM + Vec3(0.02f, -0.18f, 0.06f)
        val pose = ArmChainSolver.solve(geometry, target, identity)!!
        val upper = pose.elbowM.distanceTo(geometry.shoulderM)
        val forearm = pose.wristM.distanceTo(pose.elbowM)
        assertEquals(geometry.upperArmLengthM, upper, 1e-4f)
        assertEquals(geometry.forearmLengthM, forearm, 1e-4f)
    }

    @Test
    fun `够不着时夹到可达边界且腕点仍在链末端`() {
        // 伸直手臂也够不到的位置（2 m 外）
        val target = geometry.shoulderM + Vec3(0f, -2f, 0f)
        val pose = ArmChainSolver.solve(geometry, target, identity)!!
        assertTrue(pose.clamped)
        val distance = pose.wristM.distanceTo(geometry.shoulderM)
        assertEquals(
            "腕点必须正好夹在可达边上（不能越界、也不能断开）",
            geometry.reachM * ArmChainSolver.REACH_FRACTION,
            distance,
            1e-4f,
        )
        // 夹取之后两段仍然首尾相接
        val forearm = pose.wristM.distanceTo(pose.elbowM)
        assertEquals(geometry.forearmLengthM, forearm, 1e-4f)
    }

    @Test
    fun `目标正好在肩上时仍给出有限姿态`() {
        val pose = ArmChainSolver.solve(geometry, geometry.shoulderM, identity)
        assertNotNull(pose)
        pose!!
        assertTrue("退化输入必须标成夹取", pose.clamped)
        assertTrue(
            "腕点坐标必须有限（NaN 会让整条手臂消失）",
            pose.wristM.x.isFinite() && pose.wristM.y.isFinite() && pose.wristM.z.isFinite(),
        )
    }

    @Test
    fun `手的方向被原样采纳`() {
        // 绕 +Z 转 40°：手要朝哪就朝哪（"手部骨骼绑定 VR 手映射数据"）
        val angle = Math.toRadians(40.0).toFloat()
        val hand = FlightQuat.fromAxisAngle(Vec3(0f, 0f, 1f), angle)
        val target = geometry.shoulderM + Vec3(0.05f, -0.2f, 0f)
        val pose = ArmChainSolver.solve(geometry, target, hand)!!
        // 世界姿态 = 前臂姿态 × 手局部姿态 ⇒ 必须还原成请求的手姿态
        val world = (FlightQuat.aligning(geometry.restForearmDirection, (pose.wristM - pose.elbowM).normalized()) *
            pose.handRotation)
        assertEquals(1f, kotlin.math.abs(world.dot(hand.normalized())), 1e-3f)
    }

    @Test
    fun `几何退化的资产返回空`() {
        val broken = geometry.copy(upperArmLengthM = 0f)
        assertEquals(null, ArmChainSolver.solve(broken, geometry.shoulderM + Vec3(0f, -0.1f, 0f), identity))
    }

    @Test
    fun `肘的弯曲方向来自静止姿势而不是随便选`() {
        // 静止时手臂沿 −Y；把腕目标放到正前方（−Z），肘应当朝 −Y 一侧弯（人抬手时肘朝下）
        val target = geometry.shoulderM + Vec3(0f, 0f, -0.2f)
        val pose = ArmChainSolver.solve(geometry, target, identity)!!
        assertTrue("肘应当比肩低（人抬手时肘朝下弯）", pose.elbowM.y < geometry.shoulderM.y)
    }

    /** 与 [FlightQuat] 的点积（仅测试用：判断两个四元数是否表示同一姿态）。 */
    private fun FlightQuat.dot(other: FlightQuat): Float = x * other.x + y * other.y + z * other.z + w * other.w
}
