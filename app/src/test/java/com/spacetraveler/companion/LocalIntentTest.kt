package com.spacetraveler.companion

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LocalIntentTest {
    @Test fun requests() {
        for ((action, samples) in mapOf(
            "come" to listOf("飞到我这里来", "到我身边来", "你过来一下", "来我身边陪陪我", "你能不能飞到我旁边来呀", "离我近一点"),
            "go_there" to listOf("飞去那个地方吧", "请你到我正在看的地方去"),
            "go_back" to listOf("回你的窝里休息吧", "你先飞回架子上去吧"),
            "quiet" to listOf("稍微安静一会儿", "你别再叫了", "请保持安静"),
            "eat" to listOf("去喝点花蜜吧", "快来吃点东西", "你能去采蜜吗"),
        )) for (sample in samples) {
            val text = "啾啾，$sample"
            assertEquals(sample, action, CompanionCommand.parse(text)?.intent?.wireName)
            assertEquals(CompanionCommand.Request.Inactive, CompanionCommand.route(text, false, true))
            assertEquals(CompanionCommand.Request.Ignore, CompanionCommand.route(sample, true, true))
            for (prefix in listOf("不要", "我没让你", "他说", "怎么让你", "别", "回去还是")) {
                assertNull(prefix + sample, CompanionCommand.parse("啾啾$prefix$sample"))
            }
        }
    }

    @Test fun naturalQuestions() {
        val guide = CompanionGuide(File("src/main/assets/guide/answers.txt").readLines())
        for ((q, id) in mapOf("你现在在吗" to "chatpresent", "你还在我身边吗" to "chatpresent",
            "你有没有在听我说话" to "chathear", "你能听得见我说话吗" to "chathear",
            "教教我飞船降落的方法" to "landing", "我要怎样才能离开地面" to "takeoff",
            "怎么才能叫你过来" to "come", "天气怎么样" to "chatunknown")) {
            assertEquals(q, id, guide.reply(q, false, true)?.id)
        }
        assertEquals(SkyQuestion.Mode.FRONT, SkyQuestion.parse("能不能告诉我眼前是什么星球")?.mode)
        assertEquals(SkyQuestion.Mode.HERE, SkyQuestion.parse("我们现在在哪个位置")?.mode)
    }

    @Test fun rejectTies() {
        val index = IntentIndex(listOf("a" to "问候测试", "b" to "问候测试"))
        assertNull(index.match("问候测试", .39, .065))
    }
}
