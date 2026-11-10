package com.spacetraveler.window.shape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 边框带与三角化的几何测试。
 *
 * 边框带最容易出的两种错都在这里钉住：
 * 1. **宽度不恒定** —— 缩放后边框粗细变了（需求明确要求不变，ADR-0006 D5）；
 * 2. **角落缺料或冒出尖刺** —— 凸顶点没有补圆弧，或凹顶点错误地补了。
 *
 * 坐标与长度：平面局部坐标，米。
 */
class FrameBandTest {

    /** 边长 [sizeM] 的正方形，左下角在原点，逆时针。 */
    private fun square(sizeM: Float): List<Point2> = listOf(
        Point2(0f, 0f),
        Point2(sizeM, 0f),
        Point2(sizeM, sizeM),
        Point2(0f, sizeM),
    )

    /** 三角形面积求和，用来验证"带"的面积。 */
    private fun totalArea(triangles: List<PlaneTriangle>): Float =
        triangles.fold(0f) { sum, triangle -> sum + triangle.areaM2() }

    @Test
    fun `band area of a convex outline matches perimeter times width plus corners`() {
        val widthM = 0.07f
        val triangles = buildFrameBandTriangles(square(1f), widthM)

        // 凸多边形外扩 w 后的面积 = A + P·w + π·w²，所以带面积 = P·w + π·w²
        val expected = 4f * widthM + PI.toFloat() * widthM * widthM
        // 圆弧用 15° 折线近似，比真圆弧略小（约 0.1%）
        assertEquals(expected, totalArea(triangles), expected * 0.01f)
    }

    @Test
    fun `band extends exactly one width outward and never inward`() {
        val widthM = 0.05f
        val triangles = buildFrameBandTriangles(square(1f), widthM)

        val allPoints = triangles.flatMap { listOf(it.first, it.second, it.third) }
        val minX = allPoints.minOf { it.x }
        val maxX = allPoints.maxOf { it.x }
        val minY = allPoints.minOf { it.y }
        val maxY = allPoints.maxOf { it.y }

        assertEquals(-widthM, minX, 1e-4f)
        assertEquals(1f + widthM, maxX, 1e-4f)
        assertEquals(-widthM, minY, 1e-4f)
        assertEquals(1f + widthM, maxY, 1e-4f)
    }

    @Test
    fun `band width does not change when the outline is scaled`() {
        val widthM = 0.04f
        val small = buildFrameBandTriangles(square(1f), widthM)
        val large = buildFrameBandTriangles(square(3f), widthM)

        // 每条边贡献一个 边长 × 宽 的矩形，总面积 = 周长 × 宽 + 四个角的扇形
        val smallRectangles = 4f * 1f * widthM
        val largeRectangles = 4f * 3f * widthM
        val cornerArea = PI.toFloat() * widthM * widthM

        assertEquals(smallRectangles + cornerArea, totalArea(small), smallRectangles * 0.02f)
        assertEquals(largeRectangles + cornerArea, totalArea(large), largeRectangles * 0.02f)
    }

    @Test
    fun `no degenerate triangles are produced`() {
        val triangles = buildFrameBandTriangles(square(1f), 0.04f)

        assertTrue(triangles.isNotEmpty())
        assertTrue("不应出现零面积三角形", triangles.all { it.areaM2() > 1e-9f })
    }

    @Test
    fun `degenerate input returns an empty band`() {
        assertTrue(buildFrameBandTriangles(emptyList(), 0.04f).isEmpty())
        assertTrue(buildFrameBandTriangles(square(1f), 0f).isEmpty())
        assertTrue(buildFrameBandTriangles(listOf(Point2(0f, 0f), Point2(1f, 0f)), 0.04f).isEmpty())
    }

    @Test
    fun `square outline triangulates into two triangles with the original area`() {
        val outline = square(2f)
        val triangles = triangulateSimplePolygon(outline)

        assertEquals(2, triangles.size)
        assertEquals(polygonArea(outline), totalArea(triangles), 1e-4f)
    }

    @Test
    fun `concave outline triangulates without losing area`() {
        // L 形：面积 = 2×2 − 1×1 = 3
        val lShape = listOf(
            Point2(0f, 0f),
            Point2(2f, 0f),
            Point2(2f, 1f),
            Point2(1f, 1f),
            Point2(1f, 2f),
            Point2(0f, 2f),
        )
        val triangles = triangulateSimplePolygon(lShape)

        assertEquals(4, triangles.size)
        assertEquals(3f, totalArea(triangles), 1e-4f)
    }

    @Test
    fun `union outline from two overlapping circles triangulates to the union area`() {
        val left = EllipseShape.circle(Point2(0f, 0f), 0.5f).outlinePolygon()
        val right = EllipseShape.circle(Point2(0.6f, 0f), 0.5f).outlinePolygon()
        val outline = unionPolygons(listOf(left, right)).largestOuterLoop()!!

        val triangles = triangulateSimplePolygon(outline)

        assertEquals(polygonArea(outline), totalArea(triangles), 1e-3f)
        assertTrue(triangles.size >= outline.size - 2)
    }
}
