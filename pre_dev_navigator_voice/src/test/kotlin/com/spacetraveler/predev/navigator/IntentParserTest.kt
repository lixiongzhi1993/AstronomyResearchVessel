package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.intent.IntentParser
import com.spacetraveler.predev.navigator.intent.NavigatorIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 意图识别的锁：七类意图 + 不命中时必须落到 Unknown，而不是猜一个。 */
class IntentParserTest {

    @Test
    fun `距离类说法都能命中距离意图`() {
        listOf("导航员，还有多远", "离目标多远", "how far is the target", "距离").forEach { text ->
            assertEquals("输入：$text", NavigatorIntent.DistanceToTarget, IntentParser.parse(text))
        }
    }

    @Test
    fun `时间类说法命中 ETA`() {
        listOf("还要多久到", "多久到目的地", "多长时间", "ETA", "how long").forEach { text ->
            assertEquals("输入：$text", NavigatorIntent.EtaToTarget, IntentParser.parse(text))
        }
    }

    @Test
    fun `询问位置命中位置意图`() {
        listOf("我在哪", "我们在哪", "现在在哪个星系", "where are we").forEach { text ->
            assertEquals("输入：$text", NavigatorIntent.CurrentLocation, IntentParser.parse(text))
        }
    }

    @Test
    fun `询问目标与扫描分别命中`() {
        assertEquals(NavigatorIntent.TargetBriefing, IntentParser.parse("目标是什么"))
        assertEquals(NavigatorIntent.TargetBriefing, IntentParser.parse("介绍一下目标"))
        assertEquals(NavigatorIntent.SystemScan, IntentParser.parse("扫描到了什么"))
        assertEquals(NavigatorIntent.SystemScan, IntentParser.parse("这个星系里有什么"))
    }

    @Test
    fun `船况与帮助分别命中`() {
        assertEquals(NavigatorIntent.ShipStatus, IntentParser.parse("船况怎么样"))
        assertEquals(NavigatorIntent.ShipStatus, IntentParser.parse("燃料还有多少"))
        assertEquals(NavigatorIntent.Help, IntentParser.parse("你能做什么"))
    }

    @Test
    fun `无关的话落到 Unknown 并保留原话`() {
        val intent = IntentParser.parse("今天天气不错")
        assertTrue(intent is NavigatorIntent.Unknown)
        assertEquals("今天天气不错", (intent as NavigatorIntent.Unknown).heard)
    }

    @Test
    fun `空输入是 Unknown`() {
        assertTrue(IntentParser.parse("   ") is NavigatorIntent.Unknown)
        assertTrue(IntentParser.parse("") is NavigatorIntent.Unknown)
        assertTrue(IntentParser.parse("。。。") is NavigatorIntent.Unknown)
    }

    @Test
    fun `唤醒词会被剥掉且不改变意图`() {
        assertEquals(NavigatorIntent.DistanceToTarget, IntentParser.parse("嘿导航员还有多远"))
        assertEquals(NavigatorIntent.ShipStatus, IntentParser.parse("Navigator, status"))
    }

    @Test
    fun `ETA 优先级高于距离（还有多久到 不该被判成距离）`() {
        assertEquals(NavigatorIntent.EtaToTarget, IntentParser.parse("还有多久能到，距离多远都行"))
    }
}
