package com.spacetraveler.egress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹窗按钮的悬停 / 按下反馈（用户 2026-12-07 需求第 2 条）。
 *
 * 规则：每个 HUD / 虚拟按钮必须能读出"常态 / 悬停 / 按下"三态，
 * 见 `.cursor/rules/interactive-affordance.mdc`。
 */
class EgressPromptAffordanceTest {

    @Test
    fun `hover follows the pointed button`() {
        val affordance = EgressPromptAffordance()
        affordance.update(EgressPromptButton.CONFIRM, deltaSeconds = 0.016f)
        assertEquals(EgressPromptButton.CONFIRM, affordance.visual.hovered)
        affordance.update(EgressPromptButton.CANCEL, deltaSeconds = 0.016f)
        assertEquals(EgressPromptButton.CANCEL, affordance.visual.hovered)
        affordance.update(null, deltaSeconds = 0.016f)
        assertNull(affordance.visual.hovered)
    }

    @Test
    fun `press is visible for the hold duration then clears`() {
        val affordance = EgressPromptAffordance(pressedHoldSeconds = 0.12f)
        affordance.press(EgressPromptButton.CONFIRM)
        assertEquals(EgressPromptButton.CONFIRM, affordance.visual.pressed)
        // 两帧之后仍在（0.05 s < 0.12 s）：72 Hz 上必须看得出"按下了"
        affordance.update(EgressPromptButton.CONFIRM, deltaSeconds = 0.05f)
        assertEquals(EgressPromptButton.CONFIRM, affordance.visual.pressed)
        // 超过保持时长后熄灭
        affordance.update(EgressPromptButton.CONFIRM, deltaSeconds = 0.08f)
        assertNull(affordance.visual.pressed)
    }

    @Test
    fun `press does not change which button is highlighted`() {
        val affordance = EgressPromptAffordance()
        affordance.update(EgressPromptButton.CANCEL, deltaSeconds = 0.016f)
        affordance.press(EgressPromptButton.CANCEL)
        // 按下与悬停是两个独立状态：确认按钮被按下不该让悬停跳到它上面
        assertEquals(EgressPromptButton.CANCEL, affordance.visual.hovered)
        assertEquals(EgressPromptButton.CANCEL, affordance.visual.pressed)
    }

    @Test
    fun `reset clears both states when the prompt hides`() {
        val affordance = EgressPromptAffordance()
        affordance.update(EgressPromptButton.CONFIRM, deltaSeconds = 0.016f)
        affordance.press(EgressPromptButton.CONFIRM)
        affordance.reset()
        assertEquals(EgressPromptVisual(), affordance.visual)
    }

    @Test
    fun `visual equality drives texture dedupe`() {
        val idle = EgressPromptVisual()
        val hover = EgressPromptVisual(hovered = EgressPromptButton.CONFIRM)
        val pressed = EgressPromptVisual(hovered = EgressPromptButton.CONFIRM, pressed = EgressPromptButton.CONFIRM)
        assertTrue(idle.sameAs(EgressPromptVisual()))
        assertFalse(idle.sameAs(hover))
        assertFalse(hover.sameAs(pressed))
    }

    @Test
    fun `button hit bounds match the drawn layout`() {
        // 版面常量是绘制与命中的唯一来源：按钮行 0.60..0.90、接缝 0.50±0.04
        assertEquals(EgressPromptButton.CANCEL, EgressPrompt.buttonAt(u = 0.20f, v = 0.75f))
        assertEquals(EgressPromptButton.CONFIRM, EgressPrompt.buttonAt(u = 0.80f, v = 0.75f))
        // 接缝与标题区都不算按钮：避免"想取消却点成出舱"
        assertNull(EgressPrompt.buttonAt(u = 0.50f, v = 0.75f))
        assertNull(EgressPrompt.buttonAt(u = 0.20f, v = 0.30f))
        assertNull(EgressPrompt.buttonAt(u = 0.20f, v = 0.95f))
    }
}
