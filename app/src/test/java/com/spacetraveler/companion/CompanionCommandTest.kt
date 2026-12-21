package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「同音容错 + 回去 + 只叫名字」的 JVM 锁（需求 2026-12-14）。
 *
 * 锁三件事（对应 `docs/design/hummingbird-companion.md` §2.4 的四条规则）：
 *
 * 1. **真机误识别能落到同一个意图上**：PPS 把「啾啾过来」识别成「舅舅，过来！」
 *    （2026-12-14 实测），它必须与规范写法得到同一条 [CompanionCommand.Intent]；
 * 2. **只叫名字 ≠ 指令**：它不能执行动作，只能触发两声疑惑鸣叫（`isNameOnly`）；
 * 3. **不许外推**：没叫名字 / 闲聊 / 指令在前 + 称呼在后，一律不执行。
 *
 * 这里每条断言都对应表里的一行；往表里加词必须同时在这里加一行
 * （§2.4 规则 4：不许只改表不改测试）。
 */
class CompanionCommandTest {

    @Test
    fun `名字的每个同音变体都能驱动过来`() {
        for (variant in CompanionCommand.PET_NAME_VARIANTS) {
            assertEquals(
                "名字变体「$variant」没被当成名字",
                CompanionCommand.Intent.COME,
                CompanionCommand.parse("$variant，过来")?.intent,
            )
        }
    }

    @Test
    fun `真机实测的误识别句能解析成过来`() {
        // 原文来自 2026-12-14 真机日志：`最终「舅舅，过来！」`
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("舅舅，过来！")?.intent)
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("舅舅过来。")?.intent)
    }

    @Test
    fun `指令词的近音变体也能命中`() {
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾，郭来")?.intent)
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾过拉")?.intent)
        assertEquals(CompanionCommand.Intent.GO_THERE, CompanionCommand.parse("啾啾，去那边儿")?.intent)
    }

    @Test
    fun `回去的说法都能映射到回去`() {
        assertEquals(CompanionCommand.Intent.GO_BACK, CompanionCommand.parse("啾啾，回去")?.intent)
        assertEquals(CompanionCommand.Intent.GO_BACK, CompanionCommand.parse("啾啾，回去吧")?.intent)
        assertEquals(CompanionCommand.Intent.GO_BACK, CompanionCommand.parse("舅舅回去啦。")?.intent)
        // 真机 STT 2026-12-14 10:54:55 原话：`最终「啾啾回来。」`（玩家说"回去"，识别成"回来"）
        assertEquals(CompanionCommand.Intent.GO_BACK, CompanionCommand.parse("啾啾回来。")?.intent)
        assertEquals(CompanionCommand.Intent.GO_BACK, CompanionCommand.parse("啾啾，回来吧")?.intent)
    }

    @Test
    fun `只叫名字能判出来`() {
        assertTrue(CompanionCommand.isNameOnly("啾啾"))
        assertTrue(CompanionCommand.isNameOnly("啾啾。"))
        assertTrue(CompanionCommand.isNameOnly("啾啾，啾啾！"))
        assertEquals("我们在哪里", CompanionCommand.addressedBody("啾啾，啾啾，我们在哪里？"))
        assertTrue(CompanionCommand.isNameOnly("舅舅？"))
        assertTrue(CompanionCommand.isNameOnly("  球球！ "))
    }

    @Test
    fun `只叫名字不收带内容或指令在前的话`() {
        // 在闲聊：交给上层（AI），不能擅自用鸟叫回应
        assertFalse(CompanionCommand.isNameOnly("啾啾你好"))
        // 指令在前、称呼在后：不是"只叫名字"
        assertFalse(CompanionCommand.isNameOnly("过来，啾啾"))
        // 没叫名字
        assertFalse(CompanionCommand.isNameOnly("过来"))
        assertFalse(CompanionCommand.isNameOnly("   "))
    }

    @Test
    fun `没叫名字仍然不执行`() {
        assertNull(CompanionCommand.parse("过来"))
        assertNull(CompanionCommand.parse("我舅舅过来了"))
        assertNull(CompanionCommand.parse("安静一点"))
    }

    @Test
    fun `名字之前不能有其他词`() {
        for (s in listOf("嗯，啾啾，过来", "那个，啾啾，回去", "你在吗", "你在吗啾啾", "谢谢", "怎么降落", "火星是什么", "我说啾啾你好")) {
            assertEquals(s, CompanionCommand.Request.Ignore, CompanionCommand.route(s, true, true))
        }
    }

    @Test
    fun `名字嵌在句子中间不执行`() {
        // 同音变体「舅舅」也是日常词：只有句首才算在叫鸟（§2.4 规则 1 / 3）
        assertNull(CompanionCommand.parse("我舅舅过来了"))
        assertNull(CompanionCommand.parse("听说你舅舅回去啦"))
    }
}
