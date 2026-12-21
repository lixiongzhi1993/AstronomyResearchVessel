package com.spacetraveler.flight

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * **调试摆位**写层级时的自洽性（[FlightSession.forceLocationForDebug]）。
 *
 * ## 为什么单测锁的是"摆位"而不是显示
 *
 * 2026-12-06 负责人在模拟器上看到"信息页在虚拟星系、定位页在太阳系"。查下来
 * 那两个虚拟 id 是**调试摆位**写进去的：`planet` / `system` 这类指令一律
 * `session.location.copy(systemId = system.id)`，只换第三级；前两级是上一次跃迁留下的
 * 程序化星系 ⇒ 层级自相矛盾，而且**会被存档原样带走**，重启也修不回来。
 *
 * 显示层没有 bug（它照实读字段），所以只能在这里锁：摆位后层级必须自洽。
 */
class FlightSessionDebugPlacementTest {

    /** 现场那份存档里的两个程序化 id（`flight_save.xml` 原文）。 */
    private val staleGalaxyId = "chart:group/166084/g0"

    @Test
    fun `摆位到太阳系时前两级必须是银河系`() {
        val session =
            FlightSession(
                initialLocation =
                    WarpLocation(clusterId = "chart:group/166084", galaxyId = staleGalaxyId),
            )
        session.forceLocationForDebug(session.location.copy(systemId = SolarSystem.ID))
        assertEquals("父星系只能是银河系", HomeGalaxy.ID, session.location.galaxyId)
        assertNull("银河系不在任何星表团里", session.location.clusterId)
        assertEquals("第三级保持摆位给的系统", SolarSystem.ID, session.location.systemId)
    }

    @Test
    fun `摆位到别的星系的行星系时不动父级`() {
        val proceduralSystemId = "chart:group/166084/g0-S3"
        val session =
            FlightSession(
                initialLocation = WarpLocation(clusterId = "chart:group/166084", galaxyId = staleGalaxyId),
            )
        session.forceLocationForDebug(WarpLocation(clusterId = "chart:group/166084", galaxyId = staleGalaxyId, systemId = proceduralSystemId))
        assertEquals(staleGalaxyId, session.location.galaxyId)
        assertEquals("chart:group/166084", session.location.clusterId)
    }
}
