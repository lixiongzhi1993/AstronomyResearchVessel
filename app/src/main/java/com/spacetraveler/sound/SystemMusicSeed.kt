package com.spacetraveler.sound

/**
 * **星系背景音乐的 seed 换算**（需求 2026-12-09 第 9 条）。
 *
 * 需求原文：「音频根据不同天体的 seed 换算成背景音乐生成 seed」。
 * 这里刻意**不直接用** `StarSystem.seed`：同一颗星在别的曲子里还要用
 * （程序化星系、星图、行星地表都以它为种子），直接复用会让"换一段音乐生成器"
 * 连带改变其它下游的结果。做法是取一次**带域盐的哈希**：
 *
 * ```
 * musicSeed(systemId) = fnv1a64(systemId) xor 0x4D5553494353454D   // "MUSICSE" 的 ASCII
 * ```
 *
 * ## 为什么用 id 而不是坐标
 *
 * 同一个星系在多次进入（换船、重开 app、调试传送）时必须得到**同一首曲子**，
 * 所以输入必须是稳定的字符串 id，不能是浮点坐标（跨帧抖动会让曲子每次都换）。
 *
 * ## 为什么不用 `String.hashCode()`
 *
 * 它只有 32 位、实现虽固定但故意留了平台差异的余地；FNV-1a 64 是自写常量，
 * 换 JDK 版本不会变，且 [SystemMusicSeed.MUSIC_SEED_SALT] 保证与其它用途的哈希不撞。
 *
 * 下游 `seededPick(seed, salt, items)`（`audio/synth/Dsp.kt`）自己会做 SplitMix 混淆，
 * 所以这里不再额外打散一次 —— 少一层，结果更好复现。
 */
object SystemMusicSeed {

    /**
     * 域盐：把"背景音乐 seed"与其它用途（行星地表、星图布局）的哈希分开。
     * 取值是 ASCII "MUSICSE" 大端，纯属方便人眼识别，没有数学含义。
     */
    const val MUSIC_SEED_SALT: Long = 0x4D5553494353454D

    /** FNV-1a 64 的偏移基数（官方常量，不许改，改了所有既有星系的曲子都会换）。 */
    private const val FNV_OFFSET_BASIS: Long = -0x340d631b7bdddcdbL // 0xCBF29CE484222325

    /** FNV-1a 64 的质数乘子（同上，官方常量）。 */
    private const val FNV_PRIME: Long = 0x100000001b3L

    /**
     * 把一个星系 id 换算成背景音乐 seed。
     *
     * @param systemId `StarSystem.id`（稳定字符串，形如 `"sys-4821"`）
     * @return 64 位 seed；同 id 恒等，不同 id 实际不会撞（2^64 空间）
     */
    fun ofSystem(systemId: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (char in systemId) {
            hash = hash xor char.code.toLong()
            hash *= FNV_PRIME
        }
        return hash xor MUSIC_SEED_SALT
    }
}
