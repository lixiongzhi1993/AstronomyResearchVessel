package com.spacetraveler.sound.adapter

import com.spacetraveler.R
import com.spacetraveler.sound.SoundCue

/**
 * **音效 ↔ 资源文件的唯一对照表**（适配层）。
 *
 * 领域层 `sound/SoundCue` 只说"该响哪一种声音"，到这里才落到 `res/raw`。
 * 两张消费方（全局 `SoundPool` 与地表空间音频）都读这一份表：
 * 分开写两份必然漂移（改一条素材只改一处，另一处继续放旧文件）。
 *
 * @property rawId `res/raw` 资源 id
 * @property extension 落盘到缓存目录时用的后缀 —— 空间音频要**文件路径**，
 *   而 `openRawResource` 不告诉调用方原文件名，所以后缀只能在这里声明
 */
internal data class CueResource(
    val rawId: Int,
    val extension: String,
) {

    /** 缓存目录里的文件名：用 [SoundCue.key] 而不是资源名，改素材名不会留下旧缓存。 */
    fun fileNameOf(cue: SoundCue): String = "${cue.key}.$extension"
}

/**
 * 八条飞行音效的素材表（需求 2026-12-09 第 1–6、8 条）。
 *
 * 裁剪口径写在 [`docs/design/flight-audio.md`](../../../../../docs/design/flight-audio.md) §2：
 * "播放前 XX 秒"一律在入库时物理裁掉尾部，不在运行时 seek。
 */
internal object CueResources {

    /** 音效 → 素材。缺一项 = 那条音效不响（`CuePlayer` 与 `ShipSpatialCues` 都会跳过）。 */
    private val table: Map<SoundCue, CueResource> =
        mapOf(
            // 循环素材用 PCM：有损压缩会在接缝处留下可听的台阶
            SoundCue.TAKEOFF_LOOP to CueResource(R.raw.sfx_takeoff_loop, "wav"),
            SoundCue.TAKEOFF_END to CueResource(R.raw.sfx_takeoff_end, "ogg"),
            SoundCue.LANDING to CueResource(R.raw.sfx_landing, "ogg"),
            SoundCue.SHIP_START to CueResource(R.raw.sfx_ship_start, "ogg"),
            SoundCue.CRUISE to CueResource(R.raw.sfx_cruise, "ogg"),
            SoundCue.WARP_UPSHIFT to CueResource(R.raw.sfx_warp_upshift, "ogg"),
            SoundCue.DOWNSHIFT to CueResource(R.raw.sfx_downshift, "ogg"),
            SoundCue.WARP_ARRIVAL to CueResource(R.raw.sfx_warp_arrival, "ogg"),
        )

    /** 全部已登记的音效（顺序 = 声明顺序，日志与调试回执按它排版）。 */
    val order: List<SoundCue> = SoundCue.entries.filter { table.containsKey(it) }

    /**
     * 查一条音效的素材。
     *
     * @param cue 音效
     * @return 素材；未登记时为 `null`（调用方安静跳过，不抛异常）
     */
    fun of(cue: SoundCue): CueResource? = table[cue]
}
