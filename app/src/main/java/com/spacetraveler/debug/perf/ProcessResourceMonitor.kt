package com.spacetraveler.debug.perf

import android.os.Debug
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * **本进程**的 CPU / 内存 / GPU 读数采样器（只在可调试包里由调试通道启动）。
 *
 * ## 它解决什么问题
 *
 * 「App 对系统资源的消耗」在模拟器上没有现成读数：`dumpsys gfxinfo` 对空间应用是
 * 0 帧 + 4950 ms（KB C43），`dumpsys meminfo` 只能从宿主机敲、且看不到"这一秒"的变化。
 * 这里在应用内固定每秒读一次 `/proc` 与 `Debug.MemoryInfo`，把**跨窗口的增量**算成
 * CPU%，`res` 指令随时取最近一份快照 + 峰值，不需要在宿主机上反复敲命令。
 *
 * ## 为什么是后台线程而不是"指令里现采"
 *
 * 指令在帧循环里执行、HTTP 端只等 1.8 s（见 `DebugCommandInbox`）；在帧循环里
 * `sleep(1000)` 会把这一帧卡住、还会被误读成应用的帧耗时。采样放独立守护线程，
 * 指令只读一份已经算好的快照，零阻塞。
 *
 * ## 三个量分别怎么来
 *
 * | 量 | 来源 | 口径 |
 * | --- | --- | --- |
 * | CPU | `/proc/self/stat` 的 `utime+stime` 增量 ÷ 墙钟窗口 | 100% = **一个核跑满**；再除核数得到"占整机" |
 * | 内存 | `Debug.getMemoryInfo` + `/proc/self/status` | PSS（可回收部分已折算）与 RSS（实际驻留）；`VmHWM` 是峰值 |
 * | GPU | 厂商 sysfs 节点（kgsl / mali / gpu_busy） | 模拟器**没有这些节点**，只能报"不可用"，见 [GPU_BUSY_PATHS] |
 *
 * ## 线程模型
 *
 * [start] 起一条守护线程，[stop] 置位后自然退出；采样结果写在 `@Volatile` 的
 * [latest] 里，指令线程只读它。没有任何锁跨线程传递。
 */
object ProcessResourceMonitor {

    /** 与其它调试日志同一个标签，方便一次 `adb logcat -s SpaceTraveler` 过滤。 */
    private const val TAG = "SpaceTraveler"

    /** 采样窗口（毫秒）：1 s 与"看当前消耗"的直觉一致，也足够让 CPU 增量脱离噪声。 */
    private const val SAMPLE_WINDOW_MS = 1_000L

    /** 统计里列几条最热的线程（够定位"谁在吃 CPU"，又不至于一行太长）。 */
    private const val TOP_THREAD_COUNT = 5

    /**
     * 每隔几个采样窗口做一次**线程级**统计。
     *
     * 5：在模拟器上逐个读 50+ 个 `/proc/self/task/<tid>` 文件实测能把采样线程自己推到
     * 单核的约 4%（与 `top -H` 的 `process-resourc` 一列对照），而"哪个线程最热"
     * 不需要 1 s 的粒度。5 s 一次把这个开销摊到 ~0.8%，同时仍能看见瞬时热点。
     */
    private const val THREAD_SAMPLE_EVERY_WINDOWS = 5

    /**
     * 可能的 GPU 占用节点（按顺序尝试）。
     *
     * 这些是**厂商私有接口**，Android 没有统一的 GPU 利用率 API：
     * - Qualcomm：`/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage`（百分比）、`gpubusy`（busy/total 两个数）
     * - Mali：`/sys/class/misc/mali0/device/utilisation`
     * - 通用内核驱动：`/sys/kernel/gpu/gpu_busy`
     *
     * 模拟器（ranchu / goldfish）一个都没有 —— 实测 `ls /sys/class/kgsl` 为空。
     * 所以这里**只报事实**：读得到就给百分比与节点名，读不到就写"不可用"，
     * 不拿帧率倒推一个假的 GPU 数字。
     */
    private val GPU_BUSY_PATHS = listOf(
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/gpubusy",
        "/sys/class/misc/mali0/device/utilisation",
        "/sys/kernel/gpu/gpu_busy",
        "/sys/kernel/gpu/gpu_utilization",
    )

    /** 上一次采样结果；`null` = 还没采满一个窗口（启动后 1 s 内）。只由采样线程写。 */
    @Volatile
    private var latest: ResourceSnapshot? = null

    /** 采样线程；`null` = 没在跑。 */
    private var samplerThread: Thread? = null

    /**
     * 采样代次：`start()` 自增、`stop()` 也自增。
     *
     * 用它而不是一个 `running` 布尔：`stop()` 之后马上又 `start()` 时（Stage 拆了又建），
     * 旧线程可能还没醒来；代次不同它就不会继续往 [latest] 里写另一段会话的数据。
     */
    @Volatile
    private var generation = 0

    /** 清峰值请求（跨线程只传"请清零"这个事实，峰值本身仍只有采样线程写）。 */
    @Volatile
    private var resetPending = false

    /** 监视器启动以来的峰值（只由采样线程写，随快照一起发布）。 */
    private var peakCpuPercentOfOneCore = 0f
    private var peakTotalPssMb = 0f
    private var peakRssMb = 0f
    private var peakThreadCount = 0
    private var peakFrameIntervalMs = 0f

    /**
     * 启动采样（**幂等**）。
     *
     * 只在 `FLAG_DEBUGGABLE` 的包里由组合根调用：release 包不该有一条每秒读 `/proc` 的线程。
     */
    @Synchronized
    fun start() {
        if (samplerThread != null) return
        val currentGeneration = ++generation
        samplerThread =
            Thread({ sampleLoop(currentGeneration) }, "process-resource-monitor").apply {
                isDaemon = true
                start()
            }
        Log.i(TAG, "RES: 资源监视器已启动（窗口=${SAMPLE_WINDOW_MS} ms）")
    }

    /** 停止采样（**幂等**；Stage 拆掉时由组合根调用）。 */
    @Synchronized
    fun stop() {
        generation++
        samplerThread = null
        latest = null
    }

    /**
     * 一行一份的读数（`res` 指令的响应正文）。
     *
     * 没有快照时如实说明"还在采第一个窗口"，不返回全 0 —— 全 0 会被当成"应用不耗资源"。
     */
    fun describe(): String {
        val snapshot = latest ?: return "RES: 还在采第一个窗口（${SAMPLE_WINDOW_MS} ms），稍后再发一次 res"
        return snapshot.describe()
    }

    /** 清空峰值与帧统计（`res reset`）：重新开一段统计，不让上一段的启动峰值污染结论。 */
    fun resetPeaks() {
        // 峰值只有采样线程能写，这里只置一个请求位；它在下一个窗口开始时清零
        resetPending = true
        FrameBudgetMeter.reset()
        Log.i(TAG, "RES: 已请求清零峰值与帧统计（下一个采样窗口生效）")
    }

    /** 采样主循环：读一次 → 等一个窗口 → 再读一次算增量。异常一律吞掉，监视器不能拖垮应用。 */
    private fun sampleLoop(sessionGeneration: Int) {
        var previousProcessTicks = runCatching { readProcessTicks() }.getOrNull() ?: 0L
        var previousNanos = System.nanoTime()
        // 线程级统计每 N 个窗口采一次：在模拟器上逐个读 50+ 个 /proc 文件的成本实测可达
        // 单核的 4%（`top -H` 里 `process-resourc` 一列），而线程排名不需要 1 s 的粒度。
        var previousThreadTicks: Map<Int, ThreadTicks>? = null
        var previousThreadNanos = 0L
        var topThreads: List<ThreadCpuUse> = emptyList()
        var windowIndex = 0
        while (sessionGeneration == generation) {
            // sleep 而不是 delay：这是独立守护线程，没有协程作用域可依附
            try {
                Thread.sleep(SAMPLE_WINDOW_MS)
            } catch (_: InterruptedException) {
                if (sessionGeneration != generation) break
            }
            if (sessionGeneration != generation) break
            if (resetPending) {
                resetPending = false
                peakCpuPercentOfOneCore = 0f
                peakTotalPssMb = 0f
                peakRssMb = 0f
                peakThreadCount = 0
                peakFrameIntervalMs = 0f
            }
            val nowNanos = System.nanoTime()
            val currentProcessTicks = runCatching { readProcessTicks() }.getOrNull()
            if (currentProcessTicks == null) {
                previousNanos = nowNanos
                continue
            }
            val windowSeconds = (nowNanos - previousNanos) / 1_000_000_000.0
            if (windowSeconds <= 0.0) {
                previousNanos = nowNanos
                continue
            }
            val deltaTicks = (currentProcessTicks - previousProcessTicks).coerceAtLeast(0L)
            val cpuSeconds = deltaTicks.toDouble() / clockTicksPerSecond()
            val cpuPercentOfOneCore = (cpuSeconds / windowSeconds * 100.0).toFloat()
            if (windowIndex % THREAD_SAMPLE_EVERY_WINDOWS == 0) {
                val currentThreadTicks = runCatching { readThreadTicks() }.getOrNull()
                val before = previousThreadTicks
                if (currentThreadTicks != null && before != null) {
                    val threadWindowSeconds = (nowNanos - previousThreadNanos) / 1_000_000_000.0
                    topThreads = topThreadCpu(currentThreadTicks, before, threadWindowSeconds)
                }
                if (currentThreadTicks != null) {
                    previousThreadTicks = currentThreadTicks
                    previousThreadNanos = nowNanos
                }
            }
            windowIndex++
            val memory = runCatching { readMemory() }.getOrNull()
            val frame = FrameBudgetMeter.snapshot()
            val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val threadCount = memory?.threadCount ?: previousThreadTicks?.size ?: 0

            peakCpuPercentOfOneCore = maxOf(peakCpuPercentOfOneCore, cpuPercentOfOneCore)
            memory?.let {
                peakTotalPssMb = maxOf(peakTotalPssMb, it.totalPssMb)
                peakRssMb = maxOf(peakRssMb, it.rssMb)
            }
            peakThreadCount = maxOf(peakThreadCount, threadCount)
            frame?.let { peakFrameIntervalMs = maxOf(peakFrameIntervalMs, it.maxIntervalMs) }

            latest =
                ResourceSnapshot(
                    windowSeconds = windowSeconds.toFloat(),
                    cpuPercentOfOneCore = cpuPercentOfOneCore,
                    cpuPercentOfAllCores = cpuPercentOfOneCore / coreCount,
                    coreCount = coreCount,
                    threadCount = threadCount,
                    topThreads = topThreads,
                    memory = memory,
                    frame = frame,
                    gpu = runCatching { readGpuUsage() }.getOrNull(),
                    peakCpuPercentOfOneCore = peakCpuPercentOfOneCore,
                    peakTotalPssMb = peakTotalPssMb,
                    peakRssMb = peakRssMb,
                    peakThreadCount = peakThreadCount,
                    peakFrameIntervalMs = peakFrameIntervalMs,
                )
            previousProcessTicks = currentProcessTicks
            previousNanos = nowNanos
        }
        Log.i(TAG, "RES: 资源监视器已停止")
    }

    /** 进程累计 CPU 节拍（`/proc/self/stat` 的 `utime + stime`）。 */
    private fun readProcessTicks(): Long? = readTicks(File("/proc/self/stat"))

    /** 每个线程的累计 CPU 节拍；线程名取 `/proc/self/task/<tid>/comm`（内核会截到 15 字符）。 */
    private fun readThreadTicks(): Map<Int, ThreadTicks> {
        val threadTicks = LinkedHashMap<Int, ThreadTicks>()
        File("/proc/self/task").listFiles()?.forEach { taskDir ->
            val tid = taskDir.name.toIntOrNull() ?: return@forEach
            val ticks = readTicks(File(taskDir, "stat")) ?: return@forEach
            val name = runCatching { File(taskDir, "comm").readText().trim() }.getOrDefault("tid$tid")
            threadTicks[tid] = ThreadTicks(name = name, ticks = ticks)
        }
        return threadTicks
    }

    /**
     * 从一份 `/proc/.../stat` 里取 `utime + stime`（单位：时钟节拍）。
     *
     * 解析从**最后一个 `)`** 开始切：`comm`（进程 / 线程名）里可能带空格与括号，
     * 按空格直接 split 会在那里错位。切出来的第一个字段是 `state`（field 3），
     * 所以 `utime`（field 14）在 `fields[11]`、`stime`（field 15）在 `fields[12]`。
     */
    private fun readTicks(file: File): Long? {
        val line = runCatching { file.readText() }.getOrNull() ?: return null
        val fields = line.substringAfterLast(')').trim().split(WHITESPACE)
        val utime = fields.getOrNull(11)?.toLongOrNull() ?: return null
        val stime = fields.getOrNull(12)?.toLongOrNull() ?: return null
        return utime + stime
    }

    /** 每秒时钟节拍数（`sysconf(_SC_CLK_TCK)`，Android 上通常 100）。取不到按 100，与 Linux 默认一致。 */
    private fun clockTicksPerSecond(): Long {
        val ticks = runCatching { Os.sysconf(OsConstants._SC_CLK_TCK) }.getOrDefault(-1L)
        return if (ticks > 0L) ticks else 100L
    }

    /** 按窗口内的节拍增量排出最热的几条线程（含采样线程自己，不特意排除）。 */
    private fun topThreadCpu(
        current: Map<Int, ThreadTicks>,
        previous: Map<Int, ThreadTicks>,
        windowSeconds: Double,
    ): List<ThreadCpuUse> {
        if (windowSeconds <= 0.0) return emptyList()
        val tickSeconds = 1.0 / clockTicksPerSecond()
        return current.entries
            .mapNotNull { (tid, thread) ->
                val before = previous[tid]?.ticks ?: return@mapNotNull null
                val delta = (thread.ticks - before).coerceAtLeast(0L)
                if (delta == 0L) return@mapNotNull null
                ThreadCpuUse(
                    tid = tid,
                    name = thread.name,
                    cpuPercentOfOneCore = (delta * tickSeconds / windowSeconds * 100.0).toFloat(),
                )
            }
            .sortedByDescending { it.cpuPercentOfOneCore }
            .take(TOP_THREAD_COUNT)
    }

    /** 读内存：PSS 明细来自 `Debug.getMemoryInfo`，RSS / 峰值 RSS / 线程数来自 `/proc/self/status`。 */
    private fun readMemory(): MemoryReading {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val status = runCatching { File("/proc/self/status").readLines() }.getOrDefault(emptyList())
        return MemoryReading(
            totalPssMb = info.totalPss / 1024f,
            javaHeapMb = memoryStatMb(info, "summary.java-heap"),
            nativeHeapMb = memoryStatMb(info, "summary.native-heap"),
            graphicsMb = memoryStatMb(info, "summary.graphics"),
            rssMb = statusKilobytes(status, "VmRSS:") / 1024f,
            peakRssMb = statusKilobytes(status, "VmHWM:") / 1024f,
            threadCount = status.firstOrNull { it.startsWith("Threads:") }
                ?.removePrefix("Threads:")
                ?.trim()
                ?.toIntOrNull()
                ?: 0,
        )
    }

    /** `Debug.MemoryInfo` 的一个分类统计（kB）换算成 MB；没有该字段时返回 0。 */
    private fun memoryStatMb(
        info: Debug.MemoryInfo,
        key: String,
    ): Float = runCatching { info.getMemoryStat(key).toLong() / 1024f }.getOrDefault(0f)

    /** 从 `/proc/self/status` 取一行 kB 值（例如 `VmRSS:`），单位换算成 MB 由调用方做。 */
    private fun statusKilobytes(
        lines: List<String>,
        prefix: String,
    ): Float =
        lines.firstOrNull { it.startsWith(prefix) }
            ?.removePrefix(prefix)
            ?.trim()
            ?.substringBefore(' ')
            ?.toFloatOrNull()
            ?: 0f

    /** 读厂商 GPU 占用节点；都读不到时返回 `null`（由 [ResourceSnapshot.describe] 写成"不可用"）。 */
    private fun readGpuUsage(): GpuReading? {
        GPU_BUSY_PATHS.forEach { path ->
            val text = runCatching { File(path).readText().trim() }.getOrNull() ?: return@forEach
            if (text.isEmpty()) return@forEach
            val numbers = text.split(WHITESPACE).mapNotNull { it.toDoubleOrNull() }
            val percent =
                when {
                    // `gpubusy` 的格式是 "busy total"（两个累计计数），不是百分比
                    numbers.size >= 2 && numbers[1] > 0.0 -> numbers[0] / numbers[1] * 100.0
                    // `gpu_busy_percentage` / `utilisation` 只给一个百分比数字
                    numbers.size == 1 -> numbers[0]
                    else -> null
                }
            if (percent != null && percent.isFinite()) {
                return GpuReading(percent = percent.toFloat().coerceIn(0f, 100f), source = path)
            }
        }
        return null
    }

    private val WHITESPACE = Regex("\\s+")

    /** 单线程的累计 CPU 节拍。 */
    private data class ThreadTicks(
        val name: String,
        val ticks: Long,
    )

    /** 窗口内某条线程的 CPU 占用。 */
    data class ThreadCpuUse(
        val tid: Int,
        val name: String,
        val cpuPercentOfOneCore: Float,
    )

    /** 一个采样窗口的内存读数（单位均为 MB；线程数无单位）。 */
    data class MemoryReading(
        val totalPssMb: Float,
        val javaHeapMb: Float,
        val nativeHeapMb: Float,
        val graphicsMb: Float,
        val rssMb: Float,
        val peakRssMb: Float,
        val threadCount: Int,
    )

    /** 厂商节点给出的 GPU 占用。 */
    data class GpuReading(
        val percent: Float,
        val source: String,
    )

    /**
     * 一份完整快照。
     *
     * @param windowSeconds 采样窗口长度（秒）
     * @param cpuPercentOfOneCore 100% = 一个核跑满
     * @param cpuPercentOfAllCores 占整机（相对全部核心）
     * @param coreCount 设备逻辑核数
     * @param threadCount 进程线程数
     * @param topThreads 本窗口最热的线程（最多 [TOP_THREAD_COUNT] 条）
     * @param memory 窗口结束时的内存读数；读取失败时为 `null`
     * @param frame 帧统计；帧循环还没跑时为 `null`
     * @param gpu GPU 占用；没有厂商节点时为 `null`
     */
    data class ResourceSnapshot(
        val windowSeconds: Float,
        val cpuPercentOfOneCore: Float,
        val cpuPercentOfAllCores: Float,
        val coreCount: Int,
        val threadCount: Int,
        val topThreads: List<ThreadCpuUse>,
        val memory: MemoryReading?,
        val frame: FrameBudgetMeter.FrameStats?,
        val gpu: GpuReading?,
        val peakCpuPercentOfOneCore: Float,
        val peakTotalPssMb: Float,
        val peakRssMb: Float,
        val peakThreadCount: Int,
        val peakFrameIntervalMs: Float,
    ) {
        /** 多行可读读数；每行都以 `RES:` 开头，便于 logcat / 脚本按前缀抓。 */
        fun describe(): String {
            val lines = ArrayList<String>(5)
            lines +=
                String.format(
                    Locale.US,
                    "RES: CPU 单核=%.1f%% 整机=%.1f%%（%d 核）窗口=%.2fs 线程=%d 峰值单核=%.1f%%",
                    cpuPercentOfOneCore,
                    cpuPercentOfAllCores,
                    coreCount,
                    windowSeconds,
                    threadCount,
                    peakCpuPercentOfOneCore,
                )
            val memoryLine =
                memory?.let {
                    String.format(
                        Locale.US,
                        "RES: 内存 PSS=%.1fMB（Java=%.1f Native=%.1f 图形=%.1f）RSS=%.1fMB 峰值RSS=%.1fMB 峰值PSS=%.1fMB",
                        it.totalPssMb,
                        it.javaHeapMb,
                        it.nativeHeapMb,
                        it.graphicsMb,
                        it.rssMb,
                        peakRssMb,
                        peakTotalPssMb,
                    )
                } ?: "RES: 内存=读取失败"
            lines += memoryLine
            lines +=
                "RES: " + (frame?.describe() ?: "帧统计=无样本（帧循环还没跑）") +
                String.format(Locale.US, " 本段最长间隔=%.1fms", peakFrameIntervalMs)
            lines +=
                gpu?.let {
                    String.format(
                        Locale.US,
                        "RES: GPU 占用=%.1f%%（%s）图形内存=%.1fMB",
                        it.percent,
                        it.source,
                        memory?.graphicsMb ?: 0f,
                    )
                } ?: String.format(
                    Locale.US,
                    "RES: GPU 占用=不可用（无厂商计数节点，模拟器即此类）图形内存=%.1fMB",
                    memory?.graphicsMb ?: 0f,
                )
            lines +=
                if (topThreads.isEmpty()) {
                    "RES: 热线程=无（本窗口没有线程消耗节拍）"
                } else {
                    "RES: 热线程 " +
                        topThreads.joinToString(" ") {
                            String.format(Locale.US, "%s=%.1f%%", it.name, it.cpuPercentOfOneCore)
                        }
                }
            return lines.joinToString("\n")
        }
    }
}
