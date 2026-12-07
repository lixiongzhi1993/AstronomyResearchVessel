package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HoloportDriver]：`IDLE → AIM → SETTLE` 状态机、速度斜坡、一次性世界平移、拒绝条件。
 *
 * 这一层不做任何 ECS 写入，所以可以逐帧断言"世界该平移多少" —— 这正是 §2.3.3 的验收判据。
 */
class HoloportDriverTest {

    private val flat = GroundSampler {
        GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = true)
    }

    private fun input(
        deltaSeconds: Double = 1.0 / 60.0,
        head: HorizontalPoint = HorizontalPoint.ORIGIN,
        yaw: Float = 0f,
        stick: Float = 0f,
        roomCenter: HorizontalPoint = HorizontalPoint.ORIGIN,
        enforceRoomCenterLimit: Boolean = true,
    ) = HoloportInput(
        deltaSeconds = deltaSeconds,
        headGround = head,
        headYawRadians = yaw,
        stickMagnitude = stick,
        roomCenter = roomCenter,
        enforceRoomCenterLimit = enforceRoomCenterLimit,
    )

    @Test
    fun `没推杆时形象跟着头显水平位置`() {
        val driver = HoloportDriver()
        val step = driver.advance(input(head = HorizontalPoint(0.4, -0.3), yaw = 0.5f), flat)
        assertEquals(HoloportPhase.IDLE, step.phase)
        assertEquals(HorizontalPoint(0.4, -0.3), step.avatarGround)
        assertEquals(0.5f, step.avatarYawRadians, 1e-6f)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
        assertEquals(HoloportAimResult.Idle, step.aim)
        assertNull(step.worldShift)
    }

    @Test
    fun `推杆后进入瞄准并按加速度起步`() {
        val driver = HoloportDriver()
        val dt = 0.1
        val step = driver.advance(input(deltaSeconds = dt, stick = 0.5f), flat)
        assertEquals(HoloportPhase.AIM, step.phase)
        // 加速度 6 m/s² × 0.1 s = 0.6 m/s（低于走速目标 1.4）
        assertEquals(0.6, step.avatarSpeedMps, 1e-6)
        assertTrue(step.avatarGround.zM < -0.01)
    }

    @Test
    fun `推满后速度收敛到跑速`() {
        val driver = HoloportDriver()
        // 0.6 s：够 6 m/s² 斜坡爬到 3.2 m/s（0.53 s），又远不到 8 m 落点
        repeat(12) { driver.advance(input(deltaSeconds = 0.05, stick = 1f), flat) }
        val step = driver.advance(input(deltaSeconds = 0.05, stick = 1f), flat)
        assertEquals(HoloportDriver.RUN_SPEED_MPS, step.avatarSpeedMps, 1e-6)
    }

    @Test
    fun `形象不会越过落点`() {
        val driver = HoloportDriver()
        // 一点点推杆：目标约 0.47 m；给足帧数后应停在那里
        repeat(120) { driver.advance(input(deltaSeconds = 0.05, stick = 0.2f), flat) }
        val step = driver.advance(input(deltaSeconds = 0.05, stick = 0.2f), flat)
        val aim = (step.aim as HoloportAimResult.Aim).aim
        val landing = aim.landing!!
        assertTrue(step.avatarGround.distanceTo(landing) < 1e-6)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
    }

    @Test
    fun `推杆量不变时落点不会随形象一起前移`() {
        val driver = HoloportDriver()
        val first = driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat)
        val firstLanding = (first.aim as HoloportAimResult.Aim).aim.landing!!
        repeat(30) { driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat) }
        val later = driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat)
        val laterLanding = (later.aim as HoloportAimResult.Aim).aim.landing!!
        // 锚定：同一个落点，形象走到就停（否则一次推杆会变成无上限的持续行走）
        assertEquals(firstLanding, laterLanding)
    }

    @Test
    fun `瞄准锚点在形象前进过程中不变`() {
        val driver = HoloportDriver()
        val first = driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat)
        val firstAim = (first.aim as HoloportAimResult.Aim).aim
        repeat(120) { driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat) }
        val later = driver.advance(input(deltaSeconds = 0.05, stick = 0.6f), flat)
        val laterAim = (later.aim as HoloportAimResult.Aim).aim
        // 弧的起点 = 锚点：一次推杆内不动，否则弧会随形象一起前移（观感上是"弧在逃"）
        assertEquals(firstAim.origin, laterAim.origin)
        assertEquals(HorizontalPoint.ORIGIN, firstAim.origin)
        // 形象确实走到了落点（锚点不变、落点不变）
        assertTrue(later.avatarGround.distanceTo(firstAim.landing!!) < 1e-6)
    }

    @Test
    fun `推杆量实质变化时重新量落点`() {
        val driver = HoloportDriver()
        val first = driver.advance(input(deltaSeconds = 0.05, stick = 0.4f), flat)
        val firstLanding = (first.aim as HoloportAimResult.Aim).aim.landing!!
        // 推杆量跨过 0.10 阈值：从形象当前位置重新量，落点必然不同
        val later = driver.advance(input(deltaSeconds = 0.05, stick = 0.9f), flat)
        val laterLanding = (later.aim as HoloportAimResult.Aim).aim.landing!!
        assertTrue(firstLanding.distanceTo(laterLanding) > 1.0)
    }

    @Test
    fun `松杆那一帧给出一次性世界平移并回到玩家脚下`() {
        val driver = HoloportDriver()
        val player = HorizontalPoint(0.2, 0.1)
        repeat(20) { driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f), flat) }
        val beforeRelease =
            driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f), flat)
        val moved = beforeRelease.avatarGround.distanceTo(player)
        assertTrue("形象应该已经走开：$moved", moved > 0.5)

        val settle = driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f), flat)
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        val shift = settle.worldShift
        assertNotNull(shift)
        // Δ = 玩家脚下 − 形象位置：加上它之后形象正好落到玩家脚下
        assertEquals(player.xM, beforeRelease.avatarGround.xM + shift!!.xM, 1e-9)
        assertEquals(player.zM, beforeRelease.avatarGround.zM + shift.zM, 1e-9)
        assertEquals(player, settle.avatarGround)
        assertEquals(HoloportSettleRefusal.NONE, settle.settleRefusal)

        // 只此一帧：下一帧回到 IDLE，不再平移
        val next = driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f), flat)
        assertEquals(HoloportPhase.IDLE, next.phase)
        assertNull(next.worldShift)
    }

    @Test
    fun `玩家离房间中心过远时拒绝对齐`() {
        val driver = HoloportDriver()
        val roomCenter = HorizontalPoint.ORIGIN
        // 贴墙（离中心 2 m）
        val player = HorizontalPoint(2.0, 0.0)
        repeat(10) { driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f, roomCenter = roomCenter), flat) }
        val settle =
            driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f, roomCenter = roomCenter), flat)
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        assertEquals(HoloportSettleRefusal.ROOM_TOO_FAR, settle.settleRefusal)
        assertNull(settle.worldShift)
        // 形象留在原地：没有被拽回玩家脚下
        assertTrue(settle.avatarGround.distanceTo(player) > 0.1)
    }

    @Test
    fun `出舱地表不执行房间中心限制`() {
        val driver = HoloportDriver()
        val player = HorizontalPoint(2.0, 0.0)
        repeat(10) {
            driver.advance(
                input(deltaSeconds = 0.05, head = player, stick = 1f, enforceRoomCenterLimit = false),
                flat,
            )
        }
        val settle =
            driver.advance(
                input(deltaSeconds = 0.05, head = player, stick = 0f, enforceRoomCenterLimit = false),
                flat,
            )
        // 出舱 = 整片星球：玩家离房间中心多远都要对齐（世界动、人不动）
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        assertEquals(HoloportSettleRefusal.NONE, settle.settleRefusal)
        assertNotNull(settle.worldShift)
        assertEquals(player, settle.avatarGround)
    }

    @Test
    fun `单帧时长被 0_2 秒封顶`() {
        val driver = HoloportDriver()
        val step = driver.advance(input(deltaSeconds = 5.0, stick = 1f), flat)
        // 0.2 s × 6 m/s² = 1.2 m/s（若未封顶会是 3.2 m/s 的跑速）
        assertEquals(1.2, step.avatarSpeedMps, 1e-6)
    }

    @Test
    fun `落点被拒时形象不前进且速度归零`() {
        val steep = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 45.0, hasTerrain = true)
        }
        val driver = HoloportDriver()
        val start = driver.advance(input(deltaSeconds = 0.05, stick = 1f), steep)
        assertEquals(HoloportPhase.AIM, start.phase)
        assertEquals(HorizontalPoint.ORIGIN, start.avatarGround)
        assertEquals(0.0, start.avatarSpeedMps, 1e-9)
        val aim = (start.aim as HoloportAimResult.Aim).aim
        assertTrue(!aim.isUsable)
    }

    @Test
    fun `摆位入口会重置速度与朝向`() {
        val driver = HoloportDriver()
        repeat(20) { driver.advance(input(deltaSeconds = 0.05, stick = 1f), flat) }
        driver.resetAvatar(HorizontalPoint(3.0, -1.0), yawRadians = 1.0f)
        val step = driver.advance(input(deltaSeconds = 0.05, head = HorizontalPoint(3.0, -1.0), stick = 0f), flat)
        assertEquals(HoloportPhase.IDLE, step.phase)
        assertEquals(HorizontalPoint(3.0, -1.0), step.avatarGround)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
    }

    @Test
    fun `身体走时速度来自头显位移`() {
        // 无腿部追踪：玩家在房间里真的迈步，形象位置跟着走（既有行为），
        // 速度必须由头显位移给出，否则 AvatarMotion 一直判站立、脚不迈步。
        val driver = HoloportDriver()
        val dt = 1.0 / 72.0
        driver.advance(input(deltaSeconds = dt, head = HorizontalPoint.ORIGIN), flat)
        var x = 0.0
        var last = 0.0
        repeat(72) {
            x += 1.0 * dt
            last = driver.advance(input(deltaSeconds = dt, head = HorizontalPoint(x, 0.0)), flat).avatarSpeedMps
        }
        assertTrue("走 1 m/s 时步速应接近该值，实际=$last", last > 0.9 && last < 1.05)
    }

    @Test
    fun `摇杆走时头显位移不再驱动步速`() {
        // AIM 段速度由落点与档位决定：头部晃动不能混进来（否则脚会随视角抖）
        val driver = HoloportDriver()
        val dt = 0.05
        var x = 0.0
        var step = driver.advance(input(deltaSeconds = dt, stick = 0.5f), flat)
        repeat(6) {
            x += 1.0 * dt
            step = driver.advance(input(deltaSeconds = dt, head = HorizontalPoint(x, 0.0), stick = 0.5f), flat)
        }
        assertEquals(HoloportPhase.AIM, step.phase)
        // 6 m/s² 斜坡：0.35 s ≈ 2.1 → 夹在走速 1.4
        assertEquals(HoloportDriver.WALK_SPEED_MPS, step.avatarSpeedMps, 1e-6)
    }
}
