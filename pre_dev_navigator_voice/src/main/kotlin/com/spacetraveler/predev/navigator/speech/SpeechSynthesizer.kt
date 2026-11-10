package com.spacetraveler.predev.navigator.speech

import java.nio.file.Path

/**
 * 一段合成好的语音。
 *
 * @param path WAV 路径；纯日志实现为 null。
 * @param durationSeconds 时长（秒），用于检查"这句话是不是太长"。
 * @param description 合成方式说明（`wav-tone-placeholder` / `platform-tts` / …）。
 */
data class SpeechClip(
    val path: Path?,
    val durationSeconds: Double,
    val description: String,
)

/** 语音合成：文本 → 可播放音频。 */
interface SpeechSynthesizer {
    /** 引擎名，用于 doctor 与日志。 */
    val id: String

    /**
     * 合成一句话。
     *
     * @return 音频片段；失败返回 null（调用方仍把文字回复给 HUD，语音不是唯一通道）。
     */
    fun speak(text: String): SpeechClip?
}

/**
 * 只估算时长、不产音频。
 *
 * 用于：单测、无音频设备的机器、以及"先验证对话逻辑"的阶段。
 * 估算按中文 4 字/秒 ≈ 0.25 秒/字，是真人偏慢的语速，宁可高估。
 */
object NullSpeechSynthesizer : SpeechSynthesizer {
    override val id: String = "null"

    /** 每字秒数：写死在常量里，避免各处各写一个 0.25。 */
    private const val SECONDS_PER_CHARACTER = 0.25

    override fun speak(text: String): SpeechClip = SpeechClip(
        path = null,
        durationSeconds = text.length * SECONDS_PER_CHARACTER,
        description = "null（仅估算时长）",
    )
}
