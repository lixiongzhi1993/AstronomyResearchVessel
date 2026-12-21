package com.spacetraveler.trace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **全流程卡滞看门狗**的判定锁。
 *
 * ## 为什么要单测
 *
 * 它唯一的职责是"该报的时候报一次、不该报的时候闭嘴"。这两种错误都很难在模拟器上看出来：
 *
 * - **漏报**：某段真的卡死 3 分钟，日志里却只有常规心跳 —— 于是又一次"跑不通但说不清"；
 * - **多报**：每帧一行 `STALL`，把真正有用的阶段行淹掉。
 *
 * 所以这里把三条边界写成可断言的行为：按上限报、只报一次、**换段或换动作令牌重新计时**。
 * 2026-11-26 追加一条：无界令牌（`END` / `WAIT_LOAD` / `WAIT_MATCH`）不判卡滞 ——
 * 它们等的是终态、预加载与剩余航程，量级和 `WARP_TRANSIT` 一样无界。
 */
class FlowWatchdogTest {
    /** 固定上限表，避免测试跟着 `DEFAULT_LIMITS` 的调参抖动。 */
    private val limits =
        mapOf(
            FlowStage.WARP_CHARGE to 6.0,
            FlowStage.SURFACE_SCAN to 75.0,
        )

    @Test
    fun `还没收到阶段事件时不报`() {
        val watchdog = FlowWatchdog(limits)
        assertNull(watchdog.tick(nowSeconds = 1_000.0))
    }

    @Test
    fun `停留未到上限时不报`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        assertNull(watchdog.tick(nowSeconds = 105.9))
    }

    @Test
    fun `刚过上限时报一次并带上停留时长`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)

        val stall = watchdog.tick(nowSeconds = 106.0)

        assertEquals(FlowStage.WARP_CHARGE, stall?.stage)
        assertEquals("ENTER", stall?.step)
        assertEquals(6.0, stall!!.dwellSeconds, 1e-9)
        assertEquals(6.0, stall.limitSeconds, 1e-9)
    }

    @Test
    fun `同一段只报一次_之后每帧都安静`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        watchdog.tick(nowSeconds = 106.0)?.let { /* 第一次报告 */ }

        assertNull(watchdog.tick(nowSeconds = 107.0))
        assertNull(watchdog.tick(nowSeconds = 600.0))
    }

    @Test
    fun `同一令牌重复不重置计时`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "TICK", nowSeconds = 100.0)
        // 窗口每秒一个 TICK：如果**每次 note** 都重置，窗口永远不会被判卡住
        for (second in 1..5) {
            watchdog.note(FlowStage.WARP_CHARGE, "TICK", nowSeconds = 100.0 + second)
            assertNull(watchdog.tick(nowSeconds = 100.0 + second))
        }

        val stall = watchdog.tick(nowSeconds = 106.0)

        assertEquals("TICK", stall?.step)
        assertEquals(6.0, stall!!.dwellSeconds, 1e-9)
    }

    @Test
    fun `令牌变化从新令牌起算`() {
        // 2026-11-26：`WAIT_LOAD → WAIT_MATCH → OPEN → TICK` 是真实推进，
        // 前一步的等待不该算到后一步头上（否则 `WARP_WINDOW` 每次必报）
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        watchdog.note(FlowStage.WARP_CHARGE, "TICK", nowSeconds = 105.0)

        assertNull(watchdog.tick(nowSeconds = 106.0))

        val stall = watchdog.tick(nowSeconds = 111.0)
        assertEquals("TICK", stall?.step)
        assertEquals(6.0, stall!!.dwellSeconds, 1e-9)
    }

    @Test
    fun `无界令牌不判卡滞`() {
        // 这三步没有"该收敛"的东西：
        // - `END`：抵达扑面收尾，之后等玩家操作（2026-11-26 每次必误报）
        // - `WAIT_LOAD` / `WAIT_MATCH`：等预加载 73 s、等剩余航程 79 s（实测，KB C86）
        val watchdog = FlowWatchdog(limits)
        for (token in listOf("END", "WAIT_LOAD", "WAIT_MATCH")) {
            watchdog.reset()
            watchdog.note(FlowStage.ARRIVAL_APPROACH, token, nowSeconds = 100.0)
            assertNull(watchdog.tick(nowSeconds = 600.0))
        }
    }

    @Test
    fun `换段重新计时且可以再报一次`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        watchdog.tick(nowSeconds = 106.0)?.let { /* 充能卡住，已报 */ }

        watchdog.note(FlowStage.SURFACE_SCAN, "ENTER", nowSeconds = 200.0)
        assertNull(watchdog.tick(nowSeconds = 274.0))

        val stall = watchdog.tick(nowSeconds = 275.0)
        assertEquals(FlowStage.SURFACE_SCAN, stall?.stage)
        assertEquals("ENTER", stall?.step)
    }

    @Test
    fun `不在上限表里的阶段不报`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_TRANSIT, "ENTER", nowSeconds = 0.0)
        assertNull(watchdog.tick(nowSeconds = 3_600.0))
    }

    @Test
    fun `非有限时刻不报`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        assertNull(watchdog.tick(nowSeconds = Double.NaN))
        assertNull(watchdog.tick(nowSeconds = Double.POSITIVE_INFINITY))
    }

    @Test
    fun `reset 之后回到未开始状态`() {
        val watchdog = FlowWatchdog(limits)
        watchdog.note(FlowStage.WARP_CHARGE, "ENTER", nowSeconds = 100.0)
        watchdog.tick(nowSeconds = 106.0)?.let { /* 已报 */ }

        watchdog.reset()

        assertNull(watchdog.stage)
        assertEquals("", watchdog.step)
        assertNull(watchdog.tick(nowSeconds = 1_000.0))
    }

    @Test
    fun `默认表覆盖整条流程的关键段且都大于零`() {
        // 回归锁：调参时把某一段从表里删掉，会让那一类卡死重新变成"日志里看不出来"
        val monitored =
            setOf(
                FlowStage.WARP_ALIGN,
                FlowStage.WARP_CHARGE,
                FlowStage.WARP_WINDOW,
                FlowStage.ARRIVAL_BODIES,
                FlowStage.ARRIVAL_APPROACH,
                FlowStage.SURFACE_APPROACH,
                FlowStage.SURFACE_LEVEL,
                FlowStage.SURFACE_SCAN,
                FlowStage.SURFACE_DESCENT,
                FlowStage.TAKEOFF,
            )
        assertEquals(monitored, FlowWatchdog.DEFAULT_LIMITS.keys)
        assertTrue(FlowWatchdog.DEFAULT_LIMITS.values.all { it > 0.0 })
    }

    @Test
    fun `窗口上限盖住实测冻结时长`() {
        // 回归锁（KB C86）：窗口冻结等目标天体预加载实测 76 s（TICK 17.3 s → 93 s）。
        // 压回 15 s / 30 s 会让每一趟跨系到站都误报一次，看门狗重新变成噪声。
        assertTrue(FlowWatchdog.DEFAULT_LIMITS.getValue(FlowStage.WARP_WINDOW) >= 80.0)
    }

    @Test
    fun `无界令牌表的口径`() {
        // 这张表是"哪些等待不该有上限"的唯一出处，改名 / 漏项会让误报静默回归
        assertEquals(setOf("END", "WAIT_LOAD", "WAIT_MATCH"), FlowWatchdog.UNMONITORED_STEPS)
    }

    @Test
    fun `阶段令牌稳定且顺序递增`() {
        // 脚本按 token 解析日志：改名会让 tools/debug/flow-check.ps1 静默匹配不到
        assertEquals("WARP_CHARGE", FlowStage.WARP_CHARGE.token)
        assertEquals("FLIGHT_RESUME", FlowStage.FLIGHT_RESUME.token)
        val ordered = FlowStage.values().map { it.order }
        assertEquals(ordered.sorted(), ordered)
        assertSame(FlowStage.WARP_LOCK, FlowStage.values().minByOrNull { it.order })
    }
}
