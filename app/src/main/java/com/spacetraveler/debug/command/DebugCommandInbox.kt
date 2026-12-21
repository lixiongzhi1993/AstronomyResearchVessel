package com.spacetraveler.debug.command

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 一条已经投递、等着帧循环执行的指令（连同它要回传的结果）。
 *
 * ## 为什么需要它
 *
 * 指令真正的执行者是帧循环，而发指令的人在网络线程上。没有回执通道时，
 * HTTP 只能答「已排队」，宿主机脚本必须再去 `logcat` 里捞结果 —— 脚本里调一次、
 * 读一次日志，来回两趟，验证一条摆位要写两条命令。
 *
 * 有了回执，`status` 这类查询可以**同步**返回真正的状态，脚本一行拿到答案。
 *
 * ## 线程约定
 *
 * - [complete] 只在帧循环线程调，且只调一次（[DebugCommandInbox.drain] 保证每条只被取走一次）
 * - [awaitResult] 在网络线程调，超时就返回 `null`，**不能**无限等：
 *   窗口失焦 / 场景拆掉时帧循环会停，无超时会把网络线程挂死
 *
 * @param command 要执行的指令；不可变，投递后不再被修改
 */
class DebugCommandRequest(
    val command: DebugCommand,
) {

    /** 关一次即"结果已写入"。`CountDownLatch` 而不是轮询：网络线程不该空转。 */
    private val completion = CountDownLatch(1)

    /** 帧循环写入的一行结果；`null` = 还没执行。 */
    @Volatile
    private var resultText: String? = null

    /** 帧循环执行完后调用，写入结果并唤醒等待方。重复调用只有第一次生效。 */
    fun complete(result: String) {
        if (completion.count == 0L) return
        resultText = result
        completion.countDown()
    }

    /**
     * 等待帧循环执行完。
     *
     * @param timeoutMs 最长等待毫秒数（见 [DebugCommandInbox.DEFAULT_EXECUTION_TIMEOUT_MS]）
     * @return 一行结果；超时（还没执行）返回 `null`
     */
    fun awaitResult(timeoutMs: Long = DebugCommandInbox.DEFAULT_EXECUTION_TIMEOUT_MS): String? {
        if (completion.await(timeoutMs, TimeUnit.MILLISECONDS)) return resultText
        return null
    }
}

/**
 * 调试指令的**线程交界**：网络线程只往这里放，帧循环只从这里取。
 *
 * ## 为什么必须有一个队列
 *
 * 指令改的是飞行状态与场景实体（`FlightSession` / `PortholeSpace` 都是单写者的），
 * 在 HTTP 线程里直接调它们会与帧循环并发写同一份状态 —— 典型的偶发崩溃与
 * "改了但下一帧又被覆盖"的来源。队列把跨线程的部分压缩成"投递一个不可变值"。
 *
 * ## 为什么无界
 *
 * 调试通道是人在敲，不是数据流。设上限反而要处理"队列满"这一条几乎不会发生的分支；
 * 真正的保护在 `drain()`：一次取走全部，处理完立刻为空。
 */
class DebugCommandInbox {

    private val pending = ConcurrentLinkedQueue<DebugCommandRequest>()

    /** 排队的指令条数（`/cmd` 的响应里回显，便于判断"发了但没人取"）。 */
    val pendingCount: Int
        get() = pending.size

    /**
     * 投递一条指令（任意线程可调）。
     *
     * @param command 已经解析成功的指令；不可变，投递后不再被修改
     * @return 回执句柄；想同步拿结果就调 [DebugCommandRequest.awaitResult]
     */
    fun submit(command: DebugCommand): DebugCommandRequest {
        val request = DebugCommandRequest(command)
        pending.add(request)
        return request
    }

    /**
     * 取走当前排队的全部指令（只在帧循环线程调用）。
     *
     * @return 按投递顺序排列的回执；没有时返回空列表（不要返回 `null`，调用方要 forEach）
     */
    fun drain(): List<DebugCommandRequest> {
        if (pending.isEmpty()) return emptyList()
        val drained = ArrayList<DebugCommandRequest>(pending.size)
        while (true) {
            val next = pending.poll() ?: break
            drained.add(next)
        }
        return drained
    }

    companion object {
        /**
         * 网络线程等回执的默认上限（毫秒）。
         *
         * 1800：模拟器上帧循环通常 3–5 帧内就消费掉（每帧 11–30 ms），
         * 1.8 s 足够覆盖"刚切窗后第一帧较慢"的情况；同时**明显小于**宿主脚本的
         * 8 s 超时，超时能返回一句可读的"未执行"而不是让脚本一直挂着。
         */
        const val DEFAULT_EXECUTION_TIMEOUT_MS = 1_800L
    }
}
