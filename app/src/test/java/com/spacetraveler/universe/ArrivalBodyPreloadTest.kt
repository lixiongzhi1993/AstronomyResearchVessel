package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.ArrivalBodyPreload
import com.spacetraveler.universe.ArrivalPreloadTimeout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.LandingSite
import com.spacetraveler.warp.WarpLocation
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 后台预加载门控语义。
 *
 * 两条最要紧的语义：**没有请求时门不开**；
 * **卡住的后台任务不能让门永远不开**（缺口 #22，超时降级）。
 */
class ArrivalBodyPreloadTest {

    @Test
    fun `无请求时门不开`() {
        val preload = ArrivalBodyPreload(Executors.newSingleThreadExecutor())
        val landing = fakeLanding("sys-a")
        assertFalse(preload.isReadyForGate(landing))
    }

    @Test
    fun `Idle状态可读`() {
        val preload = ArrivalBodyPreload(Executors.newSingleThreadExecutor())
        assertTrue(preload.stateOf() is ArrivalBodyPreload.State.Idle)
    }

    @Test
    fun `预加载未超时时门保持关闭`() {
        // 假时钟 + 永不执行的后台线程池 = 稳定复现"Loading 一直不结束"
        val clock = FakeClock()
        val preload = ArrivalBodyPreload(executor = neverRunsExecutor, clockMillis = clock::nowMillis)
        val landing = fakeLanding("sys-hang")
        preload.request(landing)
        assertTrue("前提：已经进入 Loading", preload.stateOf() is ArrivalBodyPreload.State.Loading)

        clock.advance(ArrivalPreloadTimeout.LIMIT_MILLIS - 1)
        assertTrue("差 1 ms 到上限时仍是 Loading", preload.stateOf() is ArrivalBodyPreload.State.Loading)
        assertFalse("没超时就不该放行", preload.isReadyForGate(landing))
    }

    @Test
    fun `预加载超时后转为失败并放行到站`() {
        val clock = FakeClock()
        val preload = ArrivalBodyPreload(executor = neverRunsExecutor, clockMillis = clock::nowMillis)
        val landing = fakeLanding("sys-hang")
        preload.request(landing)

        clock.advance(ArrivalPreloadTimeout.LIMIT_MILLIS)
        val state = preload.stateOf()
        assertTrue("超时后必须是 Failed（不是永远 Loading）", state is ArrivalBodyPreload.State.Failed)
        val failed = state as ArrivalBodyPreload.State.Failed
        assertEquals("失败记录要指向同一个落点系统", "sys-hang", failed.systemId)
        assertTrue("原因里要写明超时，便于日志归因", failed.reason.contains("超时"))
        assertTrue("超时也要放行门 1，否则飞船会一直飞（缺口 #22）", preload.isReadyForGate(landing))
    }

    @Test
    fun `超时判定边界含上限本身`() {
        assertFalse(ArrivalPreloadTimeout.overdue(1_000L, 1_000L + ArrivalPreloadTimeout.LIMIT_MILLIS - 1))
        assertTrue(ArrivalPreloadTimeout.overdue(1_000L, 1_000L + ArrivalPreloadTimeout.LIMIT_MILLIS))
    }

    /** 可推进的假时钟：毫秒，起点任意（只比较差值）。 */
    private class FakeClock {
        private var now = 10_000L

        /** 当前毫秒。 */
        fun nowMillis(): Long = now

        /** 往前推进 [millis] 毫秒。 */
        fun advance(millis: Long) {
            now += millis
        }
    }

    /**
     * 丢任务执行的线程池：模拟"后台任务卡住、永远不结束"。
     *
     * 用它而不是真的 sleep，用例才能确定性地走到超时分支（不受机器快慢影响）。
     */
    private val neverRunsExecutor: ExecutorService =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) = Unit
            override fun shutdown() = Unit
            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
            override fun isShutdown(): Boolean = false
            override fun isTerminated(): Boolean = false
            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = false
        }

    @Test
    fun onlyTheLatestApproachCanOpenTheGateEvenIfTheOlderTaskFinishesLast() {
        val tasks = mutableListOf<Runnable>()
        val queued = object : ExecutorService by neverRunsExecutor {
            override fun execute(command: Runnable) { tasks += command }
        }
        val preload = ArrivalBodyPreload(executor = queued)
        val first = fakeLanding("chart:group/1014/g0/s2")
        val second = first.copy(centerDirection = Vec3.UP)
        preload.request(first)
        preload.request(first.copy())
        assertEquals(1, tasks.size)
        preload.request(second)
        assertEquals(2, tasks.size)
        tasks.last().run()
        assertTrue(preload.isReadyForGate(second))
        val ready = checkNotNull(preload.peekReady(second.system.id))
        assertFalse(preload.isBoundForGate(second, null))
        assertFalse(preload.isBoundForGate(second, ready.copy()))
        assertFalse(preload.isBoundForGate(first, ready))
        assertTrue(preload.isBoundForGate(second, ready))
        assertFalse(preload.isReadyForGate(first))
        tasks.first().run()
        assertEquals(Vec3.UP, preload.peekReady(first.system.id)?.centerDirection)
        assertFalse(preload.isReadyForGate(first))
    }

    private fun fakeLanding(systemId: String): LandingSite {
        val system =
            WarpTarget(
                id = systemId,
                name = "Test",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = Vec3.FORWARD,
                distanceLightYears = 1.0,
            )
        return LandingSite(
            system = system,
            centerDirection = Vec3.FORWARD,
            distanceFromCenterAu = 0.1,
            location = WarpLocation(systemId = systemId),
        )
    }
}
