package com.spacetraveler.predev.navigator.session

import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.intent.IntentParser
import com.spacetraveler.predev.navigator.intent.NavigatorIntent
import com.spacetraveler.predev.navigator.language.NavigatorLanguageModel
import com.spacetraveler.predev.navigator.reply.GroundingValidator
import com.spacetraveler.predev.navigator.reply.NavigatorReply
import com.spacetraveler.predev.navigator.reply.NavigatorResponder
import com.spacetraveler.predev.navigator.speech.NullSpeechSynthesizer
import com.spacetraveler.predev.navigator.speech.SpeechClip
import com.spacetraveler.predev.navigator.speech.SpeechRecognizer
import com.spacetraveler.predev.navigator.speech.SpeechSynthesizer
import com.spacetraveler.predev.navigator.support.Timeouts

/**
 * 每一环的时间预算（毫秒）。
 *
 * 这些数字是"玩家还能忍受的停顿"，不是机器性能上限：
 * - STT 1.2s：超过就应该提示"没听清，再说一次"，而不是继续等；
 * - 小模型 1.5s：超过就放弃改写，先说话（改写只影响语气，不影响事实）；
 * - TTS 0.8s：超过就先出文字，语音稍后补（集成时由父项目决定是否补）。
 */
data class LatencyBudget(
    val sttMillis: Long = 1_200,
    val languageModelMillis: Long = 1_500,
    val speechMillis: Long = 800,
)

/** 各阶段耗时。 */
data class StageTimings(
    val sttMillis: Long?,
    val intentMillis: Long,
    val replyMillis: Long,
    val rewriteMillis: Long,
    val speechMillis: Long,
) {
    /** 端到端（含 STT，如果有）。 */
    fun totalMillis(): Long =
        (sttMillis ?: 0L) + intentMillis + replyMillis + rewriteMillis + speechMillis
}

/**
 * 一个完整回合：听到了什么、判成什么意图、说了什么、语音在哪。
 *
 * @param notes 降级 / 异常说明（只进日志与调试输出，不念给玩家）。
 */
data class NavigatorTurn(
    val heard: String,
    val intent: NavigatorIntent,
    val reply: NavigatorReply,
    val speech: SpeechClip?,
    val timings: StageTimings,
    val notes: List<String>,
)

/**
 * 导航员会话：串起"识别 → 意图 → 事实回复 →（可选改写）→ 校验 → 语音"。
 *
 * ## 降级矩阵
 *
 * | 缺失 / 超时 | 行为 |
 * | --- | --- |
 * | 没有 STT | 只能文本输入；[listen] 返回 null |
 * | STT 超时 | 提示"再说一次"（不带数字） |
 * | 没有 / 超时的小模型 | 用规则回复 |
 * | 小模型输出不接地 | 丢弃改写，用规则回复，记 note |
 * | 没有 / 超时的语音 | 仍返回文字回复，`speech = null` |
 *
 * 任何一档降级都不影响"事实正确"这条底线。
 */
class NavigatorSession(
    private val contextProvider: () -> UniverseContext,
    private val responder: NavigatorResponder = NavigatorResponder(),
    private val recognizer: SpeechRecognizer? = null,
    private val synthesizer: SpeechSynthesizer = NullSpeechSynthesizer,
    private val languageModel: NavigatorLanguageModel? = null,
    private val budget: LatencyBudget = LatencyBudget(),
    /** 是否允许调用小模型改写（默认允许；不可用时自动跳过）。 */
    private val allowLanguageModelRewrite: Boolean = true,
    /** 是否合成语音（单测里关掉可省 IO）。 */
    private val synthesizeSpeech: Boolean = true,
) {

    /** 处理一句已识别 / 已输入的文本。 */
    fun respondTo(text: String): NavigatorTurn = buildTurn(text, sttMillis = null, initialNotes = emptyList())

    /**
     * 走一次语音输入。
     *
     * @return 完整回合；没有识别器或识别失败 / 超时返回 null（调用方可以让玩家重说）。
     */
    fun listen(audio: ByteArray? = null): NavigatorTurn? {
        val activeRecognizer = recognizer ?: return null
        val (transcript, sttMillis) = Timeouts.timed {
            Timeouts.callOrNull(budget.sttMillis) { activeRecognizer.transcribe(audio) }
        }
        val text = transcript?.text?.trim()
        if (text.isNullOrEmpty()) return null
        return buildTurn(text, sttMillis = sttMillis, initialNotes = emptyList())
    }

    /** 主流程。 */
    private fun buildTurn(text: String, sttMillis: Long?, initialNotes: List<String>): NavigatorTurn {
        val context = contextProvider()
        val notes = initialNotes.toMutableList()

        val (intent, intentMillis) = Timeouts.timed { IntentParser.parse(text) }
        val (draft, replyMillis) = Timeouts.timed { responder.respond(intent, context) }

        var reply = draft
        var rewriteMillis = 0L
        if (allowLanguageModelRewrite && languageModel != null) {
            val (rewritten, elapsed) = Timeouts.timed {
                Timeouts.callOrNull(budget.languageModelMillis) { languageModel.rewrite(draft.text, context) }
            }
            rewriteMillis = elapsed
            if (rewritten != null) {
                val candidate = rewritten.trim()
                val violations = GroundingValidator.ungroundedNumbers(candidate, draft.factsUsed, context)
                reply = when {
                    candidate.isEmpty() -> draft
                    violations.isEmpty() -> draft.copy(text = candidate)
                    else -> {
                        notes += "小模型改写含无出处数字 $violations，已丢弃并采用规则回复"
                        draft.copy(degraded = true, degradedReason = "ungrounded-slm-output")
                    }
                }
            }
        }

        var speech: SpeechClip? = null
        var speechMillis = 0L
        if (synthesizeSpeech) {
            val (clip, elapsed) = Timeouts.timed {
                Timeouts.callOrNull(budget.speechMillis) { synthesizer.speak(reply.text) }
            }
            speech = clip
            speechMillis = elapsed
            if (clip == null) notes += "语音合成失败或超时，仅返回文字"
        }

        val timings = StageTimings(
            sttMillis = sttMillis,
            intentMillis = intentMillis,
            replyMillis = replyMillis,
            rewriteMillis = rewriteMillis,
            speechMillis = speechMillis,
        )
        return NavigatorTurn(
            heard = text,
            intent = intent,
            reply = reply,
            speech = speech,
            timings = timings,
            notes = notes.toList(),
        )
    }
}
