package com.spacetraveler.universe

import com.spacetraveler.universe.LoadTimeEstimator
import com.spacetraveler.warp.LegLoadStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 装载耗时估计器的**行为锁**（负责人 2026-11-26：实测自适应）。
 *
 * 锁三件事：
 * 1. 没有样本时用先验（不能是 0，否则排期里装载段直接坍缩）；
 * 2. 每次实测都把估计往本机真值拉，几次之后由实测主导；
 * 3. 窗口滚动 —— 换了天体规模之后估计能跟上，不被很久以前的数据拖住。
 */
class LoadTimeEstimatorTest {

    /** 三个阶段的先验都可以注入，避免测试依赖产品默认值。 */
    private fun estimator(
        prior: Double = 8.0,
        window: Int = LoadTimeEstimator.WINDOW,
    ) = LoadTimeEstimator(
        priors = LegLoadStage.entries.associateWith { prior },
        window = window,
    )

    /** 无样本时估计 = 先验。 */
    @Test
    fun `没有样本时使用先验`() {
        val estimator = estimator(prior = 6.0)
        assertEquals(6.0, estimator.estimateSecondsOf(LegLoadStage.GALAXY_TO_SYSTEM), 1e-9)
        assertEquals(0, estimator.sampleCountOf(LegLoadStage.GALAXY_TO_SYSTEM))
    }

    /** 一次实测之后估计向实测靠近（但不会被单次值完全带走）。 */
    @Test
    fun `实测一次后向实测靠拢`() {
        val estimator = estimator(prior = 8.0)
        estimator.beginLoad(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 1_000)
        val measured = estimator.recordLoaded(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 5_000)
        assertEquals("实测值", 4.0, measured!!, 1e-9)
        val estimate = estimator.estimateSecondsOf(LegLoadStage.GALAXY_TO_SYSTEM)
        // (8 + 4) / 2 = 6.0
        assertEquals(6.0, estimate, 1e-3)
    }

    /** 连续几次同量级实测之后，估计基本等于实测值。 */
    @Test
    fun `几次实测后由实测主导`() {
        val estimator = estimator(prior = 20.0)
        repeat(4) { index ->
            estimator.beginLoad(LegLoadStage.CLUSTER_TO_GALAXY, nowMillis = index * 10_000L)
            estimator.recordLoaded(LegLoadStage.CLUSTER_TO_GALAXY, nowMillis = index * 10_000L + 2_000L)
        }
        val estimate = estimator.estimateSecondsOf(LegLoadStage.CLUSTER_TO_GALAXY)
        assertEquals("两次实测之后应当完全由实测决定", 2.0, estimate, 1e-9)
    }

    /** 三个阶段各自独立统计（天图与天体层耗时差一个量级，不能混在一起）。 */
    @Test
    fun `三个阶段独立统计`() {
        val estimator = estimator(prior = 5.0)
        estimator.beginLoad(LegLoadStage.CLUSTER_TO_GALAXY, nowMillis = 0)
        estimator.recordLoaded(LegLoadStage.CLUSTER_TO_GALAXY, nowMillis = 9_000)
        // 只有一次样本：(5 + 9) / 2 = 7
        assertEquals(7.0, estimator.estimateSecondsOf(LegLoadStage.CLUSTER_TO_GALAXY), 1e-9)
        assertEquals("另一级必须不受影响", 5.0, estimator.estimateSecondsOf(LegLoadStage.SYSTEM_TO_ARRIVAL), 1e-9)
    }

    /** 窗口滚动：最旧的样本被挤掉，估计能跟上新的量级。 */
    @Test
    fun `窗口滚动会忘掉旧数据`() {
        val estimator = estimator(prior = 10.0, window = 2)
        // 两次很慢的装载
        estimator.beginLoad(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 0)
        estimator.recordLoaded(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 10_000)
        estimator.beginLoad(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 20_000)
        estimator.recordLoaded(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 30_000)
        // 两次很快的装载：旧样本应当被挤出去
        estimator.beginLoad(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 40_000)
        estimator.recordLoaded(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 41_000)
        estimator.beginLoad(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 50_000)
        estimator.recordLoaded(LegLoadStage.GALAXY_TO_SYSTEM, nowMillis = 51_000)
        assertEquals(2, estimator.sampleCountOf(LegLoadStage.GALAXY_TO_SYSTEM))
        val estimate = estimator.estimateSecondsOf(LegLoadStage.GALAXY_TO_SYSTEM)
        assertTrue("估计应被新数据拉到 1 s 量级：$estimate", estimate < 3.0)
    }

    /** 没有 `beginLoad` 的"完成"不能当样本（否则 0 ms 会把估计压到下限）。 */
    @Test
    fun `没有起点时不记录样本`() {
        val estimator = estimator(prior = 7.0)
        assertNull(estimator.recordLoaded(LegLoadStage.SYSTEM_TO_ARRIVAL, nowMillis = 123L))
        assertEquals(0, estimator.sampleCountOf(LegLoadStage.SYSTEM_TO_ARRIVAL))
        assertEquals(7.0, estimator.estimateSecondsOf(LegLoadStage.SYSTEM_TO_ARRIVAL), 1e-9)
    }

    /** 估计值被夹在合法范围里（异常样本不能把排期压成 0 或拉到一分钟以上）。 */
    @Test
    fun `估计值夹在合法范围`() {
        val estimator = estimator(prior = 8.0)
        repeat(5) { index ->
            estimator.beginLoad(LegLoadStage.SYSTEM_TO_ARRIVAL, nowMillis = index * 100_000L)
            // 一次 120 s 的异常卡顿
            estimator.recordLoaded(LegLoadStage.SYSTEM_TO_ARRIVAL, nowMillis = index * 100_000L + 120_000L)
        }
        assertEquals(
            LoadTimeEstimator.MAX_ESTIMATE_SECONDS,
            estimator.estimateSecondsOf(LegLoadStage.SYSTEM_TO_ARRIVAL),
            1e-9,
        )
    }
}
