package com.spacetraveler.flight

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动朝向的**接线**（`FlightSession.applyAutoFacing`）：触发、闸住玩家姿态、取消、让位。
 *
 * 剖面本身的回归锁在 [AutoFacingTurnTest]、轴位映射在 [AutoFacingGuidanceTest]；
 * 这里只验"会话里真的接管了、真的闸住了、真的交回去了"——这三条错了在单测里
 * 发现不了，只能表现为"推杆没反应"或"推杆后还在跟摇杆打架"。
 */
class FlightSessionAutoFacingTest {

    /** 模拟 60 fps 的一帧。 */
    private val frame = 1f / 60f

    /** 偏 [degrees] 度的星系团目标（绕 +Y 正转 = 向左）。 */
    private fun sideTarget(degrees: Float = 30f): WarpTarget =
        WarpTarget(
            id = "cluster:side",
            name = "偏 ${degrees}° 团",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction =
                FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat())
                    .rotate(Vec3(0f, 0f, -1f)),
            distanceLightYears = 1.0e8,
        )

    /** 建会话并手动锁上侧面目标（推杆之前状态必须是 IDLE，否则锁不上）。 */
    private fun sessionWithSideTarget(): Pair<FlightSession, WarpTarget> {
        val target = sideTarget()
        val session = FlightSession(targeting = WarpTargeting(listOf(target)), initialLocation = WarpLocation())
        session.advanceBy(frame)
        assertTrue("前提：手动锁定必须成功（相位 ${session.warp.phase}）", session.lockTarget(target))
        return session to target
    }

    @Test
    fun `推越界档锁定目标后船头自动转向目标`() {
        val (session, target) = sessionWithSideTarget()
        val before = session.state.value.alignmentWith(target.direction)
        session.setThrottleLever(1f)
        var sawActive = false
        repeat(30) {
            session.advanceBy(frame)
            if (session.autoFacingActive) sawActive = true
        }
        assertTrue("推越界档后必须由自动朝向接管姿态", sawActive)
        val after = session.state.value.alignmentWith(target.direction)
        assertTrue("船头必须更接近目标（$before → $after）", after > before + 0.001f)
    }

    @Test
    fun `自动朝向期间玩家偏航输入被闸住`() {
        val (gated, target) = sessionWithSideTarget()
        val (control, _) = sessionWithSideTarget()
        gated.setThrottleLever(1f)
        control.setThrottleLever(1f)
        repeat(24) {
            // 玩家一直往右压杆：若不闸住，两个会话的船头会分岔
            gated.setAxis(FlightAxis.YAW, 1f)
            gated.advanceBy(frame)
            control.advanceBy(frame)
        }
        assertTrue("前提：自动朝向在接管", gated.autoFacingActive)
        assertEquals(
            "闸住时玩家杆位不能改变船头（偏航轴）",
            control.state.value.alignmentWith(target.direction),
            gated.state.value.alignmentWith(target.direction),
            1e-5f,
        )
        assertEquals(
            "闸住时角速度也必须一致",
            control.state.value.yawRateRadPerSecond,
            gated.state.value.yawRateRadPerSecond,
            1e-5f,
        )
    }

    @Test
    fun `杆离开越界档立刻交回姿态`() {
        val (session, _) = sessionWithSideTarget()
        session.setThrottleLever(1f)
        repeat(12) { session.advanceBy(frame) }
        assertTrue("前提：自动朝向在接管", session.autoFacingActive)

        // 松杆到行程 50%（不在越界区）：本帧就要停手，不等降档
        session.setThrottleLever(0.5f)
        session.advanceBy(frame)
        assertFalse("离开越界档必须立刻取消自动朝向", session.autoFacingActive)
        assertEquals("取消后命令必须归零", AutoFacingCommand.NONE, session.autoFacingCommand)
    }

    @Test
    fun `跃迁时间线启动后自动朝向让位`() {
        val (session, _) = sessionWithSideTarget()
        session.setThrottleLever(1f)
        var frames = 0
        while (session.warp.phase == WarpPhase.IDLE && frames < 2000) {
            session.advanceBy(frame)
            frames++
        }
        assertTrue(
            "前提：满杆 + 锁定目标应进入对齐（实际 ${session.warp.phase}，$frames 帧）",
            session.warp.phase != WarpPhase.IDLE,
        )
        session.advanceBy(frame)
        assertFalse("跃迁流程启动后不许与 applyWarpAlignment 同帧写姿态", session.autoFacingActive)
        assertEquals(AutoFacingCommand.NONE, session.autoFacingCommand)
    }

    @Test
    fun `姿态被地表流程占用时不接管`() {
        val (session, _) = sessionWithSideTarget()
        session.setThrottleLever(1f)
        session.setExternalAttitudeOwnership(true)
        repeat(12) { session.advanceBy(frame) }
        assertFalse("地表接近 / 起飞期间必须让位", session.autoFacingActive)
        assertEquals(AutoFacingCommand.NONE, session.autoFacingCommand)
    }
}
