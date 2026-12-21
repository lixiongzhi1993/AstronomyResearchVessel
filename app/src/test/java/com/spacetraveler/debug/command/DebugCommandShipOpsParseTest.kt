package com.spacetraveler.debug.command

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `shipops` 指令解析的回归锁。
 *
 * ## 为什么这条指令必须存在且有测试
 *
 * 停靠闸的验收需要**经契约**发一次意图（`ShipOperations.requestTier` / `abortLanding`）。
 * `tier` 与 `landing cancel` 是调试后门，直接写实现状态，用它们验闸等于拿后门验前门。
 * 这组用例锁住三件事：
 *
 * 1. `shipops` 裸指令 = `status`（与 `route` / `hud` 的约定一致）；
 * 2. `tier` 必须带档位名，坏名字整条拒绝；
 * 3. 未知子指令必须拒绝，**不许**退化成"什么都不做但回 ok"。
 */
class DebugCommandShipOpsParseTest {

    @Test
    fun `裸 shipops 等价于 shipops status`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShipOpsStatus),
            DebugCommandParser.parse("shipops"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShipOpsStatus),
            DebugCommandParser.parse("shipops status"),
        )
    }

    @Test
    fun `shipops tier 解析出档位`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShipOpsTier(ThrottleTier.SUPERCRUISE)),
            DebugCommandParser.parse("shipops tier super"),
        )
    }

    @Test
    fun `shipops tier 缺档位名被拒绝`() {
        assertTrue(DebugCommandParser.parse("shipops tier") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `shipops tier 不认识的档位被拒绝`() {
        assertTrue(DebugCommandParser.parse("shipops tier warp9") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `shipops abort 被接受`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShipOpsAbort),
            DebugCommandParser.parse("shipops abort"),
        )
    }

    @Test
    fun `shipops 未知子指令被拒绝`() {
        assertTrue(DebugCommandParser.parse("shipops teleport") is DebugCommandParseResult.Rejected)
    }
}
