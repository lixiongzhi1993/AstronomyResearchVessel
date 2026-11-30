package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `cloud debug <n>` 的档位边界（`SURF-13`）。
 *
 * ## 为什么要锁这一条
 *
 * 云标定靠"切一档、拍一张"（`emulator-screenshot` 的 A/B 纪律）。档位上限写在
 * [DebugCommandParser] 的 `CLOUD_DEBUG_MODE_MAX` 里，着色器里对应一组 `debugMode < n.5` 分支；
 * 两边不一致时**不会报错**，只会出现两种假象：
 *
 * - 上限比着色器低：真正的标定档被解析层拒掉，人以为是"着色器没实现"；
 * - 上限比着色器高：多写的档落进最后一个 `else`，画面与 0 档一样，人以为是"改动没生效"。
 *
 * 2026-11-28 加 9 / 10 / 11（低云 / 中云 / 高云各自不透明度）时就是靠这条测试确认
 * 三个新档真的能发出去；同一天还踩过 [BUG-0219]（打包缓存导致新分支根本没进包），
 * 所以"能发出去"与"进了包"必须分别验证，这条只管前者。
 */
class CloudDebugModeRangeTest {

    @Test
    fun `9到11三个分层档都能被接受`() {
        for (mode in listOf("9", "10", "11")) {
            val result = DebugCommandParser.parse("cloud debug $mode")
            assertTrue("`cloud debug $mode` 应被接受，实际 $result", result is DebugCommandParseResult.Accepted)
            val command = (result as DebugCommandParseResult.Accepted).command
            assertEquals(
                "`cloud debug $mode` 应解析成 SetCloudGpuDebug(${mode}f)",
                DebugCommand.SetCloudGpuDebug(mode = mode.toFloat()),
                command,
            )
        }
    }

    @Test
    fun `12超出上限被拒且提示里带上新档说明`() {
        val result = DebugCommandParser.parse("cloud debug 12")
        assertTrue("`cloud debug 12` 应被拒，实际 $result", result is DebugCommandParseResult.Rejected)
        val reason = (result as DebugCommandParseResult.Rejected).reason
        assertTrue("拒绝理由要给出 0–11 的上限：$reason", reason.contains("0–11"))
        assertTrue("拒绝理由要写清 9/10/11 是分层不透明度：$reason", reason.contains("低云不透明度"))
    }

    @Test
    fun `0到11全档都能发出而12不行`() {
        for (mode in 0..11) {
            val result = DebugCommandParser.parse("cloud debug $mode")
            assertTrue("`cloud debug $mode` 应被接受，实际 $result", result is DebugCommandParseResult.Accepted)
        }
        assertTrue(
            "`cloud debug 12` 必须被拒（多写的档会静默落进最后一个 else）",
            DebugCommandParser.parse("cloud debug 12") is DebugCommandParseResult.Rejected,
        )
    }
}
