package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `cloud freeze` 的解析边界（`SURF-13` 的 A/B 取证开关，2026-11-28）。
 *
 * ## 为什么要锁这一条
 *
 * 云的观感随风漂移：同一构建、同一机位相隔几分钟，云的中位亮度能从 234 掉到 190、
 * 白色云核从 37% 掉到 7% —— 期间没有任何参数变化，只是另一片云被吹进了视场。
 * 没有冻结时，"改前 / 改后"两组截图比的其实是两片不同的云，判据根本不可比。
 *
 * 这条测试锁三件事：
 * 1. `on` / `off` 的语义（`on` = 锁存当前时刻，`off` = 恢复实时）；
 * 2. 显式秒数（负数为非法，0 合法）；
 * 3. 多余参数必须被拒 —— 否则 `cloud freeze on 120` 这种写法会静默只取一个参数，
 *    取证时人以为"冻结在 120 s"，实际是"锁存当前"，两张图仍然不同片。
 */
class CloudEvolutionFreezeParseTest {

    @Test
    fun `on 表示锁存当前时刻`() {
        val result = DebugCommandParser.parse("cloud freeze on")
        assertTrue("`cloud freeze on` 应被接受，实际 $result", result is DebugCommandParseResult.Accepted)
        assertEquals(
            DebugCommand.SetCloudEvolutionFreeze(frozen = true, seconds = null),
            (result as DebugCommandParseResult.Accepted).command,
        )
    }

    @Test
    fun `off 表示恢复实时`() {
        val result = DebugCommandParser.parse("cloud freeze off")
        assertTrue("`cloud freeze off` 应被接受，实际 $result", result is DebugCommandParseResult.Accepted)
        assertEquals(
            DebugCommand.SetCloudEvolutionFreeze(frozen = false, seconds = null),
            (result as DebugCommandParseResult.Accepted).command,
        )
    }

    @Test
    fun `显式秒数被接受且零秒合法`() {
        val result = DebugCommandParser.parse("cloud freeze 120.5")
        assertTrue("`cloud freeze 120.5` 应被接受，实际 $result", result is DebugCommandParseResult.Accepted)
        assertEquals(
            DebugCommand.SetCloudEvolutionFreeze(frozen = true, seconds = 120.5f),
            (result as DebugCommandParseResult.Accepted).command,
        )
        assertTrue(
            "0 s 是合法取值（种子初态），不能被当成非法",
            DebugCommandParser.parse("cloud freeze 0") is DebugCommandParseResult.Accepted,
        )
    }

    @Test
    fun `负数与多余参数被拒`() {
        assertTrue(
            "负数秒数必须被拒",
            DebugCommandParser.parse("cloud freeze -1") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "多余参数必须被拒（`cloud freeze on 120` 会让人误以为冻结在 120 s）",
            DebugCommandParser.parse("cloud freeze on 120") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "缺参数必须被拒（否则 `cloud freeze` 什么都不做却回 ok）",
            DebugCommandParser.parse("cloud freeze") is DebugCommandParseResult.Rejected,
        )
    }
}
