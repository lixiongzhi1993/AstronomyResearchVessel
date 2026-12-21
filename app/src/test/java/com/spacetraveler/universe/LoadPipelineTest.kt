package com.spacetraveler.universe

import com.spacetraveler.universe.LoadPipeline
import com.spacetraveler.universe.LoadStageState
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分级装载流水线（方案 §8、§9.2）。
 *
 * 六条规则逐条锁：
 * 1. 主目标排队优先；
 * 2. 次目标封顶 `PLATE`；
 * 3. 同帧预算（与 `pumpPendingBuilds` 合计 ≤ 10 ms）；
 * 4. 失败立刻降级（且不会下一帧重试同一层）；
 * 5. 取消保留已就位级别；
 * 6. 闲置 20 s 释放到 `PLATE` 以下。
 */
class LoadPipelineTest {

    @Test
    fun `主目标优先于先排队的次目标`() {
        val pipeline = LoadPipeline()
        pipeline.request(
            id = "secondary",
            role = RenderRole.SECONDARY,
            arrivalTier = RenderTier.PLATE,
            fullTier = RenderTier.PLATE,
            nowSeconds = 0.0,
        )
        pipeline.request(
            id = "primary",
            role = RenderRole.PRIMARY,
            arrivalTier = RenderTier.PLATE,
            fullTier = RenderTier.PROXY,
            nowSeconds = 0.0,
        )
        val tick = pipeline.advance(nowSeconds = 0.0)
        assertEquals(1, tick.started.size)
        assertEquals("primary", tick.started.single().id)
    }

    @Test
    fun `次目标封顶 PLATE`() {
        val pipeline = LoadPipeline()
        pipeline.request(
            id = "other-galaxy",
            role = RenderRole.SECONDARY,
            arrivalTier = RenderTier.SHELL,
            fullTier = RenderTier.WORLD,
            nowSeconds = 0.0,
        )
        assertEquals("入场级别被收窄到 PLATE", RenderTier.PLATE, pipeline.arrivalTierOf("other-galaxy"))

        val tick = pipeline.advance(nowSeconds = 0.0)
        assertEquals(RenderTier.PLATE, tick.started.single().tier)

        // 建到 PLATE 之后不再往上试（次目标永远不建 LOW / PROXY）
        pipeline.onReady("other-galaxy", RenderTier.PLATE, nowSeconds = 0.0)
        assertTrue(pipeline.advance(nowSeconds = 0.1).started.isEmpty())
    }

    @Test
    fun `主目标在入场级别就位后继续升到上限`() {
        val pipeline = LoadPipeline()
        pipeline.request(
            id = "target",
            role = RenderRole.PRIMARY,
            arrivalTier = RenderTier.PLATE,
            fullTier = RenderTier.PROXY,
            nowSeconds = 0.0,
        )
        assertEquals(RenderTier.PLATE, pipeline.advance(0.0).started.single().tier)
        pipeline.onReady("target", RenderTier.PLATE, 0.0)
        assertTrue("入场门槛已过", pipeline.isArrivalReady("target"))

        assertEquals(RenderTier.LOW, pipeline.advance(0.1).started.single().tier)
        pipeline.onReady("target", RenderTier.LOW, 0.1)
        assertEquals(RenderTier.PROXY, pipeline.advance(0.2).started.single().tier)
        pipeline.onReady("target", RenderTier.PROXY, 0.2)
        assertTrue("到上限后不再排队", pipeline.advance(0.3).started.isEmpty())
    }

    @Test
    fun `失败立刻降级且不会重试同一层`() {
        val pipeline = LoadPipeline()
        pipeline.request(
            id = "target",
            role = RenderRole.PRIMARY,
            arrivalTier = RenderTier.LOW,
            fullTier = RenderTier.WORLD,
            nowSeconds = 0.0,
        )
        val degrade = pipeline.onFailed("target", RenderTier.LOW, "建件失败") ?: error("应当降级")
        assertEquals(RenderTier.LOW, degrade.fromTier)
        assertEquals(RenderTier.PLATE, degrade.toTier)
        assertEquals("入场级别跟着降", RenderTier.PLATE, pipeline.arrivalTierOf("target"))

        val tick = pipeline.advance(nowSeconds = 0.0)
        assertEquals("改建 PLATE", RenderTier.PLATE, tick.started.single().tier)
        pipeline.onReady("target", RenderTier.PLATE, 0.0)

        // 失败的那层被收窄掉：不能下一帧又挑 LOW 重试（否则失败 → 重试 → 再失败）
        assertTrue(pipeline.advance(nowSeconds = 0.1).started.isEmpty())
        assertTrue("PLATE 已经满足降级后的入场级别", pipeline.isArrivalReady("target"))
    }

    @Test
    fun `连 PLATE 都建不出来时判失败`() {
        val pipeline = LoadPipeline()
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.WORLD, 0.0)
        val degrade = pipeline.onFailed("target", RenderTier.PLATE, "内存不足") ?: error("应当有降级记录")
        assertNull("PLATE 之下没有可独立建的档", degrade.toTier)
        assertEquals(LoadStageState.FAILED, pipeline.statusOf("target")?.state)
        assertFalse(pipeline.isArrivalReady("target"))
    }

    @Test
    fun `取消排队保留已就位级别`() {
        val pipeline = LoadPipeline()
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.PROXY, 0.0)
        pipeline.advance(0.0)
        pipeline.onReady("target", RenderTier.PLATE, 0.0)
        // 已经在建 LOW：取消时保留在途
        pipeline.advance(0.1)

        pipeline.cancel("target")
        val status = pipeline.statusOf("target") ?: error("应当有读数")
        assertEquals("已就位的层级不拆", RenderTier.PLATE, status.readyTier)
        assertEquals(
            "排队被取消，但入场门槛仍然成立",
            true,
            pipeline.isArrivalReady("target"),
        )
        assertTrue("取消后不再开始新的一层", pipeline.advance(0.2).started.isEmpty())
    }

    @Test
    fun `闲置 20 秒释放到 PLATE 以下`() {
        val pipeline = LoadPipeline()
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.PROXY, 0.0)
        pipeline.advance(0.0)
        pipeline.onReady("target", RenderTier.LOW, 0.0)

        // 19 s 还没到，不释放
        assertTrue(pipeline.advance(nowSeconds = 19.0).released.isEmpty())

        val tick = pipeline.advance(nowSeconds = 20.5)
        assertEquals(1, tick.released.size)
        assertEquals(RenderTier.LOW, tick.released.single().releasedTier)
        assertEquals(RenderTier.PLATE, tick.released.single().keptTier)
        assertEquals("只降不拆：保留 PLATE", RenderTier.PLATE, pipeline.statusOf("target", 20.5)?.readyTier)
    }

    @Test
    fun `仍在角色里的目标不会闲置释放`() {
        val pipeline = LoadPipeline()
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.PROXY, 0.0)
        pipeline.advance(0.0)
        pipeline.onReady("target", RenderTier.LOW, 0.0)

        pipeline.markActive(nowSeconds = 15.0, activeIds = setOf("target"))
        assertTrue(pipeline.advance(nowSeconds = 20.0).released.isEmpty())
        assertEquals(RenderTier.LOW, pipeline.statusOf("target", 20.0)?.readyTier)
    }

    @Test
    fun `预算与 pumpPendingBuilds 合计不超过 10 毫秒`() {
        val pipeline = LoadPipeline()
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.WORLD, 0.0)

        val tick = pipeline.advance(nowSeconds = 0.0, alreadySpentMs = 9.0)
        assertEquals("9 + 0.4 ≤ 10，允许开始", 1, tick.started.size)
        assertTrue(9.0 + tick.spentMs <= LoadPipeline.TOTAL_FRAME_BUDGET_MS)

        val starved = LoadPipeline()
        starved.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.WORLD, 0.0)
        val skipped = starved.advance(nowSeconds = 0.0, alreadySpentMs = 9.9)
        assertTrue("9.9 + 0.4 > 10：顺延，不是失败", skipped.started.isEmpty())
        assertEquals(1, skipped.skippedByBudget)
        assertEquals(
            "顺延后仍在排队（下一帧继续）",
            LoadStageState.QUEUED,
            starved.statusOf("target")?.state,
        )
    }

    @Test
    fun `本帧一分钱没花时仍放行一项`() {
        // 一项就超总预算（WORLD 计 6 ms）而本帧没花过钱：仍然放行，否则永远没人开始建
        val pipeline = LoadPipeline(tierCostMs = { 11.0 })
        pipeline.request("target", RenderRole.PRIMARY, RenderTier.PLATE, RenderTier.WORLD, 0.0)
        val tick = pipeline.advance(nowSeconds = 0.0)
        assertEquals(1, tick.started.size)
    }

    @Test
    fun `同角色同层级的排序按请求顺序可复现`() {
        val pipeline = LoadPipeline()
        pipeline.request("a", RenderRole.SECONDARY, RenderTier.PLATE, RenderTier.PLATE, 0.0)
        pipeline.request("b", RenderRole.SECONDARY, RenderTier.PLATE, RenderTier.PLATE, 0.0)
        assertEquals("a", pipeline.advance(0.0).started.single().id)
        // a 还在建：下一帧选 b，而不是重复选 a
        pipeline.onReady("a", RenderTier.PLATE, 0.1)
        assertEquals("b", pipeline.advance(0.1).started.single().id)
    }
}
