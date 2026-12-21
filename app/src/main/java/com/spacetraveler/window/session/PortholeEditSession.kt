package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.WallSnap
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.MAX_SHAPES_PER_WINDOW
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.model.clampedToSizeRange
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.Shape2D
import com.spacetraveler.window.shape.polygonArea

/**
 * "图形确定"的结果。
 *
 * 用枚举而不是布尔：平板要把失败原因写成一句人话（"图形必须连成一片"等），
 * 布尔会逼调用方自己去猜。
 */
enum class ConfirmResult {
    /** 已确定为虚拟舷窗（仍可取消确定回到编辑）。 */
    CONFIRMED,

    /** 当前没有正在编辑的虚拟舷窗。 */
    NOT_EDITING,

    /** 一个图元都没有。 */
    EMPTY,

    /** 并集不连通：窗面与边框只能按一片区域生成，必须先让图形互相重叠。 */
    NOT_CONNECTED,
}

/**
 * 往当前虚拟舷窗里叠一块图元的结果。
 *
 * 用枚举而不是布尔：平板要把"加上了 / 已到上限 / 状态不对"分别说清楚。
 * 布尔会逼调用方自己去看 `notice` 猜原因，也没法在调试回执里区分。
 */
enum class AddShapeResult {
    /** 已加进当前编辑中的舷窗。 */
    ADDED,

    /** 当前没有编辑中的舷窗，或那扇窗已「图形确定」（要先取消确定）。 */
    NOT_EDITING,

    /** 这扇窗的图元数已到 [MAX_SHAPES_PER_WINDOW]（缺口 #31 的数量上限）。 */
    SHAPES_LIMIT_REACHED,
}

/**
 * 复制真实舷窗的结果。
 *
 * @param newId 新虚拟舷窗的 id
 * @param wasSimplified 原轮廓非凸，复制时退化成了它的凸包（见 ADR-0006 D3 的后果）
 */
data class VirtualCopyResult(
    val newId: Long,
    val wasSimplified: Boolean,
)

/**
 * 平移一扇舷窗的结果（`moveWindow`）。
 *
 * 用枚举而不是布尔：平板要把"移动成功"与"走出墙面、已经脱离"分别说清楚，
 * 布尔会逼调用方去对比移动前后的 `host`，那等于把同一条规则实现两遍。
 */
enum class WindowMoveResult {
    /** 已在同一面墙上移动（或原本就悬浮、移动后仍悬浮）。 */
    MOVED,

    /** 移动后重心出了墙面：`host` 已清空，窗变悬浮（ADR-0006 D10）。 */
    DETACHED_OUT_OF_WALL,

    /**
     * 真实舷窗会与另一扇真实窗重叠（同墙）。
     *
     * 虚拟窗的重叠允许（融合前提），所以这条只可能出现在真实窗的移动上。
     */
    OVERLAPS_PORTHOLE,

    /** 没有这个 id。 */
    NOT_FOUND,
}

/**
 * 把一扇舷窗搬到另一面墙的结果（`attachWindowTo`）。
 */
enum class WindowAttachResult {
    /** 已吸附到目标墙的指定重心。 */
    ATTACHED,

    /** 没有这个 id。 */
    NOT_FOUND,

    /** 目标重心不在目标墙的矩形内 —— 调用方应先把落点夹进墙里再重试。 */
    OUT_OF_WALL,

    /** 目标位置会与这面墙上的另一扇真实舷窗重叠（真实窗有体积）。 */
    OVERLAPS_PORTHOLE,
}

/**
 * 一次舷窗编辑会话：把"玩家的编辑动作"翻译成注册表里的状态变更。
 *
 * ## 职责边界
 *
 * - 只管**逻辑状态**（图元、状态、样式、吸附），不碰 SDK、不建 mesh、不做手势；
 * - 所有写入都经过 [PortholeRegistry]（单一所有者）；
 * - 几何计算一律复用 `window.shape`，这里只做状态迁移与规则校验。
 *
 * ## 坐标
 *
 * 图元与轮廓的坐标都是**墙面平面坐标**（原点在墙面中心、`x` 右、`y` 上，米）。
 * 把舷窗搬到另一面墙时，调用方要用 [translate] 把几何整体挪到新位置
 * （适配层算出"目标点 − 当前重心"的位移）。
 */
class PortholeEditSession(private val registry: PortholeRegistry) {

    /** 当前正在编辑的虚拟舷窗 id；没有编辑时为 null。 */
    // Installed by the spatial host. Keep legacy/demo sessions wall-based.
    var workspaceOrigin: (() -> PlaneFrame)? = null
    var viewerEye: () -> Vec3 = { Vec3.ZERO }
    // Missing walls remain valid only for already mounted windows and undo. New snaps
    // and the wall picker always use the current scan, never the retained frames.
    private val known = linkedMapOf<PlaneId, HostSurface>()
    val framesByPlane = linkedMapOf<PlaneId, PlaneFrame>()
    val knownSurfaces get() = known.values.toList()
    var walls: List<HostSurface> = emptyList()
        set(value) {
            val mounted = registry.snapshot().filter { it.isAttachedToWall && !it.isVirtual }
                .mapNotNullTo(mutableSetOf()) { it.host?.planeId }
            field = value.map { surface ->
                if (surface.planeId in mounted) surface.inMountedFrame(framesByPlane[surface.planeId]) else surface
            }
            // 过期面只为原窗和撤销保留定位。不能把旧网格继续暴露给新吸附。
            val live = field.mapTo(mutableSetOf()) { it.planeId }
            for ((id, surface) in known) if (id !in live && (surface.patches.isNotEmpty() || surface.supportPoints.isNotEmpty())) {
                known[id] = surface.copy(patches = emptyList(), supportPoints = emptyList())
            }
            for (surface in field) {
                known[surface.planeId] = surface
                framesByPlane[surface.planeId] = surface.frame
            }
        }

    // 原墙暂时没扫到时，正前方的窗只用于等待手动摆放。玩家未挪动就退出，
    // 保留原墙记录，下次既能找回原墙，也能按新的头显方向重新生成等待位置。
    private val awaitingPlacement = mutableMapOf<Long, Pair<PortholeRecord, PortholeRecord>>()

    internal fun restoreLayout(
        snapshot: PortholeSnapshot, eye: Vec3, forward: Vec3, verifiedEmulatorRoom: Boolean = false,
    ): List<PortholeRecord> {
        awaitingPlacement.clear()
        val saved = if (verifiedEmulatorRoom) {
            val recovery = recoverMountedWalls(snapshot.records, walls)
            walls = recovery.surfaces
            recovery.records
        } else snapshot.records
        val displayed = restoreWindows(saved, walls, eye, forward) { window, original ->
            awaitingPlacement[window.id] = window to original
        }
        registry.restore(displayed, snapshot.nextId)
        return displayed
    }

    internal fun recordsForSave(rememberWalls: Boolean = false) = registry.snapshot().map { window ->
        val saved = awaitingPlacement[window.id]
        val host = window.host
        when {
            saved != null && saved.first == window -> saved.second
            rememberWalls && host != null && window.isAttachedToWall && !window.isVirtual ->
                window.copy(host = host.copy(mountedFrame = framesByPlane[host.planeId]))
            else -> window
        }
    }

    private fun place(record: PortholeRecord): Boolean {
        val all = registry.snapshot()
        if (record.isVirtual || !collides(record, record.outline, all)) {
            registry.update(record)
            return true
        }
        if (record.host?.frameOn(knownSurfaces) == null) return false
        val moved = all.map { if (it.id == record.id) record else it }
        registry.restore(separateRealWindows(moved, knownSurfaces, viewerEye()), registry.peekNextId())
        return true
    }

    fun placeFloating(id: Long, frame: PlaneFrame) = mutating {
        val record = registry.find(id) ?: return@mutating
        place(record.floating(frame))
    }

    private fun collides(record: PortholeRecord, outline: List<Point2>, all: List<PortholeRecord>): Boolean =
        PortholeCollision.overlapsAnotherRealWindow(record, outline, all, knownSurfaces)

    fun primary() = registry.snapshot().filter { it.isVirtual && it.host?.spatialFrame != null }.minByOrNull { it.id }

    fun movePlane(frame: PlaneFrame, recordHistory: Boolean = true) =
        mutating(recordHistory) {
            val host = primary()?.host ?: return@mutating
            val next = host.copy(spatialFrame = frame)
            val moved = registry.snapshot().map {
                if (it.host == host) it.copy(host = next) else it
            }
            registry.restore(separateRealWindows(moved, knownSurfaces, viewerEye()), registry.peekNextId())
        }

    /** Stage every connected component before publishing a single undoable snapshot. */
    fun finishPlane(): Int = mutating {
        val all = registry.snapshot()
        val host = primary()?.host ?: current()?.host ?: return@mutating 0
        val members = all.filter { it.host == host }
        var next = registry.peekNextId()
        val pending = members.flatMap { record ->
            if (!record.isVirtual) listOf(record) else {
                if (record.shapes.isEmpty()) return@mutating 0
                record.shapes.mapIndexed { index, shape ->
                    record.copy(id = if (index == 0) record.id else next++, state = PortholeState.CONFIRMED,
                        shapes = listOf(shape), anchor = shape.centroid)
                }
            }
        }.toMutableList()
        // A real window may belong to the wall or another free plane. Work on
        // projected copies only, and remove originals only if actually consumed.
        val outside = all.filter { it.host != host }
        pending += outside.filterNot { it.isVirtual }.mapNotNull { it.projectTo(host, knownSurfaces) }
        val consumed = mutableSetOf<Long>()
        val results = mutableListOf<PortholeRecord>()
        while (true) {
            val trigger = pending.firstOrNull { it.isVirtual } ?: break
            val plan = (MergePlanner.evaluate(pending, trigger.id, next++, allowStandalone = true)
                as? MergeOutcome.Done)?.plan ?: return@mutating 0
            pending.removeAll { it.id in plan.consumedIds }
            consumed += plan.consumedIds
            results += plan.mergedRecord.snapAfterUnion(walls)
        }
        if (results.isEmpty()) return@mutating 0
        val final = all.filterNot { it.id in consumed } + results
        if (final.size > PortholeRegistryCodec.MAX_RECORDS ||
            results.any { it.outline.size > PortholeRegistryCodec.MAX_OUTLINE_POINTS }) return@mutating 0
        editingId = null
        registry.restore(separateRealWindows(final, knownSurfaces, viewerEye()), next)
        results.size
    }

    var editingId: Long? = null
        private set

    /**
     * 撤销 / 重做历史。
     *
     * 每个**真的改了注册表**的动作都会在改动之前记一份快照（判据是 `registry.revision` 变了），
     * "点了没反应"的动作不占步。界面层通过 [canUndo] / [canRedo] 与 `history.onChanged`
     * 决定按钮可用性；`nextId` 不随撤销回退（见 [PortholeEditHistory] 的说明）。
     */
    val history = PortholeEditHistory()

    /** 现在能不能撤销一步。 */
    val canUndo: Boolean
        get() = history.canUndo

    /** 现在能不能重做一步。 */
    val canRedo: Boolean
        get() = history.canRedo

    /** 当前正在编辑的舷窗记录。 */
    fun current(): PortholeRecord? = editingId?.let { registry.find(it) }

    fun discardVirtualWindows() {
        val records = registry.snapshot()
        val real = records.filterNot { it.isVirtual }
        editingId = null
        if (records.size != real.size) registry.restore(real, registry.peekNextId())
        history.keepRealWindows(real)
    }

    /**
     * 新建一个虚拟舷窗并进入编辑态。
     *
     * 初始图元的尺寸按形状限制（凸包除外，见 [clampedToSizeRange]）。
     *
     * @param firstShape 初始图元（平板里选好类型后生成的那个）
     * @param style 初始边框样式
     * @param host 生成时已经吸附的墙面；悬浮在空中的传 null
     * @return 新舷窗 id
     */
    fun beginVirtual(
        firstShape: Shape2D,
        style: PortholeStyle = PortholeStyle(),
        host: HostPlane? = null,
    ): Long = mutating {
        val id = registry.allocateId()
        val plane = primary()?.host ?: workspaceOrigin?.invoke()?.let {
            HostPlane(com.spacetraveler.window.model.PlaneId(Long.MIN_VALUE + id), it.halfWidthM, it.halfHeightM, it)
        }
        val initial = clampedToSizeRange(firstShape)
        val shape = if (plane == null) initial else {
            val count = registry.snapshot().count { it.host == plane && it.isVirtual }
            val point = Point2((count % 6) * 0.18f, -(count / 6 % 5) * 0.18f)
            initial.translated(point - initial.centroid)
        }
        registry.add(
            PortholeRecord(
                id = id,
                state = PortholeState.EDITING,
                shapes = listOf(shape),
                outline = emptyList(),
                style = style,
                host = plane ?: host,
                anchor = shape.centroid,
            ),
        )
        editingId = id
        id
    }

    /**
     * 往当前虚拟舷窗里叠一个新图元。
     *
     * 允许暂时不连通：玩家可以先摆好两块再拖到一起，"图形确定"时才会拦。
     *
     * 两条上限在**领域层**判（平板按钮与将来的控制点拖拽共用同一处）：
     * 图元数不超过 [MAX_SHAPES_PER_WINDOW]，尺寸按 [clampedToSizeRange] 处理。
     *
     * @param shape 要叠上去的图元（米，平面坐标）
     * @return 见 [AddShapeResult]；被拒时不改注册表（也就不会占一步撤销）
     */
    fun addShape(shape: Shape2D): AddShapeResult = mutating {
        val record = current() ?: return@mutating AddShapeResult.NOT_EDITING
        if (record.state != PortholeState.EDITING) return@mutating AddShapeResult.NOT_EDITING
        if (record.shapes.size >= MAX_SHAPES_PER_WINDOW) {
            return@mutating AddShapeResult.SHAPES_LIMIT_REACHED
        }
        val added = clampedToSizeRange(shape)
        registry.update(withRecomputedAnchor(record.copy(shapes = record.shapes + added)))
        AddShapeResult.ADDED
    }

    /**
     * 替换第 [index] 个图元（拖控制点、缩放都走这里）。
     *
     * 尺寸同样夹进范围：控制点拖拽一旦上线，就是"绕过平板滑块"的第二个尺寸入口。
     */
    fun replaceShape(index: Int, shape: Shape2D): Boolean = mutateEditing { record ->
        if (index !in record.shapes.indices) return@mutateEditing null
        val updated = record.shapes.toMutableList()
        updated[index] = clampedToSizeRange(shape)
        record.copy(shapes = updated)
    }

    /** 删除第 [index] 个图元。 */
    fun removeShape(index: Int): Boolean = mutateEditing { record ->
        if (index !in record.shapes.indices) return@mutateEditing null
        val updated = record.shapes.toMutableList()
        updated.removeAt(index)
        record.copy(shapes = updated)
    }

    /**
     * 整体平移某扇舷窗（任意状态：虚拟窗移动全部图元、真实窗移动外轮廓）。
     *
     * ## 重心出墙 = 脱离墙面
     *
     * 平移后重算面积重心。出墙后保留世界位姿，切换为悬浮玻璃，仍然可以抓取。
     *
     * 已经悬浮的窗平移后仍是悬浮（不会因为没有墙可判就自动吸附）。
     *
     * @param id 舷窗 id
     * @param delta 平面坐标位移（米）
     * @param recordHistory `false` = 不记撤销步（抓握拖动每帧都要调，60 Hz 下会把撤销栈刷满）
     * @return 见 [WindowMoveResult]；窗不存在时 `NOT_FOUND`
     */
    fun moveWindow(
        id: Long, delta: Point2, recordHistory: Boolean = true, slidingGlass: Boolean = false,
    ): WindowMoveResult =
        mutating(recordHistory) {
        val record = registry.find(id) ?: return@mutating WindowMoveResult.NOT_FOUND
        if (primary()?.id == id) {
            val frame = requireNotNull(record.host?.spatialFrame)
            val target = frame.copy(originM = frame.toWorld(delta))
            movePlane(target, recordHistory = false)
            return@mutating WindowMoveResult.MOVED
        }
        val moved = when (record.state) {
            PortholeState.REAL -> record.copy(outline = record.outline.map { it + delta })
            else -> record.copy(shapes = record.shapes.map { it.translated(delta) })
        }
        val withAnchor = withRecomputedAnchor(moved)
        val host = withAnchor.host
        val detached = host != null && host.spatialFrame == null &&
            (if (slidingGlass && walls.any { it.planeId == host.planeId && it.supportPoints.isNotEmpty() })
                !withAnchor.supportedByMesh(walls)
             else !host.contains(withAnchor.anchor) && !withAnchor.supportedByMesh(walls))
        val next = if (detached) {
            host?.frameOn(knownSurfaces)?.let { withAnchor.floating(it) } ?: withAnchor.copy(host = null)
        } else withAnchor
        if (!place(next)) return@mutating WindowMoveResult.OVERLAPS_PORTHOLE
        if (detached) WindowMoveResult.DETACHED_OUT_OF_WALL else WindowMoveResult.MOVED
    }

    /**
     * 把任意一扇舷窗搬到**另一面墙**上，并让它的重心落在 [targetAnchor]。
     *
     * 适配层 / 平板负责选"哪面墙、落在墙上的哪一点"；这里只做两件纯逻辑的事：
     * ① 校验目标点真的在目标墙的矩形内；② 按 `目标点 − 当前重心` 平移几何、写入新的 `host`。
     *
     * 平板直接选点仍要求重心在墙内。只有经过三点判定的抓握落点可跨出连续段。
     *
     * @param id 舷窗 id
     * @param host 目标墙面（当前扫描里的真实尺寸）
     * @param targetAnchor 目标重心（米，目标墙的平面坐标）
     * @return 见 [WindowAttachResult]
     */
    internal fun canAttach(id: Long, snap: WallSnap) =
        canAttach(id, snap.surface.hostPlane, snap.planeAnchor, snap.meshSupported)

    fun canAttach(id: Long, host: HostPlane, anchor: Point2) = canAttach(id, host, anchor, false)

    private fun canAttach(id: Long, host: HostPlane, anchor: Point2, meshSupported: Boolean): Boolean {
        val record = registry.find(id) ?: return false
        if (!meshSupported && !host.contains(anchor)) return false
        if (record.isVirtual || host.frameOn(knownSurfaces) != null) return true
        val delta = anchor - record.anchor
        return !collides(
            record.copy(host = host), record.outline.map { it + delta }, registry.snapshot()
        )
    }

    internal fun attachWindowTo(id: Long, snap: WallSnap) =
        attachWindowTo(id, snap.surface.hostPlane, snap.planeAnchor, snap.meshSupported)

    fun attachWindowTo(id: Long, host: HostPlane, targetAnchor: Point2) =
        attachWindowTo(id, host, targetAnchor, false)

    private fun attachWindowTo(
        id: Long, host: HostPlane, targetAnchor: Point2, meshSupported: Boolean,
    ): WindowAttachResult = mutating {
        val record = registry.find(id) ?: return@mutating WindowAttachResult.NOT_FOUND
        if (!meshSupported && !host.contains(targetAnchor)) return@mutating WindowAttachResult.OUT_OF_WALL
        val delta = targetAnchor - record.anchor
        val moved = when (record.state) {
            PortholeState.REAL -> record.copy(outline = record.outline.map { it + delta })
            else -> record.copy(shapes = record.shapes.map { it.translated(delta) })
        }
        // 平移后重算重心：图元 / 轮廓的几何重心才是真值，不能假设它恰好等于 targetAnchor
        val attached = withRecomputedAnchor(moved).copy(host = host)
        // 用 `attached` 而不是旧记录：碰撞要按**目标墙**的平面 id 比较。
        // 传旧记录时换墙永远判成"不同墙 ⇒ 不碰撞"，测试 `真实舷窗换墙时…` 就是这样抓到的。
        if (!place(attached)) return@mutating WindowAttachResult.OVERLAPS_PORTHOLE
        WindowAttachResult.ATTACHED
    }

    /**
     * 删除任意一扇舷窗（**包括真实窗**）。
     *
     * `discard()` 只删"当前编辑中的虚拟窗"，真实窗删不掉 —— 那是编辑流程的语义。
     * 玩家要撤掉墙上已建好的窗必须走这条路：注册表移除即通知场景销毁实体树与宇宙世界
     * （`PortholeScene.pruneVisuals`），不需要在这里碰任何 SDK 类型。
     *
     * @param id 舷窗 id
     * @return 真的删掉时 true；不存在时 false
     */
    fun deleteWindow(id: Long): Boolean = mutating {
        val record = registry.find(id) ?: return@mutating false
        registry.remove(record.id)
        if (editingId == record.id) editingId = null
        true
    }

    /** 修改某扇舷窗的边框样式（真实舷窗也允许，平板里可以对选中的真实舷窗换边框）。 */
    fun setStyle(id: Long, style: PortholeStyle): Boolean = mutating {
        val record = registry.find(id) ?: return@mutating false
        if (record.style == style) return@mutating true
        registry.update(record.copy(style = style))
        true
    }

    /** 吸附到一面墙。adapter 负责把几何对到墙上的落点，这里只记录归属。 */
    fun attachToWall(host: HostPlane): Boolean = mutating {
        val record = current() ?: return@mutating false
        registry.update(record.copy(host = host))
        true
    }

    /**
     * 把**任意一扇**窗从墙上取下来（悬浮），不改几何。
     *
     * 与 [detachFromWall] 的区别：后者只作用于"当前正在编辑"的那扇虚拟窗（平板编辑流程），
     * 而这条是玩家**抓握外边框**时的产品路径 —— 真实窗也可能被取下来。
     *
     * ## 为什么只清 `host`、不动形状
     *
     * 形状坐标是"这面墙的平面坐标"，取下来之后仍然保留：松手若在吸附范围内，
     * [attachWindowTo] 只需按新墙的落点平移一次；若没吸上，窗保留原平面坐标也没有歧义
     * （悬浮位姿由渲染侧的"空中坐标系"决定，见 `PortholeScene.detachedFrames`）。
     *
     * @param id 舷窗 id
     * @return 真的改了状态（本来就是悬浮 / 没有这个 id 时返回 false，不占撤销步）
     */
    fun detachWindow(id: Long): Boolean = mutating {
        val record = registry.find(id) ?: return@mutating false
        if (record.host == null) return@mutating false
        registry.update(record.copy(host = null))
        true
    }

    /** 脱离墙面（悬浮）。脱离后不能再参与融合。 */
    fun detachFromWall(): Boolean = mutating {
        val record = current() ?: return@mutating false
        // 已是悬浮时不动注册表：不改就不该占一步撤销
        if (record.host == null) return@mutating true
        registry.update(record.copy(host = null))
        true
    }

    /**
     * 图形确定：把编辑中的虚拟舷窗提升为 `CONFIRMED`（仍然虚拟）。
     *
     * 此时校验并集必须**连通**：窗面是一块 mesh、边框是一条环带，
     * 不连通的并集会变成"两块窗面 + 两条边框"，与"一扇舷窗"的语义冲突。
     */
    fun confirm(): ConfirmResult = mutating {
        val record = current() ?: return@mutating ConfirmResult.NOT_EDITING
        if (record.state != PortholeState.EDITING) return@mutating ConfirmResult.NOT_EDITING
        if (record.shapes.isEmpty()) return@mutating ConfirmResult.EMPTY
        val union = regionUnion(record)
        if (union.outerLoops.isEmpty()) return@mutating ConfirmResult.EMPTY
        if (!union.isSingleConnectedRegion()) return@mutating ConfirmResult.NOT_CONNECTED
        registry.update(withRecomputedAnchor(record).copy(state = PortholeState.CONFIRMED))
        ConfirmResult.CONFIRMED
    }

    /** 取消确定：回到编辑态（形状不变）。 */
    fun unconfirm(): Boolean = mutating {
        val record = current() ?: return@mutating false
        if (record.state != PortholeState.CONFIRMED) return@mutating false
        registry.update(record.copy(state = PortholeState.EDITING))
        true
    }

    /**
     * 结束编辑：只清空"当前正在编辑"的指向，**不删任何舷窗**。
     *
     * 用于「另建一扇」：上一扇可能是已确定的虚拟舷窗（要留着等融合），
     * 玩家只是想再开一扇新的，不能把旧的当成草稿丢掉。
     *
     * @return 之前确实在编辑中时返回 true
     */
    fun endEditing(): Boolean {
        if (editingId == null) return false
        editingId = null
        return true
    }

    /**
     * 把某扇**虚拟**舷窗设为当前编辑对象（平板"全部舷窗"列表里点选它）。
     *
     * 只改"指向"，不动任何几何或状态：已确定的窗被选中后依然是 `CONFIRMED`，
     * 玩家要先「取消确定」才能继续改形状 —— 这样从列表进入不会悄悄降级状态。
     *
     * @param id 要选中的舷窗
     * @return 选中成功；真实舷窗或不存在时返回 false（真实窗只能复制）
     */
    fun focus(id: Long): Boolean {
        val record = registry.find(id) ?: return false
        if (record.state == PortholeState.REAL) return false
        editingId = id
        return true
    }

    /** 取消保存：虚拟舷窗直接消失。真实舷窗不允许走这条路。 */
    fun discard(): Boolean = mutating {
        val record = current() ?: return@mutating false
        if (record.state == PortholeState.REAL) return@mutating false
        registry.remove(record.id)
        editingId = null
        true
    }

    /**
     * 预览融合：现在点"融合保存"会得到什么。
     *
     * 只读，不改状态；平板用它决定按钮是否可点，拒绝原因用 [mergeRefusal]。
     */
    fun planMerge(): MergePlan? {
        val id = editingId ?: return null
        return MergePlanner.plan(registry.snapshot(), id, registry.peekNextId())
    }

    /**
     * 现在融合会被拒的原因；可以融合（或根本没有可融合的窗以外的情况）返回 null。
     *
     * 与 [planMerge] 共用同一个判定入口，不另写一套规则 —— 否则"按钮能点但融合失败"。
     */
    fun mergeRefusal(): MergeRefusal? =
        MergePlanner.refusal(registry.snapshot(), editingId)

    /**
     * 执行融合保存。
     *
     * @return 实际执行的计划；不能融合时返回 null（原因见 [mergeRefusal]）
     */
    fun merge(): MergePlan? = mutating {
        val id = editingId ?: return@mutating null
        val plan = MergePlanner.plan(registry.snapshot(), id, registry.allocateId())
            ?: return@mutating null
        registry.applyMerge(plan)
        editingId = null
        plan
    }

    /**
     * 复制一扇真实舷窗为虚拟舷窗并进入编辑态。
     *
     * ## 为什么要简化成凸包
     *
     * 真实舷窗只剩外轮廓，而标点图元一律取凸包（ADR-0006 D3）。
     * 融合出来的轮廓可能非凸（例如两个圆并成的花生形），复制时只能取它的凸包 ——
     * 返回值里的 [VirtualCopyResult.wasSimplified] 用来提示玩家"复制品形状被简化了"。
     *
     * 副本会沿 `x` 方向偏移 [VIRTUAL_COPY_OFFSET_M]，与原件错开，玩家一眼能看到复制成功。
     *
     * @param realId 要复制的真实舷窗 id
     * @return 复制结果；源不存在或不是真实舷窗时返回 null
     */
    fun copyToVirtual(realId: Long): VirtualCopyResult? {
        val source = registry.find(realId) ?: return null
        if (source.state != PortholeState.REAL) return null
        val hull = HullShape.fromPoints(source.outline) ?: return null
        val simplified =
            kotlin.math.abs(polygonArea(hull.points) - polygonArea(source.outline)) >
                COPY_SIMPLIFICATION_AREA_TOLERANCE_M2

        val offsetShape = hull.translated(Point2(VIRTUAL_COPY_OFFSET_M, 0f))
        val newId = beginVirtual(offsetShape, source.style, source.host)
        return VirtualCopyResult(newId = newId, wasSimplified = simplified)
    }

    /**
     * 对当前编辑中的舷窗做一次几何修改，并重算重心。
     *
     * [transform] 返回 null 表示"这次修改无效"（例如下标越界），此时不写注册表。
     */
    private fun mutateEditing(transform: (PortholeRecord) -> PortholeRecord?): Boolean = mutating {
        val record = current() ?: return@mutating false
        if (record.state != PortholeState.EDITING) return@mutating false
        val transformed = transform(record) ?: return@mutating false
        registry.update(withRecomputedAnchor(transformed))
        true
    }

    /**
     * 撤销一步编辑。
     *
     * 恢复的是"整份记录 + 当时的编辑指向"：融合吃掉的多扇窗会一起回来，
     * 被删的窗会回到原位。`nextId` 不回退（id 不复用，日志里才追得清）。
     *
     * @return 真的撤销了时 true；没有可撤销的步骤时 false
     */
    fun undo(): Boolean = restore(history.undo(registry.snapshot(), editingId))

    /**
     * 重做一步被撤销的编辑。
     *
     * @return 真的重做了时 true；没有可重做的步骤时 false
     */
    fun redo(): Boolean = restore(history.redo(registry.snapshot(), editingId))

    /** 把一份快照写回注册表与会话指向；[target] 为 null 表示栈已空。 */
    private fun restore(target: PortholeEditSnapshot?): Boolean {
        if (target == null) return false
        // 用当前 nextId 抬着：撤销不回收已发出去的 id
        registry.restore(target.records, registry.peekNextId())
        editingId = target.editingId?.takeIf { id -> target.records.any { it.id == id } }
        return true
    }

    /**
     * 执行一次"可能改注册表"的动作，并在真的改动之后记一步撤销。
     *
     * ## 为什么判据是 `revision` 而不是返回值
     *
     * 好几个动作有"成功但没变化"的分支（样式相同、窗本来就悬浮、坐标越界被拒）。
     * 用返回值判断会把它们也记成一步，撤销时看起来"点了没反应"。
     * 注册表的 `revision` 只在真的写入时 +1，是最可靠的判据。
     *
     * ## 为什么在动作之后记"动作之前"的快照
     *
     * 快照必须在改动前取（否则记下的就是改后的状态），但**入栈**必须等确认改动了才做，
     * 否则"没改"的动作会污染撤销栈。
     */
    private inline fun <T> mutating(recordHistory: Boolean = true, block: () -> T): T {
        val recordsBefore = registry.snapshot()
        val editingBefore = editingId
        val revisionBefore = registry.revision
        val result = block()
        if (recordHistory && registry.revision != revisionBefore) {
            history.recordBefore(recordsBefore, editingBefore)
        }
        return result
    }

    /**
     * 清空撤销历史。
     *
     * 房间重扫 / 换场景之后要调用：旧快照里的 `host` 属于上一份房间几何，
     * 撤销回去会得到一扇"吸附在不存在的墙上"的窗。
     */
    fun clearHistory() {
        history.clear()
    }

    /** 重算面积重心；并集为空（例如图元被删光）时保留原值，避免重心跳到原点。 */
    private fun withRecomputedAnchor(record: PortholeRecord): PortholeRecord {
        val centroid = regionCentroid(record) ?: return record
        return record.copy(anchor = centroid)
    }
}

/**
 * 复制真实舷窗时副本沿 `x` 的偏移（米）。
 *
 * 6 cm ≈ 7 cm 边框档的宽度：足够让玩家看出"多了一扇"，又不会一下跳出墙面。
 */
const val VIRTUAL_COPY_OFFSET_M = 0.06f

/**
 * 判断"复制时轮廓被简化成凸包"的面积容差（米²）。
 *
 * 1e-3 m² = 10 cm²：小于它的面积差视为浮点/顶点清理误差，不提示玩家。
 */
const val COPY_SIMPLIFICATION_AREA_TOLERANCE_M2 = 1e-3f
