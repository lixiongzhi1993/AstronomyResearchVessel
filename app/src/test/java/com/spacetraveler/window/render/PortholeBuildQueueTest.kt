package com.spacetraveler.window.render

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PortholeBuildQueue] 的回归锁（BUG-0049 修法 A）。
 *
 * 这里钉的是"分帧建窗"的调度语义，与 SDK 无关：
 * 顺序是否稳定、同 id 是否只留最新、删窗后是否不再建、清空是否彻底。
 */
class PortholeBuildQueueTest {
    @Test
    fun `分帧准备不提前出队且接受换位和撤销`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(1L), record(2L)))
        assertEquals(1L, queue.peek()?.id)
        assertEquals(2, queue.size)
        val moved = record(1L, anchorX = 2f)
        assertTrue(queue.refreshIfPending(moved))
        assertEquals(moved, queue.peek())
        queue.forget(1L)
        assertEquals(2L, queue.poll()?.id)
        assertNull(queue.peek())
    }


    @Test
    fun `先进先出且取出后从队列移除`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(1L), record(2L), record(3L)))
        assertEquals(3, queue.size)

        assertEquals(1L, queue.poll()?.id)
        assertEquals(2, queue.size)
        assertEquals(2L, queue.poll()?.id)
        assertEquals(3L, queue.poll()?.id)
        assertNull("取空之后必须返回 null，否则帧循环会死转", queue.poll())
        assertTrue(queue.isEmpty)
    }

    @Test
    fun `同 id 重复入队只留最新记录且保持原排队位置`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(7L, anchorX = 0f), record(8L)))
        // 窗 7 在排队期间被拖动：必须用最新锚点建，且不能被挪到窗 8 后面
        queue.enqueue(listOf(record(7L, anchorX = 1.25f)))

        assertEquals(2, queue.size)
        val first = queue.poll()!!
        assertEquals(7L, first.id)
        assertEquals(1.25f, first.anchor.x, 0.0001f)
        assertEquals(8L, queue.poll()?.id)
    }

    @Test
    fun `建树后立即移动的窗首次渲染使用存档的新重心和轮廓`() {
        val faces = PortholeBuildQueue()
        val initial = record(1L)
        faces.enqueue(listOf(initial, record(2L)))
        val delta = Point2(.17f, -.08f)
        val latest = initial.copy(anchor = initial.anchor + delta, outline = initial.outline.map { it + delta })

        assertTrue(faces.refreshIfPending(latest))
        assertEquals(latest, faces.poll())
        assertEquals(2L, faces.poll()?.id)
        assertTrue(faces.isEmpty)
    }

    @Test
    fun `换墙已作废或已经渲染的窗不被刷新操作重新入队`() {
        val faces = PortholeBuildQueue()
        faces.enqueue(listOf(record(1L), record(2L)))
        faces.forget(1L)
        assertFalse(faces.refreshIfPending(record(1L)))
        assertEquals(2L, faces.poll()?.id)
        assertFalse(faces.refreshIfPending(record(2L)))
        assertTrue(faces.isEmpty)
    }

    @Test
    fun `只保留仍然存在的窗`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(1L), record(2L), record(3L)))
        queue.retainOnly(setOf(1L, 3L))

        assertEquals(2, queue.size)
        assertEquals(1L, queue.poll()?.id)
        assertEquals(3L, queue.poll()?.id)
    }

    @Test
    fun `删掉的窗不再被建`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(5L)))
        queue.forget(5L)
        assertTrue("删窗后队列必须为空，否则会为已删除的窗建实体", queue.isEmpty)
    }

    @Test
    fun `清空后可以重新排队`() {
        val queue = PortholeBuildQueue()
        queue.enqueue(listOf(record(1L)))
        queue.clear()
        assertTrue(queue.isEmpty)

        queue.enqueue(listOf(record(9L)))
        assertEquals(9L, queue.poll()?.id)
    }

    /**
     * 造一扇只填排队所需字段的记录。
     *
     * @param id 舷窗 id
     * @param anchorX 锚点 x（米，墙面平面坐标），用来区分"同一扇窗的不同版本"
     */
    private fun record(id: Long, anchorX: Float = 0f): PortholeRecord =
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = listOf(Point2(-0.3f, -0.2f), Point2(0.3f, -0.2f), Point2(0.3f, 0.2f)),
            style = PortholeStyle(FrameThickness.MEDIUM, FrameColor.BLACK),
            host = HostPlane(PlaneId(7L), 2f, 1.5f),
            anchor = Point2(anchorX, 0f),
        )
}
