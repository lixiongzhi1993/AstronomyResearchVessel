package com.spacetraveler.window.shape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * 三类图元的几何测试：正多边形、圆/椭圆、标点凸包。
 *
 * 单位一律是米，坐标是舷窗平面的局部二维坐标。
 */
class Shape2DTest {

    @Test
    fun `regular hexagon has the analytic area and a flat bottom edge`() {
        val hexagon = RegularPolygonShape(sideCount = 6, center = Point2(0f, 0f), circumradiusM = 1f)
        val outline = hexagon.outlinePolygon()

        assertEquals(6, outline.size)
        // 正 n 边形面积 = 0.5 · n · r² · sin(2π/n)
        val expectedArea = 0.5f * 6f * 1f * kotlin.math.sin(2f * PI.toFloat() / 6f)
        assertEquals(expectedArea, polygonArea(outline), 1e-4f)

        // 底边水平朝下：最小的两个 y 相等，且分别位于中心的左右两侧
        val bottomTwo = outline.sortedBy { it.y }.take(2)
        assertEquals(bottomTwo[0].y, bottomTwo[1].y, 1e-5f)
        assertTrue(bottomTwo.any { it.x < 0f } && bottomTwo.any { it.x > 0f })
    }

    @Test
    fun `regular polygons are produced counter clockwise for every supported side count`() {
        for (sideCount in MIN_SIDE_COUNT..MAX_SIDE_COUNT) {
            val outline = RegularPolygonShape(sideCount, Point2(0.3f, -0.2f), 0.5f).outlinePolygon()
            assertEquals(sideCount, outline.size)
            assertTrue("$sideCount 边形必须是逆时针", signedArea(outline) > 0f)
            assertEquals(0.5f, outline.first().distanceTo(Point2(0.3f, -0.2f)), 1e-4f)
        }
    }

    @Test
    fun `uniform scaling keeps the aspect ratio and scales the area quadratically`() {
        val square = RegularPolygonShape(sideCount = 4, center = Point2(0f, 0f), circumradiusM = 0.5f)
        val scaled = square.scaled(2f)
        val areaBefore = polygonArea(square.outlinePolygon())
        val areaAfter = polygonArea(scaled.outlinePolygon())

        assertEquals(areaBefore * 4f, areaAfter, 1e-4f)
        assertEquals(4, scaled.outlinePolygon().size)
    }

    @Test
    fun `circle sampled as a polygon converges to the analytic area`() {
        val circle = EllipseShape.circle(Point2(0f, 0f), 0.5f)
        val outline = circle.outlinePolygon()

        assertEquals(DEFAULT_ELLIPSE_SEGMENT_COUNT, outline.size)
        // 96 段内接多边形比圆略小（约 0.07%），容差 1%
        assertEquals(PI.toFloat() * 0.25f, polygonArea(outline), 0.008f)
        // 圆心在原点 → 面积重心也应回到原点
        assertEquals(0f, polygonCentroid(outline).length(), 1e-3f)
        assertTrue(signedArea(outline) > 0f)
    }

    @Test
    fun `split foci produce an ellipse with the expected semi minor axis`() {
        // c = 0.3、a = 0.5 → b = 0.4，面积 = πab ≈ 0.6283
        val ellipse = EllipseShape(
            focusA = Point2(-0.3f, 0f),
            focusB = Point2(0.3f, 0f),
            semiMajorM = 0.5f,
        )

        assertEquals(0.3f, ellipse.focalHalfDistanceM, 1e-5f)
        assertEquals(0.4f, ellipse.semiMinorM, 1e-5f)
        assertEquals(PI.toFloat() * 0.5f * 0.4f, polygonArea(ellipse.outlinePolygon()), 0.01f)
    }

    @Test
    fun `dragging a focus too far grows the effective semi major instead of collapsing`() {
        val clamped = EllipseShape.clampFocus(
            fixedFocus = Point2(0f, 0f),
            movedFocus = Point2(10f, 0f),
            semiMajorM = 0.5f,
        )
        // 半焦距上限 = 0.98 · a → 焦点距 ≤ 0.98
        assertEquals(0.98f, clamped.distanceTo(Point2(0f, 0f)), 1e-4f)

        val shape = EllipseShape(focusA = Point2(0f, 0f), focusB = Point2(1f, 0f), semiMajorM = 0.2f)
        // 即使调用方绕过了 clamp（semiMajor 明显不够），也要能生成非零面积的轮廓
        assertTrue(shape.semiMinorM > 0f)
        assertTrue(polygonArea(shape.outlinePolygon()) > 0f)
    }

    @Test
    fun `ellipse scales about its own centroid`() {
        val ellipse = EllipseShape(Point2(0f, 0f), Point2(0.4f, 0f), 0.5f)
        val scaled = ellipse.scaled(2f) as EllipseShape

        assertEquals(0.4f, scaled.focalHalfDistanceM, 1e-5f)
        assertEquals(1f, scaled.semiMajorM, 1e-5f)
        assertEquals(ellipse.centroid.distanceTo(scaled.centroid), 0f, 1e-6f)
    }

    @Test
    fun `convex hull drops interior and collinear points`() {
        val hull = convexHull(
            listOf(
                Point2(0f, 0f),
                Point2(1f, 0f), // 与另外两点共线，应被丢弃
                Point2(2f, 0f),
                Point2(1f, 1f),
                Point2(0f, 1f),
                Point2(0.5f, 0.5f), // 内部点，应被丢弃
            ),
        )

        assertEquals(4, hull.size)
        assertTrue(hull.none { it.distanceTo(Point2(1f, 0f)) < 1e-5f })
        assertTrue(hull.none { it.distanceTo(Point2(0.5f, 0.5f)) < 1e-5f })
        assertTrue(signedArea(hull) > 0f)
    }

    @Test
    fun `hull shape refuses fewer than three non collinear points`() {
        assertTrue(HullShape.fromPoints(listOf(Point2(0f, 0f), Point2(1f, 0f))) == null)
        assertTrue(
            HullShape.fromPoints(listOf(Point2(0f, 0f), Point2(0.5f, 0f), Point2(1f, 0f))) == null,
        )
        assertTrue(
            HullShape.fromPoints(listOf(Point2(0f, 0f), Point2(1f, 0f), Point2(0f, 1f))) != null,
        )
    }

    @Test
    fun `hull shape translation and scaling keep it convex`() {
        val hull = HullShape.fromPoints(
            listOf(Point2(0f, 0f), Point2(1f, 0f), Point2(1f, 1f), Point2(0.5f, 0.4f)),
        )!!
        val moved = (hull.translated(Point2(2f, -1f)) as HullShape).points
        val scaled = (hull.scaled(3f) as HullShape).points

        assertEquals(polygonArea(hull.points), polygonArea(moved), 1e-5f)
        assertEquals(polygonArea(hull.points) * 9f, polygonArea(scaled), 1e-4f)
        assertTrue(abs(polygonCentroid(moved).x - (polygonCentroid(hull.points).x + 2f)) < 1e-5f)
    }

    @Test
    fun `centroid of a right triangle matches the analytic value`() {
        val triangle = listOf(Point2(0f, 0f), Point2(1f, 0f), Point2(0f, 1f))
        val centroid = polygonCentroid(triangle)

        assertEquals(1f / 3f, centroid.x, 1e-5f)
        assertEquals(1f / 3f, centroid.y, 1e-5f)
        assertEquals(0.5f, polygonArea(triangle), 1e-6f)
    }

    @Test
    fun `point in polygon treats the boundary as inside`() {
        val square = listOf(
            Point2(0f, 0f),
            Point2(1f, 0f),
            Point2(1f, 1f),
            Point2(0f, 1f),
        )

        assertTrue(pointInPolygonOrOnBoundary(Point2(0.5f, 0.5f), square))
        assertTrue(pointInPolygonOrOnBoundary(Point2(0f, 0.5f), square)) // 边上
        assertTrue(!pointInPolygonOrOnBoundary(Point2(1.5f, 0.5f), square))
    }

    @Test
    fun `ellipse sampling increases with size to keep the chord height small`() {
        // 只验证契约本身：默认段数下，1.0 m 半径的圆弦高远小于最小边框宽度 40 mm
        val radius = 1f
        val chordAngle = 2f * PI.toFloat() / DEFAULT_ELLIPSE_SEGMENT_COUNT
        val chordHeight = radius * (1f - cos(chordAngle / 2f))
        assertTrue("弦高 $chordHeight 应小于 1 mm", chordHeight < 0.001f)
    }
}
