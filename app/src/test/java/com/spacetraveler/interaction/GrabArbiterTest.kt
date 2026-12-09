package com.spacetraveler.interaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabArbiter] 的决策表用例（JVM，纯函数，无 SDK）。
 *
 * 场景口径：手球半径 0.055 m + 物体侧余量 0.010 m，够得到 = 壳间隙 ≤ 0.065 m。
 * 用例里的间隙都取自这个量级（0–0.06 m），不是随手编的数。
 */
class GrabArbiterTest {

    private fun offer(
        id: String,
        gapM: Float,
        insideReach: Boolean = true,
        module: String = "test",
    ): GrabOffer = GrabOffer(partId = id, moduleId = module, gapM = gapM, insideReach = insideReach)

    @Test
    fun `没有候选时不给 token`() {
        val decision = GrabArbiter.arbitrate(emptyList(), currentPartId = null)

        assertNull(decision.partId)
        assertEquals(GrabDecisionReason.EMPTY, decision.reason)
        assertFalse(decision.ambiguous)
    }

    @Test
    fun `够不到的候选不参与仲裁`() {
        val offers = listOf(offer("tablet", gapM = 0.2f, insideReach = false))

        val decision = GrabArbiter.arbitrate(offers, currentPartId = null)

        assertNull(decision.partId)
        assertEquals(GrabDecisionReason.EMPTY, decision.reason)
    }

    @Test
    fun `无持有者时最近的赢`() {
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.040f),
                offer(GrabCatalog.tablet.id, gapM = 0.012f),
                offer(GrabCatalog.throttleLever.id, gapM = 0.050f),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = null)

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.DISTANCE, decision.reason)
        assertEquals(0.012f, decision.bestGapM, 1e-6f)
        assertEquals(0.040f, decision.runnerUpGapM, 1e-6f)
    }

    @Test
    fun `连续性优先于距离——已抓者不会被更近的候选挤掉`() {
        val offers =
            listOf(
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
                offer(GrabCatalog.console.id, gapM = 0.050f),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = GrabCatalog.console.id)

        assertEquals(GrabCatalog.console.id, decision.partId)
        assertEquals(GrabDecisionReason.CONTINUITY, decision.reason)
    }

    @Test
    fun `持有者已不在够得到的范围时立刻让位`() {
        val offers =
            listOf(
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
                offer(GrabCatalog.console.id, gapM = 0.090f, insideReach = false),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = GrabCatalog.console.id)

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.DISTANCE, decision.reason)
    }

    @Test
    fun `新赢家没有明显更近时保持上一帧赢家`() {
        // 4 mm 差距 < GRAB_ENTER_MARGIN_M(5 mm)：手抖一下不该换件
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.030f),
                offer(GrabCatalog.tablet.id, gapM = 0.026f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                previousPartId = GrabCatalog.console.id,
            )

        assertEquals(GrabCatalog.console.id, decision.partId)
        assertEquals(GrabDecisionReason.HYSTERESIS_HOLD, decision.reason)
    }

    @Test
    fun `新赢家明显更近时按距离换手`() {
        // 20 mm 差距 > 5 mm：明确更近就该换
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.050f),
                offer(GrabCatalog.tablet.id, gapM = 0.030f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                previousPartId = GrabCatalog.console.id,
            )

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.DISTANCE, decision.reason)
    }

    @Test
    fun `前两名差小于 1 cm 记为模糊`() {
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.0300f),
                offer(GrabCatalog.tablet.id, gapM = 0.0380f),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = null)

        assertTrue(decision.ambiguous)
        assertEquals(GrabCatalog.console.id, decision.partId)
    }

    @Test
    fun `前两名差大于 1 cm 不算模糊`() {
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.0200f),
                offer(GrabCatalog.tablet.id, gapM = 0.0450f),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = null)

        assertFalse(decision.ambiguous)
    }

    @Test
    fun `同间隙按清单顺序取，保证确定性`() {
        // 清单顺序：console(4) 在 tablet(10) 之前
        val offers =
            listOf(
                offer(GrabCatalog.tablet.id, gapM = 0.030f),
                offer(GrabCatalog.console.id, gapM = 0.030f),
            )

        val first = GrabArbiter.arbitrate(offers, currentPartId = null)
        val reversed = GrabArbiter.arbitrate(offers.reversed(), currentPartId = null)

        assertEquals(GrabCatalog.console.id, first.partId)
        assertEquals(GrabCatalog.console.id, reversed.partId)
    }

    @Test
    fun `顺序赢家按清单顺序而不是距离，供影子模式算偏离`() {
        val offers =
            listOf(
                offer(GrabCatalog.telescopeStand.id, gapM = 0.050f),
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
            )

        val decision = GrabArbiter.arbitrate(offers, currentPartId = null)

        // 距离赢家是平板；帧序赢家是清单里更靠前的望远镜支架
        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabCatalog.telescopeStand.id, decision.orderWinnerPartId)
    }

    @Test
    fun `换手判定只在真正换人时为真`() {
        val decision =
            GrabArbiter.arbitrate(
                listOf(offer(GrabCatalog.tablet.id, gapM = 0.01f)),
                currentPartId = null,
            )

        assertTrue(GrabArbiter.isHandOff(decision, currentPartId = null))
        assertFalse(GrabArbiter.isHandOff(decision, currentPartId = GrabCatalog.tablet.id))
    }

    @Test
    fun `意图窗口只能赢几乎并列的情况`() {
        // 平板 0.010，望远镜支架 0.016：差 6 mm ≤ 8 mm 容差 → 采纳累积倾向
        val offers =
            listOf(
                offer(GrabCatalog.telescopeStand.id, gapM = 0.016f),
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                intentWinnerPartId = GrabCatalog.telescopeStand.id,
            )

        assertEquals(GrabCatalog.telescopeStand.id, decision.partId)
        assertEquals(GrabDecisionReason.INTENT_WINDOW, decision.reason)
    }

    @Test
    fun `明显更近的一件不被意图窗口翻越`() {
        // 平板 0.005，望远镜支架 0.030：差 25 mm > 8 mm 容差 → 最近的照旧赢
        val offers =
            listOf(
                offer(GrabCatalog.telescopeStand.id, gapM = 0.030f),
                offer(GrabCatalog.tablet.id, gapM = 0.005f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                intentWinnerPartId = GrabCatalog.telescopeStand.id,
            )

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.DISTANCE, decision.reason)
    }

    @Test
    fun `持有期间意图窗口无权改变归属`() {
        // 手上的平板差 2 cm，另一件贴住（0 mm）：连续性优先，不许换手
        val offers =
            listOf(
                offer(GrabCatalog.tablet.id, gapM = 0.020f),
                offer(GrabCatalog.console.id, gapM = 0.000f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = GrabCatalog.tablet.id,
                intentWinnerPartId = GrabCatalog.console.id,
            )

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.CONTINUITY, decision.reason)
    }

    @Test
    fun `意图赢家自己够不到时退回距离最近`() {
        val offers =
            listOf(
                offer(GrabCatalog.telescopeStand.id, gapM = 0.080f, insideReach = false),
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                intentWinnerPartId = GrabCatalog.telescopeStand.id,
            )

        assertEquals(GrabCatalog.tablet.id, decision.partId)
        assertEquals(GrabDecisionReason.DISTANCE, decision.reason)
    }

    @Test
    fun `采纳意图后 runnerUp 记的是最近者间隙`() {
        val offers =
            listOf(
                offer(GrabCatalog.telescopeStand.id, gapM = 0.016f),
                offer(GrabCatalog.tablet.id, gapM = 0.010f),
            )

        val decision =
            GrabArbiter.arbitrate(
                offers,
                currentPartId = null,
                intentWinnerPartId = GrabCatalog.telescopeStand.id,
            )

        assertEquals(0.016f, decision.bestGapM, 1e-5f)
        assertEquals(0.010f, decision.runnerUpGapM, 1e-5f)
    }
}
