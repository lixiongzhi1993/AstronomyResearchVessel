package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `skin atlas on|off|status` 的解析（P1 原型，2026-12-11）。
 *
 * 这条指令是"远景底色从顶点搬到纹理"的**唯一 A/B 开关**。解析层若把 `off` 拼错、
 * 或把 `status` 当成开关值，会出现最坏的假结论：两张截图一模一样，
 * 被读成"图集路径没有效果"。所以三件事都要锁：
 *
 * 1. `on` / `off` 分别进指令，默认（裸 `skin atlas`）必须**拒绝**而不是猜；
 * 2. `status` 只读，不吃多余参数；
 * 3. 拼错的子指令必须拒，不许静默退回。
 */
class BodySkinAtlasParseTest {

    @Test
    fun `atlas on 与 off 分别进指令`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetBodySkinAtlas(enabled = true)),
            DebugCommandParser.parse("skin atlas on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetBodySkinAtlas(enabled = false)),
            DebugCommandParser.parse("skin atlas off"),
        )
    }

    @Test
    fun `atlas 不带取值被拒`() {
        val result = DebugCommandParser.parse("skin atlas")
        assertTrue("`skin atlas` 应被拒（缺 on/off），实际 $result", result is DebugCommandParseResult.Rejected)
        val reason = (result as DebugCommandParseResult.Rejected).reason
        assertTrue("拒绝理由要写明需要 on 或 off：$reason", reason.contains("on 或 off"))
    }

    @Test
    fun `status 是只读指令`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.BodySkinAtlasStatus),
            DebugCommandParser.parse("skin status"),
        )
        assertTrue(
            "`skin status extra` 应被拒",
            DebugCommandParser.parse("skin status extra") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `拼错的子指令被拒且列出支持项`() {
        val result = DebugCommandParser.parse("skin atals on")
        assertTrue("`skin atals on` 应被拒，实际 $result", result is DebugCommandParseResult.Rejected)
        val reason = (result as DebugCommandParseResult.Rejected).reason
        assertTrue("拒绝理由要列出 atlas / status：$reason", reason.contains("atlas"))
        assertTrue("拒绝理由要列出 atlas / status：$reason", reason.contains("status"))
    }

    @Test
    fun `atlas 取值拼错被拒`() {
        val result = DebugCommandParser.parse("skin atlas maybe")
        assertTrue("`skin atlas maybe` 应被拒，实际 $result", result is DebugCommandParseResult.Rejected)
        assertTrue(
            "拒绝理由要写明只支持 on / off",
            (result as DebugCommandParseResult.Rejected).reason.contains("on / off"),
        )
    }
}
