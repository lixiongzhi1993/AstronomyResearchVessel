package com.spacetraveler.window.render

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.polygonArea
import com.spacetraveler.window.shape.signedArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染层依赖的**纯几何契约**（零 SDK，不需要模拟器）。
 *
 * 渲染层本身碰 SDK，没法在 JVM 单测里建实体；但它"画什么"完全由这两个函数决定，
 * 所以把这两处钉死，等价于把渲染色块的范围钉死：
 *
 * - [regionOutline]：一扇窗到底该画成什么轮廓；
 * - [RegularPolygonShape.controlPoints] 等：控制点小球该摆在哪。
 */
class PortholeRenderGeometryTest {

    /** 虚拟舷窗：两个重叠图元 → 外轮廓必须是并集，不是任一图元本身。 */
    @Test
    fun `virtual porthole outline is the union of its shapes`() {
        val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.30f)
        val octagon = RegularPolygonShape(8, Point2(0.34f, 0f), 0.20f)
        val record = virtualRecord(listOf(hexagon, octagon))

        val outline = regionOutline(record)

        assertTrue("轮廓至少 3 个点", outline.size >= 3)
        assertTrue("并集必须是逆时针", signedArea(outline) > 0f)
        // 并集面积必须大于任一图元、小于两者面积之和
        val hexagonArea = polygonArea(hexagon.outlinePolygon())
        val octagonArea = polygonArea(octagon.outlinePolygon())
        val unionArea = polygonArea(outline)
        assertTrue("并集面积应当大于最大图元：union=$unionArea hex=$hexagonArea", unionArea > hexagonArea)
        assertTrue("并集面积不应当超过两块之和：union=$unionArea", unionArea < hexagonArea + octagonArea)
    }

    /** 真实舷窗：轮廓已存好，渲染层必须原样使用（不能重新求并集、不能改成凸包）。 */
    @Test
    fun `real porthole outline is used as stored`() {
        val lShape =
            listOf(
                Point2(-0.30f, -0.24f),
                Point2(0.30f, -0.24f),
                Point2(0.30f, 0.02f),
                Point2(0.02f, 0.02f),
                Point2(0.02f, 0.24f),
                Point2(-0.30f, 0.24f),
            )
        val record = realRecord(lShape)

        val outline = regionOutline(record)

        assertEquals("真实舷窗的轮廓点数应保持一致", lShape.size, outline.size)
        // L 形的凹角必须还在：凸包会把 (0.02, 0.02) 吃掉
        assertTrue(
            "凹角点必须保留在原轮廓里",
            outline.any { it.x == 0.02f && it.y == 0.02f },
        )
    }

    /** 空白舷窗（图元被删光）：返回空轮廓，渲染层据此隐藏整扇窗。 */
    @Test
    fun `empty record yields empty outline`() {
        val record = virtualRecord(emptyList())
        assertTrue("没有图元时必须返回空轮廓", regionOutline(record).isEmpty())
    }

    /** 凸包图元的控制点 = 顶点；内部点在建图元时就被丢掉。 */
    @Test
    fun `hull shape exposes its vertices as control points`() {
        val square =
            listOf(
                Point2(-0.2f, -0.2f),
                Point2(0.2f, -0.2f),
                Point2(0.2f, 0.2f),
                Point2(-0.2f, 0.2f),
            )
        val hull = HullShape.fromPoints(square + Point2(0f, 0f)) ?: return
        assertEquals("凸包只留 4 个顶点", 4, hull.controlPoints.size)
    }

    /** 圆（两焦点重合）只给 1 个控制点：两个重合小球会叠在一起。 */
    @Test
    fun `circle exposes a single control point`() {
        val circle = EllipseShape.circle(Point2(0f, 0f), 0.25f)
        assertEquals(1, circle.controlPoints.size)
    }

    /** 椭圆两个焦点各一个控制点。 */
    @Test
    fun `ellipse exposes both foci`() {
        val ellipse =
            EllipseShape(
                focusA = Point2(-0.1f, 0f),
                focusB = Point2(0.1f, 0f),
                semiMajorM = 0.3f,
            )
        assertEquals(2, ellipse.controlPoints.size)
        assertEquals(Point2(-0.1f, 0f), ellipse.controlPoints[0])
        assertEquals(Point2(0.1f, 0f), ellipse.controlPoints[1])
    }

    /** 正多边形的控制点数 = 边数。 */
    @Test
    fun `regular polygon exposes one control point per vertex`() {
        for (sideCount in 3..8) {
            val polygon = RegularPolygonShape(sideCount, Point2(0f, 0f), 0.2f)
            assertEquals("${sideCount} 边形应有 $sideCount 个控制点", sideCount, polygon.controlPoints.size)
        }
    }

    /** 造一扇虚拟舷窗记录（只填渲染需要的字段）。 */
    private fun virtualRecord(shapes: List<com.spacetraveler.window.shape.Shape2D>): PortholeRecord =
        PortholeRecord(
            id = 1L,
            state = PortholeState.EDITING,
            shapes = shapes,
            outline = emptyList(),
            style = PortholeStyle(FrameThickness.MEDIUM, FrameColor.BLACK),
            host = HostPlane(PlaneId(7L), 2f, 1.5f),
            anchor = Point2(0f, 0f),
        )

    /** 造一扇真实舷窗记录。 */
    private fun realRecord(outline: List<Point2>): PortholeRecord =
        PortholeRecord(
            id = 2L,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE),
            host = null,
            anchor = Point2(0f, 0f),
        )
}
