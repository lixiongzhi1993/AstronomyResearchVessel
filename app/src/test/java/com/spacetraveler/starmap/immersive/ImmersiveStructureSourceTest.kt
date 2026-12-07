package com.spacetraveler.starmap.immersive

import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.GalaxyGroupRecord
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 展开链的结构表（纯领域）：id 形态、层级、坐标不越界、色温反推。
 *
 * 这一层是"星表 → 立方体里的光点"的唯一翻译，错了会同时错三件事：
 * 光点位置越界（被六面裁掉）、层级不匹配（点了没反应）、雾色不对。
 */
class ImmersiveStructureSourceTest {

    /** 造一张够用的星表：三个群，距离从近到远。 */
    private val catalog: ChartCatalog = ChartCatalog(
        groups = listOf(
            GalaxyGroupRecord(pgc = 1, memberCount = 12, positionMpc = ChartVector(10.0, 0.0, 0.0)),
            GalaxyGroupRecord(pgc = 2, memberCount = 900, positionMpc = ChartVector(0.0, 30.0, 0.0)),
            GalaxyGroupRecord(pgc = 3, memberCount = 4000, positionMpc = ChartVector(0.0, 0.0, 60.0)),
        ),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    private val params = ImmersiveChartParams.DEFAULT

    @Test
    fun `壳态没有光点`() {
        assertTrue(ImmersiveStructureSource.structuresOf(null, params, catalog).isEmpty())
    }

    @Test
    fun `星表没读完时没有光点`() {
        val cmb = ImmersiveStructure.microwaveBackground(params)
        assertTrue(ImmersiveStructureSource.structuresOf(cmb, params, null).isEmpty())
    }

    @Test
    fun `展开微波背景后光点是星系群`() {
        val cmb = ImmersiveStructure.microwaveBackground(params)
        val structures = ImmersiveStructureSource.structuresOf(cmb, params, catalog)
        assertEquals(3, structures.size)
        assertTrue(structures.all { it.tier == ImmersiveTier.GALAXY_CLUSTER })
        assertTrue(structures.all { it.expandable })
        assertEquals(ImmersiveStructureSource.clusterId(1), structures[0].id)
    }

    @Test
    fun `光点全部落在立方体内侧`() {
        val cmb = ImmersiveStructure.microwaveBackground(params)
        val half = params.cubeHalfEdgeM
        for (structure in ImmersiveStructureSource.structuresOf(cmb, params, catalog)) {
            assertTrue(abs(structure.centerM.x) <= half)
            assertTrue(abs(structure.centerM.y) <= half)
            assertTrue(abs(structure.centerM.z) <= half)
        }
    }

    @Test
    fun `最近的群最靠近立方体中心`() {
        val cmb = ImmersiveStructure.microwaveBackground(params)
        val structures = ImmersiveStructureSource.structuresOf(cmb, params, catalog)
        val distances = structures.map { it.centerM.length() }
        assertTrue("最近的群应最近：$distances", distances[0] < distances.last())
    }

    @Test
    fun `展开星系群后光点是星系 再展开是行星系`() {
        val cluster = ImmersiveStructure(
            id = ImmersiveStructureSource.clusterId(2),
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "星系群 2",
            centerM = com.spacetraveler.math.Vec3.ZERO,
            radiusM = 0.01,
        )
        val galaxies = ImmersiveStructureSource.structuresOf(cluster, params, catalog)
        assertTrue("应有星系光点", galaxies.isNotEmpty())
        assertTrue(galaxies.all { it.tier == ImmersiveTier.GALAXY })
        assertTrue(galaxies.all { ImmersiveStructureSource.pgcOf(it.id) == 2 })
        assertNotNull(galaxies.first().spectrumKelvin)

        val systems = ImmersiveStructureSource.structuresOf(galaxies.first(), params, catalog)
        assertTrue("星系里应有行星系光点", systems.isNotEmpty())
        assertTrue(systems.all { it.tier == ImmersiveTier.PLANETARY_SYSTEM })
        assertNotNull(systems.first().spectrumKelvin)
    }

    @Test
    fun `展开行星系后光点是有色的天体且不可再展开`() {
        val system = ImmersiveStructure(
            id = ImmersiveStructureSource.systemId(pgc = 2, galaxyIndex = 1, systemIndex = 3),
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "行星系 3",
            centerM = com.spacetraveler.math.Vec3.ZERO,
            radiusM = 0.01,
        )
        val bodies = ImmersiveStructureSource.structuresOf(system, params, catalog)
        assertTrue("应有天体光点", bodies.isNotEmpty())
        assertTrue(bodies.all { it.tier == ImmersiveTier.CELESTIAL_BODY })
        assertTrue("天体是终点层，不能展开", bodies.none { it.expandable })
        assertTrue(bodies.none { it.spectrumKelvin == null })
    }

    @Test
    fun `id 拆分与非法 id`() {
        val id = ImmersiveStructureSource.bodyId(
            pgc = 17, galaxyIndex = 1, systemIndex = 4, bodyIndex = 2,
        )
        assertEquals(17, ImmersiveStructureSource.pgcOf(id))
        assertEquals(1, ImmersiveStructureSource.starIndexOf(id))
        assertEquals(4, ImmersiveStructureSource.systemIndexOf(id))
        assertEquals(2, ImmersiveStructureSource.bodyIndexOf(id))
        assertNull(ImmersiveStructureSource.pgcOf("Sol"))
        assertNull(ImmersiveStructureSource.pgcOf("ic"))
        assertNull(ImmersiveStructureSource.starIndexOf(ImmersiveStructureSource.clusterId(5)))
    }

    @Test
    fun `色温反推保持单调`() {
        val red = ImmersiveStructureSource.kelvinOf(255, 90, 60)
        val white = ImmersiveStructureSource.kelvinOf(255, 255, 255)
        val blue = ImmersiveStructureSource.kelvinOf(150, 190, 255)
        assertNotNull(red)
        assertNotNull(white)
        assertNotNull(blue)
        assertTrue("越蓝温度越高：$red < $white < $blue", red!! < white!! && white < blue!!)
    }

    @Test
    fun `全黑颜色没有色温`() {
        assertNull(ImmersiveStructureSource.kelvinOf(0, 0, 0))
        assertNull(ImmersiveStructureSource.kelvinOf(-1, 0, 0))
    }
}
