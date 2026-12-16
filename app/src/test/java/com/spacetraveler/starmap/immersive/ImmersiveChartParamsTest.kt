package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸星图几何参数（需求第 8 条）的回归锁。
 *
 * 锁三件事：
 * 1. 默认值就是需求里的 1.5 m / 21 cm / 10 cm；
 * 2. **严格不等式**不能被闭区间偷偷放宽（`>` 不是 `>=`）；
 * 3. 非法输入经 [ImmersiveChartParams.sanitized] 之后一定落在可执行范围内，
 * 且不会因为浮点余量算出"下界大于上界"而抛异常。
 */
class ImmersiveChartParamsTest {

    @Test
    fun `默认参数就是需求给的三个值`() {
        val params = ImmersiveChartParams.DEFAULT
        assertEquals(1.5, params.cubeEdgeM, 1e-9)
        assertEquals(0.21, params.boundaryRadiusM, 1e-9)
        assertEquals(0.10, params.squeezeDistanceM, 1e-9)
    }

    @Test
    fun `被选中结构半径等于边界半径减一厘米`() {
        assertEquals(0.20, ImmersiveChartParams.DEFAULT.markedStructureRadiusM, 1e-9)
        assertEquals(0.29, ImmersiveChartParams(boundaryRadiusM = 0.30).markedStructureRadiusM, 1e-9)
    }

    @Test
    fun `默认参数合法`() {
        assertTrue(ImmersiveChartParams.DEFAULT.isValid)
    }

    @Test
    fun `立方体边长必须严格大于一米`() {
        assertFalse(ImmersiveChartParams(cubeEdgeM = 1.0).isValid)
        assertTrue(ImmersiveChartParams(cubeEdgeM = 1.01, boundaryRadiusM = 0.21).isValid)
    }

    @Test
    fun `边界半径必须严格小于一米`() {
        assertFalse(ImmersiveChartParams(boundaryRadiusM = 1.0).isValid)
        assertTrue(ImmersiveChartParams(cubeEdgeM = 2.2, boundaryRadiusM = 0.99).isValid)
    }

    @Test
    fun `挤压进程长度必须严格大于五厘米`() {
        assertFalse(ImmersiveChartParams(squeezeDistanceM = 0.05).isValid)
        assertTrue(ImmersiveChartParams(squeezeDistanceM = 0.050001).isValid)
    }

    @Test
    fun `挤压进程长度必须严格小于边界半径`() {
        assertFalse(ImmersiveChartParams(boundaryRadiusM = 0.10, squeezeDistanceM = 0.10).isValid)
        assertTrue(ImmersiveChartParams(boundaryRadiusM = 0.11, squeezeDistanceM = 0.10).isValid)
    }

    @Test
    fun `边界球必须装得进立方体`() {
        // 字面范围都满足：1.05 > 1、0.51 < 1、0.1 > 0.05，但边界球直径 1.02 已经超过 1.05？没有，
        // 这里换成真正装不下的组合：边长 1.01、边界 0.51 ⇒ 直径 1.02 > 1.01。
        assertFalse(ImmersiveChartParams(cubeEdgeM = 1.01, boundaryRadiusM = 0.51).isValid)
        assertTrue(ImmersiveChartParams(cubeEdgeM = 2.0, boundaryRadiusM = 0.51).isValid)
    }

    @Test
    fun `sanitize 把越界输入收进合法范围`() {
        val safe = ImmersiveChartParams(cubeEdgeM = 0.2, boundaryRadiusM = 1.5, squeezeDistanceM = 2.0).sanitized()
        assertTrue(safe.isValid)
        assertTrue(safe.cubeEdgeM > 1.0)
        assertTrue(safe.boundaryRadiusM < 1.0)
        assertTrue(safe.squeezeDistanceM > 0.05)
        assertTrue(safe.squeezeDistanceM < safe.boundaryRadiusM)
        assertTrue(safe.boundaryRadiusM * 2.0 < safe.cubeEdgeM)
    }

    @Test
    fun `sanitize 在浮点上界附近不会算出倒置区间`() {
        val safe = ImmersiveChartParams(
            cubeEdgeM = 8.0,
            boundaryRadiusM = 0.5,
            squeezeDistanceM = ImmersiveChartParams.MAX_BOUNDARY_RADIUS_M - 1e-7,
        ).sanitized()
        assertTrue(safe.isValid)
        assertTrue(safe.squeezeDistanceM < safe.boundaryRadiusM)
    }

    @Test
    fun `sanitize 幂等`() {
        val once = ImmersiveChartParams(cubeEdgeM = 0.4, boundaryRadiusM = 2.0, squeezeDistanceM = 3.0).sanitized()
        assertEquals(once, once.sanitized())
    }

    @Test
    fun `非有限输入退回默认值`() {
        val safe = ImmersiveChartParams(
            cubeEdgeM = Double.NaN,
            boundaryRadiusM = Double.POSITIVE_INFINITY,
            squeezeDistanceM = Double.NEGATIVE_INFINITY,
        ).sanitized()
        assertTrue(safe.isValid)
        assertEquals(ImmersiveChartParams.DEFAULT_CUBE_EDGE_M, safe.cubeEdgeM, 1e-9)
        assertEquals(ImmersiveChartParams.DEFAULT_BOUNDARY_RADIUS_M, safe.boundaryRadiusM, 1e-9)
        assertEquals(ImmersiveChartParams.DEFAULT_SQUEEZE_DISTANCE_M, safe.squeezeDistanceM, 1e-9)
    }

    @Test
    fun `可调区间的上界落在严格不等式的内侧`() {
        val ranges = ImmersiveChartParams.editableRanges(cubeEdgeM = 2.0, boundaryRadiusM = 0.21)
        assertTrue(ranges.boundaryRadiusM.endInclusive < ImmersiveChartParams.MAX_BOUNDARY_RADIUS_M)
        assertTrue(ranges.boundaryRadiusM.endInclusive < 1.0)
        assertTrue(ranges.squeezeDistanceM.endInclusive < 0.21)
        assertEquals(ImmersiveChartParams.MIN_CUBE_EDGE_M, ranges.cubeEdgeM.start, 1e-6)
    }

    @Test
    fun `最小展开半径是立方体半边长 拉伸上限六倍`() {
        assertEquals(0.75, ImmersiveChartParams.DEFAULT.minExpandedRadiusM, 1e-9)
        assertEquals(4.5, ImmersiveChartParams.DEFAULT.maxExpandedRadiusM, 1e-9)
        assertEquals(4.77, ImmersiveChartParams.DEFAULT.softMaxExpandedRadiusM, 1e-9)
    }

    @Test
    fun `立方体半边长与最大中心偏移`() {
        assertEquals(0.75, ImmersiveChartParams.DEFAULT.cubeHalfEdgeM, 1e-9)
        assertEquals(0.55, ImmersiveChartParams.DEFAULT.maxMarkedCenterOffsetM, 1e-9)
    }

    @Test
    fun partialStoredParamsKeepBoundaryAboveExistingSqueeze() {
        val safe = ImmersiveChartParams(Double.NaN, Double.NaN, 0.42).sanitized()
        assertTrue(safe.isValid)
        assertEquals(1.5, safe.cubeEdgeM, 0.0)
        assertEquals(0.42, safe.squeezeDistanceM, 0.0)
    }
}
