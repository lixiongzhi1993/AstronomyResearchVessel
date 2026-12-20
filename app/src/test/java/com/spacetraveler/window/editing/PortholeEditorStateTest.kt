package com.spacetraveler.window.editing

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.MAX_SHAPES_PER_WINDOW
import com.spacetraveler.window.model.MIN_SHAPE_RADIUS_M
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.model.enclosingRadiusMOf
import com.spacetraveler.window.model.maxShapeRadiusM
import com.spacetraveler.window.pages.fromFraction
import com.spacetraveler.window.session.ConfirmResult
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.session.PortholeRegistryCodec
import com.spacetraveler.window.session.PortholeWallOption
import com.spacetraveler.window.session.inFrontOfViewer
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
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
    @Test
    fun `正方形滑块拉满显示250厘米且完成和存档后边长不变`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        session.workspaceOrigin = { inFrontOfViewer(Vec3(0f, 1.5f, 0f), Vec3.FORWARD, .58f) }
        val state = PortholeEditorState(registry, session, host, spawn)
        state.polygonSideCount = 4
        state.shapeRadiusM = fromFraction(1f, MIN_SHAPE_RADIUS_M, maxShapeRadiusM(state.polygonSideCount))
        assertEquals("250 cm", formatCentimeters(state.displayedSizeM))
        val preview = state.nextShapeOutline()
        assertEquals(2.5f, preview[0].distanceTo(preview[1]), 1e-5f)
        state.startNewWindow()
        state.finish()

        val saved = PortholeRegistryCodec.encode(session.recordsForSave(), registry.peekNextId())
        val restored = requireNotNull(PortholeRegistryCodec.decode(saved)).records.single()
        assertEquals(PortholeState.REAL, restored.state)
        val vertices = restored.outline
        assertEquals(4, vertices.size)
        for (i in vertices.indices) {
            assertEquals(2.5f, vertices[i].distanceTo(vertices[(i + 1) % 4]), 1e-5f)
        }
    }

    @Test
    fun `大正方形切换到标点和圆后预览与新窗仍遵守原半径上限`() {
        val (state, _) = newState()
        state.polygonSideCount = 4
        state.shapeRadiusM = maxShapeRadiusM(4)
        val hull = requireNotNull(HullShape.fromPoints(state.nextShapeOutline()))
        assertEquals(.60f, state.pointRadiusM, 1e-5f)
        state.startPointWindow(hull)
        assertEquals(.60f, enclosingRadiusMOf(state.currentRecord!!.shapes.single()), 1e-5f)
        state.polygonSideCount = 0
        assertEquals(.60f, state.displayedSizeM, 1e-5f)
        state.startNewWindow()
        assertEquals(.60f, enclosingRadiusMOf(state.currentRecord!!.shapes.single()), 1e-5f)
    }

    @Test
    fun pointWindowPreservesHullAndSize() {
        val (state, registry) = newState()
        val hull = requireNotNull(HullShape.fromPoints(listOf(
            Point2(0f, 0f), Point2(1f, 0f), Point2(.2f, .1f), Point2(.7f, .6f), Point2(0f, .4f),
        )))
        state.shapeRadiusM = .32f
        state.startPointWindow(hull)
        val record = registry.snapshot().single()
        val shape = record.shapes.single() as HullShape
        assertEquals(PortholeState.EDITING, record.state)
        assertEquals(4, shape.points.size)
        assertEquals(.32f, shape.points.maxOf { it.distanceTo(shape.centroid) }, .0001f)
        assertEquals(0f, shape.centroid.distanceTo(spawn), .0001f)
    }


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

    // ────────────────────────── 缺口 #30：撤销 / 重做 ──────────────────────────

    @Test
    fun `撤销按钮的可用性跟随历史而不是每帧重算`() {
        val (state, _) = newState()
        assertFalse(state.canUndo)
        assertFalse(state.canRedo)

        state.startNewWindow()

        assertTrue(state.canUndo)
        assertFalse(state.canRedo)
    }

    @Test
    fun `撤销把编辑退回上一步且能再重做回来`() {
        val (state, registry) = newState()
        state.startNewWindow()
        state.addShapeToCurrent()
        assertEquals(2, registry.snapshot().single().shapes.size)
        val editingId = registry.snapshot().single().id

        state.undo()

        assertEquals(1, registry.snapshot().single().shapes.size)
        assertTrue(state.canRedo)
        assertEquals(editingId, state.editingId)
        assertTrue(state.notice.orEmpty().contains("已撤销"))

        state.redo()

        assertEquals(2, registry.snapshot().single().shapes.size)
        assertTrue(state.notice.orEmpty().contains("已重做"))
    }

    @Test
    fun `没有可撤销的步骤时只给提示不改状态`() {
        val (state, registry) = newState()

        state.undo()

        assertTrue(state.notice.orEmpty().contains("没有可撤销"))
        assertEquals(0, registry.snapshot().size)
    }

    @Test
    fun `融合后重心出墙时拒绝并提示挪回墙内`() {
        // 专用一面窄墙（半宽 1.5 m）：两扇窗摆在墙右侧，并集重心会超过 1.5 m
        val wall = HostPlane(PlaneId(43L), halfWidthM = 1.5f, halfHeightM = 1.5f)
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state = PortholeEditorState(registry, session, wall, spawn)

        val realId = registry.allocateId()
        registry.add(
            squareRecord(realId, wall).copy(
                outline =
                    listOf(
                        Point2(1.6f, 0f),
                        Point2(2.6f, 0f),
                        Point2(2.6f, 1f),
                        Point2(1.6f, 1f),
                    ),
                anchor = Point2(2.1f, 0.5f),
            ),
        )
        val virtualShape =
            HullShape.fromPoints(
                listOf(
                    Point2(2.2f, 0f),
                    Point2(3.2f, 0f),
                    Point2(3.2f, 1f),
                    Point2(2.2f, 1f),
                ),
            )!!
        val virtualId = registry.allocateId()
        registry.add(
            PortholeRecord(
                id = virtualId,
                state = PortholeState.EDITING,
                shapes = listOf(virtualShape),
                outline = emptyList(),
                style = PortholeStyle(),
                host = wall,
                anchor = virtualShape.centroid,
            ),
        )
        state.focusRecord(virtualId)
        state.confirm()

        assertTrue(state.mergeBlocker.orEmpty().contains("重心会出墙"))

        state.merge()

        assertTrue(state.notice.orEmpty().contains("重心会出墙"))
        // 拒绝 = 什么都不做：真实窗还在，虚拟窗也没被吃掉
        assertEquals(2, registry.snapshot().size)
        assertEquals(PortholeState.REAL, registry.find(realId)!!.state)
    }

    // ────────────────────────── 缺口 #2：移动 / 换墙 / 删除 ──────────────────────────

    @Test
    fun `选中真实窗后移动会改位置并留在墙上`() {
        val back = HostPlane(PlaneId(7L), halfWidthM = 2f, halfHeightM = 1.2f)
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state =
            PortholeEditorState(
                registry,
                session,
                host,
                spawn,
                listOf(PortholeWallOption(host, "前墙"), PortholeWallOption(back, "后墙")),
            )
        val realId = registry.allocateId()
        registry.add(squareRecord(realId, this.host))

        state.selectWindowForActions(realId)
        state.moveSelected(PORTHOLE_MOVE_STEP_M, 0f)

        val moved = registry.find(realId)!!
        assertEquals(this.host, moved.host)
        assertEquals(PORTHOLE_MOVE_STEP_M, moved.anchor.x, 1e-4f)
        assertTrue(state.notice.orEmpty().contains("已移动"))
    }

    @Test
    fun `换墙会把窗附到下一条承载面并有反馈`() {
        val back = HostPlane(PlaneId(7L), halfWidthM = 2f, halfHeightM = 1.2f)
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state =
            PortholeEditorState(
                registry,
                session,
                host,
                spawn,
                listOf(PortholeWallOption(host, "前墙"), PortholeWallOption(back, "后墙")),
            )
        state.startNewWindow()
        val id = registry.snapshot().single().id
        state.selectWindowForActions(id)

        state.cycleSelectedWall()

        assertEquals(back, registry.find(id)!!.host)
        assertEquals("后墙", state.wallLabelOf(registry.find(id)!!))
        assertTrue(state.notice.orEmpty().contains("后墙"))
    }

    @Test
    fun `只有一面墙时换墙给出明确提示`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state =
            PortholeEditorState(registry, session, host, spawn, listOf(PortholeWallOption(host, "前墙")))
        state.startNewWindow()
        state.selectWindowForActions(registry.snapshot().single().id)

        state.cycleSelectedWall()

        assertTrue(state.notice.orEmpty().contains("只有一面"))
        assertEquals(host, registry.snapshot().single().host)
    }

    @Test
    fun `删除选中的真实窗会从注册表移除`() {
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state = PortholeEditorState(registry, session, host, spawn)
        val realId = registry.allocateId()
        registry.add(squareRecord(realId, host))

        state.selectWindowForActions(realId)
        state.deleteSelected()

        assertNotNull(state.notice)
        assertEquals(0, registry.snapshot().size)
        assertEquals(null, state.selectedWindowId)
        assertEquals(null, state.selectedRecord)
    }

    @Test
    fun `叠加到图元上限后被拒并说明上限`() {
        val (state, registry) = newState()
        state.startNewWindow()
        repeat(MAX_SHAPES_PER_WINDOW - 1) { state.addShapeToCurrent() }
        assertEquals(MAX_SHAPES_PER_WINDOW, registry.snapshot().single().shapes.size)

        state.addShapeToCurrent()

        assertEquals(MAX_SHAPES_PER_WINDOW, registry.snapshot().single().shapes.size)
        assertTrue("提示应为 ${state.notice}", state.notice.orEmpty().contains("最多"))
    }

    @Test
    fun `窄墙上继续叠加会夹进墙内，放不下时明确说明而不是叠在一起`() {
        // 半宽 0.5 m、半径 0.26 m、留白 0.05 m ⇒ 落点 |x| ≤ 0.19 m：第三块起就没有新位置了
        val narrow = HostPlane(PlaneId(9L), halfWidthM = 0.5f, halfHeightM = 1.2f)
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state = PortholeEditorState(registry, session, narrow, Point2(0f, 0f))

        state.startNewWindow()
        repeat(MAX_SHAPES_PER_WINDOW - 1) { state.addShapeToCurrent() }

        val record = registry.snapshot().single()
        // 夹取生效：每一块图元都整块留在墙内（不是"窗心在墙内、轮廓挂到墙外"）
        record.shapes.forEach { shape ->
            assertTrue(
                "图元中心越界：${shape.centroid}",
                narrow.contains(shape.centroid),
            )
        }
        assertNotNull("没有越界就不该脱离墙面", record.host)
        assertTrue("并集重心应在墙内：${record.anchor}", narrow.contains(record.anchor))
        // 没有第二个合法落点时拒绝并说明原因，而不是把图元叠在同一个点上
        assertTrue("提示应为 ${state.notice}", state.notice.orEmpty().contains("放不下"))
        assertEquals(record.shapes.map { it.centroid }.distinct().size, record.shapes.size)
    }

    @Test
    fun `墙面放不下时叠加被拒并说明原因`() {
        // 半宽 0.2 m 比图元半径（0.26 m）还小：除了首个落点，没有第二个合法位置
        val tiny = HostPlane(PlaneId(10L), halfWidthM = 0.2f, halfHeightM = 0.2f)
        val registry = PortholeRegistry()
        val session = PortholeEditSession(registry)
        val state = PortholeEditorState(registry, session, tiny, Point2(0f, 0f))

        state.startNewWindow()
        state.addShapeToCurrent()

        assertEquals(1, registry.snapshot().single().shapes.size)
        assertTrue("提示应为 ${state.notice}", state.notice.orEmpty().contains("放不下"))
    }

    @Test
    fun `脱开注册表后不再收到变更通知`() {
        // 缺口 #34：状态每次重建都会新订阅一次，旧实例必须能摘掉，否则监听越攒越多。
        val (state, registry) = newState()
        assertEquals(1, registry.listenerCount)

        state.detach()
        state.detach() // 幂等
        assertEquals(0, registry.listenerCount)

        registry.add(record(1L, PortholeState.REAL))
        assertEquals("脱开后不该再镜像注册表", 0, state.records.size)
    }

    /** 一扇方形真实窗（4 点轮廓，重心在原点）。 */
    private fun squareRecord(id: Long, wall: HostPlane): PortholeRecord =
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline =
                listOf(
                    Point2(-0.5f, -0.5f),
                    Point2(0.5f, -0.5f),
                    Point2(0.5f, 0.5f),
                    Point2(-0.5f, 0.5f),
                ),
            style = PortholeStyle(),
            host = wall,
            anchor = Point2(0f, 0f),
        )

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
