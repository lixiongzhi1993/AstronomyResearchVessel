package com.spacetraveler.starmap

import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * 星图三层形态标记的事实锁（缺口 #21b：最远档三层仍可区分）。
 *
 * 这组断言存在的理由：星图缩到最远档时文字标签放不下，"三层长得不一样"只能靠
 * **几何**保证。段数 8 / 6 / 3 两两不同，所以"不一样"可以写成断言，不用靠人眼截图。
 *
 * 另一条被锁住的行为：三层结构**恰好**映射到可跃迁层级，星体（恒星 / 行星等）
 * 不占第四种形状 —— 否则图例从三档变成四档，玩家要多记一个符号。
 */
class StarMapTierMarksTest {

    /** 每个形态的期望段数：括号 4 角 × 2 臂 = 8，六边形 6，三角 3。 */
    private val expectedStrokeCounts =
        mapOf(
            StarMapTierShape.CLUSTER_BRACKETS to 8,
            StarMapTierShape.GALAXY_HEXAGON to 6,
            StarMapTierShape.SYSTEM_TRIANGLE to 3,
        )

    /**
     * 三种形态的段数必须两两不同。
     *
     * 这是"最远档也能区分"的唯一可自动化判据：段数相同就无法从几何上排除
     * "两个形状在人眼里是同一团"。
     */
    @Test
    fun `three tier shapes have distinct stroke counts`() {
        val counts = StarMapTierShape.values().map { StarMapTierMarks.strokesOf(it).size }
        assertEquals("段数列表长度应与形态数一致", 3, counts.size)
        assertEquals("段数必须两两不同", counts.size, counts.toSet().size)
    }

    /** 每个形态的段数与设计表一致（8 / 6 / 3）。 */
    @Test
    fun `stroke counts match the design table`() {
        expectedStrokeCounts.forEach { (shape, expected) ->
            assertEquals(
                "${shape.label} 的段数应为 $expected（实际 ${StarMapTierMarks.describe(shape)}）",
                expected,
                StarMapTierMarks.strokesOf(shape).size,
            )
        }
    }

    /** 闭合形态首尾相接：每段终点 = 下一段起点，最后一段终点回到第一段起点。 */
    @Test
    fun `closed shapes connect end to start`() {
        val closed = StarMapTierShape.values().filter { StarMapTierMarks.isClosed(it) }
        assertEquals("闭合形态应有 2 个（六边形 / 三角）", 2, closed.size)
        closed.forEach { shape ->
            val strokes = StarMapTierMarks.strokesOf(shape)
            for (index in strokes.indices) {
                val current = strokes[index]
                val next = strokes[(index + 1) % strokes.size]
                assertEquals("${shape.label} 第 $index 段终点 x 应接下一段起点", current[2], next[0], 1e-5f)
                assertEquals("${shape.label} 第 $index 段终点 y 应接下一段起点", current[3], next[1], 1e-5f)
            }
        }
    }

    /**
     * 括号的四个角各由两条臂共用：角点恰好被两个端点占用，其他端点只出现一次。
     *
     * "折角"与"四条独立的横线"的区别就在这里；而缺口意味着除四个角之外，
     * 相邻两段**不**首尾相接（闭合环则处处相接，见上一条）。
     */
    @Test
    fun `cluster brackets share one corner per pair of arms`() {
        val strokes = StarMapTierMarks.strokesOf(StarMapTierShape.CLUSTER_BRACKETS)
        val endpoints =
            strokes.flatMap { stroke -> listOf(stroke[0] to stroke[1], stroke[2] to stroke[3]) }
        val counts = endpoints.groupingBy { (x, y) -> roundKey(x) to roundKey(y) }.eachCount()
        val shared = counts.values.count { it == 2 }
        assertEquals("八个角点应两两重合 → 4 个被共用的端点", 4, shared)
        assertTrue("不应有端点被三条以上的臂共用", counts.values.all { it <= 2 })
        // 缺口：除共享角点外，其余端点只属于一条臂（闭合环则每个端点都被两条臂共用）
        assertEquals("括号只有角点被共用，其余 8 个端点各自独立", 8, counts.values.count { it == 1 })
    }

    /**
     * 所有端点都落在单位半径的标记圆内（留 1% 余量）。
     *
     * 判据的意义：标记被适配层缩放到 `RETICLE_GAP_RATIO × 瞄准圈半径`，
     * 端点若超出 1.0，标记就会越过瞄准圈半径之外的读数边界，读数与截图对不上。
     */
    @Test
    fun `all stroke endpoints stay inside unit radius`() {
        StarMapTierShape.values().forEach { shape ->
            StarMapTierMarks.strokesOf(shape).forEachIndexed { index, stroke ->
                assertTrue(
                    "${shape.label} 第 $index 段起点越界：(${stroke[0]}, ${stroke[1]})",
                    hypot(stroke[0].toDouble(), stroke[1].toDouble()) <= 1.01,
                )
                assertTrue(
                    "${shape.label} 第 $index 段终点越界：(${stroke[2]}, ${stroke[3]})",
                    hypot(stroke[2].toDouble(), stroke[3].toDouble()) <= 1.01,
                )
            }
        }
    }

    /** 每段都有非零长度（零长段会生成退化四边形，渲染上是噪点）。 */
    @Test
    fun `every stroke has non zero length`() {
        StarMapTierShape.values().forEach { shape ->
            StarMapTierMarks.strokesOf(shape).forEachIndexed { index, stroke ->
                val length = hypot((stroke[2] - stroke[0]).toDouble(), (stroke[3] - stroke[1]).toDouble())
                assertTrue("${shape.label} 第 $index 段长度为 0", length > 1e-4)
            }
        }
    }

    /** 括号围住中央方形：每个角都在四个象限里，且横竖臂朝圆心折回。 */
    @Test
    fun `brackets occupy all four corners and fold inward`() {
        val strokes = StarMapTierMarks.strokesOf(StarMapTierShape.CLUSTER_BRACKETS)
        val cornerSigns = strokes.map { stroke ->
            // 角点是"离原点最远的那个端点"
            val startRadius = hypot(stroke[0].toDouble(), stroke[1].toDouble())
            val endRadius = hypot(stroke[2].toDouble(), stroke[3].toDouble())
            val (x, y) = if (startRadius >= endRadius) stroke[0] to stroke[1] else stroke[2] to stroke[3]
            (if (x < 0) -1 else 1) to (if (y < 0) -1 else 1)
        }
        assertEquals("八个角点应覆盖四个象限各两次", 4, cornerSigns.toSet().size)
        // 每段的一端贴近圆心 → 臂是折回来的，不是向外发散
        strokes.forEach { stroke ->
            val startRadius = hypot(stroke[0].toDouble(), stroke[1].toDouble())
            val endRadius = hypot(stroke[2].toDouble(), stroke[3].toDouble())
            val inner = minOf(startRadius, endRadius)
            val outer = maxOf(startRadius, endRadius)
            assertTrue("括号臂应朝圆心折回（内端 $inner，外端 $outer）", inner < outer - 0.1)
        }
    }

    /** 锁定三层结构 → 各自的形态；锁定星体 → `null`（由调用方退回层级形态）。 */
    @Test
    fun `kind maps only the three warp tiers to shapes`() {
        assertEquals(StarMapTierShape.CLUSTER_BRACKETS, StarMapTierMarks.shapeOfKind(WarpTargetKind.GALAXY_CLUSTER))
        assertEquals(StarMapTierShape.GALAXY_HEXAGON, StarMapTierMarks.shapeOfKind(WarpTargetKind.GALAXY))
        assertEquals(StarMapTierShape.SYSTEM_TRIANGLE, StarMapTierMarks.shapeOfKind(WarpTargetKind.PLANETARY_SYSTEM))
        assertNull("未锁定没有形态", StarMapTierMarks.shapeOfKind(null))
        assertNull("恒星不占第四种形状", StarMapTierMarks.shapeOfKind(WarpTargetKind.STAR))
        assertNull("行星不占第四种形状", StarMapTierMarks.shapeOfKind(WarpTargetKind.PLANET))
    }

    /** 缩放层级 → 形态：三层与三种形状一一对应（不重复、不遗漏）。 */
    @Test
    fun `every zoom level maps to a distinct shape`() {
        val shapes = StarMapLevel.values().map { StarMapTierMarks.shapeOfLevel(it) }
        assertEquals("层级数应为 3", 3, shapes.size)
        assertEquals("三层应映射到三种不同形状", shapes.size, shapes.toSet().size)
    }

    /** 锁定时目标层级优先于缩放层级：锁着行星系、缩到星系层，仍画三角。 */
    @Test
    fun `locked warp tier wins over zoom level`() {
        assertEquals(
            StarMapTierShape.SYSTEM_TRIANGLE,
            StarMapTierMarks.shapeOf(WarpTargetKind.PLANETARY_SYSTEM, StarMapLevel.GALAXY),
        )
        assertEquals(
            StarMapTierShape.CLUSTER_BRACKETS,
            StarMapTierMarks.shapeOf(WarpTargetKind.GALAXY_CLUSTER, StarMapLevel.PLANETARY_SYSTEM),
        )
    }

    /** 未锁定或锁着星体时退回缩放层级。 */
    @Test
    fun `unlocked or star lock falls back to zoom level`() {
        assertEquals(
            StarMapTierMarks.shapeOfLevel(StarMapLevel.GALAXY),
            StarMapTierMarks.shapeOf(null, StarMapLevel.GALAXY),
        )
        assertEquals(
            StarMapTierMarks.shapeOfLevel(StarMapLevel.CLUSTER_REGION),
            StarMapTierMarks.shapeOf(WarpTargetKind.STAR, StarMapLevel.CLUSTER_REGION),
        )
    }

    /** 读数里必须带段数（人眼核对截图时用），且三种形态读数互不相同。 */
    @Test
    fun `describe reads back the stroke count`() {
        val lines = StarMapTierShape.values().map { StarMapTierMarks.describe(it) }
        lines.forEachIndexed { index, line ->
            val shape = StarMapTierShape.values()[index]
            assertTrue("读数「$line」应含段数", line.contains("${StarMapTierMarks.strokesOf(shape).size} 段"))
        }
        assertEquals("三种形态的读数应互不相同", lines.size, lines.toSet().size)
    }

    /** 浮点端点比较键：0.1 mm 级的量化，避免 Float 表示误差拆开同一个角点。 */
    private fun roundKey(value: Float): Int = Math.round(value * 10_000f)

    /** 标记落在瞄准圈外侧：间隙比必须 > 1，且不能远到读不出来。 */
    @Test
    fun `marker sits just outside the reticle`() {
        assertTrue("间隙比应 > 1（标记在圈外）", StarMapTierMarks.RETICLE_GAP_RATIO > 1f)
        assertTrue("间隙比不应过大（≤ 1.5）", StarMapTierMarks.RETICLE_GAP_RATIO <= 1.5f)
        assertNotEquals(0f, StarMapTierMarks.LINE_HALF_WIDTH_RATIO)
    }
}
