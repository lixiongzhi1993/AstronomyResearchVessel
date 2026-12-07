package com.spacetraveler.flight

import com.spacetraveler.navigation.locationChainOf
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 层级自洽修正（[WarpHierarchy.coherent]）的单测。
 *
 * ## 为什么这一层必须单测
 *
 * 现象是"信息页说在虚拟星系、定位页说在太阳系"，但**两份显示都是忠实的**：
 * 它们读的是同一份 `WarpLocation`，只是各自取了不同字段。靠看界面永远指不出
 * "错的是哪一级"，而错的那两级只在存档文本里显形（`cluster=chart:group/...`）。
 * 所以锁的必须是数据：同一个 `systemId = Sol`，父级只能有一个答案。
 */
class WarpHierarchyTest {

    /** 2026-12-06 现场那份存档里的两个程序化 id（`flight_save.xml` 原文）。 */
    private val staleClusterId = "chart:group/166084"
    private val staleGalaxyId = "chart:group/166084/g0"

    @Test
    fun `太阳系挂在程序化星系下会被拉回银河系`() {
        val corrupted =
            WarpLocation(
                clusterId = staleClusterId,
                galaxyId = staleGalaxyId,
                systemId = SolarSystem.ID,
            )
        val fixed = WarpHierarchy.coherent(corrupted)
        assertEquals("父星系只能是银河系", HomeGalaxy.ID, fixed.galaxyId)
        assertNull("银河系不在任何星表团里", fixed.clusterId)
        assertEquals("第三级不该被顺手改掉", SolarSystem.ID, fixed.systemId)
    }

    @Test
    fun `只有团 id 撒谎时也一并清掉`() {
        val corrupted = WarpLocation(clusterId = staleClusterId, systemId = SolarSystem.ID)
        val fixed = WarpHierarchy.coherent(corrupted)
        assertEquals(HomeGalaxy.ID, fixed.galaxyId)
        assertNull(fixed.clusterId)
    }

    @Test
    fun `已经自洽的层级原样返回同一个实例`() {
        val coherent = WarpLocation(galaxyId = HomeGalaxy.ID, systemId = SolarSystem.ID)
        assertSame("自洽时不许每帧多分配一份", coherent, WarpHierarchy.coherent(coherent))
    }

    @Test
    fun `别的星系里的行星系不受影响`() {
        val procedural =
            WarpLocation(
                clusterId = staleClusterId,
                galaxyId = staleGalaxyId,
                systemId = "chart:group/166084/g0-S3",
            )
        assertSame("程序化星系有它自己的父级，不能被改写成银河系", procedural, WarpHierarchy.coherent(procedural))
    }

    @Test
    fun `只有星系的层级不被补一个行星系`() {
        val insideHomeGalaxy = WarpLocation(galaxyId = HomeGalaxy.ID)
        assertSame(insideHomeGalaxy, WarpHierarchy.coherent(insideHomeGalaxy))
        assertNull("这不是太阳系，不能凭空补 systemId", WarpHierarchy.coherent(insideHomeGalaxy).systemId)
    }

    @Test
    fun `修正后信息页的四级链条与定位页一致`() {
        val corrupted =
            WarpLocation(
                clusterId = staleClusterId,
                galaxyId = staleGalaxyId,
                systemId = SolarSystem.ID,
            )
        val chain =
            locationChainOf(
                location = WarpHierarchy.coherent(corrupted),
                nameOf = HomeGalaxy::nameOf,
                arrivedSystem = SolarSystem.SYSTEM,
            )
        assertEquals("团写 -、星系写银河系、行星系与中心天体照旧", "- / Milky Way / Sol / 太阳", chain.readout)
    }
}
