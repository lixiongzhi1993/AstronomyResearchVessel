package com.spacetraveler.surface

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 体心临边光晕的**几何换算**判据（BUG-0360）。
 *
 * 锁的是"平面贴图那一圈正好落在球的剪影上"这一条：它错了，画面就变成
 * "球外面套了一个略小 / 略大的亮环"，而这条错误在任何高度都只差百分之几，
 * 靠肉眼几乎判不出来 —— 只能靠公式与几个锚点高度对拍。
 *
 * 参照口径：`PlanetSurfaceShaderSurface` 里圆面的 `flatRadiusM = R / cosθ`
 * （`sinθ = R/d`），两者必须是同一个数。
 */
class LimbHaloGeometryTest {

    private val earthRadiusM = 6_371_000.0

    private fun referencePlaneRadiusM(radiusM: Double, distanceM: Double): Double {
        val sinHalf = radiusM / distanceM
        val cosHalf = sqrt(1.0 - sinHalf * sinHalf)
        return radiusM / cosHalf
    }

    @Test
    fun `与圆面的平面半径逐位一致`() {
        for (altitudeKm in listOf(60.0, 120.0, 400.0, 985.0, 20_000.0)) {
            val distanceM = earthRadiusM + altitudeKm * 1_000.0
            val actual = LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, distanceM)
            val expected = referencePlaneRadiusM(earthRadiusM, distanceM)
            assertEquals("$altitudeKm km 高度的剪影平面半径", expected, actual, 1e-6 * expected)
        }
    }

    @Test
    fun `远距离收敛到天体半径`() {
        // 100 个半径远：剪影平面半径只比真半径大 0.005%（tanθ ≈ sinθ）
        val far = LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, earthRadiusM * 100.0)
        assertEquals(earthRadiusM, far, earthRadiusM * 1e-3)
    }

    @Test
    fun `近地面明显大于天体半径`() {
        // 400 km：sinθ = R/(R+400km) = 0.941，cosθ = 0.338 ⇒ 平面半径 ≈ 2.95 R。
        // 直接拿 R 画会缩进剪影一大截（屏幕上是一个套在球里的小环）。
        val near = LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, earthRadiusM + 400_000.0)
        val ratio = near / earthRadiusM
        assertTrue("400 km 处平面半径比应约为 2.95（实际 $ratio）", ratio > 2.90 && ratio < 3.00)
    }

    @Test
    fun `四边形半边长等于剪影平面半径乘外径比`() {
        val distanceM = earthRadiusM + 300_000.0
        val silhouette = LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, distanceM)
        val halfExtent = LimbHaloGeometry.quadHalfExtentM(earthRadiusM, distanceM)
        assertEquals(silhouette * LimbHaloGeometry.RADIUS_RATIO, halfExtent, 1e-6 * halfExtent)
        // 外径比必须与 T2 圆面外圈同一个数（换层时那一圈不能缩一下）
        assertEquals(
            com.spacetraveler.surface.adapter.PLANET_HALO_RADIUS_RATIO.toDouble(),
            LimbHaloGeometry.RADIUS_RATIO.toDouble(),
            0.0,
        )
    }

    @Test
    fun `退化输入返回 0 而不是 NaN`() {
        assertEquals(0.0, LimbHaloGeometry.silhouettePlaneRadiusM(0.0, 1.0), 0.0)
        assertEquals(0.0, LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, earthRadiusM), 0.0)
        assertEquals(0.0, LimbHaloGeometry.silhouettePlaneRadiusM(earthRadiusM, earthRadiusM * 0.5), 0.0)
        assertEquals(0.0, LimbHaloGeometry.silhouettePlaneRadiusM(Double.NaN, 1.0), 0.0)
        assertEquals(0.0, LimbHaloGeometry.quadHalfExtentM(earthRadiusM, Double.NaN), 0.0)
    }
}
