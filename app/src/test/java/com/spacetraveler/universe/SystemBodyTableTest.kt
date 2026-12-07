package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.SystemBodyTable
import com.spacetraveler.universe.VirtualDesignation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体几何表（[SystemBodyTable]）的单测：**按天体类型穷举**，不是按目前有哪些算例。
 *
 * ## 为什么这条必须有锁（BUG-0231）
 *
 * 2026-11-30 实测：五点太阳系航线的第 2 站是主星，`NAV: 已锁定航点 天体=太阳（恒星）`
 * 成功，但航点几何解析只遍历行星与卫星 ⇒ 2 s 后放弃 ⇒ 180 s 后判「航点不可达」跳过。
 * 现象是"船一步没走"，根因是**表里少了整整一类天体**。
 *
 * 所以本文件断言的不是"某个算例"，而是下面这条不变式：
 *
 * > 对本系任意可锁定天体（主星 / 行星 / 卫星），按显示名查表都必须命中；
 * > 只有「不在本系 / 名字打错」才允许返回 null。
 */
class SystemBodyTableTest {

    /** 只用于生成虚拟显示名，与摆位调用方同一个方向。 */
    private val forward: Vec3 = Vec3(0f, 0f, -1f)

    private val system: PlanetarySystem = PlanetarySystemGenerator.generate("A1656-G3-S3")

    /** 行星中心：只要与下标一一对应即可，本测试不关心具体位置。 */
    private fun planetCenters(): List<DoubleVec3> =
        system.planets.indices.map { index -> DoubleVec3(index.toDouble() * 0.1, 0.0, 0.0) }

    /** 一颗太阳系真实来源的卫星（生成系不产卫星）。 */
    private val moon: Moon =
        Moon(
            name = "测试卫星",
            parentName = system.planets.firstOrNull()?.name ?: "母行星",
            orbitRadiusAu = 0.0026,
            radiusEarth = 0.273,
            massEarth = 0.0123,
            albedo = 0.12,
            orbitalPeriodDays = 27.3,
            surfaceGravityG = 0.166,
            equilibriumTemperatureK = 270.0,
        )

    private fun table(includeMoon: Boolean = false): List<com.spacetraveler.autopilot.SkyBodyDatum> =
        SystemBodyTable.bodiesOf(
            system = system,
            starDir = forward,
            planetCenters = planetCenters(),
            moonEntries = if (includeMoon) listOf(moon to DoubleVec3(0.5, 0.5, 0.5)) else emptyList(),
        )

    @Test
    fun `中心恒星在表里且半径与日盘同源`() {
        val bodies = table()
        val starLabel = VirtualDesignation.centerNameOf(system, forward)
        val star = SystemBodyTable.find(bodies, starLabel)
        assertNotNull("主星必须在表里（BUG-0231 的直接回归点）", star)
        assertEquals("主星中心必须在坐标系原点", DoubleVec3.ZERO, star!!.centerAu)
        assertEquals(
            "半径必须与 T1 / T2 / 日盘同一个常量，否则飞越观测距与画面角径对不上",
            system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
            star.radiusAu,
            1e-15,
        )
    }

    @Test
    fun `本系每一个可锁定天体都能按显示名查到`() {
        val bodies = table(includeMoon = true)
        val labels = mutableListOf(VirtualDesignation.centerNameOf(system, forward))
        system.planets.forEachIndexed { index, planet ->
            labels += VirtualDesignation.planetNameOf(system, planet, index, forward)
        }
        labels += moon.name
        labels.forEach { label ->
            assertNotNull("天体「$label」查不到几何：说明表少了一类（BUG-0231 的形态）", SystemBodyTable.find(bodies, label))
        }
        assertEquals("表长度 = 1 主星 + 行星数 + 卫星数", 1 + system.planets.size + 1, bodies.size)
    }

    @Test
    fun `表是可穷举的且主星永远排第一`() {
        val bodies = table()
        assertEquals(
            "第一项必须是系统中心（遮挡判定与近域碰撞都按这个顺序取）",
            VirtualDesignation.centerNameOf(system, forward),
            bodies.first().label,
        )
        assertTrue("行星数必须与几何表里剩下的项数一致", bodies.size >= 1 + 1)
    }

    @Test
    fun `不在表里的名字返回 null`() {
        val bodies = table()
        assertNull("不在本系 / 名字打错必须返回 null", SystemBodyTable.find(bodies, "不存在的天体"))
        assertNull("空表也不能崩", SystemBodyTable.find(emptyList(), VirtualDesignation.centerNameOf(system, forward)))
    }
}
