package com.spacetraveler.window.session

import com.spacetraveler.window.model.PortholeRecord

/**
 * 一份可以整体恢复的舷窗编辑状态。
 *
 * ## 为什么快照存"整份记录列表"而不是"反向操作"
 *
 * 舷窗的记录是不可变小对象（轮廓 / 图元 / 样式 / 宿主墙），一次编辑最多几百字节；
 * 反向操作则要为**每一种**编辑各写一条逆运算（融合尤其难：吃掉了 N 扇窗、分配了新 id、
 * id 不复用）。快照法只需要「换回上一份」，且与 `PortholeRegistry.restore` 天然对齐。
 *
 * @param records 这一份快照里的全部舷窗（不可变列表，直接来自 `registry.snapshot()`）
 * @param editingId 当时正在编辑的舷窗 id；`null` 表示当时没有编辑指向
 */
data class PortholeEditSnapshot(
    val records: List<PortholeRecord>,
    val editingId: Long?,
)

/**
 * 舷窗编辑的撤销 / 重做历史（纯 Kotlin，无 Compose、无 SDK）。
 *
 * ## 谁调用
 *
 * 只有 `PortholeEditSession` 在**真的改了注册表**之后调用 [recordBefore]；
 * 界面层的「撤销 / 重做」按钮走 `session.undo()` / `session.redo()`。
 *
 * ## 为什么不存 id 分配器
 *
 * `PortholeRegistry` 的 `nextId` 单调递增、不复用（便于日志追踪）。
 * 如果撤销时把 `nextId` 也回退，一次"新建 → 撤销 → 新建"会复用同一个 id，
 * 日志里两扇不同的窗同号，排查时无法区分。所以这里只恢复记录与编辑指向，
 * `nextId` 始终向前。
 *
 * ## 上限
 *
 * [capacity] 默认 [DEFAULT_UNDO_CAPACITY]。超出后丢**最旧**的一步：
 * 玩家最常撤销的是刚做的那几步，丢最老的不会让"连续 20 次编辑逐步撤销"失效。
 *
 * @param capacity 最多保留多少步可撤销（小于 1 时按 1 处理）
 */
class PortholeEditHistory(private val capacity: Int = DEFAULT_UNDO_CAPACITY) {

    /** 可撤销的栈：末尾是"最近一次编辑之前"的状态。 */
    private val undoStack = ArrayDeque<PortholeEditSnapshot>()

    /** 可重做的栈：撤销时把"撤销前"的状态压进来。 */
    private val redoStack = ArrayDeque<PortholeEditSnapshot>()

    /** 实际容量：把非法入参夹到至少 1 步，避免"永远撤销不了"这种静默失效。 */
    private val effectiveCapacity: Int = capacity.coerceAtLeast(1)

    // 离开工坊后撤销与重做仍可作用于真实窗，但不能复活草稿。
    internal fun keepRealWindows(current: List<PortholeRecord>) {
        for (stack in listOf(undoStack, redoStack)) {
            var previous = current
            val snapshots = stack.toList()
            stack.clear()
            for (snapshot in snapshots.asReversed()) {
                val real = snapshot.records.filterNot { it.isVirtual }
                if (real != previous) stack.addFirst(PortholeEditSnapshot(real, null))
                previous = real
            }
        }
        onChanged?.invoke()
    }

    /**
     * 历史发生变化（入栈 / 撤销 / 重做 / 清空）后的回调。
     *
     * Compose 层用它把 `canUndo` / `canRedo` 刷成可观察状态 ——
     * 历史栈本身不是 `State`，不通知的话按钮可用性会停在旧值上。
     */
    var onChanged: (() -> Unit)? = null

    /** 现在能不能撤销。 */
    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    /** 现在能不能重做。 */
    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    /** 可撤销步数（调试回执 / 单测用）。 */
    val undoDepth: Int
        get() = undoStack.size

    /** 可重做步数（调试回执 / 单测用）。 */
    val redoDepth: Int
        get() = redoStack.size

    /**
     * 在一次**将要发生**的编辑之前记下当前状态。
     *
     * 调用方负责只在"确实改了注册表"时调用（`PortholeEditSession` 用 `revision` 判断），
     * 否则"点了没反应"的动作也会占掉一步，撤销时看起来什么都没发生。
     *
     * 新编辑会清空重做栈（标准的撤销语义：分叉后旧的"未来"作废）。
     *
     * @param records 编辑前的全部舷窗
     * @param editingId 编辑前的编辑指向
     */
    fun recordBefore(records: List<PortholeRecord>, editingId: Long?) {
        undoStack.addLast(PortholeEditSnapshot(records, editingId))
        while (undoStack.size > effectiveCapacity) undoStack.removeFirst()
        redoStack.clear()
        onChanged?.invoke()
    }

    /**
     * 撤销一步。
     *
     * @param currentRecords 撤销前的当前记录（会被压进重做栈）
     * @param currentEditingId 撤销前的编辑指向
     * @return 要恢复到的状态；没有可撤销时返回 null
     */
    fun undo(currentRecords: List<PortholeRecord>, currentEditingId: Long?): PortholeEditSnapshot? {
        val target = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(PortholeEditSnapshot(currentRecords, currentEditingId))
        while (redoStack.size > effectiveCapacity) redoStack.removeFirst()
        onChanged?.invoke()
        return target
    }

    /**
     * 重做一步（撤销的逆操作）。
     *
     * @param currentRecords 重做前的当前记录（会被压回撤销栈）
     * @param currentEditingId 重做前的编辑指向
     * @return 要恢复到的状态；没有可重做时返回 null
     */
    fun redo(currentRecords: List<PortholeRecord>, currentEditingId: Long?): PortholeEditSnapshot? {
        val target = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(PortholeEditSnapshot(currentRecords, currentEditingId))
        while (undoStack.size > effectiveCapacity) undoStack.removeFirst()
        onChanged?.invoke()
        return target
    }

    /** 清空两侧栈（换场景 / 重新扫描房间后调用，避免撤销到另一份房间的几何）。 */
    fun clear() {
        if (undoStack.isEmpty() && redoStack.isEmpty()) return
        undoStack.clear()
        redoStack.clear()
        onChanged?.invoke()
    }
}

/**
 * 撤销历史的默认容量（步）。
 *
 * 50 步：计划要求的验收是"连续 20 次编辑可逐步撤销"，留一倍余量；
 * 一步最多几百字节，50 步仍是可忽略的内存占用，换成 500 步才有意义去算账。
 */
const val DEFAULT_UNDO_CAPACITY = 50
