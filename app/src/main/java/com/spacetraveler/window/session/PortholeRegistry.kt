package com.spacetraveler.window.session

import com.spacetraveler.window.model.PortholeRecord

/**
 * 全部舷窗的**唯一写者**（解耦规则「单一所有者」）。
 *
 * 渲染层、平板 UI、编辑会话都只通过它读或提交变更；
 * 谁也不能绕过它去改另一份 `List<PortholeRecord>`，否则"舷窗消失了/多出来一扇"这类
 * 问题将无法定位。
 *
 * ## 变更通知
 *
 * 用类型化的快照回调（不是全局事件总线）：每次变更后把**不可变快照**发给监听者。
 * 监听者拿到的列表可以直接用于重建场景或刷新 UI，不需要自己再查一遍。
 */
class PortholeRegistry {

    /** id → 舷窗。用插入顺序保留"创建顺序"，调试时更好读。 */
    private val recordsById = LinkedHashMap<Long, PortholeRecord>()

    /** 下一个可用 id。单调递增，不复用（便于日志追踪）。 */
    private var nextId = 1L

    /** 变更计数。渲染层可用它做脏判断，避免每次重新遍历。 */
    var revision: Long = 0L
        private set

    private val listeners = ArrayList<(List<PortholeRecord>) -> Unit>()

    /** 注册变更监听。监听者不应在回调里再次修改注册表。 */
    fun addListener(listener: (List<PortholeRecord>) -> Unit) {
        listeners += listener
    }

    /**
     * 摘掉先前注册的监听。
     *
     * 必须有这一半：注册表与场景同生共死时不需要，但只要有一次"重建场景"（`PortholeEditorHost`
     * 在输入齐了之后会重建 `PortholeScene`），旧的监听就会留在表里，旧场景被继续调用 ——
     * 表现是窗被画两遍、`revision` 判定失效。注册与反注册成对出现，责任在调用方。
     *
     * @return 真的摘掉时 true；这个 listener 不在表里时 false（幂等，不抛异常）
     */
    fun removeListener(listener: (List<PortholeRecord>) -> Unit): Boolean =
        listeners.remove(listener)

    /** 分配一个新 id。 */
    fun allocateId(): Long = nextId++

    /** 预览下一个 id（不占用），供只读的融合预览使用。 */
    fun peekNextId(): Long = nextId

    /** 当前全部舷窗的不可变快照。 */
    fun snapshot(): List<PortholeRecord> = recordsById.values.toList()

    /** 按 id 查一扇舷窗。 */
    fun find(id: Long): PortholeRecord? = recordsById[id]

    /** 新增（或覆盖同 id 的）舷窗。 */
    fun add(record: PortholeRecord) {
        recordsById[record.id] = record
        notifyChanged()
    }

    /** 更新已有舷窗；不存在时忽略（避免编辑会话持有过期 id 时凭空造出一扇窗）。 */
    fun update(record: PortholeRecord) {
        if (!recordsById.containsKey(record.id)) return
        recordsById[record.id] = record
        notifyChanged()
    }

    /** 删除一扇舷窗。 */
    fun remove(id: Long) {
        if (recordsById.remove(id) != null) notifyChanged()
    }

    /**
     * 落地一次融合计划：先删掉被吃掉的全部舷窗，再加入融合结果。
     *
     * 合并后的 id 是新分配的，不会与被删的冲突；先删后加保证监听者看到的是"一扇新窗"。
     */
    fun applyMerge(plan: MergePlan) {
        plan.consumedIds.forEach { recordsById.remove(it) }
        recordsById[plan.mergedRecord.id] = plan.mergedRecord
        notifyChanged()
    }

    /** 变更后统一通知：快照只取一次，所有监听者看到同一份数据。 */
    private fun notifyChanged() {
        revision += 1
        if (listeners.isEmpty()) return
        val snapshot = snapshot()
        listeners.forEach { listener -> listener(snapshot) }
    }
}
