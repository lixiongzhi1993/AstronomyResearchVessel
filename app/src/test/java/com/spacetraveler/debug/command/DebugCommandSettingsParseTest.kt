package com.spacetraveler.debug.command

import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.TabletTextScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置类调试指令的解析锁：`textscale` / `preset` / `ring horizon` / `tablet help`。
 *
 * ## 为什么这几条要单独锁
 *
 * 它们都是"设置页在模拟器上点不到（KB C13）"时的唯一入口。解析一旦不认，
 * 现象是"发了指令什么都没发生"，与"执行了但没生效"分不开 ——
 * 所以每条都同时锁"接受"与"拒绝"两个方向。
 */
class DebugCommandSettingsParseTest {

    /** 无参数等价于 status（与 `virtual` / `ring` 的约定一致）。 */
    @Test
    fun `textscale 无参数读状态`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowTabletTextScale),
            DebugCommandParser.parse("textscale"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowTabletTextScale),
            DebugCommandParser.parse("textscale status"),
        )
    }

    /** 三档都能设，且中英文别名都认（手输中文比记英文省事）。 */
    @Test
    fun `textscale 三档可设`() {
        listOf(
            "textscale small" to TabletTextScale.SMALL,
            "textscale 小" to TabletTextScale.SMALL,
            "textscale standard" to TabletTextScale.STANDARD,
            "textscale 标准" to TabletTextScale.STANDARD,
            "textscale large" to TabletTextScale.LARGE,
            "textscale 大" to TabletTextScale.LARGE,
        ).forEach { (text, expected) ->
            assertEquals(
                "「$text」",
                DebugCommandParseResult.Accepted(DebugCommand.SetTabletTextScale(expected)),
                DebugCommandParser.parse(text),
            )
        }
    }

    /** 不认识的档位 / 多余参数都要拒绝，不能静默落到某一档。 */
    @Test
    fun `textscale 拒绝坏参数`() {
        listOf("textscale huge", "textscale small now", "textscale 0.5").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /** 预设三档 + status。 */
    @Test
    fun `preset 三档可设`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowGraphicsPreset),
            DebugCommandParser.parse("preset"),
        )
        listOf(
            "preset flow" to GraphicsPreset.FLOW,
            "preset 流畅" to GraphicsPreset.FLOW,
            "preset standard" to GraphicsPreset.STANDARD,
            "preset 标准" to GraphicsPreset.STANDARD,
            "preset fine" to GraphicsPreset.FINE,
            "preset 精细" to GraphicsPreset.FINE,
        ).forEach { (text, expected) ->
            assertEquals(
                "「$text」",
                DebugCommandParseResult.Accepted(DebugCommand.ApplyGraphicsPreset(expected)),
                DebugCommandParser.parse(text),
            )
        }
    }

    /** 预设拒绝坏参数。 */
    @Test
    fun `preset 拒绝坏参数`() {
        listOf("preset ultra", "preset fine please").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /** `ring horizon on|off` 是写入口；`ring` / `ring status` 仍是只读读数。 */
    @Test
    fun `ring horizon 开关`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHorizonRingVisible(visible = true)),
            DebugCommandParser.parse("ring horizon on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHorizonRingVisible(visible = false)),
            DebugCommandParser.parse("ring horizon off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RingStatus),
            DebugCommandParser.parse("ring"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RingStatus),
            DebugCommandParser.parse("ring horizon"),
        )
    }

    /** `ring horizon maybe` / 多余参数都要拒绝。 */
    @Test
    fun `ring horizon 拒绝坏参数`() {
        listOf("ring horizon maybe", "ring horizon on now", "ring nothing").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /** `locale zh|en` 是写入口；无参数 / `status` 是只读读数。 */
    @Test
    fun `locale 两种语言可设`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowAppLanguage),
            DebugCommandParser.parse("locale"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowAppLanguage),
            DebugCommandParser.parse("locale status"),
        )
        listOf(
            "locale zh" to AppLanguage.ZH,
            "locale 中文" to AppLanguage.ZH,
            "locale en" to AppLanguage.EN,
            "locale 英文" to AppLanguage.EN,
        ).forEach { (text, expected) ->
            assertEquals(
                "「$text」",
                DebugCommandParseResult.Accepted(DebugCommand.SetAppLanguage(expected)),
                DebugCommandParser.parse(text),
            )
        }
    }

    /** `locale fr` / 多余参数都要拒绝。 */
    @Test
    fun `locale 拒绝坏参数`() {
        listOf("locale fr", "locale en now", "locale 0").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /** `tablet help` 直达操作说明页（设置页按钮在模拟器上点不到）。 */
    @Test
    fun `tablet help 打开操作说明`() {        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.OpenTabletApp(TabletAppTarget.HELP),
            ),
            DebugCommandParser.parse("tablet help"),
        )
    }
}
