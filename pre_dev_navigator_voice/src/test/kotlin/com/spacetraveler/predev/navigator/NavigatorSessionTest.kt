package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.language.StubLanguageModel
import com.spacetraveler.predev.navigator.reply.NavigatorResponder
import com.spacetraveler.predev.navigator.session.LatencyBudget
import com.spacetraveler.predev.navigator.session.NavigatorSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话层的锁：降级路径必须**保留事实**，且不能拖住玩家。
 *
 * 这些用例全部离线：小模型用 [StubLanguageModel] 代替，语音关掉。
 */
class NavigatorSessionTest {

    private val context = UniverseContext.sample()

    private fun session(
        languageModel: StubLanguageModel? = null,
        budget: LatencyBudget = LatencyBudget(),
    ) = NavigatorSession(
        contextProvider = { context },
        responder = NavigatorResponder(),
        languageModel = languageModel,
        budget = budget,
        synthesizeSpeech = false,
    )

    @Test
    fun `没有小模型时走规则回复且不降级`() {
        val turn = session().respondTo("还有多远")
        assertTrue(turn.reply.text, turn.reply.text.contains("1.2 万公里"))
        assertFalse(turn.reply.degraded)
        assertNull(turn.speech)
    }

    @Test
    fun `小模型改写不含数字时被采用`() {
        val model = StubLanguageModel { _, _ -> "前方就是目标，距离很短。" }
        val turn = session(model).respondTo("还有多远")
        assertEquals("前方就是目标，距离很短。", turn.reply.text)
        assertFalse(turn.reply.degraded)
        assertTrue(turn.reply.factsUsed.isNotEmpty())
    }

    @Test
    fun `小模型凭空加数字时被丢弃`() {
        val model = StubLanguageModel { _, _ -> "还有 42 公里就到了。" }
        val turn = session(model).respondTo("还有多远")
        assertTrue("应保留规则回复：${turn.reply.text}", turn.reply.text.contains("1.2 万公里"))
        assertTrue(turn.reply.degraded)
        assertEquals("ungrounded-slm-output", turn.reply.degradedReason)
        assertTrue(turn.notes.any { it.contains("无出处") })
    }

    @Test
    fun `小模型不可用时不调用且不降级`() {
        val model = StubLanguageModel(available = false) { _, _ -> "不该被调用" }
        val turn = session(model).respondTo("还有多远")
        assertTrue(turn.reply.text, turn.reply.text.contains("1.2 万公里"))
        assertFalse(turn.reply.degraded)
    }

    @Test
    fun `小模型卡住时按预算放弃并立刻回复`() {
        val model = StubLanguageModel { _, _ ->
            Thread.sleep(600)
            "慢慢说"
        }
        val started = System.nanoTime()
        val turn = session(model, LatencyBudget(languageModelMillis = 80)).respondTo("还有多远")
        val elapsed = (System.nanoTime() - started) / 1_000_000
        assertTrue("不该被小模型拖住，实际 $elapsed ms", elapsed < 500)
        assertTrue(turn.reply.text, turn.reply.text.contains("1.2 万公里"))
        assertFalse(turn.reply.degraded)
    }

    @Test
    fun `语音合成失败时仍返回文字`() {
        val failing = object : com.spacetraveler.predev.navigator.speech.SpeechSynthesizer {
            override val id: String = "always-fails"
            override fun speak(text: String) = null
        }
        val session = NavigatorSession(
            contextProvider = { context },
            synthesizer = failing,
            synthesizeSpeech = true,
        )
        val turn = session.respondTo("我在哪")
        assertNotNull(turn.reply.text)
        assertTrue(turn.reply.text, turn.reply.text.contains("开普勒-186"))
        assertNull(turn.speech)
        assertTrue(turn.notes.any { it.contains("语音合成失败") })
    }

    @Test
    fun `没有识别器时 listen 返回 null`() {
        assertNull(session().listen())
    }

    @Test
    fun `脚本识别器驱动完整链路`() {
        val recognizer = com.spacetraveler.predev.navigator.speech.ScriptedSpeechRecognizer(listOf("还要多久到"))
        val session = NavigatorSession(
            contextProvider = { context },
            recognizer = recognizer,
            synthesizeSpeech = false,
        )
        val turn = session.listen() ?: error("应识别到脚本第一句")
        assertEquals("还要多久到", turn.heard)
        assertEquals("eta", turn.intent.tag())
        assertTrue(turn.reply.text, turn.reply.text.contains("3 分 2 秒"))
        assertNotNull(turn.timings.sttMillis)
    }

    @Test
    fun `脚本识别器用完不说话而不是重复最后一句`() {
        // 锁住 demo 卡死的根因：早先版本在队列空后反复返回最后一句，
        // 导致 `demo` 的 while 循环永不退出（实测跑了 311 秒被外部杀掉）。
        val recognizer = com.spacetraveler.predev.navigator.speech.ScriptedSpeechRecognizer(
            listOf("我在哪", "船况怎么样"),
        )
        val session = NavigatorSession(
            contextProvider = { context },
            recognizer = recognizer,
            synthesizeSpeech = false,
        )
        val firstHeard: String? = session.listen()?.heard
        val secondHeard: String? = session.listen()?.heard
        assertEquals("我在哪", firstHeard)
        assertEquals("船况怎么样", secondHeard)
        // 队列空了必须返回 null，否则 driver 的 while 循环停不下来。
        assertNull(session.listen())
        assertEquals(0, recognizer.remaining())
    }

    @Test
    fun `端到端耗时被记录`() {
        val turn = session().respondTo("我在哪")
        assertTrue(turn.timings.totalMillis() >= 0)
        assertTrue(turn.timings.intentMillis >= 0)
    }
}
