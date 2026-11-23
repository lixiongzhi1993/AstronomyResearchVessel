package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.drive.TierShiftReason
import com.spacetraveler.drive.TierController

/**
 * 档位状态机的单测。
 *
 * 每条用例对应设计文档 §4 的一条硬规则。改规则时先改这里，
 * 能立刻看出哪条规则被"顺手"改掉了。
 *
 * ## 2026-11-01 新增：升档要"按住"
 *
 * 升档从"速度爬满即升"改成了"速度爬满后还要在越界档连续按住
 * [TierController.OVERDRIVE_DWELL_SECONDS]"。所以本文件里的升档用例必须
 * 明确走过"按住"这段时间 —— [holdUntilUpshift] 就是那一小段。
 */
class TierControllerTest {

    /** 亚光速前进上限（km/s）。 */
    private val sublightMax = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND

    /** 超巡上限（km/s）。 */
    private val supercruiseMax = ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND

    /**
     * 在越界档按住到升档发生，返回那次迁移；超时返回 [TierTransition.NONE]。
     *
     * @param controller 被推进的控制器
     * @param leverPosition 杆位（必须是越界档）
     * @param speed 当前前进速度（km/s）
     */
    private fun holdUntilUpshift(
        controller: TierController,
        leverPosition: Float,
        speed: Double,
        upshiftCeiling: ThrottleTier = ThrottleTier.JUMP_OBSERVABLE,
    ): TierTransition {
        var last = TierTransition.NONE
        var elapsed = 0f
        val frame = 1f / 60f
        while (elapsed < 10f) {
            last =
                controller.advance(
                    leverPosition,
                    speed,
                    frame,
                    upshiftCeiling = upshiftCeiling,
                )
            if (last.changed) return last
            elapsed += frame
        }
        return last
    }

    /**
     * 在降档档位按住到降档发生，返回那次迁移；超时返回 [TierTransition.NONE]。
     *
     * 2026-11-01 起降档也必须"按住"（[TierController.DOWNSHIFT_STEP_SECONDS]），
     * 所以任何验证降档的用例都要走过这一秒，不能再"一帧就降"。
     *
     * @param controller 被推进的控制器
     * @param leverPosition 杆位（必须是降档档位，`< DOWNSHIFT_ZONE_END`）
     * @param speed 当前前进速度（km/s）
     */
    private fun holdUntilDownshift(
        controller: TierController,
        leverPosition: Float,
        speed: Double,
    ): TierTransition {
        // 0.1 s 一步（TierController 内部会按 MAX_STEP_SECONDS 截断），10 步正好一秒
        repeat(20) {
            val transition = controller.advance(leverPosition, speed, 0.1f)
            if (transition.changed) return transition
        }
        return TierTransition.NONE
    }

    @Test
    fun `默认是亚光速`() {
        assertEquals(ThrottleTier.SUBLIGHT, TierController().tier)
    }

    @Test
    fun `滑块在行程里不升档`() {
        val controller = TierController()
        // 行程中段 + 速度满（越界档以外的位置一律不升档）
        val transition = controller.advance(leverPosition = 0.5f, forwardSpeedKmPerSecond = sublightMax, deltaSeconds = 0.1f)
        assertFalse(transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
    }

    @Test
    fun `越界档但速度没爬满不升档（规则一）`() {
        val controller = TierController()
        val transition =
            holdUntilUpshift(controller, leverPosition = 1f, speed = sublightMax * 0.5)
        assertFalse("升档必须等速度真的爬满", transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
    }

    @Test
    fun `越界档且速度爬满升到超巡`() {
        val controller = TierController()
        val transition = holdUntilUpshift(controller, leverPosition = 1f, speed = sublightMax * 0.98)
        assertTrue(transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, transition.from)
        assertEquals(ThrottleTier.SUPERCRUISE, transition.to)
        assertEquals(TierShiftReason.OVERDRIVE_UPSHIFT, transition.reason)
        assertFalse("亚光速 → 超巡都不需要充能", transition.requiresCharge)
        assertEquals(ThrottleTier.SUPERCRUISE, controller.tier)
    }

    @Test
    fun `速度爬满但按住不够久不升档（新规则）`() {
        val controller = TierController()
        // 只按住一半的时间：必须还不升档
        var elapsed = 0f
        val frame = 1f / 60f
        val half = TierController.OVERDRIVE_DWELL_SECONDS * 0.5f
        while (elapsed < half) {
            controller.advance(1f, sublightMax * 0.99, frame)
            elapsed += frame
        }
        assertEquals("按住不够久就不该升档", ThrottleTier.SUBLIGHT, controller.tier)
        assertTrue("进度应当已经过半", controller.overdriveHoldFraction() > 0.4f)
    }

    @Test
    fun `离开越界档会清零按住进度`() {
        val controller = TierController()
        repeat(30) { controller.advance(1f, sublightMax * 0.99, 1f / 60f) }
        assertTrue(controller.overdriveHoldFraction() > 0f)
        // 退回行程中段：进度清零，不许"攒着"
        controller.advance(0.5f, sublightMax * 0.99, 1f / 60f)
        assertEquals(0f, controller.overdriveHoldFraction(), 1e-6f)
    }

    @Test
    fun `升档之后按住进度清零（不能连续升两档）`() {
        val controller = TierController()
        val transition = holdUntilUpshift(controller, leverPosition = 1f, speed = sublightMax * 0.98)
        assertTrue(transition.changed)
        assertEquals(0f, controller.overdriveHoldFraction(), 1e-6f)
        // 下一帧还在越界档，但进度刚清零，不能立刻再升
        val immediate = controller.advance(1f, supercruiseMax, 1f / 60f)
        assertFalse(immediate.changed)
    }

    @Test
    fun `超巡越界档且爬满升到第一个跃迁档并要充能（规则二）`() {
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        val transition = holdUntilUpshift(controller, leverPosition = 0.99f, speed = supercruiseMax * 0.99)
        assertEquals(ThrottleTier.JUMP_STELLAR, transition.to)
        assertTrue("非跃迁 → 跃迁必须请求 3 s 充能", transition.requiresCharge)
    }

    @Test
    fun `跃迁档之间升档不重新充能（规则二）`() {
        val controller = TierController(ThrottleTier.JUMP_STELLAR)
        val band = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond()
        val transition = holdUntilUpshift(controller, leverPosition = 0.99f, speed = band.max * 0.99)
        assertEquals(ThrottleTier.JUMP_SECTOR, transition.to)
        assertFalse("已经在跃迁里，再充能只是拖时间", transition.requiresCharge)
    }

    @Test
    fun `最高档不再升档（规则五）`() {
        // 2026-11-13 起最高档是"可观测宇宙跃迁"（星图集成后最远目标 45 Gly 需要它）
        val controller = TierController(ThrottleTier.JUMP_OBSERVABLE)
        val band = ThrottleTier.JUMP_OBSERVABLE.speedBandKmPerSecond()
        val transition = holdUntilUpshift(controller, leverPosition = 1f, speed = band.max)
        assertFalse(transition.changed)
        assertEquals(ThrottleTier.JUMP_OBSERVABLE, controller.tier)
        assertNull("最高档没有上一档", TierController.higher(ThrottleTier.JUMP_OBSERVABLE))
    }

    @Test
    fun `星系团跃迁还能再升到超星系团跃迁`() {
        // 2026-11-15 阶梯扩到 8 档：团之后还有"超星系团"这一档（按距离分级，不再按结构）
        val controller = TierController(ThrottleTier.JUMP_CLUSTER)
        val band = ThrottleTier.JUMP_CLUSTER.speedBandKmPerSecond()
        val transition = holdUntilUpshift(controller, leverPosition = 0.99f, speed = band.max * 0.99)
        assertEquals(ThrottleTier.JUMP_SUPERCLUSTER, transition.to)
        // 已经在跃迁里，升档不重新充能（规则二）
        assertFalse(transition.requiresCharge)
    }

    // ---- 升档上限 = 到目标的剩余距离（2026-11-15 改规则，原为"锁定目标的结构层级"）----

    @Test
    fun `上限就在本档时按住多久都不升`() {
        val controller = TierController(ThrottleTier.JUMP_STELLAR)
        val band = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond()
        val transition =
            holdUntilUpshift(
                controller,
                leverPosition = 1f,
                speed = band.max,
                upshiftCeiling = ThrottleTier.JUMP_STELLAR,
            )
        assertFalse("上限就在本档，按住多久都不能再升", transition.changed)
        assertEquals(ThrottleTier.JUMP_STELLAR, controller.tier)
        assertEquals("到顶后按住时长必须清零", 0f, controller.overdriveHoldSeconds, 0f)
    }

    @Test
    fun `上限越高就能升得越高`() {
        // 距离 → 档位是一条连续阶梯（`ThrottleTier.tierForDistance`），所以上限就是
        // "这一段距离允许到哪一档"。跨两档的距离 ⇒ 能连升两档，到上限即止。
        val controller = TierController(ThrottleTier.JUMP_STELLAR)
        val first =
            holdUntilUpshift(
                controller,
                leverPosition = 1f,
                speed = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond().max,
                upshiftCeiling = ThrottleTier.JUMP_GALACTIC,
            )
        assertEquals(ThrottleTier.JUMP_SECTOR, first.to)
        val second =
            holdUntilUpshift(
                controller,
                leverPosition = 1f,
                speed = ThrottleTier.JUMP_SECTOR.speedBandKmPerSecond().max,
                upshiftCeiling = ThrottleTier.JUMP_GALACTIC,
            )
        assertEquals(ThrottleTier.JUMP_GALACTIC, second.to)
        val beyond =
            holdUntilUpshift(
                controller,
                leverPosition = 1f,
                speed = ThrottleTier.JUMP_GALACTIC.speedBandKmPerSecond().max,
                upshiftCeiling = ThrottleTier.JUMP_GALACTIC,
            )
        assertFalse("到了上限就不再升", beyond.changed)
        assertEquals(ThrottleTier.JUMP_GALACTIC, controller.tier)
    }

    @Test
    fun `超巡拉到降档档位按住一秒回到亚光速`() {
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        val transition =
            holdUntilDownshift(
                controller,
                leverPosition = ThrottleLever.DOWNSHIFT_ZONE_END / 2f,
                speed = supercruiseMax,
            )
        assertEquals(ThrottleTier.SUBLIGHT, transition.to)
        assertEquals(TierShiftReason.DOWN_LEVER, transition.reason)
        assertFalse(transition.requiresCharge)
    }

    @Test
    fun `降档必须按住一秒，一帧不降`() {
        // 2026-11-01 实测缺陷：杆一拉到降档档位，四档在 55 ms 内连降到底
        // （日志时间戳 15:46:01.481 → .536），玩家看不到降档过程。
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        val lever = ThrottleLever.DOWNSHIFT_ZONE_END / 2f

        // 前半秒：仍在超巡
        repeat(5) { controller.advance(lever, supercruiseMax, 0.1f) }
        assertEquals("半秒内不该降档", ThrottleTier.SUPERCRUISE, controller.tier)

        // 再推半秒：这时才降
        repeat(4) { controller.advance(lever, supercruiseMax, 0.1f) }
        assertEquals("0.9 s 还不该降", ThrottleTier.SUPERCRUISE, controller.tier)
        val transition = controller.advance(lever, supercruiseMax, 0.1f)
        assertTrue("按住满一秒后必须降档", transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
    }

    @Test
    fun `离开降档档位会重置按住时间`() {
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        val lever = ThrottleLever.DOWNSHIFT_ZONE_END / 2f
        repeat(5) { controller.advance(lever, supercruiseMax, 0.1f) }
        // 回到行程内：按住时间清零
        controller.advance(ThrottleLever.ZERO_SPEED_POSITION, supercruiseMax, 0.1f)
        // 再拉回降档档位：又要重新按住满一秒
        repeat(5) { controller.advance(lever, supercruiseMax, 0.1f) }
        assertEquals(ThrottleTier.SUPERCRUISE, controller.tier)
    }

    @Test
    fun `亚光速拉到底不降档（那里是后退尽头）`() {
        val controller = TierController()
        val transition =
            controller.advance(leverPosition = 0f, forwardSpeedKmPerSecond = 0.0, deltaSeconds = 1f / 60f)
        assertFalse(transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
    }

    @Test
    fun `超巡后退区不触发降档（那里是真实后退）`() {
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        val middle = (ThrottleLever.DOWNSHIFT_ZONE_END + ThrottleLever.ZERO_SPEED_POSITION) / 2f
        val transition =
            controller.advance(leverPosition = middle, forwardSpeedKmPerSecond = -supercruiseMax, deltaSeconds = 1f / 60f)
        assertFalse(transition.changed)
        assertEquals(ThrottleTier.SUPERCRUISE, controller.tier)
    }

    @Test
    fun `降档优先于升档：跃迁档的降档区一定往下走`() {
        // 在降档区里即使速度满足"爬满"也不能升档
        val controller = TierController(ThrottleTier.JUMP_GALACTIC)
        val band = ThrottleTier.JUMP_GALACTIC.speedBandKmPerSecond()
        val transition = holdUntilDownshift(controller, leverPosition = 0f, speed = band.max)
        assertEquals(ThrottleTier.JUMP_SECTOR, transition.to)
        assertEquals(TierShiftReason.DOWN_LEVER, transition.reason)
    }

    @Test
    fun `逐档降到底`() {
        val controller = TierController(ThrottleTier.JUMP_CLUSTER)
        var guard = 0
        while (controller.tier != ThrottleTier.SUBLIGHT && guard < 20) {
            holdUntilDownshift(controller, leverPosition = 0f, speed = 0.0)
            guard++
        }
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
        assertTrue(
            "降到底应当是一条单调阶梯（每档一次迁移），实际走了 $guard 步",
            guard <= ThrottleTier.entries.size,
        )
    }

    @Test
    fun `force 直接摆档且不检查规则`() {
        val controller = TierController()
        controller.force(ThrottleTier.JUMP_CLUSTER)
        assertEquals(ThrottleTier.JUMP_CLUSTER, controller.tier)
    }

    @Test
    fun `升档阈值留了 3 个百分点的余量`() {
        // 斜坡虽然能精确到达目标，但"刚踏到"只有一帧窗口；留余量让判定稳定
        assertTrue(TierController.UPSHIFT_SPEED_FRACTION < 1.0)
        assertTrue(TierController.UPSHIFT_SPEED_FRACTION > 0.9)
    }

    @Test
    fun `按住时长是一档几秒的量级`() {
        // 需求：升档不能一推就发生。0.8 s 以下会重新变成连喷，4 s 以上会让人以为杆失灵
        assertTrue(TierController.OVERDRIVE_DWELL_SECONDS in 0.8f..4f)
    }

    @Test
    fun `干扰范围内按住多久都升不了档`() {
        // 「无限加速档」锁：天体干扰范围内一律禁止升档（SurfaceProximity.blocksUpshift）。
        val controller = TierController()
        val frame = 1f / 60f
        var transition = TierTransition.NONE
        repeat(600) { // 10 s，远超过 1.8 s 的按住门槛
            transition = controller.advance(
                leverPosition = 1f,
                forwardSpeedKmPerSecond = sublightMax,
                deltaSeconds = frame,
                upshiftBlocked = true,
            )
        }
        assertFalse("锁住时不得升档", transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
        assertEquals("锁住期间按住时长必须清零", 0f, controller.overdriveHoldSeconds, 0f)
    }

    @Test
    fun `解锁后必须重新按住一档时间才升`() {
        // 闸门是"整段按住都不算数"，不是"暂停计数"：
        // 否则玩家可以在范围边缘按住 1.7 s，飞出去的瞬间立刻升档。
        val controller = TierController()
        val frame = 1f / 60f
        repeat(100) {
            controller.advance(1f, sublightMax, frame, upshiftBlocked = true)
        }
        // 解锁的第一帧不能立刻升
        val first = controller.advance(1f, sublightMax, frame, upshiftBlocked = false)
        assertFalse("解锁当帧不得升档（按住时长已清零）", first.changed)
        // 继续按住同样的时长后才允许
        val later = holdUntilUpshift(controller, 1f, sublightMax)
        assertTrue("解锁后按住满时长应能升档", later.changed)
        assertEquals(ThrottleTier.SUPERCRUISE, controller.tier)
    }

    @Test
    fun `结构挡路只封跃迁档_超巡照常`() {
        // 第 6 步（2026-11-16）：停在团 / 星系旁、船头对着它时，无目标跃迁被封，
        // 但**亚光速 → 超巡必须放行** —— 否则玩家连"转身绕开"都做不到。
        val frame = 1f / 60f

        // ① 亚光速 → 超巡：jumpUpshiftBlocked 不该挡
        val cruise = TierController()
        var toCruise = TierTransition.NONE
        var elapsed = 0f
        while (elapsed < 10f && !toCruise.changed) {
            toCruise = cruise.advance(1f, sublightMax, frame, jumpUpshiftBlocked = true)
            elapsed += frame
        }
        assertTrue("超巡不属于跃迁档，应当放行", toCruise.changed)
        assertEquals(ThrottleTier.SUPERCRUISE, cruise.tier)

        // ② 超巡 → 行星系跃迁：必须被封
        val jump = TierController(ThrottleTier.SUPERCRUISE)
        var toJump = TierTransition.NONE
        elapsed = 0f
        while (elapsed < 10f) {
            toJump = jump.advance(1f, supercruiseMax, frame, jumpUpshiftBlocked = true)
            elapsed += frame
        }
        assertFalse("进入跃迁档必须被封", toJump.changed)
        assertEquals(ThrottleTier.SUPERCRUISE, jump.tier)
        assertEquals("封住期间按住时长必须清零", 0f, jump.overdriveHoldSeconds, 0f)
    }

    @Test
    fun `锁只挡升档_降档照常`() {
        // 干扰范围内必须能减速：锁的是"再次加速"，不是"降不下来"
        val controller = TierController()
        controller.force(ThrottleTier.SUPERCRUISE)
        var transition = TierTransition.NONE
        val frame = 1f / 60f
        var elapsed = 0f
        while (elapsed < 3f) {
            transition = controller.advance(
                leverPosition = 0f,
                forwardSpeedKmPerSecond = supercruiseMax,
                deltaSeconds = frame,
                upshiftBlocked = true,
            )
            if (transition.changed) break
            elapsed += frame
        }
        assertTrue("锁住升档时仍必须能降档", transition.changed)
        assertEquals(ThrottleTier.SUBLIGHT, controller.tier)
    }

    @Test
    fun `只有玩家拉杆降档才归零速度`() {
        // W3（2026-11-16）：`keepsForwardSpeed` 是唯一判据 —— 排除法，新增降档原因默认保留。
        fun transitionOf(reason: TierShiftReason) =
            TierTransition(
                from = ThrottleTier.JUMP_GALACTIC,
                to = ThrottleTier.JUMP_SECTOR,
                reason = reason,
                requiresCharge = false,
            )
        assertTrue(
            "航点降档保留速度",
            transitionOf(TierShiftReason.WAYPOINT_DESCENT).keepsForwardSpeed,
        )
        assertTrue(
            "逼近降档保留速度",
            transitionOf(TierShiftReason.APPROACH_DESCENT).keepsForwardSpeed,
        )
        assertTrue(
            "距离降档阶梯保留速度（旧实现漏了这一条）",
            transitionOf(TierShiftReason.DISTANCE_DESCENT).keepsForwardSpeed,
        )
        assertFalse(
            "玩家自己拉杆降档才归零",
            transitionOf(TierShiftReason.DOWN_LEVER).keepsForwardSpeed,
        )
        assertFalse(
            "没有迁移时不存在'保留速度'这回事",
            TierTransition.NONE.keepsForwardSpeed,
        )
    }
}
