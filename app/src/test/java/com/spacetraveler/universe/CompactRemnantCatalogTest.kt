package com.spacetraveler.universe

import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemCenterProbe
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpTargeting
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 具名致密天体目录的单测：**名字能搜到、类别对得上、飞过去是同一个系统**。
 *
 * 这些断言对应 `docs/changes/2026-11-30-named-compact-remnants.md` 的验收口径：
 * - 目录里的类别 = 造出来的系统中心类型（不能"搜黑洞、飞到恒星"）；
 * - 目标表的层级关系 = 银河系内（`parentId = HomeGalaxy.ID`），否则银河系里瞄不到；
 * - 中文名 / 英文别名 / 星表编号都能搜到，纯数字不抢 PGC 查询。
 */
class CompactRemnantCatalogTest {

    @Test
    fun `目录条目都有可用的天球方向与正距离`() {
        for (entry in CompactRemnantCatalog.entries) {
            val length = entry.direction.length()
            assertTrue("${entry.name} 的方向必须是单位向量，实际长度 $length", abs(length - 1f) < 1e-4f)
            assertTrue("${entry.name} 的距离必须为正", entry.distanceLightYears > 0.0)
            assertTrue("${entry.name} 必须是致密天体", entry.kind != SystemCenterKind.STAR)
        }
    }

    @Test
    fun `系统 id 唯一且带 remnant 前缀`() {
        val ids = CompactRemnantCatalog.entries.map { it.systemId }
        assertEquals("系统 id 不许重复", ids.size, ids.toSet().size)
        assertTrue(ids.all { it.startsWith(CompactRemnantCatalog.SYSTEM_ID_PREFIX) })
    }

    @Test
    fun `跃迁目标挂在本星系下且是行星系`() {
        for (entry in CompactRemnantCatalog.entries) {
            val target = entry.warpTarget
            assertEquals(WarpTargetKind.PLANETARY_SYSTEM, target.kind)
            assertEquals("具名天体都在银河系内", HomeGalaxy.ID, target.parentId)
            assertEquals(entry.name, target.name)
            assertEquals(entry.systemId, target.id)
        }
        assertEquals(CompactRemnantCatalog.entries.size, CompactRemnantCatalog.warpTargets().size)
    }

    @Test
    fun `手写来源产出的中心类型与目录一致`() {
        for (entry in CompactRemnantCatalog.entries) {
            val system = PlanetarySystemSources.systemOf(entry.systemId)
            assertEquals("${entry.name} 必须由手写来源认领", entry.systemId, system.id)
            assertEquals("${entry.name} 的中心类型", entry.kind, system.centerKind)
            assertTrue("${entry.name} 是手写系统，不是虚拟天体", !system.virtual)
            assertTrue("目录里没有观测到的行星，系统必须为空", system.planets.isEmpty())
        }
    }

    @Test
    fun `黑洞质量按母星比例反推后等于观测值`() {
        val cygnus = PlanetarySystemSources.systemOf("remnant:cygnus-x-1")
        assertEquals(SystemCenterKind.BLACK_HOLE, cygnus.centerKind)
        assertEquals(21.2, cygnus.centerMassSolar, 1e-6)
    }

    @Test
    fun `中心天体显示名用真实名称而不是内部 id`() {
        assertEquals("天鹅座X-1", centerDesignationOf("remnant:cygnus-x-1"))
        assertEquals("太阳", centerDesignationOf(SolarSystem.ID))
        assertEquals("Sol A 之外的 id 仍回退到 id A", "chart:group/1/g0/s0 A", centerDesignationOf("chart:group/1/g0/s0"))
    }

    @Test
    fun `中文名精确搜到`() {
        val hit = CompactRemnantCatalog.search("天鹅座X-1")
        assertEquals(1, hit.size)
        assertEquals("remnant:cygnus-x-1", hit.single().systemId)
    }

    @Test
    fun `英文别名与星表编号都能搜到`() {
        assertEquals(
            "remnant:cygnus-x-1",
            CompactRemnantCatalog.search("Cygnus X-1").single().systemId,
        )
        assertEquals(
            "remnant:crab-pulsar",
            CompactRemnantCatalog.search("PSR B0531+21").single().systemId,
        )
        assertEquals(
            "remnant:van-maanen-2",
            CompactRemnantCatalog.search("van maanen").single().systemId,
        )
    }

    @Test
    fun `纯数字查询不抢星图 PGC`() {
        assertTrue(CompactRemnantCatalog.search("433").isEmpty())
        assertEquals(
            "带字母的 SS 433 仍然命中",
            "remnant:ss-433",
            CompactRemnantCatalog.search("SS 433").single().systemId,
        )
    }

    @Test
    fun `类型词交给程序化探针而不是目录`() {
        assertTrue(CompactRemnantCatalog.search("黑洞").isEmpty())
        assertTrue(CompactRemnantCatalog.search("中子星").isEmpty())
    }

    @Test
    fun `类型查询能同时覆盖具名与程序化黑洞`() {
        val named = CompactRemnantCatalog.entries.first { it.kind == SystemCenterKind.BLACK_HOLE }.systemId
        val filter = SystemCenterProbe.filterOfQuery("黑洞")
        assertNotNull(filter)
        assertEquals(
            SystemCenterKind.BLACK_HOLE,
            CompactRemnantCatalog.centerKindOf(named),
        )
        assertNull(CompactRemnantCatalog.centerKindOf("chart:group/1/g0/s0"))
    }

    @Test
    fun `抵达具名天体后仍留在本星系内`() {
        val target = CompactRemnantCatalog.entries.first().warpTarget
        // 目标表里只有它自己：母星系不在表里是正常情形（与返航目标对同型）。
        val location: WarpLocation = WarpTargeting(listOf(target)).locationAfterArrival(target)
        assertEquals(HomeGalaxy.ID, location.galaxyId)
        assertEquals(target.id, location.systemId)
        assertTrue(location.isInsideGalaxy)
    }
}
