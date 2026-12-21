package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线执行器的回归锁：阶段序列、停靠后是否起飞、跳过口径。
 *
 * 为什么值得单测：航线真正的风险不是"飞行控制"，而是**游标与阶段错一拍** ——
 * 最后一个航点误起飞、扫描超时后卡在 DESCENDING、导航失败原地打转。
 * 这些在模拟器上都表现为"船不动了"，与飞行控制故障分不开。
 *
 * 2026-11-22（A1）起，"到达航点"不再靠摆位：阶段从 `SEEKING` 起步，
 * 由遥测确认到达（[RouteRunner.noteArrived]）。
 */
class RouteRunnerTest {

    private fun twoLandPlan() = RoutePlan(
        listOf(
            RouteTarget("谷神星", latitudeDegrees = 0.0, longitudeDegrees = 0.0),
            RouteTarget("地球", latitudeDegrees = 30.5, longitudeDegrees = 114.3),
        ),
    )

    @Test
    fun `两个航点按到达降落起飞再到达推进`() {
        val runner = RouteRunner(twoLandPlan())

        assertTrue(runner.start())
        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertEquals("谷神星", runner.current?.bodyLabel)

        runner.noteArrived()
        assertEquals(RouteRunPhase.WAITING_SITE, runner.phase)

        // 判定可落只表达"该请求降落"，阶段仍停在等落点，等产品受理。
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = true))
        assertEquals(RouteRunPhase.WAITING_SITE, runner.phase)
        runner.noteLandingStarted()
        assertEquals(RouteRunPhase.DESCENDING, runner.phase)

        assertTrue(runner.noteDocked())
        assertEquals(RouteRunPhase.TAKING_OFF, runner.phase)

        runner.noteTakeoffFinished()
        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertEquals(1, runner.currentIndex)
        assertEquals("地球", runner.current?.bodyLabel)

        runner.noteArrived()
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = true))
        runner.noteLandingStarted()

        assertFalse(runner.noteDocked())
        assertTrue(runner.isFinished)
        assertEquals(RouteRunPhase.FINISHED, runner.phase)
        // 游标停在最后一个航点上（落地即结束，不再 advance）：状态行还能显示"在哪儿结束"。
        assertEquals(1, runner.currentIndex)
        assertEquals("地球", runner.current?.bodyLabel)
    }

    @Test
    fun `最后一个航点停靠后不再要求起飞`() {
        val runner = RouteRunner(RoutePlan(listOf(RouteTarget("地球"))))
        runner.start()
        runner.noteArrived()
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = true))
        runner.noteLandingStarted()

        assertFalse(runner.noteDocked())
        assertTrue(runner.isFinished)
        assertEquals("地球", runner.current?.bodyLabel)
    }

    @Test
    fun `产品拒绝降落后仍停在等落点并累计等待`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()
        runner.noteArrived()

        // 可落但产品没受理（没有调 noteLandingStarted）：阶段必须留在 WAITING_SITE 以便重试。
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 2.0, canRequestApproach = true))
        assertEquals(RouteRunPhase.WAITING_SITE, runner.phase)
        assertEquals(2.0, runner.siteWaitSeconds, 1e-9)

        // 再等一帧仍可重试；累计时间继续走，所以产品一直拒绝时会超时跳到下一点，而不是永远重试。
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 2.0, canRequestApproach = true))
        assertEquals(4.0, runner.siteWaitSeconds, 1e-9)
    }

    @Test
    fun `不具备请求前提时不请求并累计等待秒数`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()
        runner.noteArrived()

        assertFalse(runner.noteSiteAssessment(deltaSeconds = 2.5, canRequestApproach = false))
        assertEquals(RouteRunPhase.WAITING_SITE, runner.phase)
        assertEquals(2.5, runner.siteWaitSeconds, 1e-9)

        // 非有限 / 非正的帧长不能把计时推进（避免一帧卡死被当成等够超时）
        assertFalse(runner.noteSiteAssessment(deltaSeconds = Double.NaN, canRequestApproach = false))
        assertFalse(runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = false))
        assertEquals(2.5, runner.siteWaitSeconds, 1e-9)
    }

    @Test
    fun `等落点超时跳过当前点并回到寻的`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()
        runner.noteArrived()

        runner.noteSiteTimeout(RouteSkipReason.NOT_LANDABLE)

        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertEquals(1, runner.currentIndex)
        assertEquals("地球", runner.current?.bodyLabel)
        assertEquals(1, runner.skippedWaypoints.size)
        assertEquals(RouteSkipReason.NOT_LANDABLE, runner.skippedWaypoints[0].reason)
    }

    @Test
    fun `导航失败跳过当前点且不进入等落点`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()

        runner.noteNavigationFailed(RouteSkipReason.UNREACHABLE)

        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertEquals(1, runner.currentIndex)
        assertEquals(0.0, runner.siteWaitSeconds, 0.0)
        assertEquals(RouteSkipReason.UNREACHABLE, runner.skippedWaypoints[0].reason)
    }

    @Test
    fun `接近被取消时按产品原因跳过当前点`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()
        runner.noteArrived()
        assertTrue(runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = true))
        runner.noteLandingStarted()

        runner.noteDescentAborted(RouteSkipReason.APPROACH_ABORTED)

        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertEquals(1, runner.currentIndex)
        assertEquals(RouteSkipReason.APPROACH_ABORTED, runner.skippedWaypoints[0].reason)
    }

    @Test
    fun `空航线启动即结束`() {
        val runner = RouteRunner()

        assertFalse(runner.start())
        assertTrue(runner.isFinished)
        assertEquals(RouteRunPhase.FINISHED, runner.phase)
        assertNull(runner.current)
    }

    @Test
    fun `阶段外的重复事件不跳点`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()

        // 还没到航点就收到"已停靠" / "该请求"：组合根重复派发时必须无副作用。
        assertFalse(runner.noteDocked())
        assertFalse(runner.noteSiteAssessment(deltaSeconds = 1.0, canRequestApproach = true))
        assertEquals(0, runner.currentIndex)
        assertEquals(RouteRunPhase.SEEKING, runner.phase)
    }

    /**
     * 审查 #13 的锁：起飞超时**结束航线并记录原因**，不跳过航点。
     *
     * 那一站已经成功停靠，记成"跳过"会与事实相反；继续跑又会被停靠闸拒掉所有意图。
     */
    @Test
    fun `起飞超时结束航线并记录原因`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()
        runner.noteArrived()
        runner.noteSiteAssessment(deltaSeconds = 0.0, canRequestApproach = true)
        runner.noteLandingStarted()
        runner.noteDocked()

        runner.noteTakeoffTimeout(RouteSkipReason.TAKEOFF_TIMEOUT)

        assertTrue(runner.isFinished)
        assertEquals(RouteSkipReason.TAKEOFF_TIMEOUT, runner.abortReason)
        assertTrue("停靠成功的航点不能被记成跳过", runner.skippedWaypoints.isEmpty())
        // 游标停在原航点：状态行还要能显示"结束在哪一站"。
        assertEquals(0, runner.currentIndex)
    }

    /** 起飞超时只在 [RouteRunPhase.TAKING_OFF] 生效，其它阶段重复派发无副作用。 */
    @Test
    fun `非起飞阶段的起飞超时被忽略`() {
        val runner = RouteRunner(twoLandPlan())
        runner.start()

        runner.noteTakeoffTimeout(RouteSkipReason.TAKEOFF_TIMEOUT)

        assertEquals(RouteRunPhase.SEEKING, runner.phase)
        assertNull(runner.abortReason)
        assertEquals(0, runner.currentIndex)
    }
}
