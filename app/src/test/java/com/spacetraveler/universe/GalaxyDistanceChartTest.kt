package com.spacetraveler.universe

import com.pico.spatial.core.math.Color4
import com.spacetraveler.universe.adapter.CHART_PANELS
import com.spacetraveler.universe.adapter.DistanceChartPanel
import com.spacetraveler.universe.adapter.MAX_CHART_PANELS
import com.spacetraveler.universe.adapter.chartPanelsFor
import com.spacetraveler.universe.adapter.createDistanceChartMeshModel
import com.spacetraveler.universe.adapter.distanceChartBoundingBox
import com.spacetraveler.universe.adapter.formatChartDistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.tan

/**
 * 「距离测试图（P0 探针）」的几何回归锁。
 *
 * ## 为什么这一层必须单测
 *
 * 探针的**结论**只能从截图上读（哪几块板画出来了），所以它一旦几何错了，
 * 读出来的就已经是错结论。而错误形态都很安静：板跑到窗框外、板大小不一致（看起来像被裁剪）、
 * 包围盒小于真实顶点（视锥整体剔除，画面什么都没有）。
 *
 * 钉住的数值事实：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 顶点 = 4 × 板数 / 索引 = 6 × 板数 | 漏写一段索引 → 网格破洞 |
 * | 每块板的 z = −距离 | 距离不是"从眼位量" → 结论与设计讨论的不是同一件事 |
 * | 半边长 = 距离 · tan(半角) | 四块板等张角不成立 → "画出来了没有"混进大小因素 |
 * | 中心偏移 = 距离 · tan(偏移角) | 6 km 那块板落到窗框外（`±6.5°` 的偏移随距离放大 200 倍） |
 * | 包围盒覆盖全部顶点 | 视锥剔除（模型建好了、画面里什么都没有） |
 * | 5 m 对照组在 10 m 天球**内**、其余三块在外 | 对照失效 = 整轮取证作废 |
 * | 自定义距离表 ≤ 6 块、布局落在 ±9° 内 | 找远平面拐点时换距离表，板跑到窗框外会读成"被裁掉" |
 * | 同输入逐位相同 | 验一轮之后重跑，位置变了却以为是现象变了 |
 */
class GalaxyDistanceChartTest {

    /** 天球半径（米，产品值 `PORTHOLE_SKY_RADIUS_M`）。对照组判据用它。 */
    private val skyRadiusM = 10f

    private fun build(panels: List<DistanceChartPanel> = CHART_PANELS) =
        createDistanceChartMeshModel(panels)

    @Test
    fun `顶点与索引数量等于板数的四倍与六倍`() {
        val model = build()
        assertEquals(CHART_PANELS.size * 4, model.positions.size)
        assertEquals(CHART_PANELS.size * 6, model.triangleIndices.size)
        assertEquals(model.positions.size, model.colors?.size)
        assertEquals(model.positions.size, model.normals?.size)
    }

    @Test
    fun `每块板的四个顶点都在它自己的距离平面上`() {
        val model = build()
        CHART_PANELS.forEachIndexed { panelIndex, panel ->
            val base = panelIndex * 4
            for (vertexIndex in 0 until 4) {
                val z = model.positions[base + vertexIndex].z
                assertEquals(
                    "第 $panelIndex 块板（${panel.label}）的 z 必须是 −距离",
                    -panel.distanceM,
                    z,
                    1e-3f,
                )
            }
        }
    }

    @Test
    fun `四块板的屏幕张角相同`() {
        val model = build()
        CHART_PANELS.forEachIndexed { panelIndex, panel ->
            val base = panelIndex * 4
            val left = model.positions[base]
            val right = model.positions[base + 1]
            val halfSize = (right.x - left.x) * 0.5f
            val expected = (panel.distanceM * tan(Math.toRadians(panel.halfAngleDegrees))).toFloat()
            assertTrue(
                "第 $panelIndex 块板（${panel.label}）半边长 $halfSize 与预期 $expected 不符",
                abs(halfSize - expected) <= expected * 1e-3f,
            )
        }
    }

    @Test
    fun `中心偏移随距离放大但仍落在给定角度上`() {
        val model = build()
        CHART_PANELS.forEachIndexed { panelIndex, panel ->
            val quad = (0 until 4).map { model.positions[panelIndex * 4 + it] }
            val centerX = quad.sumOf { it.x.toDouble() } / 4.0
            val centerY = quad.sumOf { it.y.toDouble() } / 4.0
            val expectedX = panel.distanceM * tan(Math.toRadians(panel.azimuthDegrees))
            val expectedY = panel.distanceM * tan(Math.toRadians(panel.elevationDegrees))
            assertEquals(
                "第 $panelIndex 块板（${panel.label}）横向中心",
                expectedX,
                centerX,
                abs(expectedX) * 1e-3 + 1e-3,
            )
            assertEquals(
                "第 $panelIndex 块板（${panel.label}）纵向中心",
                expectedY,
                centerY,
                abs(expectedY) * 1e-3 + 1e-3,
            )
        }
    }

    @Test
    fun `顶点色就是板定义的颜色且 alpha 为一`() {
        val model = build()
        CHART_PANELS.forEachIndexed { panelIndex, panel ->
            val colors = model.colors ?: error("模型没有顶点色")
            for (vertexIndex in 0 until 4) {
                val color = colors[panelIndex * 4 + vertexIndex]
                assertEquals(
                    "第 $panelIndex 块板（${panel.label}）顶点色必须一致",
                    panel.color,
                    color,
                )
            }
        }
    }

    @Test
    fun `包围盒覆盖全部顶点`() {
        val model = build()
        val box = distanceChartBoundingBox(model)
        val minCorner = box.min
        val maxCorner = box.max
        model.positions.forEach { position ->
            assertTrue("x 越界：${position.x}", position.x in minCorner.x..maxCorner.x)
            assertTrue("y 越界：${position.y}", position.y in minCorner.y..maxCorner.y)
            assertTrue("z 越界：${position.z}", position.z in minCorner.z..maxCorner.z)
        }
        // 6 km 那块板的横向偏移是几百米量级：包围盒若只按"某一块板的距离"给，就会在这里塌掉
        assertTrue("包围盒 z 半幅必须覆盖到 6 km", box.halfExtent.z >= 3000f)
        // 纵向 / 横向读数由板表自己算：换距离表之后这里不需要跟着改魔法数
        val expectedVerticalReach =
            CHART_PANELS.maxOf { panel ->
                abs(panel.distanceM * tan(Math.toRadians(panel.elevationDegrees))).toDouble() +
                    panel.distanceM * tan(Math.toRadians(panel.halfAngleDegrees))
            }
        val verticalReach = maxOf(abs(box.min.y), abs(box.max.y)).toDouble()
        assertTrue(
            "包围盒纵向必须覆盖最外那块板的偏移 + 半边长（预期 $expectedVerticalReach m，实测 $verticalReach m）",
            verticalReach >= expectedVerticalReach - 1.0,
        )
    }

    @Test
    fun `对照组在天球内而其余三块在天球外`() {
        val inside = CHART_PANELS.filter { it.distanceM < skyRadiusM }
        val outside = CHART_PANELS.filter { it.distanceM > skyRadiusM }
        assertEquals("必须恰好有一块对照组（在 10 m 天球内）", 1, inside.size)
        assertEquals("其余三块必须在 10 m 天球外", 3, outside.size)
        assertTrue(
            "对照组必须是离得最近的那块，否则它证明不了管线通",
            inside.first().distanceM < outside.minOf { it.distanceM },
        )
    }

    @Test
    fun `同输入逐位相同`() {
        val first = build()
        val second = build()
        assertEquals(first.positions, second.positions)
        assertEquals(first.triangleIndices, second.triangleIndices)
        assertEquals(first.colors, second.colors)
    }

    @Test
    fun `距离非正时拒绝建件`() {
        val bad = DistanceChartPanel("坏", 0f, 2.0, 0.0, 0.0, Color4(1f, 1f, 1f, 1f))
        val failure = runCatching { build(listOf(bad)) }.exceptionOrNull()
        assertTrue("距离为 0 必须抛 IllegalArgumentException", failure is IllegalArgumentException)
    }

    @Test
    fun `自定义距离表按顺序生成板与颜色`() {
        val distances = listOf(5f, 30f, 300f, 1000f, 2000f, 3000f)
        val panels = chartPanelsFor(distances)
        assertEquals("板数必须等于距离数", distances.size, panels.size)
        assertEquals("顺序必须与距离表一致", distances, panels.map { it.distanceM })
        assertEquals("颜色不能重复（逐通道判据靠它分板）", panels.size, panels.map { it.color }.toSet().size)
        assertTrue("1 km 必须写成 km 而不是 1000", panels[3].label.contains("km"))
        assertEquals("5 m 的板名带白（对照）前缀", true, panels[0].label.startsWith("白"))
    }

    @Test
    fun `自定义距离表的板名按米或公里写`() {
        val labels = chartPanelsFor(listOf(5f, 1500f)).map { it.label }
        assertTrue("5 m 写成 5m（收到 ${labels[0]}）", labels[0].contains("5m"))
        assertTrue("1500 m 写成 1.5 km（收到 ${labels[1]}）", labels[1].contains("1.5 km"))
    }

    @Test
    fun `任意距离表的布局都落在窗孔设计半幅内`() {
        val designHalfSpanDegrees = 9.0
        for (size in 1..MAX_CHART_PANELS) {
            val distances = (1..size).map { it * 10f }
            val panels = chartPanelsFor(distances)
            panels.forEach { panel ->
                val horizontalReach = abs(panel.azimuthDegrees) + panel.halfAngleDegrees
                val verticalReach = abs(panel.elevationDegrees) + panel.halfAngleDegrees
                assertTrue(
                    "$size 块板时「${panel.label}」横向伸到 $horizontalReach°，超出设计半幅 $designHalfSpanDegrees°",
                    horizontalReach <= designHalfSpanDegrees,
                )
                assertTrue(
                    "$size 块板时「${panel.label}」纵向伸到 $verticalReach°，超出设计半幅 $designHalfSpanDegrees°",
                    verticalReach <= designHalfSpanDegrees,
                )
            }
            val slots = panels.map { it.azimuthDegrees to it.elevationDegrees }.toSet()
            assertEquals("$size 块板：网格槽位必须互不相同（否则两块板会叠在一起）", size, slots.size)
        }
    }

    @Test
    fun `距离读数不会把大数截断成 Int 上限`() {
        assertEquals("5m", formatChartDistance(5f))
        assertEquals("300m", formatChartDistance(300f))
        assertEquals("1 km", formatChartDistance(1000f))
        assertEquals("1.5 km", formatChartDistance(1500f))
        // 2026-11-15 实测踩到：describe() 用 toInt() 打印，3e9 m 显示成 2147483647
        assertFalse(
            "3e9 m 的读数不能是 Int 上限（收到 ${formatChartDistance(3e9f)}）",
            formatChartDistance(3e9f).contains("2147483647"),
        )
        assertTrue(
            "3e9 m 应该用科学计数法（收到 ${formatChartDistance(3e9f)}）",
            formatChartDistance(3e9f).startsWith("3e"),
        )
        assertTrue(
            "1e12 m 应该用科学计数法（收到 ${formatChartDistance(1e12f)}）",
            formatChartDistance(1e12f).startsWith("1e"),
        )
    }

    @Test
    fun `超过六块板或空表时拒绝`() {
        val tooMany = (1..MAX_CHART_PANELS + 1).map { it * 10f }
        assertTrue(
            "7 块板必须抛 IllegalArgumentException",
            runCatching { chartPanelsFor(tooMany) }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            "空表必须抛 IllegalArgumentException",
            runCatching { chartPanelsFor(emptyList()) }.exceptionOrNull() is IllegalArgumentException,
        )
    }
}
