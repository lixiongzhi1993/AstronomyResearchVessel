package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 自动朝向的启停判据与两轴命令（`throttle-tiers-and-warp.md` §6.3.1）。
 *
 * 四条判据：
 *
 * 1. **五个条件齐备才接管**：缺任一（无锁定 / 杆不在越界 / 已是跃迁档 / 时间线已启动 /
 *    姿态被地表流程占用）都必须交回玩家；
 * 2. **轴位符号对**：目标在右给正偏航、目标在上给正俯仰；正在背离目标时先给反向轴刹车；
 * 3. **不超过斜坡**：单帧角速度变化不超过 `a·dt`，任何轴位都被夹在 `±1`；
 * 4. **退化输入不转**：零向量 / NaN dt 一律返回 [AutoFacingCommand.NONE]。
 */
class AutoFacingGuidanceTest {

    /** 60 fps。 */
    private val dt = 1.0 / 60.0

    private val yawCap = FlightDynamics.YAW_RATE_RAD_PER_SECOND.toDouble()

    /** 目标在船体局部 +X（右）。 */
    private val bearingRight = Vec3(1f, 0f, 0f)

    /** 目标在船体局部 −Z（正前）。 */
    private val bearingAhead = Vec3(0f, 0f, -1f)

    private fun active(
        hasLockedTarget: Boolean = true,
        targetIsCelestial: Boolean = false,
        leverInOverdrive: Boolean = true,
        tierIsJump: Boolean = false,
        warpOwnsAttitude: Boolean = false,
        attitudeOwnedExternally: Boolean = false,
    ): Boolean =
        AutoFacingGuidance.isActive(
            hasLockedTarget = hasLockedTarget,
            targetIsCelestial = targetIsCelestial,
            leverInOverdrive = leverInOverdrive,
            tierIsJump = tierIsJump,
            warpOwnsAttitude = warpOwnsAttitude,
            attitudeOwnedExternally = attitudeOwnedExternally,
        )

    @Test
    fun `六个条件齐备才接管姿态`() {
        assertTrue("条件齐备时必须接管", active())
        assertFalse("没有锁定目标不接管", active(hasLockedTarget = false))
        assertFalse("锁定星体（不可跃迁）不接管", active(targetIsCelestial = true))
        assertFalse("杆不在越界档不接管（松杆 = 取消）", active(leverInOverdrive = false))
        assertFalse("已是跃迁档不接管（交给跃迁时间线）", active(tierIsJump = true))
        assertFalse("时间线已启动不接管（避免与 slerp 抢姿态）", active(warpOwnsAttitude = true))
        assertFalse("姿态被地表流程占用时不接管", active(attitudeOwnedExternally = true))
    }

    @Test
    fun `目标在正前方直接锁定`() {
        val command = AutoFacingGuidance.command(bearingAhead, 0f, 0f, dt)
        assertEquals(0f, command.yawAxis, 0f)
        assertEquals(0f, command.pitchAxis, 0f)
        assertTrue("正前方必须判为已对准", command.isAligned)
    }

    @Test
    fun `目标在右侧第一帧给正偏航轴且不超过斜坡`() {
        val command = AutoFacingGuidance.command(bearingRight, 0f, 0f, dt)
        assertTrue("右转轴位必须为正", command.yawAxis > 0f)
        assertEquals("只有偏航轴在动", 0f, command.pitchAxis, 0f)
        assertEquals(TurnSegment.ACCELERATE, command.yawSegment)
        // 单帧角速度变化不超过 a·dt ⇒ 轴位不超过 a·dt / 上限
        val maxAxis = AutoFacingTurn.rampAccelerationRadPerSecondSquared * dt / yawCap
        assertTrue(
            "第一帧轴位必须落在斜坡内（实际 ${command.yawAxis}，上限 $maxAxis）",
            command.yawAxis <= maxAxis + 1e-6,
        )
    }

    @Test
    fun `目标在左侧给负偏航轴`() {
        val command = AutoFacingGuidance.command(Vec3(-1f, 0f, 0f), 0f, 0f, dt)
        assertTrue("左转轴位必须为负", command.yawAxis < 0f)
    }

    @Test
    fun `目标在正上方只给正俯仰轴`() {
        val command = AutoFacingGuidance.command(Vec3(0f, 1f, 0f), 0f, 0f, dt)
        assertEquals("竖直目标没有偏航分量", 0f, command.yawAxis, 0f)
        assertTrue("抬头轴位必须为正", command.pitchAxis > 0f)
        assertEquals(TurnSegment.ACCELERATE, command.pitchSegment)
    }

    @Test
    fun `正在左转但目标在右时先给反向轴刹车`() {
        // 实际偏航角速度 +0.3 = 正在左转；目标在右 ⇒ 先朝 0 刹，轴位必须先为负
        val command = AutoFacingGuidance.command(bearingRight, 0.3f, 0f, dt)
        assertTrue("必须先刹车（轴位为负），实际 ${command.yawAxis}", command.yawAxis < 0f)
        assertEquals(TurnSegment.ACCELERATE, command.yawSegment)
    }

    @Test
    fun `正在抬头但目标在下方时先给负俯仰轴`() {
        val command = AutoFacingGuidance.command(Vec3(0f, -1f, 0f), 0f, 0.2f, dt)
        assertTrue("必须先低头刹车，实际 ${command.pitchAxis}", command.pitchAxis < 0f)
    }

    @Test
    fun `轴位永远被夹在正负一以内`() {
        var yawRate = 0f
        var pitchRate = 0f
        repeat(240) {
            val command =
                AutoFacingGuidance.command(
                    bearingLocal = Vec3(1f, -1f, 0f),
                    yawRateRadPerSecond = yawRate,
                    pitchRateRadPerSecond = pitchRate,
                    deltaSeconds = dt,
                )
            assertTrue("偏航轴位越界：${command.yawAxis}", abs(command.yawAxis) <= 1f)
            assertTrue("俯仰轴位越界：${command.pitchAxis}", abs(command.pitchAxis) <= 1f)
            // 把轴位当成"下一帧实际角速度的比例"喂回去，逼近剖面自洽（只验有界）
            yawRate = -command.yawAxis * yawCap.toFloat()
            pitchRate = command.pitchAxis * FlightDynamics.PITCH_RATE_RAD_PER_SECOND
        }
    }

    @Test
    fun `退化方向与非法dt一律不转`() {
        val cases =
            listOf(
                AutoFacingGuidance.command(Vec3.ZERO, 0f, 0f, dt),
                AutoFacingGuidance.command(bearingRight, 0f, 0f, 0.0),
                AutoFacingGuidance.command(bearingRight, 0f, 0f, Double.NaN),
                AutoFacingGuidance.command(bearingRight, Float.NaN, 0f, dt),
            )
        for (command in cases) {
            assertEquals(AutoFacingCommand.NONE, command)
        }
    }
}
