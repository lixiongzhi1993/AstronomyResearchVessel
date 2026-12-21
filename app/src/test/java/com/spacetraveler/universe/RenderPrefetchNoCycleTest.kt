package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderCandidate
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTargetClassifier
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **评审 R3 的锁**：预判窗不得读取本帧角色。
 *
 * 一稿写 `prefetchWindow = f(tier)`，而 `tier` 依赖角色、角色依赖 `tEnter`、
 * `tEnter` 依赖 `prefetchWindow` —— 环形依赖，实现必然死循环或每帧震荡。
 *
 * 本类锁三件事：
 * 1. [RenderTargetClassifier.classify] 是纯函数：同一输入两次结果完全一致；
 * 2. 角色只被**计算**，不会反过来改变本次分类（没有隐藏的二次判定）；
 * 3. 预判窗只影响"预判中的候选"是否入选，不改变已入视候选的角色。
 */
class RenderPrefetchNoCycleTest {

    private val forward = DoubleVec3(1.0, 0.0, 0.0)

    private fun direction(degrees: Double): DoubleVec3 =
        DoubleVec3(cos(Math.toRadians(degrees)), sin(Math.toRadians(degrees)), 0.0)

    private fun candidate(
        id: String,
        physicalHalfAngleDegrees: Double,
        angleToForward: Double,
        approachRateDegreesPerSecond: Double = 0.0,
    ): RenderCandidate =
        RenderCandidate(
            id = id,
            direction = direction(angleToForward),
            physicalHalfAngleDegrees = physicalHalfAngleDegrees,
            displayHalfAngleDegrees = physicalHalfAngleDegrees,
            kind = RenderBodyKind.ROCKY,
            approachRateDegreesPerSecond = approachRateDegreesPerSecond,
        )

    /** 同一批候选：一个已入视、一个 20 s 后才入视。 */
    private fun inputs(): List<RenderCandidate> =
        listOf(
            candidate("sighted", physicalHalfAngleDegrees = 5.0, angleToForward = 0.0),
            // gap = 60 − 1 − 49 = 10°，闭合 0.5°/s ⇒ 20 s
            candidate("later", physicalHalfAngleDegrees = 1.0, angleToForward = 60.0, approachRateDegreesPerSecond = 0.5),
        )

    @Test
    fun `同一输入两次分类结果完全一致`() {
        val first = RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        val second = RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        assertEquals(first, second)
    }

    @Test
    fun `角色不会反过来改变本次分类`() {
        // 反复用"上一帧结果里的角色"去问层级 —— 只要不把角色写回 classify 的入参，
        // 本次分类结果就必须逐字不变（这正是 R3 要求的单向数据流）。
        val frame = RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        repeat(5) {
            // 这里读角色只用于算装载估计（上一帧的事），不回灌给 classify
            val roles = frame.entries.associate { it.id to it.role }
            assertTrue(roles.isNotEmpty())
            assertEquals(
                frame,
                RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 3.0),
            )
        }
    }

    @Test
    fun `预判窗只改变预判候选是否入选`() {
        val narrow = RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        val wide = RenderTargetClassifier.classify(inputs(), forward, navTargetId = null, prefetchWindowSeconds = 45.0)

        // 已入视的那个角色不受窗口影响
        assertEquals(RenderRole.SALIENT, narrow.roleOf("sighted"))
        assertEquals(RenderRole.SALIENT, wide.roleOf("sighted"))

        // 20 s 后才入视：3 s 窗口里只是背景，45 s 窗口里进次目标队列
        assertEquals(RenderRole.AMBIENT, narrow.roleOf("later"))
        assertEquals(RenderRole.SECONDARY, wide.roleOf("later"))
    }

    @Test
    fun `用上一帧层级估出的窗口是稳定的`() {
        // 上一帧层级固定 ⇒ 窗口固定（不会因为本帧分类结果而抖动）
        val estimateSeconds = 8.0
        val windowA = RenderTargetClassifier.prefetchWindowSeconds(estimateSeconds)
        val windowB = RenderTargetClassifier.prefetchWindowSeconds(estimateSeconds)
        assertEquals(windowA, windowB, 0.0)
        assertEquals(14.0, windowA, 1e-12)
    }
}
