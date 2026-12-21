package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartStarField
import com.spacetraveler.starmap.ChartUniverse
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.GalaxyGroupRecord
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **星表目标**能不能真的落地：`chart:group/...` 链条 → 落点行星系。
 *
 * ## 为什么要单独验一遍
 *
 * 星表目标只是换了一套 id 与来源，落点仍然走 [WarpLanding] 那条"父链 + 边缘成员"的
 * 通用规则。但它有两条只有在星表上才成立的**前提**，缺一条就会"跃迁到团却无处可落"：
 *
 * 1. 每个群展开出 `团 + 星系 + 8 个行星系`，且 `parentId` 必须串成链；
 * 2. 8 个行星系的方向必须彼此**有角距**（[com.spacetraveler.starmap.ChartUniverse] 取的是
 *    星场前 8 个光点）：角距全为 0 时"边缘成员"退化成"随便挑一个"。
 *
 * 本类只测纯函数，不读真实 1.78 MB 星表（那由 `ChartCatalogTest` 覆盖）。
 */
class ChartArrivalLandingTest {

    /** 造一个不在原点的星系群：距离 40 Mpc，方向斜着，避免退化到 +X 轴上。 */
    private fun group(pgc: Int = 12345): GalaxyGroupRecord =
        GalaxyGroupRecord(
            pgc = pgc,
            memberCount = 42,
            positionMpc = ChartVector(20.0, 12.0, -30.0),
        )

    /** 展平后的目标表（团 + 星系 + 8 个行星系）。 */
    private fun targetsOf(group: GalaxyGroupRecord): List<WarpTarget> = ChartUniverse.targetsOf(group)

    @Test
    fun `一个星系群展开成团 星系与八个行星系`() {
        val targets = targetsOf(group())
        assertEquals("1 团 + 1 星系 + ${ChartUniverse.SYSTEMS_PER_GROUP} 行星系", 2 + ChartUniverse.SYSTEMS_PER_GROUP, targets.size)
        assertEquals(WarpTargetKind.GALAXY_CLUSTER, targets[0].kind)
        assertEquals(WarpTargetKind.GALAXY, targets[1].kind)
        assertTrue("其余必须是行星系", targets.drop(2).all { it.kind == WarpTargetKind.PLANETARY_SYSTEM })
    }

    @Test
    fun `每一条子目标的父链都能在表里找到`() {
        val targets = targetsOf(group())
        val byId = targets.associateBy { it.id }
        assertEquals("id 必须唯一", targets.size, byId.size)
        assertNotNull("团没有父级", targets[0].parentId == null)
        assertEquals("星系的父级是团", targets[0].id, targets[1].parentId)
        for (system in targets.drop(2)) {
            assertEquals("行星系的父级是星系", targets[1].id, system.parentId)
        }
    }

    @Test
    fun `抵达星表星系团会落进它边缘的行星系`() {
        val targets = targetsOf(group())
        val cluster = targets[0]
        val landing = WarpLanding.siteForArrival(cluster, cluster.direction, targets)
        assertNotNull("团有成员，必须有落点", landing)
        val site = landing!!

        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, site.system.kind)
        assertEquals("落到的必须是这一团的行星系", targets[1].id, site.system.parentId)
        assertEquals("层级第 1 级是团", cluster.id, site.location.clusterId)
        assertEquals("层级第 2 级是星系", targets[1].id, site.location.galaxyId)
        assertEquals("层级第 3 级是行星系", site.system.id, site.location.systemId)
        assertEquals("捕获者就是这个团", cluster.id, site.capturedBy?.id)
        assertTrue(
            "落点距必须在 0.05–0.3 AU，实际 ${site.distanceFromCenterAu}",
            site.distanceFromCenterAu in WarpLanding.MIN_DISTANCE_AU..WarpLanding.MAX_DISTANCE_AU,
        )
    }

    @Test
    fun `抵达星表星系会落进它的行星系`() {
        val targets = targetsOf(group())
        val galaxy = targets[1]
        val landing = WarpLanding.siteForArrival(galaxy, galaxy.direction, targets)
        assertNotNull(landing)
        assertEquals(targets[1].id, landing!!.system.parentId)
        assertEquals(galaxy.id, landing.location.galaxyId)
        assertEquals("团那一级顺着父链反查出来", targets[0].id, landing.location.clusterId)
    }

    @Test
    fun `直接跃迁到星表行星系就落在它自己身上`() {
        val targets = targetsOf(group())
        val system = targets[3]
        val landing = WarpLanding.siteForArrival(system, system.direction, targets)
        assertNotNull(landing)
        assertEquals(system.id, landing!!.system.id)
        assertEquals(system.id, landing.location.systemId)
        assertTrue("直接跃迁到行星系时没有捕获者", landing.capturedBy == null)
    }

    @Test
    fun `八个行星系彼此有角距 边缘成员不是随便挑的`() {
        val group = group()
        val field = ChartStarField.of(group.pgc)
        val stars = field.stars.take(ChartUniverse.SYSTEMS_PER_GROUP)
        assertTrue("星场至少要有 ${ChartUniverse.SYSTEMS_PER_GROUP} 个光点", stars.size == ChartUniverse.SYSTEMS_PER_GROUP)
        // 相邻光点之间的角距：全都为 0 说明星场退化了，"边缘那个"就没有意义
        var maxSeparation = 0.0
        for (a in stars.indices) {
            for (b in a + 1 until stars.size) {
                val first = group.positionMpc + stars[a].offsetMpc
                val second = group.positionMpc + stars[b].offsetMpc
                val separation = com.spacetraveler.universe.angularDistanceDegrees(
                    com.spacetraveler.starmap.ChartDirection.stageDirection(first),
                    com.spacetraveler.starmap.ChartDirection.stageDirection(second),
                ).toDouble()
                if (separation > maxSeparation) maxSeparation = separation
            }
        }
        assertTrue("光点之间必须有可分辨的角距，实际最大 $maxSeparation°", maxSeparation > 0.001)
    }

    @Test
    fun `星图位置能从目标 id 反查回来`() {
        val group = group()
        val catalog = ChartCatalog(listOf(group), IntArray(0), IntArray(0))
        val targets = targetsOf(group)
        val system = targets[3]

        val clusterPosition = StarMapTargets.positionOf(targets[0].id, catalog)
        assertEquals(group.positionMpc.x, clusterPosition!!.x, 1e-9)
        val systemPosition = StarMapTargets.positionOf(system.id, catalog)
        assertNotNull(systemPosition)
        // 行星系位置 = 群位置 + 该光点偏移（与 `systemTargetOf` 用的是同一个和）
        val star = ChartStarField.of(group.pgc).stars[system.id.substringAfterLast('s').toInt()]
        assertEquals(group.positionMpc.x + star.offsetMpc.x, systemPosition!!.x, 1e-9)
        assertEquals(group.positionMpc.y + star.offsetMpc.y, systemPosition.y, 1e-9)
        assertEquals(group.positionMpc.z + star.offsetMpc.z, systemPosition.z, 1e-9)
    }

    @Test
    fun `认不出的 id 不返回星图位置`() {
        val catalog = ChartCatalog(listOf(group()), IntArray(0), IntArray(0))
        assertTrue("Abell 目标在星图上没有位置", StarMapTargets.positionOf("cluster:Abell 1656", catalog) == null)
        assertTrue("null 也返回 null", StarMapTargets.positionOf(null, catalog) == null)
    }

    @Test
    fun `每个星表行星系落点都带完整三级链`() {
        // 驾驶台顶部的四级链条（团 / 星系 / 行星系 / 星体）靠 location 的三层 id 拼出来：
        // 任何一层为 null 都会显示成 "-"，玩家看到的就是"不知道自己跃迁到了哪个星系"。
        val targets = targetsOf(group())
        for (system in targets.drop(2)) {
            val landing = WarpLanding.siteForArrival(system, system.direction, targets)
            assertNotNull("${system.id} 应当有落点", landing)
            val location = landing!!.location
            assertNotNull("${system.id} 缺团一级", location.clusterId)
            assertNotNull("${system.id} 缺星系一级", location.galaxyId)
            assertEquals("${system.id} 的行星系一级必须是它自己", system.id, location.systemId)
            assertTrue("${system.id} 是行星系", location.isAtSystem && location.isInsideGalaxy && location.isInsideCluster)
        }
    }
}
