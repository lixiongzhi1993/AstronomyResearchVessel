package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 调度仲裁器的**回归锁**：上下文 / 压力 / 节拍三层放行，以及两条"绝不能省"的边界。
 *
 * 这些用例的价值在于把「什么时候少做」写成可失败的断言：降级本身不会崩，
 * 所以没有断言就没有回归保护 —— 下一次调参数会把"玩家在目镜前"也省掉。
 */
class FrameSchedulingCoreTest {

    /** 一帧 25 ms 的时钟步进（模拟器掉帧时的量级）。 */
    private val frameStep = 0.025

    /**
     * 把压力喂到指定档位。
     *
     * @param core 仲裁器
     * @param intervalMs 帧间隔（毫秒）
     * @param frames 帧数
     * @param startSeconds 起始时刻（秒）
     * @return 最后一帧的时刻（秒）
     */
    private fun drive(core: FrameSchedulingCore, intervalMs: Float, frames: Int, startSeconds: Double): Double {
        var seconds = startSeconds
        repeat(frames) { index ->
            seconds = startSeconds + index * frameStep
            core.beginFrame((intervalMs * 1_000_000f).toLong(), 4_000_000L, seconds)
        }
        return seconds
    }

    @Test
    fun `默认启用`() {
        val core = FrameSchedulingCore()
        assertTrue(core.snapshot().enabled)
    }

    @Test
    fun `关掉之后所有闸门放行`() {
        val core = FrameSchedulingCore()
        core.setEnabled(false)
        drive(core, 40f, 40, 0.0)
        core.setContext(FrameContext(browserWindowOpen = true, telescopeFrozen = true))
        // 关掉调度器 = 「全速基线」：哪怕压力临界、上下文说不需要，也必须放行
        assertTrue(core.admit(FrameTask.TELESCOPE_SAMPLE))
        assertTrue(core.admitHeavy(FrameTask.TERRAIN_BAND))
        assertEquals(0, core.degradeStep())
        assertFalse(core.snapshot().overBudget)
    }

    @Test
    fun `宽松档每帧都放行抽帧任务`() {
        val core = FrameSchedulingCore()
        var seconds = drive(core, 17.1f, 40, 0.0)
        var admitted = 0
        repeat(10) {
            seconds += frameStep
            core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
            if (core.admit(FrameTask.TELESCOPE_SAMPLE)) admitted++
        }
        assertEquals("宽松档不该抽帧", 10, admitted)
    }

    @Test
    fun `临界档把望远镜取样降到三倍间隔`() {
        val core = FrameSchedulingCore()
        var seconds = drive(core, 33.3f, 40, 0.0)
        assertEquals(FramePressureLevel.CRITICAL, core.snapshot().pressure.level)
        var admitted = 0
        repeat(30) {
            seconds += frameStep
            core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds)
            if (core.admit(FrameTask.TELESCOPE_SAMPLE)) admitted++
        }
        // 3 倍间隔 ≈ 每 3 帧一次；30 帧里允许一次额外的相位偏差
        assertTrue("30 帧应只放行约 10 次，实际 $admitted", admitted in 8..12)
    }

    @Test
    fun `望远镜冻结时不取样`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.setContext(FrameContext(telescopeFrozen = true))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertFalse(
            "玩家离得远（望远镜冻结）时取样必须停",
            core.admit(FrameTask.TELESCOPE_SAMPLE),
        )
        assertFalse(core.admit(FrameTask.TELESCOPE_PANEL))
        // 其它任务不受影响
        assertTrue(core.admit(FrameTask.HUD_READOUT))
    }

    @Test
    fun `浏览器盖住视野时不建地形块`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        // 浏览器开着且没有一扇窗在注视区 = 窗外不值得全精度
        core.setContext(FrameContext(browserWindowOpen = true, gazeWindowCount = 0))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertFalse(core.admitHeavy(FrameTask.TERRAIN_BAND))
        assertFalse(core.admitHeavy(FrameTask.SKY_LAYER_REPAIR))
        assertFalse(core.admitHeavy(FrameTask.STAR_DUST_BAKE))
        // 但玩家正在读的 HUD / 星图不能被这条闸影响
        assertTrue(core.admit(FrameTask.HUD_READOUT))
    }

    @Test
    fun `浏览器开着但玩家在看舷窗时照常全精度`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.setContext(FrameContext(browserWindowOpen = true, gazeWindowCount = 1))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertTrue(core.currentContext().backdropFullFidelity)
        assertTrue(core.admitHeavy(FrameTask.TERRAIN_BAND))
    }

    @Test
    fun `浏览器没开时不降档`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.setContext(FrameContext(browserWindowOpen = false, gazeWindowCount = 0))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertTrue(core.currentContext().backdropFullFidelity)
        assertEquals(0, core.degradeStep())
    }

    @Test
    fun `重活要等健康帧`() {
        val core = FrameSchedulingCore()
        // 一上来就掉帧：一帧健康都没有，重活不许开工（已经开始的那样也撤不回，所以只控开工）
        drive(core, 33.3f, 5, 0.0)
        assertFalse(core.admitHeavy(FrameTask.TERRAIN_BAND))
    }

    @Test
    fun `健康帧够了才开重活`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertTrue(core.admitHeavy(FrameTask.TERRAIN_BAND))
    }

    @Test
    fun `星图建件尊重基础节拍`() {
        val core = FrameSchedulingCore()
        var seconds = drive(core, 17.1f, 40, 0.0)
        seconds += frameStep
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertTrue("第一件可以开", core.admitHeavy(FrameTask.STAR_MAP_BUILD))
        // 2.5 s 之内不许再开第二件（§`StarMapBuildPacer` 的硬件级 ANR 闸）
        seconds += 1.0
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertFalse(core.admitHeavy(FrameTask.STAR_MAP_BUILD))
        seconds += 2.0
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertTrue(core.admitHeavy(FrameTask.STAR_MAP_BUILD))
    }

    @Test
    fun `跃迁途中星图刷新有 1 Hz 下限`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.setContext(FrameContext(warpInTransit = true))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertEquals(
            "跃迁途中星图刷新间隔至少 1 s",
            1.0,
            core.effectivePeriodSeconds(FrameTask.STAR_MAP_REFRESH),
            1e-6,
        )
    }

    @Test
    fun `强制放行会推进时间戳`() {
        val core = FrameSchedulingCore()
        var seconds = drive(core, 33.3f, 40, 0.0)
        seconds += frameStep
        core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertTrue(core.admitForced(FrameTask.STAR_MAP_REFRESH))
        // 紧接着一帧：被强制推进过时间戳，所以不该立刻再放行
        seconds += frameStep
        core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertFalse(core.admit(FrameTask.STAR_MAP_REFRESH))
    }

    @Test
    fun `建议降级级数按压力与上下文取大`() {
        val core = FrameSchedulingCore()
        // 宽松 + 浏览器没开 = 0
        var seconds = drive(core, 17.1f, 40, 0.0)
        core.setContext(FrameContext())
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertEquals(0, core.degradeStep())
        // 吃紧 = 1
        seconds = drive(core, 25.1f, 40, seconds)
        core.beginFrame((25.1f * 1_000_000f).toLong(), 4_000_000L, seconds)
        assertEquals(FramePressureLevel.TIGHT, core.snapshot().pressure.level)
        assertEquals(1, core.degradeStep())
        // 浏览器盖视野 = 2（与压力无关：那不是"来不及"而是"没必要"）
        core.setContext(FrameContext(browserWindowOpen = true, gazeWindowCount = 0))
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + 0.025)
        assertEquals(2, core.degradeStep())
    }

    @Test
    fun `临界同时又没人看窗外时降三级`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 33.3f, 40, 0.0)
        core.setContext(FrameContext(browserWindowOpen = true, gazeWindowCount = 0))
        core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertEquals(3, core.degradeStep())
    }

    @Test
    fun `余量在快帧里累积慢帧里花掉`() {
        val core = FrameSchedulingCore()
        // 17.1 ms 预算、4 ms 帧体：每帧攒 12–13 ms，很快到上限 40 ms
        drive(core, 17.1f, 20, 0.0)
        assertTrue("快帧应攒满余量，实际 ${core.snapshot().spareBudgetMs}", core.snapshot().spareBudgetMs >= 39f)
        core.consumeSpare(30f)
        assertEquals(10f, core.snapshot().spareBudgetMs, 1.0f)
        // 透支不会为负
        core.consumeSpare(100f)
        assertEquals(0f, core.snapshot().spareBudgetMs, 1e-6f)
    }

    @Test
    fun `超预算信号接到压力档`() {
        val core = FrameSchedulingCore()
        val seconds = drive(core, 17.1f, 40, 0.0)
        core.beginFrame((17.1f * 1_000_000f).toLong(), 4_000_000L, seconds + frameStep)
        assertFalse("宽松档不该报超预算", core.overBudgetNow())
        drive(core, 25.1f, 40, seconds)
        assertTrue("吃紧档必须报超预算（RenderTierPump 的 budgetCeiling 靠它）", core.overBudgetNow())
    }

    @Test
    fun `reset 清掉时间戳与上下文`() {        val core = FrameSchedulingCore()
        drive(core, 33.3f, 40, 0.0)
        core.setContext(FrameContext(browserWindowOpen = true))
        core.reset()
        assertEquals(FramePressureLevel.NORMAL, core.snapshot().pressure.level)
        assertEquals(0f, core.snapshot().spareBudgetMs, 1e-6f)
        assertTrue(core.snapshot().context == FrameContext())
        assertTrue("reset 之后不该记得上一次上下文", core.snapshot().context.backdropFullFidelity)
    }

    @Test
    fun `绝对时间戳不会被当成帧间隔`() {
        // 2026-12-07 模拟器实测踩到：调用方把 frameNanos（开机以来的绝对时刻）
        // 当成 intervalNanos 传进来，压力计读到 4314360 ms（72 分钟开机时长），
        // 于是永久判 CRITICAL —— 抽帧常开、重活永不开工、天体永久封顶。
        val core = FrameSchedulingCore()
        // 模拟器开机 72 分钟后的第一帧：把 4.3e12 ns 当间隔喂进去
        core.beginFrame(4_314_360_000_000L, 6_000_000L, 1.0)
        assertEquals("离群间隔不该产生样本", 0, core.snapshot().pressure.sampleCount)
        assertEquals(FramePressureLevel.NORMAL, core.snapshot().pressure.level)
        assertFalse("首帧不该因为绝对时刻就报超预算", core.overBudgetNow())
    }

    @Test
    fun `暂停后的超长间隔被忽略`() {
        val core = FrameSchedulingCore()
        drive(core, 17.1f, 20, 0.0)
        val before = core.snapshot().pressure.sampleCount
        // 3 s：应用被切后台 / Stage 重开，不是在算这一帧
        core.beginFrame(3_000_000_000L, 6_000_000L, 100.0)
        assertEquals("暂停帧不该进统计", before, core.snapshot().pressure.sampleCount)
        assertEquals(FramePressureLevel.RELAXED, core.snapshot().pressure.level)
    }

    @Test
    fun `超长但仍像卡顿的间隔截到上限`() {
        val core = FrameSchedulingCore()
        // 500 ms：确实卡了，但按 500 ms 进 EMA 会拖住之后几十帧
        core.beginFrame(500_000_000L, 6_000_000L, 1.0)
        assertEquals("应截到 200 ms 上限", 200f, core.snapshot().pressure.intervalEmaMs, 0.5f)
        assertTrue("截断后仍然必须判临界", core.snapshot().pressure.level == FramePressureLevel.CRITICAL)
    }

    @Test
    fun `台账把节拍抽帧与上下文拦分开记`() {
        // 这条锁的是「抽帧真的生效了吗」这个问法：被节拍挡掉才算抽帧，
        // 被上下文挡掉是"没人看"。两者混在一个计数里，A/B 就永远读不出结论。
        val core = FrameSchedulingCore()
        var seconds = drive(core, 33.3f, 40, 0.0)
        assertEquals(FramePressureLevel.CRITICAL, core.snapshot().pressure.level)
        var allowed = 0
        repeat(30) {
            seconds += frameStep
            core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds)
            if (core.admit(FrameTask.TELESCOPE_SAMPLE)) allowed++
        }
        val admission = core.admissionOf(FrameTask.TELESCOPE_SAMPLE)
        assertEquals(30, admission.admitCalls)
        assertEquals(allowed, admission.admitAllowed)
        assertEquals("临界档下其余调用都该被节拍挡掉", 30 - allowed, admission.blockedByCadence)
        assertEquals("上下文没拦，计数必须是 0", 0, admission.blockedByContext)
        assertTrue("抽帧率应约 2/3，实际 ${admission.cadenceBlockRatio}", admission.cadenceBlockRatio in 0.5f..0.8f)
    }

    @Test
    fun `台账记下健康帧拦下的重活`() {
        val core = FrameSchedulingCore()
        drive(core, 33.3f, 5, 0.0)
        assertFalse(core.admitHeavy(FrameTask.TERRAIN_BAND))
        val admission = core.admissionOf(FrameTask.TERRAIN_BAND)
        assertEquals(1, admission.heavyCalls)
        assertEquals(0, admission.heavyAllowed)
        assertEquals("缺健康帧是压力侧的唯一原因，必须记在这里", 1, admission.heavyBlockedByHealth)
        assertEquals(0, admission.heavyBlockedByContext)
    }

    @Test
    fun `关闭调度器时台账记成放行`() {
        val core = FrameSchedulingCore()
        core.setEnabled(false)
        drive(core, 40f, 10, 0.0)
        core.setContext(FrameContext(browserWindowOpen = true, telescopeFrozen = true))
        repeat(3) { core.admit(FrameTask.TELESCOPE_SAMPLE) }
        val admission = core.admissionOf(FrameTask.TELESCOPE_SAMPLE)
        assertEquals(3, admission.admitAllowed)
        assertEquals(0, admission.blockedByContext)
        assertEquals(0, admission.blockedByCadence)
    }

    @Test
    fun `reset 清空台账`() {
        val core = FrameSchedulingCore()
        var seconds = drive(core, 33.3f, 40, 0.0)
        seconds += frameStep
        core.beginFrame((33.3f * 1_000_000f).toLong(), 4_000_000L, seconds)
        core.admit(FrameTask.TELESCOPE_SAMPLE)
        core.admitHeavy(FrameTask.TERRAIN_BAND)
        assertTrue("重置前应有台账", core.admissionOf(FrameTask.TELESCOPE_SAMPLE).admitCalls > 0)
        core.reset()
        val admission = core.admissionOf(FrameTask.TELESCOPE_SAMPLE)
        assertEquals(0, admission.admitCalls)
        assertEquals(0, admission.admitAllowed)
        assertFalse(
            "没有帧的时候不该打台账（全是 0 会误导）",
            core.describe().contains("台账"),
        )
    }
}
