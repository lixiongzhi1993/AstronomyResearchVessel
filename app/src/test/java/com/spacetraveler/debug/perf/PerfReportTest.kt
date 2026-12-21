package com.spacetraveler.debug.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 报告排版的**纯函数锁**（2026-12-07）。
 *
 * 报告是给人读的，但它同时被脚本按 `PERF:` 前缀抓取，所以两件事必须锁住：
 * ① 模块聚合不重复计数（同一模块的两个切片应相加成一行）；
 * ② 没有所属模块的切片必须单独列出，不能被静默丢掉 —— 丢掉的那部分恰好是
 * "切片合计 < 帧体"的差额来源之一。
 */
class PerfReportTest {

    private fun stat(
        name: String,
        perFrameMs: Float,
        framesSeen: Int = 100,
        framesTotal: Int = 100,
    ): SectionMeter.SectionStat = SectionMeter.SectionStat(
        name = name,
        framesSeen = framesSeen,
        framesTotal = framesTotal,
        perFrameMs = perFrameMs,
        meanWhenSeenMs = perFrameMs * framesTotal / framesSeen.coerceAtLeast(1),
        p95WhenSeenMs = perFrameMs,
        maxMs = perFrameMs * 2f,
    )

    private fun snapshot(vararg stats: SectionMeter.SectionStat): SectionMeter.Snapshot =
        SectionMeter.Snapshot(
            frames = 100,
            sections = stats.sortedByDescending { it.perFrameMs },
            totalPerFrameMs = stats.sumOf { it.perFrameMs.toDouble() }.toFloat(),
        )

    private fun lineWith(text: String, moduleKey: String): String =
        text.lines().first { it.contains(" $moduleKey ") || it.contains(" $moduleKey  ") }

    @Test
    fun `没有样本时说清下一步`() {
        val text = PerfReport.describeByModule(null, 0f)
        assertTrue(text, text.contains("perf on"))
    }

    @Test
    fun `同一模块的两个切片相加成一行`() {
        val text = PerfReport.describeByModule(
            snapshot(
                stat("ST/telescope", 2.0f),
                stat("ST/teleSample", 1.0f),
                stat("ST/updateHud", 0.5f),
            ),
            10f,
        )
        val telescopeLine = lineWith(text, "telescope")
        assertTrue("望远镜的 2.0 + 1.0 必须加成 3.000：$telescopeLine", telescopeLine.contains("3.000ms"))
        val hudLine = lineWith(text, "hud")
        assertTrue(hudLine.contains("0.500ms"))
    }

    @Test
    fun `模块按均摊降序排列`() {
        val text = PerfReport.describeByModule(
            snapshot(stat("ST/updateHud", 0.5f), stat("ST/telescope", 2.0f)),
            10f,
        )
        val moduleLines = text.lines().filter { it.matches(Regex("""PERF: \w+\s+[\d.]+ms.*""")) }
        assertTrue("第一行应是望远镜：$moduleLines", moduleLines.first().contains("telescope"))
    }

    @Test
    fun `未归属切片单独列出`() {
        val text = PerfReport.describeByModule(
            snapshot(stat("ST/telescope", 1.0f), stat("ST/nobodyOwnsThis", 0.7f)),
            5f,
        )
        assertTrue(text, text.contains("未归属模块的切片"))
        assertTrue(text, text.contains("nobodyOwnsThis"))
    }

    @Test
    fun `帧体占比按帧体均算`() {
        // 2.0 ms 切片 / 10 ms 帧体 = 20%
        val text = PerfReport.describeByModule(snapshot(stat("ST/telescope", 2.0f)), 10f)
        assertTrue(text, text.contains("20%"))
    }

    @Test
    fun `关掉的模块在报告里标注`() {
        PerfModuleSwitches.set(PerfModule.TELESCOPE, false)
        try {
            val text = PerfReport.describeByModule(snapshot(stat("ST/telescope", 1.0f)), 5f)
            assertTrue(text, lineWith(text, "telescope").contains("已关"))
        } finally {
            PerfModuleSwitches.enableAll()
        }
    }

    @Test
    fun `逐切片明细受条数限制`() {
        val snapshot = snapshot(*(1..30).map { stat("ST/s$it", it.toFloat()) }.toTypedArray())
        val text = PerfReport.describeSections(snapshot, limit = 5)
        val rows = text.lines().filter { it.contains("均摊/帧=") }
        assertEquals(5, rows.size)
        // 降序：最贵的是 s30（报告里去掉 `ST/` 前缀）
        assertTrue(rows.first(), rows.first().contains("s30"))
    }

    @Test
    fun `执行顺序表把声明的依据与实测耗时挂在一起`() {
        val text = PerfReport.describeOrder(
            stageOrder = listOf("skyFollow", "starMap"),
            stageTitles = listOf("天球跟随", "全息星图"),
            stageReasons = listOf("排在交接之后", "必须排在抵达之后"),
            snapshot = snapshot(stat("ST/skyFollow", 1.234f)),
        )
        assertTrue(text, text.contains("skyFollow"))
        assertTrue(text, text.contains("1.234ms"))
        assertTrue("没跑过的阶段要给 `—` 而不是 0", text.contains("—"))
        assertTrue(text, text.contains("顺序依据：排在交接之后"))
        assertTrue(text, text.contains("[sky]"))
    }

    @Test
    fun `帧外任务报告按任务口径列出且不混进帧体`() {
        val probes =
            ProbeMeter.Snapshot(
                tasks = listOf(
                    ProbeMeter.TaskStat(
                        name = "audio.bgmRender",
                        count = 1,
                        totalMs = 3000f,
                        meanMs = 3000f,
                        maxMs = 3000f,
                        lastMs = 3000f,
                    ),
                ),
                loops = listOf(
                    ProbeMeter.LoopStat(
                        name = "loop:media",
                        frames = 10,
                        averageIntervalMs = 16f,
                        p95IntervalMs = 18f,
                        averageBodyMs = 4f,
                        maxBodyMs = 6f,
                        framesPerSecond = 62.5f,
                    ),
                ),
            )
        val text = PerfReport.describeProbes(probes, null)
        assertTrue(text, text.contains("audio.bgmRender"))
        assertTrue(text, text.contains("loop:media"))
        assertTrue("帧外任务必须明确标注不计入帧体", text.contains("不计入主舞台帧体"))
    }

    @Test
    fun `帧外报告没有样本时说清下一步`() {
        val text = PerfReport.describeProbes(null, null)
        assertTrue(text, text.contains("perf on"))
    }
}
