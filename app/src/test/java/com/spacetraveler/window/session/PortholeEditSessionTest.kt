package com.spacetraveler.window.session

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.polygonArea
import com.spacetraveler.window.shape.polygonCentroid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑会话（状态机）的测试。
 *
 * 覆盖两级保存与复制这两条只靠眼睛很难验的规则：
 * 编辑中 → 图形确定（仍虚拟）→ 融合保存（变真实）；真实舷窗复制回虚拟。
 */
class PortholeEditSessionTest {

    /** 一面 4 × 3 m 的墙。 */
    private val host = HostPlane(planeId = PlaneId(1), halfWidthM = 2f, halfHeightM = 1.5f)

    private fun rectangle(minX: Float, minY: Float, maxX: Float, maxY: Float): List<Point2> = listOf(
        Point2(minX, minY),
        Point2(maxX, minY),
        Point2(maxX, maxY),
        Point2(minX, maxY),
    )

    private fun squareShape(centerX: Float, centerY: Float, sideM: Float) =
        HullShape.fromPoints(
            rectangle(
                centerX - sideM / 2f,
                centerY - sideM / 2f,
                centerX + sideM / 2f,
                centerY + sideM / 2f,
            ),
        )!!

    private fun realRecord(
        id: Long,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        style: PortholeStyle = PortholeStyle(),
    ): PortholeRecord {
        val outline = rectangle(minX, minY, maxX, maxY)
        return PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            host = host,
            anchor = polygonCentroid(outline),
        )
    }

    @Test
    fun `a new virtual starts in editing state`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)

        val id = session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)

        assertTrue(session.editingId == id)
        assertEquals(PortholeState.EDITING, registry.find(id)!!.state)
        assertEquals(1, registry.snapshot().size)
    }
    @Test
    fun `confirming refuses a disconnected union`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(-1f, 0f, 0.6f), host = host)
        session.addShape(squareShape(1f, 0f, 0.6f))

        assertEquals(ConfirmResult.NOT_CONNECTED, session.confirm())
        assertEquals(PortholeState.EDITING, session.current()!!.state)
    }

    @Test
    fun `moving the shapes together allows confirming`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val id = session.beginVirtual(squareShape(-1f, 0f, 0.6f), host = host)
        session.addShape(squareShape(1f, 0f, 0.6f))
        // 把两个图元拖到互相重叠
        session.replaceShape(1, squareShape(-0.4f, 0f, 0.6f))

        assertEquals(ConfirmResult.CONFIRMED, session.confirm())
        assertEquals(PortholeState.CONFIRMED, registry.find(id)!!.state)
        // 仍是虚拟：没有轮廓，只有图元
        assertTrue(registry.find(id)!!.isVirtual)
        assertTrue(registry.find(id)!!.outline.isEmpty())
    }

    @Test
    fun `unconfirming returns a confirmed shape to editing`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)
        session.confirm()

        assertTrue(session.unconfirm())
        assertEquals(PortholeState.EDITING, session.current()!!.state)
    }

    @Test
    fun `discarding removes the virtual porthole entirely`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)

        assertTrue(session.discard())
        assertTrue(registry.snapshot().isEmpty())
        assertNull(session.editingId)
    }

    @Test
    fun `a confirmed virtual cannot be edited until unconfirmed`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)
        session.confirm()

        assertTrue(!session.addShape(squareShape(0.3f, 0f, 0.4f)))
    }

    @Test
    fun `merging through the session replaces the group with one real porthole`() {
        val registry = PortholeRegistry()
        val realId = registry.allocateId()
        registry.add(realRecord(realId, -1f, -0.5f, 0f, 0.5f))
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(0f, 0f, 1f), host = host)
        session.confirm()

        val plan = session.merge()

        assertNotNull(plan)
        assertNull(session.editingId)
        assertEquals(1, registry.snapshot().size)
        assertEquals(PortholeState.REAL, registry.snapshot().first().state)
        assertNull(registry.find(realId))
    }

    @Test
    fun `copying a convex real porthole is lossless`() {
        val registry = PortholeRegistry()
        val style = PortholeStyle(FrameThickness.THIN, FrameColor.BLUE)
        val realId = registry.allocateId()
        registry.add(realRecord(realId, 0f, 0f, 1f, 1f, style = style))
        val session = PortholeEditSession(registry)

        val copy = session.copyToVirtual(realId)!!

        assertTrue(!copy.wasSimplified)
        val copied = registry.find(copy.newId)!!
        assertEquals(PortholeState.EDITING, copied.state)
        assertEquals(style, copied.style)
        assertTrue(session.editingId == copy.newId)
        // 副本沿 x 偏移一个固定的量，避免与原件完全重合
        assertEquals(0.5f + VIRTUAL_COPY_OFFSET_M, copied.anchor.x, 1e-3f)
        assertEquals(0.5f, copied.anchor.y, 1e-3f)
    }

    @Test
    fun `copying a non convex real porthole reports the hull simplification`() {
        val registry = PortholeRegistry()
        // U 形真实舷窗（非凸）：面积 7，凸包面积 9
        val uShape = listOf(
            Point2(0f, 0f),
            Point2(3f, 0f),
            Point2(3f, 3f),
            Point2(2f, 3f),
            Point2(2f, 1f),
            Point2(1f, 1f),
            Point2(1f, 3f),
            Point2(0f, 3f),
        )
        val realId = registry.allocateId()
        registry.add(
            PortholeRecord(
                id = realId,
                state = PortholeState.REAL,
                shapes = emptyList(),
                outline = uShape,
                style = PortholeStyle(),
                host = host,
                anchor = polygonCentroid(uShape),
            ),
        )
        val session = PortholeEditSession(registry)

        val copy = session.copyToVirtual(realId)!!

        assertTrue(copy.wasSimplified)
        val copiedShape = registry.find(copy.newId)!!.shapes.single() as HullShape
        assertEquals(9f, polygonArea(copiedShape.points), 1e-3f)
    }

    @Test
    fun `attaching and detaching toggles the wall host`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.beginVirtual(squareShape(0f, 0f, 0.6f), host = null)
        assertNull(session.current()!!.host)

        assertTrue(session.attachToWall(host))
        assertEquals(host, session.current()!!.host)

        assertTrue(session.detachFromWall())
        assertNull(session.current()!!.host)
    }

    @Test
    fun `style changes apply to a real porthole as well`() {
        val registry = PortholeRegistry()
        val realId = registry.allocateId()
        registry.add(realRecord(realId, 0f, 0f, 1f, 1f))
        val session = PortholeEditSession(registry)
        val newStyle = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE)

        assertTrue(session.setStyle(realId, newStyle))
        assertEquals(newStyle, registry.find(realId)!!.style)
    }

    @Test
    fun `a regular polygon shape survives a round trip through the session`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val hexagon = RegularPolygonShape(sideCount = 6, center = Point2(0f, 0f), circumradiusM = 0.5f)
        val id = session.beginVirtual(hexagon, host = host)

        assertEquals(ConfirmResult.CONFIRMED, session.confirm())
        assertEquals(1, registry.find(id)!!.shapes.size)
        // 重心仍在圆心
        assertEquals(0f, registry.find(id)!!.anchor.length(), 1e-3f)
    }
}
