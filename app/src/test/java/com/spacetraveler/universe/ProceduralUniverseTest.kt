package com.spacetraveler.universe

import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyObject
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语义宇宙骨架的单测：**真实星系团锚点 + 程序化成员**。
 *
 * 这一层最容易出的错是"层级挂错"（星系的 `parentId` 指到别的团）与"距离退化"
 * （成员距离算成 0 / 负数）。两者都不会崩，只会让导航悄悄锁到错的东西上，
 * 所以必须有断言钉住。
 */
class ProceduralUniverseTest {

    /** 造一条星系团记录（Abell 只带方向与红移距离）。 */
    private fun cluster(
        name: String,
        raHours: Float,
        decDegrees: Float,
        distanceLightYears: Float?,
    ): DeepSkyObject =
        DeepSkyObject(
            name = name,
            type = DeepSkyType.GALAXY_CLUSTER,
            rightAscensionHours = raHours,
            declinationDegrees = decDegrees,
            magnitude = 12f,
            majorAxisArcmin = 30f,
            minorAxisArcmin = null,
            positionAngleDegrees = null,
            distanceLightYears = distanceLightYears,
        )

    private fun catalogOf(vararg objects: DeepSkyObject): DeepSkyCatalog =
        DeepSkyCatalog(objects = objects.toList(), source = "test")

    @Test
    fun `只把带距离的星系团当锚点`() {
        val catalog =
            catalogOf(
                cluster("Abell 1656", 12.9f, 27.9f, 3.2e8f),
                // 没有距离的团不能当跃迁目标：倒计时与落点都算不出来
                cluster("Abell 9999", 1.0f, 10f, null),
                DeepSkyObject(
                    name = "M31",
                    type = DeepSkyType.GALAXY,
                    rightAscensionHours = 0.71f,
                    declinationDegrees = 41.3f,
                    magnitude = 3.4f,
                    majorAxisArcmin = 190f,
                    minorAxisArcmin = 60f,
                    positionAngleDegrees = 35f,
                    distanceLightYears = null,
                ),
            )
        val targets = ProceduralUniverse.clusterTargets(catalog)
        assertEquals(1, targets.size)
        assertEquals("Abell 1656", targets[0].name)
        assertEquals(WarpTargetKind.GALAXY_CLUSTER, targets[0].kind)
    }

    @Test
    fun `星表为空时没有锚点`() {
        assertTrue(ProceduralUniverse.clusterTargets(null).isEmpty())
        assertTrue(ProceduralUniverse.clusterTargets(catalogOf()).isEmpty())
    }

    @Test
    fun `锚点按距离从近到远排`() {
        val catalog =
            catalogOf(
                cluster("far", 1f, 0f, 9e8f),
                cluster("near", 2f, 0f, 1e8f),
                cluster("mid", 3f, 0f, 5e8f),
            )
        val targets = ProceduralUniverse.clusterTargets(catalog)
        assertEquals(listOf("near", "mid", "far"), targets.map { it.name })
    }

    @Test
    fun `每个团生成固定数量的星系`() {
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        val galaxies = ProceduralUniverse.galaxiesOf(cluster)
        assertEquals(ProceduralUniverse.GALAXIES_PER_CLUSTER, galaxies.size)
        galaxies.forEach { galaxy ->
            assertEquals(WarpTargetKind.GALAXY, galaxy.kind)
            assertEquals("成员必须挂在团上", cluster.id, galaxy.parentId)
            assertTrue("id 必须唯一", galaxy.id.isNotBlank())
            assertTrue("距离必须为正", galaxy.distanceLightYears > 0.0)
        }
        assertEquals("id 不能重复", galaxies.size, galaxies.map { it.id }.toSet().size)
    }

    @Test
    fun `每个星系生成固定数量的恒星系`() {
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        val galaxy = ProceduralUniverse.galaxiesOf(cluster).first()
        val systems = ProceduralUniverse.systemsOf(galaxy)
        assertEquals(ProceduralUniverse.SYSTEMS_PER_GALAXY, systems.size)
        systems.forEach { system ->
            assertEquals(WarpTargetKind.PLANETARY_SYSTEM, system.kind)
            assertEquals(galaxy.id, system.parentId)
            assertTrue(system.distanceLightYears > 0.0)
        }
    }

    @Test
    fun `成员方向落在团中心的角半径内`() {
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        ProceduralUniverse.galaxiesOf(cluster).forEach { galaxy ->
            val angle = angularDistanceDegrees(cluster.direction, galaxy.direction)
            assertTrue(
                "成员星系 ${galaxy.name} 偏了 $angle°，超出 ${ProceduralUniverse.CLUSTER_MEMBER_ANGULAR_RADIUS_DEG}°",
                angle <= ProceduralUniverse.CLUSTER_MEMBER_ANGULAR_RADIUS_DEG * 1.05f,
            )
        }
    }

    @Test
    fun `成员距离在团距离的百分二以内`() {
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        ProceduralUniverse.galaxiesOf(cluster).forEach { galaxy ->
            val ratio = galaxy.distanceLightYears / cluster.distanceLightYears
            assertTrue(
                "${galaxy.name} 的距离比 $ratio 超出浮动范围",
                ratio in (1.0 - ProceduralUniverse.MEMBER_DISTANCE_SPREAD)..(1.0 + ProceduralUniverse.MEMBER_DISTANCE_SPREAD),
            )
        }
    }

    @Test
    fun `展开是确定性的`() {
        val catalog = catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f), cluster("Abell 1367", 11.7f, 19.7f, 3.3e8f))
        val clusters = ProceduralUniverse.clusterTargets(catalog)
        val first = ProceduralUniverse.expand(clusters)
        val second = ProceduralUniverse.expand(clusters)
        assertEquals("同输入必须同输出（存档要能还原）", first, second)
    }

    @Test
    fun `展开数量等于层级乘积`() {
        val catalog = catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f), cluster("Abell 1367", 11.7f, 19.7f, 3.3e8f))
        val clusters = ProceduralUniverse.clusterTargets(catalog)
        val all = ProceduralUniverse.expand(clusters)
        val perCluster =
            1 + ProceduralUniverse.GALAXIES_PER_CLUSTER * (1 + ProceduralUniverse.SYSTEMS_PER_GALAXY)
        assertEquals(clusters.size * perCluster, all.size)
    }

    @Test
    fun `恒星系能生成行星系`() {
        val system = ProceduralUniverse.planetarySystemOf("cluster:Abell 1656-G1-S1")
        assertTrue("至少一颗行星", system.planets.isNotEmpty())
        assertEquals("cluster:Abell 1656-G1-S1", system.id)
    }

    @Test
    fun `恒星系的行星系是确定性的`() {
        assertEquals(
            ProceduralUniverse.planetarySystemOf("S1"),
            ProceduralUniverse.planetarySystemOf("S1"),
        )
    }

    @Test
    fun `给错层级的目标不会凭空生成成员`() {
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        assertTrue("星系团不该有星系成员之外的展开", ProceduralUniverse.systemsOf(cluster).isEmpty())
        val galaxy = ProceduralUniverse.galaxiesOf(cluster).first()
        assertTrue("星系不该被当成团展开", ProceduralUniverse.galaxiesOf(galaxy).isEmpty())
    }

    @Test
    fun `团 id 用名字而不是下标`() {
        // 星表重新生成后条目顺序会变；用下标当 id 会让"已探索的团"变成另一个
        val cluster = ProceduralUniverse.clusterTargets(catalogOf(cluster("Abell 1656", 12f, 20f, 3e8f)))[0]
        assertEquals("cluster:Abell 1656", cluster.id)
        assertEquals("Abell 1656", cluster.name)
    }
}
