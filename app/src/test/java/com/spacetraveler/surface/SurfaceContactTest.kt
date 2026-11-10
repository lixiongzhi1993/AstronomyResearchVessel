package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析高度场接触判定（`landing-and-terrain.md` §7.2）。
 *
 * 三条必须锁住的性质：
 *
 * 1. **高度是纯函数**：同一个方向采样，结果与船位远近无关（只有距离项在变）；
 * 2. **扫掠不漏山**：一段高速位移上的最小高度必须 ≤ 沿线的任意单点采样；
 * 3. **5 m 判定不被 AU 精度吞掉**：`Float` 在 1 AU 处 ULP ≈ 9 km，本对象必须用 Double。
 */
class SurfaceContactTest {

    /** 地球（有大气、岩质）：半径 6,371 km，种子固定 ⇒ 地形可复现。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 同一颗球的高度场：与 T2 着色器用的是同一个 `forBody` 派生。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 地表方向：−Z（与 `SphereProxy` / 预览测试同一套约定）。 */
    private val down = DoubleVec3(0.0, 0.0, -1.0)

    /** 该方向上的地形高度（米，相对平均球面，可为负）。 */
    private val terrainHeightM = field.heightM(down)

    /**
     * 把"离平均球面 `altitudeM` 米"换成系内 AU 坐标。
     *
     * 中心放在 1 AU 处（真实行星系量级），用来暴露 Float 的精度问题：
     * 中心点若经过 `Vec3`，ULP 会让 5 m 的判定变成 ±9 km。
     */
    private fun shipAtSurfacePlus(altitudeM: Double): DoubleVec3 {
        val distanceM = earth.radiusM + terrainHeightM + altitudeM
        val distanceAu = distanceM / SurfaceProximity.METERS_PER_AU
        return DoubleVec3(CENTER.x, 0.0, -distanceAu)
    }

    @Test
    fun `离地高度等于球心距减去表面半径与地形高度`() {
        val sample = SurfaceContact.sample(shipAtSurfacePlus(100.0), CENTER, earth.radiusM, field)
        assertEquals(100.0, sample.altitudeM, 1e-3)
        assertEquals(-1.0, sample.directionUnit.z, 1e-9)
    }

    @Test
    fun `进入地形内部时离地高度为负`() {
        val sample = SurfaceContact.sample(shipAtSurfacePlus(-250.0), CENTER, earth.radiusM, field)
        assertEquals(-250.0, sample.altitudeM, 1e-3)
    }

    @Test
    fun `5 m 是唯一的触地门槛`() {
        assertTrue(SurfaceContact.hasTouchedDown(5.0))
        assertTrue(SurfaceContact.hasTouchedDown(4.999))
        assertFalse(SurfaceContact.hasTouchedDown(5.001))
        assertFalse(SurfaceContact.hasTouchedDown(Double.POSITIVE_INFINITY))
        assertEquals(
            SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M,
            SurfaceContact.HOVER_ALTITUDE_M,
            0.0,
        )
    }

    @Test
    fun `悬停距离等于表面半径加地形高度加五米`() {
        val sample = SurfaceContact.sample(shipAtSurfacePlus(2.0), CENTER, earth.radiusM, field)
        val hold = SurfaceContact.holdDistanceM(sample, earth.radiusM, field)
        assertEquals(earth.radiusM + terrainHeightM + 5.0, hold, 1e-3)
    }

    @Test
    fun `扫掠的最小高度不超过起点与终点`() {
        // 从"地表上方 10 km"一路穿到"地表下 1 km"：扫掠必须发现 ≤ −1000 m 的采样
        val from = shipAtSurfacePlus(10_000.0)
        val to = shipAtSurfacePlus(-1_000.0)
        val worst = SurfaceContact.minimumAlong(from, to, CENTER, earth.radiusM, field)
        assertTrue("扫掠应发现最低点 ≤ 终点高度，实际 ${worst.altitudeM}", worst.altitudeM <= -999.0)
    }

    @Test
    fun `扫掠在近似水平的位移上不误报触地`() {
        // 沿"地表上方 3 km"的切向移动 3 km：所有采样都远高于 5 m
        val from = shipAtSurfacePlus(3_000.0)
        val to = from + DoubleVec3(3_000.0, 0.0, 0.0) / SurfaceProximity.METERS_PER_AU
        val worst = SurfaceContact.minimumAlong(from, to, CENTER, earth.radiusM, field)
        assertTrue("水平位移不该触地，实际最小离地=${worst.altitudeM}", worst.altitudeM > 1_000.0)
    }

    @Test
    fun `五米判定在 1 AU 尺度上仍然可分辨`() {
        // 逐米逼近：+6 m 不算触地，+4 m 算触地。Float 中心点会把两者都算成同一个数
        val above = SurfaceContact.sample(shipAtSurfacePlus(6.0), CENTER, earth.radiusM, field)
        val below = SurfaceContact.sample(shipAtSurfacePlus(4.0), CENTER, earth.radiusM, field)
        assertFalse(SurfaceContact.hasTouchedDown(above.altitudeM))
        assertTrue(SurfaceContact.hasTouchedDown(below.altitudeM))
        assertTrue(
            "两米之差必须能分辨（Float 在 1 AU 处 ULP ≈ 9 km）",
            above.altitudeM - below.altitudeM > 1.5,
        )
    }

    private companion object {
        /** 天体中心（AU）：放在 1 AU 处，与真实行星系的量级一致。 */
        val CENTER = DoubleVec3(1.0, 0.0, 0.0)
    }
}
