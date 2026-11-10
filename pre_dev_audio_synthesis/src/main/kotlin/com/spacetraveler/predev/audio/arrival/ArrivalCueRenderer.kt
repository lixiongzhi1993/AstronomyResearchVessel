package com.spacetraveler.predev.audio.arrival

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.dsp.Mastering
import com.spacetraveler.predev.audio.dsp.SchroederReverb
import com.spacetraveler.predev.audio.synth.CueBuilder
import com.spacetraveler.predev.audio.synth.Waveform

/**
 * 抵达中央天体时的动态音效渲染器。
 *
 * ## 结构（时间轴是设计的一部分）
 *
 * ```
 * 0 ──────── 蓄势（swell）────── 撞击 ── 余韵（pad + 脉冲）────── 收尾
 *           噪声扫频上行           sub drop   低音垫 + 天体个性层      混响尾巴
 *           基频 drone 渐强        噪声撞击
 * ```
 *
 * - 撞击固定落在 `swellSeconds` 处，所以"蓄势多长"由 profile 决定，而不是由总时长决定；
 * - 余韵长度 = 总时长 - 撞击点是自然结果，后期改总时长不会把撞击位置搞乱。
 *
 * ## 确定性
 *
 * 同 profile + 同 seed → 同字节。噪声按 layer 分源，改某一层不会牵动其它层的噪声序列。
 */
class ArrivalCueRenderer(private val sampleRate: Int = 48_000) {

    /**
     * 渲染一段抵达音效。
     *
     * @param profile 天体听觉人格。
     * @param seed 随机种子（只影响噪声细节，不影响音高结构）。
     * @return 已完成母带处理（峰值 -1 dBFS）的立体声缓冲。
     */
    fun render(profile: CentralBodyProfile, seed: Long): AudioBuffer {
        val builder = CueBuilder(sampleRate, profile.durationSeconds, seed)
        val impactAt = profile.swellSeconds.coerceIn(0.8, profile.durationSeconds * 0.55)
        val fundamental = profile.fundamentalHz

        // ---- 1. 低频 drone：从开始就在，撞击后变厚 ----
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = profile.durationSeconds,
            frequencyHz = fundamental,
            amplitude = 0.22,
            attackSeconds = profile.swellSeconds * 0.8,
            releaseSeconds = 1.6,
            pan = -0.12,
            waveform = Waveform.SINE,
        )
        builder.tone(
            startSeconds = 0.0,
            durationSeconds = profile.durationSeconds,
            frequencyHz = fundamental,
            amplitude = 0.10,
            attackSeconds = profile.swellSeconds * 0.8,
            releaseSeconds = 1.6,
            pan = 0.14,
            waveform = Waveform.SAW,
            detuneCents = 6.0,
        )

        // ---- 2. 蓄势：噪声扫频往上走，像"风压"在增加 ----
        builder.noiseSweep(
            startSeconds = 0.0,
            durationSeconds = profile.swellSeconds,
            fromHz = 120.0,
            toHz = 400.0 + 3_600.0 * profile.brightness,
            amplitude = 0.10 + 0.22 * profile.impactStrength,
            pan = 0.0,
            layer = 2,
        )

        // ---- 3. 撞击：sub drop + 噪声撞击 + 短促和声 ----
        val subDropLength = 1.2 + 1.4 * profile.impactStrength
        builder.tone(
            startSeconds = impactAt,
            durationSeconds = subDropLength.coerceAtMost(profile.durationSeconds - impactAt),
            frequencyHz = fundamental * 3.2,
            amplitude = 0.55 * (0.4 + 0.6 * profile.impactStrength),
            attackSeconds = 0.005,
            releaseSeconds = subDropLength * 0.6,
            pan = 0.0,
            waveform = Waveform.SINE,
            glideToHz = fundamental * 0.72,
        )
        builder.noiseBurst(
            startSeconds = impactAt,
            durationSeconds = 0.9,
            amplitude = 0.30 + 0.35 * profile.impactStrength,
            lowpassHz = 600.0 + 2_600.0 * profile.brightness,
            decaySeconds = 0.22,
            pan = 0.0,
            layer = 4,
        )
        // 撞击瞬间的"金属感"：两个失谐锯齿，短促、快速衰减。
        builder.tone(
            startSeconds = impactAt,
            durationSeconds = 0.7,
            frequencyHz = fundamental * 4.0,
            amplitude = 0.16 * (0.3 + 0.7 * profile.brightness),
            attackSeconds = 0.004,
            releaseSeconds = 0.5,
            pan = -0.35,
            waveform = Waveform.SAW,
            detuneCents = -9.0,
        )
        builder.tone(
            startSeconds = impactAt,
            durationSeconds = 0.7,
            frequencyHz = fundamental * 4.0,
            amplitude = 0.16 * (0.3 + 0.7 * profile.brightness),
            attackSeconds = 0.004,
            releaseSeconds = 0.5,
            pan = 0.35,
            waveform = Waveform.SAW,
            detuneCents = 11.0,
        )

        // ---- 4. 余韵：低音垫 + 天体个性层 ----
        val sustainStart = impactAt + 0.45
        val sustainLength = (profile.durationSeconds - sustainStart).coerceAtLeast(0.5)
        listOf(
            2.0 to -0.22,
            (2.0 * profile.harmonicRatio) to 0.0,
            3.0 to 0.24,
        ).forEachIndexed { index, (ratio, pan) ->
            builder.tone(
                startSeconds = sustainStart,
                durationSeconds = sustainLength,
                frequencyHz = fundamental * ratio,
                amplitude = 0.12,
                attackSeconds = 1.4 + index * 0.2,
                releaseSeconds = 1.2,
                pan = pan,
                waveform = if (index == 2) Waveform.TRIANGLE else Waveform.SINE,
            )
        }

        // 高频闪烁：亮天体才需要，放在 3–7 kHz 之间，避免刺耳的 4 kHz 尖峰。
        if (profile.brightness > 0.35) {
            val shimmerStart = (impactAt + 0.9).coerceAtMost(profile.durationSeconds - 1.5)
            listOf(6_300.0 to -0.4, 5_100.0 to 0.4).forEach { (frequency, pan) ->
                builder.tone(
                    startSeconds = shimmerStart,
                    durationSeconds = (profile.durationSeconds - shimmerStart).coerceAtLeast(0.4),
                    frequencyHz = frequency,
                    amplitude = 0.018 * profile.brightness,
                    attackSeconds = 1.2,
                    releaseSeconds = 1.4,
                    pan = pan,
                    waveform = Waveform.SINE,
                )
            }
        }

        // 中频"实体"：一体机扬声器听不到 200Hz 以下，必须补一层带通噪声，
        // 否则在头显里只剩"胸口震动"没有"声音"。亮度越高，中心频率越高。
        builder.noiseSustain(
            startSeconds = sustainStart,
            durationSeconds = (profile.durationSeconds - sustainStart).coerceAtLeast(0.5),
            amplitude = 0.07 + 0.07 * profile.brightness,
            bandpassHz = 380.0 + 700.0 * profile.brightness,
            q = 1.4,
            attackSeconds = 1.6,
            releaseSeconds = 1.2,
            pan = 0.08,
            layer = 6,
        )

        // 约 430Hz 的"存在感"泛音：取最接近 420Hz 的整数次谐波，
        // 这样它在音乐上是"这个天体的一个泛音"，而不是一个无关的音。
        // 目的：让 30Hz 基频的天体在一体机扬声器上仍然听得见轮廓。
        val presenceHarmonic = kotlin.math.round(420.0 / fundamental).toInt().coerceAtLeast(2)
        builder.tone(
            startSeconds = sustainStart,
            durationSeconds = sustainLength,
            frequencyHz = fundamental * presenceHarmonic,
            amplitude = 0.10,
            attackSeconds = 1.8,
            releaseSeconds = 1.3,
            pan = -0.06,
            waveform = Waveform.TRIANGLE,
        )

        // 规律脉冲：中子星 / 黑洞这类"有节奏的压迫"。
        if (profile.pulseRateHz > 0.0) {
            builder.pulseTrain(
                startSeconds = sustainStart,
                endSeconds = profile.durationSeconds - 1.0,
                periodSeconds = 1.0 / profile.pulseRateHz,
                amplitude = 0.16 * (0.4 + 0.6 * profile.brightness),
                bandpassHz = 900.0 + 2_400.0 * profile.brightness,
                decaySeconds = if (profile.pulseRateHz > 3.0) 0.035 else 0.12,
                pan = 0.0,
                layer = 5,
            )
        }

        // ---- 5. 混响：空间越大，尾巴越长 ----
        val withReverb = SchroederReverb(
            sampleRate = sampleRate,
            decaySeconds = profile.reverbDecaySeconds,
            wetLevel = 0.30 + 0.15 * profile.impactStrength,
            preDelaySeconds = 0.02,
        ).process(builder.buffer)

        // ---- 6. 母带：撞击越强，饱和越多（把"响"变成"厚"） ----
        val mastered = Mastering.master(
            buffer = withReverb,
            targetPeakDbfs = Mastering.TARGET_PEAK_DBFS,
            saturation = 1.6 + 2.2 * profile.impactStrength,
            // 只允许抬 1dB：撞击较弱的 profile 不该被硬拉到与最强撞击同峰值。
            maxBoostDb = 1.0,
        )

        // ---- 7. 收尾：淡入 / 淡出必须放在母带**之后** ----
        // 母带里的去直流会减去均值，若先淡出再去直流，最后一个样本会被抬离 0，尾巴就不是静音了。
        mastered.fadeIn(0.02)
        mastered.fadeOut((profile.durationSeconds * 0.12).coerceIn(0.6, 1.6))
        return mastered
    }
}
