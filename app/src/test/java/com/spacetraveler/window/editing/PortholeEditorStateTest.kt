package com.spacetraveler.window.editing

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.session.ConfirmResult
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板侧的纯逻辑测试：按钮 → 会话调用 → 反馈文案。
 *
 * 只测"翻译"这一段（几何与状态迁移在 `window/session` 与 `window/shape` 里另有测试），
 * 因为这些是本轮新写的、最容易出现"点了没反应 / 提示词不匹配"的部分。
 */
class PortholeEditorStateTest {

    private val host = HostPlane(PlaneId(42L), halfWidthM = 3f, halfHeightM = 1.5f)
    private val spawn = Point2(0f, 0.4f)

    /** 造一个空注册表 + 会话 + 状态的组合。 */
    private fun newState(): Pair<PortholeEditorState, PortholeRegistry> {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        return PortholeEditorState(registry, session, host, spawn) to registry
    }

    @Test
    fun `新建一扇后注册表里多一条编辑中的记录`() {
        val (state, registry) = newState()
        state.startNewWindow()

        val record = registry.snapshot().single()
        assertEquals(PortholeState.EDITING, record.state)
        assertEquals(1, record.shapes.size)
        assertEquals(host, record.host)
        assertEquals(6, (record.shapes.single() as RegularPolygonShape).sideCount)
    }

    @Test
    fun `叠加一块会错开位置并留在同一扇窗里`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.polygonSideCount = 8
        state.addShapeToCurrent()

        val record = registry.snapshot().single()
        assertEquals(2, record.shapes.size)
        val first = record.shapes[0] as RegularPolygonShape
        val second = record.shapes[1] as RegularPolygonShape
        // 完全重合会看不见"加了一块"，所以第二块必须错开
        assertTrue("第二块应在 x 方向错开", second.center.x > first.center.x)
        assertEquals(8, second.sideCount)
    }

    @Test
    fun `边数选 0 时造圆而不是多边形`() {
        val shape = buildShape(sideCount = 0, center = spawn, radiusM = 0.2f, rotationRad = 0f)
        assertTrue(shape is EllipseShape)
        // 两焦点重合 = 圆：控制点只给一个
        assertEquals(1, shape.controlPoints.size)
    }

    @Test
    fun `边数超范围时夹到 3 到 8`() {
        val tooMany = buildShape(sideCount = 99, center = spawn, radiusM = 0.2f, rotationRad = 0f)
        assertEquals(8, (tooMany as RegularPolygonShape).sideCount)
        val tooFew = buildShape(sideCount = 1, center = spawn, radiusM = 0.2f, rotationRad = 0f)
        // 1 也在 3..8 之外，必须被夹住（不能抛 IllegalArgumentException）
        assertEquals(3, (tooFew as RegularPolygonShape).sideCount)
    }

    @Test
    fun `图形确定后不能再叠加图元`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.confirm()
        assertEquals(PortholeState.CONFIRMED, registry.snapshot().single().state)

        state.addShapeToCurrent()
        // 图元数不变，且给出"先取消确定"的提示
        assertEquals(1, registry.snapshot().single().shapes.size)
        assertTrue("提示应为 ${state.notice}", state.notice?.contains("取消确定") == true)
    }

    @Test
    fun `另建一扇不会删掉已确定的上一扇`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.confirm()
        state.startNewWindow()

        assertEquals(2, registry.snapshot().size)
        assertEquals(1, registry.snapshot().count { it.state == PortholeState.CONFIRMED })
        assertEquals(1, registry.snapshot().count { it.state == PortholeState.EDITING })
    }

    @Test
    fun `取消保存只删虚拟窗`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.discard()
        assertTrue(registry.snapshot().isEmpty())
    }

    // ── 反馈文案 ──

    @Test
    fun `图形确定的四种结果都有话可说`() {
        ConfirmResult.entries.forEach { result ->
            assertTrue("缺少 $result 的提示文案", describeConfirm(result).isNotBlank())
        }
        assertTrue(describeConfirm(ConfirmResult.NOT_CONNECTED).contains("连成一片"))
    }

    @Test
    fun `融合被拒时提示缺什么`() {
        val editing = record(id = 1, state = PortholeState.EDITING)
        assertEquals("当前没有编辑中的虚拟舷窗", describeMergeFailure(null, listOf(editing)))
        assertTrue(describeMergeFailure(editing, listOf(editing)).contains("图形确定"))

        val noHost = record(id = 2, state = PortholeState.CONFIRMED, host = null)
        assertTrue(describeMergeFailure(noHost, listOf(noHost)).contains("吸附"))

        val otherPlane =
            record(id = 3, state = PortholeState.REAL, host = HostPlane(PlaneId(7L), 3f, 1.5f))
        assertTrue(
            describeMergeFailure(noHost.copy(host = host), listOf(noHost.copy(host = host), otherPlane))
                .contains("真实舷窗"),
        )
    }

    @Test
    fun `没有真实窗时融合确实被拒`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.confirm()
        state.merge()
        // 拒绝后不能凭空造出真实窗
        assertNotNull(state.notice)
        assertTrue(registry.snapshot().none { it.state == PortholeState.REAL })
    }

    @Test
    fun `从列表里选中已确定的虚拟窗后可以取消确定`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.confirm()
        val confirmedId = registry.snapshot().single().id
        state.startNewWindow() // 另起一扇，把指向挪走

        state.focusRecord(confirmedId)

        assertEquals(confirmedId, state.editingId)
        // 选中不等于改状态：它仍是"已确定"，要先取消确定才能改形状
        assertEquals(PortholeState.CONFIRMED, state.currentRecord?.state)
        assertFalse(state.canEditShape)
    }

    @Test
    fun `从列表里选中真实窗只给提示不切指向`() {
        val (state, registry) = newState()
        state.startNewWindow()
        val editingId = registry.snapshot().single().id
        val realId = registry.allocateId()
        registry.add(record(id = realId, state = PortholeState.REAL))

        state.focusRecord(realId)

        assertEquals(editingId, state.editingId)
        assertTrue(state.notice.orEmpty().contains("真实舷窗"))
    }

    @Test
    fun `预览轮廓在没有当前窗时用下一块图元的形状`() {
        val (state, _) = newState()
        state.polygonSideCount = 6

        val outline = state.previewOutline

        assertEquals(6, outline.size)
    }

    @Test
    fun `融合条件不满足时给出可读的原因`() {
        val (state, _) = newState()
        state.startNewWindow()

        // 编辑中：还没图形确定
        assertTrue(state.mergeBlocker.orEmpty().contains("图形确定"))
    }

    /** 造一条最小可用的舷窗记录（形状用外接圆半径 0.26 m 的六边形）。 */
    private fun record(
        id: Long,
        state: PortholeState,
        host: HostPlane? = this.host,
    ): PortholeRecord =
        PortholeRecord(
            id = id,
            state = state,
            shapes =
                if (state == PortholeState.REAL) {
                    emptyList()
                } else {
                    listOf(RegularPolygonShape(6, spawn, 0.26f))
                },
            outline = if (state == PortholeState.REAL) listOf(spawn) else emptyList(),
            style = PortholeStyle(),
            host = host,
            anchor = spawn,
        )
}
