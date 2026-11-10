package com.spacetraveler.predev.audio.arrival

/**
 * 行星系中央天体的"听觉人格"。
 *
 * ## 为什么用参数而不是一个 WAV 文件
 *
 * 玩家跃迁到的中央天体是由生成器决定的（类型、质量、颜色都在变）。
 * 音频必须能跟着类型走：同一个渲染器 + 不同参数 = 同一套"语言"下的不同天体。
 *
 * ## 参数的音乐含义
 *
 * | 参数 | 听感 |
 * | --- | --- |
 * | [fundamentalHz] | 越低越"巨大"；30 Hz 已经接近胸口震动 |
 * | [harmonicRatio] | 2.0 = 八度（明亮、和谐）；1.06 = 小二度（不安、危险） |
 * | [brightness] | 噪声与高频泛音的多少；高 = 刺目、狂暴 |
 * | [impactStrength] | 抵达瞬间的 sub drop 与撞击；高 = 压迫 |
 * | [pulseRateHz] | 规律脉冲；用于"机械 / 辐射"类天体 |
 * | [swellSeconds] | 从接近到抵达的蓄势长度；越长越庄重 |
 * | [reverbDecaySeconds] | 空间感；越长越空旷、越"大" |
 */
data class CentralBodyProfile(
    /** 命令行 id（小写短横线）。 */
    val id: String,
    /** 中文名，用于报告与日志。 */
    val displayName: String,
    /** 基础频率（Hz）。 */
    val fundamentalHz: Double,
    /** 第二层谐波的频率比：2.0 和谐、1.5 空五度、1.06 小二度（紧张）。 */
    val harmonicRatio: Double,
    /** 亮度 0–1：噪声扫频与高频泛音的量。 */
    val brightness: Double,
    /** 撞击强度 0–1：sub drop 深度、噪声撞击量、饱和量。 */
    val impactStrength: Double,
    /** 脉冲频率（Hz）；0 = 无脉冲。 */
    val pulseRateHz: Double,
    /** 抵达前的蓄势时长（秒）。 */
    val swellSeconds: Double,
    /** 整段时长（秒）；建议 8–16，短于 6 玩家还没"进入状态"就结束了。 */
    val durationSeconds: Double,
    /** 混响 RT60（秒）。 */
    val reverbDecaySeconds: Double,
    /** 一句话的创作意图（写进报告，提醒后来者"为什么是这个音"）。 */
    val intent: String,
) {
    init {
        require(fundamentalHz in 15.0..2_000.0) { "基频不合理：$fundamentalHz" }
        require(harmonicRatio in 1.0..4.0) { "谐波比不合理：$harmonicRatio" }
        require(brightness in 0.0..1.0) { "brightness 必须在 0–1" }
        require(impactStrength in 0.0..1.0) { "impactStrength 必须在 0–1" }
        require(durationSeconds in 4.0..40.0) { "时长超出合理范围：$durationSeconds" }
    }

    companion object {
        /**
         * 类太阳主序星：温暖、辽阔、可依靠。
         *
         * 用八度叠置（2.0）与中低亮度：像"远方的日出"，不是"爆炸"。
         */
        val MAIN_SEQUENCE = CentralBodyProfile(
            id = "main-sequence",
            displayName = "主序星（类太阳）",
            fundamentalHz = 55.0,
            harmonicRatio = 2.0,
            brightness = 0.32,
            impactStrength = 0.55,
            pulseRateHz = 0.0,
            swellSeconds = 3.6,
            durationSeconds = 12.0,
            reverbDecaySeconds = 3.4,
            intent = "温暖、辽阔：跃迁出来看到的第一颗恒星应该让人想靠近",
        )

        /** 红巨星：巨物、缓慢、压迫。极低基频 + 慢颤音，撞击很沉但不刺。 */
        val RED_GIANT = CentralBodyProfile(
            id = "red-giant",
            displayName = "红巨星",
            fundamentalHz = 36.5,
            harmonicRatio = 1.335,
            brightness = 0.20,
            impactStrength = 0.5,
            pulseRateHz = 0.0,
            swellSeconds = 5.2,
            durationSeconds = 14.0,
            reverbDecaySeconds = 4.6,
            intent = "体积带来的压迫：低到接近听不见的基频 + 缓慢起伏",
        )

        /** 蓝巨星：刺目、强劲。高亮度、八度 + 五度叠置，撞击最亮。 */
        val BLUE_GIANT = CentralBodyProfile(
            id = "blue-giant",
            displayName = "蓝巨星",
            fundamentalHz = 73.4,
            harmonicRatio = 1.5,
            brightness = 0.78,
            impactStrength = 0.9,
            pulseRateHz = 0.0,
            swellSeconds = 3.0,
            durationSeconds = 11.0,
            reverbDecaySeconds = 3.0,
            intent = "恒星风扑面：高频能量必须明显，玩家应该想背过身",
        )

        /** 中子星：冷酷、机械、不安。脉冲 + 不和谐音程 + 极高亮度。 */
        val NEUTRON_STAR = CentralBodyProfile(
            id = "neutron-star",
            displayName = "中子星",
            fundamentalHz = 110.0,
            harmonicRatio = 1.414,
            brightness = 0.92,
            impactStrength = 0.72,
            pulseRateHz = 7.5,
            swellSeconds = 2.4,
            durationSeconds = 10.0,
            reverbDecaySeconds = 2.2,
            intent = "精确到令人不安：脉冲像仪表在计数，不协和音程提示这里不适合久留",
        )

        /** 黑洞：深渊、失重、不可抗拒。极低 + 极不协和 + 几乎无高频。 */
        val BLACK_HOLE = CentralBodyProfile(
            id = "black-hole",
            displayName = "黑洞",
            fundamentalHz = 27.5,
            harmonicRatio = 1.06,
            brightness = 0.10,
            impactStrength = 1.0,
            pulseRateHz = 0.35,
            swellSeconds = 6.5,
            durationSeconds = 16.0,
            reverbDecaySeconds = 6.0,
            intent = "没有可辨认的音高：频率太低、音程太近，听起来像压力而不是声音",
        )

        /** 全部预置（顺序即命令行 `list` 的顺序）。 */
        val all: List<CentralBodyProfile> = listOf(
            MAIN_SEQUENCE,
            RED_GIANT,
            BLUE_GIANT,
            NEUTRON_STAR,
            BLACK_HOLE,
        )

        /** 按 id 查；未知 id 抛错并列出可用值。 */
        fun byId(id: String): CentralBodyProfile =
            all.firstOrNull { it.id.equals(id, ignoreCase = true) }
                ?: error("未知 profile `$id`，可用：${all.joinToString(", ") { it.id }}")
    }
}
