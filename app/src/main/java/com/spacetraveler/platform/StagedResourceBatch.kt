package com.spacetraveler.platform

import java.util.concurrent.Executor

/**
 * 同一组资源严格按序准备，所有方法由空间线程调用。每次 poll 最多接收一件，
 * 在最后一件也接收成功之前，已接收的资源归本批次持有。discard 能从任意线程调用。
 */
internal class StagedResourceBatch<T : Any>(
    private val count: Int,
    worker: Executor,
    private val discard: (T) -> Unit,
    private val create: (Int) -> T,
) {
    private val pending = PendingResource<Int, T>(worker, discard)
    private val accepted = ArrayList<T>(count)
    private var ended = false

    init {
        require(count > 0)
    }

    /** 未齐时返回 null。整批交接或失败均只返回一次。 */
    fun poll(accept: (T) -> Unit): Result<List<T>>? {
        if (ended) return null
        val index = accepted.size
        try {
            pending.request(index) { create(index) }
            val item = pending.take(index)?.getOrThrow() ?: return null
            accepted.add(item)
            accept(item)
            if (accepted.size == count) {
                ended = true
                return Result.success(accepted)
            }
            val next = index + 1
            pending.request(next) { create(next) }
        } catch (error: Throwable) {
            clear()
            return Result.failure(error)
        }
        return null
    }

    fun clear() {
        if (ended) return
        ended = true
        pending.clear()
        accepted.forEach(discard)
        accepted.clear()
    }
}
