package com.spacetraveler.debug.perf

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import java.io.File

/** 设备总量有明确分母时才显示百分比，避免把不可访问的计数器报成 0%。 */
internal fun usagePercent(used: Long?, total: Long?): Double? {
    if (used == null || total == null || total <= 0 || used !in 0..total) return null
    return used * 100.0 / total
}

/** CPU 是应用主进程占全部可用核心的比例，GPU 和内存读整机。共享图形内存另列。 */
internal data class PerformanceReading(
    val timeMs: Long,
    val rates: PerformanceRates,
    val cpuPercent: Double?,
    val gpuPercent: Float?,
    val ramPercent: Double?,
    val vramPercent: Double?,
    val graphicsMiB: Float?,
    val sharedGpuRamPercent: Double?,
) {
    /** 字段均为数值、固定枚举或 UUID，不使用反射序列化，以便 Release 混淆。 */
    fun json(session: String, stage: String, frames: LongArray? = null): String = buildString {
        append("""{"version":1,"session":"$session","stage":"$stage","time_ms":$timeMs""")
        with(rates) {
            append(""","frames":$count,"fps":$current,"min_fps":$minimum,"max_fps":$maximum,"avg_fps":$average""")
            append(""","tail_frames":$tailCount,"low_1":$low1,"low_01":$low01,"worst_ms":$worstMs""")
        }
        append(""","cpu_app_pct":$cpuPercent,"gpu_pct":$gpuPercent,"ram_pct":$ramPercent,"vram_pct":$vramPercent""")
        append(""","app_graphics_mib":$graphicsMiB,"gpu_shared_ram_pct":$sharedGpuRamPercent""")
        if (frames != null) {
            append(""","samples_ns":[""")
            for (i in frames.indices step PerformanceFrames.STRIDE) {
                if (i > 0) append(',')
                append('[').append(frames[i]).append(',').append(frames[i + 1]).append(',')
                    .append(frames[i + 2]).append(']')
            }
            append(']')
        }
        append('}')
    }
}

/** 仅在监测已开启时在后台采样，不启动诊断构建独有的逐线程、逐进程扫描。 */
internal class PerformanceResources(context: Context) {
    private val activity = context.getSystemService(ActivityManager::class.java)
    private var lastCpuMs = Process.getElapsedCpuTime()
    private var lastNanos = System.nanoTime()

    /** 系统未提供专用显存总量时，独立保留 KGSL 共享分配占 RAM 的比例。 */
    fun read(rates: PerformanceRates): PerformanceReading {
        val now = System.nanoTime()
        val cpu = Process.getElapsedCpuTime()
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cpuPct = usagePercent((cpu - lastCpuMs) * 1_000_000, (now - lastNanos) * cores)
        lastCpuMs = cpu
        lastNanos = now
        val memory = runCatching { ActivityManager.MemoryInfo().also { activity?.getMemoryInfo(it) } }.getOrNull()
        val (gpu, graphics) = ProcessResourceMonitor.playerGraphics()
        val drm = "/sys/class/drm/card0/device"
        val vram = usagePercent(bytes("$drm/mem_info_vram_used"), bytes("$drm/mem_info_vram_total"))
        val shared = usagePercent(bytes("/sys/class/kgsl/kgsl/page_alloc"), memory?.totalMem)
        return PerformanceReading(
            System.currentTimeMillis(), rates, cpuPct, gpu?.percent,
            memory?.let { usagePercent(it.totalMem - it.availMem, it.totalMem) },
            vram, graphics?.takeIf { it > 0f }, shared,
        )
    }

    /** 缺少节点或驱动拒绝读取时保留空值。 */
    private fun bytes(path: String): Long? = runCatching { File(path).readText().trim().toLongOrNull() }.getOrNull()
}
