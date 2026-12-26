package com.spacetraveler.platform

import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 单个目标的后台准备槽。request / ready / take / clear 仅由空间线程驱动。
 * 同一键只做一份。换键后跳过排队中的任务，正在创建的对象由 discard 接手，
 * 即使在清理之后才返回也能释放。take 成功则所有权只移交一次。
 */
internal class PendingResource<K : Any, T : Any>(
    private val worker: Executor,
    private val discard: (T) -> Unit,
) {
    private class Job<K, T>(val key: K) {
        val obsolete = AtomicBoolean()
        val result = CompletableFuture<Result<T>>()
    }

    private var job: Job<K, T>? = null

    fun request(key: K, build: () -> T) = requestOwned(key, {}, build)

    /** 调度前已转移的备用资源，在工作未开始就作废时仍须归还。 */
    fun requestOwned(key: K, skipped: () -> Unit, build: () -> T) {
        if (job?.key == key) return
        clear()
        val next = Job<K, T>(key)
        worker.execute {
            if (next.obsolete.get()) skipped() else next.result.complete(runCatching(build))
        }
        job = next
    }

    fun ready(key: K): Boolean = job?.let { it.key == key && it.result.isDone } == true

    fun take(key: K): Result<T>? {
        val current = job ?: return null
        if (current.key != key || !current.result.isDone) return null
        job = null
        return current.result.getNow(null)
    }

    fun clear() {
        val old = job ?: return
        job = null
        old.obsolete.set(true)
        old.result.thenAccept { result -> result.onSuccess(discard) }
    }
}
