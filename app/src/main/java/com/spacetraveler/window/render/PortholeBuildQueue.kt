package com.spacetraveler.window.render

import com.spacetraveler.window.model.PortholeRecord

/**
 * 待建舷窗的排队器：把"一次建 6 扇窗"摊成"每帧建一扇"（BUG-0049 修法 A）。
 *
 * ## 为什么需要它
 *
 * `PortholeScene.sync()` 原来在同一次调用里给全部舷窗建实体树与宇宙世界，
 * 每扇窗都要多次 `MeshResource` 原生创建（冷启动单窗可达 5.4 s，见 BUG-0049 §3.5）。
 * 6 扇叠在同一帧 ⇒ 越过 WindowManager 的 5 s 输入派发超时 ⇒ ANR。
 *
 * ## 语义
 *
 * - **按 id 去重**：同一扇窗排队期间被改了形状 / 换了墙，只保留**最新**那份记录；
 * - **先进先出**：顺序 = 第一次排进来的顺序（注册表顺序 ≈ 建窗顺序）；
 * - **纯数据**：不认识 SDK、不建实体，可以在 JVM 上单测。
 *
 * 消费者是 [PortholeScene.pumpPendingBuilds]，由组合根在帧循环里推进。
 */
class PortholeBuildQueue {

    /** 舷窗 id → 最新记录。`LinkedHashMap` 保证先进先出。 */
    private val pending = LinkedHashMap<Long, PortholeRecord>()

    /** 待建数量（调试读数用）。 */
    val size: Int get() = pending.size

    /** 是否还有待建的窗。 */
    val isEmpty: Boolean get() = pending.isEmpty()

    /**
     * 把记录排进队列；已排队的同 id 记录被**覆盖**（保留原排队位置）。
     *
     * @param records 需要建实体树的舷窗快照
     */
    fun enqueue(records: List<PortholeRecord>) {
        for (record in records) pending[record.id] = record
    }

    /**
     * 两帧之间又移动或编辑了同一扇窗。只更新已排队的快照，保持 FIFO 顺序。
     * 返回 false 时调用方可当帧刷新已建好的窗。
     */
    internal fun refreshIfPending(record: PortholeRecord): Boolean =
        pending.replace(record.id, record) != null

    /**
     * 取下一扇要建的窗并从队列里移除。
     *
     * @return 下一扇窗的最新记录；队列空时 `null`
     */
    internal fun peek(): PortholeRecord? = pending.values.firstOrNull()

    fun poll(): PortholeRecord? {
        val first = pending.entries.firstOrNull() ?: return null
        pending.remove(first.key)
        return first.value
    }

    /**
     * 丢掉一扇窗的待建任务（窗被删掉了，不该再为它建实体）。
     *
     * @param id 舷窗 id
     */
    fun forget(id: Long) {
        pending.remove(id)
    }

    /**
     * 只保留仍然存在的窗：注册表删掉一扇窗后，队列里不能留着它会话期的旧记录。
     *
     * @param alive 当前快照里所有舷窗 id
     */
    fun retainOnly(alive: Set<Long>) {
        pending.keys.retainAll(alive)
    }

    /** 清空（场景销毁 / 重建时调用）。 */
    fun clear() {
        pending.clear()
    }
}
