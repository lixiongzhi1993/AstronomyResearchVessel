package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * [TelescopeScreenGrab]：握屏反解的纯函数锁。
 *
 * 判据只钉四件事（方案 §5.9 / 交接 §七）：
 * 1. 随机 1000 组姿态下 `|W − A|` 恒为连杆长；
 * 2. 超限时锥角 / 腕角**恰好**是 20° / 30°；
 * 3. 松手不动时抓取前后姿态一致（不自动对准）；
 * 4. 返回接口里没有可写的 position。
 */
class TelescopeScreenGrabTest {

    private val root = TelescopeScreenGrab.ARM_ROOT_M
    private val rest = TelescopeScreenGrab.REST_DIRECTION
    private val offsetRest = TelescopeScreenGrab.WRIST_REST_OFFSET_M

    @Test
    fun `连杆长度与静止方向与资产一致`() {
        // 实测 0.2904 m；静止方向不是理想 45°，腕球高 14 mm
        assertEquals(0.2904, TelescopeScreenGrab.ARM_LENGTH_M, 5e-5)
        assertEquals(0.7063, rest.x, 5e-4)
        assertEquals(0.0482, rest.y, 5e-4)
        assertEquals(0.7063, rest.z, 5e-4)
        assertEquals(Math.toRadians(20.0), Math.toRadians(TelescopeScreenGrab.ARM_CONE_LIMIT_DEGREES), 0.0)
        assertEquals(Math.toRadians(30.0), Math.toRadians(TelescopeScreenGrab.WRIST_ROTATION_LIMIT_DEGREES), 0.0)
    }

    @Test
    fun `抓住不动时还原抓取前的两个关节角`() {
        val qA0 = DoubleQuat.fromUnitVectors(rest, rotate(rest, perpendicularTo(rest), Math.toRadians(12.0)))
        val qW0 = DoubleQuat.fromAxisAngle(DoubleVec3(0.0, 0.0, 1.0), Math.toRadians(18.0))
        val wrist0 = root + qA0.rotate(offsetRest)
        val hand = TelescopeHandPose(
            positionM = wrist0 + DoubleVec3(0.12, -0.08, 0.05),
            rotation = DoubleQuat.fromAxisAngle(DoubleVec3(0.3, 0.9, -0.2), Math.toRadians(40.0)),
        )
        val grab = TelescopeScreenGrab.beginGrab(hand, wrist0, qA0, qW0)
        val result = TelescopeScreenGrab.solve(hand, grab, previousArmDirection = qA0.rotate(rest))

        assertSameRotation(qA0, result.armRotation)
        assertSameRotation(qW0, result.wristRotation)
        assertFalse(result.armClamped)
        assertFalse(result.wristClamped)
    }

    @Test
    fun `随机一千组手部姿态腕球心到根部球心恒为连杆长`() {
        val random = Random(20261202L)
        repeat(1_000) {
            val qA0 = DoubleQuat.fromUnitVectors(rest, rotate(rest, perpendicularTo(rest), random.nextDouble() * 0.3))
            val qW0 = DoubleQuat.fromAxisAngle(perpendicularTo(DoubleVec3(0.0, 0.0, 1.0)), random.nextDouble() * 0.8)
            val wrist0 = root + qA0.rotate(offsetRest)
            val handAtGrab = TelescopeHandPose(wrist0 + randomVector(random, 0.4), randomQuat(random))
            val grab = TelescopeScreenGrab.beginGrab(handAtGrab, wrist0, qA0, qW0)
            val handNow = TelescopeHandPose(wrist0 + randomVector(random, 1.2), randomQuat(random))

            val result =
                TelescopeScreenGrab.solve(
                    handPose = handNow,
                    offset = grab,
                    previousArmDirection = qA0.rotate(rest),
                )

            val wrist = TelescopeScreenGrab.wristCenterForCheck(root, result.armRotation)
            assertEquals(TelescopeScreenGrab.ARM_LENGTH_M, wrist.distanceTo(root), 1e-9)
            assertTrue(result.armConeDegrees <= TelescopeScreenGrab.ARM_CONE_LIMIT_DEGREES + 1e-6)
            assertTrue(result.wristRotationDegrees <= TelescopeScreenGrab.WRIST_ROTATION_LIMIT_DEGREES + 1e-6)
            assertTrue(result.armRotation.isFinite())
            assertTrue(result.wristRotation.isFinite())
        }
    }

    @Test
    fun `拉到锥外时连杆角恰好停在二十度`() {
        // 抓手放在与静止方向垂直的方向上 1 m 处 ⇒ 原始锥角 90°
        val side = perpendicularTo(rest)
        val grab = grabAtRest()
        val hand = TelescopeHandPose(root + side, DoubleQuat.IDENTITY)
        val result = TelescopeScreenGrab.solve(hand, grab, previousArmDirection = rest)

        assertEquals(20.0, result.armConeDegrees, 1e-6)
        assertTrue(result.armClamped)
        val wrist = TelescopeScreenGrab.wristCenterForCheck(root, result.armRotation)
        assertEquals(TelescopeScreenGrab.ARM_LENGTH_M, wrist.distanceTo(root), 1e-9)
    }

    @Test
    fun `把屏幕拧六十度时腕角恰好夹在三十度`() {
        val grab = grabAtRest()
        val twisted = DoubleQuat.fromAxisAngle(DoubleVec3(0.0, 1.0, 0.0), Math.toRadians(60.0))
        val hand = TelescopeHandPose(root + offsetRest, twisted)
        val result = TelescopeScreenGrab.solve(hand, grab, previousArmDirection = rest)

        assertEquals(30.0, result.wristRotationDegrees, 1e-6)
        assertTrue(result.wristClamped)
        // 位置优先：手只拧不拉时连杆方向不该动
        assertEquals(0.0, result.armConeDegrees, 1e-9)
    }

    @Test
    fun `手把腕球心拖到球心时保持上一帧连杆方向`() {
        val grab = grabAtRest()
        val previous = rotate(rest, perpendicularTo(rest), Math.toRadians(10.0))
        // 手的位置正好落在根部球心，且抓取偏移为 0 ⇒ W* = A
        val hand = TelescopeHandPose(root, DoubleQuat.IDENTITY)
        val result = TelescopeScreenGrab.solve(hand, grab, previousArmDirection = previous)

        assertEquals(10.0, result.armConeDegrees, 1e-6)
        assertEquals(previous.x, result.armDirection.x, 1e-9)
        assertEquals(previous.y, result.armDirection.y, 1e-9)
        assertEquals(previous.z, result.armDirection.z, 1e-9)
    }

    @Test
    fun `结果接口里没有可写的 position`() {
        val positionNamed = TelescopeScreenRotations::class.java.declaredFields.filter {
            it.name.contains("position", ignoreCase = true)
        }
        assertTrue("接口不应暴露位置：$positionNamed", positionNamed.isEmpty())
    }

    /** 在静止位抓取，手放在腕球心上、姿态为单位阵。 */
    private fun grabAtRest(): TelescopeScreenGrabOffset {
        val wrist = root + offsetRest
        return TelescopeScreenGrab.beginGrab(
            handPose = TelescopeHandPose(wrist, DoubleQuat.IDENTITY),
            wristCenterM = wrist,
            armRotation = DoubleQuat.IDENTITY,
            wristRotation = DoubleQuat.IDENTITY,
        )
    }

    private fun assertSameRotation(expected: DoubleQuat, actual: DoubleQuat) {
        val dot = expected.x * actual.x + expected.y * actual.y + expected.z * actual.z + expected.w * actual.w
        assertEquals(1.0, abs(dot), 1e-9)
    }

    private fun rotate(vector: DoubleVec3, axis: DoubleVec3, radians: Double): DoubleVec3 =
        DoubleQuat.fromAxisAngle(axis, radians).rotate(vector)

    private fun perpendicularTo(vector: DoubleVec3): DoubleVec3 {
        val unit = vector.normalized()
        val helper = if (abs(unit.x) < 0.9) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
        return DoubleVec3.cross(unit, helper).normalized()
    }

    private fun randomVector(random: Random, scale: Double): DoubleVec3 =
        DoubleVec3(
            (random.nextDouble() * 2.0 - 1.0) * scale,
            (random.nextDouble() * 2.0 - 1.0) * scale,
            (random.nextDouble() * 2.0 - 1.0) * scale,
        )

    private fun randomQuat(random: Random): DoubleQuat {
        while (true) {
            val q = DoubleQuat(
                random.nextDouble() * 2.0 - 1.0,
                random.nextDouble() * 2.0 - 1.0,
                random.nextDouble() * 2.0 - 1.0,
                random.nextDouble() * 2.0 - 1.0,
            )
            if (q.length() > 0.5) return q.normalized()
        }
    }
}
