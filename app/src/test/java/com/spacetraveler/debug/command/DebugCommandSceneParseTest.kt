package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `scene objects` / `scene objects log` 指令解析的回归锁。
 *
 * ## 为什么这条指令必须有测试
 *
 * 它的全部价值在于**读数可信**：如果 `scene objects log on 0.2` 被静默接受成一个
 * 0.2 s 的间隔，日志会刷满整条 logcat，读的人只会看到噪声；如果 `off` 解析成了
 * "只读状态"，探针会一直开着，取证结束后没人知道它还开着。
 *
 * 这组用例锁住三件事：
 *
 * 1. 裸 `scene` / `scene objects` = 读一次清单（与其它读数指令的约定一致）；
 * 2. `log` 的三种动作都能解析，间隔夹取到 1–60 s；
 * 3. 未知子指令必须**拒绝**，不许退化成"什么都不做但回 ok"。
 */
class DebugCommandSceneParseTest {

    @Test
    fun `裸 scene 等价于 scene objects`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SceneObjectsStatus),
            DebugCommandParser.parse("scene"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SceneObjectsStatus),
            DebugCommandParser.parse("scene objects"),
        )
    }

    @Test
    fun `log 裸发与 status 都只读`() {
        val expected = DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = null))
        assertEquals(expected, DebugCommandParser.parse("scene objects log"))
        assertEquals(expected, DebugCommandParser.parse("scene objects log status"))
    }

    @Test
    fun `log on 默认间隔与显式间隔`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = true)),
            DebugCommandParser.parse("scene objects log on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = true, intervalSeconds = 5f)),
            DebugCommandParser.parse("scene objects log on 5"),
        )
    }

    @Test
    fun `间隔越界被夹取而不是拒绝`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSceneObjectLog(
                    enabled = true,
                    intervalSeconds = SCENE_LOG_MIN_INTERVAL_SECONDS,
                ),
            ),
            DebugCommandParser.parse("scene objects log on 0.2"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSceneObjectLog(
                    enabled = true,
                    intervalSeconds = SCENE_LOG_MAX_INTERVAL_SECONDS,
                ),
            ),
            DebugCommandParser.parse("scene objects log on 600"),
        )
    }

    @Test
    fun `log off 关闭`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = false)),
            DebugCommandParser.parse("scene objects log off"),
        )
    }

    @Test
    fun `未知子指令与非法间隔必须拒绝`() {
        assertTrue(DebugCommandParser.parse("scene meshes") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("scene objects foo") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("scene objects log on abc") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("scene objects log on 2 3") is DebugCommandParseResult.Rejected)
    }
}
