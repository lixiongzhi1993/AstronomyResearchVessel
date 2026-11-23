package com.spacetraveler.debug.command

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航扩展与测试模块的指令解析锁（2026-11-18 负责人需求）。
 *
 * 覆盖三组新语法：
 *
 * 1. `tier lock|hold|auto`（1 类锁死 / 2 类可覆盖 / 恢复自动）；
 * 2. `target find|lock|angle`（查询允许带空格，`angle` 的查询可省略）；
 * 3. `surface where` / `surface attitude <航向°> <俯仰°> [翻滚°]`。
 *
 * 只验**解析**：执行需要模拟器 / SDK，在组合根里由 JVM 用例锁不住；
 * 但"指令拼错"是调试里最常见的失败，这一层必须逐条对。
 */
class DebugCommandNavigationParseTest {

    private fun accepted(text: String): DebugCommand =
        (DebugCommandParser.parse(text) as DebugCommandParseResult.Accepted).command

    private fun rejection(text: String): String =
        (DebugCommandParser.parse(text) as DebugCommandParseResult.Rejected).reason

    @Test
    fun `tier lock 解析成一类锁死`() {
        val command = accepted("tier lock super")
        assertEquals(DebugCommand.LockTier(ThrottleTier.SUPERCRUISE), command)
    }

    @Test
    fun `tier hold 解析成二类可覆盖`() {
        val command = accepted("tier hold jump_galactic")
        assertEquals(DebugCommand.HoldTier(ThrottleTier.JUMP_GALACTIC), command)
    }

    @Test
    fun `tier auto 是解除覆盖而不是换档`() {
        assertEquals(DebugCommand.ClearTierOverride, accepted("tier auto"))
    }

    @Test
    fun `tier 裸档位仍然是直接换档`() {
        assertEquals(DebugCommand.SetTier(ThrottleTier.SUBLIGHT), accepted("tier sublight"))
    }

    @Test
    fun `tier lock 缺档位被拒`() {
        assertTrue(rejection("tier lock").contains("需要档位名"))
    }

    @Test
    fun `tier lock 多给档位被拒`() {
        assertTrue(rejection("tier lock super sublight").contains("只接受一个档位名"))
    }

    @Test
    fun `target find 的查询允许带空格`() {
        assertEquals(
            DebugCommand.TargetFind("kepler 22"),
            accepted("target find kepler 22"),
        )
    }

    @Test
    fun `target lock 的查询允许带空格且保留大小写`() {
        assertEquals(
            DebugCommand.TargetLock("Milky Way"),
            accepted("target lock Milky Way"),
        )
    }

    @Test
    fun `target angle 不带查询表示当前锁定目标`() {
        assertEquals(DebugCommand.TargetAngle(null), accepted("target angle"))
    }

    @Test
    fun `target angle 可以带查询`() {
        assertEquals(DebugCommand.TargetAngle("mars"), accepted("target angle mars"))
    }

    @Test
    fun `target lock 空查询被拒`() {
        assertTrue(rejection("target lock").contains("需要名称或 id"))
        assertTrue(rejection("target lock   ").contains("需要名称或 id"))
    }

    @Test
    fun `target 未知子指令被拒`() {
        assertTrue(rejection("target jump").contains("不认识的 target 子指令"))
    }

    @Test
    fun `surface where 解析成表面读数`() {
        assertEquals(DebugCommand.SurfaceWhere, accepted("surface where"))
    }

    @Test
    fun `surface where 不接受多余参数`() {
        assertTrue(rejection("surface where 9").contains("不接受参数"))
    }

    @Test
    fun `surface attitude 接受两个角度`() {
        assertEquals(
            DebugCommand.SurfaceAttitudeCommand(90.0, 0.0, 0.0),
            accepted("surface attitude 90 0"),
        )
    }

    @Test
    fun `surface attitude 接受三个角度`() {
        assertEquals(
            DebugCommand.SurfaceAttitudeCommand(270.0, -12.5, 30.0),
            accepted("surface attitude 270 -12.5 30"),
        )
    }

    @Test
    fun `surface attitude 俯仰越界被拒`() {
        assertTrue(rejection("surface attitude 0 91").contains("俯仰必须在"))
        assertTrue(rejection("surface attitude 0 -90.5").contains("俯仰必须在"))
    }

    @Test
    fun `surface attitude 翻滚越界被拒`() {
        assertTrue(rejection("surface attitude 0 0 181").contains("翻滚必须在"))
    }

    @Test
    fun `surface attitude 参数个数不对被拒`() {
        assertTrue(rejection("surface attitude 90").contains("需要 2–3 个角度"))
        assertTrue(rejection("surface attitude 1 2 3 4").contains("需要 2–3 个角度"))
    }

    @Test
    fun `帮助文本列了新指令`() {
        // 帮助就是协议文档：新指令不写进去，下一个人只能翻代码
        assertTrue(DebugCommandParser.HELP.contains("tier lock"))
        assertTrue(DebugCommandParser.HELP.contains("tier hold"))
        assertTrue(DebugCommandParser.HELP.contains("target find"))
        assertTrue(DebugCommandParser.HELP.contains("target angle"))
        assertTrue(DebugCommandParser.HELP.contains("surface where"))
        assertTrue(DebugCommandParser.HELP.contains("surface attitude"))
    }
}
