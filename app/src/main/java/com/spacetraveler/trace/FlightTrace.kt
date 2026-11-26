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

    /**
     * 通道掩码：`null` = 全部通道都输出；非 `null` 时只有集合内的通道输出。
     *
     * 为什么需要它：全流程取证时 `NAV` 的 1 Hz 采样会把几十行流程证据淹掉；
     * `log only flow,land` 只留下要判的那几段，日志可以整段贴进 bug 记录。
     * 它**不改**探针是否被调用，只改出口（与 [enabled] 的语义分层）。
     */
    @Volatile
    private var channelMask: Set<TraceChannel>? = null

    /** 计数键 → 次数。只在 [enabled] 为真时累加。 */
    private val counters = ConcurrentHashMap<String, AtomicInteger>()

    /**
     * 节流游标：节流键 → 上次输出的 [System.nanoTime]。
     *
     * 只给 [lineThrottled] 用。与计数分开存：计数是"发生过几次"，游标是"上一次什么时候说"。
     */
    private val throttleNanos = ConcurrentHashMap<String, Long>()

    /** 本次会话开始时刻（[System.nanoTime]）；[resetCounters] 与开启时重置。 */
    @Volatile
    private var sessionStartNanos: Long = System.nanoTime()

    /**
     * 第几次 `log on`（从 1 起）。每开一次通道 +1，并写进 `FLOW` 行。
     *
     * 为什么要它：同一次安装里常会跑多趟流程（先试跃迁、再试降落），
     * 日志文件里两趟的 `WARP_CHARGE` 会混在一起。`run=2` 让脚本能只判最后一趟，
     * 也让人一眼看出"这段到底是第几趟"。
     */
    @Volatile
    private var sessionSerial: Int = 0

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
            sessionSerial++
            sessionStartNanos = System.nanoTime()
            enabled = true
            emitDirect("TRACE 会话开始#$sessionSerial（$reason）$KIND_HINT")
        } else {
            emitDirect("TRACE 会话结束#$sessionSerial · 会话=${formatSeconds(elapsedSeconds())} · ${summaryLine()}")
            enabled = false
        }
        return statusLine()
    }

    /** 清空计数、节流游标与会话时钟（不改变开关，也不改通道掩码）。 */
    fun resetCounters() {
        counters.clear()
        throttleNanos.clear()
        sessionStartNanos = System.nanoTime()
        if (enabled) emitDirect("TRACE 计数已清零（会话时钟同步重置）")
    }

    /**
     * 设置通道掩码。
     *
     * @param channels `null` = 全部通道；空集合同于"只剩开关自身的头尾两行"
     * @param reason 触发来源（只进日志）
     * @return 一行给人看的回执（含当前掩码）
     */
    fun setChannels(channels: Set<TraceChannel>?, reason: String): String {
        channelMask = channels?.takeIf { it.isNotEmpty() }
        if (enabled) emitDirect("TRACE 通道掩码（$reason）：${channelsLine()}")
        return statusLine()
    }

    /** 某通道当前是否会输出（受 [enabled] 与通道掩码共同决定）。 */
    fun isChannelEnabled(channel: TraceChannel): Boolean {
        if (!enabled) return false
        val mask = channelMask ?: return true
        return mask.contains(channel)
    }

    /** 通道掩码的可读描述（`全部` 或逗号分隔的标签）。 */
    fun channelsLine(): String {
        val mask = channelMask ?: return "全部"
        return TraceChannel.entries.filter { it in mask }.joinToString(separator = ",") { it.label }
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

    /** 写一行已经格式化好的消息（内部用；探针请用 [event] / [line] / [flow]）。 */
    fun emit(channel: TraceChannel, message: String) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(channel)) return
        emitDirect("[${channel.label.padEnd(6)}] $message")
    }

    /**
     * 记一个**带计数**的事件。
     *
     * @param channel 通道（决定日志里的前缀，也决定通道掩码是否放行）
     * @param counterKey [TraceCounters] 的键；`null` = 只写日志不计数
     * @param message 消息构造器；通道关闭时**不会执行**
     */
    inline fun event(channel: TraceChannel, counterKey: String? = null, message: () -> String) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(channel)) return
        if (counterKey != null) mark(counterKey)
        emit(channel, message())
    }

    /**
     * 记一行**不计数**的过程日志（倒计时、转向读数等高频信息）。
     *
     * 关闭时同样不会构造字符串。
     */
    inline fun line(channel: TraceChannel, message: () -> String) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(channel)) return
        emit(channel, message())
    }

    /**
     * 记一行**全流程阶段**日志（`FLOW` 通道，机器可读）。
     *
     * 固定格式：
     *
     * ```
     * [ 12.345s] [FLOW  ] FLOW run=1 stage=WARP_CHARGE order=30 step=ENTER 目标=… 档位=…
     * ```
     *
     * `stage` / `step` 是**稳定令牌**（英文大写），后面的 `key=value` 是给人看的读数。
     * [`tools/debug/flow-check.ps1`] 只解析 `stage=` / `step=` / `run=` 三段，
     * 所以**不要**把关键信息只写进中文正文。
     *
     * @param stage 流程阶段（见 [FlowStage]）
     * @param step 这一段里发生了什么（`ENTER` / `EXIT` / `OK` / `REJECT` / `STALL` …）
     * @param counterKey 需要累计时给 [TraceCounters] 的键
     * @param detail 附带的读数（`key=value`，空格分隔；空串 = 不带）
     */
    inline fun flow(
        stage: FlowStage,
        step: String,
        counterKey: String? = null,
        detail: () -> String = { "" },
    ) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(TraceChannel.FLOW)) return
        if (counterKey != null) mark(counterKey)
        emitFlow(stage, step, detail())
    }

    /** [flow] 的出口（`inline` 调用方无法直接碰私有时序，故单独一个公开函数）。 */
    fun emitFlow(stage: FlowStage, step: String, detail: String) {
        // 格式只在这里出一次：脚本判据与单测都依赖同一份 [FlowLineFormat]
        emit(TraceChannel.FLOW, FlowLineFormat.format(sessionSerial, stage, step, detail))
    }

    /**
     * 记一行**闸门判定**（`GATE` 通道）：接管门 / 地板 / 输入闸 / 停靠锁这一类的"放行还是拒绝"。
     *
     * 为什么不用 [line]：这类行的价值全在 `pass=true|false` 这个机器可读位上，
     * 混在自由文本里脚本判不了。
     *
     * @param gate 闸门名（稳定令牌，例如 `T2_TAKEOVER` / `T3_TAKEOVER` / `FLOOR_RESET`）
     * @param pass `true` = 放行 / 接管 / 刷回；`false` = 拒绝 / 未就绪 / 不刷回
     * @param detail 读数（`key=value`）
     */
    inline fun gate(gate: String, pass: Boolean, detail: () -> String) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(TraceChannel.GATE)) return
        val tail = detail()
        emit(
            TraceChannel.GATE,
            "GATE name=$gate pass=$pass" + if (tail.isEmpty()) "" else " $tail",
        )
    }

    /**
     * 节流版 [gate]：同一个 [key] 在 [intervalSeconds] 内只输出一次。
     *
     * ## 为什么需要它
     *
     * 闸门是**逐帧**判定的（地板刷回每帧都算），一旦进入"每帧都拒"的病态状态，
     * 不节流就会一秒钟刷十几行（实测 `FLOOR_RESET pass=true` 3.5 分钟 2 332 行），
     * 把 logcat 环形缓冲里其它证据冲掉 —— 与 BUG-0183 同一种伤害。
     * 但闸门的 `pass=` 位必须保留，所以不能用 [lineThrottled] 改写通道。
     *
     * @param gate 闸门名（稳定令牌）
     * @param pass `true` = 放行 / 接管 / 刷回；`false` = 拒绝 / 未就绪 / 不刷回
     * @param key 节流键（**必须**区分天体 / 阶段，否则一个游标会吃掉另一处的行）
     * @param intervalSeconds 最小间隔（秒，≤ 0 = 不节流）
     * @param detail 读数（`key=value`；被节流掉时**不会执行**）
     */
    inline fun gateThrottled(
        gate: String,
        pass: Boolean,
        key: String,
        intervalSeconds: Double,
        detail: () -> String,
    ) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(TraceChannel.GATE)) return
        // 先判节流再拼读数：被节流掉的那些帧不该再付出字符串拼接的代价
        if (!passThrottle(key, intervalSeconds, System.nanoTime())) return
        val tail = detail()
        emit(
            TraceChannel.GATE,
            "GATE name=$gate pass=$pass" + if (tail.isEmpty()) "" else " $tail",
        )
    }

    /**
     * 节流写一行：同一个 [key] 在 [intervalSeconds] 内只输出一次。
     *
     * 用于"每帧都在算、但只想每几秒看一次"的读数（地形流送计数、地面闸门复查）。
     * 节流游标存在 [throttleNanos]，[resetCounters] 会一起清空。
     *
     * @param key 节流键（**必须**区分天体 / 阶段，否则两处共用一个游标会互相吃掉）
     * @param intervalSeconds 最小间隔（秒，≤ 0 = 不节流）
     * @param nowNanos 当前时刻（默认真实时钟；单测注入固定值）
     * @param message 消息构造器（被节流掉时**不会执行**）
     */
    inline fun lineThrottled(
        key: String,
        intervalSeconds: Double,
        channel: TraceChannel,
        nowNanos: Long = System.nanoTime(),
        message: () -> String,
    ) {
        if (!ENABLE_FLIGHT_TRACE || !isChannelEnabled(channel)) return
        if (!passThrottle(key, intervalSeconds, nowNanos)) return
        emit(channel, message())
    }

    /**
     * 节流判据（[lineThrottled] 的公开入口，供 `inline` 调用）。
     *
     * @return `true` = 本次应当输出
     */
    fun passThrottle(key: String, intervalSeconds: Double, nowNanos: Long): Boolean {
        if (intervalSeconds <= 0.0) return true
        val intervalNanos = (intervalSeconds * 1_000_000_000.0).toLong()
        val previous = throttleNanos[key]
        if (previous != null && nowNanos - previous < intervalNanos) return false
        throttleNanos[key] = nowNanos
        return true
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
        "TRACE：${if (enabled) "开" else "关"} · 会话=${formatSeconds(elapsedSeconds())}" +
            " · 趟=$sessionSerial · 通道=${channelsLine()} · ${summaryLine()}"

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
 * 追踪通道。标签只影响日志可读性与**通道掩码**（`log only flow,land`），不影响探针是否被调用。
 */
enum class TraceChannel(val label: String) {

    /**
     * **全流程阶段**（机器可读）：`FLOW stage=<令牌> step=<动作> …`。
     *
     * 只由 [FlightTrace.flow] 写，令牌见 [FlowStage]。这是
     * [`tools/debug/flow-check.ps1`] 的唯一判据来源。
     */
    FLOW("FLOW"),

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

    /**
     * **状态变更**：模式切换、锁存、姿态所有权、输入闸。
     *
     * 与 `FLOW` 的分工：`FLOW` 说"流程走到哪一段"，本通道说"哪个开关被谁改了"。
     */
    STATE("STATE"),

    /**
     * **闸门判定**：放行 / 拒绝，带 `pass=true|false`。
     *
     * 接管门（T2 / T3）、地板刷回、停靠输入闸都走它。拒绝原因此前只能读自由文本，
     * 脚本判不了。
     */
    GATE("GATE"),

    /** **画面渲染**：这一帧窗外到底画了什么（T2 窗面 / T3 地形 / 穹顶 / 云 / 太阳盘）。 */
    RENDER("RENDER"),

    /** **模型与贴图生成**：天图烘焙、地形分块、云穹顶、资源就绪与耗时。 */
    MODEL("MODEL"),
}

/**
 * 一次 `FLOW` 事件在**人读日志**里的样子（单测与文档共用这一份口径）。
 *
 * 放在这里而不是散在调用点：格式一改，脚本与测试同时失效是最难查的那类回归。
 */
object FlowLineFormat {

    /**
     * 拼一行 `FLOW` 正文（不含 `[FLOW]` 前缀与时间）。
     *
     * @param run 第几趟（`log on` 的序号）
     * @param stage 流程阶段
     * @param step 动作令牌
     * @param detail 读数（空串 = 不带）
     */
    fun format(
        run: Int,
        stage: FlowStage,
        step: String,
        detail: String,
    ): String =
        "FLOW run=$run stage=${stage.token} order=${stage.order} step=$step" +
            if (detail.isEmpty()) "" else " $detail"
}
