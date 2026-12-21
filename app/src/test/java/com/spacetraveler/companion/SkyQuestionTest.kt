package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.LocationChain
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.*
import org.junit.Test

class SkyQuestionTest {
    private val chain = LocationChain(galaxyName = "Milky Way", planetarySystemName = "Sol")
    private val bodies = listOf(
        SkyQuestion.Body("太阳", WarpTargetKind.STAR, Vec3.FORWARD, 1.0),
        SkyQuestion.Body("月球", WarpTargetKind.MOON, Vec3.RIGHT, 0.003),
        SkyQuestion.Body("地球", WarpTargetKind.PLANET, Vec3.RIGHT * -1f, 0.01),
        SkyQuestion.Body("火星", WarpTargetKind.PLANET, Vec3.FORWARD * -1f, 0.4),
    )

    private fun ask(text: String, forward: Vec3 = Vec3.FORWARD): String? {
        val request = CompanionCommand.route("啾啾，$text？", false, false) as CompanionCommand.Request.Question
        return SkyQuestion.parse(request.body)?.resolve(chain, forward) { bodies }?.name
    }

    @Test fun location() {
        for (text in listOf("我在哪里", "我们在哪里", "我现在在哪里", "我们现在在哪里", "当前是哪个恒星系")) {
            assertEquals(text, "太阳系", ask(text))
        }
        assertEquals("银河系", ask("当前是哪个星系"))
        assertEquals("银河系", ask("我们现在在哪个星系"))
        assertEquals("太阳系", ask("我想知道咱们现在飞到哪儿了"))
        assertEquals("银河系", ask("能告诉我我们身处哪个星系吗"))
        assertEquals("太阳", ask("你知道我们面前是哪颗星球吗"))
        assertNull(ask("你在哪里"))
        assertNull(ask("怎么看最近的天体"))
        assertNull(ask("飞船前面是什么按钮"))
        assertEquals(CompanionCommand.Request.Ignore, CompanionCommand.route("我在哪里", true, true))
    }

    @Test fun directionDoesNotEnterCardContent() {
        val left = SkyQuestion.parse("左面是什么")!!.resolve(chain, Vec3.FORWARD) { bodies }!!
        val front = SkyQuestion.parse("前面是什么")!!.resolve(chain, Vec3.RIGHT * -1f) { bodies }!!
        assertEquals(left, front)
        assertEquals("银河系 / 太阳系", left.hierarchy)
        assertEquals("行星", left.kind)
    }

    @Test fun nearestAndAxes() {
        assertEquals("月球", ask("离我们最近的天体是什么"))
        assertEquals("地球", ask("离我最近的行星是哪颗"))
        assertEquals("地球", ask("哪颗行星离我们最近"))
        assertEquals("太阳", ask("前面是什么天体"))
        assertEquals("火星", ask("后面是什么星球"))
        assertEquals("地球", ask("左面是什么"))
        assertEquals("月球", ask("右面是什么星球"))
        assertEquals("月球", ask("我的正前方是什么", Vec3.RIGHT))
        assertNull(ask("前面是什么行星"))
        assertNull(SkyQuestion.parse("左面是什么")!!.resolve(chain, Vec3.UP) { bodies })
        assertNull(SkyQuestion.parse("当前是哪个星系")!!.resolve(LocationChain.UNKNOWN, Vec3.UP) { error("无需天体表") })
    }
}
