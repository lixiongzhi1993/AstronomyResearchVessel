package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `surface relief` 指令解析的回归锁。
 *
 * ## 为什么这条指令必须有测试
 *
 * 近景视差（R1）的深度只能靠这条指令在**同一机位**上扫（跨构建 A/B 会连机位一起换掉，
 * 读数不可比，见 `BUG-0220`）。解析若把 `off` 漏成"不认识"退化成不动作，
 * 取证会拍到两张一模一样的图，然后被读成"视差没有效果" —— 那正是最坏的一种假结论。
 *
 * 这组用例锁三件事：
 *
 * 1. 裸 `surface relief` = `on`（倍率 1），`status` = 只读（`scale == null`）；
 * 2. 数值倍率原样进指令，`on` / `off` 分别是 1 / 0；
 * 3. 越界（负 / >2 / 非数字）必须**拒绝**，不许落回默认值。
 */
class DebugCommandSurfaceReliefParseTest {

    @Test
    fun `裸 surface relief 是 on_倍率1`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(1f)),
            DebugCommandParser.parse("surface relief"),
        )
    }

    @Test
    fun `on 与 off 分别是 1 与 0`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(1f)),
            DebugCommandParser.parse("surface relief on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(0f)),
            DebugCommandParser.parse("surface relief off"),
        )
    }

    @Test
    fun `数值倍率原样进指令`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(0.5f)),
            DebugCommandParser.parse("surface relief 0.5"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(2f)),
            DebugCommandParser.parse("surface relief 2"),
        )
    }

    @Test
    fun `status 只读_不改倍率`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(scale = null)),
            DebugCommandParser.parse("surface relief status"),
        )
    }

    @Test
    fun `越界与非数字必须拒绝`() {
        listOf("surface relief -0.5", "surface relief 2.5", "surface relief abc").forEach { text ->
            assertTrue(
                "应当拒绝：「$text」",
                DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected,
            )
        }
    }
}
