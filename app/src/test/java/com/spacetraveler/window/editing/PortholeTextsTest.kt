package com.spacetraveler.window.editing

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 界面文案与形状摘要的测试。
 *
 * 这些字直接显示在按钮与状态行上，写错比画错更容易误导人
 * （例如把「真实窗」写成「已确定」，玩家会以为还能改形状）。
 */
class PortholeTextsTest {

    @Test
    fun `边框颜色与粗细的中文名`() {
        assertEquals("红", FrameColor.RED.label())
        assertEquals("黑", FrameColor.BLACK.label())
        assertEquals("蓝", FrameColor.BLUE.label())
        assertEquals("白", FrameColor.WHITE.label())
        assertEquals("4 cm", formatCentimeters(FrameThickness.THIN.bandWidthM))
        assertEquals("7 cm", formatCentimeters(FrameThickness.MEDIUM.bandWidthM))
        assertEquals("11 cm", formatCentimeters(FrameThickness.THICK.bandWidthM))
    }

    @Test
    fun `三档状态各有中文名`() {
        assertEquals("编辑中", PortholeState.EDITING.label())
        assertEquals("图形已确定", PortholeState.CONFIRMED.label())
        assertEquals("真实窗", PortholeState.REAL.label())
    }

    @Test
    fun `正多边形按边数命名`() {
        for (sideCount in 3..8) {
            val shape =
                RegularPolygonShape(
                    sideCount = sideCount,
                    center = Point2(0f, 0f),
                    circumradiusM = 0.3f,
                )
            assertEquals("$sideCount 边形", shape.label())
        }
    }

    @Test
    fun `圆与椭圆分开命名`() {
        val circle = EllipseShape.circle(Point2(0f, 0f), 0.3f)
        assertEquals("圆", circle.label())

        val ellipse =
            EllipseShape(
                focusA = Point2(-0.15f, 0f),
                focusB = Point2(0.15f, 0f),
                semiMajorM = 0.3f,
            )
        assertEquals("椭圆", ellipse.label())
    }

    @Test
    fun `一扇窗的形状摘要区分单图元多图元与真实窗`() {
        val single = record(state = PortholeState.EDITING, shapes = listOf(circleShape()), outline = emptyList())
        assertEquals("圆", single.shapeSummary())

        val multi =
            record(
                state = PortholeState.EDITING,
                shapes = listOf(circleShape(), circleShape()),
                outline = emptyList(),
            )
        assertEquals("2 块图元", multi.shapeSummary())

        val real =
            record(
                state = PortholeState.REAL,
                shapes = emptyList(),
                outline = List(7) { Point2(it * 0.1f, 0f) },
            )
        assertEquals("真实轮廓 7 点", real.shapeSummary())
    }

    @Test
    fun `吸附状态只区分在墙上与悬浮`() {
        val attached = record(state = PortholeState.EDITING, shapes = listOf(circleShape()), outline = emptyList())
        assertEquals("已吸附", attached.attachmentLabel())

        val floating = attached.copy(host = null)
        assertEquals("悬浮", floating.attachmentLabel())
    }

    /** 造一条记录：只关心展示字段，几何细节不重要。 */
    private fun record(
        state: PortholeState,
        shapes: List<com.spacetraveler.window.shape.Shape2D>,
        outline: List<Point2>,
    ): PortholeRecord =
        PortholeRecord(
            id = 1L,
            state = state,
            shapes = shapes,
            outline = outline,
            style = PortholeStyle(),
            host = HostPlane(PlaneId(7L), halfWidthM = 2f, halfHeightM = 1.4f),
            anchor = Point2(0f, 0f),
        )

    /** 半径 0.3 m 的圆。 */
    private fun circleShape() = EllipseShape.circle(Point2(0f, 0f), 0.3f)
}
