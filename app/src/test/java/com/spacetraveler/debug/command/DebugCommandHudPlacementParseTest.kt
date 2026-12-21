package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `hud place` 一族指令解析的回归锁。
 *
 * 重点锁 `probe`（只解算不放置的落点体检）：
 *
 * 1. 三个参数缺一不可（物品 id + 方位 + 仰角）—— 少给一个就必须整条拒绝，
 *    不能退化成"用默认角度解算"（那样读数会被误当成玩家真的瞄过那个方向）；
 * 2. 角度必须是有限数（`NaN` / `Infinity` 会让解算器静默返回怪结果）；
 * 3. 多给参数要拒绝（`hud place probe a 0 0 0` 不能悄悄忽略最后一项）；
 * 4. 物品 id 统一小写（与 `hud item <id>` 的键集合同一口径）。
 *
 * 另外锁住"`probe` 是新分支、不是新物品 id"：`hud place star_map` 仍必须解析成
 * `BeginHudPlacement`，否则老路径会被这条新语法吃掉。
 */
class DebugCommandHudPlacementParseTest {

    @Test
    fun `probe 带齐物品与两个角度被接受`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ProbeHudPlacement(
                    itemId = "telescope",
                    azimuthDegrees = 20f,
                    elevationDegrees = 30f,
                ),
            ),
            DebugCommandParser.parse("hud place probe telescope 20 30"),
        )
    }

    @Test
    fun `probe 的物品 id 统一小写`() {
        val result = DebugCommandParser.parse("hud place probe TELESCOPE 0 45")
        val command = (result as DebugCommandParseResult.Accepted).command as DebugCommand.ProbeHudPlacement
        assertEquals("telescope", command.itemId)
        assertEquals(0f, command.azimuthDegrees, 0f)
        assertEquals(45f, command.elevationDegrees, 0f)
    }

    @Test
    fun `probe 缺少仰角被拒绝`() {
        val result = DebugCommandParser.parse("hud place probe telescope 0")
        assertTrue(result is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `probe 缺少物品 id 被拒绝`() {
        val result = DebugCommandParser.parse("hud place probe")
        assertTrue(result is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `probe 多给一个参数被拒绝`() {
        val result = DebugCommandParser.parse("hud place probe telescope 0 30 60")
        assertTrue(result is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `probe 的角度必须是有限数`() {
        val result = DebugCommandParser.parse("hud place probe telescope NaN 30")
        assertTrue(result is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `probe 不是物品 id，旧的单参数形式不受影响`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.BeginHudPlacement(itemId = "star_map")),
            DebugCommandParser.parse("hud place star_map"),
        )
    }
}
