package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 档位状态机与 [FlightSession] 的接线单测。
 *
 * 这里验的不是"规则对不对"（那在 `TierControllerTest`），而是**接线顺序对不对**：
 * 判档用的是上一帧的实际速度而不是目标速度、换档后输入立刻按新档位重新解释。
 * 接线错了的典型症状是"推到底当帧就跳到超巡"，规则单测全过也发现不了。
 */
class FlightSessionTierTest {

    /** 模拟 60 fps 的一帧。 */
    private val frame = 1f / 60f

    @Test
    fun `推力杆在行程零点时飞船不动`() {
        val session = FlightSession()
        repeat(60) { session.advanceBy(frame) }
        assertEquals(0f, session.state.value.velocity.magnitude(), 0.5f)
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
    }

    @Test
    fun `推到底会加速到亚光速上限`() {
        val session = FlightSession()
        // 0.75 = 正中（零速）到顶端的一半行程：平方曲线下约为上限的 29%
        session.setThrottleLever(0.75f)
        repeat(120) { session.advanceBy(frame) }
        assertTrue(
            "推一半行程应该明显加速（上限 ${ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND} km/s，" +
                "实际 ${session.state.value.velocity.forwardKmPerSecond}）",
            session.state.value.velocity.forwardKmPerSecond >
                ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND * 0.2,
        )
    }

    @Test
    fun `推力杆正中是零速`() {
        // 负责人 2026-11-01 12:50 的明确要求：默认杆位在正中、且速度为 0。
        // 这条断言同时守住"默认值"与"映射"，改任一处都会挂。
        val session = FlightSession()
        assertEquals(
            "默认杆位必须在正中",
            ThrottleLever.ZERO_SPEED_POSITION,
            session.throttleLever(),
            1e-6f,
        )
        repeat(180) { session.advanceBy(frame) }
        assertTrue(
            "杆位在正中时不应产生速度，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.magnitude() < 1f,
        )
    }

    @Test
    fun `推到底并且等速度爬满才升到超巡`() {
        val session = FlightSession()
        session.setThrottleLever(1f)
        // 先只推进很短时间：速度远没爬满，必须还在亚光速
        repeat(10) { session.advanceBy(frame) }
        assertEquals("越界档不是瞬移，要先加速", ThrottleTier.SUBLIGHT, session.tier())

        // 一直推进到升档（加速度斜坡满行程 2.6 s 爬满，再加 1.8 s 按住）
        var frames = 0
        while (session.tier() == ThrottleTier.SUBLIGHT && frames < 600) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
        val transition = session.lastTierTransition()
        assertNotNull(transition)
        assertEquals(TierShiftReason.OVERDRIVE_UPSHIFT, transition!!.reason)
        assertTrue("升档应该发生在 1–5 s 内，实际 $frames 帧", frames in 30..360)

        // 换档后滑块位置不变，但代表的速度换成超巡量程：速度应快速越过 0.01c
        repeat(120) { session.advanceBy(frame) }
        assertTrue(
            "升到超巡后速度应远超亚光速上限，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.forwardKmPerSecond >
                ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND * 2,
        )
    }

    @Test
    fun `升到超巡后拉到底部是降档而不是后退`() {
        val session = FlightSession()
        session.setThrottleLever(1f)
        var frames = 0
        while (session.tier() == ThrottleTier.SUBLIGHT && frames < 600) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())

        // 拉到降档档位（0~0.03），按住一秒才降档（DOWNSHIFT_STEP_SECONDS）
        session.setThrottleLever(0.01f)
        repeat(70) { session.advanceBy(frame) }
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
        assertEquals(TierShiftReason.DOWN_LEVER, session.lastTierTransition()!!.reason)
    }

    @Test
    fun `降档后前进速度必须落回新档量级（回归：1e20 km-s 卡死）`() {
        // 2026-11-01 模拟器实测缺陷：从星系团跃迁连降到亚光速后，
        // 速度仍停在 1.2×10²⁰ km/s，25 s 内一个数字没动（Float ULP 8.8e12 吃掉了 115 km/s 的步长）。
        // 修复有两条：① 速度分量改 Double；② 降档时把速度重标定到新档。
        // 这条用例同时守住两者：只要速度没落回亚光速量级就会挂。
        val session = FlightSession()
        session.setThrottleLever(1f)
        var seconds = 0f
        while (session.tier() != ThrottleTier.JUMP_CLUSTER && seconds < 60f) {
            session.advanceBy(frame)
            seconds += frame
        }
        assertEquals(ThrottleTier.JUMP_CLUSTER, session.tier())
        assertTrue(
            "升到最高档后速度必须远超亚光速量级，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            // 阈值取 1e16：升档那一帧速度还在从**上一档**的量级往上爬（星系档上限约 1.9×10¹⁷），
            // 不是当场就落在团跃迁档的量级里。旧上限高 10 倍时这一帧能到 1e18，所以写死了 1e18；
            // 上限压到 1/10 之后那一帧只剩约 4×10¹⁷，前一个量级才是这条断言真正要守住的东西。
            session.state.value.velocity.forwardKmPerSecond > 1e16,
        )

        // 拉到降档档位，逐级降到底（一档一秒，四档约 4 s）
        session.setThrottleLever(0f)
        repeat(400) { session.advanceBy(frame) }
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
        assertTrue(
            "降到底后速度必须回到亚光速量级，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.forwardKmPerSecond <=
                ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND * 1.01,
        )

        // 杆位回正中：必须真的降到 0，而不是"降得极慢"
        session.setThrottleLever(ThrottleLever.ZERO_SPEED_POSITION)
        repeat(180) { session.advanceBy(frame) }
        assertTrue(
            "杆位回正中后必须停住，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.magnitude() < 1f,
        )
    }

    @Test
    fun `降档那一帧前进速度直接归零`() {
        // 负责人 2026-11-01 明确：从恒星系巡航降档到低速的**瞬间**速度应该是 0，
        // 然后按杆位重新加速 / 减速（不是"接过旧档的速度慢慢降"）。
        val session = FlightSession()
        session.setThrottleLever(1f)
        var seconds = 0f
        while (session.tier() != ThrottleTier.SUPERCRUISE && seconds < 60f) {
            session.advanceBy(frame)
            seconds += frame
        }
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
        assertTrue(
            "超巡中应已有可观速度，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.forwardKmPerSecond > 1000.0,
        )

        // 拉到降档档位：按住 DOWNSHIFT_STEP_SECONDS 后降一档
        session.setThrottleLever(0.01f)
        var guard = 0
        while (session.tier() != ThrottleTier.SUBLIGHT && guard < 600) {
            session.advanceBy(frame)
            guard++
        }
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
        // 关键断言：降档那一帧的速度必须已经是 0（下一帧才由斜坡重新起步）
        assertEquals(
            "降档后前进速度必须归零，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            0.0,
            session.state.value.velocity.forwardKmPerSecond,
            1e-9,
        )
    }

    @Test
    fun `杆停在降档档位时保持速度不变（不继续刹到零、也不后退）`() {
        // 负责人 2026-11-01：「油门在降档档位时，则保持速度不变」。
        // 亚光速下这一段既不能降档，也不该被读成"反向满推"或"刹到零"。
        val session = FlightSession()
        session.setThrottleLever(0.75f)
        repeat(180) { session.advanceBy(frame) }
        val cruising = session.state.value.velocity.forwardKmPerSecond
        assertTrue(
            "先得真的跑起来（上限 ${ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND} km/s，实际 $cruising）",
            cruising > ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND * 0.2,
        )

        session.setThrottleLever(0f)
        repeat(180) { session.advanceBy(frame) }
        assertEquals(
            "杆停在降档档位时速度必须保持不变，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            cruising,
            session.state.value.velocity.forwardKmPerSecond,
            1e-6,
        )
        assertEquals("亚光速已是最低档，档位不该变", ThrottleTier.SUBLIGHT, session.tier())
    }

    @Test
    fun `降档后按杆位重新加速（不是停在零）`() {
        val session = FlightSession()
        session.setThrottleLever(1f)
        var seconds = 0f
        while (session.tier() != ThrottleTier.SUPERCRUISE && seconds < 60f) {
            session.advanceBy(frame)
            seconds += frame
        }
        session.setThrottleLever(0.01f)
        var guard = 0
        while (session.tier() != ThrottleTier.SUBLIGHT && guard < 600) {
            session.advanceBy(frame)
            guard++
        }
        // 杆推到亚光速前进行程的一半：降档归零后应重新加速
        session.setThrottleLever(0.75f)
        repeat(120) { session.advanceBy(frame) }
        assertTrue(
            "降档后按杆位应重新加速，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.forwardKmPerSecond >
                ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND * 0.2,
        )
    }

    @Test
    fun `降档逐级进行，不会一帧连降到底`() {
        // 缺陷现场：JUMP_CLUSTER → JUMP_GALAXY → JUMP_SYSTEM → SUPERCRUISE → SUBLIGHT
        // 全在 55 ms 内完成（日志 15:46:01.481 → .536）。
        val session = FlightSession()
        session.setTier(ThrottleTier.JUMP_CLUSTER)
        session.setThrottleLever(0f)

        // 前半秒：还停在原档（按住时长没满）
        repeat(30) { session.advanceBy(frame) }
        assertEquals("半秒内不该降档", ThrottleTier.JUMP_CLUSTER, session.tier())

        // 再半秒：只降**一档**，不是一路到底
        repeat(30) { session.advanceBy(frame) }
        assertEquals("按住满一秒只降一档", ThrottleTier.JUMP_GALAXY, session.tier())
    }

    @Test
    fun `一路推到底升到最高档要十几秒而不是瞬间连升`() {
        // 需求原文：「当前无限加速的升档速度太快」。
        // 一档的时间 = 加速度斜坡爬满（FULL_RAMP_SECONDS 2.6 s）+ 越界档按住 1.8 s ≈ 4.4 s，
        // 四跳合计约 17 s。上限放到 30 s 是给读数余量，不是"允许更慢"。
        val session = FlightSession()
        session.setThrottleLever(1f)
        var seconds = 0f
        while (session.tier() != ThrottleTier.JUMP_CLUSTER && seconds < 60f) {
            session.advanceBy(frame)
            seconds += frame
        }
        assertEquals("必须能一路升到最高档", ThrottleTier.JUMP_CLUSTER, session.tier())
        assertTrue("四跳至少要 12 s，实际 ${seconds}s", seconds >= 12f)
        assertTrue("四跳不应超过 30 s，实际 ${seconds}s", seconds <= 30f)
    }

    @Test
    fun `升档按住进度会在途中给出 0 到 1 之间的值`() {
        // 界面靠这个值画进度条：全程只有 0 或 1 就说明它没在逐帧累计
        val session = FlightSession()
        session.setThrottleLever(1f)
        var sawPartial = false
        repeat(600) {
            session.advanceBy(frame)
            val fraction = session.overdriveHoldFraction()
            if (fraction > 0.05f && fraction < 0.95f) sawPartial = true
        }
        assertTrue("应当出现中间进度（证明是「按住」而不是一帧判定）", sawPartial)
    }

    @Test
    fun `超巡的行程零点不是零速度（需求：超巡永远不为零）`() {
        val session = FlightSession()
        session.setTier(ThrottleTier.SUPERCRUISE)
        session.setThrottleLever(ThrottleLever.ZERO_SPEED_POSITION)
        repeat(180) { session.advanceBy(frame) }
        val speed = session.state.value.velocity.forwardKmPerSecond
        assertTrue(
            "超巡行程零点应是 0.001c ≈ 300 km/s，实际 $speed",
            speed > ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND * 0.9f,
        )
    }

    @Test
    fun `前后按钮仍然有效（叠加在滑块速度上）`() {
        val session = FlightSession()
        // 滑块在行程零点（0 速度），只靠按钮前进
        session.press(FlightOperation.FORWARD)
        repeat(120) { session.advanceBy(frame) }
        assertTrue(
            "按钮应给出巡航速度量级，实际 ${session.state.value.velocity.forwardKmPerSecond}",
            session.state.value.velocity.forwardKmPerSecond > FlightDynamics.CRUISE_SPEED_KM_PER_SECOND * 0.5f,
        )
    }

    @Test
    fun `全停把推力杆收回行程零点，飞船才真的停住`() {
        // 行为依据：推力杆不回弹，"只松手"停不下来 —— 杆停在 0.9 就等于还在要高速。
        // 这个测试同时守住"杆位被收回"和"速度真的到 0"两件事，缺一件都是危险缺陷。
        val session = FlightSession()
        session.setThrottleLever(0.9f)
        repeat(120) { session.advanceBy(frame) }
        session.press(FlightOperation.STOP)
        assertEquals(
            "全停必须把杆位收回到本档行程零点",
            ThrottleLever.ZERO_SPEED_POSITION,
            session.throttleLever(),
            1e-6f,
        )
        // 一阶逼近是渐近收敛（转速 λ = 1 − e^(−dt/τ)），3 s 后还剩几 km/s，
        // 所以给 7 s：此时残速远低于 isStationary 的 1 km/s 判据。
        repeat(420) { session.advanceBy(frame) }
        assertTrue("全停后应停住，实际 ${session.state.value.velocity.forwardKmPerSecond}", session.state.value.isStationary(tolerance = 1f))
    }

    @Test
    fun `同档 setTier 不归零速度（撞停必须另走通道）`() {
        // 这条锁的是 `haltForwardSpeed` 存在的原因：表面刷回时玩家常在亚光速，
        // `setTier(SUBLIGHT)` 是同档调用，`wasHigher == false` → 速度原样保留。
        // 曾经因此把"撞停"写成了同档 setTier，实际什么都没做。
        val session = FlightSession()
        session.setThrottleLever(0.75f)
        repeat(120) { session.advanceBy(frame) }
        val before = session.state.value.velocity.forwardKmPerSecond
        assertTrue("前置：必须先有明显速度，实际 $before", before > 1.0)

        session.setTier(ThrottleTier.SUBLIGHT)

        assertEquals(
            "同档 setTier 必须保持速度（这正是撞停要另走通道的原因）",
            before,
            session.state.value.velocity.forwardKmPerSecond,
            1e-6,
        )
    }

    @Test
    fun `撞停归零前进速度且不动档位与杆位`() {
        val session = FlightSession()
        session.setThrottleLever(0.75f)
        repeat(120) { session.advanceBy(frame) }
        val leverBefore = session.throttleLever()
        val tierBefore = session.tier()
        assertTrue(session.state.value.velocity.forwardKmPerSecond > 1.0)

        session.haltForwardSpeed()

        assertEquals(0.0, session.state.value.velocity.forwardKmPerSecond, 1e-9)
        assertEquals("撞停不该动档位", tierBefore, session.tier())
        assertEquals("撞停不该动杆位", leverBefore, session.throttleLever(), 1e-6f)
    }

    @Test
    fun `逃逸锥只放行到超巡，不会在地表起跳跃迁`() {
        // 2026-11-03 模拟器实测：贴地背对恒星推到越界档 → 升到 JUMP_SYSTEM →
        // 自动对准把船头转向目标（偏了 30.7°）→ 逃逸锥当帧失效 → 又被压回亚光速并中止跃迁。
        // 所以锥内只能升到超巡：跃迁必须等飞出干扰范围。
        val session = FlightSession()
        session.setSurfaceInterference(active = true, escapeAligned = true)
        session.setThrottleLever(1f)

        var seconds = 0f
        while (session.tier() == ThrottleTier.SUBLIGHT && seconds < 20f) {
            session.advanceBy(frame)
            seconds += frame
        }
        assertEquals("锥内应当能升到超巡", ThrottleTier.SUPERCRUISE, session.tier())

        // 再按住 20 s 也不许进跃迁档
        repeat(1_200) { session.advanceBy(frame) }
        assertEquals("锥内不许起跳跃迁", ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `逃逸锥外仍然完全禁止升档`() {
        val session = FlightSession()
        session.setSurfaceInterference(active = true, escapeAligned = false)
        session.setUpshiftLocked(true)
        session.setThrottleLever(1f)
        repeat(1_200) { session.advanceBy(frame) }
        assertEquals("锥外 20 s 推到底也必须留在亚光速", ThrottleTier.SUBLIGHT, session.tier())
    }
}

