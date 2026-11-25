package com.spacetraveler.egress

import com.spacetraveler.surface.TerrainStandability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [EgressStateMachine]：**只有一个写者**的状态迁移。
 *
 * 最容易被破坏的两条：
 * 1. 过渡期又受理一次请求（会导致两次 Stage 切换叠在一起）；
 * 2. 失败时把玩家留在半加载的中间态（必须回到确定状态）。
 */
class EgressPhaseTest {

    private val ready =
        EgressConditions(
            docked = true,
            standingInPortal = true,
            terrainStandability = TerrainStandability.STANDABLE,
            atReturnPoint = true,
        )

    @Test
    fun `已降落且站在门里可以出舱`() {
        assertEquals(
            EgressDecision.Accepted(EgressPhase.EGRESSING),
            EgressStateMachine.request(EgressPhase.IN_CABIN, EgressAction.REQUEST_EGRESS, ready),
        )
    }

    @Test
    fun `没降落时拒绝并给出未降落原因`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.IN_CABIN, EgressRefusal.NOT_DOCKED),
            EgressStateMachine.request(
                EgressPhase.IN_CABIN,
                EgressAction.REQUEST_EGRESS,
                ready.copy(docked = false),
            ),
        )
    }

    @Test
    fun `没站进门里时拒绝并提示站进来`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.IN_CABIN, EgressRefusal.NOT_IN_PORTAL),
            EgressStateMachine.request(
                EgressPhase.IN_CABIN,
                EgressAction.REQUEST_EGRESS,
                ready.copy(standingInPortal = false),
            ),
        )
    }

    @Test
    fun `落点太陡时拒绝出舱`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.IN_CABIN, EgressRefusal.BLOCKED_TERRAIN),
            EgressStateMachine.request(
                EgressPhase.IN_CABIN,
                EgressAction.REQUEST_EGRESS,
                ready.copy(terrainStandability = TerrainStandability.TOO_STEEP),
            ),
        )
    }

    @Test
    fun `过渡期拒绝第二次请求`() {
        // 这条是"状态机只有一个写者"的核心：EGRESSING 期间再来一次必须拒绝。
        assertEquals(
            EgressDecision.Refused(EgressPhase.EGRESSING, EgressRefusal.TRANSITION_IN_PROGRESS),
            EgressStateMachine.request(EgressPhase.EGRESSING, EgressAction.REQUEST_EGRESS, ready),
        )
        assertEquals(
            EgressDecision.Refused(EgressPhase.BOARDING, EgressRefusal.TRANSITION_IN_PROGRESS),
            EgressStateMachine.request(EgressPhase.BOARDING, EgressAction.REQUEST_RETURN, ready),
        )
    }

    @Test
    fun `在地表且回到光柱落点可以回舱`() {
        assertEquals(
            EgressDecision.Accepted(EgressPhase.BOARDING),
            EgressStateMachine.request(EgressPhase.ON_SURFACE, EgressAction.REQUEST_RETURN, ready),
        )
    }

    @Test
    fun `在地表但离落点太远时拒绝回舱`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.ON_SURFACE, EgressRefusal.NOT_AT_RETURN_POINT),
            EgressStateMachine.request(
                EgressPhase.ON_SURFACE,
                EgressAction.REQUEST_RETURN,
                ready.copy(atReturnPoint = false),
            ),
        )
    }

    @Test
    fun `在舱内请求回舱给出还没有出舱`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.IN_CABIN, EgressRefusal.NOT_ON_SURFACE),
            EgressStateMachine.request(EgressPhase.IN_CABIN, EgressAction.REQUEST_RETURN, ready),
        )
    }

    @Test
    fun `在地表再次请求出舱按阶段不匹配拒绝`() {
        assertEquals(
            EgressDecision.Refused(EgressPhase.ON_SURFACE, EgressRefusal.WRONG_PHASE),
            EgressStateMachine.request(EgressPhase.ON_SURFACE, EgressAction.REQUEST_EGRESS, ready),
        )
    }

    @Test
    fun `出舱成功进地表失败回舱内`() {
        assertEquals(
            EgressPhase.ON_SURFACE,
            EgressStateMachine.afterTransition(EgressPhase.EGRESSING, succeeded = true),
        )
        assertEquals(
            EgressPhase.IN_CABIN,
            EgressStateMachine.afterTransition(EgressPhase.EGRESSING, succeeded = false),
        )
    }

    @Test
    fun `回舱成功回舱内失败留在地表`() {
        assertEquals(
            EgressPhase.IN_CABIN,
            EgressStateMachine.afterTransition(EgressPhase.BOARDING, succeeded = true),
        )
        // 失败不能把玩家丢进半加载的舱内：留在地表，比"黑屏回不去"好。
        assertEquals(
            EgressPhase.ON_SURFACE,
            EgressStateMachine.afterTransition(EgressPhase.BOARDING, succeeded = false),
        )
    }

    @Test
    fun `非过渡阶段调用落点函数是幂等的`() {
        assertEquals(
            EgressPhase.IN_CABIN,
            EgressStateMachine.afterTransition(EgressPhase.IN_CABIN, succeeded = true),
        )
        assertEquals(
            EgressPhase.ON_SURFACE,
            EgressStateMachine.afterTransition(EgressPhase.ON_SURFACE, succeeded = false),
        )
    }

    @Test
    fun `可用性按未降落门内地形依次降级`() {
        assertEquals(
            EgressAvailability.NOT_DOCKED,
            egressAvailabilityOf(EgressPhase.IN_CABIN, ready.copy(docked = false)),
        )
        assertEquals(
            EgressAvailability.BLOCKED_TERRAIN,
            egressAvailabilityOf(
                EgressPhase.IN_CABIN,
                ready.copy(terrainStandability = TerrainStandability.NO_TERRAIN),
            ),
        )
        assertEquals(
            EgressAvailability.READY_TO_EGRESS,
            egressAvailabilityOf(EgressPhase.IN_CABIN, ready.copy(standingInPortal = false)),
        )
        assertEquals(
            EgressAvailability.ARMED,
            egressAvailabilityOf(EgressPhase.IN_CABIN, ready),
        )
        assertEquals(
            EgressAvailability.UNAVAILABLE,
            egressAvailabilityOf(EgressPhase.ON_SURFACE, ready),
        )
    }

    @Test
    fun `每条拒绝原因都有可读文案`() {
        for (reason in EgressRefusal.entries) {
            assertTrue("原因 $reason 没有文案", EgressMessages.text(reason).isNotBlank())
        }
    }
}
