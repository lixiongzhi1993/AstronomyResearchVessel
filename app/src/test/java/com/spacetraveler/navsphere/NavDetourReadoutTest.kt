package com.spacetraveler.navsphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 虚拟目标（绕行"先飞这里"，需求 2）的读数与数据源：**方向取舍、日志只打变化、
 * 状态行与探针同源**这三条判据。
 *
 * 为什么值得单独的用例：这三条都不在渲染里，靠人眼看不出"日志说出现了但状态行说没有"
 * 这种自证偏差，只能在这里锁住。
 */
class NavDetourReadoutTest {

    private fun marker(
        id: String,
        direction: Vec3,
        stronglyLocked: Boolean = false,
        role: NavTargetRole = NavTargetRole.PERMANENT,
    ) = NavTargetMarker(
        id = id,
        name = id,
        directionSky = direction,
        distanceLightYears = 1.0,
        stronglyLocked = stronglyLocked,
        role = role,
    )

    @Test
    fun `两路绕行都有时出航优先_只有一路时用那一路_都没有时null`() {
        val departure = Vec3(0.2f, 0.3f, -1f).normalized()
        val waypoint = Vec3(-0.6f, 0.1f, -1f).normalized()

        assertEquals("出航绕行", navDetourWaypointOf(departure, waypoint)?.label)
        assertEquals("出航绕行", navDetourWaypointOf(departure, null)?.label)
        assertEquals("背面落点门", navDetourWaypointOf(null, waypoint)?.label)
        assertNull(navDetourWaypointOf(null, null))
    }

    @Test
    fun `数据源按优先级给出一路_清空后不再有虚拟目标`() {
        val sources = NavDetourSources()
        assertNull(sources.waypoint())

        sources.waypointDirectionSky = Vec3(0f, 0f, -1f)
        assertEquals("背面落点门", sources.waypoint()?.label)

        sources.departureDirectionSky = Vec3(1f, 0f, 0f)
        assertEquals("出航绕行", sources.waypoint()?.label)

        sources.clear()
        assertNull(sources.waypoint())
    }

    @Test
    fun `日志只在标签变化时打_同一段绕行不刷屏`() {
        val lines = mutableListOf<String>()
        val readout = NavDetourReadout(logLine = { lines.add(it) })
        val direction = Vec3(0f, 0f, -1f)

        val first = NavDetourWaypoint(directionSky = direction, label = "出航绕行")
        readout.note(first)
        readout.note(first)
        readout.note(first)
        assertEquals("同一段绕行只许出现一行", 1, lines.size)
        assertTrue(lines[0].contains("出现（出航绕行）"))

        readout.note(NavDetourWaypoint(directionSky = direction, label = "背面落点门"))
        assertEquals("换来源要再打一行", 2, lines.size)
        assertTrue(lines[1].contains("出现（背面落点门）"))

        readout.note(null)
        assertEquals("结束时打一行", 3, lines.size)
        assertTrue(lines[2].contains("消失"))

        readout.note(null)
        assertEquals("已经消失后再置空不许重复打", 3, lines.size)
    }

    @Test
    fun `状态行与探针都读上一帧那一份_离真目标的角距按几何给`() {
        val readout = NavDetourReadout()
        // 真目标在 -Z，虚拟目标离它 10°（绕 +Y 方向偏开）
        val target = Vec3(0f, 0f, -1f)
        val degrees = 10.0
        val radians = Math.toRadians(degrees).toFloat()
        val detour =
            Vec3(
                (Math.sin(radians.toDouble())).toFloat(),
                0f,
                (-Math.cos(radians.toDouble())).toFloat(),
            )
        readout.lastMarkers = listOf(marker("地球", target, stronglyLocked = true))
        readout.note(NavDetourWaypoint(directionSky = detour, label = "背面落点门"))

        val status = readout.statusText()
        assertTrue("状态行要带标签：$status", status.contains("虚拟目标=背面落点门"))
        assertTrue("状态行要带角距：$status", status.contains("离真目标=10.0°"))

        val probe = readout.probeLine(FlightQuat.IDENTITY, listOf(marker("地球", target)))!!
        assertTrue("探针要带极角：$probe", probe.contains("极角=10.00°"))
    }

    @Test
    fun `没有可连的真目标时状态行给破折号而不是崩`() {
        val readout = NavDetourReadout()
        readout.note(NavDetourWaypoint(directionSky = Vec3(0f, 0f, -1f), label = "出航绕行"))

        assertEquals(" 虚拟目标=出航绕行 离真目标=—", readout.statusText())
        assertNull("没有绕行时探针不出行", NavDetourReadout().probeLine(FlightQuat.IDENTITY, emptyList()))
    }
}
