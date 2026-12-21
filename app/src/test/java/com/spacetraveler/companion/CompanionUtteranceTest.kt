package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「鸟的语言」的 JVM 锁（`CompanionUtterance`）。
 *
 * 锁的是负责人口径（2026-12-11 15:2x）：
 * 1. 气泡里的话必须是**鸟自己说的**，不是玩家指令的回显；
 * 2. **有文本必有鸟叫**（每条都带一条鸟鸣，且不能是振翅声）；
 * 3. 反方向不成立 —— 鸟叫可以没有文本（这里只锁第 2 条的一半）。
 */
class CompanionUtteranceTest {

    @Test
    fun `每一条都配了一条鸟鸣`() {
        for (utterance in CompanionUtterance.entries) {
            assertNotNull("「${utterance.name}」缺伴音", utterance.sound)
            assertTrue(
                "「${utterance.name}」用了振翅声：那不是叫（有文本必有鸟叫）",
                utterance.sound != CompanionSound.WING_HUM,
            )
        }
    }

    @Test
    fun `每条文本都以拟声开头`() {
        // 约定：先听到叫，才读到字。文本不是"翻译过的指令"，而是"这句啾之后的意思"。
        for (utterance in CompanionUtterance.entries) {
            assertTrue(
                "「${utterance.name}」的文本「${utterance.text}」没有以「啾」开头，读起来不像鸟说的",
                utterance.text.startsWith("啾"),
            )
        }
    }

    @Test
    fun `文本不会被气泡截断`() {
        // 超过 3 行 × 每行 9 个全角字就会被补省略号，读到的就不是原来那句了。
        for (utterance in CompanionUtterance.entries) {
            val lines = CompanionBubbleText.wrap(utterance.text)
            assertTrue(
                "「${utterance.name}」折行后为 ${lines.size} 行（上限 ${CompanionBubbleText.MAX_LINES} 行）",
                lines.isNotEmpty() && lines.size <= CompanionBubbleText.MAX_LINES,
            )
            assertFalse(
                "「${utterance.name}」被截断了：${lines.joinToString("/")}",
                lines.last().endsWith(CompanionBubbleText.ELLIPSIS),
            )
        }
    }

    @Test
    fun `文本不是玩家指令的回显`() {
        // 最强的判据：任何一条都不能被当成"玩家对鸟说的话"解析成功。
        // 旧实现的气泡（来啦 / 去那边 / 来吃饭）正是玩家指令的措辞。
        for (utterance in CompanionUtterance.entries) {
            assertEquals(
                "「${utterance.name}」的文本「${utterance.text}」像是在回显玩家指令",
                null,
                CompanionCommand.parse(utterance.text),
            )
        }
    }

    @Test
    fun `同一句不会配两种声音`() {
        val seen = mutableMapOf<String, CompanionUtterance>()
        for (utterance in CompanionUtterance.entries) {
            val previous = seen.put(utterance.text, utterance)
            assertEquals("「${utterance.text}」被 ${utterance.name} 与 ${previous?.name} 复用", null, previous)
        }
    }

    @Test
    fun `吃与吃完用不同音色`() {
        // 馋（饿的哀求音）与满足（轻快三连音）必须区分开：
        // 两者相隔 FEED_SECONDS（数秒）内先后触发，同一条素材会听起来像只叫了一声。
        assertTrue(CompanionUtterance.EAT_FOUND.sound != CompanionUtterance.EAT_DONE.sound)
    }
}
