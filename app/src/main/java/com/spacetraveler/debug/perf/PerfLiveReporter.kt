package com.spacetraveler.debug.perf

import android.util.Log

/**
 * **`perf on` 期间的自报节拍器**：每几秒把一份紧凑读数写进 logcat。
 *
 * ## 为什么需要它（真机场景）
 *
 * 真机采集时开发人员戴着头显，**看不到宿主机、也腾不出手发 `perf report`**。
 * 日志是唯一能连续落盘的通道（`test-session.ps1` 同时开宿主 logcat 与设备侧
 * `nohup logcat`）。所以统计不能只在"有人问"时输出，必须按固定节拍自报。
 *
 * ## 和 `perf report` 的关系
 *
 * - 自报 = **骨架**（主舞台帧率 / 前几个模块 / 帧外任务），每 5 s 一行，便于按时间对齐操作；
 * - `perf report` = **全量**（逐模块、逐切片），采集结束后再取一次。
 *
 * 两者读同一份 [SectionMeter] / [FrameBudgetMeter] / [ProbeMeter]，不会给出两套口径。
 *
 * ## 开关与线程
 *
 * 只在 [SectionMeter.enabled]（`perf on`）为真时工作；[tick] 由各 Stage 的帧循环调用，
 * 内部按真实时间节流，**每帧只有一次纳秒比较**。多台 Stage 同时调用也只会由最先到点的那一帧
 * 输出一次（`lastLogNanos` 先写后取）。
 */
object PerfLiveReporter {

    /** 与项目其它日志同一串：`adb logcat -s SpaceTraveler | Select-String PERF-LIVE:`。 */
    private const val TAG = "SpaceTraveler"

    /** 自报总开关（默认开；关掉不影响 `perf report`）。 */
    @Volatile
    var enabled: Boolean = true

    /** 自报间隔（秒）。默认 5 s：足够对齐一次"起飞 / 降落 / 跃迁"的操作，又不会淹没 logcat。 */
    @Volatile
    var intervalSeconds: Double = 5.0

    /** 上一次自报的时刻（纳秒）；0 = 还没开始计时。 */
    private var lastLogNanos: Long = 0L

    /**
     * 帧循环每帧调一次（很便宜）。
     *
     * @param nowNanos 本帧时刻（`withFrameNanos` 给的纳秒，单调）
     */
    fun tick(nowNanos: Long) {
        if (!enabled || !SectionMeter.enabled) return
        if (lastLogNanos == 0L) {
            lastLogNanos = nowNanos
            return
        }
        val periodNanos = (intervalSeconds.coerceAtLeast(1.0) * 1_000_000_000.0).toLong()
        if (nowNanos - lastLogNanos < periodNanos) return
        lastLogNanos = nowNanos
        val text =
            PerfReport.describeLive(
                snapshot = SectionMeter.snapshot(),
                frameStats = FrameBudgetMeter.snapshot(),
                probes = ProbeMeter.snapshot(),
            )
        for (line in text.lineSequence()) Log.i(TAG, line)
    }

    /** 重新开始计时（`perf reset` 之后让第一行尽快出现）。 */
    fun resetSchedule() {
        lastLogNanos = 0L
    }
}
