package com.spacetraveler.frame

/**
 * 只管空间线程可延期的资源交接。帧开始时给仍在等的最早请求留一个名额，
 * 避免每帧先执行的模块独占预算。消失的调用方最多保留一帧。
 */
internal class SceneCommitBudget(private val clock: () -> Long = System::nanoTime) {
    private val waiting = LinkedHashMap<Any, Long>()
    private var turn: Any? = null
    private var frame = 0L
    private var left = 0
    private var elapsed = 0L
    private var limit = 0L

    fun begin(busy: Boolean) {
        frame++
        waiting.entries.removeAll { it.value < frame - 1 }
        turn = waiting.keys.firstOrNull()
        left = if (busy) 1 else 2
        limit = if (busy) 1_000_000L else 2_000_000L
        elapsed = 0
    }

    fun cancel(key: Any) {
        waiting.remove(key)
        if (turn === key) turn = null
    }

    /** 单次引擎调用不能抢占，按实际耗时决定本帧是否再发下一笔。 */
    fun commit(key: Any, publish: () -> Unit): Boolean {
        if (left <= 0 || elapsed >= limit || (turn != null && turn !== key)) {
            waiting[key] = frame
            return false
        }
        cancel(key)
        left--
        val start = clock()
        try {
            publish()
        } finally {
            elapsed += clock() - start
        }
        return true
    }

    companion object {
        val cabin = SceneCommitBudget()
    }
}
