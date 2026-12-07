package com.spacetraveler.debug.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `perf children` 的纯文本读数（`ProcessResourceMonitor.ResourceSnapshot.describeChildren`）。
 *
 * 为什么值得一个测试：这条读数是"浏览器卡顿到底算谁的"的唯一口子——
 * 网页在 Gecko 子进程、解码在 `:media`，本进程的 `perf` 报告里它们都是 0 ms。
 * 格式化一旦写错（例如百分比相加漏掉子进程），结论会变成"我们完全不忙"，
 * 而真相是子进程吃满一个核。测试锁住三个事实：每条都带前缀、子进程逐条列出、
 * 合计包含子进程。
 */
class ProcessChildrenReportTest {

    @Test
    fun `有子进程时逐条列出并计入合计`() {
        val text =
            snapshot(
                cpu = 40f,
                threads = listOf(Thread("AndroidUI", 1, 32f), Thread("RenderThread", 2, 7.6f)),
                related =
                    listOf(
                        Related("com.spacetraveler:gpu", 1234, 6f),
                        Related("com.spacetraveler:tab37", 5678, 8f),
                    ),
            ).describeChildren()

        val lines = text.lines()
        assertTrue("每一行都要以 PERF-CHILD: 开头：$text", lines.all { it.startsWith("PERF-CHILD:") })
        assertTrue("子进程合计 = 6 + 8 = 14%：$text", text.contains("子进程合=14.0%"))
        assertTrue("要能逐条看到子进程与 pid：$text", text.contains("com.spacetraveler:gpu(pid 1234)=6.0%"))
        assertTrue("要能逐条看到子进程与 pid：$text", text.contains("com.spacetraveler:tab37(pid 5678)=8.0%"))
        // 本进程 40% + 子进程 14% = 54% 单核；4 核 = 13.5% 整机
        assertTrue("合计必须把子进程加进去：$text", text.contains("本应用合计=54.0% 单核 / 整机=13.5%"))
        assertTrue("要能看到主线程读数：$text", text.contains("AndroidUI=32.0%"))
    }

    @Test
    fun `没有子进程时明说没有而不是漏掉这一行`() {
        val text = snapshot(cpu = 55f, threads = emptyList(), related = emptyList()).describeChildren()

        assertTrue("没有子进程要写清楚，不能静默省略：$text", text.contains("子进程合=0.0%"))
        assertTrue("要说明为什么是 0：$text", text.contains("没有 :gpu / Gecko / :media 子进程在跑"))
        assertTrue("热线程为空时也要有一行：$text", text.contains("热线程=无"))
        assertEquals("4 行：本进程 / 热线程 / 子进程 / 合计", 4, text.lines().size)
    }

    private fun snapshot(
        cpu: Float,
        threads: List<Thread>,
        related: List<Related>,
    ): ProcessResourceMonitor.ResourceSnapshot =
        ProcessResourceMonitor.ResourceSnapshot(
            windowSeconds = 1f,
            cpuPercentOfOneCore = cpu,
            cpuPercentOfAllCores = cpu / 4f,
            coreCount = 4,
            threadCount = 100,
            topThreads =
                threads.map {
                    ProcessResourceMonitor.ThreadCpuUse(
                        tid = it.tid,
                        name = it.name,
                        cpuPercentOfOneCore = it.cpu,
                    )
                },
            memory = null,
            frame = null,
            relatedProcesses =
                related.map {
                    ProcessResourceMonitor.RelatedProcessCpu(
                        name = it.name,
                        pid = it.pid,
                        cpuPercentOfOneCore = it.cpu,
                    )
                },
            gpu = null,
            peakCpuPercentOfOneCore = cpu,
            peakTotalPssMb = 0f,
            peakRssMb = 0f,
            peakThreadCount = 100,
            peakFrameIntervalMs = 0f,
        )

    /** 测试内的线程读数简写（避免每处都写全限定名）。 */
    private data class Thread(
        val name: String,
        val tid: Int,
        val cpu: Float,
    )

    /** 测试内的子进程读数简写。 */
    private data class Related(
        val name: String,
        val pid: Int,
        val cpu: Float,
    )
}
