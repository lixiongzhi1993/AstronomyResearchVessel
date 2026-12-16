package com.spacetraveler.starmap

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图目标 → `WarpTarget` 的映射锁。
 *
 * 覆盖三件事：
 * 1. id 的三层路径能反查出同一个位置（沙盘上的飞船标记靠它画）；
 * 2. 上级链条 `parentId` 与 `WarpTargeting` 的层级规则一致；
 * 3. 距离为正、方向是单位向量（`WarpTarget` 的 init 要求距离 > 0）。
 */
class StarMapTargetsTest {

    private fun catalog(): ChartCatalog = ChartCatalog(
        groups = listOf(
            GalaxyGroupRecord(pgc = 1000, memberCount = 12, positionMpc = ChartVector(20.0, 0.0, 0.0)),
            GalaxyGroupRecord(pgc = 2000, memberCount = 3, positionMpc = ChartVector(0.0, 0.0, -30.0)),
        ),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    /** 群 → 星系 → 行星系 的 id 与 parentId 必须串成一条链。 */
    @Test
    fun `三层目标的 id 与上级链条成链`() {
        val catalog = catalog()
        val group = catalog.groups.first()
        val cluster = StarMapTargets.clusterTargetOf(group)!!
        val galaxy = StarMapTargets.galaxyTargetOf(group)!!
        val star = ChartStarField.of(group.pgc).stars[5]
        val system = StarMapTargets.systemTargetOf(group, star)!!

        assertEquals(WarpTargetKind.GALAXY_CLUSTER, cluster.kind)
        assertNull(cluster.parentId)
        assertEquals(WarpTargetKind.GALAXY, galaxy.kind)
        assertEquals(cluster.id, galaxy.parentId)
        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, system.kind)
        assertEquals(galaxy.id, system.parentId)

        assertEquals(StarMapTargets.clusterIdOf(group.pgc), cluster.id)
        assertEquals(StarMapTargets.galaxyIdOf(group.pgc), galaxy.id)
        assertEquals(StarMapTargets.systemIdOf(group.pgc, 5), system.id)
    }

    /** 距离 = 位置长度 × Mpc→ly；方向必须是单位向量。 */
    @Test
    fun `距离与方向按星表位置换算`() {
        val group = catalog().groups.first()
        val cluster = StarMapTargets.clusterTargetOf(group)!!
        assertEquals(20.0 * StarMapScale.LY_PER_MPC, cluster.distanceLightYears, 1e-3)
        assertEquals(1.0, cluster.direction.length().toDouble(), 1e-5)
        assertTrue(cluster.distanceLightYears > 0.0)
    }

    /**
     * 群的**成员数必须带上**（2026-11-16 修）：停靠构图按它决定光点数，
     * 丢了就变成"富团也只画 320 个光点"，与真实密度无关。
     *
     * 同时锁住"只有群这一层带成员数"：星系 / 行星系的成员数是生成物，不该有星表值。
     */
    @Test
    fun `群的成员数从星表带到目标`() {
        val group = catalog().groups.first()
        assertEquals(12, StarMapTargets.clusterTargetOf(group)!!.memberCount)
        assertNull(StarMapTargets.galaxyTargetOf(group)!!.memberCount)
        val star = ChartStarField.of(group.pgc).stars[0]
        assertNull(StarMapTargets.systemTargetOf(group, star)!!.memberCount)
    }

    /** id → 位置：三种 id 都要回到星表上的同一个点。 */
    @Test
    fun `id 反查位置与星表一致`() {
        val catalog = catalog()
        val group = catalog.groups.first()
        val clusterPosition = StarMapTargets.positionOf(StarMapTargets.clusterIdOf(group.pgc), catalog)!!
        assertEquals(group.positionMpc.x, clusterPosition.x, 1e-12)

        val galaxyPosition = StarMapTargets.positionOf(StarMapTargets.galaxyIdOf(group.pgc), catalog)!!
        assertEquals(group.positionMpc.x, galaxyPosition.x, 1e-12)

        val star = ChartStarField.of(group.pgc).stars[9]
        val systemPosition = StarMapTargets.positionOf(StarMapTargets.systemIdOf(group.pgc, 9), catalog)!!
        val expected = group.positionMpc + star.offsetMpc
        assertEquals(expected.x, systemPosition.x, 1e-12)
        assertEquals(expected.y, systemPosition.y, 1e-12)
        assertEquals(expected.z, systemPosition.z, 1e-12)
    }

    /** 母星系在星图原点：飞船在银河系时标记必须能画出来。 */
    @Test
    fun `母星系映射到星图原点`() {
        val position = StarMapTargets.positionOf(com.spacetraveler.universe.HomeGalaxy.ID, catalog())
        assertNotNull(position)
        assertEquals(0.0, position!!.length(), 0.0)
    }

    /** 星图里没有位置的目标（Abell、星体）必须返回 null —— 飞船标记据此隐藏。 */
    @Test
    fun `非星图目标没有位置`() {
        assertNull(StarMapTargets.positionOf("cluster:Abell 1656", catalog()))
        assertNull(StarMapTargets.positionOf("chart:group/999999", catalog()))
        assertNull(StarMapTargets.positionOf("chart:group/abc", catalog()))
        assertNull(StarMapTargets.positionOf(null, catalog()))
    }

    /** 星表里不存在的 PGC 不能编出一个位置（宁可隐藏，也不画在错的点上）。 */
    @Test
    fun `未知 PGC 的 id 不返回位置`() {
        assertNull(StarMapTargets.positionOf("chart:group/777", catalog()))
    }

    /**
     * 飞船所在层级按 行星系 → 星系 → 星系团 降级解析（负责人 2026-11-15 决定）。
     *
     * 开局 `systemId = "Sol"` 不在星图里：只看最深一级会得到 `null`，
     * 标记永远不画，哪怕"我在银河系"是能解析的真话。
     */
    @Test
    fun `飞船位置在行星系解析不到时降到星系`() {
        val home = com.spacetraveler.warp.WarpLocation(
            galaxyId = com.spacetraveler.universe.HomeGalaxy.ID,
            systemId = com.spacetraveler.universe.SolarSystem.ID,
        )
        val position = StarMapTargets.positionOfLocation(home, catalog())
        assertNotNull("银河系能解析，就不该因为 Sol 解析不到而丢掉位置", position)
        assertEquals(0.0, position!!.length(), 0.0)
    }

    /** 最深一级能解析时用它，不降级（行星系比星系更精确）。 */
    @Test
    fun `行星系能解析时用行星系位置`() {
        val group = catalog().groups.first()
        val star = ChartStarField.of(group.pgc).stars[3]
        val location = com.spacetraveler.warp.WarpLocation(
            clusterId = StarMapTargets.clusterIdOf(group.pgc),
            galaxyId = StarMapTargets.galaxyIdOf(group.pgc),
            systemId = StarMapTargets.systemIdOf(group.pgc, 3),
        )
        val expected = group.positionMpc + star.offsetMpc
        val position = StarMapTargets.positionOfLocation(location, catalog())!!
        assertEquals(expected.x, position.x, 1e-12)
        assertEquals(expected.y, position.y, 1e-12)
        assertEquals(expected.z, position.z, 1e-12)
    }

    /** 三级都解析不到 ⇒ null（团外深空），不拿原点顶替。 */
    @Test
    fun `三级都解析不到时返回 null`() {
        val void = com.spacetraveler.warp.WarpLocation(
            clusterId = "cluster:Abell 1656",
            galaxyId = null,
            systemId = null,
        )
        assertNull(StarMapTargets.positionOfLocation(void, catalog()))
        assertNull(StarMapTargets.positionOfLocation(com.spacetraveler.warp.WarpLocation(), catalog()))
    }

    /** 原点上的群无法当跃迁目标：距离 0 算不出跃迁时间。 */
    @Test
    fun `原点上的群不生成跃迁目标`() {
        val originGroup = GalaxyGroupRecord(pgc = 1, memberCount = 1, positionMpc = ChartVector.ZERO)
        assertNull(StarMapTargets.clusterTargetOf(originGroup))
        assertNull(StarMapTargets.galaxyTargetOf(originGroup))
    }

    /**
     * 星系团判定：跃迁逼近按它分两条路（2026-12-11）。
     *
     * 错了会长什么样：团被当成一颗星系去烘模型 —— 画面上只有"其中一颗星系在放大"，
     * 而不是整团摊开、逐层生成更多成员小星系。
     *
     * 两条 id 来源都要认：星表群（没有 `/g0` 后缀的 `chart:group/<PGC>`）与
     * 程序化团（`cluster:<名>`）；星系 / 行星系 / 母星系都不能被误判成团。
     */
    @Test
    fun `星系团判定覆盖两条 id 来源`() {
        val group = catalog().groups.first()
        assertTrue(StarMapTargets.isClusterId(StarMapTargets.clusterIdOf(group.pgc)))
        assertTrue("程序化团不带星图路径，只能按前缀判", StarMapTargets.isClusterId("cluster:Abell 1656"))
        assertTrue(!StarMapTargets.isClusterId(StarMapTargets.galaxyIdOf(group.pgc)))
        assertTrue(!StarMapTargets.isClusterId(StarMapTargets.systemIdOf(group.pgc, 2)))
        assertTrue(!StarMapTargets.isClusterId(HomeGalaxy.ID))
        assertTrue(!StarMapTargets.isClusterId(null))
    }

    /** 可观测宇宙跃迁的上限就是壳半径（`StarMapTargets` 不另写一个天文常数）。 */
    @Test
    fun `可跃迁上限等于可观测宇宙半径`() {
        val observableRadiusLy = StarMapView.SHELL_RADIUS_MPC * StarMapScale.LY_PER_MPC
        assertEquals(observableRadiusLy, StarMapTargets.MAX_JUMP_LIGHT_YEARS, 1.0)
        // 13930 Mpc ≈ 454 亿 ly：量级校验，防止壳半径被误改成"团间 18 亿 ly"那种尺度
        assertEquals(4.54e10, StarMapTargets.MAX_JUMP_LIGHT_YEARS, 5e9)
    }

    /**
     * 从目标 id 反查 PGC：锁星图目标时要靠它找"这一次该补哪些成员进目标表"。
     *
     * 三种前缀都要认（群 / 星系 / 行星系），缺一种就会让某层目标锁上之后补不出孩子 ——
     * 那正是"只降一档就丢目标"的形态。
     */
    @Test
    fun `三种层级的 id 都能反查 PGC`() {
        assertEquals(123, StarMapTargets.pgcOf(StarMapTargets.clusterIdOf(123)))
        assertEquals(123, StarMapTargets.pgcOf(StarMapTargets.galaxyIdOf(123)))
        assertEquals(123, StarMapTargets.pgcOf(StarMapTargets.systemIdOf(123, 7)))
        assertEquals(123, StarMapTargets.pgcOf("chart:group/123"))
    }

    /** 不是群路径、或 PGC 不是数字 ⇒ null（宁可补不出成员，也不要猜一个 PGC 去建错层）。 */
    @Test
    fun `非群路径或非法 PGC 反查为 null`() {
        assertNull(StarMapTargets.pgcOf(null))
        assertNull(StarMapTargets.pgcOf(""))
        assertNull(StarMapTargets.pgcOf("cluster:Abell 1656"))
        assertNull(StarMapTargets.pgcOf("chart:cluster/12"))
        assertNull(StarMapTargets.pgcOf("chart:group/"))
        assertNull(StarMapTargets.pgcOf("chart:group/12a"))
        assertNull(StarMapTargets.pgcOf("chart:group/-5"))
    }

    @Test fun immersiveMemberKeepsParentAndWorldPositionAcrossViews() {
        val id = "chart:group/1000/g3/s12"
        val chart = catalog()
        val path = com.spacetraveler.starmap.immersive.ChartFlightMap.path(id, chart, true)
        assertEquals("chart:group/1000/g3", path.last().parentId)
        val chain = StarMapWaypoints.chainOf(path.last(), chart)
        assertEquals(path.map { it.id }, chain.map { it.id })
        assertEquals(StarMapTargets.positionOf(id, chart), chain.last().worldMpc)
        assertEquals(3, StarMapTargets.structureOf(id)?.galaxyIndex)
        assertEquals(1, com.spacetraveler.starmap.immersive.ChartFlightMap.path(id, chart, false).size)
    }
}
