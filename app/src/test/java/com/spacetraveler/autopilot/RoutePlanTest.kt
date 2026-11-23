package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线文本格式的回归锁：编码 / 解析必须成对，失败要带**行号**。
 *
 * 这些断言都是"人手工改航线"会撞到的情形（多打一段、写成西经负数、加注释行），
 * 不是理论上的边角。
 */
class RoutePlanTest {

    @Test
    fun `编码再解析得到同一条航线`() {
        val plan = RoutePlan(
            listOf(
                RouteTarget("地球", 31.2304, 121.4737, RouteAction.LAND),
                RouteTarget("火星", -12.5, 45.0, RouteAction.FLYBY),
            ),
        )

        val decoded = RoutePlan.decode(plan.encode())

        assertTrue(decoded is RoutePlanParse.Success)
        assertEquals(plan, (decoded as RoutePlanParse.Success).plan)
    }

    @Test
    fun `注释行与空行被跳过`() {
        val text = """
            # SpaceTraveler 航线 v1

            LAND|木卫二|0.0|180.0
            # 下面这个只是路过
            FLYBY|土卫六|0.0|0.0
        """.trimIndent()

        val decoded = RoutePlan.decode(text)

        assertTrue(decoded is RoutePlanParse.Success)
        assertEquals(2, (decoded as RoutePlanParse.Success).plan.waypointCount)
        assertEquals(RouteAction.FLYBY, decoded.plan.waypoints[1].action)
    }

    @Test
    fun `西经负数在解析时折进零到三百六十度`() {
        val decoded = RoutePlan.decode("LAND|地球|0.0|-73.9")

        assertTrue(decoded is RoutePlanParse.Success)
        val longitude = (decoded as RoutePlanParse.Success).plan.waypoints[0].longitudeDegrees
        assertEquals(286.1, longitude, 1e-9)
    }

    @Test
    fun `段数不对时报告行号`() {
        val text = """
            LAND|地球|0.0|0.0
            LAND|地球|0.0
        """.trimIndent()

        val decoded = RoutePlan.decode(text)

        assertTrue(decoded is RoutePlanParse.Failure)
        assertEquals(2, (decoded as RoutePlanParse.Failure).lineNumber)
    }

    @Test
    fun `未知动作与坏数字都被挡住`() {
        val unknownAction = RoutePlan.decode("HOVER|地球|0.0|0.0") as RoutePlanParse.Failure
        assertEquals(1, unknownAction.lineNumber)
        assertTrue(unknownAction.message.contains("HOVER"))

        val badLatitude = RoutePlan.decode("LAND|地球|北纬三十|0.0") as RoutePlanParse.Failure
        assertEquals(1, badLatitude.lineNumber)

        val outOfRange = RoutePlan.decode("LAND|地球|95.0|0.0") as RoutePlanParse.Failure
        assertTrue(outOfRange.message.contains("纬度"))
    }

    @Test
    fun `空航线编码后只剩注释头且能解析回来`() {
        val decoded = RoutePlan.decode(RoutePlan().encode())

        assertTrue(decoded is RoutePlanParse.Success)
        assertTrue((decoded as RoutePlanParse.Success).plan.isEmpty)
    }

    @Test
    fun `越界取航点返回空`() {
        val plan = RoutePlan(listOf(RouteTarget("地球")))

        assertNull(plan.waypointAt(1))
        assertEquals("地球", plan.waypointAt(0)?.bodyLabel)
    }
}
