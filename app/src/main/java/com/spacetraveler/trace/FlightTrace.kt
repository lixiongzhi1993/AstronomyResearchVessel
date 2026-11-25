package com.spacetraveler.trace

import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 飞行追踪日志的**唯一开关与出口**。
 *
 * ## 它解决什么问题
 *
 * 跃迁 / 自动驾驶 / 导航球的问题只在"一整段流程跑完之后"才看得出来
 * （例如"几次跃迁后目标光点偏离准心"），而 logcat 里原有的产品日志是**按模块**散开的：
 * 想知道"这一趟切了几次天球、换了几次挡、锁的是哪颗星系"，只能人工翻几千行。
 *
 * 本对象提供一条**带会话时钟与计数**的通道，只给诊断用：
 *
 * ```
 * TRACE [  12.345s] [SKY   ] 剖面 HOME → PROCEDURAL 原因=抵达 …
 * TRACE [  12.900s] [TIER  ] 换挡 SUBLIGHT → SUPERCRUISE 原因=OVERDRIVE_UPSHIFT …
 * ```
 *
 * ## 开关三层（从外到内）
 *
 * | 层 | 位置 | 作用 |
 * | --- | --- | --- |
 * | 编译期 | [ENABLE_FLIGHT_TRACE] | `false` 时所有探针分支被内联删除，产品包零残留 |
 * | 运行时 | [enabled] | `log off` 后探针不取字符串、不计数、不写 logcat |
 * | 会话 | [resetCounters] | 清空计数，不关通道（便于"跑一趟 → 看汇总"） |
 *
 * 默认关闭：这个通道是取证工具，产品正常游玩不应该被它刷屏。
 *
 * ## 为什么探针用 `inline fun` + lambda
 *
 * 探针遍布每帧路径（导航球、自动驾驶转向）。若消息参数是 `String`，关掉日志之后
 * 仍然会为每一帧付一次 `String.format`。`inline` 把 lambda 内联，`enabled == false`
 * 时在构造字符串之前就返回，代价只剩一次 volatile 读。
 *
 * ## 关闭 / 删除
 *
 * 所有调用点都带 `// TRACE-PROBE(<编号>)` 注释，编号与
 * [`docs/design/flight-trace.md`](../../../../../../docs/design/flight-trace.md)
 * 的探针表一一对应。上线前把 [ENABLE_FLIGHT_TRACE] 置 `false` 即可（推荐），
 * 也可以按编号逐个删除调用点。
 */
object FlightTrace {

    /** logcat 标签。与产品日志的 `SpaceTraveler` 分开，取证时只过滤这一条。 */
    const val TAG = "ST-TRACE"

    /**
     * 编译期总开关。
     *
     * `true` = 探针代码参与编译（默认关闭运行时通道，不刷屏）。
     * `false` = 所有 `FlightTrace.event/line` 调用被内联成空操作，产品包里没有诊断开销。
     *
     * 上线前必须置 `false`，然后重编。它不是一个"看起来应该关"的开关：
     * 探针分散在十几个文件里，只靠逐个删除一定会漏。
     */
    const val ENABLE_FLIGHT_TRACE = true

    /**
     * 运行时开关：`log on` / `log off` 写它。
     *
     * `@Volatile`：调试指令在帧线程写，后台烘焙线程（天图完成）也会读。
     */
    @Volatile
    var enabled: Boolean = false
        private set

    /**
     * 日志出口。单测替换成收集器即可断言"关掉时一行都不产生"。
     *
     * 参数是**已经格式化好的整行**（不含 logcat 标签）。
     */
    @Volatile
    var sink: (String) -> Unit = { line -> Log.i(TAG, line) }

    /** 计数键 → 次数。只在 [enabled] 为真时累加。 */
    private val counters = ConcurrentHashMap<String, AtomicInteger>()

    /** 本次会话开始时刻（[System.nanoTime]）；[resetCounters] 与开启时重置。 */
    @Volatile
    private var sessionStartNanos: Long = System.nanoTime()

    /**
     * 打开 / 关闭通道。
     *
     * 打开时重置会话时钟（但**不清计数**：`log off` → `log on` 应能接着看累计）；
     * 关闭时先把汇总写出去，免得"关掉之后才知道跑了几次换挡"。
     *
     * @param on 是否打开
     * @param reason 触发来源（只进日志，例如 `指令`）
     * @return 一行给人看的回执
     */
    fun setEnabled(on: Boolean, reason: String): String {
        if (on == enabled) return if (on) "TRACE：本来就开着 · ${statusLine()}" else "TRACE：本来就关着"
        if (on) {
            sessionStartNanos = System.nanoTime()
            enabled = true
            emitDirect("TRACE 会话开始（$reason）$KIND_HINT")
        } else {
            emitDirect("TRACE 会话结束 · 会话=${formatSeconds(elapsedSeconds())} · ${summaryLine()}")
            enabled = false
        }
        return statusLine()
    }

    /** 清空计数与会话时钟（不改变开关）。 */
    fun resetCounters() {
        counters.clear()
        sessionStartNanos = System.nanoTime()
        if (enabled) emitDirect("TRACE 计数已清零（会话时钟同步重置）")
    }

    /**
     * 给某个事件计数（不写日志）。
     *
     * 只在 [enabled] 时累加：关掉通道意味着"不采集"，否则 `log status` 会显示
     * 一段没人看过的统计，反而让人以为当时开了日志。
     */
    fun mark(counterKey: String) {
        if (!ENABLE_FLIGHT_TRACE || !enabled) return
        counters.computeIfAbsent(counterKey) { AtomicInteger(0) }.incrementAndGet()
    }

    /** 写一行已经格式化好的消息（内部用；探针请用 [event] / [line]）。 */
    fun emit(channel: TraceChannel, message: String) {
        if (!ENABLE_FLIGHT_TRACE || !enabled) return
        emitDirect("[${channel.label.padEnd(6)}] $message")
    }

    /**
     * 记一个**带计数**的事件。
     *
     * @param channel 通道（决定日志里的前缀）
     * @param counterKey [TraceCounters] 的键；`null` = 只写日志不计数
     * @param message 消息构造器；通道关闭时**不会执行**
     */
    inline fun event(channel: TraceChannel, counterKey: String? = null, message: () -> String) {
        if (!ENABLE_FLIGHT_TRACE || !enabled) return
        if (counterKey != null) mark(counterKey)
        emit(channel, message())
    }

    /**
     * 记一行**不计数**的过程日志（倒计时、转向读数等高频信息）。
     *
     * 关闭时同样不会构造字符串。
     */
    inline fun line(channel: TraceChannel, message: () -> String) {
        if (!ENABLE_FLIGHT_TRACE || !enabled) return
        emit(channel, message())
    }

    /** 某个计数键的当前值；没记过为 0。 */
    fun counterOf(counterKey: String): Int = counters[counterKey]?.get() ?: 0

    /** 当前会话已经过的秒数（关掉时也会继续走，便于"开之前跑了多久"）。 */
    fun elapsedSeconds(): Double = (System.nanoTime() - sessionStartNanos) / 1_000_000_000.0

    /**
     * 非零计数的一行汇总，例如：
     * `跃迁相位=4 航点降档=2 换挡=9 天空球切换=3 换天提交=2`.
     */
    fun summaryLine(): String {
        val parts =
            TraceCounters.ORDER.mapNotNull { (key, label) ->
                val value = counterOf(key)
                if (value <= 0) null else "$label=$value"
            }
        return if (parts.isEmpty()) "计数=空" else parts.joinToString(separator = " ")
    }

    /** `log status` 的整行回执。 */
    fun statusLine(): String =
        "TRACE：${if (enabled) "开" else "关"} · 会话=${formatSeconds(elapsedSeconds())} · ${summaryLine()}"

    // ---- 内部 ----

    /** 不受 [enabled] 门控的直接输出：只给开关自身的"开始 / 结束"用。 */
    private fun emitDirect(message: String) {
        if (!ENABLE_FLIGHT_TRACE) return
        val line = "[%8.3fs] %s".format(Locale.US, elapsedSeconds(), message)
        runCatching { sink(line) }
    }

    private fun formatSeconds(seconds: Double): String =
        if (!seconds.isFinite()) "—" else "%.1fs".format(Locale.US, seconds)

    /** 开启时附在头行后面，提醒"这条日志不是产品日志"。 */
    private const val KIND_HINT =
        " · 探针位置见 docs/design/flight-trace.md；上线前置 FlightTrace.ENABLE_FLIGHT_TRACE=false"
}

/**
 * 追踪通道。标签只影响日志可读性，不影响开关粒度（当前是单总开关）。
 */
enum class TraceChannel(val label: String) {

    /** 跃迁相位、倒计时、窗口、航点降档。 */
    WARP("WARP"),

    /** 窗外剖面 / 换天 / 虚空星系层。 */
    SKY("SKY"),

    /** 星系 3D 模型与内部天图。 */
    GALAXY("GALAXY"),

    /** 档位迁移。 */
    TIER("TIER"),

    /** 导航球目标光点 / 准星坐标与自动驾驶转向。 */
    NAV("NAV"),

    /** 航线执行器事件。 */
    ROUTE("ROUTE"),

    /** 降落请求 / 停靠。 */
    LAND("LAND"),
}
