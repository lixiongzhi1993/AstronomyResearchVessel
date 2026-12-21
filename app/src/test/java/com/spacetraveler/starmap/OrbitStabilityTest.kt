package com.spacetraveler.starmap

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轨道可绘制性判据的单测（负责人 2026-11-16 的 W1 要求）。
 *
 * ## 锁的是这三条
 *
 * 1. 单星系统的行星**全都**画轨道（分离度为 0，不该被倍率判据误杀）；
 * 2. 多星系统的行星只有 `a ≥ 2.8 × 分离度` 才画（Holman & Wiegert 的保守形式）；
 * 3. 三星系统**不是一刀切不画**：内圈站不住的只画天体，外圈照画 ——
 *    这是"只显示可以计算出的部分轨道线"的可判定形式。
 */
class OrbitStabilityTest {

    @Test
    fun `单星系统没有分离度，所有行星轨道都可画`() {
        assertEquals(0.0, OrbitStability.separationAu(listOf(ChartVector.ZERO)), 1e-9)
        assertTrue(OrbitStability.planetOrbitDrawable(0.45, 0.0))
        assertTrue("没有轨道半径的天体不画", !OrbitStability.planetOrbitDrawable(0.0, 0.0))
    }

    @Test
    fun `分离度取恒星到质心最大距离的两倍`() {
        val separation =
            OrbitStability.separationAu(
                listOf(ChartVector(-0.7, 0.0, 0.0), ChartVector(0.7, 0.0, 0.0)),
            )
        assertEquals(1.4, separation, 1e-9)
    }

    @Test
    fun `环双星轨道的门槛是分离度的 2_8 倍`() {
        val separation = 2.0
        val threshold = OrbitStability.CIRCUMBINARY_ORBIT_MIN_RATIO * separation
        assertFalse(
            "刚好在门槛内：这条轨道会被伴星扰动，不能画",
            OrbitStability.planetOrbitDrawable(threshold * 0.99, separation),
        )
        assertTrue(
            "刚好在门槛外：可以画",
            OrbitStability.planetOrbitDrawable(threshold * 1.01, separation),
        )
    }

    @Test
    fun `层级可判定看的是周期比而不是半长轴比`() {
        // a 比 3.0 ⇒ T 比 5.196 ≥ 5 ⇒ 可判定
        assertTrue(OrbitStability.hierarchyDrawable(1.0, 3.0))
        // a 比 2.9 ⇒ T 比 4.94 < 5 ⇒ 不可判定
        assertFalse(OrbitStability.hierarchyDrawable(1.0, 2.9))
        assertFalse("脏数据一律不可判定", OrbitStability.hierarchyDrawable(0.0, 3.0))
        assertFalse("脏数据一律不可判定", OrbitStability.hierarchyDrawable(1.0, Double.NaN))
    }

    @Test
    fun `三星系统只画站得住的那部分轨道`() {
        var triples = 0
        var withHidden = 0
        var allDrawable = 0
        for (pgc in 1..800) {
            for (ordinal in 0 until 8) {
                if (ChartPlanetarySystem.multiplicity(pgc, ordinal) != 3) continue
                triples++
                val bodies = ChartPlanetarySystem.of(pgc, ordinal).bodies
                val stars = bodies.take(3)
                val planets = bodies.drop(3)
                val separation = OrbitStability.separationAu(stars.map { it.positionAu })
                planets.forEach { planet ->
                    // 行星的轨道半径取水平面内的距离（Y 是抬升，最多 4%）
                    val radius = hypot(planet.positionAu.x, planet.positionAu.z)
                    assertEquals(
                        "轨道线的有无必须与判据一致（pgc=$pgc ordinal=$ordinal）",
                        OrbitStability.planetOrbitDrawable(radius, separation),
                        planet.orbitRadiusAu > 0.0,
                    )
                }
                if (planets.any { it.orbitRadiusAu == 0.0 }) withHidden++
                if (planets.all { it.orbitRadiusAu > 0.0 }) allDrawable++
            }
        }
        assertTrue("扫描范围内应该有三级系统", triples > 0)
        assertTrue("至少要有一个三星系统存在站不住的内圈行星（否则这条规则等于没生效）", withHidden > 0)
        assertTrue("外圈的行星仍然要画出轨道（不能一刀切全不画）", allDrawable > 0)
    }

    @Test
    fun `双星系统也按同一条判据逐个天体判`() {
        var binaries = 0
        for (pgc in 1..400) {
            for (ordinal in 0 until 8) {
                if (ChartPlanetarySystem.multiplicity(pgc, ordinal) != 2) continue
                binaries++
                val bodies = ChartPlanetarySystem.of(pgc, ordinal).bodies
                val separation = OrbitStability.separationAu(bodies.take(2).map { it.positionAu })
                bodies.drop(2).forEach { planet ->
                    val radius = hypot(planet.positionAu.x, planet.positionAu.z)
                    assertEquals(
                        "双星系统的行星轨道判据（pgc=$pgc ordinal=$ordinal）",
                        OrbitStability.planetOrbitDrawable(radius, separation),
                        planet.orbitRadiusAu > 0.0,
                    )
                }
            }
        }
        assertTrue("扫描范围内应该有双星系统", binaries > 0)
    }
}
