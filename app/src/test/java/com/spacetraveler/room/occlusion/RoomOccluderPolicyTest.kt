package com.spacetraveler.room.occlusion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `RoomOccluderPolicy` 的回归锁：**哪些锚点能当深度遮挡体**。
 *
 * 这里的判据只有一个方向：家具必须收（床挡住仪表台是用户 2026-12-03 报的缺口），
 * 承重面默认必须剔（墙与舷窗共面会闪）。两边都不能"顺手放宽"。
 */
class RoomOccluderPolicyTest {

    @Test
    fun `家具与无标签锚点参与逐像素遮挡`() {
        listOf("BED", "TABLE", "SOFA", "CABINET", "FLOOR", "UNKNOWN", "NONE", "").forEach { label ->
            assertTrue(
                "「$label」应当当遮挡体（它可能是床 / 桌 / 柜子，或整套结构面）",
                RoomOccluderPolicy.shouldOcclude(label, includeStructural = false),
            )
        }
    }

    @Test
    fun `承重面默认不参与逐像素遮挡`() {
        listOf("WALL", "CEILING", "WINDOW", "DOOR", "OPENING", "wall").forEach { label ->
            assertFalse(
                "「$label」默认必须剔掉：它与舷窗窗面共面，写进深度会闪",
                RoomOccluderPolicy.shouldOcclude(label, includeStructural = false),
            )
        }
    }

    @Test
    fun `调试开关打开后承重面也参与`() {
        listOf("WALL", "CEILING", "WINDOW").forEach { label ->
            assertTrue(
                "includeStructural=true 时「$label」也应收",
                RoomOccluderPolicy.shouldOcclude(label, includeStructural = true),
            )
        }
    }
}
