package com.spacetraveler.sound

/**
 * 玩家此刻**站在哪个 Stage**：决定同一条飞行音效从哪条通道出来。
 *
 * 之所以要显式建模这件事：起降声在舱内与地表**都该听到**，但绝不能同时听到两次。
 * 两条通道各由不同的引擎持有（舱内 `SoundPool`、地表空间音频流），
 * 谁该响只能由"人在哪"决定，不能由"哪个模块还活着"决定。
 */
enum class AudioListeningStage {

    /** 房间驾驶舱（`UniverseStage` / `PortholeEditorHost`）。 */
    CABIN,

    /** 天体地表（`SurfaceStage`）。 */
    SURFACE,
    ;

    /** 日志与调试回执用的稳定键。 */
    val key: String
        get() = when (this) {
            CABIN -> "cabin"
            SURFACE -> "surface"
        }
}

/**
 * 一条飞行音效的出口。
 *
 * - [GLOBAL]：设备双扬声器、无远近感（`sound/adapter/CuePlayer`）；
 * - [SPATIAL_AT_SHIP]：飞船位置发出的空间音频（`sound/adapter/ShipSpatialCues`）；
 * - [SILENT]：这个 Stage 里不播（同一件事在另一个 Stage 里已经在播，或与现场无关）。
 */
enum class ShipCueChannel { GLOBAL, SPATIAL_AT_SHIP, SILENT }

/**
 * **"同一条音效只从一处出来"的唯一裁决**（开发人员 2026-12-09 口径）。
 *
 * 用户原话：
 * > 地表 Stage 的起降音效和舱内起降音效，对于同一个玩家来说，只会有一处播放。
 * > 玩家处于房间内时，使用全局音效；玩家位于天体世界时，音效从飞船位置空间音频播放
 * > （这是预留给局域网联机使用的兜底功能，当前阶段实际用不上）。
 *
 * ## 为什么是一个纯函数
 *
 * 它要保证的是一条**排他性**：任意 `(音效, 所在 Stage)` 只有一个出口。
 * 这种"不许两边都响"的性质用代码表写下来才能被单测钉住；散落在两个适配层的
 * `if (stage == …)` 里则永远只能靠人眼复查。
 *
 * ## 哪些音效在地表走飞船空间音频
 *
 * 只有 [SHIP_LOCAL_CUES] 三条：起飞前半段 / 起飞完成 / 降落 —— 它们本来就"长在飞船上"，
 * 所以有人站在地表时，声源是飞船本体（联机时是**别人的**飞船）。
 *
 * 其余四条（从 0 启动 / 巡航 / 升档 / 降档 / 到站急停）**在地表不播**：
 * 它们描述的是"我正在开的这条船"的操作反馈，而地表 Stage 没有飞行操作；
 * 现在也没有"别人的船在你旁边加速"这种玩法。
 */
object ShipCueRoute {

    /**
     * 声源"长在飞船上"的音效：起飞前半段 / 起飞完成 / 降落。
     *
     * 判据是**声源是否就是飞船本身**，不是"是否与起飞降落有关"（升降档同样相关，但那是操作反馈）。
     */
    val SHIP_LOCAL_CUES: Set<SoundCue> =
        setOf(SoundCue.TAKEOFF_LOOP, SoundCue.TAKEOFF_END, SoundCue.LANDING)

    /**
     * 裁决一条音效在 [stage] 里该从哪个通道出来。
     *
     * 返回值**恒为单值**：同一个 `(cue, stage)` 不可能既是全局又是空间音频，
     * 这就是"只会有一处播放"的可执行形式。
     *
     * @param cue 音效
     * @param stage 玩家当前所在 Stage
     * @return 该音效的出口；[ShipCueChannel.SILENT] 表示这个 Stage 不播
     */
    fun channelFor(cue: SoundCue, stage: AudioListeningStage): ShipCueChannel =
        when (stage) {
            // 房间内：全部走全局音效（需求第 1–6、8 条的原始口径）
            AudioListeningStage.CABIN -> ShipCueChannel.GLOBAL
            // 地表：只有长在飞船上的三条走空间音频；其余不播（没有飞行操作，也没有"别人的船"玩法）
            AudioListeningStage.SURFACE ->
                if (cue in SHIP_LOCAL_CUES) ShipCueChannel.SPATIAL_AT_SHIP else ShipCueChannel.SILENT
        }

    /**
     * 这个 Stage 里应该由**空间音频**承担的音效清单（供适配层自检 / 调试回执用）。
     *
     * @param stage 玩家所在 Stage
     * @return 有序列表（按 [SoundCue] 声明顺序）
     */
    fun spatialCuesIn(stage: AudioListeningStage): List<SoundCue> =
        SoundCue.entries.filter { channelFor(it, stage) == ShipCueChannel.SPATIAL_AT_SHIP }
}
