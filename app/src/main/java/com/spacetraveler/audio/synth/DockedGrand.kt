// 第二类：跃迁结束后停靠在恒星附近的背景**音乐**。
//
// 与跃迁段的分工（2026-12 用户强调过）：
//   跃迁段 = 音效，靠越来越急促的节奏重音讲"急刹"；
//   停靠段 = 音乐，**没有鼓、没有固定 BPM**，靠音色与和声讲"宏大、空灵"。
//
// seed 在这一版真正决定"底色"（以前几乎只是移个调）：
//   · 音色基调 palette：泛音结构 / 不谐波分量 / 失谐 / 气息 / 混响尺度
//   · 调式（7 种）、根音（A1–E3）、和弦外音（九度 / 挂二 / 六度）
//   · 排列法（密集 / 开放 / 四度堆叠 / 宽音域）
//   · 和声走向、每段长度、潮汐渐强的时间点
// 所以换 seed ≈ 换一件乐器 + 换一种空间，而不是同一首曲子换个调。
//
// 仍然没有节拍：所有事件都是 6–20 s 的缓慢包络，潮汐渐强的间隔带随机抖动，
// 任何两条曲线都不会同步成"拍子"。
package com.spacetraveler.audio.synth

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object DockedGrand {

    // 每个"决策维度"一个盐：换一个维度不会把其它维度重掷
    private const val DOCK_PALETTE_SALT = 0x179L
    private const val DOCK_ROOT_SALT = 0x169L
    private const val DOCK_MODE_SALT = 0x173L
    private const val DOCK_PROGRESSION_SALT = 0x15BL
    private const val DOCK_VOICING_SALT = 0x17BL
    private const val DOCK_COLOR_SALT = 0x17FL
    // 2026-12：旋律与人声素材。每个维度独立盐，且都只决定"出不出现 / 用哪种"
    private const val DOCK_MELODY_ON_SALT = 0x6C1L
    private const val DOCK_MELODY_SALT = 0x1A7L
    private const val DOCK_MELODY_UNIT_SALT = 0x4E7L
    private const val DOCK_LEAD_VOICE_SALT = 0x5F9L
    private const val DOCK_LEAD_TONE_SALT = 0x2C3L
    private const val DOCK_CHOIR_ON_SALT = 0x3D5L
    private const val DOCK_CHOIR_TONE_SALT = 0x6A1L

    private data class Mode(val name: String, val steps: IntArray)

    private val MODES = listOf(
        Mode("多利亚", intArrayOf(0, 2, 3, 5, 7, 9, 10)),
        Mode("爱奥利亚", intArrayOf(0, 2, 3, 5, 7, 8, 10)),
        Mode("利底亚", intArrayOf(0, 2, 4, 6, 7, 9, 11)),
        Mode("伊奥尼亚", intArrayOf(0, 2, 4, 5, 7, 9, 11)),
        Mode("弗里吉亚", intArrayOf(0, 1, 3, 5, 7, 8, 10)),
        Mode("混合利底亚", intArrayOf(0, 2, 4, 5, 7, 9, 10)),
        Mode("洛克里亚", intArrayOf(0, 1, 3, 5, 6, 8, 10)),
    )

    private val PROGRESSIONS = listOf(
        intArrayOf(0, 5, 3),
        intArrayOf(0, 3, 5),
        intArrayOf(0, 6, 3),
        intArrayOf(0, 5, 6, 3),
        intArrayOf(0, 4, 5),
        intArrayOf(0, 2, 5, 3),
        intArrayOf(0, 6, 5, 3),
        intArrayOf(0, 3, 6, 2),
        intArrayOf(0, 5, 1, 4),
        intArrayOf(0, 4, 3),
    )

    /** 排列法：同一个和弦怎么摊到几个八度里。 */
    private enum class Voicing(val label: String, val octaves: IntArray) {
        CLOSE("密集", intArrayOf(0, 0, 12, 12, 24, 24)),
        OPEN("开放", intArrayOf(0, 0, 12, 12, 24, 36)),
        QUARTAL("四度堆叠", intArrayOf(0, 0, 12, 12, 24, 36)),
        WIDE("宽音域", intArrayOf(-12, 0, 12, 24, 36, 48)),
    }

    /** 附加音：决定"是明亮的大九和弦，还是悬置的挂二"。 */
    private enum class Color(val label: String) {
        NONE("无附加音"),
        NINTH("加九度"),
        SUS2("挂二度"),
        SIXTH("加六度"),
    }

    fun render(seed: Long, controls: LabControls, plan: RenderPlan): StereoMix {
        val sampleRate = LAB_SAMPLE_RATE
        val sr = sampleRate.toDouble()
        val rng = Rng(seed)
        val recipe = plan.recipe
        val duration = controls.duration
        val foldSeconds = if (controls.seamlessLoop) 6.0 else 0.0
        val renderDuration = duration + foldSeconds
        val length = (renderDuration * sampleRate).toInt().coerceAtLeast(sampleRate)

        val intensity = controls.intensity
        val brightness = controls.brightness
        val texture = controls.texture
        val space = controls.space

        // ---- seed 决定的"底色" ----
        val palette = seededPick(seed, DOCK_PALETTE_SALT, Palettes.ALL)
        val table = Wavetable.of(palette)
        val rootMidi = seededInt(seed, DOCK_ROOT_SALT, 38, 48)         // D2–C3
        // 低音永远落在 sub 段（32–58 Hz）：这是"宏大"的物理基础，
        // 小音箱放不出来也没关系，tanh 产生的 2/3 次谐波会替它发声。
        val bassMidi = (rootMidi - 24).coerceIn(24, 34)
        val mode = seededPick(seed, DOCK_MODE_SALT, MODES)
        val progression = seededPick(seed, DOCK_PROGRESSION_SALT, PROGRESSIONS)
        val voicing = seededPick(seed, DOCK_VOICING_SALT, Voicing.entries)
        val color = seededPick(seed, DOCK_COLOR_SALT, Color.entries)

        val chordCount = (duration / rng.between(17.0, 26.0)).roundToInt().coerceIn(2, 6)
        val segment = duration / chordCount
        val padCutoffBase = rng.between(480.0, 1100.0) * palette.cutoffScale * (0.72 + 0.72 * brightness)
        val reverbRoom = (palette.reverbScale * (0.80 + 0.14 * space)).coerceIn(0.62, 0.98)
        val padRelease = rng.between(6.5, 10.0)
        val tideHz = rng.between(0.006, 0.014)
        val breathGain = (0.012 + 0.030 * palette.noiseMix) * (0.5 + 0.9 * texture)

        recipe["类型"] = "停靠恒星 · 宏大背景乐（无节拍）"
        recipe["音色基调"] = palette.name
        recipe["调式"] = "${noteName(rootMidi)} ${mode.name}"
        recipe["和声走向"] = progression.joinToString(" - ") { roman(mode, it) }
        recipe["排列"] = voicing.label
        recipe["附加音"] = color.label
        recipe["和弦数"] = "$chordCount（每段约 %.0f s）".format(segment)
        recipe["铺底截止"] = "%.0f Hz".format(padCutoffBase)
        recipe["混响"] = "size %.2f × %.2f".format(palette.reverbScale, reverbRoom)
        recipe["循环"] = if (controls.seamlessLoop) "无缝（尾部 %.0f s 折回开头）".format(foldSeconds) else "带淡入淡出"

        fun degreeSemitone(degree: Int): Int {
            val octave = Math.floorDiv(degree, 7)
            val index = Math.floorMod(degree, 7)
            return mode.steps[index] + 12 * octave
        }

        /** 和弦音：三度/挂二 + 五度，再按排列法摊开、按附加音加色。 */
        fun chordNotes(degree: Int): List<Int> {
            val degrees = ArrayList<Int>(6)
            if (voicing == Voicing.QUARTAL) {
                // 四度堆叠：没有三度，听感更"空"
                degrees += 0
                degrees += 3
                degrees += 6
                degrees += 9
            } else {
                degrees += 0
                degrees += if (color == Color.SUS2) 1 else 2
                degrees += 4
                if (color == Color.NINTH) degrees += 8
                if (color == Color.SIXTH) degrees += 5
            }
            val notes = ArrayList<Int>(degrees.size)
            for ((index, d) in degrees.withIndex()) {
                val octave = voicing.octaves[index % voicing.octaves.size]
                notes += rootMidi + degreeSemitone(degree + d) + octave
            }
            val filtered = notes.filter { it in 26..104 }.distinct().sorted()
            if (filtered.isEmpty()) return listOf(rootMidi)
            // 宏大空灵需要"顶上一层"：密集排列时很容易整串都压在 60–250 Hz，
            // 补一个八度/十二度之上的音，才不至于闷成一团低频。
            if (filtered.none { it >= rootMidi + 24 }) {
                val lift = (rootMidi + 24).coerceAtMost(100)
                return (filtered + lift).distinct().sorted()
            }
            return filtered
        }

        val mix = StereoMix(length)

        // ---- 1. 次低音与恒星的"呼吸" ----
        // 只负责"体量"，不负责节拍：两条极慢的正弦交叉，周期 70–160 s。
        val bassA = Phase(midiToHz(bassMidi.toDouble()), sr)
        val bassB = Phase(midiToHz(bassMidi.toDouble()) * (1.0 + palette.detuneCents / 4000.0), sr)
        val bassFifth = Phase(midiToHz((bassMidi + 7).toDouble()), sr)
        val bassOctave = Phase(midiToHz(bassMidi.toDouble()) * 2.0, sr)
        val tidePhase = rng.between(0.0, TAU)
        val tidePhase2 = rng.between(0.0, TAU)
        val bassGain = (0.62 + 0.50 * intensity) * (0.85 + 0.15 * palette.bassDrive)
        val fifthWeight = if (palette.name == "极简穹顶" || palette.name == "冰晶玻璃") 0.05 else 0.12
        for (i in 0 until length) {
            val t = i / sr
            val tide = 0.76 + 0.16 * sin(TAU * tideHz * t + tidePhase) +
                0.08 * sin(TAU * tideHz * 1.73 * t + tidePhase2)
            val v = sin(TAU * bassA.next()) * 0.62 +
                sin(TAU * bassB.next()) * 0.34 +
                sin(TAU * bassFifth.next()) * fifthWeight +
                sin(TAU * bassOctave.next()) * 0.22
            val sample = kotlin.math.tanh(v * palette.bassDrive) * 0.32 * tide * bassGain
            mix.addMono(i, sample)
        }

        // ---- 2. 铺底和弦：wavetable 声部，每段缓慢交叠 ----
        for (ci in 0 until chordCount) {
            val degree = progression[ci % progression.size]
            val notes = chordNotes(degree)
            val start = (ci * segment - (if (ci == 0) 0.0 else 4.5)).coerceAtLeast(0.0)
            val end = if (ci == chordCount - 1) {
                renderDuration
            } else {
                min(renderDuration, (ci + 1) * segment + padRelease)
            }
            if (end <= start + 0.5) continue
            val attack = rng.between(3.0, 8.0) * (0.65 + 0.75 * palette.attackBias)
            val gain = rng.between(0.82, 1.05) * (0.36 + 0.34 * intensity)
            addPad(
                mix = mix,
                sr = sr,
                sampleRate = sampleRate,
                startSeconds = start,
                endSeconds = end,
                notes = notes,
                palette = palette,
                table = table,
                attackSeconds = attack,
                releaseSeconds = padRelease,
                cutoffBase = padCutoffBase * rng.between(0.9, 1.12),
                gain = gain,
                breathGain = breathGain,
                rng = rng,
                send = 0.48,
            )
        }

        // ---- 3. 高八度光晕：恒星的光，不构成旋律 ----
        val shimmerLevel = palette.shimmerLevel * (0.35 + 0.75 * brightness)
        val shimmerNotes = buildList {
            add(rootMidi + 36)
            add(rootMidi + 43)
            if (rng.chance(0.6)) add(rootMidi + 48)
        }.filter { it <= 100 }
        for ((index, midi) in shimmerNotes.withIndex()) {
            val baseHz = midiToHz(midi.toDouble())
            val phaseA = Phase(baseHz, sr)
            val phaseB = Phase(baseHz * (1.0 + 0.0006 * (index + 1)), sr)
            // 两个互质的极慢速率：不会合成出可数的"拍子"
            val rateA = rng.between(0.019, 0.047)
            val rateB = rateA * rng.between(1.31, 1.67)
            val offsetA = rng.between(0.0, TAU)
            val offsetB = rng.between(0.0, TAU)
            val gain = (0.032 + 0.055 * shimmerLevel) * (0.5 + 0.7 * (1.0 - intensity * 0.4))
            val pan = -0.55 + 1.1 * index / (shimmerNotes.size - 1.0).coerceAtLeast(1.0)
            val angle = (pan + 1.0) * PI / 4.0
            for (i in 0 until length) {
                val t = i / sr
                val tremolo = 0.5 + 0.3 * sin(TAU * rateA * t + offsetA) + 0.2 * sin(TAU * rateB * t + offsetB)
                val v = (sin(TAU * phaseA.next()) + sin(TAU * phaseB.next())) * 0.5 * tremolo * gain
                mix.addWithSend(i, v * cos(angle), v * sin(angle), 0.78)
            }
        }

        // ---- 3.5 旋律与女声：让它是"一首曲子"，而不是一片会呼吸的铺底 ----
        // 素材不是必然出现：旋律 ~92%，其中主奏 62% 用女声、38% 用玻璃；
        // 合唱铺底 ~55%。所以不同 seed 会听到"有人唱 / 只有乐器 / 两者都有"。
        val melodyOn = seededInt(seed, DOCK_MELODY_ON_SALT, 0, 99) < 92
        val vocalLead = melodyOn && seededInt(seed, DOCK_LEAD_VOICE_SALT, 0, 99) < 62
        val choirOn = seededInt(seed, DOCK_CHOIR_ON_SALT, 0, 99) < 55
        val leadTone = seededPick(seed, DOCK_LEAD_TONE_SALT, VocalTones.ALL)
        val choirTone = seededPick(seed, DOCK_CHOIR_TONE_SALT, VocalTones.ALL)

        // 旋律音域：比铺底高一个八度左右，才不会被低频吃掉
        val melodyRegister = (rootMidi + 12)..(rootMidi + 30)
        val melodyUnit = 1.15 + 0.75 * (seededInt(seed, DOCK_MELODY_UNIT_SALT, 0, 100) / 100.0)

        /** 相对当前和弦根音的调式级数 → 实际音高，并折回旋律音域。 */
        fun melodyPitch(t: Double, degree: Int): Int {
            val ci = (t / segment).toInt().coerceIn(0, chordCount - 1)
            val chordDegree = progression[ci % progression.size]
            var midi = rootMidi + 12 + degreeSemitone(chordDegree + degree)
            while (midi > melodyRegister.last) midi -= 12
            while (midi < melodyRegister.first) midi += 12
            return midi
        }

        val melody = if (melodyOn) {
            buildMelody(
                seed = seed,
                salt = DOCK_MELODY_SALT,
                duration = duration,
                startAt = rng.between(2.5, 7.0),
                endPadding = 4.5,
                unitSeconds = melodyUnit,
                pitchAt = ::melodyPitch,
                rng = rng,
            )
        } else {
            null
        }

        var vocalDescription = "无"
        if (melody != null) {
            val leadGain = (0.085 + 0.075 * intensity) * (0.7 + 0.4 * palette.shimmerLevel)
            if (vocalLead) {
                val voiceNotes = fitVocalToRange(
                    melody.events.map { VocalNote(it.at, it.seconds, it.midi, it.gain) },
                    low = leadTone.f0Low,
                    high = leadTone.f0High,
                )
                addVocalLine(
                    mix = mix,
                    sampleRate = sampleRate,
                    notes = voiceNotes,
                    tone = leadTone,
                    voices = if (leadTone.ensemble) 2 else 1,
                    gain = leadGain,
                    rng = rng,
                    send = 0.52,
                    breathScale = 0.85 + 0.3 * texture,
                    vibratoScale = 0.85 + 0.3 * space,
                )
                vocalDescription = "${leadTone.name} · 主旋律（${melody.phrases} 句 ${melody.motif}）"
            } else {
                addGlassLine(
                    mix = mix,
                    sampleRate = sampleRate,
                    notes = melody.events.map { VocalNote(it.at, it.seconds, it.midi, it.gain) },
                    gain = leadGain * 1.05,
                    rng = rng,
                    send = 0.68,
                    brightness = brightness,
                )
                vocalDescription = "无（主旋律交给玻璃音色 · ${melody.phrases} 句 ${melody.motif}）"
            }
        }

        if (choirOn) {
            // 合唱：每个和弦一段长音，多个声部慢慢交叠；不给旋律，只给"人"
            val choirEvents = ArrayList<VocalNote>(chordCount * 4)
            for (ci in 0 until chordCount) {
                if (ci * segment > duration - 3.0) break
                val degree = progression[ci % progression.size]
                val notes = chordNotes(degree).map { it + 12 }
                    .filter { it in 50..86 }
                    .distinct()
                    .take(4)
                val at = (ci * segment + 1.5)
                val seconds = (segment * 0.95).coerceAtMost(duration - at - 1.0)
                if (seconds < 4.0) continue
                val fitted = fitVocalToRange(
                    notes.map { VocalNote(at, seconds, it, 0.9) },
                    low = choirTone.f0Low,
                    high = choirTone.f0High,
                    minMidi = 40,
                    maxMidi = 79,
                )
                choirEvents += fitted
            }
            if (choirEvents.isNotEmpty()) {
                addVocalLine(
                    mix = mix,
                    sampleRate = sampleRate,
                    notes = choirEvents,
                    tone = choirTone,
                    voices = 2,
                    gain = (0.042 + 0.030 * intensity) * (0.7 + 0.5 * (1.0 - palette.detuneCents / 20.0)),
                    rng = rng,
                    send = 0.88,
                    breathScale = 1.15,
                    vibratoScale = 0.7,
                    panSpread = 0.9,
                )
                vocalDescription += if (vocalDescription == "无") {
                    "合唱铺底：${choirTone.name}"
                } else {
                    "；合唱铺底：${choirTone.name}"
                }
            }
        }
        recipe["人声"] = vocalDescription
        recipe["旋律"] = if (melody == null) {
            "无（本 seed 是纯氛围铺底）"
        } else {
            "${melody.motif} · ${melody.phrases} 句 · 单位 %.2f s".format(melody.unitSeconds)
        }

        // ---- 4. 星风空气声：只"呼吸"，不"打拍子" ----
        // 用带限白噪声而不是粉噪：粉噪的能量都在 200 Hz 以下，
        // 高通过后只剩一点点，铺底会显得"闷"，也就谈不上空灵。
        val airL = WhiteNoise(rng)
        val airR = WhiteNoise(rng)
        val airLFilter = Svf()
        val airRFilter = Svf()
        val airPhaseA = rng.between(0.0, TAU)
        val airPhaseB = rng.between(0.0, TAU)
        val airRateA = rng.between(0.011, 0.023)
        val airRateB = airRateA * rng.between(1.41, 1.89)
        // 3.6× 是实测出来的：白噪过 2.6 kHz 高通 + ~6 kHz 低通后，能量只剩不到三成，
        // 若按"看着差不多"的增益写，high 段只有 0.3%，听感上是闷的。
        val airGain = 3.6 * (0.075 + 0.135 * palette.airLevel) * (0.40 + 0.85 * texture)
        val airHighpassL = Biquad().apply { highpass(2600.0, 0.7, sr) }
        val airHighpassR = Biquad().apply { highpass(2600.0, 0.7, sr) }
        for (i in 0 until length) {
            val t = i / sr
            if (i % 64 == 0) {
                val breath = 0.5 + 0.3 * sin(TAU * airRateA * t + airPhaseA) +
                    0.2 * sin(TAU * airRateB * t + airPhaseB)
                val cutoff = (5200.0 + 4200.0 * palette.airLevel) * (0.7 + 0.55 * breath)
                airLFilter.update(cutoff, 0.8, sr)
                airRFilter.update(cutoff * 1.09, 0.8, sr)
            }
            val breath = 0.55 + 0.45 * sin(TAU * airRateB * t + airPhaseB)
            val l = airLFilter.process(airHighpassL.process(airL.next()))
            val r = airRFilter.process(airHighpassR.process(airR.next()))
            mix.add(i, l * airGain * breath, r * airGain * breath)
        }

        // ---- 5. 星尘：稀疏的高频"闪"，给空灵一点光，而不是一条持续的哨音 ----
        var glintAt = rng.between(4.0, 12.0)
        var glintCount = 0
        while (glintAt < duration - 1.0) {
            addGlint(
                mix = mix,
                sr = sr,
                sampleRate = sampleRate,
                at = glintAt,
                seconds = rng.between(1.0, 2.2),
                baseHz = rng.between(2100.0, 4300.0),
                gain = rng.between(0.010, 0.026) * (0.45 + 0.85 * brightness) * palette.shimmerLevel,
                pan = rng.between(-0.9, 0.9),
                rng = rng,
                send = 0.95,
            )
            glintCount++
            glintAt += rng.between(9.0, 21.0)
        }

        // ---- 6. 潮汐渐强：不规则的间隔，靠抖动避免"有节奏" ----
        var swellAt = rng.between(7.0, 15.0)
        var swellCount = 0
        while (swellAt < duration - 10.0) {
            val degree = progression[(swellAt / segment).toInt().coerceIn(0, chordCount - 1) % progression.size]
            val notes = chordNotes(degree).map { it + 12 }.filter { it <= 100 }
            addSwell(
                mix = mix,
                sr = sr,
                sampleRate = sampleRate,
                startSeconds = swellAt,
                lengthSeconds = rng.between(11.0, 20.0),
                notes = notes,
                palette = palette,
                table = table,
                cutoff = rng.between(760.0, 1700.0) * palette.cutoffScale * (0.7 + 0.6 * brightness),
                gain = 0.062 * (0.5 + 0.7 * intensity),
                rng = rng,
                send = 0.72,
            )
            swellCount++
            // 间隔 17–38 s，且每次都重新抖动：不会形成可数的周期
            swellAt += rng.between(17.0, 38.0)
        }

        mix.mixReverb(
            sampleRate = sampleRate,
            wet = 0.30 + 0.34 * space + 0.06 * palette.reverbScale,
            roomSize = reverbRoom,
            damping = 0.30,
            width = 0.96,
            preDelay = 0.036,
        )

        // 母带必须在折尾**之前**做：
        // 压缩包络、去直流的滤波器都是"有状态"的，若先折后母带，
        // 缓冲区开头与结尾的增益/滤波状态不同，接缝仍会留下阶跃。
        Master.finish(
            mix = mix,
            sampleRate = sampleRate,
            targetPeakDbfs = -2.5,
            fadeInSeconds = if (controls.seamlessLoop) 0.0 else 5.0,
            fadeOutSeconds = if (controls.seamlessLoop) 0.0 else 6.5,
            drive = 0.85 + 0.3 * intensity,
            compression = true,
            width = 0.9 + 0.3 * space,
            compressionThresholdDb = -19.0,
            compressionRatio = 1.35,
            monoBelowHz = 120.0,
            limiter = true,
        )

        val finalMix = if (controls.seamlessLoop) {
            // 等功率交叉淡化会让峰值最多抬 3 dB，折完再按同一目标电平收一次；
            // 归一化是整体乘一个标量，不会破坏接缝处的连续性。
            foldTail(mix, (duration * sampleRate).toInt()).also { Master.normalize(it, -2.5) }
        } else {
            mix
        }

        recipe["潮汐渐强"] = "$swellCount 次（间隔 17–38 s 随机）"
        recipe["星尘闪点"] = "$glintCount 次（高频微光，非持续哨音）"
        recipe["光晕层"] = shimmerNotes.joinToString("、") { noteName(it) }
        plan.grooveStartSeconds = 0.0
        plan.grooveEndSeconds = 0.0
        return finalMix
    }

    // -----------------------------------------------------------------------

    /**
     * 一段铺底和弦。
     *
     * 声部 = 两条失谐的 wavetable + （可选）几条不谐波正弦。
     * 这里的"音色"完全来自 [Palette]，所以同样的和弦、同样的音高，
     * 换个 seed 就是另一件乐器在响。
     */
    private fun addPad(
        mix: StereoMix,
        sr: Double,
        sampleRate: Int,
        startSeconds: Double,
        endSeconds: Double,
        notes: List<Int>,
        palette: Palette,
        table: Wavetable,
        attackSeconds: Double,
        releaseSeconds: Double,
        cutoffBase: Double,
        gain: Double,
        breathGain: Double,
        rng: Rng,
        send: Double,
    ) {
        if (notes.isEmpty()) return
        val start = (startSeconds * sr).toInt().coerceIn(0, mix.length)
        val end = (endSeconds * sr).toInt().coerceIn(0, mix.length)
        if (end <= start + 8) return
        val totalSeconds = (end - start) / sr
        val releaseStart = (totalSeconds - releaseSeconds).coerceAtLeast(attackSeconds + 0.5)
        val detune = centsRatio(palette.detuneCents)

        class Voice(val midi: Int, val pan: Double, val gain: Double) {
            var phaseA: Double = 0.0
            var phaseB: Double = 0.0
            var lfo: Double = 0.0
            val inharmonic = DoubleArray(palette.inharmonicRatios.size)
        }

        val voices = notes.mapIndexed { index, midi ->
            Voice(
                midi = midi,
                pan = if (notes.size == 1) 0.0 else -0.72 + 1.44 * index / (notes.size - 1.0),
                // 越高的音越轻，避免铺底"头重脚轻"
                gain = 1.0 / (1.0 + (midi - notes.first()) * 0.022),
            ).also {
                it.phaseA = rng.nextDouble()
                it.phaseB = rng.nextDouble()
                it.lfo = rng.between(0.0, TAU)
                for (k in it.inharmonic.indices) it.inharmonic[k] = rng.nextDouble()
            }
        }

        val filterL = Svf()
        val filterR = Svf()
        val chorusL = Chorus(sampleRate, delayMs = 21.0, depthMs = 5.0, rateHz = 0.11)
        val chorusR = Chorus(sampleRate, delayMs = 27.0, depthMs = 6.0, rateHz = 0.09)
        val lfoRate = rng.between(0.012, 0.030)
        val lfoPhase = rng.between(0.0, TAU)
        val voiceScale = 1.0 / kotlin.math.sqrt(notes.size.toDouble())
        val breathL = if (breathGain > 0.0) PinkNoise(rng) else null
        val breathR = if (breathGain > 0.0) PinkNoise(rng) else null
        val breathLp = Svf()
        val breathRp = Svf()
        val breathHpL = Biquad().apply { highpass(320.0, 0.7, sr) }
        val breathHpR = Biquad().apply { highpass(320.0, 0.7, sr) }

        for (i in start until end) {
            val t = i / sr
            val local = t - startSeconds
            val rise = smoothstep(local / attackSeconds.coerceAtLeast(0.1))
            val fall = 1.0 - smoothstep((local - releaseStart) / releaseSeconds.coerceAtLeast(0.2))
            val envelope = rise * fall
            if (envelope <= 0.0002) continue

            if (i % 48 == 0) {
                val cutoff = cutoffBase * (1.0 + 0.22 * sin(TAU * lfoRate * t + lfoPhase))
                filterL.update(cutoff, 0.8, sr)
                filterR.update(cutoff * 1.05, 0.8, sr)
                breathLp.update(cutoff * 0.8, 1.1, sr)
                breathRp.update(cutoff * 0.9, 1.1, sr)
            }

            var l = 0.0
            var r = 0.0
            for (voice in voices) {
                val baseHz = midiToHz(voice.midi.toDouble())
                val drift = 1.0 + 0.0013 * sin(TAU * 0.037 * t + voice.lfo)
                val hzA = baseHz * drift
                val hzB = baseHz * detune * drift
                voice.phaseA += hzA / sr
                voice.phaseB += hzB / sr
                if (voice.phaseA >= 1.0) voice.phaseA -= 1.0
                if (voice.phaseB >= 1.0) voice.phaseB -= 1.0
                var sample = (table.sample(voice.phaseA) * 0.58 + table.sample(voice.phaseB) * 0.42) * voice.gain
                // 不谐波分量：让"共鸣金属"这种底色真的不像乐器
                for (k in palette.inharmonicRatios.indices) {
                    val ratio = palette.inharmonicRatios[k]
                    voice.inharmonic[k] += baseHz * ratio / sr
                    if (voice.inharmonic[k] >= 1.0) voice.inharmonic[k] -= 1.0
                    sample += sin(TAU * voice.inharmonic[k]) * palette.inharmonicGains[k] * voice.gain
                }
                val angle = (voice.pan + 1.0) * PI / 4.0
                l += sample * cos(angle)
                r += sample * sin(angle)
            }

            filterL.process(l * voiceScale)
            filterR.process(r * voiceScale)
            var outL = (filterL.low * 0.88 + chorusL.process(filterL.low) * 0.30) * gain
            var outR = (filterR.low * 0.88 + chorusR.process(filterR.low) * 0.30) * gain
            if (breathL != null && breathR != null) {
                val bL = breathLp.process(breathHpL.process(breathL.next()))
                val bR = breathRp.process(breathHpR.process(breathR.next()))
                outL += bL * breathGain
                outR += bR * breathGain
            }
            mix.addWithSend(i, outL * envelope, outR * envelope, send)
        }
    }

    /**
     * 星尘闪点：几百毫秒到两秒的高频微光。
     *
     * 用"会衰减的三个不谐波正弦"而不是持续的窄带正弦，
     * 是为了让耳朵把它听成"远远闪了一下"，而不是耳鸣式的哨音。
     */
    private fun addGlint(
        mix: StereoMix,
        sr: Double,
        sampleRate: Int,
        at: Double,
        seconds: Double,
        baseHz: Double,
        gain: Double,
        pan: Double,
        rng: Rng,
        send: Double,
    ) {
        val start = (at * sr).toInt()
        val total = (seconds * sr).toInt()
        if (start >= mix.length || total < 32 || gain <= 1e-7) return
        val ratios = doubleArrayOf(1.0, 2.41, 3.77)
        val weights = doubleArrayOf(1.0, 0.42, 0.18)
        val phases = DoubleArray(ratios.size) { rng.nextDouble() }
        val angle = (pan.coerceIn(-1.0, 1.0) + 1.0) * PI / 4.0
        val gl = cos(angle)
        val gr = sin(angle)
        val attack = 0.006
        for (k in 0 until total) {
            val i = start + k
            if (i >= mix.length) break
            val t = k / sr
            var v = 0.0
            for (p in ratios.indices) {
                val drift = 1.0 - 0.004 * (t / seconds)
                phases[p] += baseHz * ratios[p] * drift / sr
                if (phases[p] >= 1.0) phases[p] -= 1.0
                v += sin(TAU * phases[p]) * weights[p]
            }
            val env = smoothstep(t / attack) * exp(-t / (seconds * 0.34))
            val sample = v * env * gain * 0.4
            mix.addWithSend(i, sample * gl, sample * gr, send)
        }
    }

    /** 潮汐渐强：缓慢起、缓慢落，没有起音瞬态，所以听起来不是"一次击打"。 */
    private fun addSwell(
        mix: StereoMix,
        sr: Double,
        sampleRate: Int,
        startSeconds: Double,
        lengthSeconds: Double,
        notes: List<Int>,
        palette: Palette,
        table: Wavetable,
        cutoff: Double,
        gain: Double,
        rng: Rng,
        send: Double,
    ) {
        if (notes.isEmpty()) return
        val start = (startSeconds * sr).toInt().coerceIn(0, mix.length)
        val end = ((startSeconds + lengthSeconds) * sr).toInt().coerceIn(0, mix.length)
        if (end <= start + 8) return

        val totalSeconds = (end - start) / sr
        val attack = totalSeconds * 0.42
        val release = totalSeconds * 0.52
        val detune = centsRatio(palette.detuneCents * 0.7)

        class Voice(val hz: Double, val pan: Double) {
            var phaseA: Double = 0.0
            var phaseB: Double = 0.0
            var lfo: Double = 0.0
        }

        val voices = notes.mapIndexed { index, midi ->
            Voice(
                hz = midiToHz(midi.toDouble()),
                pan = if (notes.size == 1) 0.0 else -0.62 + 1.24 * index / (notes.size - 1.0),
            ).also {
                it.phaseA = rng.nextDouble()
                it.phaseB = rng.nextDouble()
                it.lfo = rng.between(0.0, TAU)
            }
        }

        val filterL = Svf()
        val filterR = Svf()
        val tremoloPhase = rng.between(0.0, TAU)
        val tremoloPhase2 = rng.between(0.0, TAU)
        val voiceScale = 1.0 / kotlin.math.sqrt(notes.size.toDouble())

        for (i in start until end) {
            val local = (i - start) / sr
            val rise = smoothstep(local / attack.coerceAtLeast(0.1))
            val fall = 1.0 - smoothstep((local - (totalSeconds - release)) / release.coerceAtLeast(0.1))
            val envelope = rise * fall
            if (envelope <= 0.0002) continue

            if (i % 48 == 0) {
                val t = i / sr
                val modulation = 1.0 + 0.14 * sin(TAU * 0.031 * t + tremoloPhase) +
                    0.08 * sin(TAU * 0.047 * t + tremoloPhase2)
                filterL.update(cutoff * modulation, 0.9, sr)
                filterR.update(cutoff * modulation * 1.06, 0.9, sr)
            }

            var l = 0.0
            var r = 0.0
            for (voice in voices) {
                val drift = 1.0 + 0.0011 * sin(TAU * 0.029 * (i / sr) + voice.lfo)
                voice.phaseA += voice.hz * drift / sr
                voice.phaseB += voice.hz * detune * drift / sr
                if (voice.phaseA >= 1.0) voice.phaseA -= 1.0
                if (voice.phaseB >= 1.0) voice.phaseB -= 1.0
                val sample = table.sample(voice.phaseA) * 0.6 + table.sample(voice.phaseB) * 0.4
                val angle = (voice.pan + 1.0) * PI / 4.0
                l += sample * cos(angle)
                r += sample * sin(angle)
            }
            filterL.process(l * voiceScale)
            filterR.process(r * voiceScale)
            mix.addWithSend(
                i,
                filterL.low * envelope * gain,
                filterR.low * envelope * gain,
                send,
            )
        }
    }

    /**
     * 把多渲染出来的尾部"折"回开头，得到一个能无缝循环的缓冲区。
     *
     * 关键是**等功率交叉淡化**，不是直接相加：
     *   head[k] = 原头部 × fadeIn + 尾部接续 × fadeOut
     * 这样 k=0 处完全等于尾部的第一个样本（即 duration 时刻的"下一拍"），
     * 循环接缝 x[末尾] → x[0] 就是信号自身的自然延续，不会出现爆音。
     */
    private fun foldTail(source: StereoMix, frames: Int): StereoMix {
        val out = StereoMix(frames)
        for (i in 0 until frames) {
            out.left[i] = source.left[i]
            out.right[i] = source.right[i]
        }
        val foldFrames = (source.length - frames).coerceAtMost(frames)
        if (foldFrames > 1) {
            val span = (foldFrames - 1).toDouble()
            for (k in 0 until foldFrames) {
                val x = k / span
                val fadeIn = sin(x * PI / 2.0)
                val fadeOut = cos(x * PI / 2.0)
                out.left[k] = source.left[k] * fadeIn + source.left[frames + k] * fadeOut
                out.right[k] = source.right[k] * fadeIn + source.right[frames + k] * fadeOut
            }
        }
        return out
    }

    private fun roman(mode: Mode, degree: Int): String {
        val numerals = arrayOf("I", "II", "III", "IV", "V", "VI", "VII")
        val root = mode.steps[Math.floorMod(degree, 7)]
        val third = mode.steps[Math.floorMod(degree + 2, 7)] +
            (if (Math.floorMod(degree + 2, 7) < Math.floorMod(degree, 7)) 12 else 0)
        val major = third - root >= 4
        val base = numerals[Math.floorMod(degree, 7)]
        return if (major) base else base.lowercase()
    }
}
