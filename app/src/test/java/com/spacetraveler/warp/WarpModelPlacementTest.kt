package com.spacetraveler.warp

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跃迁演出的模型摆位方向：天球方向必须过 `R`、船尾必须是机头反向。
 *
 * 这两条对应 BUG-0113 的两个成因，任一条退回旧写法都会让模型落到窗户之外
 * （最坏在玩家身后，看起来是"星系从后方飞过、越飞越小"）。
 */
class WarpModelPlacementTest {

    /** 绕 Y 轴转 90°：把天球 −Z 转到 Stage +X 之类的整轴映射，断言不依赖浮点容差。 */
    private val yawQuarterTurn = FlightQuat.fromAxisAngle(Vec3.UP, (Math.PI / 2.0).toFloat())

    @Test
    fun `姿态为单位阵时逼近方向等于天球方向`() {
        val sky = Vec3(0f, 0f, -1f)
        val placed = WarpModelPlacement.approachStageDirection(sky, FlightQuat.IDENTITY)
        assertEquals(0f, placed.x, TOLERANCE)
        assertEquals(0f, placed.y, TOLERANCE)
        assertEquals(-1f, placed.z, TOLERANCE)
    }

    @Test
    fun `船头转过 90 度后同一份天球方向必须落到不同方位`() {
        // 天球方向固定不动（宇宙不随船转），Stage 里的落点必须跟着姿态转 ——
        // 这就是旧实现漏掉的那一步：漏了以后两次结果相同，模型"钉"在窗外的某一处
        val sky = Vec3(0f, 0f, -1f)
        val withoutRotation = WarpModelPlacement.approachStageDirection(sky, FlightQuat.IDENTITY)
        val withRotation = WarpModelPlacement.approachStageDirection(sky, yawQuarterTurn)
        assertNotEquals(
            "乘 R 之后必须与不乘时不同（否则等于没换算）",
            describe(withoutRotation),
            describe(withRotation),
        )
        // 绕 +Y 转 90° 把 −Z 送到 −X（右手系：x' = x·cosθ + z·sinθ）
        assertEquals(-1f, withRotation.x, TOLERANCE)
        assertEquals(0f, withRotation.y, TOLERANCE)
        assertEquals(0f, withRotation.z, TOLERANCE)
    }

    @Test
    fun `结果始终是单位向量`() {
        val placed =
            WarpModelPlacement.approachStageDirection(Vec3(3f, 4f, 0f), yawQuarterTurn)
        assertEquals(1f, sqrtLength(placed), 1e-4f)
    }

    @Test
    fun `零向量方向退回零向量而不产生 NaN`() {
        val placed = WarpModelPlacement.approachStageDirection(Vec3.ZERO, yawQuarterTurn)
        assertEquals(0f, sqrtLength(placed), TOLERANCE)
    }

    @Test
    fun `单位姿态的船尾就是 Stage 正后方`() {
        // 机头是 −Z，所以船尾是 +Z；这条锁住"疾驰离别把星系甩在身后"的符号
        val rear = WarpModelPlacement.shearRearStageDirection(FlightQuat.IDENTITY)
        assertEquals(0f, rear.x, TOLERANCE)
        assertEquals(0f, rear.y, TOLERANCE)
        assertEquals(1f, rear.z, TOLERANCE)
    }

    @Test
    fun `船头转向后船尾与机头始终反向`() {
        val attitude = FlightQuat.fromAxisAngle(Vec3.UP, 0.7f)
        val nose = attitude.rotate(Vec3.FORWARD)
        val rear = WarpModelPlacement.shearRearStageDirection(attitude)
        assertEquals(-1f, dot(nose, rear), 1e-4f)
        assertTrue("船尾不能退化成零向量", sqrtLength(rear) > 0.5f)
    }

    private fun describe(vector: Vec3): String =
        "%.4f/%.4f/%.4f".format(vector.x, vector.y, vector.z)

    private fun sqrtLength(vector: Vec3): Float =
        kotlin.math.sqrt(vector.x * vector.x + vector.y * vector.y + vector.z * vector.z)

    private fun dot(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

    private companion object {
        /** 单精度四元数旋转的容差：一次旋转的误差在 1e-6 量级。 */
        const val TOLERANCE = 1e-4f
    }
}
