package com.spacetraveler.cockpit

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 推杆满行程（米）：与 `CockpitThrottleMotion.TRAVEL_M` 同量级，用例不依赖它必须相等。 */
private const val LEVER_TEST_TRAVEL_M: Float = 0.070f

/** 真机出现过的装配根偏航（度）。 */
private const val DEVICE_YAW_DEGREES: Float = -145f

/**
 * 座舱即时抓握的**输入投影**口径锁（BUG-0328 根因 B）。
 *
 * ## 为什么这条用例存在
 *
 * 2026-12-09 真机：推杆方向相反（手往前推、杆位往后走），摇杆却正常。
 * 两件东西的代码是同一份，唯一差别是**部件被转过的角度**：
 * 推杆装配根被拧到 `yaw = −145°`、摇杆 `0°`。旧实现直接取世界分量
 * （`hand.z - start.z`），等价于 `Δ · 世界轴`，读数是真实前推量 × `cos(yaw)`
 * —— `cos(−145°) = −0.819`，符号翻转。摇杆 `cos(0°) = 1`，所以看起来没事。
 *
 * 这里锁三条：部件转过任意 yaw 后，**前推仍然是加速 / 拉向自己仍然是抬头 / 右移仍然是右转**。
 */
class GrabLeverAxisTest {

    /** 造一个绕 +Y 的偏航（局部 → 世界）。 */
    private fun yawOf(degrees: Float): FlightQuat =
        FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat())

    @Test
    fun `推杆转过 145 度后前推仍然是加速`() {
        val root = yawOf(DEVICE_YAW_DEGREES)
        val start = Vec3(-0.09f, 0.89f, -0.36f)
        // 手沿**部件局部 −Z** 前推 1 cm：换算成世界位移必须经过同一份姿态
        val worldDelta = root.rotate(Vec3(0f, 0f, -0.01f))
        val lever =
            GrabLeverAxis.throttleLever(
                startLever = 0.5f,
                startHandM = start,
                handM = start + worldDelta,
                rootRotation = root,
                travelM = LEVER_TEST_TRAVEL_M,
            )
        assertTrue("前推 1 cm 必须让杆位增加（旧实现 −0.82 cm 会减小）", lever > 0.5f)
        assertEquals(0.5f + 0.01f / LEVER_TEST_TRAVEL_M, lever, 1e-5f)
    }

    @Test
    fun `推杆未转身时口径不变`() {
        val start = Vec3(0f, 1f, 0f)
        val lever =
            GrabLeverAxis.throttleLever(
                startLever = 0.2f,
                startHandM = start,
                handM = start + Vec3(0f, 0f, -LEVER_TEST_TRAVEL_M),
                rootRotation = FlightQuat.IDENTITY,
                travelM = LEVER_TEST_TRAVEL_M,
            )
        assertEquals("满行程前推 = 杆位 +1", 1f, lever, 1e-5f)
    }

    @Test
    fun `摇杆转过 145 度后拉向自己仍然是抬头`() {
        val root = yawOf(DEVICE_YAW_DEGREES)
        val zero = Vec3(-0.09f, 0.19f, -0.36f)
        // 局部 +Z 是"朝玩家"，沿它移动 1 cm
        val worldDelta = root.rotate(Vec3(0f, 0f, 0.01f))
        val axes =
            GrabLeverAxis.stickAxes(
                zeroM = zero,
                handM = zero + worldDelta,
                rootRotation = root,
                travelM = 0.1f,
            )
        assertTrue("拉向自己在任何 yaw 下都必须是抬头（旧实现会翻符号）", axes.pitch > 0f)
        assertEquals("横向没有位移时偏航必须为 0", 0f, axes.yaw, 1e-5f)
        // 1 cm / 0.1 m = 0.1；过 3% 死区后重标定 = (0.1 − 0.03) / 0.97
        assertEquals(0.072_164_95f, axes.pitch, 1e-5f)
    }

    @Test
    fun `摇杆右移在任意 yaw 下都是右偏航`() {
        val root = yawOf(DEVICE_YAW_DEGREES)
        val zero = Vec3(-0.09f, 0.19f, -0.36f)
        val worldDelta = root.rotate(Vec3(0.01f, 0f, 0f))
        val axes =
            GrabLeverAxis.stickAxes(
                zeroM = zero,
                handM = zero + worldDelta,
                rootRotation = root,
                travelM = 0.1f,
            )
        assertTrue("手向部件右侧移动 = 右偏航", axes.yaw > 0f)
        assertEquals(0.072_164_95f, axes.yaw, 1e-5f)
    }

    @Test
    fun `抓住不动不给输入（零点是抓住那一刻的手位）`() {
        // 手抓在握把侧面上（离杆轴 3 cm）—— 旧实现（锚点为零）会给出 0.48 的常驻杆位
        val hand = Vec3(0.03f, 0.19f, 0f)
        val axes = GrabLeverAxis.stickAxes(hand, hand, FlightQuat.IDENTITY, 0.062f)
        assertEquals("抓住不动时俯仰必须是 0", 0f, axes.pitch, 0f)
        assertEquals("抓住不动时偏航必须是 0", 0f, axes.yaw, 0f)
    }

    @Test
    fun `死区内的手抖不给输入`() {
        // 0.5 mm / 62 mm ≈ 0.8% < 3% 死区
        val zero = Vec3.ZERO
        val axes = GrabLeverAxis.stickAxes(zero, Vec3(0f, 0f, 0.0005f), FlightQuat.IDENTITY, 0.062f)
        assertEquals(0f, axes.pitch, 0f)
        assertEquals(0f, axes.yaw, 0f)
    }

    @Test
    fun `满行程仍然是一（死区外重标定）`() {
        val axes = GrabLeverAxis.stickAxes(Vec3.ZERO, Vec3(0f, 0f, 0.062f), FlightQuat.IDENTITY, 0.062f)
        assertEquals("推到底仍然是满舵（没有因为死区损失行程）", 1f, axes.pitch, 1e-5f)
        assertEquals(0f, axes.yaw, 1e-5f)
    }

    @Test
    fun `行程为零时不给输入`() {
        val axes = GrabLeverAxis.stickAxes(Vec3.ZERO, Vec3(0.1f, 0f, 0f), FlightQuat.IDENTITY, 0f)
        assertEquals(0f, axes.pitch, 0f)
        assertEquals(0f, axes.yaw, 0f)
    }
}
