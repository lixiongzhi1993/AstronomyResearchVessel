package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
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
    var editingId: Long? = null
        private set

    /** 当前正在编辑的舷窗记录。 */
    fun current(): PortholeRecord? = editingId?.let { registry.find(it) }

    /**
     * 新建一个虚拟舷窗并进入编辑态。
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
    ): Long {
        val id = registry.allocateId()
        registry.add(
            PortholeRecord(
                id = id,
                state = PortholeState.EDITING,
                shapes = listOf(firstShape),
                outline = emptyList(),
                style = style,
                host = host,
                anchor = firstShape.centroid,
            ),
        )
        editingId = id
        return id
    }

    /**
     * 往当前虚拟舷窗里叠一个新图元。
     *
     * 允许暂时不连通：玩家可以先摆好两块再拖到一起，"图形确定"时才会拦。
     */
    fun addShape(shape: Shape2D): Boolean = mutateEditing { record ->
        record.copy(shapes = record.shapes + shape)
    }

    /** 替换第 [index] 个图元（拖控制点、缩放都走这里）。 */
    fun replaceShape(index: Int, shape: Shape2D): Boolean = mutateEditing { record ->
        if (index !in record.shapes.indices) return@mutateEditing null
        val updated = record.shapes.toMutableList()
        updated[index] = shape
        record.copy(shapes = updated)
    }

    /** 删除第 [index] 个图元。 */
    fun removeShape(index: Int): Boolean = mutateEditing { record ->
        if (index !in record.shapes.indices) return@mutateEditing null
        val updated = record.shapes.toMutableList()
        updated.removeAt(index)
        record.copy(shapes = updated)
    }

    /** 整体平移某扇舷窗（虚拟移动全部图元、真实移动轮廓）。 */
    fun translate(id: Long, delta: Point2): Boolean {
        val record = registry.find(id) ?: return false
        val moved = when (record.state) {
            PortholeState.REAL -> record.copy(outline = record.outline.map { it + delta })
            else -> record.copy(shapes = record.shapes.map { it.translated(delta) })
        }
        registry.update(withRecomputedAnchor(moved))
        return true
    }

    /** 修改某扇舷窗的边框样式（真实舷窗也允许，平板里可以对选中的真实舷窗换边框）。 */
    fun setStyle(id: Long, style: PortholeStyle): Boolean {
        val record = registry.find(id) ?: return false
        if (record.style == style) return true
        registry.update(record.copy(style = style))
        return true
    }

    /** 吸附到一面墙。adapter 负责把几何对到墙上的落点，这里只记录归属。 */
    fun attachToWall(host: HostPlane): Boolean {
        val record = current() ?: return false
        registry.update(record.copy(host = host))
        return true
    }

    /** 脱离墙面（悬浮）。脱离后不能再参与融合。 */
    fun detachFromWall(): Boolean {
        val record = current() ?: return false
        if (record.host == null) return true
        registry.update(record.copy(host = null))
        return true
    }

    /**
     * 图形确定：把编辑中的虚拟舷窗提升为 `CONFIRMED`（仍然虚拟）。
     *
     * 此时校验并集必须**连通**：窗面是一块 mesh、边框是一条环带，
     * 不连通的并集会变成"两块窗面 + 两条边框"，与"一扇舷窗"的语义冲突。
     */
    fun confirm(): ConfirmResult {
        val record = current() ?: return ConfirmResult.NOT_EDITING
        if (record.state != PortholeState.EDITING) return ConfirmResult.NOT_EDITING
        if (record.shapes.isEmpty()) return ConfirmResult.EMPTY
        val union = regionUnion(record)
        if (union.outerLoops.isEmpty()) return ConfirmResult.EMPTY
        if (!union.isSingleConnectedRegion()) return ConfirmResult.NOT_CONNECTED
        registry.update(withRecomputedAnchor(record).copy(state = PortholeState.CONFIRMED))
        return ConfirmResult.CONFIRMED
    }

    /** 取消确定：回到编辑态（形状不变）。 */
    fun unconfirm(): Boolean {
        val record = current() ?: return false
        if (record.state != PortholeState.CONFIRMED) return false
        registry.update(record.copy(state = PortholeState.EDITING))
        return true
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
    fun discard(): Boolean {
        val record = current() ?: return false
        if (record.state == PortholeState.REAL) return false
        registry.remove(record.id)
        editingId = null
        return true
    }

    /**
     * 预览融合：现在点"融合保存"会得到什么。
     *
     * 只读，不改状态；平板用它决定按钮是否可点、并显示"融合后重心会出墙"之类的提示。
     */
    fun planMerge(): MergePlan? {
        val id = editingId ?: return null
        return MergePlanner.plan(registry.snapshot(), id, registry.peekNextId())
    }

    /**
     * 执行融合保存。
     *
     * @return 实际执行的计划；不能融合时返回 null
     */
    fun merge(): MergePlan? {
        val id = editingId ?: return null
        val plan = MergePlanner.plan(registry.snapshot(), id, registry.allocateId()) ?: return null
        registry.applyMerge(plan)
        editingId = null
        return plan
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
    private fun mutateEditing(transform: (PortholeRecord) -> PortholeRecord?): Boolean {
        val record = current() ?: return false
        if (record.state != PortholeState.EDITING) return false
        val transformed = transform(record) ?: return false
        registry.update(withRecomputedAnchor(transformed))
        return true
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
