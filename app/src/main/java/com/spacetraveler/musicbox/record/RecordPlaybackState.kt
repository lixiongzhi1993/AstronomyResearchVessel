package com.spacetraveler.musicbox.record

import com.spacetraveler.musicbox.JsonCodec
import com.spacetraveler.musicbox.JsonValue
import com.spacetraveler.musicbox.json
import com.spacetraveler.musicbox.jsonObject

/**
 * `playback.json` —— 唱片自带的**播放状态**（需求第 3 条：与音乐、天体档案一起打包）。
 *
 * ## 为什么播放状态要进唱片
 *
 * 唱片是"可以送给别人"的实体。接收方第一次打开时，应当看到与赠送者相近的状态：
 * 用的是哪种循环模式、上次停在**第几首的哪个位置**。这不是运行时状态（那归
 * `PlaybackArbiter` / `PlaybackSession`），而是**唱片内容的一部分** ——
 * 所以放在容器里，与 `body.json` / `albedo.png` 同级。
 *
 * 它**不**决定"现在是否在播放"：接收方一定是停着的。`playing` 只作为"上次是否在播"
 * 的提示位，播放器不得据此自动起播（那会让一张唱片刚导入就开始响）。
 *
 * @param formatVersion 本文件自己的版本（与容器版本独立演进）
 * @param mode 播放模式
 * @param trackIndex 当前曲目序号（**0 起**，按 `manifest.tracks()` 的名字序）
 * @param seekMs 该曲目内的位置（毫秒）
 * @param playing 生成唱片那一刻是否在播放（仅提示）
 * @param updatedAtMs 写入时刻（epoch ms）
 */
data class RecordPlaybackState(
    val formatVersion: Int = FORMAT_VERSION,
    val mode: RecordPlaybackMode = RecordPlaybackMode.DEFAULT,
    val trackIndex: Int = 0,
    val seekMs: Long = 0L,
    val playing: Boolean = false,
    val updatedAtMs: Long = 0L,
) {
    companion object {
        /** 当前 `playback.json` 版本。 */
        const val FORMAT_VERSION: Int = 1

        /** 容器内条目名（唯一权威，别处不要写字面量）。 */
        const val ENTRY_NAME: String = "playback.json"

        /** 缺省状态（旧唱片没有这个条目时使用）。 */
        val DEFAULT: RecordPlaybackState = RecordPlaybackState()
    }
}

/**
 * `playback.json` 的编解码。
 *
 * 纪律与其它档案一致：未知字段忽略、**任何一处不可信都整体返回 `null`**，
 * 由调用方翻成"用缺省状态"（播放状态坏了不该让整张唱片读不出来）。
 */
object RecordPlaybackStateCodec {

    /** 序列化成 JSON 文本（压缩形式）。 */
    fun encode(state: RecordPlaybackState): String = JsonCodec.write(toJson(state))

    /**
     * 从 JSON 文本解析。
     *
     * @return `null` = 语法错 / 字段类型不符 / 版本越界
     */
    fun decode(text: String): RecordPlaybackState? {
        val root = JsonCodec.parseObject(text) ?: return null
        return runCatching { fromJson(root) }.getOrNull()
    }

    /** 内存形态 → JSON 树。 */
    fun toJson(state: RecordPlaybackState): JsonValue.Obj =
        jsonObject(
            "formatVersion" to state.formatVersion.json(),
            "mode" to state.mode.name.json(),
            "trackIndex" to state.trackIndex.json(),
            "seekMs" to state.seekMs.json(),
            "playing" to state.playing.json(),
            "updatedAtMs" to state.updatedAtMs.json(),
        )

    /** JSON 树 → 内存形态；任一字段非法都抛异常，由 [decode] 统一翻成 `null`。 */
    fun fromJson(root: JsonValue.Obj): RecordPlaybackState {
        val version = root.int("formatVersion") ?: RecordPlaybackState.FORMAT_VERSION
        require(version in 1..RecordPlaybackState.FORMAT_VERSION) { "不支持的 playback 版本 $version" }
        val modeName = root.string("mode") ?: RecordPlaybackMode.DEFAULT.name
        val mode = RecordPlaybackMode.entries.firstOrNull { it.name == modeName }
            ?: RecordPlaybackMode.DEFAULT
        val trackIndex = (root.int("trackIndex") ?: 0).coerceAtLeast(0)
        val seekMs = (root.longOf("seekMs") ?: 0L).coerceAtLeast(0L)
        return RecordPlaybackState(
            formatVersion = version,
            mode = mode,
            trackIndex = trackIndex,
            seekMs = seekMs,
            playing = root.boolOf("playing") ?: false,
            updatedAtMs = root.longOf("updatedAtMs") ?: 0L,
        )
    }
}
