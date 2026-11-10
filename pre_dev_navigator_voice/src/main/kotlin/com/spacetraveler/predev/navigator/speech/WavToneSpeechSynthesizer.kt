package com.spacetraveler.predev.navigator.speech

import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * **占位**语音合成：把每个字变成一个带音高轮廓的"音节蜂鸣"。
 *
 * ## 它是什么 / 不是什么
 *
 * - 是：一条能播放的 WAV，音节数量与停顿位置跟随文本，**时长可信**，可用来做对时与预算验证。
 * - 不是：可听的语音。它没有音素、没有共振峰、没有韵律。真正的语音合成是
 *   `pre_dev_audio_synthesis`（以及集成时的平台 TTS）的课题。
 *
 * ## 为什么还要它
 *
 * 语音链路的**时序**（说完要多久、会不会超过 TTS 预算、句尾有没有留白）必须现在就能验，
 * 不能等"有好听的声音"再验 —— 那时再发现句子太长，已经写完 200 条台词了。
 *
 * ## 确定性
 *
 * 同文本 → 同采样 → 同字节。音高抖动来自字符码位，不用随机数。
 */
class WavToneSpeechSynthesizer(
    private val outputDirectory: Path,
    private val sampleRate: Int = 48_000,
) : SpeechSynthesizer {

    override val id: String = "wav-tone-placeholder"

    override fun speak(text: String): SpeechClip? {
        if (text.isBlank()) return null
        val samples = render(text)
        if (samples.isEmpty()) return null
        Files.createDirectories(outputDirectory)
        val path = outputDirectory.resolve("navigator-${fingerprint(text)}.wav")
        WavWriter.write(path, samples, sampleRate)
        return SpeechClip(
            path = path,
            durationSeconds = samples.size.toDouble() / sampleRate,
            description = "$id（占位音节，不是人声）",
        )
    }

    /** 渲染成归一化样本。 */
    private fun render(text: String): DoubleArray {
        val builder = ArrayList<Double>(sampleRate)
        val contentCharacters = text.count { !it.isPunctuation() && !it.isWhitespace() }.coerceAtLeast(1)
        var spokenIndex = 0

        text.forEach { character ->
            when {
                character.isPunctuation() -> builder.addSilence(PUNCTUATION_PAUSE_SECONDS)
                character.isWhitespace() -> builder.addSilence(SPACE_PAUSE_SECONDS)
                else -> {
                    // 句尾降调：最后一个内容字低 20Hz，像人在收尾。
                    val isLast = spokenIndex == contentCharacters - 1
                    syllable(character, isLast).forEach { builder.add(it) }
                    spokenIndex++
                }
            }
        }
        return builder.toDoubleArray()
    }

    /** 一个字 = 一段带包络的谐波堆。 */
    private fun syllable(character: Char, isLast: Boolean): DoubleArray {
        val length = (sampleRate * SYLLABLE_SECONDS).toInt()
        val pitchOffset = ((character.code % 23) - 11) * 1.6
        val baseFrequency = BASE_FREQUENCY_HZ + pitchOffset - if (isLast) 18.0 else 0.0
        val samples = DoubleArray(length)
        for (index in 0 until length) {
            val time = index.toDouble() / sampleRate
            val envelope = envelopeAt(index, length)
            var value = 0.0
            for (harmonic in 1..HARMONIC_COUNT) {
                // 第 2、3 次谐波略强：给出"元音"的粗略重心，听起来不像纯正弦。
                val emphasis = if (harmonic in 2..3) 1.25 else 1.0
                value += sin(2.0 * PI * baseFrequency * harmonic * time) /
                    harmonic.toDouble().pow(1.6) * emphasis
            }
            samples[index] = value * envelope * AMPLITUDE / HARMONIC_COUNT
        }
        return samples
    }

    /** 起音 8ms、收音 22ms 的梯形包络，避免咔哒声。 */
    private fun envelopeAt(index: Int, length: Int): Double {
        val attack = (sampleRate * 0.008).toInt().coerceAtLeast(1)
        val release = (sampleRate * 0.022).toInt().coerceAtLeast(1)
        return when {
            index < attack -> index.toDouble() / attack
            index > length - release -> (length - index).toDouble() / release
            else -> 1.0
        }
    }

    /** 文本指纹（FNV-1a）：同文本复用同一文件名，便于反复试听对比。 */
    private fun fingerprint(text: String): String {
        var hash = -3750763034362895579L
        text.toByteArray(Charsets.UTF_8).forEach { byte ->
            hash = (hash xor byte.toLong()) * 1099511628211L
        }
        return abs(hash).toString(16).padStart(16, '0')
    }

    private fun MutableList<Double>.addSilence(seconds: Double) {
        repeat((sampleRate * seconds).toInt()) { add(0.0) }
    }

    companion object {
        /** 单字时长：约 4.5 字/秒，接近中文播报。 */
        private const val SYLLABLE_SECONDS = 0.075

        /** 标点停顿：句读要留白，否则 TTS 听起来像连读。 */
        private const val PUNCTUATION_PAUSE_SECONDS = 0.16

        /** 词间停顿。 */
        private const val SPACE_PAUSE_SECONDS = 0.06

        /** 基频：女声偏低 / 男声偏高的中性值。 */
        private const val BASE_FREQUENCY_HZ = 168.0

        private const val HARMONIC_COUNT = 5

        /** 峰值幅度：留足余量，方便集成时叠加音乐与音效。 */
        private const val AMPLITUDE = 0.22
    }
}

/** 标点判定：中英文标点都要留停顿。用枚举列出，避免 `Character.getType` 在不同 JVM 上行为差异。 */
private fun Char.isPunctuation(): Boolean = this in "，。！？、；：“”‘’（）…—,.!?;:\"'()"
