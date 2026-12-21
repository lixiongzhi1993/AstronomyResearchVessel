package com.spacetraveler.tablet.navigation

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRowState
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.autopilot.RouteTarget
import com.spacetraveler.readout.ReadoutTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航页航线区的文案锁（缺口 #4）：行序号 / 状态标记 / 四种读数形态 / 经纬度写法。
 *
 * 这些字符串是玩家唯一能读到的东西（平板没有 toast，也不一定看得清着色），
 * 所以"点了移除删掉哪一行""重启后到底有没有航线"都要在 JVM 里钉住。
 *
 * 2026-11-23（P3-C8b）起，行只带**结构化状态**（[RouteRowState]），措辞由
 * `ReadoutTexts` 渲染：中文断言逐字保留，另加一组英文断言（见 `ReadoutTextsTest` 的
 * 航线段），确保英文界面不会漏出中文。
 */
class RoutePanelTextTest {

    private fun draft(vararg labels: String) =
        RouteDraft(labels.map { RouteTarget(it, 25.0, 121.5, RouteAction.LAND) })

    @Test
    fun `行序号从 1 开始但移除用的是从 0 开始的草稿下标`() {
        val rows = routeDraftRows(draft("地球", "火星"), RouteRunInfo())

        assertEquals(listOf(1, 2), rows.map { it.number })
        assertEquals(listOf(0, 1), rows.map { it.index })
        assertEquals(listOf("地球", "火星"), rows.map { it.name })
        assertEquals(listOf(RouteAction.LAND, RouteAction.LAND), rows.map { it.action })
        assertEquals("25.0°N 121.5°E", rows[0].coordinateText)
        assertNull(rows[0].state)
    }

    @Test
    fun `运行中只标当前那一行`() {
        val info = RouteRunInfo(running = true, currentIndex = 1, waypointNumber = 2, waypointCount = 2)
        val rows = routeDraftRows(draft("地球", "火星"), info)

        assertNull(rows[0].state)
        assertEquals(RouteRowState.CURRENT, rows[1].state)
    }

    @Test
    fun `已跳过的行标已跳过`() {
        val info = RouteRunInfo(running = true, currentIndex = 1, skippedWaypointIndices = setOf(0))
        val rows = routeDraftRows(draft("地球", "火星"), info)

        assertEquals(RouteRowState.SKIPPED, rows[0].state)
        assertEquals(RouteRowState.CURRENT, rows[1].state)
    }

    @Test
    fun `飞越航点不给落点经纬度`() {
        val draft = RouteDraft(listOf(RouteTarget("火星", action = RouteAction.FLYBY)))

        val rows = routeDraftRows(draft, RouteRunInfo())

        assertEquals(RouteAction.FLYBY, rows[0].action)
        assertEquals("—", rows[0].coordinateText)
    }

    @Test
    fun `西经与南纬用方位字母而不是负号`() {
        val draft =
            RouteDraft(
                listOf(
                    RouteTarget("南半球", latitudeDegrees = -33.9, longitudeDegrees = 286.1),
                ),
            )

        val rows = routeDraftRows(draft, RouteRunInfo())

        assertEquals("33.9°S 73.9°W", rows[0].coordinateText)
    }

    @Test
    fun `空草稿的读数指向下一步动作`() {
        val text = routeReadoutText(RouteDraft.EMPTY, RouteRunInfo())

        assertTrue(text.contains("航线为空"))
        assertTrue(text.contains("瞄准目标即可开始"))
    }

    @Test
    fun `有草稿但没启动时明确说不会自动起飞`() {
        val text = routeReadoutText(draft("地球"), RouteRunInfo())

        assertTrue(text.contains("草稿 1 个航点"))
        assertTrue(text.contains("不会自动起飞"))
    }

    @Test
    fun `运行中的读数带阶段与跳过原因`() {
        val info =
            RouteRunInfo(
                running = true,
                phaseLabel = "DESCENDING",
                waypointNumber = 2,
                waypointCount = 3,
                skippedCount = 1,
                lastSkipBodyLabel = "谷神星",
                lastSkipReason = RouteSkipReason.SCAN_TIMEOUT,
            )

        val text = routeReadoutText(draft("地球", "火星", "谷神星"), info)

        assertEquals("运行中 · 阶段=DESCENDING 航点=2/3 跳过=1 上次跳过=谷神星:扫描超时", text)
    }

    @Test
    fun `已结束的读数带提前结束原因`() {
        val info =
            RouteRunInfo(
                running = false,
                finished = true,
                waypointNumber = 2,
                waypointCount = 2,
                abortReason = RouteSkipReason.TAKEOFF_TIMEOUT,
            )

        val text = routeReadoutText(draft("地球", "火星"), info)

        assertEquals("已结束 · 航点=2/2 跳过=0 提前结束=起飞超时", text)
    }

    @Test
    fun `英文读数里不出现中文措辞`() {
        val info =
            RouteRunInfo(
                running = true,
                phaseLabel = "SEEKING",
                waypointNumber = 1,
                waypointCount = 2,
                skippedCount = 1,
                currentIndex = 1,
                lastSkipBodyLabel = "Ceres",
                lastSkipReason = RouteSkipReason.UNREACHABLE,
                skippedWaypointIndices = setOf(0),
            )

        val rows = routeDraftRows(draft("Earth", "Mars"), info)
        assertEquals(
            listOf("Skipped", "Current"),
            rows.map { row -> row.state?.let { ReadoutTexts.English.routeRowState(it) } },
        )
        assertEquals(
            listOf("Land", "Land"),
            rows.map { ReadoutTexts.English.routeAction(it.action) },
        )

        val text = routeReadoutText(draft("Earth", "Mars"), info, ReadoutTexts.English)
        assertTrue(text.startsWith("Running · phase=SEEKING wp=1/2 skipped=1"))
        assertTrue(text.contains("Last skip=Ceres:waypoint unreachable"))
        assertTrue(
            "英文读数不应含中日韩字符：$text",
            text.none { it.code in 0x3000..0x9FFF },
        )
    }
}
