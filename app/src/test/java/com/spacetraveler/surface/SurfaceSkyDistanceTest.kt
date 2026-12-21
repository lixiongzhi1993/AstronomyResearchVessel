package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地表天空层半径（[SurfaceSkyDistance]）的纯函数锁 —— BUG-0217 的回归判据。
 *
 * ## 锁的是什么
 *
 * 一条不变式：**天空层半径必须大于地形真实覆盖半径**。
 * 破了它，加法 / 半透明天空层（读深度、不写深度）就会通过深度测试压在整片地面上，
 * 只在脚下 `√(R² − 眼高²)` 以内被地形挡掉 ⇒ 用户看到的"一圈硬边、圈内没有雾"。
 *
 * 这条不变式以前没人守，因为半径是从"天球半径 10 m"直接乘出来的，
 * 而地形画到 1948 m —— 两个数字分别看都对，放在一起差两个数量级。
 */
class SurfaceSkyDistanceTest {

    /** `T3-DIAG` 在 5 m 眼高、地球贴地时读到的真实覆盖半径（米），与 `雾饱和=` 同一份数。 */
    private val observedTerrainReachM = 1948.0

    @Test
    fun `贴地实测覆盖半径下_天空层必须在地形之外`() {
        val radius = SurfaceSkyDistance.layerRadiusM(observedTerrainReachM)
        assertEquals(observedTerrainReachM * 1.5, radius, 1e-6)
        assertTrue(
            "天空层半径 ${radius}m 必须**严格大于**地形覆盖 ${observedTerrainReachM}m，" +
                "否则加法层会压在地面上（BUG-0217）",
            radius > observedTerrainReachM,
        )
    }

    @Test
    fun `地形还没报出覆盖半径时退回下限而不是零`() {
        // 首帧 / 还没 attach：lastViewDistanceM 是 0。零半径球会让整个天空层消失。
        assertEquals(SurfaceSkyDistance.MIN_LAYER_RADIUS_M, SurfaceSkyDistance.layerRadiusM(0.0), 0.0)
        assertEquals(SurfaceSkyDistance.MIN_LAYER_RADIUS_M, SurfaceSkyDistance.layerRadiusM(-1.0), 0.0)
        assertEquals(
            SurfaceSkyDistance.MIN_LAYER_RADIUS_M,
            SurfaceSkyDistance.layerRadiusM(Double.NaN),
            0.0,
        )
        assertEquals(
            SurfaceSkyDistance.MIN_LAYER_RADIUS_M,
            SurfaceSkyDistance.layerRadiusM(Double.POSITIVE_INFINITY),
            0.0,
        )
    }

    @Test
    fun `覆盖半径变大时天空层单调变远`() {
        val samples = listOf(500.0, 1000.0, observedTerrainReachM, 5000.0, 20_000.0)
        val radii = samples.map { SurfaceSkyDistance.layerRadiusM(it) }
        for (index in 1 until radii.size) {
            assertTrue(
                "覆盖半径 ${samples[index - 1]}m -> ${samples[index]}m 时天空层必须更远：" +
                    "${radii[index - 1]}m -> ${radii[index]}m",
                radii[index] > radii[index - 1],
            )
        }
    }

    @Test
    fun `封顶之后停在150公里并报告余量不足`() {
        // 1.5 × 200 km = 300 km > 150 km 上限 ⇒ 只画到 150 km。
        // 200 km 这个输入**产品不会给**（`viewDistanceM = min(视距, 覆盖) ≤ 上限`），
        // 用它只为把"封顶 + 告警"这条分支走通。
        assertEquals(SurfaceSkyDistance.MAX_LAYER_RADIUS_M, SurfaceSkyDistance.layerRadiusM(200_000.0), 0.0)
        assertTrue(
            "越过上限必须能被调用方判出来（否则不变式静默失效）",
            SurfaceSkyDistance.exceedsCeiling(200_000.0),
        )
        assertFalse(
            "产品上限（100 km）处 1.5 倍正好用满，还不到告警线",
            SurfaceSkyDistance.exceedsCeiling(SurfaceDrawDistance.GROUND_DRAW_CEILING_M),
        )
        assertFalse(
            "贴地实测覆盖半径离上限还差得远，不该误报",
            SurfaceSkyDistance.exceedsCeiling(observedTerrainReachM),
        )
    }

    @Test
    fun `上限边界正好是地面视距上限`() {
        val boundary = SurfaceSkyDistance.MAX_LAYER_RADIUS_M / SurfaceSkyDistance.OVER_TERRAIN_SCALE
        // 边界本身不算越线（半径正好等于上限），再大一点才算
        assertFalse(SurfaceSkyDistance.exceedsCeiling(boundary))
        assertTrue(SurfaceSkyDistance.exceedsCeiling(boundary * 1.001))
        assertEquals(SurfaceSkyDistance.MAX_LAYER_RADIUS_M, SurfaceSkyDistance.layerRadiusM(boundary), 1e-9)
        assertEquals(
            "上限必须由地面视距上限派生（两处各写一个数必然漂移）",
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            boundary,
            1e-9,
        )
    }

    @Test
    fun `地面带顶端的天际层仍在地形之外`() {
        // 这是抬上限后最容易破的一条：地形覆盖真的会涨到 100 km 量级。
        // 若 MAX 仍停在旧的 40 km，`layerRadiusM(100 km)` 会被夹到 40 km —— 穹顶落到地形里面。
        val topReachM = SurfaceDrawDistance.GROUND_DRAW_CEILING_M
        val radius = SurfaceSkyDistance.layerRadiusM(topReachM)
        assertTrue(
            "地面带顶端：天空层 ${radius}m 必须**严格大于**地形覆盖 ${topReachM}m",
            radius > topReachM,
        )
        assertEquals(topReachM * SurfaceSkyDistance.OVER_TERRAIN_SCALE, radius, 1e-6)
    }
}
