package com.spacetraveler.platform

import java.util.concurrent.Executor

/**
 * 前后半球只交接一整对。场景线程持有显示对，工作线程只拿离开实体的备用对。
 * 没有任务队列。忙时继续显示当前对，下一次从当时的相位采样。
 */
internal class CurtainExchange<T : Any>(
    executor: Executor,
    private val release: (T) -> Unit,
    private val clock: () -> Long = System::nanoTime,
) {
    private val pending = PendingResource<Unit, T>(executor, release)
    private var spare: T? = null
    private var since = 0L
    private var stale = 0
    var busy = false
        private set
    var disabled = false
        private set
    var dropped = 0
        private set

    var warming = false
        private set

    /** 首次分配不占用显示通道。预备时的颜色绝不作为可见采样提交。 */
    fun warm(build: () -> T) {
        if (!busy && !disabled && spare == null) warming = start { build() }
    }

    /** build 对已有备用网格原地更新，创建新对时由构建者负责清理部分失败。 */
    fun start(build: (T?) -> T): Boolean {
        if (busy || disabled) return false
        val back = spare
        spare = null
        since = clock()
        busy = true
        pending.requestOwned(Unit, { back?.let(release) }) {
            try {
                build(back)
            } catch (failure: Throwable) {
                back?.let(release)
                throw failure
            }
        }
        return true
    }

    /** publish 成功返回换下的旧对。调用失败时旧对仍属于场景。 */
    fun poll(publish: (T) -> T): Boolean {
        if (!busy) return false
        val done = pending.take(Unit) ?: return false
        busy = false
        val preparedOnly = warming
        warming = false
        val next = done.getOrElse {
            disabled = true
            throw it
        }
        if (preparedOnly) {
            spare = next
            return false
        }
        // 大于一次原始半球更新周期的画面不允许晚到后覆盖新相位。
        if (clock() - since > 100_000_000L) {
            spare = next
            dropped++
            stale++
            return false
        }
        try {
            spare = publish(next)
            stale = 0
        } catch (failure: Throwable) {
            disabled = true
            release(next)
            throw failure
        }
        return true
    }

    /** 连续迟到只在下一次准许更新时补一次当前相位，随后恢复轮换。硬错误仍停用。 */
    fun takeRefresh(): Boolean {
        if (stale < 2) return false
        stale = 0
        return true
    }

    /** 淡出或场景切换时，晚到结果只能释放，不能重新点亮水幕。 */
    fun cancel() {
        warming = false
        stale = 0
        if (busy) pending.clear()
        busy = false
    }

    fun close() {
        cancel()
        disabled = false
        spare?.let(release)
        spare = null
    }
}
