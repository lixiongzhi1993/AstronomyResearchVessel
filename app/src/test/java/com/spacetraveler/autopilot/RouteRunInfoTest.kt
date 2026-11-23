package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 执行读数快照的回归锁（缺口 #4）：导航页显示"第几站 / 跳过几次 / 是否结束"全靠它。
 *
 * 用真的 [RouteRunner] 推进阶段，不造假状态 —— 这样阶段机改了而读数没跟上会立刻变红。
 */
class RouteRunInfoTest {

    private fun twoStopPlan() =
        RoutePlan(
            listOf(
                RouteTarget("地球", action = RouteAction.LAND),
                RouteTarget("火星", action = RouteAction.LAND),
            ),
        )

    @Test
    fun `没有执行器时读数是未运行的默认值`() {
        val info = routeRunInfoOf(null as RouteRunner?)

        assertFalse(info.running)
        assertFalse(info.finished)
        assertEquals(0, info.waypointCount)
        assertEquals(-1, info.currentIndex)
        assertNull(info.lastSkipBodyLabel)
        assertNull(info.lastSkipReason)
        assertNull(info.abortReason)
        assertTrue(info.skippedWaypointIndices.isEmpty())
    }

    @Test
    fun `刚启动时是第一站且人读序号从 1 开始`() {
        val runner = RouteRunner(twoStopPlan())
        runner.start()

        val info = routeRunInfoOf(runner)

        assertTrue(info.running)
        assertFalse(info.finished)
        assertEquals("SEEKING", info.phaseLabel)
        assertEquals(1, info.waypointNumber)
        assertEquals(2, info.waypointCount)
        assertEquals(0, info.currentIndex)
    }

    @Test
    fun `跳过一站后序号前进且记下原因与下标`() {
        val runner = RouteRunner(twoStopPlan())
        runner.start()
        runner.noteArrived()
        runner.noteSiteTimeout(RouteSkipReason.SCAN_TIMEOUT)

        val info = routeRunInfoOf(runner)

        assertEquals(2, info.waypointNumber)
        assertEquals(1, info.skippedCount)
        assertEquals(setOf(0), info.skippedWaypointIndices)
        assertEquals("地球", info.lastSkipBodyLabel)
        assertEquals(1, info.currentIndex)
    }

    @Test
    fun `走完后不再算运行且当前下标清掉`() {
        val runner = RouteRunner(RoutePlan(listOf(RouteTarget("地球"))))
        runner.start()
        runner.noteArrived()
        runner.noteLandingStarted()
        // 最后一个航点停靠 = 航线结束（不会再去起飞）
        runner.noteDocked()

        val info = routeRunInfoOf(runner)

        assertFalse(info.running)
        assertTrue(info.finished)
        assertEquals("FINISHED", info.phaseLabel)
        assertEquals(1, info.waypointNumber)
        assertEquals(1, info.waypointCount)
        assertEquals(-1, info.currentIndex)
    }

    @Test
    fun `起飞超时结束时读数带提前结束原因`() {
        val runner = RouteRunner(twoStopPlan())
        runner.start()
        runner.noteArrived()
        runner.noteLandingStarted()
        runner.noteDocked()
        runner.noteTakeoffTimeout(RouteSkipReason.TAKEOFF_TIMEOUT)

        val info = routeRunInfoOf(runner)

        assertTrue(info.finished)
        assertFalse(info.running)
        assertEquals(RouteSkipReason.TAKEOFF_TIMEOUT, info.abortReason)
        // 停靠成功的那一站不算"跳过"：读数里跳过数必须是 0（A4 / 审查 #13）
        assertEquals(0, info.skippedCount)
    }
}

