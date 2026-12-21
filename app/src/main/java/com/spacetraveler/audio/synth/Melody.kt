// 旋律：让停靠段"像一首曲子"，而不是一片会呼吸的铺底。
//
// 关键取舍：
//   · **以调式级数写旋律**（相对当前和弦的根音），而不是只挑和弦的那 3 个音。
//     只有三音的话，20 秒一个和弦会变成"三个音反复敲"，听不出旋律；
//     级进 + 偶尔跳进才有"在走"的感觉。和弦根音每段都会变，所以旋律天然跟着和声走。
//   · **没有拍子**。音长在 1 倍上下浮动，乐句之间还有 0.7–1.6 个单位的休止；
//     相邻音之间用 60–130 ms 的滑音连起来，所以听起来是"唱"，不是"打点"。
//   · **乐句有重复与变化**：A - A' - A'' - B，重复时换末音或抬高八度，
//     这是"像音乐"最便宜也最有效的一条。
package com.spacetraveler.audio.synth

import kotlin.math.abs

/** 一个旋律音（midi 音高 + 起始时间 + 时长）。 */
data class MelodyEvent(
    val at: Double,
    val seconds: Double,
    val midi: Int,
    val gain: Double,
)

data class MelodyPlan(
    val events: List<MelodyEvent>,
    val unitSeconds: Double,
    val motif: String,
    val phrases: Int,
) {
    val span: Double get() = events.lastOrNull()?.let { it.at + it.seconds } ?: 0.0
}

/**
 * 旋律轮廓：数值是"相对当前和弦根音的调式级数"（0 = 根音，2 = 三度，4 = 五度）。
 *
 * 以和弦音为主、级进为辅：慢速下，级进比大跳更像"唱"；
 * 三度/五度落点保证再长的音也不会跟铺底打架。
 */
private val MOTIFS: List<Pair<String, IntArray>> = listOf(
    "1-0-2-1" to intArrayOf(1, 0, 2, 1),
    "2-1-0-1" to intArrayOf(2, 1, 0, 1),
    "0-1-2-4" to intArrayOf(0, 1, 2, 4),
    "2-4-2-1" to intArrayOf(2, 4, 2, 1),
    "0-2-1-2" to intArrayOf(0, 2, 1, 2),
    "4-2-1-0" to intArrayOf(4, 2, 1, 0),
    "1-0-1-2" to intArrayOf(1, 0, 1, 2),
    "0-3-2-4" to intArrayOf(0, 3, 2, 4),
)

/**
 * 生成一条慢旋律。
 *
 * @param pitchAt 给定时间点与"相对和弦根音的调式级数"，返回实际 midi 音高。
 *                由调用方决定音域与折回规则，旋律层本身不碰和声细节。
 * @param startAt 第一个音的位置（留出前奏）。
 * @param endPadding 结尾至少留多少秒给混响。
 */
fun buildMelody(
    seed: Long,
    salt: Long,
    duration: Double,
    startAt: Double,
    endPadding: Double,
    unitSeconds: Double,
    pitchAt: (time: Double, degree: Int) -> Int,
    rng: Rng,
): MelodyPlan {
    val (motifName, shape) = seededPick(seed, salt, MOTIFS)
    val events = ArrayList<MelodyEvent>(96)
    var time = startAt.coerceAtLeast(0.5)
    var phrase = 0
    var previousMidi: Int? = null

    while (time < duration - endPadding) {
        // 第四句起做变化：换轮廓或整体抬高八度
        val current: IntArray = when {
            phrase % 4 == 3 -> seededPick(seed, salt xor 0x5A5AL, MOTIFS).second
            else -> shape
        }
        val octaveLift = if (phrase > 0 && phrase % 5 == 4 && rng.chance(0.5)) 12 else 0
        var local = time
        var lastMidi: Int? = previousMidi

        for ((index, degree) in current.withIndex()) {
            var midi = pitchAt(local, degree) + octaveLift
            // 避免连续同音：同音时向上/向下找一个调式邻音，听感才"在走"
            if (lastMidi != null && midi == lastMidi) {
                val up = pitchAt(local, degree + 1) + octaveLift
                val down = pitchAt(local, degree - 1) + octaveLift
                midi = if (abs(up - midi) <= abs(down - midi)) up else down
            }
            // 音长：句末音拖长，其余接近单位时长
            val units = if (index == current.lastIndex) {
                rng.between(1.4, 2.1)
            } else {
                rng.between(0.85, 1.15)
            }
            val seconds = units * unitSeconds
            val accent = if (index == 0) 1.0 else 0.82 + 0.14 * rng.nextDouble()
            events += MelodyEvent(local, seconds, midi, accent)
            lastMidi = midi
            local += seconds
        }

        previousMidi = lastMidi
        // 乐句之间的呼吸：0.7–1.6 个单位
        time = local + rng.between(0.7, 1.6) * unitSeconds
        phrase++
    }

    return MelodyPlan(
        events = events,
        unitSeconds = unitSeconds,
        motif = motifName,
        phrases = phrase,
    )
}

/**
 * 把旋律整体移几个八度，使它落进某个音色舒服的音域。
 * 只整八度移，不改音程关系。
 */
fun fitToRange(events: List<MelodyEvent>, low: Double, high: Double, minMidi: Int = 40, maxMidi: Int = 88): List<MelodyEvent> {
    if (events.isEmpty()) return events
    val shift = octaveShiftFor(events.map { it.midi }, low, high, minMidi, maxMidi)
    return if (shift == 0) events else events.map { it.copy(midi = it.midi + shift) }
}

/** 同上，给女声用。 */
fun fitVocalToRange(
    notes: List<VocalNote>,
    low: Double,
    high: Double,
    minMidi: Int = 40,
    maxMidi: Int = 88,
): List<VocalNote> {
    if (notes.isEmpty()) return notes
    val shift = octaveShiftFor(notes.map { it.midi }, low, high, minMidi, maxMidi)
    return if (shift == 0) notes else notes.map { it.copy(midi = it.midi + shift) }
}

private fun octaveShiftFor(pitches: List<Int>, low: Double, high: Double, minMidi: Int, maxMidi: Int): Int {
    val median = pitches.sorted()[pitches.size / 2]
    var shift = 0
    var hz = midiToHz((median + shift).toDouble())
    while (hz < low && median + shift + 12 <= maxMidi) {
        shift += 12
        hz *= 2.0
    }
    while (hz > high && median + shift - 12 >= minMidi) {
        shift -= 12
        hz /= 2.0
    }
    return shift
}
