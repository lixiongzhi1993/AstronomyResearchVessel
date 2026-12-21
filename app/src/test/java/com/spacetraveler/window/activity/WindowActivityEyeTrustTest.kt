package com.spacetraveler.window.activity

import com.spacetraveler.window.render.WindowActivitySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住「眼位不可信就不判档」这条闸门的**纯函数部分**（BUG-0054）。
 *
 * 防抖状态机本身由 `EyeTrustGateTest` 锁；这里只钉两件事：
 * 1. 闸门的输入判据（可信 / 不可信）不能被改成恒真；
 * 2. 判定结果里的 `gradingEnabled` 默认语义必须仍是"判过档"，否则旧构造点会静默降级。
 */
class WindowActivityEyeTrustTest {

    @Test
    fun `眼位可信时按夹角判档`() {
        assertTrue(shouldEvaluateActivityTiers(eyeTrusted = true))
    }

    @Test
    fun `眼位不可信时不判档`() {
        // 兜底眼位（Stage 原点 + 1.6 m）配兜底前向（−Z）与真实站位无关：
        // 宁可全部按 A 档多画，也不能把窗判成 C 档真的关掉 Portal
        assertFalse(shouldEvaluateActivityTiers(eyeTrusted = false))
    }

    @Test
    fun `判定结果默认视为已启用分级`() {
        // 既有构造点不传这个字段时语义必须仍是"真的判过档"，
        // 否则旧调用点会静默变成"分级停用"
        val summary =
            WindowActivitySummary(
                dormantWindowIds = emptySet(),
                peripheralWindowIds = emptySet(),
                activeCount = 6,
                dormantCount = 0,
            )
        assertTrue(summary.gradingEnabled)
    }

    @Test
    fun `分级停用时全部窗算 A 档`() {
        // 世界内容档的唯一输入是 gazeCount：停用/防抖期间必须等于窗数，
        // 这样 WorldContentTierGate 会当帧回 FULL（宁可多画）
        val summary =
            WindowActivitySummary(
                dormantWindowIds = emptySet(),
                peripheralWindowIds = emptySet(),
                activeCount = 6,
                dormantCount = 0,
                gradingEnabled = false,
            )
        assertEquals(6, summary.gazeCount)
        assertFalse(summary.gradingEnabled)
    }
}
