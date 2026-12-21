package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HoloportDriver]：`IDLE → AIM → SETTLE` 状态机、指点瞬移的一次性世界平移、拒绝条件。
 *
 * 这一层不做任何 ECS 写入，所以可以逐帧断言"世界该平移多少" —— 这正是 §2.3.3 的验收判据。
 *
 * ## 2026-12-12 起是「指点瞬移」而非「走过去」
 *
 * 形象模型已删除，`avatarSpeedMps` 恒为 0；瞄准阶段只记落点、玩家原地不动，
 * 松杆那一帧把世界一次性平移到落点（`shift = 玩家脚下 − 落点`，`isTeleport = true`）。
 * 因此本测试**不再**断言速度斜坡 / 收敛到跑速，而是断言：
 *
 * 1. 瞄准全程形象原地不动、速度恒 0；
 * 2. 松杆那一帧 `worldShift` 一次性给全、下一帧回 `IDLE` 不再平移；
 * 3. 拒绝条件仍只对「舱内 + 离房间中心过远」成立。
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

    /** 先跑一帧 [HoloportPhase.IDLE]，把形象落到头显脚下（真实流程每帧都先走 IDLE 分支）。 */
    private fun idleAt(driver: HoloportDriver, head: HorizontalPoint, enforce: Boolean = true): HoloportStep =
        driver.advance(input(head = head, enforceRoomCenterLimit = enforce), flat)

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
    fun `推杆后进入瞄准且形象原地不动`() {
        val driver = HoloportDriver()
        val head = HorizontalPoint(0.3, 0.0)
        idleAt(driver, head)
        val step = driver.advance(input(deltaSeconds = 0.1, head = head, stick = 0.5f), flat)
        assertEquals(HoloportPhase.AIM, step.phase)
        // 指点瞬移：没有走过去，速度恒 0、位置不朝落点挪动
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
        assertEquals(head, step.avatarGround)
        assertNotNull((step.aim as HoloportAimResult.Aim).aim.landing)
    }

    @Test
    fun `瞄准全程形象不朝落点移动`() {
        val driver = HoloportDriver()
        val head = HorizontalPoint(0.0, 0.0)
        idleAt(driver, head)
        var step = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 1f), flat)
        repeat(60) {
            step = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 1f), flat)
        }
        assertEquals(HoloportPhase.AIM, step.phase)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
        // 无论给多少帧，形象都停在起推位置，落点只记不追
        assertEquals(head, step.avatarGround)
    }

    @Test
    fun `推杆量不变时落点锚定不漂移`() {
        val driver = HoloportDriver()
        val head = HorizontalPoint(0.0, 0.0)
        idleAt(driver, head)
        val first = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat)
        val firstLanding = (first.aim as HoloportAimResult.Aim).aim.landing!!
        repeat(30) { driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat) }
        val later = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat)
        val laterLanding = (later.aim as HoloportAimResult.Aim).aim.landing!!
        // 锚定：同一个落点（否则一次推杆会变成无上限的持续移动）
        assertEquals(firstLanding, laterLanding)
    }

    @Test
    fun `瞄准锚点在推杆过程中不变`() {
        val driver = HoloportDriver()
        val head = HorizontalPoint(0.0, 0.0)
        idleAt(driver, head)
        val first = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat)
        val firstAim = (first.aim as HoloportAimResult.Aim).aim
        repeat(30) { driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat) }
        val later = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.6f), flat)
        val laterAim = (later.aim as HoloportAimResult.Aim).aim
        // 弧的起点 = 起推时的形象位置：一次推杆内不动
        assertEquals(firstAim.origin, laterAim.origin)
        assertEquals(head, firstAim.origin)
    }

    @Test
    fun `推杆量实质变化时重新量落点`() {
        val driver = HoloportDriver()
        val head = HorizontalPoint(0.0, 0.0)
        idleAt(driver, head)
        val first = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.4f), flat)
        val firstLanding = (first.aim as HoloportAimResult.Aim).aim.landing!!
        // 推杆量跨过 0.10 阈值：重新量，落点必然不同
        val later = driver.advance(input(deltaSeconds = 0.05, head = head, stick = 0.9f), flat)
        val laterLanding = (later.aim as HoloportAimResult.Aim).aim.landing!!
        assertTrue(firstLanding.distanceTo(laterLanding) > 1.0)
    }

    @Test
    fun `松杆那一帧给出一次性世界平移并落到落点`() {
        val driver = HoloportDriver()
        val player = HorizontalPoint(0.2, 0.1)
        idleAt(driver, player)
        val aimStep = driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f), flat)
        val landing = (aimStep.aim as HoloportAimResult.Aim).aim.landing!!
        assertTrue("落点应在玩家前方：$landing", landing.distanceTo(player) > 1.0)

        val settle = driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f), flat)
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        val shift = settle.worldShift
        assertNotNull(shift)
        // Δ = 玩家脚下 − 落点：世界反向平移，落点来到玩家脚下
        assertEquals(player.xM - landing.xM, shift!!.xM, 1e-9)
        assertEquals(player.zM - landing.zM, shift.zM, 1e-9)
        // 瞬移后形象 = 落点
        assertEquals(landing, settle.avatarGround)
        assertEquals(HoloportSettleRefusal.NONE, settle.settleRefusal)

        // 只此一帧：下一帧回到 IDLE，不再平移
        val next = driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f), flat)
        assertEquals(HoloportPhase.IDLE, next.phase)
        assertNull(next.worldShift)
    }

    @Test
    fun `玩家离房间中心过远时拒绝瞬移`() {
        val driver = HoloportDriver()
        val roomCenter = HorizontalPoint.ORIGIN
        // 贴墙（离中心 2 m）
        val player = HorizontalPoint(2.0, 0.0)
        idleAt(driver, player)
        driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f, roomCenter = roomCenter), flat)
        val settle =
            driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f, roomCenter = roomCenter), flat)
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        assertEquals(HoloportSettleRefusal.ROOM_TOO_FAR, settle.settleRefusal)
        assertNull(settle.worldShift)
        // 拒绝 = 不平移：形象留在玩家脚下（不是落点）
        assertEquals(player, settle.avatarGround)
    }

    @Test
    fun `出舱地表不执行房间中心限制`() {
        val driver = HoloportDriver()
        val player = HorizontalPoint(2.0, 0.0)
        idleAt(driver, player, enforce = false)
        driver.advance(input(deltaSeconds = 0.05, head = player, stick = 1f, enforceRoomCenterLimit = false), flat)
        val settle =
            driver.advance(input(deltaSeconds = 0.05, head = player, stick = 0f, enforceRoomCenterLimit = false), flat)
        // 出舱 = 整片星球：玩家离房间中心多远都要对齐（世界动、人不动）
        assertEquals(HoloportPhase.SETTLE, settle.phase)
        assertEquals(HoloportSettleRefusal.NONE, settle.settleRefusal)
        assertNotNull(settle.worldShift)
    }

    @Test
    fun `单帧时长不影响指点瞬移`() {
        val driver = HoloportDriver()
        // 旧实现按 dt 积分速度（0.2 s × 6 m/s² = 1.2 m/s）；指点瞬移后 dt 不参与，恒 0
        val step = driver.advance(input(deltaSeconds = 5.0, stick = 1f), flat)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
        assertEquals(HoloportPhase.AIM, step.phase)
    }

    @Test
    fun `落点被拒时形象不前进`() {
        val steep = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 45.0, hasTerrain = true)
        }
        val driver = HoloportDriver()
        idleAt(driver, HorizontalPoint.ORIGIN)
        val start = driver.advance(input(deltaSeconds = 0.05, stick = 1f), steep)
        assertEquals(HoloportPhase.AIM, start.phase)
        assertEquals(HorizontalPoint.ORIGIN, start.avatarGround)
        assertEquals(0.0, start.avatarSpeedMps, 1e-9)
        val aim = (start.aim as HoloportAimResult.Aim).aim
        assertTrue(!aim.isUsable)
        assertNull(aim.landing)
    }

    @Test
    fun `摆位入口会重置朝向与位置`() {
        val driver = HoloportDriver()
        driver.advance(input(deltaSeconds = 0.05, stick = 1f), flat)
        driver.resetAvatar(HorizontalPoint(3.0, -1.0), yawRadians = 1.0f)
        val step = driver.advance(input(deltaSeconds = 0.05, head = HorizontalPoint(3.0, -1.0), stick = 0f), flat)
        assertEquals(HoloportPhase.IDLE, step.phase)
        assertEquals(HorizontalPoint(3.0, -1.0), step.avatarGround)
        assertEquals(0.0, step.avatarSpeedMps, 1e-9)
    }
}
