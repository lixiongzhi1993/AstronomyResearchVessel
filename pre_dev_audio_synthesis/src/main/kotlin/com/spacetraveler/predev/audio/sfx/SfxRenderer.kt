package com.spacetraveler.predev.audio.sfx

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.dsp.Filters
import com.spacetraveler.predev.audio.dsp.Mastering
import com.spacetraveler.predev.audio.synth.CueBuilder
import com.spacetraveler.predev.audio.synth.Waveform

/** 基础 UI / 交互音效清单。 */
enum class SfxKind(val id: String, val durationSeconds: Double, val description: String) {
    CLICK("click", 0.09, "按钮确认：短促、清亮，不占注意力"),
    BACK("back", 0.18, "返回 / 取消：下行两音，提示'退一步'"),
    CONFIRM("confirm", 0.30, "操作生效：上行两音，比 click 更'完成'"),
    WARNING("warning", 0.90, "警告：三次中频脉冲，不刺耳但无法忽略"),
    SCAN("scan", 0.80, "扫描完成：上行扫频 + 一声钟，表示'有数据了'"),
    WARP("warp", 1.60, "跃迁启动：噪声上行 + 低频下潜，离开的仪式感"),
    ;

    companion object {
        fun byId(id: String): SfxKind = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
            ?: error("未知音效 `$id`，可用：${entries.joinToString(", ") { it.id }}")
    }
}

/**
 * 基础音效渲染器。
 *
 * ## 交付标准
 *
 * - 峰值 -3 dBFS（比音乐与抵达音效低，不抢戏）；
 * - 无硬削波、尾巴不留硬切（除了 click 这类刻意的短音）；
 * - 同 seed 同字节。
 */
class SfxRenderer(private val sampleRate: Int = 48_000) {

    /** 渲染一个基础音效。 */
    fun render(kind: SfxKind, seed: Long = 0L): AudioBuffer {
        val builder = CueBuilder(sampleRate, kind.durationSeconds, seed)
        when (kind) {
            SfxKind.CLICK -> renderClick(builder)
            SfxKind.BACK -> renderBack(builder)
            SfxKind.CONFIRM -> renderConfirm(builder)
            SfxKind.WARNING -> renderWarning(builder)
            SfxKind.SCAN -> renderScan(builder)
            SfxKind.WARP -> renderWarp(builder)
        }
        val buffer = builder.buffer
        // 母带后再淡入淡出：去直流会改末尾样本值，先淡出会让"尾静音"失效。
        // maxBoostDb：短音效天然峰值低，允许抬 12dB，让所有音效在同一峰值标准上（-3 dBFS）。
        Mastering.master(buffer, targetPeakDbfs = -3.0, saturation = 1.5, maxBoostDb = 12.0)
        buffer.fadeIn(0.003)
        buffer.fadeOut((kind.durationSeconds * 0.25).coerceIn(0.01, 0.4))
        return buffer
    }

    private fun renderClick(builder: CueBuilder) {
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = 0.075,
            frequencyHz = 1_800.0,
            amplitude = 0.6,
            attackSeconds = 0.001,
            releaseSeconds = 0.06,
            waveform = Waveform.TRIANGLE,
        )
        builder.noiseBurst(
            startSeconds = 0.0,
            durationSeconds = 0.02,
            amplitude = 0.25,
            lowpassHz = 8_000.0,
            highpassHz = 1_200.0,
            decaySeconds = 0.006,
            layer = 1,
        )
    }

    private fun renderBack(builder: CueBuilder) {
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = 0.09,
            frequencyHz = 700.0,
            amplitude = 0.4,
            attackSeconds = 0.004,
            releaseSeconds = 0.06,
            waveform = Waveform.SINE,
        )
        builder.tone(
            startSeconds = 0.08,
            durationSeconds = 0.10,
            frequencyHz = 420.0,
            amplitude = 0.4,
            attackSeconds = 0.004,
            releaseSeconds = 0.07,
            waveform = Waveform.SINE,
        )
    }

    private fun renderConfirm(builder: CueBuilder) {
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = 0.14,
            frequencyHz = 660.0,
            amplitude = 0.35,
            attackSeconds = 0.004,
            releaseSeconds = 0.09,
            waveform = Waveform.TRIANGLE,
        )
        builder.tone(
            startSeconds = 0.12,
            durationSeconds = 0.18,
            frequencyHz = 990.0,
            amplitude = 0.35,
            attackSeconds = 0.004,
            releaseSeconds = 0.12,
            waveform = Waveform.TRIANGLE,
        )
    }

    private fun renderWarning(builder: CueBuilder) {
        repeat(3) { pulse ->
            val start = pulse * 0.22
            builder.tone(
                startSeconds = start,
                durationSeconds = 0.16,
                frequencyHz = 440.0,
                amplitude = 0.34,
                attackSeconds = 0.006,
                releaseSeconds = 0.10,
                waveform = Waveform.SAW,
            )
            builder.tone(
                startSeconds = start,
                durationSeconds = 0.16,
                frequencyHz = 466.0,
                amplitude = 0.18,
                attackSeconds = 0.006,
                releaseSeconds = 0.10,
                waveform = Waveform.SINE,
            )
        }
        // 把 3 kHz 以上削掉：警报最容易刺耳的正是这个区间。
        Filters.lowpass(builder.buffer, 2_800.0)
    }

    private fun renderScan(builder: CueBuilder) {
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = 0.45,
            frequencyHz = 420.0,
            amplitude = 0.28,
            attackSeconds = 0.02,
            releaseSeconds = 0.20,
            waveform = Waveform.SINE,
            glideToHz = 1_700.0,
        )
        builder.tone(
            startSeconds = 0.42,
            durationSeconds = 0.35,
            frequencyHz = 1_320.0,
            amplitude = 0.26,
            attackSeconds = 0.004,
            releaseSeconds = 0.30,
            waveform = Waveform.TRIANGLE,
        )
        builder.noiseSweep(
            startSeconds = 0.0,
            durationSeconds = 0.5,
            fromHz = 800.0,
            toHz = 5_000.0,
            amplitude = 0.06,
            layer = 2,
        )
    }

    private fun renderWarp(builder: CueBuilder) {
        builder.noiseSweep(
            startSeconds = 0.0,
            durationSeconds = 1.2,
            fromHz = 300.0,
            toHz = 7_000.0,
            amplitude = 0.35,
            layer = 2,
        )
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = 1.5,
            frequencyHz = 72.0,
            amplitude = 0.45,
            attackSeconds = 0.30,
            releaseSeconds = 0.9,
            waveform = Waveform.SINE,
            glideToHz = 28.0,
        )
        builder.noiseBurst(
            startSeconds = 1.15,
            durationSeconds = 0.4,
            amplitude = 0.25,
            lowpassHz = 900.0,
            decaySeconds = 0.12,
            layer = 3,
        )
        // 中频实体：跃迁不能只有低频轰鸣，否则在小扬声器上像"没播出来"。
        builder.noiseSustain(
            startSeconds = 0.0,
            durationSeconds = 1.1,
            amplitude = 0.10,
            bandpassHz = 700.0,
            q = 1.4,
            attackSeconds = 0.3,
            releaseSeconds = 0.5,
            layer = 6,
        )
    }
}
