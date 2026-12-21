package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音输入这条链的 JVM 锁（`CompanionSpeechPolicy` + `CompanionCommand`）。
 *
 * 锁的是三件容易退化的事：
 *
 * 1. **半句话不进解析器**：局部结果只打日志，只有最终文本才驱动行为；
 * 2. **同一句不执行两次**：识别器会把同一句重报一次（重开麦时尤其明显），
 *    第二次必须在策略层丢掉，否则"啾啾，过来"会让鸟飞两趟；
 * 3. **识别器给的原文能落到词表上**：STT 会带标点 / 空格（"啾啾，过来。"），
 *    这条锁住"真机听得懂"与"调试注入听得懂"是同一张表。
 */
class CompanionSpeechPolicyTest {

    @Test
    fun `空白文本不算有效识别`() {
        assertFalse(CompanionSpeechPolicy.isUsefulTranscript(""))
        assertFalse(CompanionSpeechPolicy.isUsefulTranscript("   "))
        assertFalse(CompanionSpeechPolicy.isUsefulTranscript("\n\t"))
        assertTrue(CompanionSpeechPolicy.isUsefulTranscript("啾啾"))
        assertTrue(CompanionSpeechPolicy.isUsefulTranscript(" 啾啾 "))
    }

    @Test
    fun `窗口内同一句算重复`() {
        assertTrue(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = 0.4f,
                currentText = "啾啾，过来",
            ),
        )
        // 前后空白不影响判重：识别器偶尔会在候选两端补空格。
        assertTrue(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = 1.0f,
                currentText = " 啾啾，过来 ",
            ),
        )
    }

    @Test
    fun `换了内容就不是重复`() {
        assertFalse(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = 0.4f,
                currentText = "啾啾，安静",
            ),
        )
    }

    @Test
    fun `超出窗口的同一句不算重复`() {
        // 玩家确实可能连着说两遍同一句话；窗口之外必须放行，否则第二次"听不见"。
        assertFalse(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = CompanionSpeechPolicy.DUPLICATE_FINAL_WINDOW_SECONDS + 0.2f,
                currentText = "啾啾，过来",
            ),
        )
    }

    @Test
    fun `没有上一条或时刻不可信时不算重复`() {
        assertFalse(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = null,
                previousAgeSeconds = 0.1f,
                currentText = "啾啾，过来",
            ),
        )
        // 单调钟读数异常（负数 / NaN）时宁可放行：多执行一次也比永久吞掉指令好。
        assertFalse(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = -3f,
                currentText = "啾啾，过来",
            ),
        )
        assertFalse(
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = "啾啾，过来",
                previousAgeSeconds = Float.NaN,
                currentText = "啾啾，过来",
            ),
        )
    }

    @Test
    fun `识别器原文带标点也能落到词表`() {
        // 真机识别常见的四种回显形态（标点 / 空格 / 尾句号 / 无标点）。
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾，过来")?.intent)
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾 过来。")?.intent)
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾过来")?.intent)
        assertEquals(CompanionCommand.Intent.QUIET, CompanionCommand.parse("啾啾，安静。")?.intent)
        assertEquals(CompanionCommand.Intent.GO_THERE, CompanionCommand.parse("啾啾，去那边")?.intent)
        assertEquals(CompanionCommand.Intent.EAT, CompanionCommand.parse("啾啾，来吃饭")?.intent)
    }

    @Test
    fun `没说名字的话不执行`() {
        // 房间里的闲聊很多：没叫名字就当没听见（需求 2026-12-11 第 c 条）。
        assertNull(CompanionCommand.parse("过来"))
        assertNull(CompanionCommand.parse("我吃过了"))
        assertNull(CompanionCommand.parse("安静一点"))
    }

    @Test
    fun `1013 静音窗口不算链路失败`() {
        // 真机 2026-12-14 实测：10 s 会话里没人说话，PPS 必回 1013。
        // 它必须被判成"静音"（只重开会话），否则安静一分半就会连坐 9 次 → 停麦（BUG-0391）。
        assertTrue(CompanionSpeechPolicy.isSilenceError(CompanionSpeechPolicy.ASR_ERROR_NO_SPEECH))
        assertTrue(CompanionSpeechPolicy.isSilenceError(1013))
        // 其它错误码照旧按失败处理：超时 / 服务不可用 / 无权限都说明链路有问题。
        assertFalse(CompanionSpeechPolicy.isSilenceError(-1))
        assertFalse(CompanionSpeechPolicy.isSilenceError(0))
        assertFalse(CompanionSpeechPolicy.isSilenceError(1014))
    }
}
