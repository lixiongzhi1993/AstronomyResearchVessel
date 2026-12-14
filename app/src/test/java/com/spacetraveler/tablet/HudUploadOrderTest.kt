package com.spacetraveler.tablet

import com.spacetraveler.hud.HudPanelSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HUD 贴图换绑排队顺序的 JVM 锁（BUG-0344 §4.1 的配套判据）。
 *
 * 锁的是**设计口径**而不是某次实测的数值：一帧只有一张换绑额度，
 * 这一张必须先给正在展开的面板；收起态的预烘焙图排在后面但**不能被丢掉**
 * （丢了就只能在展开那一刻才现画，玩家会看到白）。
 */
class HudUploadOrderTest {

    @Test
    fun `展开中的面板排在最前`() {
        val order =
            HudUploadOrder.candidates(
                slots = HudPanelSlot.entries,
                expandedSlots = setOf(HudPanelSlot.HUD_3, HudPanelSlot.HUD_1),
            )
        assertEquals(
            "展开中的两块必须排在队首（枚举声明顺序只是组内稳定序）",
            listOf(HudPanelSlot.HUD_1, HudPanelSlot.HUD_3),
            order.take(2),
        )
    }

    @Test
    fun `收起态的面板不会被丢掉`() {
        val order =
            HudUploadOrder.candidates(
                slots = HudPanelSlot.entries,
                expandedSlots = setOf(HudPanelSlot.HUD_1),
            )
        assertEquals(
            "排序不能改变候选总数：收起态的预烘焙图也要有机会换绑",
            HudPanelSlot.entries.size,
            order.size,
        )
        assertEquals(
            "每个槽位只出现一次",
            HudPanelSlot.entries.toSet(),
            order.toSet(),
        )
    }

    @Test
    fun `没有展开面板时保持枚举顺序`() {
        val order = HudUploadOrder.candidates(HudPanelSlot.entries, emptySet())
        assertEquals(
            "没有优先级时不该重排（顺序变化会让换绑节奏变得不可预期）",
            HudPanelSlot.entries.toList(),
            order,
        )
        assertTrue("面板全部展开时顺序就是枚举顺序", order.isNotEmpty())
    }
}
