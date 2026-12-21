package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `spatial` 空间交互探针的解析锁。
 *
 * ## 为什么需要
 *
 * 模拟器不给手柄 / 手部位姿，平台手势流也送不出可用的三维落点（KB C15），
 * 所以「落点 → 面 → 按钮 → 动作」这段只能在模拟器里靠这条探针验。
 * 探针本身若把参数解析错（少一个分量就当 0、写错轴），它就会一直打在真空里，
 * 人看到的是"交互没接上"，而真正坏的是这条调试口 —— 这组用例把这两件事分开。
 *
 * 锁住三件事：
 *
 * 1. 裸 `spatial` = 读一次登记表（与其它读数指令的约定一致）；
 * 2. `tap` / `hover` 必须**三个分量齐全**，缺一个就拒绝（不许静默补 0）；
 * 3. 未知动作必须拒绝，不许退化成"什么都不做但回 ok"。
 */
class DebugCommandSpatialProbeParseTest {

    @Test
    fun `裸 spatial 与 spatial status 都只读`() {
        val expected = DebugCommandParseResult.Accepted(DebugCommand.SpatialProbe("status"))
        assertEquals(expected, DebugCommandParser.parse("spatial"))
        assertEquals(expected, DebugCommandParser.parse("spatial status"))
    }

    @Test
    fun `tap 带三个分量按 Stage 坐标解析`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SpatialProbe("tap", xM = 0f, yM = 1.2f, zM = -1.5f),
            ),
            DebugCommandParser.parse("spatial tap 0 1.2 -1.5"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SpatialProbe("hover", xM = -0.4f, yM = 0.9f, zM = -2f),
            ),
            DebugCommandParser.parse("spatial hover -0.4 0.9 -2"),
        )
    }

    @Test
    fun `缺分量必须拒绝 不许默认补 0`() {
        // 少一个分量时如果补 0，落点会悄悄挪到某个轴的原点，
        // 探针就一直在真空里打空 —— 人会去查交互链路，其实只是参数没给对。
        val missing = DebugCommandParser.parse("spatial tap 0 1.2")
        assertTrue("缺分量必须被拒", missing is DebugCommandParseResult.Rejected)
        val notNumber = DebugCommandParser.parse("spatial tap 0 x -1")
        assertTrue("非数字必须被拒", notNumber is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `未知动作必须拒绝`() {
        assertTrue(DebugCommandParser.parse("spatial 点一下") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("spatial poke 0 0 0") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `status 不接受多余参数`() {
        assertTrue(
            DebugCommandParser.parse("spatial status 1 2 3") is DebugCommandParseResult.Rejected,
        )
    }
}
