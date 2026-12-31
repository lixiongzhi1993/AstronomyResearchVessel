package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.readout.statusText
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跃迁时间线的单测：对齐 0.6 s → 充能 3.0 s → 跃迁 → 10 s 倒计时 → 抵达。
 *
 * ## 为什么全部用 0.1 s 步长推进
 *
 * [WarpTransit] 与 `FlightDynamics` 一样把单步 `dt` 截断到 0.1 s
 * （切后台回来的大 dt 不能让时间线瞬移）。所以"一次 tick 3 秒"不算 3 秒 ——
 * 单测必须用真实步长，否则会得出"充能是瞬间完成"的错误结论。
 */
class WarpTransitTest {

    /** 与动力学同量级的固定步长。 */
    private val step = 0.1f

    private fun target(distanceLightYears: Double = 1.0e8): WarpTarget =
        WarpTarget(
            id = "C1",
            name = "Abell 1656",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = Vec3(0f, 0f, -1f),
            distanceLightYears = distanceLightYears,
        )

    /** 推进 [seconds] 秒（按 0.1 s 一步）。 */
    private fun WarpTransit.advance(seconds: Float, remainingSeconds: Double? = null): WarpEvent {
        var last = WarpEvent.NONE
        var elapsed = 0f
        while (elapsed < seconds - 1e-6f) {
            val event = tick(step, remainingSeconds)
            if (event != WarpEvent.NONE) last = event
            elapsed += step
        }
        return last
    }

    @Test
    fun `锁定目标本身不开始跃迁`() {
        val transit = WarpTransit()
        assertTrue(transit.setTarget(target()))
        assertEquals(WarpPhase.IDLE, transit.phase)
        assertTrue("只是看到目标，还没推到底", transit.hasTarget)
    }

    @Test
    fun `对齐 0_6 秒后进入充能`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        assertTrue(transit.begin(requiresCharge = true))

        transit.advance(0.5f)
        assertEquals(WarpPhase.ALIGNING, transit.phase)
        transit.advance(0.2f)
        assertEquals(WarpPhase.CHARGING, transit.phase)
    }

    @Test
    fun `充能满 3 秒才发出完成事件`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)

        // 对齐 0.6 s + 充能 2.9 s：还没完成
        val early = transit.advance(0.6f + 2.9f)
        assertEquals(WarpPhase.CHARGING, transit.phase)
        assertEquals(WarpEvent.NONE, early)

        // 再 0.1 s 冲过 3.0 s 门槛
        val finished = transit.advance(0.2f)
        assertEquals(WarpPhase.TRANSIT, transit.phase)
        assertEquals(WarpEvent.CHARGE_COMPLETE, finished)
    }

    @Test
    fun `充能进度在 0 到 1 之间`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.advance(0.7f)
        val quarter = transit.chargeProgress
        assertTrue("刚进充能时应接近 0，实际 $quarter", quarter < 0.2f)
        transit.advance(3.0f)
        assertEquals(1f, transit.chargeProgress, 1e-4f)
    }

    @Test
    fun `不需要充能时对齐完直接进跃迁`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        assertEquals(WarpPhase.TRANSIT, transit.phase)
        assertFalse(transit.isChargingUp)
    }

    @Test
    fun `剩余时间超过 10 秒时不给倒计时`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = 120.0)
        assertNull("还不该出现倒计时", transit.countdownSeconds)
    }

    @Test
    fun `剩余时间进入 10 秒只是补偿阶段，不开退出窗口`() {
        // 2026-11-02 修正：窗口不是"剩余时间 ≤ 10 s"，而是"加载完成 + 时间距离对上"
        // 之后才开的固定 10 秒计时器。剩余 8.4 s 只是说明还在飞。
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = 8.4)
        assertNull("还在匹配速度与距离，窗口不该打开", transit.countdownSeconds)
        assertTrue("应标记为补偿阶段", transit.awaitingDistanceMatch)
        assertEquals(8.4, transit.matchingSecondsLeft!!, 1e-9)
        assertFalse("补偿阶段拉杆不算到站", transit.isWithinCaptureWindow)
    }

    @Test
    fun `时间距离对上后打开 10 秒退出窗口`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = 0.05)
        val opening = transit.tick(step, remainingSeconds = -0.01)
        assertEquals("开窗那一帧不判到站", WarpEvent.NONE, opening)
        assertEquals(WarpPhase.TRANSIT, transit.phase)
        assertEquals(WarpTransit.COUNTDOWN_SECONDS, transit.countdownSeconds!!, 1e-9)
        assertTrue("窗口内可以拉杆抵达", transit.isWithinCaptureWindow)
        assertFalse(transit.awaitingDistanceMatch)
    }

    @Test
    fun `窗口打开后减速不会把窗口关掉`() {
        // 这正是旧实现的 bug：窗口按"距离 ÷ 当前速度"现算，玩家一拉杆减速，
        // 剩余时间变大、窗口消失，于是只有归零那一瞬间能退出跃迁
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = -0.01)
        assertEquals(WarpPhase.TRANSIT, transit.phase)

        // 玩家减速到"剩余 400 s"：窗口必须还在，并且只按时间走
        val before = transit.countdownSeconds!!
        transit.tick(step, remainingSeconds = 400.0)
        assertTrue("窗口必须闩住", transit.isWithinCaptureWindow)
        assertEquals("窗口只按时间递减", before - step, transit.countdownSeconds!!, 1e-6)
    }

    @Test
    fun `退出窗口走完自动抵达`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = -0.01)
        // 窗口 10 s：9.8 s 后仍在跃迁中
        transit.advance(WarpTransit.COUNTDOWN_SECONDS.toFloat() - 0.2f)
        assertEquals(WarpPhase.TRANSIT, transit.phase)
        assertTrue(transit.isWithinCaptureWindow)
        assertEquals("只剩 0.2 s", 0.2, transit.countdownSeconds!!, 1e-4)
        assertEquals("还没到点", WarpEvent.NONE, transit.tick(step, remainingSeconds = -0.01))
        val event = transit.tick(step, remainingSeconds = -0.01)
        assertEquals(WarpEvent.ARRIVED, event)
        assertEquals(WarpPhase.ARRIVED, transit.phase)
        assertEquals(0.0, transit.countdownSeconds!!, 0.0)
        assertFalse("到站后窗口必须关掉", transit.isWithinCaptureWindow)
    }

    @Test
    fun `充能期间越过目标记为错过`() {
        val transit = WarpTransit()
        transit.setTarget(target(distanceLightYears = 0.001))
        transit.begin(requiresCharge = true)
        val event = transit.tick(step, remainingSeconds = -1.0)
        assertEquals(WarpEvent.MISSED, event)
        assertEquals(WarpPhase.MISSED, transit.phase)
    }

    @Test
    fun `跃迁进行中不能换目标`() {
        // 3 秒充能里目标跳来跳去，玩家永远不知道自己在等什么
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.advance(0.7f)
        assertFalse(transit.setTarget(target(distanceLightYears = 2e8)))
        assertEquals("Abell 1656", transit.target?.name)
    }

    @Test
    fun `主动取消回到空闲`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.advance(1.0f)
        assertTrue(transit.abort())
        assertEquals(WarpPhase.IDLE, transit.phase)
        assertNull(transit.target)
    }

    @Test
    fun `空闲状态取消是空操作`() {
        val transit = WarpTransit()
        assertFalse(transit.abort())
    }

    // ---- 航点不开退出窗口 / 半路取消保留锁定（2026-11-15，BUG-0098）----

    @Test
    fun `航点到站不开 10 秒窗口而是直接抵达`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        assertTrue(transit.isInTransit)
        val event =
            transit.tick(
                deltaSeconds = step,
                remainingSeconds = 0.0,
                targetReady = true,
                exitWindowAllowed = false,
            )
        assertEquals("航点必须当帧判到站", WarpEvent.ARRIVED, event)
        assertNull("航点不允许出现 10 秒倒计时", transit.countdownSeconds)
        assertFalse("航点不是可捕获窗口", transit.isWithinCaptureWindow)
    }

    @Test
    fun `最终行星系到站仍然开 10 秒窗口`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        val event =
            transit.tick(
                deltaSeconds = step,
                remainingSeconds = 0.0,
                targetReady = true,
                exitWindowAllowed = true,
            )
        assertEquals("开窗那一帧不判到站", WarpEvent.NONE, event)
        assertNotNull("最终下行必须有 10 秒退出窗口", transit.countdownSeconds)
        assertTrue(transit.isWithinCaptureWindow)
    }

    @Test
    fun `半路取消保留锁定与显示目标`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        assertTrue(transit.abort(retainTarget = true))
        assertEquals(WarpPhase.IDLE, transit.phase)
        assertEquals("半路跳出不是三条解绑之路之一", "Abell 1656", transit.target?.name)
        assertEquals("导航仍要能报出锁的是谁", "Abell 1656", transit.navigationTarget?.name)
    }

    @Test
    fun `取消时不保留锁定则清空目标`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        assertTrue(transit.abort())
        assertNull(transit.target)
        assertNull(transit.navigationTarget)
    }

    @Test
    fun `航点续飞之后导航仍报最初锁定的结构`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = 0.0, targetReady = true, exitWindowAllowed = false)
        val child =
            WarpTarget(
                id = "G1",
                name = "NGC 4889",
                kind = WarpTargetKind.GALAXY,
                direction = Vec3(1f, 0f, 0f),
                distanceLightYears = 1.0,
                parentId = "C1",
            )
        assertTrue(transit.continueTo(child))
        assertEquals("飞行目标换成子结构", "NGC 4889", transit.target?.name)
        assertEquals("导航仍报玩家锁的那座结构", "Abell 1656", transit.navigationTarget?.name)
        assertEquals(child.direction, transit.navigationTarget?.direction)
        assertEquals(child.distanceLightYears, transit.navigationTarget!!.distanceLightYears, 0.0)
        assertTrue("续飞不重新充能", transit.isInTransit)
        assertNull("续飞不开退出窗口", transit.countdownSeconds)
    }

    @Test
    fun `没有目标时 begin 无效`() {
        val transit = WarpTransit()
        assertFalse(transit.begin(requiresCharge = true))
        assertEquals(WarpPhase.IDLE, transit.phase)
    }

    @Test
    fun `充能中 isChargingUp 为真 跃迁中为假`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.advance(0.7f)
        assertTrue("充能阶段必须挂起档位", transit.isChargingUp)
        transit.advance(3.0f)
        assertFalse(transit.isChargingUp)
        assertTrue(transit.isInTransit)
    }

    @Test
    fun `状态文本在充能阶段写出秒数`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.advance(0.8f)
        assertTrue("应显示充能秒数：${transit.statusText()}", transit.statusText().contains("充能"))
    }

    @Test
    fun `目标天体没加载好时不给倒计时也不判到站`() {
        // 负责人 2026-11-01：全速跃迁要等目标位置天体**加载完成**才进入完成倒计时。
        // 否则会出现"倒计时走完了、窗外一颗星都没有"
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)

        val waiting = transit.tick(step, remainingSeconds = 3.0, targetReady = false)
        assertEquals("门没开就不该有倒计时", WarpEvent.NONE, waiting)
        assertNull(transit.countdownSeconds)
        assertTrue("应标记为等待加载", transit.awaitingTargetLoad)
        assertEquals("相位仍停在跃迁途中", WarpPhase.TRANSIT, transit.phase)

        val zeroButNotReady = transit.tick(step, remainingSeconds = -0.01, targetReady = false)
        assertEquals("剩余已归零也不许开窗", WarpEvent.NONE, zeroButNotReady)
        assertEquals(WarpPhase.TRANSIT, transit.phase)
        assertNull("天体没好就没有窗口", transit.countdownSeconds)

        // 加载完成：距离已经对上 ⇒ 当帧开窗（10 s），而不是直接判到站
        val opened = transit.tick(step, remainingSeconds = -0.01, targetReady = true)
        assertEquals("就绪后开退出窗口", WarpEvent.NONE, opened)
        assertFalse("开窗后不再等加载", transit.awaitingTargetLoad)
        assertEquals(WarpTransit.COUNTDOWN_SECONDS, transit.countdownSeconds!!, 1e-9)
        assertTrue(transit.isWithinCaptureWindow)
    }

    @Test
    fun `加载完成后还要等速度距离匹配，窗口不会提前打开`() {
        // 需求原文：目标天体加载完成后还有一段"速度距离匹配补偿时间"，可能为 0
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)

        transit.tick(step, remainingSeconds = 42.0, targetReady = true)
        assertTrue(transit.awaitingDistanceMatch)
        assertNull("补偿阶段没有窗口", transit.countdownSeconds)

        transit.tick(step, remainingSeconds = 0.2, targetReady = true)
        assertTrue("还差 0.2 s，窗口仍不开", transit.awaitingDistanceMatch)
        assertNull(transit.countdownSeconds)

        transit.tick(step, remainingSeconds = 0.0, targetReady = true)
        assertFalse("对上后离开补偿阶段", transit.awaitingDistanceMatch)
        assertNotNull("对上后开窗", transit.countdownSeconds)
    }

    @Test
    fun `越过后可以换到更大一级结构并清掉越过标记`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        transit.tick(step, remainingSeconds = -0.01)
        // 窗口走完自动到站，才有"越界档不减速 ⇒ 越过"这个判定
        transit.advance(WarpTransit.COUNTDOWN_SECONDS.toFloat() + 0.2f, remainingSeconds = -0.01)
        assertEquals(WarpPhase.ARRIVED, transit.phase)
        assertTrue("前提：先越过目标", transit.markOvershot())

        val bigger = target(distanceLightYears = 2e8)
        assertTrue("越过之后允许换瞄准", transit.relaunchTo(bigger))
        assertEquals(bigger, transit.target)
        assertFalse("换瞄准同时清掉越过标记", transit.overshot)
        assertEquals("相位仍然是跃迁途中（不重新充能）", WarpPhase.TRANSIT, transit.phase)
        assertNull(transit.countdownSeconds)
    }

    @Test
    fun `没有越过时不能中途换瞄准`() {
        // `setTarget` 的守卫不能被这个新入口放松：充能 3 秒里目标跳来跳去没人受得了
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = false)
        transit.advance(0.7f)
        assertFalse("正常跃迁途中不许换目标", transit.relaunchTo(target(distanceLightYears = 2e8)))
        assertEquals("Abell 1656", transit.target?.name)
    }

    @Test
    fun `非正步长不推进`() {
        val transit = WarpTransit()
        transit.setTarget(target())
        transit.begin(requiresCharge = true)
        transit.tick(0f, null)
        transit.tick(-1f, null)
        assertEquals(WarpPhase.ALIGNING, transit.phase)
        assertEquals(0f, transit.phaseElapsedSeconds, 0f)
    }
}
