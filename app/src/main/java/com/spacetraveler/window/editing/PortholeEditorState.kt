package com.spacetraveler.window.editing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.MAX_SHAPES_PER_WINDOW
import com.spacetraveler.window.model.MAX_SHAPE_RADIUS_M
import com.spacetraveler.window.model.MIN_SHAPE_RADIUS_M
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.model.maxShapeRadiusM
import com.spacetraveler.window.session.AddShapeResult
import com.spacetraveler.window.session.ConfirmResult
import com.spacetraveler.window.session.MergePlanner
import com.spacetraveler.window.session.MergeRefusal
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.session.PortholeWallOption
import com.spacetraveler.window.session.WindowAttachResult
import com.spacetraveler.window.session.WindowMoveResult
import com.spacetraveler.window.session.clampIntoWall
import com.spacetraveler.window.session.nextWallOption
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.session.stackedShapeCenterM
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.MAX_SIDE_COUNT
import com.spacetraveler.window.shape.MIN_SIDE_COUNT
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * 设置平板的状态与动作（Compose 侧）。
 *
 * ## 边界
 *
 * - 只做「把按钮变成 [PortholeEditSession] 调用」，以及把结果翻译成一句人话；
 * - 几何、状态迁移、融合规则全部在 `window/session`，这里**不重复实现**，
 *   否则同一套规则会出现两处，改一处另一处就错；
 * - 不碰 SDK（本文件只用 Compose runtime 的状态容器），所以能脱离模拟器理解行为。
 *
 * ## 为什么记录列表要在本地存一份
 *
 * `PortholeRegistry` 用回调通知变更，而 Compose 只认识 `State<T>`。
 * 这里订阅一次注册表，把不可变快照转成 `State`，面板读它就自动重组。
 * 注册表仍是**唯一写者**，这里只读。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param session 编辑会话（所有编辑动作都经过它）
 * @param spawnHost 新建舷窗默认吸附的墙面；房间没有可用墙时为 null（悬浮）
 * @param spawnCenterM 新建图元的默认落点（墙面平面坐标，米）
 * @param walls 当前房间全部可承载面（换墙按这个顺序轮换）；空 = 还没扫到墙
 */
class PortholeEditorState(
    private val registry: PortholeRegistry,
    private val session: PortholeEditSession,
    private val spawnHost: HostPlane?,
    private val spawnCenterM: Point2,
    walls: List<PortholeWallOption> = emptyList(),
) {
    var walls: List<PortholeWallOption> by mutableStateOf(walls)
        internal set


    /** 全部舷窗的快照（注册表每次变更后更新）。面板据此显示列表与当前状态。 */
    var records: List<PortholeRecord> by mutableStateOf(registry.snapshot())
        private set

    /**
     * 当前正在编辑的舷窗 id。
     *
     * 必须镜像 [PortholeEditSession.editingId]：会话自己不会发出变更通知，
     * 所以这里在每个动作后同步一次。**不要在别处改会话的编辑指向**，
     * 否则镜像会过期（面板显示"在编辑一扇已经不存在的窗"）。
     */
    var editingId: Long? by mutableStateOf(session.editingId)
        private set

    /** 被选中用于「复制」的真实舷窗 id（`null` = 没选）。 */
    var selectedRealId: Long? by mutableStateOf(null)
        private set

    /**
     * 被选中用于「移动 / 换墙 / 删除」的舷窗 id（**任意状态**，真实窗也算）。
     *
     * ## 为什么不复用 [selectedRealId]
     *
     * 那个是"复制源"，只认真实窗；移动 / 换墙 / 删除对虚拟窗同样成立，
     * 两条语义共用一个字段会让"复制源"在选中虚拟窗时被清掉，玩家看起来像丢了选择。
     * 这里单独一份，只在「全部舷窗」列表里由点击写入。
     */
    var selectedWindowId: Long? by mutableStateOf(null)
        private set

    /** 面板最下方的一行反馈（成功/失败原因）。动作发生后才更新，不会自己消失。 */
    var notice: String? by mutableStateOf(null)
        private set

    /**
     * 「撤销」按钮是否可点。
     *
     * 历史栈本身不是 Compose 状态，所以这里镜像一份；由 `session.history.onChanged`
     * 在每次入栈 / 撤销 / 重做后刷新，页面不必自己算。
     */
    var canUndo: Boolean by mutableStateOf(session.canUndo)
        private set

    /** 「重做」按钮是否可点（同上，由历史回调刷新）。 */
    var canRedo: Boolean by mutableStateOf(session.canRedo)
        private set

    /** 下一次「新建 / 叠加」用的多边形边数（3–8）。 */
    var polygonSideCount: Int by mutableIntStateOf(DEFAULT_POLYGON_SIDE_COUNT)

    private var requestedRadiusM by mutableFloatStateOf(DEFAULT_SHAPE_RADIUS_M)

    /** 切换图元时让预览、落点和实际创建使用同一个有效半径（米）。 */
    var shapeRadiusM: Float
        get() = requestedRadiusM.coerceIn(MIN_SHAPE_RADIUS_M, maxShapeRadiusM(polygonSideCount))
        set(value) { requestedRadiusM = value }

    /** 正方形在滑块与概览中显示边长，其他形状沿用半径（米）。 */
    val displayedSizeM: Float
        get() = if (polygonSideCount == 4) shapeRadiusM * sqrt(2f) else shapeRadiusM

    /** 标点页与图元页共用滑块输入，但标点凸包不享受正方形的尺寸上限。 */
    val pointRadiusM: Float
        get() = shapeRadiusM.coerceAtMost(MAX_SHAPE_RADIUS_M)

    /** 多边形的绕心旋转角（度）。圆不受它影响。 */
    var rotationDeg: Float by mutableFloatStateOf(0f)

    /**
     * 注册表监听（缺口 #34：注册与摘除必须成对）。
     *
     * 为什么单独存一份引用：`removeListener` 按**引用相等**摘除，匿名 lambda 摘不掉。
     * 本状态在每次房间重扫 / 画质切换时都会被重建（组合根 `sync()` 造新的 `PortholeEditorState`），
     * 不摘旧监听就会留下一串闭包，且它们都握着旧面板的 `State`。
     */
    private val registryListener: (List<PortholeRecord>) -> Unit = { snapshot ->
        records = snapshot
        // 编辑中的窗被删掉（取消保存 / 被融合吃掉）后，指向必须一起清掉
        if (editingId != null && snapshot.none { it.id == editingId }) {
            editingId = null
        }
        if (selectedRealId != null && snapshot.none { it.id == selectedRealId }) {
            selectedRealId = null
        }
        // 被删掉的窗不能继续当"移动 / 删除"的目标：否则下一次点按钮会操作一个不存在的 id
        if (selectedWindowId != null && snapshot.none { it.id == selectedWindowId }) {
            selectedWindowId = null
        }
    }

    init {
        registry.addListener(registryListener)
        // 历史栈不是 State：每次入栈 / 撤销 / 重做后把两个可用性标志刷成最新值
        session.history.onChanged = {
            canUndo = session.canUndo
            canRedo = session.canRedo
        }
    }

    /**
     * 摘掉注册表监听（宿主动重建 / 拆舞台时调用）。幂等。
     *
     * 与 [init] 里的 `addListener` 成对：不调用就会让旧面板继续收快照并持有已拆场景的 `State`。
     */
    fun detach() {
        registry.removeListener(registryListener)
    }


    /** 当前编辑中的舷窗记录。 */
    val currentRecord: PortholeRecord?
        get() = editingId?.let { id -> records.firstOrNull { it.id == id } }

    /**
     * 把会话的编辑指向同步到界面镜像。
     *
     * 正常动作都会自己同步；只有「撤销 / 重做」这类由 `PortholeEditSession` 直接改指向的路径
     * 需要调用方补一次（会话不会发变更通知）。
     */
    fun syncEditingIdFromSession() {
        editingId = session.editingId
    }

    /** 当前编辑中的窗是否还能改形状（只有 `EDITING` 才行）。 */
    val canEditShape: Boolean
        get() = currentRecord?.state == PortholeState.EDITING

    /** 全部真实舷窗（可被选中复制，也是融合必需的成员）。 */
    val realRecords: List<PortholeRecord>
        get() = records.filter { it.state == PortholeState.REAL }

    /** 当前样式：编辑中的窗取它自己的样式，否则取默认值（新窗用）。 */
    private var draftStyle by mutableStateOf(PortholeStyle())
    val currentStyle: PortholeStyle
        get() = currentRecord?.style ?: draftStyle

    /** 当前处于哪一档状态，给面板显示用。 */
    val currentStateLabel: String
        get() =
            when (currentRecord?.state) {
                PortholeState.EDITING -> "编辑中"
                PortholeState.CONFIRMED -> "图形已确定"
                PortholeState.REAL -> "真实窗"
                null -> "无"
            }

    /**
     * 当前编辑窗画出来的轮廓（米，以原点附近为中心）；没有当前窗时给"下一块图元"的预览。
     *
     * 两种情况下预览都不该是空白：刚进应用时玩家要先看到"默认会加什么形状"，
     * 编辑中时看到"现在这扇窗长什么样"。
     */
    val previewOutline: List<Point2>
        get() =
            currentRecord?.let { regionOutline(it) }.orEmpty()
                .ifEmpty { nextShapeOutline() }

    /**
     * 现在点「融合保存」会失败的原因；可以融合时为 null。
     *
     * 用 `planMerge()` 而不是自己重写判定：融合条件有五六条（状态、吸附、同平面、
     * 连通、有真实窗），在这里复制一份必然与 `MergePlanner` 漂移。
     */
    val mergeBlocker: String?
        get() {
            if (currentRecord == null) return "先在「全部舷窗」里选一扇虚拟窗"
            val reason = session.mergeRefusal() ?: return null
            return describeMergeFailure(reason)
        }

    /**
     * 下一次「新建 / 叠加」会用到的图元轮廓（原点为中心，米）。
     *
     * 只用于预览：真正建窗时用的是 [buildPolygonOrCircle]（带墙面落点与错开量）。
     */
    fun nextShapeOutline(): List<Point2> =
        buildShape(
                sideCount = polygonSideCount,
                center = Point2(0f, 0f),
                radiusM = shapeRadiusM,
                rotationRad = rotationRadians(),
            )
            .outlinePolygon()

    // ────────────────────────── 加图元 ──────────────────────────

    /** 「新建一扇」：先结束上一扇的编辑，再以当前参数建一扇新的虚拟舷窗。 */
    fun startNewWindow() = startShape(buildPolygonOrCircle(spawnCenterM))

    fun startPointWindow(hull: com.spacetraveler.window.shape.HullShape) {
        val radius = hull.points.maxOf { it.distanceTo(hull.centroid) }
        val scaled = hull.scaled(pointRadiusM / radius)
        startShape(scaled.translated(spawnCenterM - scaled.centroid))
    }

    private fun startShape(shape: Shape2D) {
        session.endEditing()
        editingId = session.editingId
        notice = null
        addShape(shape, "新建了一扇虚拟舷窗")
    }

    /**
     * 「叠加一块」：往当前编辑中的窗里再叠一个图元（并集由几何层算）。
     *
     * 落点由 [stackedShapeCenterM] 决定：沿 `x` 错开后**夹进墙面**，
     * 所以叠到上限也不会把窗推出墙（缺口 #31）。数量上限在会话里判，
     * 这里只负责把"放不下 / 到上限"翻成一句人话。
     */
    fun addShapeToCurrent() {
        val record = currentRecord
        when {
            record == null -> startNewWindow()
            record.state != PortholeState.EDITING ->
                notice = "这扇窗已图形确定，先点「取消确定」或「另建一扇」"
            else -> {
                val center =
                    stackedShapeCenterM(
                        existingShapes = record.shapes,
                        base = if (record.host?.spatialFrame != null) record.shapes.firstOrNull()?.centroid ?: record.anchor else spawnCenterM,
                        // 落点按外接半径计算，正方形显示的边长不参与夹取。
                        enclosingRadiusM = shapeRadiusM,
                        // 悬浮窗（host == null）没有墙可判，落点不做夹取
                        host = record.host ?: spawnHost,
                    )
                if (center == null) {
                    notice = "墙面已经放不下更多图元了：先删一块，或把窗往墙内挪一点"
                    return
                }
                addShape(buildPolygonOrCircle(center), "叠加了一个图元")
            }
        }
    }

    /** 删除当前窗最后一个图元。图元删光时窗会整扇隐藏（注册表里记录还在）。 */
    fun removeLastShape() {
        val record = currentRecord ?: run {
            notice = "当前没有编辑中的虚拟舷窗"
            return
        }
        if (record.state != PortholeState.EDITING) {
            notice = "只有编辑中的窗能删图元"
            return
        }
        if (record.shapes.isEmpty()) {
            notice = "已经没有图元了"
            return
        }
        if (record.shapes.size == 1 && record.host?.spatialFrame != null) {
            discard()
            return
        }
        session.removeShape(record.shapes.lastIndex)
        notice = "删掉了一个图元"
    }

    // ────────────────────────── 状态迁移 ──────────────────────────

    /** 最早创建且仍在编辑平面上的虚拟窗。 */
    val planeLeader get() = records.filter { it.isVirtual && it.host?.spatialFrame != null }.minByOrNull { it.id }

    fun finish() {
        val count = session.finishPlane()
        editingId = session.editingId
        notice = if (count > 0) "已完成 · 生成 $count 扇真实舷窗" else "无法完成，请检查图元或简化轮廓"
    }

    fun joinPlane() {
        val id = selectedWindowId ?: return
        val host = planeLeader?.host ?: return
        notice = when (session.attachWindowTo(id, host, Point2(0f,0f))) {
            WindowAttachResult.ATTACHED -> "已加入编辑平面，抓玻璃可微调位置"
            else -> "未能加入编辑平面，请重新选择舷窗和落点"
        }
    }

    fun confirm() {
        notice = describeConfirm(session.confirm())
    }

    /** 「取消确定」：回到编辑态。 */
    fun unconfirm() {
        notice = if (session.unconfirm()) "已回到编辑态" else "当前没有已确定的虚拟舷窗"
    }

    /** 「取消保存」：虚拟窗直接消失。 */
    fun discard() {
        notice = if (session.discard()) "已取消保存，这扇虚拟舷窗已删除" else "真实舷窗不能这样删除"
    }

    /** 「融合保存」：把同平面上重叠的一组窗并成一扇真实窗。 */
    fun merge() {
        val plan = session.merge()
        if (plan == null) {
            notice = describeMergeFailure(
                session.mergeRefusal() ?: MergeRefusal.NOT_CONNECTED,
            )
            return
        }
        editingId = session.editingId
        notice = "融合完成：新的真实舷窗 #${plan.mergedRecord.id}"
    }

    // ────────────────────────── 撤销 / 重做 ──────────────────────────

    /**
     * 「撤销」：回退一步编辑（融合 / 删除 / 移动 / 加图元都能退）。
     *
     * 没有可撤销的步骤时只更新反馈，不改任何状态。
     */
    fun undo() {
        if (!session.undo()) {
            notice = "没有可撤销的编辑"
            return
        }
        editingId = session.editingId
        notice = "已撤销一步（还可撤销 ${session.history.undoDepth} 步）"
    }

    /** 「重做」：把刚撤销的那一步再做回来。 */
    fun redo() {
        if (!session.redo()) {
            notice = "没有可重做的编辑"
            return
        }
        editingId = session.editingId
        notice = "已重做一步（还可重做 ${session.history.redoDepth} 步）"
    }

    // ────────────────────────── 复制真实窗 ──────────────────────────

    /**
     * 从「全部舷窗」列表里选中一扇继续编辑。
     *
     * 真实舷窗不能改形状，选中它只会得到一句说明 —— 列表里也要能看到这条反馈，
     * 否则玩家会以为点错了（点了没反应）。
     *
     * @param id 要选中的舷窗 id
     */
    fun focusRecord(id: Long) {
        if (session.focus(id)) {
            editingId = session.editingId
            notice = "已选中 #$id，可以继续编辑"
            return
        }
        notice =
            when {
                records.none { it.id == id } -> "舷窗 #$id 已不存在"
                else -> "#$id 是真实舷窗，只能复制、不能再改形状"
            }
    }

    /** 选中一扇真实舷窗（供复制）。 */
    fun selectReal(id: Long?) {
        selectedRealId = id
    }

    /** 「复制选中的真实窗」：复制成虚拟窗并进入编辑（非凸轮廓会被简化成凸包）。 */
    fun copySelectedReal() {
        val id = selectedRealId ?: run {
            notice = "先在下面选一扇真实舷窗"
            return
        }
        val result = session.copyToVirtual(id)
        if (result == null) {
            notice = "复制失败：这扇窗不是真实舷窗或已不存在"
            return
        }
        editingId = session.editingId
        notice =
            if (result.wasSimplified) {
                "已复制为虚拟舷窗 #${result.newId}，原轮廓非凸，形状已简化为凸包"
            } else {
                "已复制为虚拟舷窗 #${result.newId}"
            }
    }

    // ────────────────────────── 移动 / 换墙 / 删除 ──────────────────────────

    /** 当前被选中做"移动 / 换墙 / 删除"的那扇窗；没有选中时为 null。 */
    val selectedRecord: PortholeRecord?
        get() = selectedWindowId?.let { id -> records.firstOrNull { it.id == id } }

    /**
     * 在「全部舷窗」里选中一扇窗作为动作目标。
     *
     * 只改指向，不动几何与状态；虚拟窗同时成为编辑对象（行为与以前点行一致）。
     *
     * @param id 舷窗 id
     */
    fun selectWindowForActions(id: Long) {
        selectedWindowId = id
        notice = null
    }

    /**
     * 沿墙面平移选中的窗（米）。
     *
     * 三条结果各一句人话：移动成功 / 走出墙面已脱离 / 窗不存在。
     * 步长由调用方给（面板按钮用 [PORTHOLE_MOVE_STEP_M]），这里不自己决定方向。
     *
     * @param deltaXM 沿墙面 `x`（右）的位移（米）
     * @param deltaYM 沿墙面 `y`（上）的位移（米）
     */
    fun moveSelected(deltaXM: Float, deltaYM: Float) {
        val id = selectedWindowId
        if (id == null) {
            notice = "先在列表里选一扇舷窗，再点移动"
            return
        }
        when (session.moveWindow(id, Point2(deltaXM, deltaYM))) {
            WindowMoveResult.MOVED ->
                notice = "舷窗 #$id 已移动（${formatCentimeters(deltaXM)}, ${formatCentimeters(deltaYM)}）"
            WindowMoveResult.DETACHED_OUT_OF_WALL ->
                notice = "舷窗 #$id 重心出了墙面，已脱离墙面（窗外改为显示玻璃）"
            WindowMoveResult.OVERLAPS_PORTHOLE ->
                notice = "移动失败：这扇真实舷窗会压到墙上的另一扇真实舷窗"
            WindowMoveResult.NOT_FOUND -> {
                selectedWindowId = null
                notice = "舷窗 #$id 已不存在"
            }
        }
    }

    /**
     * 把选中的窗换到**下一面**可承载面（顺序由组合根给定，到末尾回绕）。
     *
     * 落点尽量保持原来的相对位置：只在"重心会出墙"时把它夹进墙内（留 5 cm 边距）。
     * 这样换墙不会把窗甩到墙角，也不会因为重心出墙而立刻变成悬浮。
     */
    fun cycleSelectedWall() {
        val id = selectedWindowId
        if (id == null) {
            notice = "先在列表里选一扇舷窗，再点换墙"
            return
        }
        val record = records.firstOrNull { it.id == id }
        if (record == null) {
            selectedWindowId = null
            notice = "舷窗 #$id 已不存在"
            return
        }
        if (walls.isEmpty()) {
            notice = "还没扫到可承载的墙，等房间就绪再试"
            return
        }
        val target = nextWallOption(walls, record.host?.planeId) ?: return
        if (walls.size == 1 && record.host?.planeId == target.planeId) {
            notice = "房间里只有一面可承载的墙，没有别的墙可换"
            return
        }
        val anchor = clampIntoWall(record.anchor, target.host, WALL_ANCHOR_MARGIN_M)
        when (session.attachWindowTo(id, target.host, anchor)) {
            WindowAttachResult.ATTACHED -> notice = "舷窗 #$id 已换到${target.label}"
            WindowAttachResult.OUT_OF_WALL -> notice = "换墙失败：落点不在${target.label}的墙面范围内"
            WindowAttachResult.OVERLAPS_PORTHOLE ->
                notice = "换墙失败：${target.label}上已经有一扇真实舷窗，真实窗不能叠放"
            WindowAttachResult.NOT_FOUND -> {
                selectedWindowId = null
                notice = "舷窗 #$id 已不存在"
            }
        }
    }

    /**
     * 删除选中的窗（**真实窗也可以**）。
     *
     * 这是玩家撤掉墙上那扇窗的出口；与「取消保存」不同，后者只删虚拟草稿。
     */
    fun deleteSelected() {
        val id = selectedWindowId
        if (id == null) {
            notice = "先在列表里选一扇舷窗，再点删除"
            return
        }
        if (session.deleteWindow(id)) {
            selectedWindowId = null
            notice = "舷窗 #$id 已删除"
        } else {
            selectedWindowId = null
            notice = "舷窗 #$id 已不存在"
        }
    }

    /**
     * 一扇窗所在墙面的方位名（给列表与动作按钮用）。
     *
     * 不在 [walls] 里时退回平面 id：那说明这扇窗来自另一次房间扫描，
     * 玩家看到的应该是"某个具体平面"，而不是被含糊地说成"已吸附"。
     *
     * @param record 舷窗
     */
    fun wallLabelOf(record: PortholeRecord): String {
        val host = record.host ?: return "悬浮"
        if (host.spatialFrame != null) return if (host == planeLeader?.host) "编辑平面" else "空间舷窗"
        return walls.firstOrNull { it.planeId == host.planeId }?.label ?: "平面 ${host.planeId.value}"
    }

    // ────────────────────────── 样式 ──────────────────────────

    /** 换边框粗细（只影响当前窗；没有当前窗时只改"新窗默认值"的显示）。 */
    fun setThickness(thickness: FrameThickness) {
        applyStyle(currentStyle.copy(thickness = thickness))
    }

    fun setProfile(profile: com.spacetraveler.window.model.FrameProfile) {
        applyStyle(currentStyle.copy(profile = profile))
    }

    fun exitWorkshop() {
        session.discardVirtualWindows()
        editingId = null
        selectedWindowId = null
        selectedRealId = null
        notice = null
    }

    /** 换边框颜色。 */
    fun setColor(color: FrameColor) {
        applyStyle(currentStyle.copy(color = color))
    }

    // ────────────────────────── 内部 ──────────────────────────

    private fun applyStyle(style: PortholeStyle) {
        val record = currentRecord
        if (record == null) {
            draftStyle = style
            notice = "当前没有选中的舷窗，样式会应用到下一扇新建的窗"
            return
        }
        session.setStyle(record.id, style)
        notice = "边框已改为 ${style.profile.label} / ${style.thickness.bandWidthM * 100f} cm / ${style.color.label()}"
    }

    /** 按当前参数造一个图元：`polygonSideCount == 0` 时造圆。落点由调用方给。 */
    private fun buildPolygonOrCircle(center: Point2) = buildShape(
        sideCount = polygonSideCount,
        center = center,
        radiusM = shapeRadiusM,
        rotationRad = rotationRadians(),
    )

    /** 面板上的旋转角是度，几何层要弧度：换算只在这里做一次，避免两处各写一遍。 */
    private fun rotationRadians(): Float = rotationDeg * PI.toFloat() / 180f

    /** 把图元加进编辑中的窗；没有编辑中的窗就新建一扇。 */
    private fun addShape(shape: Shape2D, message: String) {
        if (currentRecord == null) {
            session.beginVirtual(shape, currentStyle, spawnHost)
            editingId = session.editingId
            notice = message
            return
        }
        notice =
            when (session.addShape(shape)) {
                AddShapeResult.ADDED -> message
                AddShapeResult.NOT_EDITING -> "这扇窗已图形确定，先点「取消确定」或「另建一扇」"
                AddShapeResult.SHAPES_LIMIT_REACHED ->
                    "一扇窗最多 $MAX_SHAPES_PER_WINDOW 块图元：先删掉一块，或另建一扇"
            }
        editingId = session.editingId
    }
}

/**
 * 按参数造图元。
 *
 * @param sideCount 正多边形边数；传 0 表示造圆（`EllipseShape` 两焦点重合）
 * @param center 图元中心（墙面平面坐标，米）
 * @param radiusM 外接圆半径 / 圆半径（米）
 * @param rotationRad 绕心旋转角（弧度），只对正多边形有意义
 */
internal fun buildShape(
    sideCount: Int,
    center: Point2,
    radiusM: Float,
    rotationRad: Float,
): Shape2D {
    if (sideCount <= 0) return EllipseShape.circle(center, radiusM)
    return RegularPolygonShape(
        sideCount = sideCount.coerceIn(MIN_SIDE_COUNT, MAX_SIDE_COUNT),
        center = center,
        circumradiusM = radiusM,
        rotationRad = rotationRad,
    )
}

/** 「图形确定」的结果翻译成一句给玩家看的话。 */
internal fun describeConfirm(result: ConfirmResult): String =
    when (result) {
        ConfirmResult.CONFIRMED -> "图形已确定，可以融合保存了"
        ConfirmResult.NOT_EDITING -> "当前没有编辑中的虚拟舷窗"
        ConfirmResult.EMPTY -> "还没有图元，先加一块"
        ConfirmResult.NOT_CONNECTED -> "图形必须连成一片：让几个图元互相重叠"
    }

/**
 * 融合被拒时告诉玩家缺什么。
 *
 * 直接翻译 `MergeRefusal`（判定在 `MergePlanner`），**不在这里重复规则**；
 * 旧的 `(trigger, all)` 重载只是为了少改调用点，内部同样走规划器。
 */
internal fun describeMergeFailure(reason: MergeRefusal): String =
    when (reason) {
        MergeRefusal.TRIGGER_MISSING -> "当前没有编辑中的虚拟舷窗"
        MergeRefusal.TRIGGER_NOT_CONFIRMED -> "先点「图形确定」再融合"
        MergeRefusal.TRIGGER_IS_REAL -> "真实舷窗不能再融合，只能复制"
        MergeRefusal.TRIGGER_FLOATING -> "这扇窗没有吸附在墙上，不能融合"
        MergeRefusal.NO_REAL_MEMBER -> "融合需要至少一扇真实舷窗与它重叠"
        MergeRefusal.NOT_CONNECTED -> "融合失败：图形不连通或数据异常（详见日志）"
        MergeRefusal.CENTROID_OUT_OF_WALL ->
            "融合后重心会出墙：先把这扇窗往墙内挪一点，再融合"
    }

/**
 * 只读版本：给已有断言 / 面板用的 `(触发窗, 全部窗)` 形态。
 *
 * @param trigger 触发者；null 表示没有编辑中的窗
 * @param all 当前全部舷窗
 */
internal fun describeMergeFailure(trigger: PortholeRecord?, all: List<PortholeRecord>): String =
    describeMergeFailure(MergePlanner.refusal(all, trigger?.id) ?: MergeRefusal.NOT_CONNECTED)

/** 新建图元的默认边数：六边形（墙面比例最自然的一档）。 */
private const val DEFAULT_POLYGON_SIDE_COUNT = 6

/**
 * 新建图元的默认半径（米）。
 *
 * 0.26 m：直径 0.52 m，与旧矩形窗（1.2 × 0.8 m）叠起来能形成可辨的"窗中窗"，
 * 又不会大到一出框就压到墙外。
 */
private const val DEFAULT_SHAPE_RADIUS_M = 0.26f

/**
 * 面板「移动」按钮的步长（米）。
 *
 * 5 cm：与边框最细档（4 cm）同量级，按一下能看出窗动了、又不会一下跨过半扇窗；
 * 也是墙面留白（5 cm）的同一档，手感一致。
 */
const val PORTHOLE_MOVE_STEP_M = 0.05f

/**
 * 换墙时重心距墙边的最小留白（米）。
 *
 * 5 cm：比房间扫描的厘米级抖动大，避免刚换完墙就被 D10 判成"重心出墙"。
 * 窗的**轮廓**仍可能超出墙边（D10 只看重心），那是既有规则，不在这里夹。
 */
private const val WALL_ANCHOR_MARGIN_M = 0.05f
