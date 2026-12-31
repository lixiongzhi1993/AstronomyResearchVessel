package com.spacetraveler.companion

import com.spacetraveler.tutorial.hudTopic
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CompanionGuideTest {
    private val dir = File("src/main/assets/guide")
    private val rows = dir.resolve("answers.txt").readLines()
    private val guide = CompanionGuide(rows)

    @Test fun conversationalParaphrasesKeepActionsAndQuestionsSeparate() {
        val samples = mapOf(
            "我今天觉得特别伤心啊" to "chatdailyitemcd",
            "今天我感觉有些疲惫" to "chattired",
            "现在我好无聊呀" to "chatdailyitemcm",
            "你能不能给我讲一个笑话吗" to "chatplayitemao",
            "能给我讲一个关于星星的故事吗" to "chatvoyagestorysky",
            "你平时最爱听哪一类音乐呢" to "chatfrienditembp",
            "你比较喜欢哪种颜色呀" to "chatfrienditembc",
            "这首歌咋往回拖呀" to "discseek",
            "怎么把唱片的进度往前拉" to "discseek",
            "音乐旁边绿色的带子是什么呀" to "discgreen",
            "我想知道怎么样才能让小鸟停到我手背上" to "hand",
            "怎么让你一直跟着我的手指尖" to "howpetitema",
            "停歇杆子的位置该怎样调整" to "perchmove",
            "我该怎样开启自动飞行呀" to "autoroute",
            "平板电脑该咋调出来呢" to "gettablet",
            "为啥我的着陆按键点不动啊" to "gray",
            "怎么把窗户调大一点" to "window",
            "我和朋友可以一起问你问题吗" to "chatvoyagepair",
        )
        for ((question, id) in samples) {
            assertEquals(CompanionCommand.Request.Ignore, CompanionCommand.route(question, true, true))
            val request = CompanionCommand.route("啾啾，$question？", false, false) as CompanionCommand.Request.Question
            assertNull(question, SkyQuestion.parse(request.body))
            assertEquals(question, id, guide.reply(request.body, false, true)?.id)
        }
        for (body in listOf("别给我讲笑话", "你不要讲故事好吗", "我没让你调唱片进度", "他喜欢什么颜色", "别再讲笑话了")) {
            assertNull(body, guide.lookup(body))
        }
    }

    @Test fun discoveryHelpRecognizesReversedPhrasesAndPreservesNegativeAndActionGates() {
        for ((body, id) in mapOf(
            "怎么收起天体唱片" to "discreturn", "天体唱片该怎么收回去呀" to "discreturn",
            "要怎么把唱片机收走呢" to "discdismiss", "怎么收起天体唱片机" to "discdismiss",
            "星图怎么用" to "chartuse", "请问沉浸式星图该如何操作啊" to "chartuse",
            "怎么用桌面沙盘" to "howsettingsitemx", "卫星的轨道是什么颜色" to "chartmoon",
        )) {
            assertEquals(id, guide.reply(body, true, true)?.id)
            assertEquals(id, guide.reply(body, false, true)?.id)
            assertEquals(CompanionCommand.Request.Ignore, CompanionCommand.route(body, true, true))
        }
        assertTrue(guide.lookup("怎么用桌面沙盘")!!.text.contains("停用"))
        for (body in listOf("帮我收起天体唱片", "收起唱片机", "别讲星图怎么用", "他喜欢什么颜色")) {
            assertNull(body, guide.lookup(body))
        }
    }

    @Test fun hudGazeAndCornerQuestionsIdentifyTheSameFourPanels() {
        val names = listOf("左上", "左下", "右上", "右下")
        val slots = com.spacetraveler.hud.HudPanelSlot.entries
        val expected = listOf("seeposition", "seeorbits", "seestatus", "seeitems")
        for ((i, slot) in slots.withIndex()) {
            val topic = slot.hudTopic
            val answer = requireNotNull(guide.lookup(names[i] + "屏有什么用"))
            assertEquals(expected[i], topic.answer)
            assertEquals(topic.answer, answer.id)
            assertTrue(answer.text.contains(names[i]))
            assertEquals(listOf(0, 2, 1, 3)[i], topic.cell)
            assertSame(topic, com.spacetraveler.tutorial.HudTopic.forKey(topic.lesson.clips.first()))
            assertSame(topic, com.spacetraveler.tutorial.HudTopic.forKey(answer.id))
        }
        assertTrue(guide.lookup("为什么跳过航点")!!.text.contains("平板"))
        assertTrue(guide.lookup("怎么用眼睛锁定行星")!!.text.contains("再点锁定"))
        assertTrue(guide.lookup("在哪里看逃逸锥")!!.text.contains("导航球"))
        assertFalse(rows.any { it.substringAfter('|').substringBefore('|').contains("辅助面板") })
    }

    @Test fun onboardingAnswersAreSeparateFromTheManualAndFromCommands() {
        assertEquals("startlesson", guide.lookup("新手教程在哪里")?.id)
        assertEquals("manual", guide.lookup("怎么看操作说明")?.id)
        assertEquals("pinchwindow", guide.lookup("请问如何远程拿起舷窗呀")?.id)
        assertEquals("turnanchor", guide.lookup("如何用锚点调整朝向")?.id)
        assertEquals("findinventory", guide.lookup("物品栏在哪")?.id)
        assertEquals("getgear", guide.lookup("摇杆从哪里拿出来")?.id)
        assertEquals("getchart", guide.lookup("星图从哪里拿出来")?.id)
        assertEquals("gettablet", guide.lookup("平板从哪里拿出来")?.id)
        assertNull(guide.lookup("跳过教程"))
        assertNull(guide.lookup("收起舷窗"))
    }

    @Test fun threeThousandAnswersRemainAddressable() {
        val extra = (rows.size until 3000).map { i ->
            val id = "sample" + i.toString(26).map { 'a' + it.digitToInt(26) }.joinToString("")
            "$id|示例|第${i}个示例怎么用"
        }
        val expanded = CompanionGuide(rows + extra)
        assertEquals("示例", expanded.lookup("第2999个示例怎么用")?.text)
        assertEquals("liftwindow", expanded.lookup("怎么拿起舷窗")?.id)
    }

    @Test fun everydayQuestionsAndPracticeDoNotReplaceCommandsOrInstructions() {
        assertNull(CompanionCommand.parse("啾啾吃饭了吗"))
        assertEquals(CompanionCommand.Intent.EAT, CompanionCommand.parse("啾啾吃饭了")?.intent)
        assertTrue(guide.lookup("吃饭了吗")!!.id.startsWith("chat"))
        assertTrue(guide.lookup("我想练习唱片播放")!!.id.startsWith("howpractice"))
        assertNotEquals(guide.lookup("怎么练习唱片播放"), guide.lookup("唱片播放要注意什么"))
        assertEquals("discplay", guide.lookup("请问如何播放音乐呢")?.id)
        assertEquals("disceditor", guide.lookup("请问天体唱片在哪里呀")?.id)
        assertEquals("discwait", guide.lookup("天体唱片机为什么播放不了音乐")?.id)
    }

    @Test fun musicAndCardsAreReadOnlyAcrossTheWakeGate() {
        for ((q, expected) in mapOf(
            "如何使用天体唱片机播放音乐" to "discplay",
            "请问用天体音乐盒怎么放音乐呀" to "discplay",
            "天体唱片" to "disclink",
            "如何把天体唱片放进唱片机里" to "discorbit",
            "怎么用唱片工作室制作天体唱片" to "discmake",
            "我想知道天体唱片机怎么换歌" to "discswitch",
            "请问天体唱片机怎么调播放进度" to "discseek",
            "天体唱片机的铃当在哪里" to "discbell",
            "用唱片机如何暂停音乐" to "discpause",
            "天体唱片机为什么播放不了音乐" to "discwait",
        )) {
            assertEquals(CompanionCommand.Request.Ignore, CompanionCommand.route(q, true, true))
            val request = CompanionCommand.route("啾啾，$q？", false, false) as CompanionCommand.Request.Question
            assertNull(q, SkyQuestion.parse(request.body))
            assertEquals(q, expected, guide.reply(request.body, false, true)?.id)
        }
        for (q in listOf("别播放音乐", "不要换歌", "天体为什么会发光", "唱片机怎么做饭")) {
            assertNull(q, guide.lookup(q))
        }
        assertNull(guide.lookup("天狼星在哪个星座"))
        assertEquals("天狼星", AstronomyCard.subject("天狼星在哪个星座", null))
        assertEquals("比邻星", AstronomyCard.subject("请问比邻星距离地球有多远呀", null))
        assertEquals("参宿四", AstronomyCard.subject("参宿四的视星等是多少", null))
        assertNull(guide.lookup("比邻星二号在哪个星座"))
        assertNull(guide.lookup("比邻星二号的视星等是多少"))
    }

    @Test fun allQuestionsHaveRecordedAnswersAndNeverExecute() {
        val ids = mutableSetOf<String>()
        for (row in rows) {
            val fields = row.split('|')
            assertTrue(ids.add(fields[0]))
            val wav = dir.resolve(fields[0] + ".wav").readBytes()
            assertTrue(wav.size > 32000)
            assertEquals("RIFF", String(wav, 0, 4))
            assertTrue(fields[1].length <= CompanionBubbleText.MAX_LINES * CompanionBubbleText.CHARS_PER_LINE)
            assertNull(CompanionCommand.addressedBody(fields[1]))
            for (q in fields.drop(2)) {
                assertNull(q, CompanionCommand.parse("啾啾，$q"))
                assertEquals(q, fields[0], guide.lookup(q)?.id)
            }
        }
    }

    @Test fun paraphrasesAndUnrelatedSpeech() {
        for ((q, expected) in mapOf(
            "请问飞船如何着陆呀" to "landing", "怎样让你站在我的手上" to "hand",
            "小鸟吃啥" to "food", "怎么才能叫你过来" to "come",
            "怎么让你别叫" to "quiet", "飞船为何无法着陆" to "gray",
        )) assertEquals(q, expected, guide.lookup(q)?.id)
        for (q in listOf("怎么做饭", "过来", "别过来", "我没让你回去", "过来还是回去", "天气怎么样")) {
            assertNull(q, guide.lookup(q))
        }
    }

    @Test fun commonRepliesAreAddressedAndReadOnly() {
        for (present in listOf(true, false)) {
            for ((text, expected) in mapOf(
                "啾啾，你在吗？" to "我在的，同学。",
                "啾啾，在吗" to "我在的，同学。",
                "啾啾，天气怎么样" to "同学，你的问题缺少资料，我也不清楚呢。",
            )) {
                val question = CompanionCommand.route(text, present, present) as CompanionCommand.Request.Question
                assertEquals(expected, guide.reply(question.body, false, false)?.text)
            }
        }
        assertEquals("chatlost", guide.reply("这是什么", false, true)?.id)
        assertEquals("chatunknown", guide.reply("遥远的地方", true, true)?.id)
        assertEquals("chatthanks", guide.reply("谢谢你呀", true, false)?.id)
        assertEquals("landing", guide.reply("怎么降落", false, true)?.id)
        assertNull(guide.reply("别过来", false, false))
    }

    @Test fun astronomyRequiresAnExactSubject() {
        val mars = AstronomyCard(listOf("火星"), "行星", "", "", "", "火星")
        val cards = listOf(mars)
        for (q in listOf("介绍一下火星", "火星是什么", "什么是火星", "打开火星资料卡", "这个天体的资料",
            "请帮我生成一张火星的天文知识卡", "查询火星的资料卡片", "打开火星知识卡")) {
            assertEquals(q, mars, AstronomyCard.find(cards, q, "火星"))
        }
        assertEquals("火星", AstronomyCard.subject("这是什么", "火星"))
        assertEquals("m31", AstronomyCard.subject(CompanionCommand.addressedBody("啾啾，介绍一下 M 31！")!!, null))
        assertNull(AstronomyCard.find(cards, "怎么去火星", null))
        assertNull(AstronomyCard.find(cards, "介绍一下这个天体", "火星二号"))
        assertNull(AstronomyCard.find(cards, "介绍一下这个天体", null))
    }

    @Test fun objectTutorialsHandleParaphrases() {
        for ((question, id) in mapOf(
            "请问怎样使用天体收藏卡呀" to "card",
            "飞船如何横移" to "slide",
            "怎么切换摇杆的模式呢" to "mode",
            "怎样切换唱片机皮肤" to "skin",
            "请问怎么使用天星花蜜" to "nectar",
            "亚光速推杆为何一直震动" to "gate",
        )) assertEquals(question, id, guide.lookup(question)?.id)
    }

    @Test fun onlyPresentBirdAcceptsEntireRequests() {
        for (requested in listOf(false, true)) {
            for (loaded in listOf(false, true)) {
                assertTrue(CompanionCommand.route("啾啾怎么降落", requested, loaded) is CompanionCommand.Request.Question)
                if (!requested || !loaded) {
                    for (s in listOf("", "过来", "回去", "安静", "去那边", "吃饭", "去喝花蜜", "别叫了")) {
                        assertEquals(CompanionCommand.Request.Inactive, CompanionCommand.route("啾啾$s", requested, loaded))
                    }
                }
            }
        }
        assertEquals(CompanionCommand.Request.NameOnly, CompanionCommand.route("啾啾", true, true))
        for ((s, intent) in mapOf(
            "能不能飞到我身边" to "come", "飞到那儿" to "go_there", "回家吧" to "go_back",
            "去喝花蜜" to "eat", "别叫了" to "quiet", "过来" to "come", "回去" to "go_back",
        )) {
            assertEquals(intent, CompanionCommand.parse("啾啾$s")?.intent?.wireName)
        }
        for (s in listOf("别过来", "不要吃饭", "怎么让你回去", "过来还是回去", "我没叫你过来")) {
            assertNull(CompanionCommand.parse("啾啾$s"))
        }
        assertNull(CompanionCommand.addressedBody("我舅舅过来了"))
    }
}
