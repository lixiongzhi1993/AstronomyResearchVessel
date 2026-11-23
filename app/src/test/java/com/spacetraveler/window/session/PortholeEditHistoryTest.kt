package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 撤销 / 重做历史的回归锁（缺口 #30 / `P4-D1`）。
 *
 * 钉住四件事：
 * 1. 快照栈的语义（入栈 / 撤销 / 重做 / 新编辑清空重做）；
 * 2. 容量满时丢最旧的一步；
 * 3. 会话层"真的改了才占一步"（没改的动作不污染撤销栈）；
 * 4. **连续 20 次编辑可以逐步撤销、再逐步重做** —— 这是计划里的验收判据。
 */
class PortholeEditHistoryTest {

    /** 一面 4 × 3 m 的墙（平面坐标以墙心为原点）。 */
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

    private fun realRecord(id: Long, minX: Float, minY: Float, maxX: Float, maxY: Float): PortholeRecord {
        val outline = rectangle(minX, minY, maxX, maxY)
        return PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(),
            host = host,
            anchor = polygonCentroid(outline),
        )
    }

    // ────────────────────────── 纯历史栈 ──────────────────────────

    @Test
    fun `undo returns the state saved before the edit and empties the stack`() {
        val history = PortholeEditHistory()
        val before = listOf(realRecord(1, -0.5f, -0.5f, 0.5f, 0.5f))

        history.recordBefore(before, editingId = 1L)

        assertTrue(history.canUndo)
        assertEquals(before, history.undo(currentRecords = emptyList(), currentEditingId = null)?.records)
        assertFalse(history.canUndo)
        assertNull(history.undo(emptyList(), null))
    }

    @Test
    fun `redo replays exactly what was undone`() {
        val history = PortholeEditHistory()
        val first = listOf(realRecord(1, -0.5f, -0.5f, 0.5f, 0.5f))
        val second = listOf(realRecord(1, 0f, 0f, 1f, 1f))
        var current: List<PortholeRecord>

        history.recordBefore(first, editingId = null)
        history.recordBefore(second, editingId = null)
        current = second

        // 撤销一步：回到"记 second 之前"的状态，也就是 second
        current = history.undo(current, null)!!.records
        assertEquals(second, current)
        // 再撤销一步：回到 first
        current = history.undo(current, null)!!.records
        assertEquals(first, current)

        // 重做一步：回到 second（撤销时压进来的那份）
        current = history.redo(current, null)!!.records
        assertEquals(second, current)
        assertTrue(history.canRedo)
    }

    @Test
    fun `a new edit clears the redo branch`() {
        val history = PortholeEditHistory()
        history.recordBefore(listOf(realRecord(1, -0.5f, -0.5f, 0.5f, 0.5f)), editingId = null)
        history.undo(currentRecords = emptyList(), currentEditingId = null)

        assertTrue(history.canRedo)
        history.recordBefore(listOf(realRecord(2, -0.5f, -0.5f, 0.5f, 0.5f)), editingId = null)

        assertFalse(history.canRedo)
        assertNull(history.redo(emptyList(), null))
    }

    @Test
    fun `the oldest step is dropped when capacity is exceeded`() {
        val history = PortholeEditHistory(capacity = 3)
        repeat(5) { index ->
            history.recordBefore(listOf(realRecord(index + 1L, 0f, 0f, 1f, 1f)), editingId = null)
        }

        assertEquals(3, history.undoDepth)
        // 剩下的三步必须是最新的三个（#3 / #4 / #5 之前的状态）
        assertEquals(5L, history.undo(emptyList(), null)?.records?.single()?.id)
        assertEquals(4L, history.undo(emptyList(), null)?.records?.single()?.id)
        assertEquals(3L, history.undo(emptyList(), null)?.records?.single()?.id)
        assertFalse(history.canUndo)
    }

    @Test
    fun `history notifies on every change so the ui can refresh button state`() {
        var notifications = 0
        val history = PortholeEditHistory()
        history.onChanged = { notifications += 1 }

        history.recordBefore(emptyList(), null)
        history.undo(emptyList(), null)
        history.redo(emptyList(), null)
        history.clear()

        assertEquals(4, notifications)
    }

    // ────────────────────────── 会话层 ──────────────────────────

    @Test
    fun `a no-op edit does not consume an undo step`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val id = session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)
        val style = registry.find(id)!!.style
        val depthBefore = session.history.undoDepth

        // 同样的样式再设一次：返回值是 true，但注册表没有被改
        assertTrue(session.setStyle(id, style))

        assertEquals(depthBefore, session.history.undoDepth)
    }

    @Test
    fun `twenty edits can be undone one by one and redone again`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val id = session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)
        val startX = registry.find(id)!!.anchor.x
        // 用平移积累 20 步：图元数有上限（MAX_SHAPES_PER_WINDOW），不能靠"叠加"刷步数；
        // 每次 1 cm 都真的改注册表，正好一步。
        repeat(20) { session.moveWindow(id, Point2(0.01f, 0f)) }
        // 21 步 = 新建（1）+ 20 次平移；新建本身也是一次可撤销的改动
        assertEquals(21, session.history.undoDepth)
        val anchorXAtFull = registry.find(id)!!.anchor.x
        assertEquals(startX + 0.2f, anchorXAtFull, 1e-3f)

        // 逐步撤销：每一步重心退 1 cm，第 21 步把整扇窗也撤掉
        var steps = 0
        while (session.undo()) {
            steps += 1
            if (steps <= 20) {
                assertEquals(startX + 0.2f - 0.01f * steps, registry.find(id)!!.anchor.x, 1e-3f)
            }
        }
        assertEquals(21, steps)
        assertTrue(registry.snapshot().isEmpty())
        assertNull(session.editingId)
        assertEquals(21, session.history.redoDepth)

        // 再逐步重做：回到 20 步平移之后的编辑态
        steps = 0
        while (session.redo()) steps += 1
        assertEquals(21, steps)
        assertEquals(anchorXAtFull, registry.find(id)!!.anchor.x, 1e-3f)
        assertNotNull(session.editingId)
        // 全部重做回来之后没有"未来"了，但仍可以继续撤销
        assertFalse(session.canRedo)
        assertTrue(session.canUndo)
    }

    @Test
    fun `undoing a merge brings back every consumed window`() {
        val registry = PortholeRegistry()
        val realId = registry.allocateId()
        registry.add(realRecord(realId, -1f, -0.5f, 0f, 0.5f))
        val session = PortholeEditSession(registry)
        val virtualId = session.beginVirtual(squareShape(0f, 0f, 1f), host = host)
        session.confirm()

        val plan = session.merge()
        assertNotNull(plan)
        assertEquals(1, registry.snapshot().size)
        assertEquals(PortholeState.REAL, registry.snapshot().single().state)

        assertTrue(session.undo())

        // 融合吃掉的真实窗与虚拟窗都要回来，且状态是融合前的状态
        assertEquals(setOf(realId, virtualId), registry.snapshot().map { it.id }.toSet())
        assertEquals(PortholeState.CONFIRMED, registry.find(virtualId)!!.state)
        assertEquals(virtualId, session.editingId)
        // 撤销后可以再重做回"一扇真实窗"
        assertTrue(session.redo())
        assertEquals(1, registry.snapshot().size)
    }

    @Test
    fun `ids are never reused after undoing a new window`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val firstId = session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)
        session.undo()

        val secondId = session.beginVirtual(squareShape(0f, 0f, 0.6f), host = host)

        // 撤销不等于"没发生过"：id 单调递增，日志里才追得清
        assertTrue(secondId > firstId)
    }
}
