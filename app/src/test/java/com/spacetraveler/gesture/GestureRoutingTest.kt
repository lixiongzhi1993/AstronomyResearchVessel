package com.spacetraveler.gesture

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GestureRouting] 的决策表用例（JVM，纯函数，无 SDK）。
 *
 * 场景口径沿用 `GrabCatalog` 的既有值：够得到 = 球面间隙 ≤ 该目标自己的余量
 * （舱内多数部位 0.065 m、平板 0.095 m、锚点模型 0.12 m）。用例里的距离都取这个量级。
 */
class GestureRoutingTest {

    private val grabOnly = setOf(GestureKind.GRAB)
    private val pinchOrGrab = setOf(GestureKind.GRAB, GestureKind.PINCH)

    private fun target(
        id: String,
        centerM: Vec3,
        radiusM: Float = 0f,
        reachM: Float = 0.065f,
        accepts: Set<GestureKind> = grabOnly,
    ): GestureTarget =
        GestureTarget(id = id, centerM = centerM, radiusM = radiusM, reachM = reachM, accepts = accepts)

    @Test
    fun `没有手势时不分配`() {
        val decision = GestureRouting.route(null, Vec3(0f, 0f, 0f), emptyList(), latchedTargetId = null)

        assertNull(decision.targetId)
        assertEquals(RouteReason.NO_GESTURE, decision.reason)
    }

    @Test
    fun `有手势但没有手的位置时不分配`() {
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                null,
                listOf(target("a", Vec3(0f, 0f, 0f))),
                latchedTargetId = null,
            )

        assertNull(decision.targetId)
        assertEquals(RouteReason.NO_HAND, decision.reason)
    }

    @Test
    fun `空手时取最近的目标`() {
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(
                    target("far", Vec3(0f, 0f, -0.05f)),
                    target("near", Vec3(0f, 0f, -0.01f)),
                ),
                latchedTargetId = null,
            )

        assertEquals("near", decision.targetId)
        assertEquals(RouteReason.NEAREST, decision.reason)
    }

    @Test
    fun `不接受这种手势的目标不参与比较`() {
        // 掐捏：更近的握拳专用目标必须让位给稍远、但接受掐捏的目标
        val decision =
            GestureRouting.route(
                GestureKind.PINCH,
                Vec3(0f, 0f, 0f),
                listOf(
                    target("grabOnly", Vec3(0f, 0f, -0.01f), accepts = grabOnly),
                    target("pinchable", Vec3(0f, 0f, -0.04f), accepts = pinchOrGrab),
                ),
                latchedTargetId = null,
            )

        assertEquals("pinchable", decision.targetId)
        assertEquals(1, decision.rejectedByCapability)
    }

    @Test
    fun `锁定目标仍然够得到时不改判`() {
        // 锁存连续性：另一个目标明显更近，但已锁存的目标仍够得到 → 保持
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(
                    target("closer", Vec3(0f, 0f, -0.005f)),
                    target("latched", Vec3(0f, 0f, -0.060f)),
                ),
                latchedTargetId = "latched",
            )

        assertEquals("latched", decision.targetId)
        assertEquals(RouteReason.LATCH_CONTINUITY, decision.reason)
        assertEquals(1, decision.evaluated)
    }

    @Test
    fun `锁定目标走开后就交回最近者`() {
        // 注意：这里只锁"分配层"的口径；"绝不改抓第二件"由 [HandGestureLatch] 保证
        // （它看到 routed ≠ held 时放掉，而不是采纳新的最近者）。
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(
                    target("latched", Vec3(0f, 0f, -0.50f)),
                    target("other", Vec3(0f, 0f, -0.02f)),
                ),
                latchedTargetId = "latched",
            )

        assertEquals("other", decision.targetId)
        assertEquals(RouteReason.NEAREST, decision.reason)
    }

    @Test
    fun `目标不接受当前手势时锁存立即失效`() {
        val decision =
            GestureRouting.route(
                GestureKind.PINCH,
                Vec3(0f, 0f, 0f),
                listOf(
                    target("latched", Vec3(0f, 0f, -0.01f), accepts = grabOnly),
                    target("pinchable", Vec3(0f, 0f, -0.05f), accepts = pinchOrGrab),
                ),
                latchedTargetId = "latched",
            )

        assertEquals("pinchable", decision.targetId)
    }

    @Test
    fun `球面间隙要把目标的半径减掉`() {
        // 手在球心 0.10 m 外，球半径 0.05 m → 球面间隙 0.05 m ≤ 0.065 m，够得到
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(target("big", Vec3(0f, 0f, -0.10f), radiusM = 0.05f)),
                latchedTargetId = null,
            )

        assertEquals("big", decision.targetId)
        assertEquals(0.05f, decision.gapM, 0.0001f)
    }

    @Test
    fun `刚好在余量边界上算够得到`() {
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(target("edge", Vec3(0f, 0f, -0.065f))),
                latchedTargetId = null,
            )

        assertEquals("edge", decision.targetId)
    }

    @Test
    fun `超出余量一点点就不算够得到`() {
        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                listOf(target("edge", Vec3(0f, 0f, -0.0655f))),
                latchedTargetId = null,
            )

        assertNull(decision.targetId)
        assertEquals(RouteReason.EMPTY, decision.reason)
    }

    @Test
    fun `远处的目标被广相位跳过 不做开方`() {
        // 100 个 1 m 外的目标：全部应记进 skipped，evaluated 必须是 0
        val far = (0 until 100).map { index -> target("far$index", Vec3(1f, 0f, index * 0.01f)) }

        val decision =
            GestureRouting.route(GestureKind.GRAB, Vec3(0f, 0f, 0f), far, latchedTargetId = null)

        assertNull(decision.targetId)
        assertEquals(0, decision.evaluated)
        assertEquals(100, decision.skipped)
    }

    @Test
    fun `物体数量增加时评估数只随够得到的候选增长`() {
        // 场景内物体变多（+200 个远处物体），够得到的只有 2 个：
        // 评估数必须仍是 2 —— 这是"响应率不随物体数量下降"的结构性判据。
        val near =
            listOf(
                target("near1", Vec3(0f, 0f, -0.01f)),
                target("near2", Vec3(0f, 0f, -0.03f)),
            )
        val far = (0 until 200).map { index -> target("far$index", Vec3(0f, 2f, index * 0.01f)) }

        val decision =
            GestureRouting.route(
                GestureKind.GRAB,
                Vec3(0f, 0f, 0f),
                near + far,
                latchedTargetId = null,
            )

        assertEquals("near1", decision.targetId)
        assertEquals(2, decision.evaluated)
        assertEquals(200, decision.skipped)
    }

    @Test
    fun `同间隙时按 id 取小的 结论与遍历顺序无关`() {
        val a = target("aaa", Vec3(0f, 0f, -0.02f))
        val b = target("bbb", Vec3(0f, 0f, -0.02f))

        val forward =
            GestureRouting.route(GestureKind.GRAB, Vec3(0f, 0f, 0f), listOf(a, b), latchedTargetId = null)
        val reversed =
            GestureRouting.route(GestureKind.GRAB, Vec3(0f, 0f, 0f), listOf(b, a), latchedTargetId = null)

        assertEquals(forward.targetId, reversed.targetId)
        assertEquals("aaa", forward.targetId)
    }

    @Test
    fun `坐标含 NaN 时跳过该目标而不是让结论变成 NaN`() {
        val bad = target("bad", Vec3(Float.NaN, 0f, 0f))
        val good = target("good", Vec3(0f, 0f, -0.02f))

        val decision =
            GestureRouting.route(GestureKind.GRAB, Vec3(0f, 0f, 0f), listOf(bad, good), latchedTargetId = null)

        assertEquals("good", decision.targetId)
        assertTrue(decision.skipped >= 1)
    }
}
