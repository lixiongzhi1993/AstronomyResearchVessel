package com.spacetraveler.hud

import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.navigation.FlightTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线读数上 HUD 的锁（审查缺口 #16）。
 *
 * 三件必须钉住的事：
 * 1. 四种形态（在跑 / 已结束 / 未运行有草稿 / 未运行没草稿）的文案互不相同 ——
 *    写成一样的句子，玩家就无法判断"船为什么不动"；
 * 2. `跳过原因` 必须真的进面板（这是本条缺口的核心：原因原先只进日志）；
 * 3. 右下 `AUXILIARY` 不再有「占位」行，且提前结束会转告警色。
 */
class HudRouteReadoutTest {

    /** 造一份执行器快照；只关心航线字段，其余走默认值。 */
    private fun info(
        running: Boolean = false,
        finished: Boolean = false,
        waypointNumber: Int = 0,
        waypointCount: Int = 0,
        phaseLabel: String = "IDLE",
        skippedCount: Int = 0,
        lastSkipBodyLabel: String? = null,
        lastSkipReason: RouteSkipReason? = null,
        abortReason: RouteSkipReason? = null,
    ): RouteRunInfo =
        RouteRunInfo(
            running = running,
            finished = finished,
            phaseLabel = phaseLabel,
            waypointNumber = waypointNumber,
            waypointCount = waypointCount,
            skippedCount = skippedCount,
            lastSkipBodyLabel = lastSkipBodyLabel,
            lastSkipReason = lastSkipReason,
            abortReason = abortReason,
        )

    /** 最小可用的遥测快照（只用来让 [HudSnapshot.of] 能出五行基础读数）。 */
    private fun telemetry(): FlightTelemetry =
        FlightTelemetry(
            speedKmPerSecond = 42.0,
            forwardSpeedKmPerSecond = 42.0,
            throttle = 1f,
            throttleLeverPosition = 0.5f,
            tier = ThrottleTier.SUPERCRUISE,
            odometerMeters = 1_200.0,
            targetDescription = null,
            isStationary = false,
            warpTargetName = null,
            warpTargetKind = null,
            warpAngleDegrees = 0f,
            dockedStructureName = null,
            dockedStructureKind = null,
        )

    @Test
    fun `运行中写第几站与阶段而不是未运行`() {
        val route = hudRouteReadoutOf(info(running = true, waypointNumber = 2, waypointCount = 3, phaseLabel = "SEEKING"), 3)
        assertEquals("2/3 站", route.progressValueText())
        assertEquals("阶段=SEEKING", route.progressNoteText())
        assertEquals("跑了但一站没跳要写「无」", "无", route.skipValueText())
        assertEquals("航点都走到了", route.skipNoteText())
        assertFalse("跳过不是告警", route.isAlert())
    }

    @Test
    fun `运行中已跳过时阶段与跳过数并列`() {
        val route =
            hudRouteReadoutOf(
                info(running = true, waypointNumber = 2, waypointCount = 3, phaseLabel = "SEEKING", skippedCount = 1),
                0,
            )
        assertEquals("阶段=SEEKING · 跳过=1", route.progressNoteText())
        assertEquals("1 站", route.skipValueText())
    }

    @Test
    fun `未运行且草稿非空时解释船为什么不动`() {
        val route = hudRouteReadoutOf(info(), draftWaypointCount = 2)
        assertEquals("未运行", route.progressValueText())
        assertEquals("草稿 2 站 · 导航页可开始", route.progressNoteText())
        assertEquals("没跑过不能写「无」", "未运行", route.skipValueText())
        assertEquals("还没有航线", route.skipNoteText())
    }

    @Test
    fun `空草稿时提示去导航页加航点`() {
        val route = hudRouteReadoutOf(info(), draftWaypointCount = 0)
        assertEquals("导航页加入航点", route.progressNoteText())
    }

    @Test
    fun `已结束时写走完几站与跳过数`() {
        val route =
            hudRouteReadoutOf(
                info(finished = true, waypointNumber = 2, waypointCount = 2, skippedCount = 1, lastSkipBodyLabel = "海王星", lastSkipReason = RouteSkipReason.UNREACHABLE),
                0,
            )
        assertEquals("已结束", route.progressValueText())
        assertEquals("走完 2 站 · 跳过=1", route.progressNoteText())
        // 缺口 #16 的核心：原因必须能读到，而不是只有日志里有
        assertEquals("海王星:航点不可达", route.skipNoteText())
    }

    @Test
    fun `每站都被跳过时不写走完`() {
        // 模拟器实测形态：1 站航线，接近被取消 ⇒ 结束但一站都没到
        val route = hudRouteReadoutOf(info(finished = true, waypointCount = 1, skippedCount = 1), 0)
        assertEquals("全部 1 站都被跳过", route.progressNoteText())
    }

    @Test
    fun `提前结束进告警且原因写在结束行`() {
        val route =
            hudRouteReadoutOf(
                info(finished = true, waypointCount = 2, skippedCount = 1, abortReason = RouteSkipReason.TAKEOFF_TIMEOUT),
                0,
            )
        assertEquals("提前结束 · 跳过=1", route.progressNoteText())
        assertTrue("失败分支必须转告警色", route.isAlert())
        val auxiliary = hudDeckContents(HudSnapshot.of(telemetry(), HudPanelExtras(route = route))).getValue(HudPanelSlot.AUXILIARY)
        assertTrue("结束行要写出原因", auxiliary.lines.any { it.label == "结束" && it.value == "起飞超时" })
        assertTrue("提前结束时 AUX 转告警", auxiliary.isAlert)
    }

    @Test
    fun `航线进度进飞行面板且右下面板不再有占位行`() {
        val route = hudRouteReadoutOf(info(running = true, waypointNumber = 1, waypointCount = 2, phaseLabel = "DESCEND"), 2)
        val contents =
            hudDeckContents(HudSnapshot.of(telemetry(), HudPanelExtras(route = route)))
        val flight = contents.getValue(HudPanelSlot.FLIGHT)
        assertTrue("飞行面板要有航线行", flight.lines.any { it.label == "航线" && it.value == "1/2 站" })
        val auxiliary = contents.getValue(HudPanelSlot.AUXILIARY)
        assertFalse("占位行必须已经换掉", auxiliary.lines.any { it.value == "占位" })
        assertTrue("辅助面板要有跳过行", auxiliary.lines.any { it.label == "跳过" })
        // 行数上限：两块面板都不能被挤爆
        assertTrue(flight.lines.size <= HudDeckLayout.MAX_LINE_COUNT)
        assertTrue(auxiliary.lines.size <= HudDeckLayout.MAX_LINE_COUNT)
    }

    @Test
    fun `没有航线读数时飞行面板只画档位行`() {
        val flight =
            hudDeckContents(HudSnapshot.of(telemetry())).getValue(HudPanelSlot.FLIGHT)
        assertFalse("没有读数不许凭空写未运行", flight.lines.any { it.label == "航线" })
    }

    @Test
    fun `航线变化会触发面板重画`() {
        val base =
            HudPanelExtras(
                route = hudRouteReadoutOf(info(running = true, waypointNumber = 1, waypointCount = 2, phaseLabel = "SEEKING"), 2),
            )
        val nextPhase =
            HudPanelExtras(
                route = hudRouteReadoutOf(info(running = true, waypointNumber = 1, waypointCount = 2, phaseLabel = "DESCEND"), 2),
            )
        assertTrue("阶段变了必须重画（否则面板停在旧阶段）", base.differsFrom(nextPhase))
        assertEquals("同一份读数不必重画", base, base.copy())
        assertFalse(base.differsFrom(base.copy()))
    }
}


