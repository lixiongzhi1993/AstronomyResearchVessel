package com.spacetraveler.platform

import android.os.Trace

/**
 * 给一帧里的关键子步骤打 Perfetto / Systrace 切片。
 *
 * ## 为什么需要它（官方依据）
 *
 * 官方 `performance-optimization.md`「识别性能问题」原文：
 * > 你甚至可以使用 Android 提供的 Trace API 添加自己的 Trace 记录，
 * > 分析 app 中重要过程的运行时长与状态。
 *
 * 我们每帧要做的事全挤在**一个** `withFrameNanos` 回调里
 * （`content/UniverseStage.kt` 的帧循环 → `PortholeEditorHost.advanceFlight`）。
 * 不打点的话，在 Perfetto 上它只是**一个没有内部结构的 Slice**：
 * 看到"这一帧 22 ms"也回答不了"这 22 ms 是我们的动力学、写 ECS，还是在等引擎"。
 *
 * 官方另有两条经验依赖这个能力：
 * - `map-frame-producers-and-rendering-handoffs`：不要从回调名推断渲染归属；
 * - `app-producer-lateness-causes-spatialruntime-backpressure`：
 *   必须先确认"我们提交晚"还是"引擎在等我们"。
 *
 * ## 为什么不查 `BuildConfig.DEBUG`
 *
 * 这是刻意的：
 * 1. 本工程的 `build.gradle.kts` **没有开** `buildFeatures { buildConfig = true }`，
 *    引 `BuildConfig` 会编译不过；为了一个埋点去开它是一个不成比例的改动。
 * 2. Android 的 `Trace.beginSection` 在未抓取时是近乎零成本的空操作，
 *    而 release 上恰恰是最需要抓真机数据的时候（性能问题只在真机上出现）。
 *
 * 所以用编译期常量 [ENABLE_PERF_TRACE] 做闸门：`const val` 会被内联，
 * 置 `false` 时整个分支被编译器删掉，**零残留**。
 *
 * ## 用法
 *
 * ```kotlin
 * perfTrace("ST/advanceSession") { advanceSession(session, deltaSeconds) }
 * val offset = perfTrace("ST/updateShake") { updateShake(...); cockpitShake.offset }
 * ```
 *
 * 泛型返回是有意的：很多子步骤本身要产出值（下一阶段的输入），
 * 若只能返回 `Unit`，调用点就得先在外层声明 `var`，多一次赋值且容易写错顺序。
 *
 * @param sectionName 切片名；**必须 ≤ 127 字符**（平台限制，超了会抛异常）
 * @param block 要测的代码块
 * @return `block` 的返回值（关掉切片时同样返回）
 */
inline fun <T> perfTrace(sectionName: String, block: () -> T): T {
    if (!ENABLE_PERF_TRACE && !ENABLE_FRAME_SECTIONS) return block()
    if (ENABLE_PERF_TRACE) Trace.beginSection(sectionName)
    val startNanos = if (ENABLE_FRAME_SECTIONS) System.nanoTime() else 0L
    return try {
        block()
    } finally {
        // 必须在 finally 里：块内抛异常时若漏掉 endSection，后续所有切片都会错位嵌套
        if (ENABLE_PERF_TRACE) Trace.endSection()
        // 自计时是为了**不用抓 Perfetto** 也能在 logcat 里看到"哪一段慢"：
        // 模拟器上抓 trace 再解析的成本远高于打一行日志
        if (ENABLE_FRAME_SECTIONS) FrameSectionRecorder.add(sectionName, System.nanoTime() - startNanos)
    }
}

/**
 * 帧切片耗时累计器（只在 [ENABLE_FRAME_SECTIONS] 打开时工作）。
 *
 * 每帧开始前 [reset]，帧结束时 [drainTopSections] 取走"最贵的几段"写进慢帧日志。
 * 按帧记录首次出现的顺序。表与计数槽跨帧复用，避免每次采样分配包装 Long。
 */
object FrameSectionRecorder {
    // 代理采样也会从工作线程调用 perfTrace。只统计实际开启这一帧的线程。
    private class Section(val name: String) {
        var nanos = 0L
        var active = false
    }

    private class Frame {
        val known = HashMap<String, Section>()
        val ordered = ArrayList<Section>()

        fun clear() {
            for (i in ordered.indices) {
                ordered[i].active = false
                ordered[i].nanos = 0L
            }
            ordered.clear()
            // 常规标签只有几十个。防止新探针引入动态标签并长期持有名称。
            if (known.size > 256) known.clear()
        }
    }

    private val frames = ThreadLocal<Frame>()

    fun reset() {
        val frame = frames.get()
        if (frame == null) frames.set(Frame()) else frame.clear()
    }

    fun add(sectionName: String, nanos: Long) {
        val frame = frames.get() ?: return
        val section = frame.known.getOrPut(sectionName) { Section(sectionName) }
        if (!section.active) {
            section.active = true
            frame.ordered.add(section)
        }
        section.nanos += nanos
    }

    /**
     * 取走本帧最贵的 [count] 段，格式化成 `名=毫秒` 用顿号连接。
     *
     * @param count 最多返回几段
     * @return 形如 `ST/followEye=2100ms、ST/windowCull=12ms` 的字符串；没有记录时返回空串
     */
    fun drainTopSections(count: Int): String =
        frames.get()?.ordered.orEmpty()
            .sortedByDescending { it.nanos }
            .take(count)
            .joinToString("、") { "${"%.0f".format(it.nanos / 1_000_000f)}ms@${it.name}" }

    /**
     * 遍历**本帧**已登记的切片（不排序、不复制、不取走）。
     *
     * 给 `debug/perf/SectionMeter` 做逐组件常驻统计用：它每帧末尾把这里的
     * (名字, 纳秒) 追加进各自的环形缓冲。用回调而不是返回 `Map`，是为了不在
     * 每帧都复制一份 60 多项的映射（60 Hz 下那会是每秒 150 KB 级的垃圾）。
     *
     * 调用方**不要**在回调里修改本对象。
     *
     * @param block 每段回调一次：切片名与耗时（纳秒）
     */
    fun forEachSection(block: (sectionName: String, nanos: Long) -> Unit) {
        val ordered = frames.get()?.ordered ?: return
        for (i in ordered.indices) {
            val section = ordered[i]
            block(section.name, section.nanos)
        }
    }
}

/**
 * 性能切片总开关。
 *
 * `true` = 每帧多几次 `atrace` 调用（未抓取时约几十纳秒量级）。
 * 需要做"绝对干净"的对比测量时置 `false` 重编，平时保持 `true`。
 */
const val ENABLE_PERF_TRACE = true

/**
 * 帧切片自计时开关。
 *
 * `true` = 每个 `perfTrace` 多两次 `System.nanoTime()`（每帧几十段，合计 < 10 µs），
 * 换取**不抓 Perfetto 也能在 logcat 看到慢在哪一段**。定位完性能问题后置 `false`。
 */
const val ENABLE_FRAME_SECTIONS = true
