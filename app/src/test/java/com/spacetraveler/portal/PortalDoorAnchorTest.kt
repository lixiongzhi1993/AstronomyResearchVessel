package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PortalDoorAnchor]：跨门锚点"什么时候有效"的规则（BUG-0284 的回归锁）。
 *
 * 这层存在的理由是**走路与传送在采样上只差一个步长**：
 * - 走路：每帧几厘米，跨越点插值有意义 ⇒ 必须判穿门（否则 BUG-0240 回来）；
 * - 传送：一帧几米（`avatar travel`），跨越点是插值出来的虚构点 ⇒ 必须先作废锚点。
 *
 * 判据只能由调用方声明，所以用例按"调用方声明之后的契约"写，而不是按步长阈值写。
 */
class PortalDoorAnchorTest {

    /** 门正面朝 Stage `−Z`（偏航 0），底面 Y = 0，中心在原点。 */
    private val door =
        DoorPose(
            centerM = HorizontalPoint(0.0, 0.0),
            floorYM = 0.0,
            yawRadians = 0f,
        )

    /** 站在门正面 `offsetM` 米处的眼位（正 = 正面侧在 `−Z`，负 = 背面侧在 `+Z`）。 */
    private fun eyeXZ(offsetM: Double): HorizontalPoint = HorizontalPoint(0.0, 0.0 - offsetM)

    private fun PortalDoorAnchor.tick(offsetM: Double): DoorTickResult =
        step(
            eyeXZ = eyeXZ(offsetM),
            eyeYM = 1.602,
            pose = door,
            previousSide = null,
        )

    @Test
    fun `不作废锚点时一次三米平移会被判成穿门（BUG-0284 的复现形态）`() {
        val anchor = PortalDoorAnchor()
        anchor.tick(2.0) // 出舱点：站在舱外门正面 2.00 m

        // 一帧内眼位被搬到背面 1.00 m：3 m 的调试平移，不是走过去的
        val step = anchor.tick(-1.0)

        assertEquals(DoorTraversal.THROUGH, step.traversal)
        assertTrue(step.towardBack)
    }

    @Test
    fun `声明传送后同样的一步不判穿门（BUG-0284 的修复形态）`() {
        val anchor = PortalDoorAnchor()
        anchor.tick(2.0)

        anchor.invalidate() // 调用方声明：这一帧是传送，不是走路
        val step = anchor.tick(-1.0)

        assertEquals(DoorTraversal.NONE, step.traversal)
        // 观察侧仍按真实眼位报（呈现要跟着走），只是不传送
        assertEquals(DoorFaceSide.BACK, step.side)
    }

    @Test
    fun `传送之后不会补一帧假跨越`() {
        val anchor = PortalDoorAnchor()
        anchor.tick(2.0)

        anchor.invalidate()
        anchor.tick(-1.0) // 传送落点
        val next = anchor.tick(-0.9) // 传送后的第一帧走路：同侧，仍不跨越

        assertEquals(DoorTraversal.NONE, next.traversal)
    }

    @Test
    fun `一次二十五米的传送同样不判穿门`() {
        val anchor = PortalDoorAnchor()
        anchor.tick(2.0)

        anchor.invalidate()
        val step = anchor.tick(-23.0)

        assertEquals(DoorTraversal.NONE, step.traversal)
    }

    @Test
    fun `作废之后真实走路仍然判穿门且只判一次（BUG-0240 不回归）`() {
        val anchor = PortalDoorAnchor()
        anchor.tick(2.0)

        // 1.2 m/s、60 fps ≈ 每帧 2 cm：以 2.5 cm 步长从 +2.00 走到 −0.50
        var traversalCount = 0
        var towardBackCount = 0
        var offset = 2.0
        while (offset > -0.5) {
            offset -= 0.025
            val step = anchor.tick(offset)
            if (step.traversal == DoorTraversal.THROUGH) {
                traversalCount += 1
                if (step.towardBack) towardBackCount += 1
            }
        }

        assertEquals(1, traversalCount)
        assertEquals(1, towardBackCount)
    }
}
