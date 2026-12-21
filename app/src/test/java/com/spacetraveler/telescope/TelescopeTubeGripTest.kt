package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeTubeGrip]：直接握持镜筒的纯函数锁。
 *
 * 用户口径（2026-12-02）：左 / 右手都能握住镜筒转动，**不能超出观察窗可视角度**；
 * 手不用一直贴着筒身（相对旋转），但也不能在几十厘米外凭空抓走筒子。
 */
class TelescopeTubeGripTest {

    private val assemblyRotation = DoubleQuat.IDENTITY
    private val assemblyPosition = DoubleVec3.ZERO
    private val restAngles = TelescopeMountAngles(0.0, 0.0)

    @Test
    fun `手贴着筒身时距离近`() {
        // 胶囊半径 0.13 m：手在筒轴侧向 0.19 m ⇒ 距筒面 0.06 m（6.5 cm 门槛内）
        val hand = TelescopeTubeGrip.PITCH_AXIS_LOCAL_M + DoubleVec3(0.0, 0.0, -0.25) + DoubleVec3(0.0, 0.19, 0.0)
        val distance =
            TelescopeTubeGrip.distanceToTubeM(
                handPositionStage = hand,
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 1.0,
                angles = restAngles,
            )
        assertEquals(0.06, distance, 1e-6)
        assertTrue(distance <= TelescopeGrabShells.REACH_M)
    }

    @Test
    fun `手已伸进筒壳里距离为零`() {
        // 视觉上"手掌贴着筒身"时掌心其实在筒面内：0 而不是负数
        val inside = TelescopeTubeGrip.PITCH_AXIS_LOCAL_M + DoubleVec3(0.0, 0.05, -0.25)
        val distance =
            TelescopeTubeGrip.distanceToTubeM(
                handPositionStage = inside,
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 1.0,
                angles = restAngles,
            )
        assertEquals(0.0, distance, 1e-6)
    }

    @Test
    fun `手离筒身远时不允许抓`() {
        val hand = TelescopeTubeGrip.PITCH_AXIS_LOCAL_M + DoubleVec3(0.5, 0.0, -0.25)
        val distance =
            TelescopeTubeGrip.distanceToTubeM(
                handPositionStage = hand,
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 1.0,
                angles = restAngles,
            )
        assertTrue("0.5 m 侧向：距筒面 0.37 m，远超 6.5 cm", distance > TelescopeGrabShells.REACH_M)
    }

    @Test
    fun `镜筒端的物镜罩也能抓到`() {
        // 胶囊两端是半球（半径 0.13）：沿轴走到筒端 0.70 之外 0.13 + 0.05 处才算差 5 cm
        val tip = TelescopeTubeGrip.PITCH_AXIS_LOCAL_M + DoubleVec3(0.0, 0.0, -0.70 - 0.13 - 0.05)
        val distance =
            TelescopeTubeGrip.distanceToTubeM(
                handPositionStage = tip,
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 1.0,
                angles = restAngles,
            )
        assertEquals(0.05, distance, 1e-6)
        assertTrue(TelescopeGrabShells.REACH_M >= distance)
    }

    @Test
    fun `筒壳半径随整机缩放`() {
        val angles = TelescopeMountAngles(0.0, 0.0)
        val shell =
            TelescopeGrabShells.tubeShellM(
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 2.0,
                angles = angles,
            )
        assertEquals(TelescopeGrabShells.TUBE_RADIUS_AT_UNIT_M * 2.0f, shell.radiusM, 1e-6f)
        // 非法缩放按 1× 处理
        val fallback =
            TelescopeGrabShells.tubeShellM(
                assemblyPositionM = assemblyPosition,
                assemblyRotation = assemblyRotation,
                scale = 0.0,
                angles = angles,
            )
        assertEquals(TelescopeGrabShells.TUBE_RADIUS_AT_UNIT_M, fallback.radiusM, 1e-6f)
    }

    @Test
    fun `没转手时角度不变`() {
        val grab = TelescopeTubeGrip.begin(TelescopeHand.RIGHT, DoubleQuat.IDENTITY, restAngles)
        val turn =
            TelescopeTubeGrip.turn(
                grab = grab,
                handRotationStage = DoubleQuat.IDENTITY,
                assemblyRotation = assemblyRotation,
                apertureThetaMaxDegrees = 46.0,
            )
        assertEquals(0.0, turn.deltaDegrees, 1e-9)
        assertEquals(0.0, turn.angles.pitchRadians, 1e-9)
        assertEquals(0.0, turn.angles.yawRadians, 1e-9)
        assertFalse(turn.clamped)
    }

    @Test
    fun `手绕 Y 转十度镜筒跟着抬方位`() {
        val grab = TelescopeTubeGrip.begin(TelescopeHand.LEFT, DoubleQuat.IDENTITY, restAngles)
        val delta = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(12.0))
        val turn =
            TelescopeTubeGrip.turn(
                grab = grab,
                handRotationStage = delta,
                assemblyRotation = assemblyRotation,
                apertureThetaMaxDegrees = 46.0,
            )
        assertEquals(12.0, Math.toDegrees(turn.angles.yawRadians), 1e-6)
        assertEquals(0.0, Math.toDegrees(turn.angles.pitchRadians), 1e-6)
        assertEquals(12.0, turn.deltaDegrees, 1e-6)
        assertFalse(turn.clamped)
    }

    @Test
    fun `手绕 X 转十度镜筒跟着抬俯仰`() {
        val grab = TelescopeTubeGrip.begin(TelescopeHand.RIGHT, DoubleQuat.IDENTITY, restAngles)
        // 绕 +X 正角 = 绕屏幕右侧转：−Z 方向会向 +Y 抬
        val delta = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, Math.toRadians(10.0))
        val turn =
            TelescopeTubeGrip.turn(
                grab = grab,
                handRotationStage = delta,
                assemblyRotation = assemblyRotation,
                apertureThetaMaxDegrees = 46.0,
            )
        assertEquals(10.0, Math.toDegrees(turn.angles.pitchRadians), 1e-6)
        assertFalse(turn.clamped)
    }

    @Test
    fun `转过窗缘会被夹住并报限位`() {
        val grab = TelescopeTubeGrip.begin(TelescopeHand.RIGHT, DoubleQuat.IDENTITY, restAngles)
        val delta = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, Math.toRadians(80.0))
        val turn =
            TelescopeTubeGrip.turn(
                grab = grab,
                handRotationStage = delta,
                assemblyRotation = assemblyRotation,
                apertureThetaMaxDegrees = 46.0,
            )
        assertTrue("超出指向锥必须报告限位", turn.clamped)
        assertTrue("夹紧后的俯仰不能超过窗缘", Math.toDegrees(turn.angles.pitchRadians) <= 46.0 + 1e-6)
        assertEquals(46.0, turn.deltaDegrees, 1e-6)
    }

    @Test
    fun `装配根旋转后的相对旋转仍在同一手性下按同一方向转`() {
        // 整机绕 Y 转 20° 摆放：手在 Stage 里也转 12°，镜筒相对应仍转 12°
        val mounting = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(20.0))
        val handDelta = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(12.0))
        val grab = TelescopeTubeGrip.begin(TelescopeHand.RIGHT, DoubleQuat.IDENTITY, restAngles)
        val turn =
            TelescopeTubeGrip.turn(
                grab = grab,
                handRotationStage = handDelta,
                assemblyRotation = mounting,
                apertureThetaMaxDegrees = 46.0,
            )
        assertEquals(12.0, Math.toDegrees(turn.angles.yawRadians), 1e-6)
    }

    @Test
    fun `退化四元数被拒绝`() {
        assertFalse(TelescopeTubeGrip.isUsable(DoubleQuat(0.0, 0.0, 0.0, 0.0)))
        assertFalse(TelescopeTubeGrip.isUsable(DoubleQuat(Double.NaN, 0.0, 0.0, 1.0)))
        assertTrue(TelescopeTubeGrip.isUsable(DoubleQuat.IDENTITY))
    }
}
