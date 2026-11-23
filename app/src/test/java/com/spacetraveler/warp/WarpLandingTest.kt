package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 落点解算（`WarpLanding`）的单测。
 *
 * ## 守什么
 *
 * 负责人 2026-11-01 的物理图像是：
 *
 * > 速度太快，不可能在靠近超大型结构中心的位置跳出跃迁；飞船是扎进"引力海绵"后
 * > 逐级减速、最终被**边缘行星系**捕获的，落点近似取"跃迁路径与结构边缘的交汇点"。
 * > 但**没到导航目标**就退出时，速度不足以抵达下一个行星系，飞船停在**虚空**里。
 *
 * 所以这里断言四件可验证的事：
 *
 * 1. **抵达才贴天体**：抵达某一层时落在某个行星系，距离 0.05–0.3 AU；
 * 2. **一定在边缘**：落到的成员必须在结构的最外那一圈里（角距 ≥ 70% 最大值）；
 * 3. **航段最短**：边缘那一圈里，取**径向距离差最小**的成员（2026-11-15 决定，
 *    因为航段行程就是这个差值）；夹角只作为"锥外要掉头"的过滤条件；
 * 4. **半路退出在虚空**：不产生落点，只把层级截到"当前档位能跨到的那一级"。
 *
 * 另外守"确定性"：同一个系统永远同一个落点距离（存档 / 回访要一致）。
 */
class WarpLandingTest {

    private val forward = Vec3(0f, 0f, -1f)

    /** 一个假的星系团锚点（只有方向与距离，足够驱动成员生成）。 */
    private val cluster =
        WarpTarget(
            id = "cluster:test",
            name = "Test 团",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = forward,
            distanceLightYears = 1.0e8,
        )

    private val galaxies: List<WarpTarget> = ProceduralUniverse.galaxiesOf(cluster)

    private val systems: List<WarpTarget> = galaxies.flatMap { ProceduralUniverse.systemsOf(it) }

    /** 平铺目标表：团 + 成员星系 + 成员行星系（与 `ProceduralUniverse.expand` 的结构一致）。 */
    private val targets: List<WarpTarget> = listOf(cluster) + galaxies + systems

    private fun systemsOf(galaxy: WarpTarget): List<WarpTarget> = systems.filter { it.parentId == galaxy.id }

    /** 成员相对结构中心的角距（度）。 */
    private fun offsetOf(center: WarpTarget, member: WarpTarget): Float =
        angularDistanceDegrees(center.direction, member.direction)

    /** 成员是否落在结构最外那一圈里。 */
    private fun isOnEdgeRing(center: WarpTarget, member: WarpTarget, members: List<WarpTarget>): Boolean {
        val outermost = members.maxOf { offsetOf(center, it) }
        return offsetOf(center, member) >= outermost * WarpLanding.EDGE_RING_START_SHARE
    }

    // ── 落点距离 ──

    @Test
    fun `落点距离落在五十万到三千万公里之间`() {
        (0 until 200).forEach { index ->
            val distance = WarpLanding.landingDistanceAu("system-$index")
            assertTrue("第 $index 个落点 $distance AU 越界", distance in WarpLanding.MIN_DISTANCE_AU..WarpLanding.MAX_DISTANCE_AU)
            assertTrue("必须严格小于上限（区间右开）", distance < WarpLanding.MAX_DISTANCE_AU)
        }
    }

    @Test
    fun `同一个系统永远同一个落点距离`() {
        val first = WarpLanding.landingDistanceAu("A1656-G3-S2")
        val second = WarpLanding.landingDistanceAu("A1656-G3-S2")
        assertEquals(first, second, 0.0)
    }

    @Test
    fun `不同系统的落点距离不同`() {
        // 相邻 id 也要散开：哈希没打散的话"每个系统停在同一距离"，看起来像没有生成
        val distances = (0 until 50).map { WarpLanding.landingDistanceAu("A1656-G3-S$it") }
        assertTrue("50 个系统的落点距离应该有差异", distances.toSet().size > 40)
    }

    // ── 跃迁到行星系 ──

    @Test
    fun `跃迁到行星系就落在它旁边`() {
        val system = systems.first()
        val site = WarpLanding.siteForArrival(system, forward, targets)
        assertNotNull("行星系目标必须有落点", site)
        assertEquals(system, site!!.system)
        assertEquals(system.id, site.location.systemId)
        assertEquals("应该继承所属星系", system.parentId, site.location.galaxyId)
        assertEquals("应该继承所属星系团", cluster.id, site.location.clusterId)
        assertNull("直接跃迁到行星系不算被结构捕获", site.capturedBy)
        assertEquals(WarpLanding.landingDistanceAu(system.id), site.distanceFromCenterAu, 0.0)
    }

    // ── 跃迁到星系 ──

    @Test
    fun `跃迁到星系落在它边缘的成员行星系`() {
        val galaxy = galaxies.first()
        val members = systemsOf(galaxy)
        assertTrue("测试前提：星系里要有成员行星系", members.isNotEmpty())
        val site = WarpLanding.siteForArrival(galaxy, forward, targets)
        assertNotNull(site)
        assertEquals(galaxy.id, site!!.system.parentId)
        assertTrue(
            "落到的行星系必须在边缘那一圈：偏角 ${offsetOf(galaxy, site.system)}°",
            isOnEdgeRing(galaxy, site.system, members),
        )
        assertEquals(galaxy, site.capturedBy)
        assertEquals(galaxy.id, site.location.galaxyId)
        assertEquals(cluster.id, site.location.clusterId)
    }

    @Test
    fun `边缘圈里取航段最短的成员（径向距离差最小）`() {
        // 2026-11-15 决定（`leg_distance = closest_member`）：
        // 边缘那一圈里先按**径向距离差**取，因为"航段行程 = 这个差值"
        // （见 `WarpDescent.legDistanceLightYears`）。只按夹角取会让航段变成
        // "从太阳算的距离差"，同一片结构里可能是几十 kly —— 行星系跃迁 4 ly/s 要飞几小时。
        val galaxy = galaxies.first()
        val members = systemsOf(galaxy)
        val ring = members.filter { isOnEdgeRing(galaxy, it, members) }
        assertTrue("测试前提：边缘圈里要有成员", ring.isNotEmpty())

        val site = WarpLanding.siteForArrival(galaxy, forward, targets)
        assertNotNull(site)
        val chosen = site!!.system
        val chosenGap = kotlin.math.abs(chosen.distanceLightYears - galaxy.distanceLightYears)
        val minimalGap = ring.minOf { kotlin.math.abs(it.distanceLightYears - galaxy.distanceLightYears) }
        assertEquals("必须取径向距离差最小的边缘成员", minimalGap, chosenGap, 1e-9)
        assertTrue(
            "选中者必须在边缘那一圈：偏角 ${offsetOf(galaxy, chosen)}°",
            isOnEdgeRing(galaxy, chosen, members),
        )
    }

    // ── 跃迁到星系团 ──

    @Test
    fun `跃迁到星系团先取团边缘星系再取它的边缘行星系`() {
        val site = WarpLanding.siteForArrival(cluster, forward, targets)
        assertNotNull(site)
        val landing = site!!
        val galaxy = galaxies.first { it.id == landing.system.parentId }
        assertTrue(
            "落到的星系必须在团边缘：偏角 ${offsetOf(cluster, galaxy)}°",
            isOnEdgeRing(cluster, galaxy, galaxies),
        )
        val members = systemsOf(galaxy)
        assertTrue(
            "落到的行星系必须在那个星系的边缘：偏角 ${offsetOf(galaxy, landing.system)}°",
            isOnEdgeRing(galaxy, landing.system, members),
        )
        assertEquals(cluster, landing.capturedBy)
        assertEquals(cluster.id, landing.location.clusterId)
        assertEquals(galaxy.id, landing.location.galaxyId)
        assertEquals(landing.system.id, landing.location.systemId)
        assertTrue("四级链条要能填满三层 id", landing.location.isAtSystem && landing.location.isInsideGalaxy && landing.location.isInsideCluster)
    }

    // ── 空中退出（没到目标就跳出） ──

    @Test
    fun `行星系跃迁半路退出仍在出发星系内`() {
        // 速度不够跨到下一个行星系，所以停在星系内的虚空；但"我在哪个星系"仍然成立
        val origin = WarpLocation(clusterId = cluster.id, galaxyId = "A1656-G3", systemId = "A1656-G3-S2")
        val void = WarpLanding.voidLocationFor(origin, WarpTargetKind.PLANETARY_SYSTEM)
        assertEquals(cluster.id, void.clusterId)
        assertEquals("A1656-G3", void.galaxyId)
        assertNull("虚空里不在任何行星系旁", void.systemId)
    }

    @Test
    fun `星系跃迁半路退出只剩星系团一层`() {
        // 星系与星系之间是大片虚空：既不在出发星系里，也到不了目标星系
        val origin = WarpLocation(clusterId = cluster.id, galaxyId = "A1656-G3", systemId = "A1656-G3-S2")
        val void = WarpLanding.voidLocationFor(origin, WarpTargetKind.GALAXY)
        assertEquals(cluster.id, void.clusterId)
        assertNull("星系之间不在任何星系内", void.galaxyId)
        assertNull(void.systemId)
    }

    @Test
    fun `团跃迁半路退出连星系团都没有`() {
        // 团与团之间：两头都不在，四级链条全空（真正的星系际深空）
        val origin = WarpLocation(clusterId = cluster.id, galaxyId = "A1656-G3", systemId = "A1656-G3-S2")
        val void = WarpLanding.voidLocationFor(origin, WarpTargetKind.GALAXY_CLUSTER)
        assertEquals(WarpLocation(), void)
    }

    @Test
    fun `空中退出永远不会留下行星系`() {
        // 三种档位都得把 systemId 清掉：留着它会让层级链显示"我在某个行星系旁"，
        // 而飞船其实在虚空里高速飞行
        val origin = WarpLocation(clusterId = cluster.id, galaxyId = "A1656-G3", systemId = "A1656-G3-S2")
        WarpTargetKind.entries
            .filter { !it.isCelestialBody }
            .forEach { level ->
                assertNull("$level 档的空中退出不该留下行星系", WarpLanding.voidLocationFor(origin, level).systemId)
            }
    }

    @Test
    fun `星体不是跨越层级 空中退出保持原层级`() {
        // 防御性分支：星体不参与跃迁，真传进来时宁可保持原层级，也不要"把飞船瞬移到团外"
        val origin = WarpLocation(clusterId = cluster.id, galaxyId = "A1656-G3", systemId = "A1656-G3-S2")
        assertEquals(origin, WarpLanding.voidLocationFor(origin, WarpTargetKind.STAR))
    }

    @Test
    fun `目标表里没有成员时退回原地退出`() {
        // 只有团、没有展开成员（例如星表缺失）：不能崩，也不能编一个落点
        assertNull(WarpLanding.siteForArrival(cluster, forward, listOf(cluster)))
    }

    @Test
    fun `星体目标没有落点`() {
        val star =
            WarpTarget(
                id = "sys A",
                name = "sys A",
                kind = WarpTargetKind.STAR,
                direction = forward,
                distanceLightYears = 1e-6,
                parentId = "sys",
            )
        assertNull(WarpLanding.siteForArrival(star, forward, targets))
    }
}
