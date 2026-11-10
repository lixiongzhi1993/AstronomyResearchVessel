package com.spacetraveler.predev.navigator.support

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 带超时的调用 + 计时。
 *
 * ## 为什么必须统一入口
 *
 * 导航员的每一环（STT / 本地模型 / TTS）都可能卡住。卡住时必须**按预算放弃并降级**，
 * 不能让玩家对着"沉默的导航员"等下去。所有外部调用都从这里走，
 * 避免某个调用点忘了写超时。
 */
object Timeouts {

    /** 守护线程池：不阻止 JVM 退出；超时的任务会被丢弃（不强制中断阻塞 IO）。 */
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "navigator-timeout").apply { isDaemon = true }
    }

    /**
     * 在 [timeoutMillis] 内执行 [block]。
     *
     * @return 正常完成的值；超时、抛异常、返回 null 一律得到 null（调用方据此降级）。
     */
    fun <T : Any> callOrNull(timeoutMillis: Long, block: () -> T?): T? {
        val future = executor.submit(Callable { block() })
        return try {
            future.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (error: Exception) {
            future.cancel(true)
            null
        }
    }

    /** 执行并返回 `(结果, 耗时毫秒)`；异常向上抛，便于测试断言。 */
    fun <T> timed(block: () -> T): Pair<T, Long> {
        val started = System.nanoTime()
        val value = block()
        val elapsed = (System.nanoTime() - started) / 1_000_000
        return value to elapsed
    }
}
