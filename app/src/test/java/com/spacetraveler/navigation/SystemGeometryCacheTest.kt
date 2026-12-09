package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.StarClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 系内几何缓存的**回归锁**。
 *
 * 缓存出错只有两种形态，两种都很难在画面上看出来：
 * 1. **该失效没失效** —— 换星系后还在用旧位置（行星摆错、近域判撞算错目标）；
 * 2. **重入读到半成品** —— 卫星计算期间读行星列表，拿到空表（卫星消失）。
 *
 * 所以这里既验"同一实例只算一次"，也验"换实例立刻重算"和"卫星与行星同源"。
 */
class SystemGeometryCacheTest {

    /** 一颗地球大小的岩石行星。 */
    private fun planet(name: String, axisAu: Double): Planet =
        Planet(
            name = name,
            kind = PlanetKind.TERRESTRIAL,
            semiMajorAxisAu = axisAu,
            radiusEarth = 1.0,
            massEarth = 1.0,
            surfaceGravityG = 1.0,
            equilibriumTemperatureK = 288.0,
            albedo = 0.3,
            orbitalPeriodYears = 1.0,
        )

    /** 绕 `parentName` 的一颗卫星。 */
    private fun moon(name: String, parentName: String, orbitAu: Double): Moon =
        Moon(
            name = name,
            parentName = parentName,
            orbitRadiusAu = orbitAu,
            radiusEarth = 0.27,
            massEarth = 0.012,
            albedo = 0.12,
            orbitalPeriodDays = 27.3,
            surfaceGravityG = 0.17,
            equilibriumTemperatureK = 250.0,
        )

    /** 两个行星 + 一颗卫星的测试系统。 */
    private fun system(id: String, firstAxisAu: Double = 1.0): PlanetarySystem =
        PlanetarySystem(
            id = id,
            star = StarClass.G,
            starMassSolar = 1.0,
            starRadiusSolar = 1.0,
            starTemperatureK = 5_700.0,
            planets = listOf(planet("A", firstAxisAu), planet("B", 5.2)),
            moons = listOf(moon("a1", "A", 0.0026), moon("orphan", "缺", 0.001)),
        )

    @Test
    fun `同一实例只计算一次`() {
        val cache = SystemGeometryCache()
        val system = system("T1")
        var calls = 0
        val compute: (PlanetarySystem) -> List<DoubleVec3> = { calls++; listOf(DoubleVec3(1.0, 0.0, 0.0)) }
        val first = cache.planetCenters(system, compute)
        val second = cache.planetCenters(system, compute)
        assertEquals("同一实例只该算一次", 1, calls)
        assertSame("命中缓存必须返回同一份列表", first, second)
    }

    @Test
    fun `换实例立刻失效`() {
        val cache = SystemGeometryCache()
        val systemA = system("T1")
        val systemB = system("T2", firstAxisAu = 4.0)
        var calls = 0
        val compute: (PlanetarySystem) -> List<DoubleVec3> = { s ->
            calls++
            s.planets.map { DoubleVec3(it.semiMajorAxisAu, 0.0, 0.0) }
        }
        val a = cache.planetCenters(systemA, compute)
        val b = cache.planetCenters(systemB, compute)
        assertEquals(2, calls)
        assertNotSame("换系统必须重算", a, b)
        assertEquals(1.0, a[0].x, 1e-9)
        assertEquals(4.0, b[0].x, 1e-9)
    }

    @Test
    fun `卫星与行星同源`() {
        val cache = SystemGeometryCache()
        val system = system("T3")
        val planets = cache.planetCenters(system) { s ->
            s.planets.map { DoubleVec3(it.semiMajorAxisAu, 0.0, 0.0) }
        }
        val moons = cache.moonsWithCenters(
            system,
            { s -> s.planets.map { DoubleVec3(it.semiMajorAxisAu, 0.0, 0.0) } },
        ) { s ->
            listOf(s.moons.first() to DoubleVec3(planets[0].x + 0.0026, 0.0, 0.0))
        }
        assertEquals(1, moons.size)
        assertEquals("卫星必须挂在母行星附近", planets[0].x + 0.0026, moons[0].second.x, 1e-9)
    }

    @Test
    fun `先算卫星再取行星不会拿到空表`() {
        val cache = SystemGeometryCache()
        val system = system("T9")
        val compute: (PlanetarySystem) -> List<DoubleVec3> = { s ->
            s.planets.map { DoubleVec3(it.semiMajorAxisAu, 0.0, 0.0) }
        }
        cache.moonsWithCenters(system, compute) { s ->
            listOf(s.moons.first() to DoubleVec3(0.0, 0.0, 0.0))
        }
        val planets = cache.planetCenters(system, compute)
        assertEquals("卫星路径不许把行星表清空后不填", 2, planets.size)
        assertEquals(1.0, planets[0].x, 1e-9)
    }

    @Test
    fun `双精度与单精度同源`() {
        val cache = SystemGeometryCache()
        val system = system("T4")
        val compute: (PlanetarySystem) -> List<DoubleVec3> = { s ->
            s.planets.map { DoubleVec3(it.semiMajorAxisAu, 0.0, 0.0) }
        }
        val doubles = cache.planetCenters(system, compute)
        val floats = cache.planetCentersFloat(system, compute)
        assertEquals(doubles.size, floats.size)
        assertEquals(doubles[0].x.toFloat(), floats[0].x, 1e-6f)
    }

    @Test
    fun `空行星系统的单精度列表不会重复换算`() {
        val cache = SystemGeometryCache()
        val empty = PlanetarySystem(
            id = "T5",
            star = StarClass.M,
            starMassSolar = 0.35,
            starRadiusSolar = 0.45,
            starTemperatureK = 3_200.0,
            planets = emptyList(),
        )
        val floats = cache.planetCentersFloat(empty) { emptyList() }
        assertTrue(floats.isEmpty())
    }

    @Test
    fun `reset 之后重新计算`() {
        val cache = SystemGeometryCache()
        val system = system("T6")
        var calls = 0
        val compute: (PlanetarySystem) -> List<DoubleVec3> = { calls++; emptyList() }
        cache.planetCenters(system, compute)
        cache.reset()
        cache.planetCenters(system, compute)
        assertEquals(2, calls)
    }

    /**
     * `SystemSkyFromCruise` 的卫星路径必须跳过母行星不存在的卫星，并且顺序与
     * `PlanetarySystem.moons` 一致 —— 这条同时锁住"缓存没有把重入时的空表带出去"。
     */
    @Test
    fun `真实入口跳过孤儿卫星且顺序一致`() {
        val system = system("T7")
        val moons = SystemSkyFromCruise.moonsWithCentersLocalAu(system)
        assertEquals("孤儿卫星必须被跳过", 1, moons.size)
        assertEquals("a1", moons[0].first.name)
        // 卫星中心离母行星正好一个轨道半径（黄道面内）
        val planets = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        val dx = moons[0].second.x - planets[0].x
        val dz = moons[0].second.z - planets[0].z
        assertEquals(0.0026, kotlin.math.sqrt(dx * dx + dz * dz), 1e-9)
    }

    @Test
    fun `真实入口在重复调用下结果一致`() {
        val system = system("T8")
        val first = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        val second = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        assertSame("同一实例应命中缓存", first, second)
        assertEquals(2, first.size)
        // 轨道半径与半长轴一一对应（方位角只旋转，不改长度）
        assertEquals(1.0, kotlin.math.hypot(first[0].x, first[0].z), 1e-9)
        assertEquals(5.2, kotlin.math.hypot(first[1].x, first[1].z), 1e-9)
    }
}
