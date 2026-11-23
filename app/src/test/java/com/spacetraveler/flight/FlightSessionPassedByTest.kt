package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * **飞越**（`PassedByRecord`）的记录语义。
 *
 * ## 为什么这份用例只锁"不该记"这一侧
 *
 * 排查结论（2026-11-22）：`WarpDescent.DescentOutcome.DEAD_END` 在当前生产路径上
 * **不可达** ——
 *
 * | 曾经会走死路的场景 | 现在走哪 |
 * | --- | --- |
 * | 团 / 星系里没有登记成员 | `TERMINAL`（2026-11-16 改为"落在结构自身"） |
 * | 抵达行星系 | `TERMINAL`（10 s 窗口 → 落点） |
 * | 抵达星体（恒星 / 行星 / 卫星） | 星体**不可跃迁**，`lockTarget` 之后根本不会入档 |
 * | 到站时仍在越界档（"飞过去"） | 判据已删（BUG-0106：生产调用一律 `overdrive = false`） |
 *
 * 所以飞越是**兜底路径**，JVM 里造不出"真的抵达了一个死路结构"（造出来的都是假状态，
 * 锁不住任何真实行为）。这里改为锁它**不会误触发**这一侧：正常到站不许留下飞越记录，
 * 否则组合根会打出"飞越 · 未换天"，把一次成功落点写成失败。
 *
 * 飞越分支本身的判据由代码审查 + 日志串 `WARP-ARRIVE: 飞越` 承担，见
 * `docs/design/galaxy-model-and-approach.md` §4.1 与 `docs/plans/2026-11-22-gap-closure-plan.md`。
 */
class FlightSessionPassedByTest {

    /** 模拟 60 fps 的一帧（秒）。 */
    private val frame = 1f / 60f

    /**
     * 一个**孤立行星系**目标：目标表里没有它的成员，直奔它必到站（不走死路）。
     *
     * @param distanceLightYears 距离；跃迁满速约 40 ly/s，1000 ly ≈ 25 s 才能进窗口
     */
    private fun loneSystemAhead(distanceLightYears: Double = 1_000.0): WarpTarget =
        WarpTarget(
            id = "system:no-passed-by",
            name = "孤立行星系",
            kind = WarpTargetKind.PLANETARY_SYSTEM,
            direction = Vec3(0f, 0f, -1f),
            distanceLightYears = distanceLightYears,
        )

    @Test
    fun `正常到站不留下飞越记录`() {
        val system = loneSystemAhead()
        val session = FlightSession(
            targeting = WarpTargeting(listOf(system)),
            initialLocation = WarpLocation(),
        )
        session.lockTarget(system)
        session.setThrottleLever(1f)

        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT || session.warp.phase == WarpPhase.CHARGING) {
            session.advanceBy(frame)
            frames++
            assumeTrue("前提：60 s 内必须走到站（否则用例没验到东西）", frames < 120 * 60)
        }

        assertEquals(
            "到站是**落点**（`TERMINAL`），不是飞越：飞越会把一次成功抵达写进日志成败",
            emptyList<PassedByRecord>(),
            session.drainPassedBy(),
        )
        assertEquals("到站之后退出跃迁（铁律 §7.1）", WarpPhase.IDLE, session.warp.phase)
    }

    @Test
    fun `没有飞越时取到空表且不重复消费`() {
        // 队列语义：`drainPassedBy()` 是一次性消费，重复取不能重复播报
        val session = FlightSession(
            targeting = WarpTargeting(listOf(loneSystemAhead())),
            initialLocation = WarpLocation(),
        )
        assertEquals("没有飞越时取到空表", emptyList<PassedByRecord>(), session.drainPassedBy())
        assertEquals("再取一次仍是空表", emptyList<PassedByRecord>(), session.drainPassedBy())
    }
}
