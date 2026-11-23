package com.spacetraveler.debug.command

import com.spacetraveler.autopilot.RouteAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `route` 指令解析的回归锁。
 *
 * 重点锁两件事：
 * 1. `;` 是航点分隔（调试通道按行分隔指令，不能塞多行文本）；
 * 2. 航点校验复用 [com.spacetraveler.autopilot.RoutePlan.decode]，坏航点必须**整条拒绝**
 *    并带行号 —— 不许悄悄少一个航点。
 */
class DebugCommandRouteParseTest {

    @Test
    fun `裸 route 等价于 route status`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RouteStatus),
            DebugCommandParser.parse("route"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RouteStatus),
            DebugCommandParser.parse("route status"),
        )
    }

    @Test
    fun `route stop 被接受`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.StopRoute),
            DebugCommandParser.parse("route stop"),
        )
    }

    @Test
    fun `route start 按分号切开两个航点`() {
        val result = DebugCommandParser.parse("route start LAND|谷神星|0|0;LAND|地球|30.5|114.3")

        val command = (result as DebugCommandParseResult.Accepted).command as DebugCommand.StartRoute
        assertEquals(2, command.plan.waypointCount)
        assertEquals("谷神星", command.plan.waypoints[0].bodyLabel)
        assertEquals(RouteAction.LAND, command.plan.waypoints[0].action)
        assertEquals("地球", command.plan.waypoints[1].bodyLabel)
        assertEquals(30.5, command.plan.waypoints[1].latitudeDegrees, 1e-9)
        assertEquals(114.3, command.plan.waypoints[1].longitudeDegrees, 1e-9)
    }

    @Test
    fun `分号周围的空格只是排版`() {
        val result = DebugCommandParser.parse("route start LAND|谷神星|0|0 ; LAND|地球|30.5|114.3")

        val command = (result as DebugCommandParseResult.Accepted).command as DebugCommand.StartRoute
        assertEquals(2, command.plan.waypointCount)
        assertEquals("地球", command.plan.waypoints[1].bodyLabel)
    }

    @Test
    fun `纬度越界整条航线被拒绝`() {
        val result = DebugCommandParser.parse("route start LAND|地球|95|0")

        assertTrue(result is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `坏航点报出段号`() {
        val result = DebugCommandParser.parse("route start LAND|地球|30|0;BAD|火星|0|0")

        val rejected = result as DebugCommandParseResult.Rejected
        assertTrue(rejected.reason.contains("第 2 段"))
    }

    @Test
    fun `route start 不带参数启动导航页的草稿`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.StartDraftRoute),
            DebugCommandParser.parse("route start"),
        )
    }

    @Test
    fun `route draft 打草稿读数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RouteDraftStatus),
            DebugCommandParser.parse("route draft"),
        )
    }

    @Test
    fun `route add 把带空格的天体名整段当一个查询`() {
        val result = DebugCommandParser.parse("route add G 型黄星")

        val command = (result as DebugCommandParseResult.Accepted).command as DebugCommand.AddRouteWaypoint
        assertEquals("G 型黄星", command.query)
    }

    @Test
    fun `route add 缺天体名被拒绝`() {
        assertTrue(DebugCommandParser.parse("route add") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `route remove 把显示序号翻成命令参数`() {
        val result = DebugCommandParser.parse("route remove 2")

        val command = (result as DebugCommandParseResult.Accepted).command as DebugCommand.RemoveRouteWaypoint
        assertEquals(2, command.number)
    }

    @Test
    fun `route remove 不接受 0 或非数字`() {
        assertTrue(DebugCommandParser.parse("route remove 0") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("route remove 甲") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("route remove") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `route clear 被接受且不接受额外参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ClearRouteDraft),
            DebugCommandParser.parse("route clear"),
        )
        assertTrue(DebugCommandParser.parse("route clear 地球") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `route 未知子指令被拒绝`() {
        assertTrue(DebugCommandParser.parse("route fly") is DebugCommandParseResult.Rejected)
    }
}
