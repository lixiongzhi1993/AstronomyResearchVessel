package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 小行星带**天球投影淡带**的投影锁（阶段 2.4）。
 *
 * 带走的是与行星轨道线同一条投影管线，但亮度规则不同（径向密度 × 重合归一，
 * 无行星就近高亮）。这里锁四件事：圈数、闭合、重合归一、以及带外看它是太阳旁的一小片。
 */
class SystemAsteroidBeltTest {

    private val belt = AsteroidBelts.MAIN_BELT

    /** 主星天球方向：与 `SystemSkyFromCruise.bodiesOf` 传入的是同一个（`Vec3.FORWARD`）。 */
    private val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION

    @Test
    fun `一圈一条闭合线`() {
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = SolarSystemOpening.cruise,
                starStageDirection = starDirection,
            )
        assertEquals("带圈数与半径条数一致", belt.radii.size, paths.size)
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
                cruise = SolarSystemOpening.cruise,
                starStageDirection = starDirection,
            )
        val sun = SolarSystemOpening.viewDirectionToStar
        paths.forEachIndexed { index, ring ->
            val radius = belt.radii[index]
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
    fun `船进带内时 覆盖整圈的圈归一 未覆盖的保持满亮度`() {
        // 船放在带内 2.6 AU、黄道面上：带圈里半径 ≥ 2.6 的会投成绕船的大圆并互相重合，
        // 逐圈压到 1/重合圈数；半径 < 2.6 的投成主星方向的弧，不参与叠加、保持满亮度。
        val ship = SystemCruiseState(xAu = 2.6, yAu = 0.0, zAu = 0.0)
        val shipRadiusAu = sqrt(ship.xAu * ship.xAu + ship.zAu * ship.zAu)
        val wrapping = belt.radii.count { it >= shipRadiusAu }
        assertTrue("带内必须有多圈覆盖整圈（实际 $wrapping）", wrapping >= 2)
        val wrapWeight = 1f / wrapping

        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = ship,
                starStageDirection = starDirection,
            )
        belt.radii.forEachIndexed { index, radius ->
            val expectedBrightness =
                (belt.densityOf(radius) * (if (radius >= shipRadiusAu) wrapWeight else 1f)).toFloat()
            val maxFade = paths[index].fades.maxOrNull() ?: 0f
            assertEquals(
                "圈 $radius AU 的最大亮度 = 密度 × 归一（覆盖整圈=${radius >= shipRadiusAu}）",
                expectedBrightness,
                maxFade,
                0.05f,
            )
        }
    }

    @Test
    fun `带外看时 每圈亮度就是径向密度`() {
        // 船在带外（99 AU）：没有任何圈覆盖整圈，归一系数回到 1，
        // 每圈最大亮度 = 径向密度 —— 中间圈满亮、边缘圈（2.1 / 3.3）为 0。
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = SolarSystemOpening.cruise,
                starStageDirection = starDirection,
            )
        belt.radii.forEachIndexed { index, radius ->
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
        // 带心圈满亮
        val midIndex = belt.radii.indices.minBy { kotlin.math.abs(belt.radii[it] - 2.6) }
        assertEquals("带心圈满亮", 1f, paths[midIndex].fades.maxOrNull() ?: 0f, 0.05f)
    }

    @Test
    fun `带圈用带的颜色与线宽`() {
        val paths =
            SystemOrbitRings.beltPathsOf(
                belt = belt,
                cruise = SolarSystemOpening.cruise,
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
        assertEquals(belt.radii.size, paths.size)
        paths.forEach { ring ->
            assertTrue(ring.directions.all { it.lengthSquared() > 0.5f })
        }
    }
}
