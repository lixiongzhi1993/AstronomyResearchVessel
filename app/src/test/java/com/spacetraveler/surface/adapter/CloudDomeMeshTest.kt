package com.spacetraveler.surface.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云穹顶**仰角分布**的纯函数锁（P2，2026-11-28）。
 *
 * 为什么是一个单独的测试类：`cloudDomeMeshModel` 要建 12k 顶点、每个顶点走 5×(1+6) 次
 * 体积密度采样，在 JVM 上也是几十秒的活。仰角映射是整条链路上唯一"会算错就整片糊掉"的
 * 几何部分，把它抽成 [domeVertexElevationRad] 就能在毫秒级锁住三条不变式：
 *
 * 1. **单调**：仰角随纬线序号严格递增（不递增 ⇒ 相邻两行会交叉、三角形翻面）；
 * 2. **闭合**：第一条 −90°、最后一条 +90°（整球不能留洞）；
 * 3. **加密**：水平线附近的间距 ≤ 天顶处的 1/4，且 0–8° 带内的行数 ≥ 旧均匀分布的 4 倍
 *    （远云带 1.2°–8° 全在这一段，顶点不够就是几条横带）。
 */
class CloudDomeMeshTest {

    /** 生产纬线段数（`CLOUD_DOME_MERIDIAN_SEGMENTS`）。 */
    private val meridianCount = 96

    /** 旧实现（均匀铺 −90°…+90°）第 `meridian` 条纬线的仰角，作为对照基准。 */
    private fun uniformElevationRad(meridian: Int): Double =
        -Math.PI / 2.0 + Math.PI * meridian / meridianCount

    @Test
    fun `仰角必须单调递增且两端闭合`() {
        var previous = Double.NEGATIVE_INFINITY
        for (meridian in 0..meridianCount) {
            val elevation = domeVertexElevationRad(meridian, meridianCount)
            assertTrue(
                "仰角必须严格递增（第 $meridian 条 = ${Math.toDegrees(elevation)}°）",
                elevation > previous,
            )
            previous = elevation
        }
        assertEquals("第一条必须在正下方", -Math.PI / 2.0,
            domeVertexElevationRad(0, meridianCount), 1e-12)
        assertEquals("最后一条必须在天顶", Math.PI / 2.0,
            domeVertexElevationRad(meridianCount, meridianCount), 1e-12)
    }

    @Test
    fun `水平线恰好有一条纬线`() {
        // 96 段是偶数 ⇒ 半条经线正好 48 行，第 48 条必须落在 0°。
        // 远云带（1.2° 起）与"地平线以下不画"的分界全靠这一行，差一行就是错位一整格。
        val horizon = domeVertexElevationRad(meridianCount / 2, meridianCount)
        assertEquals("第 ${meridianCount / 2} 条必须正好在水平线", 0.0, horizon, 1e-12)
    }

    @Test
    fun `地平线附近顶点加密到四倍`() {
        // 只数水平线**以上**到 8° 的行：地平线以下的行（−90°…0°）不在远云带里，不计入。
        fun rowsAboveHorizon(limitRad: Double, elevationOf: (Int) -> Double): Int =
            (1..meridianCount).count { elevationOf(it) in 1e-12..limitRad }

        val limit = Math.toRadians(8.0)
        val oldRows = rowsAboveHorizon(limit) { uniformElevationRad(it) }
        val newRows = rowsAboveHorizon(limit) { domeVertexElevationRad(it, meridianCount) }
        assertEquals("旧均匀分布在 0–8° 应有 4 行（判据的口径变了要同步改这里）", 4, oldRows)
        assertTrue(
            "0–8° 的行数必须 ≥ 4 倍旧值（新 $newRows / 旧 $oldRows）",
            newRows >= oldRows * 4,
        )
    }

    @Test
    fun `地平线间距不超过天顶间距的四分之一`() {
        val horizonIndex = meridianCount / 2
        val horizonGap = domeVertexElevationRad(horizonIndex + 1, meridianCount) -
            domeVertexElevationRad(horizonIndex, meridianCount)
        val zenithGap = domeVertexElevationRad(meridianCount, meridianCount) -
            domeVertexElevationRad(meridianCount - 1, meridianCount)
        assertTrue(
            "水平线处的间距必须 ≤ 天顶处的 1/4（${Math.toDegrees(horizonGap)}° / ${Math.toDegrees(zenithGap)}°）",
            horizonGap <= zenithGap * 0.25,
        )
    }

    @Test
    fun `任何相邻两行的间距都不超过四度`() {
        // 重分布只能"挪"顶点，不能"合并"顶点：天顶变粗的上限写了 4°。
        // 超过它，穹顶上半球的顶点色插值会看出明显的横带（远云带之外只剩底盘，可接受的上限）。
        var widest = 0.0
        var widestAt = 0
        for (meridian in 0 until meridianCount) {
            val gap = domeVertexElevationRad(meridian + 1, meridianCount) -
                domeVertexElevationRad(meridian, meridianCount)
            if (gap > widest) {
                widest = gap
                widestAt = meridian
            }
        }
        assertTrue(
            "最宽的一格是第 $widestAt 行 ${Math.toDegrees(widest)}°，超过 4°",
            widest <= Math.toRadians(4.0),
        )
        assertTrue("间距不能是 0（两行重合）", widest > 0.0)
    }
}
