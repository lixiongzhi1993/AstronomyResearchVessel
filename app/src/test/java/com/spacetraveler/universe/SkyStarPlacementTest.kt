package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SkyStarPlacement` + `SkyStarSpeckle` 的**带内聚集**（纯函数 / 场景用例）。
 *
 * 锁五件事：
 *
 * 1. 亮度带（合成网格）能把星点吸进带里，且带 : 极的密度比达到设计值；
 * 2. 均匀亮度场退化成"球面均匀"，不会因为面积加权漏掉极区或两极堆积；
 * 3. 权重表与前缀和是确定的（同一输入逐位相同）；
 * 4. 同一颗星系两次取到的权重表一致 —— "同一片星野"这条不变量；
 * 5. **真实星系模型**（`GalaxyModel` 视线积分）出来的权重表确实是一条带。
 */
class SkyStarPlacementTest {

    /** 赤道面上的合成带：`|b| ≤ 8°` 亮、其余为暗底（与 `displayBrightness` 同量纲 0.06–1）。 */
    private fun equatorialBandGrid(width: Int = 256, height: Int = 128): FloatArray =
        FloatArray(width * height) { index ->
            val row = index / width
            val latitudeDegrees = 90f - (row + 0.5f) * (180f / height)
            if (kotlin.math.abs(latitudeDegrees) <= 8f) 1f else 0.06f
        }

    /** 纬度（度）：`v = 0` 是北极。 */
    private fun latitudeOf(v: Float): Float = 90f - v * 180f

    @Test
    fun `合成亮度带把星点吸进带内`() {
        val field = SkyStarPlacement.buildField(equatorialBandGrid(), 256, 128, 1f, "synthetic-band")
        val specks = SkyStarSpeckle.specks(seed = 42L, count = 20000, field = field)

        // 带内（|b| ≤ 8°）= 全天的 1 − sin(8°) ≈ 13.9%；球面均匀时这里只该有约 14%
        val inBand = specks.count { latitudeOf(it.v).let { b -> kotlin.math.abs(b) <= 8f } }
        val inBandShare = inBand.toDouble() / specks.size
        assertTrue("带内份额必须远高于球面均匀的 14%（实际=${"%.1f".format(inBandShare * 100)}%）", inBandShare > 0.55)

        // 带 : 极（|b| ≥ 60°）的**面密度**比。设计值 1 : 0.06 ≈ 16.7 : 1
        val bandArea = 2.0 * kotlin.math.sin(Math.toRadians(8.0))
        val polarArea = 2.0 * (1.0 - kotlin.math.sin(Math.toRadians(60.0)))
        val polar = specks.count { kotlin.math.abs(latitudeOf(it.v)) >= 60f }
        val bandDensity = inBandShare / bandArea
        val polarDensity = polar.toDouble() / specks.size / polarArea
        val ratio = bandDensity / polarDensity
        assertTrue("带 : 极的面密度比应在 10–24（实际=${"%.1f".format(ratio)}）", ratio in 10.0..24.0)
    }

    @Test
    fun `均匀亮度场退化成球面均匀`() {
        val uniform = FloatArray(256 * 128) { 0.4f }
        val field = SkyStarPlacement.buildField(uniform, 256, 128, 1f, "uniform")
        val specks = SkyStarSpeckle.specks(seed = 7L, count = 20000, field = field)

        // 均匀场 + 面积加权 ⇒ 单位立体角密度恒定。
        // |b| ≥ 60° 的球面面积占 1 − sin60° = 13.4%
        val polar = specks.count { kotlin.math.abs(latitudeOf(it.v)) >= 60f }
        val polarShare = polar.toDouble() / specks.size
        assertEquals("极区份额应等于球面面积份额", 0.134, polarShare, 0.02)

        // 极冠（|b| ≥ 85°，球面面积 0.87%）不能为空，也不能堆积成一大团
        val cap = specks.count { kotlin.math.abs(latitudeOf(it.v)) >= 85f }
        val capShare = cap.toDouble() / specks.size
        assertTrue("极冠不能被漏掉（实际=${"%.2f".format(capShare * 100)}%）", capShare > 0.002)
        assertTrue("极冠不能堆积（实际=${"%.2f".format(capShare * 100)}%）", capShare < 0.03)
    }

    @Test
    fun `权重表确定且前缀和严格递增`() {
        val grid = equatorialBandGrid()
        val first = SkyStarPlacement.buildField(grid, 256, 128, 1f, "determinism")
        val second = SkyStarPlacement.buildField(grid.copyOf(), 256, 128, 1f, "determinism")
        assertEquals("总权重一致", first.totalWeight, second.totalWeight, 0f)
        // 逆 CDF 的二分要求累积和严格递增（UNIFORM_SHARE > 0 保证每一格都为正）
        var previous = 0f
        for (row in 0 until first.heightPx) {
            for (column in 0 until first.widthPx) {
                val weight = first.weightAt(column, row)
                assertTrue("格子权重必须为正（$column,$row → $weight）", weight > 0f)
                previous += weight
            }
        }
        assertEquals("逐格权重之和 = 总权重", first.totalWeight, previous, 1e-3f)
        assertEquals("越界取权重给 0", 0f, first.weightAt(-1, 0), 0f)
        assertEquals("越界取权重给 0", 0f, first.weightAt(0, first.heightPx), 0f)
    }

    @Test
    fun `同一颗星系两次取到同一张权重表`() {
        SkyStarPlacement.clear()
        val first = SkyStarPlacement.fieldOf("galaxy:star-placement-test")
        val second = SkyStarPlacement.fieldOf("galaxy:star-placement-test")
        assertEquals("必须是同一份（缓存或重建都一样）", first.totalWeight, second.totalWeight, 0f)
        val a = SkyStarSpeckle.specks(SkyNebula.seedOf("galaxy:star-placement-test"), 256, first)
        val b = SkyStarSpeckle.specks(SkyNebula.seedOf("galaxy:star-placement-test"), 256, second)
        a.indices.forEach { index ->
            assertEquals("u 必须一致", a[index].u, b[index].u, 0f)
            assertEquals("v 必须一致", a[index].v, b[index].v, 0f)
        }
    }

    @Test
    fun `真实星系模型的天图亮度确实聚成一条带`() {
        SkyStarPlacement.clear()
        // 走产品同一条路：GalaxyModelRecipe → InteriorSkyRadiance → 显示亮度 → 权重表
        val field = SkyStarPlacement.fieldOf("galaxy:star-placement-band")
        val specks = SkyStarSpeckle.specks(SkyNebula.seedOf("galaxy:star-placement-band"), 20000, field)

        // 银道带（|b| ≤ 10°）只占天空 17.4%；星点份额必须明显偏向它。
        // 2026-12-06 实测：`galaxy:star-placement-band` 约 23%，`galaxy:preview` 约 34% ——
        // 差别来自星系自身的盘半径 / 翘曲（观察者固定 8.15 kpc，盘越小越靠外）。
        // 所以这里锁的是"**纬度方向确实聚了**且极区确实更稀"，不锁"整圈一样密"。
        val inBand = specks.count { kotlin.math.abs(latitudeOf(it.v)) <= 10f }
        val inBandShare = inBand.toDouble() / specks.size
        assertTrue(
            "银道带（|b|≤10°）的星点份额必须高于球面均匀的 17.4%（实际=${"%.1f".format(inBandShare * 100)}%）",
            inBandShare > 0.20,
        )

        // 极区（|b| ≥ 60°，球面面积 13.4%）必须比球面均匀更稀
        val polar = specks.count { kotlin.math.abs(latitudeOf(it.v)) >= 60f }
        val polarShare = polar.toDouble() / specks.size
        assertTrue("极区必须比球面均匀更稀（实际=${"%.1f".format(polarShare * 100)}%）", polarShare < 0.115)

        // 带 : 极的面密度比：实测 1.6–2.8（随星系盘半径变化）
        val bandArea = 2.0 * kotlin.math.sin(Math.toRadians(10.0))
        val polarArea = 2.0 * (1.0 - kotlin.math.sin(Math.toRadians(60.0)))
        val ratio = (inBandShare / bandArea) / (polarShare / polarArea)
        assertTrue("带 : 极的面密度比必须 > 1.4（实际=${"%.1f".format(ratio)}）", ratio > 1.4)
    }
}
