// 模拟女声：给停靠段一条"像人在唱"的旋律素材。
//
// 为什么不用采样：本仓库的硬约束是零第三方依赖、零外部音频文件。
// 所以用**共振峰合成**（formant synthesis）从零造一个"人声"：
//
//   声源   = 单周期波表（泛音按 1/k^tilt 衰减，接近声带脉冲）
//   声道   = 4 个并联的谐振带通（F1–F4），每个音色一套（元音不同）
//   气息   = 白噪过高通，随音符起音与力度变化
//   颤音   = 4.5–6.2 Hz、十几到三十音分，起音后 0.4 s 才进来（否则像电子琴）
//
// 六种音色不是"同一个人换了效果器"，而是元音与共振峰完全不同：
// 也许"啊"是女高音、"呜"是女低音、"哼鸣"是闭嘴鼻腔音、"气声"几乎没有声带闭合。
// seed 决定用哪一种，也决定它到底出不出现。
//
// 参考：共振峰频率取自声乐教学/语音学的常用区间（女声比男声高约 15–20%），
// 与 Mutable Instruments `elements` 的 modal bank、SuperCollider 的 `Formlet`
// 属同一类做法，全部由本仓库 `Dsp.kt` 的 `Svf` / 波表自行实现。
package com.spacetraveler.audio.synth

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * 一种"模拟女声"。
 *
 * @property formants F1–F4 的中心频率（Hz）。元音不同，这四个数就不同。
 * @property bandwidths 共振峰带宽（Hz）；越窄越"纯"、越宽越"雾"。
 * @property formantGains 每个共振峰的相对权重。
 * @property f0Low/f0High 这个音色舒服的音域（Hz）。
 * @property breath 气息噪声比例（0..1）。
 * @property vibratoCents 颤音深度（音分）。
 * @property tilt 声源谐波衰减指数；越大越"暗"、越像胸腔共鸣。
 * @property ensemble 适合当作合唱声部（会自动叠加更多声部）。
 */
data class VocalTone(
    val name: String,
    val formants: DoubleArray,
    val bandwidths: DoubleArray,
    val formantGains: DoubleArray,
    val f0Low: Double,
    val f0High: Double,
    val breath: Double,
    val vibratoCents: Double,
    val tilt: Double,
    val ensemble: Boolean = false,
)

object VocalTones {

    /** 六种女声：元音、音域、气息都不同，盲听能分出"不是同一个人"。 */
    val ALL: List<VocalTone> = listOf(
        VocalTone(
            name = "女高音·啊",
            // 开口 "a"：F1 高、F2 与 F1 接近，明亮
            formants = doubleArrayOf(800.0, 1150.0, 2900.0, 3900.0),
            bandwidths = doubleArrayOf(80.0, 90.0, 120.0, 140.0),
            formantGains = doubleArrayOf(1.0, 0.62, 0.30, 0.14),
            f0Low = 300.0,
            f0High = 560.0,
            breath = 0.12,
            vibratoCents = 26.0,
            tilt = 1.20,
        ),
        VocalTone(
            name = "女中音·哦",
            // 圆唇 "o"：F1、F2 都低，胸腔感
            formants = doubleArrayOf(480.0, 830.0, 2800.0, 3600.0),
            bandwidths = doubleArrayOf(70.0, 85.0, 120.0, 150.0),
            formantGains = doubleArrayOf(1.0, 0.58, 0.24, 0.10),
            f0Low = 220.0,
            f0High = 400.0,
            breath = 0.10,
            vibratoCents = 22.0,
            tilt = 1.35,
        ),
        VocalTone(
            name = "女低音·呜",
            // 闭口 "u"：F1 很低，暗、厚，最适合当宏大铺底
            formants = doubleArrayOf(330.0, 700.0, 2530.0, 3400.0),
            bandwidths = doubleArrayOf(60.0, 80.0, 130.0, 160.0),
            formantGains = doubleArrayOf(1.0, 0.42, 0.16, 0.07),
            f0Low = 170.0,
            f0High = 300.0,
            breath = 0.08,
            vibratoCents = 18.0,
            tilt = 1.55,
        ),
        VocalTone(
            name = "女声·哼鸣",
            // 闭嘴 "mm"：只有鼻腔共鸣，F1 极低、高频很少，最"远"
            formants = doubleArrayOf(270.0, 1150.0, 2400.0, 3200.0),
            bandwidths = doubleArrayOf(90.0, 110.0, 160.0, 200.0),
            formantGains = doubleArrayOf(1.0, 0.35, 0.10, 0.04),
            f0Low = 200.0,
            f0High = 340.0,
            breath = 0.05,
            vibratoCents = 14.0,
            tilt = 1.70,
        ),
        VocalTone(
            name = "气声·耳语",
            // 大量气息、弱声带闭合：像在耳边唱，不占空间
            formants = doubleArrayOf(700.0, 1300.0, 2700.0, 3500.0),
            bandwidths = doubleArrayOf(160.0, 180.0, 240.0, 300.0),
            formantGains = doubleArrayOf(0.85, 0.60, 0.34, 0.18),
            f0Low = 280.0,
            f0High = 520.0,
            breath = 0.62,
            vibratoCents = 20.0,
            tilt = 1.25,
        ),
        VocalTone(
            name = "教堂合唱",
            // 很多人的平均：带宽略宽、颤音浅，叠 3–5 个声部就是合唱
            formants = doubleArrayOf(730.0, 1090.0, 2440.0, 3400.0),
            bandwidths = doubleArrayOf(110.0, 130.0, 190.0, 240.0),
            formantGains = doubleArrayOf(1.0, 0.55, 0.26, 0.12),
            f0Low = 220.0,
            f0High = 440.0,
            breath = 0.20,
            vibratoCents = 13.0,
            tilt = 1.45,
            ensemble = true,
        ),
    )
}

/** 一个要唱的音。 */
data class VocalNote(
    val at: Double,
    val seconds: Double,
    val midi: Int,
    val gain: Double = 1.0,
)

/**
 * 把一串音唱出来，混进 [mix]。
 *
 * @param voices 声部数；1 = 独唱，3–5 = 合唱。每个声部有独立失谐、颤音相位与声像。
 * @param gain 整体电平；内部会按 1/√voices 归一，改声部数不会突然变响。
 * @param vibratoScale 颤音倍率（0 = 完全平直）。
 */
fun addVocalLine(
    mix: StereoMix,
    sampleRate: Int,
    notes: List<VocalNote>,
    tone: VocalTone,
    voices: Int,
    gain: Double,
    rng: Rng,
    send: Double,
    breathScale: Double = 1.0,
    vibratoScale: Double = 1.0,
    panSpread: Double = 0.72,
) {
    if (notes.isEmpty() || voices <= 0 || gain <= 1e-7) return
    val sr = sampleRate.toDouble()
    val table = VocalSource.table(tone)
    val voiceScale = gain / kotlin.math.sqrt(voices.toDouble())

    for (v in 0 until voices) {
        val detuneCents = if (voices == 1) 0.0 else {
            (v.toDouble() / (voices - 1) - 0.5) * rng.between(9.0, 18.0) + rng.between(-2.0, 2.0)
        }
        val detune = 1.0 + detuneCents * 0.000577623
        val basePan = when (voices) {
            1 -> 0.0
            else -> (-panSpread + 2.0 * panSpread * v / (voices - 1.0)) * rng.between(0.85, 1.0)
        }
        // 合唱里每个声部错开几十毫秒，才有"不是一个人"的厚度
        val timeOffset = if (voices == 1) 0.0 else rng.between(0.0, 0.07)
        val vibratoRate = rng.between(4.6, 6.1)
        val vibratoPhase = rng.between(0.0, TAU)
        val formantDrift = rng.between(0.0, TAU)
        var previousHz = notes.first().let { midiToHz(it.midi.toDouble()) } * detune

        for ((noteIndex, note) in notes.withIndex()) {
            val startFrame = ((note.at + timeOffset) * sr).toInt()
            if (startFrame >= mix.length) continue
            val noteSeconds = note.seconds.coerceAtLeast(0.15)
            val release = 0.55 + 0.45 * (1.0 - note.gain.coerceIn(0.0, 1.0))
            val totalFrames = ((noteSeconds + release) * sr).toInt()
            val attack = (0.18 + 0.32 * (1.0 - note.gain.coerceIn(0.0, 1.0))).coerceAtLeast(0.08)
            val targetHz = midiToHz(note.midi.toDouble()) * detune
            val glideFrom = previousHz
            val glideSeconds = if (noteIndex == 0) 0.0 else rng.between(0.06, 0.13)
            var phase = rng.nextDouble()
            val vibratoDelay = rng.between(0.28, 0.55)
            // 和弦音（同时发声）各自走一条声像，叠起来才有"一群人"的宽度
            val chordPan = if (notes.size <= 1) 0.0 else {
                (noteIndex.toDouble() / (notes.size - 1) - 0.5) * panSpread
            }
            val pan = (basePan + chordPan).coerceIn(-1.0, 1.0)
            val angle = (pan + 1.0) * PI / 4.0
            val panL = cos(angle)
            val panR = sin(angle)
            val noteGain = note.gain * voiceScale

            // 每个音自带一套共振峰状态：和弦同时发声时不会互相污染
            val filters = Array(tone.formants.size) { Svf() }
            fun retuneFormants(amount: Double) {
                for (f in tone.formants.indices) {
                    val center = tone.formants[f] *
                        (1.0 + 0.012 * sin(TAU * 0.045 * amount + formantDrift + f))
                    val q = (center / tone.bandwidths[f]).coerceIn(2.0, 24.0)
                    filters[f].update(center, q, sr)
                }
            }
            retuneFormants(note.at)
            val breathHp = Biquad().apply { highpass(1300.0, 0.7, sr) }
            val noise = WhiteNoise(rng)

            for (k in 0 until totalFrames) {
                val i = startFrame + k
                if (i >= mix.length) break
                val t = k / sr

                // 颤音：起音后渐入，避免一开口就抖
                val vibratoIn = smoothstep((t - vibratoDelay) / 0.55)
                val vibratoCents = tone.vibratoCents * vibratoScale * vibratoIn *
                    sin(TAU * vibratoRate * t + vibratoPhase)
                // 音分 → 频率比的线性近似（±40 音分误差 < 0.01 Hz）
                var hz = targetHz * (1.0 + vibratoCents * 0.000577623)
                if (t < glideSeconds) {
                    val x = smoothstep(t / glideSeconds)
                    hz = glideFrom + (hz - glideFrom) * x
                }
                phase += hz / sr
                if (phase >= 1.0) phase -= floor(phase)
                previousHz = hz

                if (k % 256 == 0) retuneFormants(note.at + t)

                val env = smoothstep(t / attack) *
                    (1.0 - smoothstep((t - noteSeconds) / release))
                if (env <= 0.0002) continue

                // 声源：声带脉冲 + 气息
                var source = table.sample(phase)
                val breath = tone.breath * breathScale * (0.35 + 0.65 * env)
                source += breathHp.process(noise.next()) * breath * 1.5
                source *= 0.9

                var out = source * 0.16
                for (f in filters.indices) {
                    // Simper SVF 的 band 输出在中心频率处有 Q 倍增益，
                    // 不除以 Q 的话 F1（Q≈10）会把人声推到比整支乐队还响。
                    val q = tone.formants[f] / tone.bandwidths[f]
                    out += filters[f].process(source) / q * tone.formantGains[f] * 1.6
                }
                // 轻微的音高同步振幅起伏：人声不是完美的正弦包络
                val shimmer = 1.0 + 0.05 * sin(TAU * vibratoRate * 0.5 * t + vibratoPhase)
                val sample = out * env * noteGain * shimmer
                mix.addWithSend(i, sample * panL, sample * panR, send)
            }
        }
    }
}

/**
 * 玻璃/晶体旋律线：没有人声时的替代主奏。
 *
 * 和声部一样是加法的，但用不谐波泛音（1 : 2.41 : 3.77 : 5.31），
 * 起音快、尾巴长，像被轻轻敲响的玻璃管，而不是"合成器 Lead"。
 */
fun addGlassLine(
    mix: StereoMix,
    sampleRate: Int,
    notes: List<VocalNote>,
    gain: Double,
    rng: Rng,
    send: Double,
    brightness: Double,
) {
    if (notes.isEmpty() || gain <= 1e-7) return
    val sr = sampleRate.toDouble()
    val ratios = doubleArrayOf(1.0, 2.41, 3.77, 5.31)
    val weights = doubleArrayOf(1.0, 0.34, 0.16, 0.08)
    for (note in notes) {
        val start = (note.at * sr).toInt()
        if (start >= mix.length) continue
        val seconds = note.seconds.coerceAtLeast(0.2)
        val total = ((seconds + 1.4) * sr).toInt()
        val pan = rng.between(-0.35, 0.35)
        val angle = (pan + 1.0) * PI / 4.0
        val phases = DoubleArray(ratios.size) { rng.nextDouble() }
        val baseHz = midiToHz(note.midi.toDouble())
        val attack = 0.05 + 0.05 * rng.nextDouble()
        val tremolo = rng.between(3.6, 5.2)
        val tremoloPhase = rng.between(0.0, TAU)
        for (k in 0 until total) {
            val i = start + k
            if (i >= mix.length) break
            val t = k / sr
            var v = 0.0
            for (p in ratios.indices) {
                phases[p] += baseHz * ratios[p] / sr
                if (phases[p] >= 1.0) phases[p] -= floor(phases[p])
                v += sin(TAU * phases[p]) * weights[p]
            }
            val body = smoothstep(t / attack) * (1.0 - smoothstep((t - seconds) / 1.2))
            val decay = kotlin.math.exp(-t / (seconds + 0.9))
            val wobble = 1.0 + 0.06 * (0.4 + 0.6 * brightness) * sin(TAU * tremolo * t + tremoloPhase)
            val sample = v * body * (0.35 + 0.65 * decay) * wobble * gain * 0.30
            mix.addWithSend(i, sample * cos(angle), sample * sin(angle), send)
        }
    }
}

/** 声带脉冲波表：按 [VocalTone.tilt] 生成 1/k^tilt 的泛音列，全局缓存。 */
private object VocalSource {
    private val cache = HashMap<Double, Wavetable>()

    fun table(tone: VocalTone): Wavetable = cache.getOrPut(tone.tilt) {
        val partials = DoubleArray(28) { k ->
            1.0 / (k + 1).toDouble().pow(tone.tilt)
        }
        Wavetable.fromPartials(partials)
    }
}
