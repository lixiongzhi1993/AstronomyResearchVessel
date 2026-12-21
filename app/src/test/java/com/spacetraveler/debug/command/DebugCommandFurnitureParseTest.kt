package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `furniture` 家具整件抓握调试口的解析锁（用户 2026-12-07 R5.6）。
 *
 * ## 为什么需要
 *
 * 3 s 自锁定要"手贴在家具上握拳不动 3 s"，而模拟器不派发握拳、手位姿是静态占位（KB C37），
 * 产品路径在模拟器上永远走不完计时 —— 这条后门是唯一能验"搬动 → 落位 → 写盘"的入口。
 * 后门若把参数解析错（`grab off` 被当成部位名 `off`、`move` 少一个分量就当 0），
 * 就会出现"家具自己跑到奇怪位置"的现象，而真正坏的是这条调试口。
 *
 * 锁住三件事：
 *
 * 1. 裸 `furniture` = 读一次读数（与其它读数指令的约定一致）；
 * 2. `grab off` 是**松手**，不是去抓一个叫 `off` 的部位；
 * 3. `move` / `turn` 参数不全必须拒绝，不许静默补 0。
 */
class DebugCommandFurnitureParseTest {

    @Test
    fun `裸 furniture 与 status 都只读`() {
        val expected = DebugCommandParseResult.Accepted(DebugCommand.FurnitureStatus)
        assertEquals(expected, DebugCommandParser.parse("furniture"))
        assertEquals(expected, DebugCommandParser.parse("furniture status"))
    }

    @Test
    fun `grab 按部位 id 解析_off 表示松手`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.FurnitureGrab("starmap")),
            DebugCommandParser.parse("furniture grab starmap"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.FurnitureGrab("portal")),
            DebugCommandParser.parse("furniture grab portal"),
        )
        assertEquals(
            "grab off 是松手，不能解析成一个叫 off 的部位",
            DebugCommandParseResult.Accepted(DebugCommand.FurnitureGrab(null)),
            DebugCommandParser.parse("furniture grab off"),
        )
    }

    @Test
    fun `move 必须三个分量齐全`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.FurnitureMove(0.2f, 0f, -0.3f)),
            DebugCommandParser.parse("furniture move 0.2 0 -0.3"),
        )
        val rejected = DebugCommandParser.parse("furniture move 0.2 0")
        assertTrue("少一个分量必须拒绝（不许补 0）", rejected is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `turn 需要角度`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.FurnitureTurn(30f)),
            DebugCommandParser.parse("furniture turn 30"),
        )
        assertTrue(
            DebugCommandParser.parse("furniture turn") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `未知子命令必须拒绝`() {
        assertTrue(
            DebugCommandParser.parse("furniture wiggle") is DebugCommandParseResult.Rejected,
        )
    }
}
