package com.spacetraveler.locomotion

import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GunPointController]：瞄准 → 确认锁存 → 到点 → 冷却。
 *
 * 纯状态机，不依赖手部追踪：喂手势枚举与样本即可。
 */
class GunPointControllerTest {

    private val usable = GunAimSample(yawRadians = 0.5f, requestedDistanceM = 3.0, stickMagnitude = 0.55f, usable = true)

    @Test
    fun `没有手枪姿势时不接管推杆`() {
        val controller = GunPointController()
        val command = controller.update(HandGesture.FIST, usable)
        assertFalse(command.active)
        assertEquals(GunPointPhase.IDLE, controller.phase)
    }

    @Test
    fun `手枪指向只预览落点不移动`() {
        val controller = GunPointController()
        val command = controller.update(HandGesture.GUN_AIM, usable)
        assertTrue("瞄准帧仍要接管推杆，否则摇杆会同时生效", command.active)
        assertEquals("确认之前位移量必须为 0", 0f, command.magnitude, 1e-4f)
        assertFalse(command.confirmed)
        assertEquals(GunPointPhase.AIMING, controller.phase)
    }

    @Test
    fun `拇指确认后才把锁存的距离交给驱动`() {
        val controller = GunPointController()
        controller.update(HandGesture.GUN_AIM, usable)
        val confirmed = controller.update(HandGesture.GUN_CONFIRM, usable)
        assertTrue(confirmed.active)
        assertTrue(confirmed.confirmed)
        assertEquals(0.55f, confirmed.magnitude, 1e-4f)
        assertEquals(GunPointPhase.CONFIRMED, controller.phase)
    }

    @Test
    fun `拇指并拢确认后锁存目标不再跟着手抖`() {
        val controller = GunPointController()
        controller.update(HandGesture.GUN_AIM, usable)
        val moved = usable.copy(yawRadians = -1.2f, stickMagnitude = 0.2f)
        val confirmed = controller.update(HandGesture.GUN_CONFIRM, moved)
        assertTrue(confirmed.active)
        assertTrue(confirmed.confirmed)
        assertEquals(GunPointPhase.CONFIRMED, controller.phase)
        // 确认后手继续乱动 / 放松，命令仍是确认时的那一份
        val after = controller.update(HandGesture.OPEN_PALM, null)
        assertTrue(after.active)
        assertEquals(0.55f, after.magnitude, 1e-4f)
        assertEquals(0.5f, after.yawRadians, 1e-4f)
    }

    @Test
    fun `到点后命令归零等待世界平移`() {
        val controller = GunPointController()
        controller.update(HandGesture.GUN_AIM, usable)
        controller.update(HandGesture.GUN_CONFIRM, usable)
        assertTrue(controller.notifyArrived())
        assertEquals(GunPointPhase.SETTLING, controller.phase)
        assertFalse(controller.update(HandGesture.GUN_CONFIRM, usable).active)
    }

    @Test
    fun `平移完成后要松手才能再次瞄准`() {
        val controller = GunPointController()
        controller.update(HandGesture.GUN_AIM, usable)
        controller.update(HandGesture.GUN_CONFIRM, usable)
        controller.notifyArrived()
        controller.notifySettled()
        assertEquals(GunPointPhase.COOLDOWN, controller.phase)
        // 还举着手枪：不重新瞄准
        assertFalse(controller.update(HandGesture.GUN_AIM, usable).active)
        // 松手三帧后回到 IDLE，再举手枪才重新瞄准
        repeat(3) { controller.update(HandGesture.NONE, null) }
        assertEquals(GunPointPhase.IDLE, controller.phase)
        assertTrue(controller.update(HandGesture.GUN_AIM, usable).active)
    }

    @Test
    fun `瞄准中途放松手三帧后取消`() {
        val controller = GunPointController()
        controller.update(HandGesture.GUN_AIM, usable)
        controller.update(HandGesture.NONE, null)
        assertEquals(GunPointPhase.AIMING, controller.phase)
        controller.update(HandGesture.NONE, null)
        assertEquals(GunPointPhase.AIMING, controller.phase)
        controller.update(HandGesture.NONE, null)
        assertEquals(GunPointPhase.IDLE, controller.phase)
    }

    @Test
    fun `先并拢拇指不能确认`() {
        val controller = GunPointController()
        val command = controller.update(HandGesture.GUN_CONFIRM, usable)
        assertFalse(command.active)
        assertEquals(GunPointPhase.IDLE, controller.phase)
    }

    @Test
    fun `落点不可用时不接管`() {
        val controller = GunPointController()
        val command = controller.update(HandGesture.GUN_AIM, usable.copy(usable = false))
        assertFalse(command.active)
    }

    @Test
    fun `水平食指给出固定的前方落点`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = true)
        }
        val sample =
            GunAim.sample(
                avatarGround = HorizontalPoint.ORIGIN,
                indexTipM = Vec3(0.1f, 1.4f, -0.3f),
                indexDirection = Vec3(0f, 0f, -1f),
                groundYAt = { 0.0 },
                sampler = sampler,
            )
        assertTrue(sample.usable)
        assertEquals(GunAim.HORIZONTAL_REACH_M, sample.requestedDistanceM, 1e-6)
        // yaw = 0（−Z）⇒ 落点沿 −Z
        assertEquals(0f, sample.yawRadians, 1e-6f)
        assertEquals(Holoport.stickMagnitudeFor(GunAim.HORIZONTAL_REACH_M), sample.stickMagnitude, 1e-6f)
    }

    @Test
    fun `朝下食指命中地面时按命中距离走`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = true)
        }
        // 从 1.5 m 高以 30° 俯角朝下：水平走 ~2.6 m 时到达 0 m
        val direction = Vec3(0f, -0.5f, -0.866f).normalized()
        val sample =
            GunAim.sample(
                avatarGround = HorizontalPoint.ORIGIN,
                indexTipM = Vec3(0f, 1.5f, 0f),
                indexDirection = direction,
                groundYAt = { 0.0 },
                sampler = sampler,
            )
        assertTrue(sample.usable)
        assertTrue("期望落在 2–3.5 m，实际 ${sample.requestedDistanceM}", sample.requestedDistanceM in 2.0..3.5)
    }

    @Test
    fun `手指正对地面时没有水平落点`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = true)
        }
        val sample =
            GunAim.sample(
                avatarGround = HorizontalPoint.ORIGIN,
                indexTipM = Vec3(0f, 1.5f, 0f),
                indexDirection = Vec3(0f, -1f, 0f),
                groundYAt = { 0.0 },
                sampler = sampler,
            )
        assertFalse(sample.usable)
    }
}
