package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.adapter.OrbitPathKind
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.adapter.orbitRingGroupChanged
import com.spacetraveler.universe.adapter.splitOrbitRingGroups
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 尘带投影、透明度上限与跨星系切换。 */
class SystemAsteroidBeltTest {

    private val belt = AsteroidBelts.MAIN_BELT
    // 太阳系主带每侧三个软边采样，加上满密度区的两个端点。
    private val farRows = belt.radii.take(4) + belt.radii.takeLast(4)

    /** 主星天球方向：与 `SystemSkyFromCruise.bodiesOf` 传入的是同一个（`Vec3.FORWARD`）。 */
    private val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION

    @Test
    fun `径向只保留软边和等密度两端且每行闭合`() {
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = OuterSolarView.cruise,
                starStageDirection = starDirection,
            )
        assertEquals("带圈数与半径条数一致", farRows.size, paths.size)
        paths.forEach { ring ->
            assertEquals("方向与亮度必须等长", ring.directions.size, ring.fades.size)
            val first = ring.directions.first()
            val last = ring.directions.last()
            assertTrue(
                "带圈必须闭合（角距 ${angularDistanceDegrees(first, last)}°）",
                angularDistanceDegrees(first, last) < 0.05f,
            )
            assertTrue(
                "方向必须是有限单位向量",
                ring.directions.all { it.lengthSquared() > 0.5f },
            )
        }
    }

    @Test
    fun `带外看它是太阳旁的一小片`() {
        // 开局船在 99 AU 处、所有带圈都在内侧：每条带圈都收成太阳方向附近的一个小闭环。
        // 主带 2.1–3.3 AU 的张角 ≈ asin(3.3/99) ≈ 1.9°，离太阳方向最多两度出头。
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = OuterSolarView.cruise,
                starStageDirection = starDirection,
            )
        val sun = OuterSolarView.viewDirectionToStar
        paths.forEachIndexed { index, ring ->
            val radius = farRows[index]
            val widest = ring.directions.maxOf { angularDistanceDegrees(it, sun) }
            assertTrue(
                "圈 $radius AU 必须收在太阳旁（最大角距 ${widest}°，应 < 6°）",
                widest < 6f,
            )
            assertTrue(
                "圈 $radius AU 不能从太阳身上穿过去",
                ring.directions.minOf { angularDistanceDegrees(it, sun) } > 0.01f,
            )
        }
    }

    @Test
    fun `带内和侧视共面时只显示一条半透明薄带`() {
        for (radius in listOf(0.0, 2.6, 3.3, 99.0)) {
            val ship = SystemCruiseState(radius, 0.0, 0.0)
            val paths = SystemOrbitRings.beltPathsOf(belt, ship, starDirection)
            assertEquals(OrbitPathKind.BELT_EDGE, paths.single().kind)
            val colors = createOrbitRingMeshModel(paths, 1000f).colors.orEmpty()
            assertTrue(colors.isNotEmpty())
            assertTrue(colors.all { it.alpha in 0f..0.32f && it.red <= 0.056f })
        }
    }

    @Test
    fun `不同星系带宽和配色都遵守同一透明度与亮度上限`() {
        val ship = OuterSolarView.cruise
        val planets = SystemOrbitRings.pathsOf(SolarSystem.SYSTEM, ship, starDirection, null)
        for (spec in listOf(belt, belt.copy(innerAu = 1.6, outerAu = 4.2, ringCount = 12, tint = SkyTint(0.5f, 0.8f, 1f)))) {
            val paths = SystemOrbitRings.beltPathsOf(spec, ship, starDirection)
            val groups = splitOrbitRingGroups(planets + paths)
            assertEquals(paths, groups.last())
            assertEquals(planets, groups.dropLast(1).flatten())
            assertTrue(paths.all { it.kind == OrbitPathKind.BELT_ROW })
            assertTrue(orbitRingGroupChanged(paths, paths.map { it.copy(fades = it.fades.map { f -> f * 0.5f }) }))
            val mesh = createOrbitRingMeshModel(paths, 1000f)
            val colors = mesh.colors.orEmpty()
            val columns = paths.first().directions.size - 1
            assertTrue(colors.take(columns).all { it.alpha == 0f })
            assertTrue(colors.takeLast(columns).all { it.alpha == 0f })
            assertTrue(colors.all { maxOf(it.red, it.green, it.blue) <= 0.056f })
            assertEquals(0.32f, colors.maxOf { it.alpha }, 0.001f)
            assertTrue(mesh.triangleIndices.all { it in colors.indices })
        }
    }

    @Test
    fun `带外看时 每圈亮度就是径向密度`() {
        // 远处按径向密度插值，满密度颜色和最终不透明度由材质层限制。
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = OuterSolarView.cruise,
                starStageDirection = starDirection,
            )
        farRows.forEachIndexed { index, radius ->
            val maxFade = paths[index].fades.maxOrNull() ?: 0f
            assertEquals(
                "圈 $radius AU 最大亮度 = 径向密度",
                belt.densityOf(radius).toFloat(),
                maxFade,
                0.05f,
            )
        }
        // 边缘圈密度为 0，整圈都该是 0（界桩圈不可见）
        assertTrue("内缘圈全灭", paths.first().fades.all { it <= 1e-6f })
        assertTrue("外缘圈全灭", paths.last().fades.all { it <= 1e-6f })
        // 两个满密度端点之间只需一次插值。
        assertEquals(1f, paths[3].fades.first(), 1e-6f)
        assertEquals(1f, paths[4].fades.first(), 1e-6f)
    }

    @Test
    fun `带圈用带的颜色与线宽`() {
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = OuterSolarView.cruise,
                starStageDirection = starDirection,
            )
        paths.forEach { ring ->
            assertEquals("带圈顶点色 = 带规格", belt.tint, ring.tint)
            assertEquals("带圈线宽 = 带规格", belt.halfWidthDegrees, ring.halfWidthDegrees, 1e-6f)
        }
    }

    @Test
    fun `退化输入不崩`() {
        // 船恰在采样点上：必须返回有限方向，不能抛异常。
        val atCenter = SystemCruiseState(0.0, 0.0, 0.0)
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = atCenter,
                starStageDirection = starDirection,
            )
        assertEquals(OrbitPathKind.BELT_EDGE, paths.single().kind)
        paths.forEach { ring ->
            assertTrue(ring.directions.all { it.lengthSquared() > 0.5f })
        }
    }
}
