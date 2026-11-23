package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体表面经纬度与当地 ENU 基的回归锁（2026-11-18 负责人需求）。
 *
 * 期望值都是**按定义独立算出来**的（`+Y` 极轴、`+Z` 本初子午线），
 * 不是把实现里的表达式抄一遍 —— 抄一遍的用例只能证明"代码没变"。
 */
class SurfaceGeoTest {

    private val northPole = DoubleVec3(0.0, 1.0, 0.0)
    private val primeMeridian = DoubleVec3(0.0, 0.0, 1.0)
    private val eastAtPrime = DoubleVec3(1.0, 0.0, 0.0)

    @Test
    fun `赤道本初子午线是零度零度`() {
        assertEquals(0.0, SurfaceGeo.latitudeDegrees(primeMeridian), 1e-9)
        assertEquals(0.0, SurfaceGeo.longitudeDegrees(primeMeridian), 1e-9)
    }

    @Test
    fun `极点纬度正负九十度`() {
        assertEquals(90.0, SurfaceGeo.latitudeDegrees(northPole), 1e-9)
        assertEquals(-90.0, SurfaceGeo.latitudeDegrees(-northPole), 1e-9)
        assertFalse("极点经度无意义，读数方要能识别", SurfaceGeo.hasDefinedLongitude(northPole))
        assertTrue(SurfaceGeo.hasDefinedLongitude(primeMeridian))
    }

    @Test
    fun `东经九十度是正X`() {
        assertEquals(90.0, SurfaceGeo.longitudeDegrees(eastAtPrime), 1e-9)
        // 反方向：西经 90° 要绕成 270°，不是 −90°
        assertEquals(270.0, SurfaceGeo.longitudeDegrees(-eastAtPrime), 1e-9)
        assertEquals(180.0, SurfaceGeo.longitudeDegrees(-primeMeridian), 1e-9)
    }

    @Test
    fun `任意方向经度都落在零到三百六十之间`() {
        // 扫一圈赤道 + 几条斜线，逐个检查区间（`-0.0` 也要变成 0）
        listOf(0.0, 15.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0, 359.9).forEach { degrees ->
            val radians = Math.toRadians(degrees)
            listOf(0.0, 30.0, -30.0, 60.0).forEach { latitudeDegrees ->
                val latitude = Math.toRadians(latitudeDegrees)
                val direction =
                    DoubleVec3(
                        x = cos(latitude) * sin(radians),
                        y = sin(latitude),
                        z = cos(latitude) * cos(radians),
                    )
                val longitude = SurfaceGeo.longitudeDegrees(direction)
                assertTrue("经度必须落在 [0, 360)，实际 $longitude", longitude >= 0.0 && longitude < 360.0)
                assertEquals(degrees, longitude, 1e-6)
                assertEquals(latitudeDegrees, SurfaceGeo.latitudeDegrees(direction), 1e-9)
            }
        }
    }

    @Test
    fun `赤道本初子午线的ENU基是东X北Z天顶Y`() {
        val enu = SurfaceGeo.enuOf(primeMeridian)!!
        assertEquals(0.0, enu.up.distanceTo(primeMeridian), 1e-12)
        // east = 极轴 × 天顶 = (+Y) × (+Z) = +X
        assertEquals(0.0, enu.east.distanceTo(eastAtPrime), 1e-12)
        // north = 天顶 × 东 = (+Z) × (+X) = +Y
        assertEquals(0.0, enu.north.distanceTo(northPole), 1e-12)
    }

    @Test
    fun `极点也返回正交右手基`() {
        // 极点是唯一会让"参考轴 × 天顶"退化的位置；结果方向不重要，稳定性才重要
        listOf(northPole, -northPole).forEach { pole ->
            val enu = SurfaceGeo.enuOf(pole)!!
            assertTrue(
                "极点 ENU 必须是正交右手系：${enu.up.describe()} / ${enu.east.describe()} / ${enu.north.describe()}",
                DoubleVec3.isOrthonormalRightHanded(enu.east, enu.north, enu.up),
            )
        }
    }

    @Test
    fun `零向量不给基`() {
        assertEquals(null, SurfaceGeo.enuOf(DoubleVec3.ZERO))
    }

    @Test
    fun `ENU分量与方向互为逆`() {
        val enu = SurfaceGeo.enuOf(DoubleVec3(0.3, 0.2, 0.9).normalized())!!
        val direction = DoubleVec3(-0.4, 0.5, 0.76).normalized()
        val components = SurfaceGeo.toEnuComponents(direction, enu)
        val back = SurfaceGeo.fromEnuComponents(components, enu)
        assertEquals(0.0, back.distanceTo(direction), 1e-12)
        // 单位向量的 ENU 分量长度必须是 1（这一步错说明基不是正交的）
        assertEquals(1.0, components.length(), 1e-12)
    }

    @Test
    fun `航向俯仰能构造出对应的方向`() {
        val enu = SurfaceGeo.enuOf(primeMeridian)!!
        assertEquals(0.0, SurfaceGeo.directionOf(0.0, 0.0, enu).distanceTo(enu.north), 1e-12)
        assertEquals(0.0, SurfaceGeo.directionOf(90.0, 0.0, enu).distanceTo(enu.east), 1e-12)
        assertEquals(0.0, SurfaceGeo.directionOf(0.0, 90.0, enu).distanceTo(enu.up), 1e-12)
        assertEquals(
            "抬头 30° 的航向 0 应该是 北·cos30 + 天顶·sin30",
            0.0,
            SurfaceGeo.directionOf(0.0, 30.0, enu)
                .distanceTo((enu.north * cos(Math.toRadians(30.0)) + enu.up * 0.5).normalized()),
            1e-12,
        )
    }

    @Test
    fun `换参考轴仍然是正交基`() {
        // 参考轴只影响"东朝哪"，不影响纬度与正交性
        val direction = DoubleVec3(0.2, 0.7, -0.68).normalized()
        val fromPole = SurfaceGeo.enuOf(direction)!!
        val fromX = SurfaceGeo.enuOf(direction, DoubleVec3(1.0, 0.0, 0.0))!!
        assertEquals(0.0, fromPole.up.distanceTo(fromX.up), 1e-12)
        assertTrue(
            DoubleVec3.isOrthonormalRightHanded(fromX.east, fromX.north, fromX.up),
        )
    }
}
