package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.closeTo

/**
 * 飞行动力学的单测：**不需要模拟器**。
 *
 * 这正是 `flight/` 只用纯 Kotlin 的价值 —— 姿态积分、响应整形、速度上限全部能用
 * 固定 dt 复现。模拟器只用于最后验证"画面跟上没有"。
 */
class FlightDynamicsTest {

    /** 单步推进 1 秒（以 60 fps 细分，模拟真实帧率）。 */
    private fun run(
        state: FlightState,
        input: FlightInput,
        seconds: Float,
        stepsPerSecond: Int = 60,
    ): FlightState {
        var current = state
        val steps = (seconds * stepsPerSecond).toInt()
        val dt = 1f / stepsPerSecond
        repeat(steps) { current = FlightDynamics.step(current, input, dt) }
        return current
    }

    @Test
    fun `初始姿态的船头是 -Z`() {
        val heading = FlightState().headingDirection()
        assertEquals(0f, heading.x, 1e-5f)
        assertEquals(0f, heading.y, 1e-5f)
        assertEquals(-1f, heading.z, 1e-5f)
    }

    @Test
    fun `四元数绕 Y 轴正转 90 度把船头转成 -X`() {
        val quaternion = FlightQuat.fromAxisAngle(Vec3.UP, (Math.PI / 2).toFloat())
        val heading = quaternion.rotate(Vec3.FORWARD)
        assertEquals(-1f, heading.x, 1e-4f)
        assertEquals(0f, heading.z, 1e-4f)
    }

    @Test
    fun `四元数保持长度并且乘法是局部旋转`() {
        val quaternion = FlightQuat.fromLocalEuler(0.3f, -0.2f, 0.1f)
        assertEquals(1f, quaternion.length(), 1e-5f)
        // 连续两次小角度旋转 ≈ 一次大角度旋转（同一个轴、可交换）
        val yaw = FlightQuat.fromAxisAngle(Vec3.UP, 0.2f)
        val twice = (yaw * yaw).rotate(Vec3.FORWARD)
        val single = FlightQuat.fromAxisAngle(Vec3.UP, 0.4f).rotate(Vec3.FORWARD)
        assertEquals(single.x, twice.x, 1e-5f)
        assertEquals(single.z, twice.z, 1e-5f)
    }

    @Test
    fun `右转把船头转向 +X`() {
        val after = run(FlightState(), FlightInput(yaw = 1f), seconds = 1f)
        assertTrue("船头应偏向右舷（+X），实际 ${after.headingDirection()}", after.headingDirection().x > 0.1f)
        assertTrue("偏航角速度应为负（绕 +Y 反转）", after.yawRateRadPerSecond < 0f)
    }

    @Test
    fun `左转把船头转向 -X`() {
        val after = run(FlightState(), FlightInput(yaw = -1f), seconds = 1f)
        assertTrue(after.headingDirection().x < -0.1f)
    }

    @Test
    fun `抬头把船头抬向 +Y`() {
        val after = run(FlightState(), FlightInput(pitch = 1f), seconds = 1f)
        assertTrue("抬头后 heading.y 应为正，实际 ${after.headingDirection()}", after.headingDirection().y > 0.1f)
    }

    @Test
    fun `右翻滚让右舷下沉`() {
        val after = run(FlightState(), FlightInput(roll = 1f), seconds = 1f)
        // 右翻滚 = 绕船头（−Z）顺时针：世界向上的单位向量会往 +X 侧倾
        assertTrue("up.x 应为正，实际 ${after.upDirection()}", after.upDirection().x > 0.1f)
    }

    @Test
    fun `前进会让速度趋于巡航值并沿船头位移`() {
        val after = run(FlightState(throttle = 1f), FlightInput(longitudinal = 1f), seconds = 6f)
        assertEquals(
            FlightDynamics.CRUISE_SPEED_KM_PER_SECOND.toDouble(),
            after.velocity.forwardKmPerSecond,
            (FlightDynamics.CRUISE_SPEED_KM_PER_SECOND * 0.02f).toDouble(),
        )
        // 沿 −Z 前进：z 应为负，x/y 保持 0
        assertTrue(after.positionMeters.z < 0f)
        assertEquals(0f, after.positionMeters.x, 1e-3f)
        assertEquals(0f, after.positionMeters.y, 1e-3f)
    }

    @Test
    fun `标定物给的姿态决定飞行方向（方位 90 度 = 位移沿世界 +X）`() {
        // 标定物（飞船锚点）只写姿态：`nav anchor rot 90 0 0` 走的正是这个函数。
        // 这里锁的是"姿态一变，位移方向跟着变"—— 也就是"锚点方位决定飞行方向"。
        val attitude =
            com.spacetraveler.navsphere.NavSphereGeometry.attitudeFromEulerDegrees(
                azimuthDegrees = 90f,
                pitchDegrees = 0f,
                rollDegrees = 0f,
            )
        val after =
            run(
                FlightState(throttle = 1f).withShipAttitude(attitude),
                FlightInput(longitudinal = 1f),
                seconds = 6f,
            )
        assertTrue("方位 +90° 应让位移落在 +X，实际 ${after.positionMeters}", after.positionMeters.x > 0.1f)
        assertTrue(
            "转了 90° 之后 −Z 方向不该再有明显位移，实际 ${after.positionMeters}",
            abs(after.positionMeters.z) < after.positionMeters.x * 0.05f,
        )
    }

    @Test
    fun `后退是负的前向速度`() {
        val after = run(FlightState(), FlightInput(longitudinal = -1f), seconds = 3f)
        assertTrue(after.velocity.forwardKmPerSecond < -1f)
        assertTrue(after.positionMeters.z > 0f)
    }

    @Test
    fun `平移速度是巡航速度的比例`() {
        val after = run(FlightState(), FlightInput(strafeRight = 1f), seconds = 8f)
        val expected = (FlightDynamics.CRUISE_SPEED_KM_PER_SECOND * FlightDynamics.STRAFE_SPEED_RATIO).toDouble()
        assertEquals(expected, after.velocity.strafeRightKmPerSecond, expected * 0.02)
        assertTrue("右移应让世界坐标 +X 增加", after.positionMeters.x > 0f)
    }

    @Test
    fun `上平移是沿船体上方而不是世界上方`() {
        // 抬头 90°：船头 (−Z) 抬到 +Y，船体上方 (+Y) 随之转到世界 +Z
        // （右手系绕 +X 正转；`headingDirection` 的 −Z 与 `upDirection` 的 +Y 同源）。
        // 2026-12-09 俯仰上限降到 0.233 rad/s（原 0.35 的 2/3），斜坡后约 0.18 s 到位，
        // 90° 要 6.8 s。原来的 10 s 会转过 190°+（那时上方正好折回 −Z），
        // 断言靠"转过头"才成立 —— 现在直接把判据落在实测的 `upDirection` 上。
        val pitched = run(FlightState(), FlightInput(pitch = 1f), seconds = 6.8f)
        assertTrue(
            "抬头 90° 后上方应接近世界 +Z，实际 ${pitched.upDirection()}",
            pitched.upDirection().z > 0.9f,
        )
        val after = run(pitched, FlightInput(strafeUp = 1f), seconds = 6f)
        assertTrue("速度应是正的船体上分量", after.velocity.strafeUpKmPerSecond > 1f)
        val displacement = after.positionMeters - pitched.positionMeters
        assertTrue("位移应沿船体上方（抬头后接近世界 +Z），实际 $displacement", displacement.z > 0f)
        assertTrue(
            "世界竖直分量应远小于水平分量，否则就成了沿世界上方横移，实际 $displacement",
            abs(displacement.y) < displacement.z * 0.1f,
        )
    }

    @Test
    fun `全停之后速度衰减到零`() {
        val moving = run(FlightState(), FlightInput(longitudinal = 1f), seconds = 4f)
        val stopped = run(moving, FlightInput.NONE, seconds = 5f)
        assertTrue("速度应衰减到接近 0，实际 ${stopped.velocity.magnitude()}", stopped.velocity.magnitude() < 0.5f)
    }

    @Test
    fun `油门为零时推不动`() {
        val after = run(FlightState(throttle = 0f), FlightInput(longitudinal = 1f, throttle = 0f), seconds = 3f)
        assertEquals(0f, after.velocity.magnitude(), 1e-4f)
    }

    @Test
    fun `单帧 dt 过大被截断`() {
        val after = FlightDynamics.step(FlightState(), FlightInput(longitudinal = 1f), deltaSeconds = 5f)
        val reference =
            FlightDynamics.step(
                FlightState(),
                FlightInput(longitudinal = 1f),
                deltaSeconds = FlightDynamics.MAX_STEP_SECONDS,
            )
        assertEquals(reference.velocity.forwardKmPerSecond, after.velocity.forwardKmPerSecond, 1e-5)
    }

    @Test
    fun `姿态在多次小步与一次大步之间近似一致`() {
        val input = FlightInput(yaw = 1f, pitch = 0.4f)
        val fine = run(FlightState(), input, seconds = 1f, stepsPerSecond = 120)
        val coarse = run(FlightState(), input, seconds = 1f, stepsPerSecond = 20)
        val angle = Vec3.dot(fine.headingDirection(), coarse.headingDirection())
        assertTrue("两种步长的最终朝向应接近（点积 $angle）", angle > 0.99f)
    }

    @Test
    fun `加速是线性斜坡且到达目标后不再爬升`() {
        // 旧实现是渐近收敛（永远差一点）；新实现要求**精确停在目标**
        val target = 100f
        var state = FlightState()
        var elapsed = 0f
        val dt = 1f / 120f
        val input = FlightInput(targetForwardSpeedKmPerSecond = target, forwardAccelerationFraction = 1f)
        while (elapsed < 6f) {
            state = FlightDynamics.step(state, input, dt)
            elapsed += dt
        }
        assertEquals("满行程 6 s 后必须精确到目标", target.toDouble(), state.velocity.forwardKmPerSecond, 1e-3)
    }

    @Test
    fun `杆行程越浅加速度越小`() {
        val dt = 0.1f
        val shallow =
            FlightDynamics.step(
                FlightState(),
                FlightInput(targetForwardSpeedKmPerSecond = 50f, forwardAccelerationFraction = 0.5f),
                dt,
            )
        val deep =
            FlightDynamics.step(
                FlightState(),
                FlightInput(targetForwardSpeedKmPerSecond = 50f, forwardAccelerationFraction = 1f),
                dt,
            )
        assertTrue(
            "满行程应当明显快于半行程：${deep.velocity.forwardKmPerSecond} vs ${shallow.velocity.forwardKmPerSecond}",
            deep.velocity.forwardKmPerSecond > shallow.velocity.forwardKmPerSecond * 1.5f,
        )
    }

    @Test
    fun `松手（目标为零）用满行程刹车`() {
        val moving = FlightState(velocity = FlightVelocity(forwardKmPerSecond = 100.0))
        var state = moving
        val dt = 1f / 60f
        repeat(60) { state = FlightDynamics.step(state, FlightInput(targetForwardSpeedKmPerSecond = 0f), dt) }
        assertTrue(
            "1 s 内应当明显减速（满行程刹车，参照量程 100 km/s ÷ 2.6 s），实际 ${state.velocity.forwardKmPerSecond}",
            state.velocity.forwardKmPerSecond < 70f,
        )
        repeat(300) { state = FlightDynamics.step(state, FlightInput(targetForwardSpeedKmPerSecond = 0f), dt) }
        assertEquals("刹车必须真的到 0，而不是渐近逼近", 0.0, state.velocity.forwardKmPerSecond, 1e-3)
    }

    @Test
    fun `转向也是加速度形式而不是瞬间跟上`() {
        val after20ms =
            FlightDynamics.step(FlightState(), FlightInput(yaw = 1f), 0.02f)
        val fullRate = FlightDynamics.YAW_RATE_RAD_PER_SECOND
        assertTrue(
            "一帧之内不该到达满角速度（否则又变回跟手）：${after20ms.yawRateRadPerSecond}",
            kotlin.math.abs(after20ms.yawRateRadPerSecond) < fullRate * 0.2f,
        )
        val settled = run(FlightState(), FlightInput(yaw = 1f), seconds = 2f)
        assertEquals(
            "满行程 2 s 后应当到满角速度",
            fullRate,
            kotlin.math.abs(settled.yawRateRadPerSecond),
            1e-2f,
        )
    }

    @Test
    fun `aligning 把起始方向转到目标方向`() {
        val from = Vec3(0.3f, -0.5f, 0.8f).normalized()
        val to = Vec3.FORWARD
        val rotated = FlightQuat.aligning(from, to).rotate(from)
        assertEquals(to.x, rotated.x, 1e-4f)
        assertEquals(to.y, rotated.y, 1e-4f)
        assertEquals(to.z, rotated.z, 1e-4f)
    }

    @Test
    fun `aligning 处理反向与同向的退化情形`() {
        val opposite = FlightQuat.aligning(Vec3.FORWARD, Vec3(0f, 0f, 1f)).rotate(Vec3.FORWARD)
        assertEquals(1f, opposite.z, 1e-4f)
        assertEquals(0f, opposite.x, 1e-4f)

        val same = FlightQuat.aligning(Vec3.FORWARD, Vec3.FORWARD)
        assertEquals(1f, same.w, 1e-5f)
    }

    @Test
    fun `facing 让船头对上给定方向`() {
        val target = Vec3(1f, 0.2f, -0.4f).normalized()
        val heading = FlightQuat.facing(target).rotate(Vec3.FORWARD)
        assertEquals(target.x, heading.x, 1e-4f)
        assertEquals(target.y, heading.y, 1e-4f)
        assertEquals(target.z, heading.z, 1e-4f)
    }

    @Test
    fun `输入状态把正反操作互相抵消并把模拟轴夹紧`() {
        val input = FlightInputState()
        input.press(FlightOperation.FORWARD)
        input.press(FlightOperation.BACKWARD)
        assertEquals(0f, input.snapshot().longitudinal, 1e-5f)

        input.setAxis(FlightAxis.PITCH, 5f)
        assertEquals(1f, input.snapshot().pitch, 1e-5f)

        input.setAxis(FlightAxis.PITCH, 0.5f)
        input.press(FlightOperation.PITCH_UP)
        assertEquals(1f, input.snapshot().pitch, 1e-5f)
    }

    @Test
    fun `全停清掉输入但不改油门`() {
        val input = FlightInputState()
        input.press(FlightOperation.FORWARD)
        input.setThrottle(0.4f)

        input.press(FlightOperation.STOP)

        assertEquals(0f, input.snapshot().longitudinal, 1e-5f)
        assertEquals(0.4f, input.snapshot().throttle, 1e-5f)
    }

    @Test
    fun `松开操作后输入归零`() {
        val input = FlightInputState()
        input.press(FlightOperation.YAW_LEFT)
        assertEquals(-1f, input.snapshot().yaw, 1e-5f)
        input.release(FlightOperation.YAW_LEFT)
        assertEquals(0f, input.snapshot().yaw, 1e-5f)
    }

    @Test
    fun `会话按显式 dt 推进并能复位位置`() {
        val session = FlightSession()
        session.press(FlightOperation.FORWARD)
        session.advanceBy(1f)
        assertTrue(session.state.value.velocity.forwardKmPerSecond > 1f)

        session.resetPosition()
        assertEquals(0f, session.state.value.positionMeters.length(), 1e-6f)
        assertEquals(0f, session.state.value.velocity.magnitude(), 1e-6f)
    }

    @Test
    fun `静止判定在低速时成立`() {
        val state = FlightState(velocity = FlightVelocity(forwardKmPerSecond = 0.01))
        assertTrue(state.isStationary())
    }

    @Test
    fun `满行程 2 秒的偏航转角落在设计区间内`() {
        // BUG-0037 的判据：负责人报告"转向过快"，先量满行程 2 s 的实际转角。
        // 2026-12-09 用户再次要求"转向速度上限变 2/3"（0.44 → 0.293 rad/s），
        // 同一量程下 2 s 转角随之降到原来的约 2/3：[0.70, 0.82] → [0.545, 0.566]。
        // 这条同时是手感回归锁：斜坡模型或三轴上限一变，2 s 转角就会漂出这个区间。
        val after = run(FlightState(), FlightInput(yaw = 1f), seconds = 2f)
        val angle = 2f * kotlin.math.acos(abs(after.shipAttitude.w).coerceIn(-1f, 1f))
        println("TURN-MEASURE 满行程 2 s 转角 = $angle rad（约 ${Math.toDegrees(angle.toDouble())}°）")
        assertTrue(
            "满行程 2 s 转角应在 [0.545, 0.566] rad，实际 $angle rad —— 超出这个区间才说明常数该改",
            angle in 0.545f..0.566f,
        )
    }

    @Test
    fun `姿态四元数在长时间积分后仍是单位长度且满足 R 等于 Delta 乘 A 的逆`() {
        var state = FlightState()
        repeat(3600) { // 60 s @ 60 fps
            state = FlightDynamics.step(state, FlightInput(yaw = 1f, pitch = 0.3f, roll = -0.2f), 1f / 60f)
        }
        assertEquals("Δ 必须是单位四元数", 1f, state.modelAttitude.length(), 1e-3f)
        assertEquals("R 必须是单位四元数", 1f, state.skyRotation.length(), 1e-3f)
        assertEquals("A = R⁻¹Δ 也必须是单位四元数", 1f, state.shipAttitude.length(), 1e-3f)
        assertTrue(abs(Vec3.dot(state.headingDirection(), state.headingDirection()) - 1f) < 1e-3f)
        // 不变式 I1（ADR-0015 §2.4）：R 必须恒等于 Δ · A⁻¹，否则"另一份姿态"就和它脱钩了
        val expected = state.modelAttitude * state.shipAttitude.conjugate()
        assertTrue(
            "R 与 Δ·A⁻¹ 必须逐分量一致，实际 R=${state.skyRotation} expected=$expected",
            state.skyRotation.closeTo(expected, 1e-4f),
        )
    }
}
