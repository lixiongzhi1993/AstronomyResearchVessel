package com.spacetraveler.tablet

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.math.PI

/**
 * 眼球注视射线的方向约定锁（BUG-0300 之后新增的标准输入链路）。
 *
 * 锁的是**一件事**：`EyePose.rotation` 是"局部 → 世界"，注视方向取局部 **−Z**。
 * 写反了（`.FORWARD = +Z`）在真机上表现为"看着前面，高亮跑到身后"，
 * 而画面里没有任何东西会报错 —— 这种错只能靠这条纯函数测试挡住。
 */
class EyeRaySourceTest {

    private val tolerance = 1e-4f

    @Test
    fun `单位四元数时注视方向是 Stage 正前方 -Z`() {
        val direction = eyeGazeDirection(FlightQuat(0f, 0f, 0f, 1f))
        assertVecEquals(Vec3(0f, 0f, -1f), direction)
    }

    @Test
    fun `绕 Y 轴左转四分之一圈时注视方向朝左 -X`() {
        // +90° 绕 +Y：局部 −Z 转到世界 −X（Stage 坐标右手系）
        val quarterTurn = FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2).toFloat())
        val direction = eyeGazeDirection(quarterTurn)
        assertVecEquals(Vec3(-1f, 0f, 0f), direction)
    }

    @Test
    fun `绕 X 轴抬头四分之一圈时注视方向朝上 +Y`() {
        // 抬头 = 绕 +X 正向转：−Z 转到 +Y
        val lookUp = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (PI / 2).toFloat())
        val direction = eyeGazeDirection(lookUp)
        assertVecEquals(Vec3(0f, 1f, 0f), direction)
    }

    @Test
    fun `注视方向永远不是零向量（跟着头动也不会退化）`() {
        // 覆盖半圈附近：这附近最容易在"轴角 → 四元数"上写出退化的 w≈0
        val yaw = FlightQuat.fromAxisAngle(Vec3.UP, PI.toFloat())
        assertNotEquals(Vec3.ZERO, eyeGazeDirection(yaw))
    }

    /** 逐分量比较（带容差），失败信息里给出实际值，省得重跑一次才知道差了谁。 */
    private fun assertVecEquals(expected: Vec3, actual: Vec3) {
        assertEquals("x: 期望 ${expected.x} 实际 ${actual.x}", expected.x, actual.x, tolerance)
        assertEquals("y: 期望 ${expected.y} 实际 ${actual.y}", expected.y, actual.y, tolerance)
        assertEquals("z: 期望 ${expected.z} 实际 ${actual.z}", expected.z, actual.z, tolerance)
    }
}
