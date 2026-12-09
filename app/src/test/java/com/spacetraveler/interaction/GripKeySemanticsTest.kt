package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抓握键判据的回归锁（R5.2 统一口径）。
 *
 * ## 锁的是什么
 *
 * 1. **手部追踪 / 调试注入只认握拳**：`HandFrame.gripAmount` 在手部追踪里是
 *    `pinchValue`（捏合强度）。2026-12-07 的望远镜左手分支把它当"握持强度"用，
 *    于是"左手捏一下"会被读成握拳去握镜筒 —— 这条用例就是那个形态的锁。
 * 2. **手柄只认握持键强度**：手柄没有手指关节，不读强度就没有抓握键。
 * 3. **同侧去重**：手部追踪的拳头优先，手柄只补"那只手没握拳"的侧，
 *    否则同一只手会出现两条位姿，握屏反解会在两者之间来回跳。
 */
class GripKeySemanticsTest {

    @Test
    fun `手部追踪的捏合强度再高也不算握拳`() {
        // 真机日志的形态：`尺度=0.040m 捏合=0.69`（捏合强度 0.69），手形不是拳。
        val held =
            GripKeySemantics.gripHeldOf(
                source = HandSource.HAND_TRACKING,
                fistStable = false,
                gripAmount = 0.99f,
            )
        assertFalse("捏合强度不是握拳，必须判为没按住", held)
    }

    @Test
    fun `手部追踪稳定握拳就是抓握键`() {
        assertTrue(
            GripKeySemantics.gripHeldOf(
                source = HandSource.HAND_TRACKING,
                fistStable = true,
                // 握拳时平台给的捏合强度常常是 0：判据不能依赖它
                gripAmount = 0f,
            ),
        )
    }

    @Test
    fun `调试注入按握拳判`() {
        // 模拟器只有注入一途（`cabin gesture fist`），它的握拳语义必须与真机一致
        assertTrue(
            GripKeySemantics.gripHeldOf(HandSource.INJECTED, fistStable = true, gripAmount = 0f),
        )
        assertFalse(
            GripKeySemantics.gripHeldOf(HandSource.INJECTED, fistStable = false, gripAmount = 1f),
        )
    }

    @Test
    fun `手柄握持过阈值才算按下`() {
        assertTrue(
            GripKeySemantics.gripHeldOf(HandSource.CONTROLLER, fistStable = false, gripAmount = 0.5f),
        )
        assertTrue(
            GripKeySemantics.gripHeldOf(HandSource.CONTROLLER, fistStable = false, gripAmount = 0.9f),
        )
        assertFalse(
            GripKeySemantics.gripHeldOf(HandSource.CONTROLLER, fistStable = false, gripAmount = 0.49f),
        )
    }

    @Test
    fun `手柄没有握拳概念，手形不参与判定`() {
        // 手柄位姿没有手指关节：`fistStable=true` 不该让"没握持"变成"按着"
        assertFalse(
            GripKeySemantics.gripHeldOf(HandSource.CONTROLLER, fistStable = true, gripAmount = 0f),
        )
    }

    @Test
    fun `双手都握拳时两只手都并进来`() {
        val merged =
            GripKeySemantics.fistsBeforeControllers(
                fistsBySide = mapOf(HandSide.LEFT to "left-fist", HandSide.RIGHT to "right-fist"),
                controllersBySide = emptyMap(),
            )
        assertEquals(listOf("left-fist", "right-fist"), merged)
    }

    @Test
    fun `同侧握拳优先，手柄只补另一侧`() {
        val merged =
            GripKeySemantics.fistsBeforeControllers(
                fistsBySide = mapOf(HandSide.RIGHT to "right-fist"),
                controllersBySide =
                    mapOf(HandSide.LEFT to "left-controller", HandSide.RIGHT to "right-controller"),
            )
        assertEquals("右手必须是拳头那条，不能被手柄挤掉", listOf("left-controller", "right-fist"), merged)
    }

    @Test
    fun `没有握拳时两只手柄都在`() {
        val merged =
            GripKeySemantics.fistsBeforeControllers(
                fistsBySide = emptyMap(),
                controllersBySide =
                    mapOf(HandSide.RIGHT to "right-controller", HandSide.LEFT to "left-controller"),
            )
        assertEquals("模拟器只有手柄（KB C37），两只都必须保留", listOf("left-controller", "right-controller"), merged)
    }
}
