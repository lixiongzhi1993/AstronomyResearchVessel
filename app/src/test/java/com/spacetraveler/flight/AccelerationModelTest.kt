package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier

/**
 * 加速度斜坡的积分精度单测（2026-11-01 新增）。
 *
 * ## 为什么需要它
 *
 * 这个模型要跨 **18 个数量级**：亚光速 2×10² km/s ↔ 星系团跃迁 3.4×10¹⁹ km/s。
 * 只要有一次把参数退回 `Float`，就会在 10²⁰ 量级上静默失效 —— 没有异常、
 * 没有 crash，只是"速度不动了"。
 *
 * 实测缺陷现场（模拟器，降档到亚光速、杆位回正中）：
 * 连续 25 s 速度恒为 `120066309113325290000.000 km/s`，一个数字没动。
 *
 * 注意：`Double` **不能**单独修好它 —— 该量级下 `Double` 的 ULP 是 16384 km/s，
 * 而亚光速档每帧只降约 115 km/s。根治靠 `FlightSession.rescaleSpeedToTier`
 * （降档那一帧把速度重标定到新档）。这里锁的是"重标定之后，精度足够让斜坡真的动"。
 */
class AccelerationModelTest {

    /** 亚光速档满行程加速度上限（km/s²）：上限 ÷ 斜坡时间。 */
    private val sublightAccelPerSecond =
        ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND / AccelerationModel.FULL_RAMP_SECONDS

    @Test
    fun `超大速度下亚光速步长连 Double 都吞掉（所以必须重标定档位）`() {
        // 这是本次缺陷最容易被误判的一点：以为"改成 Double 就好了"。
        // 事实是 Double 在 1.2e20 处的 ULP 是 16384 km/s，而亚光速档每帧只降 115 km/s。
        // 所以 rampToward 在这种"档位错配"状态下**必然原地不动**，
        // 根治只能靠 FlightSession.rescaleSpeedToTier（降档那一帧重标定）。
        val stuck = 1.2006630911332529e20
        val step = sublightAccelPerSecond * AccelerationModel.MAX_STEP_SECONDS
        assertTrue("前提：亚光速档的每帧步长必须远小于 Double 的 ULP", step < 16384.0)

        val next =
            AccelerationModel.rampToward(
                current = stuck,
                target = 0.0,
                controlFraction = 0.0,
                referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
            )
        assertEquals("Double 也吞掉这个步长 —— 不能指望精度修好它", stuck, next, 0.0)
    }

    @Test
    fun `速度落在本档量级内时 Double 能精确推进`() {
        // 重标定之后速度就落在这个量级（亚光速上限 200 km/s），斜坡必须逐帧真的在动
        val current = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND
        val next =
            AccelerationModel.rampToward(
                current = current,
                target = 0.0,
                controlFraction = 0.0,
                referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
            )
        val expectedStep = sublightAccelPerSecond * AccelerationModel.MAX_STEP_SECONDS
        assertTrue("本档量级内必须真的下降", next < current)
        assertEquals("一帧应当正好降掉「加速度 × dt」", expectedStep, current - next, expectedStep * 1e-9)
    }

    @Test
    fun `Float 表示不了本档量级以下的细步长（说明精度余量为什么重要）`() {
        // 亚光速量级（3e3）下 Float 的 ULP ≈ 2.4e-4，够用；
        // 但同一份代码要服务 1e20 量级，Float 的 ULP 会涨到 8.8e12。
        // 这就是必须用 Double 的理由：把余量放大 5.4e8 倍。
        val atClusterSpeed = 1.2006630911332529e20f
        val step = (sublightAccelPerSecond * AccelerationModel.MAX_STEP_SECONDS).toFloat()
        assertEquals("Float 在 1e20 量级下加步长等于没加", atClusterSpeed, atClusterSpeed + step)
        // Double 侧同样的加法至少能被表示（位数更细）
        assertTrue(atClusterSpeed.toDouble() + step.toDouble() >= atClusterSpeed.toDouble())
    }

    @Test
    fun `到达目标时精确返回目标值，不留渐近尾巴`() {
        val target = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND
        val almost = target - 1e-3
        val reached =
            AccelerationModel.rampToward(
                current = almost,
                target = target,
                controlFraction = 1.0,
                referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
            )
        assertEquals("最后一步必须精确落在目标上", target, reached, 0.0)
    }

    @Test
    fun `不给减速行程时默认满行程（按钮与旧调用路径）`() {
        // 同一帧、同样的 controlFraction=0，加速方向的步长会被行程压小；
        // 减速方向 **没给 brakeFraction** 时必须按满行程算，
        // 否则"按钮驱动 / 全停"这些路径会变成"永远停不下来"。
        val fastBrake =
            AccelerationModel.rampToward(
                current = 1000.0,
                target = 0.0,
                controlFraction = 0.0,
                referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
            )
        val expected = sublightAccelPerSecond * AccelerationModel.MAX_STEP_SECONDS
        assertEquals("减速步长必须是满行程", expected, 1000.0 - fastBrake, expected * 1e-9)
    }

    @Test
    fun `减速步长按杆拉回的行程等比缩小`() {
        // 负责人 2026-11-01：减速的加速度以油门距离远端的行程来计算，
        // 距离 0 速度区越近，减速的加速度越大。所以同样一帧，
        // 只拉回四分之一行程的减速度应该是满行程的四分之一。
        fun brakeStep(authority: Double): Double =
            1000.0 -
                AccelerationModel.rampToward(
                    current = 1000.0,
                    target = 0.0,
                    controlFraction = 0.0,
                    referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                    rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                    deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
                    brakeFraction = authority,
                )

        val full = brakeStep(1.0)
        val quarter = brakeStep(0.25)
        val expected = sublightAccelPerSecond * AccelerationModel.MAX_STEP_SECONDS
        assertEquals("满行程刹车", expected, full, expected * 1e-9)
        assertEquals("四分之一行程的减速度必须等比缩小", full * 0.25, quarter, full * 1e-9)
    }

    @Test
    fun `减速行程为 0 也不许把加速度变成 0`() {
        // 杆刚好停在越界档下沿时 brakeFraction 会是 0；直接乘进去会让速度冻在半路，
        // 看起来像卡死。所以有下限（BRAKE_AUTHORITY_MIN）。
        val braked =
            AccelerationModel.rampToward(
                current = 1000.0,
                target = 0.0,
                controlFraction = 0.0,
                referenceMagnitude = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                rampSeconds = AccelerationModel.FULL_RAMP_SECONDS_PRECISE,
                deltaSeconds = AccelerationModel.MAX_STEP_SECONDS_PRECISE,
                brakeFraction = 0.0,
            )
        assertTrue("减速行程为 0 时速度仍必须下降，实际 $braked", braked < 1000.0)
    }
}
