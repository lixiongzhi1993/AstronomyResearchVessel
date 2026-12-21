package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线游标的回归锁：前进、跳过、走完、重发事件不跳点。
 *
 * 重点锁两条**容易实现错**的语义：
 * 1. 走完之后再 `advance` / `skip` 不许越界、不许伪造跳过记录；
 * 2. 最后一个航点的「降落」就是航线结束，[RouteProgress.isAtLastWaypoint] 必须为真。
 */
class RouteProgressTest {

    private fun samplePlan() = RoutePlan(
        listOf(
            RouteTarget("地球", action = RouteAction.FLYBY),
            RouteTarget("火星", action = RouteAction.LAND),
            RouteTarget("木卫二", action = RouteAction.LAND),
        ),
    )

    @Test
    fun `空航线一进来就是结束态`() {
        val progress = RouteProgress()

        assertTrue(progress.isFinished)
        assertNull(progress.current)
        assertFalse(progress.isAtLastWaypoint)
    }

    @Test
    fun `前进一格换到下一个航点`() {
        val progress = RouteProgress(samplePlan())

        assertEquals("地球", progress.current?.bodyLabel)
        assertFalse(progress.isAtLastWaypoint)

        progress.advance()

        assertEquals("火星", progress.current?.bodyLabel)
        assertFalse(progress.isAtLastWaypoint)

        progress.advance()

        assertTrue(progress.isAtLastWaypoint)
        assertEquals(RouteAction.LAND, progress.current?.action)
    }

    @Test
    fun `走完之后前进与跳过都是空操作`() {
        val progress = RouteProgress(RoutePlan(listOf(RouteTarget("地球"))))
        progress.advance()

        assertTrue(progress.isFinished)
        progress.advance()
        progress.skip(RouteSkipReason.SCAN_TIMEOUT)

        assertEquals(1, progress.currentIndex)
        assertTrue(progress.skippedWaypoints.isEmpty())
    }

    @Test
    fun `跳过记录原因与航点序号`() {
        val progress = RouteProgress(samplePlan())
        progress.advance()

        progress.skip(RouteSkipReason.CLOUD_DECK_BLOCKED)

        assertEquals("木卫二", progress.current?.bodyLabel)
        assertEquals(1, progress.skippedWaypoints.size)
        val skipped = progress.skippedWaypoints[0]
        assertEquals(1, skipped.waypointIndex)
        assertEquals("火星", skipped.bodyLabel)
        assertEquals("被云顶拦住", skipped.reason.label)
    }

    @Test
    fun `重新载入航线把游标与跳过记录清零`() {
        val progress = RouteProgress(samplePlan())
        progress.skip(RouteSkipReason.NOT_LANDABLE)
        progress.reset(RoutePlan(listOf(RouteTarget("土卫六"))))

        assertEquals(0, progress.currentIndex)
        assertTrue(progress.skippedWaypoints.isEmpty())
        assertEquals("土卫六", progress.current?.bodyLabel)
        assertEquals(1, progress.plan.waypointCount)
    }

    @Test
    fun `换一条空航线等价于取消航线`() {
        val progress = RouteProgress(samplePlan())
        progress.advance()
        progress.reset(RoutePlan())

        assertTrue(progress.isFinished)
        assertNull(progress.current)
    }
}
