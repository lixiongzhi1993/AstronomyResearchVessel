package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分片截止时间的锁：**一帧的预算是上界，不是"开始下一片"的判据**。
 *
 * ## 锁的是什么（2026-12-11 真机）
 *
 * 旧实现一片固定 `高度 / 8` 行，低空（600–1500 m）一片实测 26–30 ms，
 * 已经超过当时的帧预算（25 ms，2026-12-11 重标为 6 ms，见
 * `porthole/SurfaceWindowRaster.kt` 的 `SURFACE_VIEW_FRAME_BUDGET_NANOS`）——
 * 而预算检查发生在片**之间**，于是"超预算"永远拦不住，真机帧体出现 44 ms 的周期性尖峰（p95）。
 *
 * 现在的判据：`renderNextSlice(deadlineNanos)` 按**行**判截止，且至少画一行。
 * 本测试锁两件事：
 *
 * 1. 截止时间已过 ⇒ 每次调用只推进一行（预算不可被单片突破，也不会不推进）；
 * 2. 不传截止时间 ⇒ 一次调用画完整幅（离线渲染 / 单测路径不变）。
 *
 * 只判"推进了几行"，不判耗时：墙钟在共享机器上不可重复（同 `SurfaceViewPreviewTest` 的理由）。
 */
class SurfaceViewSliceBudgetTest {

    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -0.5),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = 0.15,
            halfHeightM = 0.1139,
        )

    /** 图像很小：这里只判行游标，不判画面。 */
    private val widthPx = 8
    private val heightPx = 6

    private fun newJob(): SurfaceViewRasterizer.SliceJob =
        SurfaceViewRasterizer.SliceJob(
            eyeM = DoubleVec3.ZERO,
            viewport = viewport,
            painter =
                TerrainSurfacePainter(
                    body = earth,
                    field = TerrainHeightField.forBody(earth),
                    toBodyX = DoubleVec3(1.0, 0.0, 0.0),
                    toBodyY = DoubleVec3(0.0, 1.0, 0.0),
                    toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
                    sunDirectionBody = DoubleVec3(0.45, 0.35, 0.82).normalized(),
                    centerDirectionUnit = DoubleVec3(0.0, 0.0, -1.0),
                    eyeDistanceM = earth.radiusM + 30_000.0,
                ),
            widthPx = widthPx,
            heightPx = heightPx,
        )

    @Test
    fun `截止时间已过时每次只推进一行`() {
        val job = newJob()
        val expired = System.nanoTime() - 1

        var calls = 0
        while (!job.isComplete) {
            val before = job.progressFraction
            job.renderNextSlice(expired)
            calls++
            assertEquals(
                "截止时间已过时一次调用必须正好推进一行",
                before + 1.0 / heightPx,
                job.progressFraction,
                1e-9,
            )
            assertTrue("不能无限推（最多 heightPx 次）", calls <= heightPx)
        }
        assertEquals(heightPx, calls)
    }

    @Test
    fun `不传截止时间时一次画完整幅`() {
        val job = newJob()
        assertFalse(job.isComplete)
        job.renderNextSlice()
        assertTrue("默认截止时间 = 画完", job.isComplete)
        assertEquals(1.0, job.progressFraction, 0.0)
    }
}
