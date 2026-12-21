package com.spacetraveler.musicbox.track

import com.spacetraveler.musicbox.JsonCodec
import com.spacetraveler.musicbox.JsonValue
import com.spacetraveler.musicbox.json
import com.spacetraveler.musicbox.jsonArray
import com.spacetraveler.musicbox.jsonObject

/**
 * 「已选中、还没打包」曲目列表的持久化编解码（`drafts/<fingerprint>.json`）。
 *
 * ## 为什么要落盘
 *
 * 玩家的真实操作是"先挑几首、回头再挑几首、最后生成唱片"。如果草稿只在内存里，
 * 切一次平板页面或 app 被系统回收，挑好的列表就没了 —— 而挑歌是最花时间的步骤。
 *
 * ## 与唱片的区别
 *
 * 草稿**只有元数据**（来源地址 / 标题 / 时长 / 大小），不含音频字节；
 * 音频字节在"生成唱片"时才从来源流式读进容器。所以草稿文件永远是几 KB。
 */
object TrackDraftCodec {

    /** 草稿最多条数（与唱片上限一致；多出来的在建列表时就该被拦）。 */
    const val MAX_DRAFTS: Int = com.spacetraveler.musicbox.record.RecordLimits.MAX_TRACKS

    /** 序列化（数组）。 */
    fun encode(tracks: List<TrackCandidate>): String =
        JsonCodec.write(JsonValue.Arr(tracks.map { toJson(it) }))

    /**
     * 解析。
     *
     * @return 解析出的曲目（坏条目跳过）；语法错返回空列表
     */
    fun decode(text: String): List<TrackCandidate> {
        val root = JsonCodec.parse(text) ?: return emptyList()
        return root.items().mapNotNull { item -> (item as? JsonValue.Obj)?.let(::fromJsonOrNull) }
    }

    /** 一条曲目 → JSON。 */
    fun toJson(track: TrackCandidate): JsonValue.Obj =
        jsonObject(
            "sourceUri" to track.sourceUri.json(),
            "displayName" to track.displayName.json(),
            "title" to track.title.json(),
            "durationMs" to track.durationMs.json(),
            "sizeBytes" to track.sizeBytes.json(),
            "mimeType" to track.mimeType.json(),
            "extension" to track.extension.json(),
        )

    /** 一条 JSON → 曲目；来源或大小缺失返回 `null`。 */
    fun fromJsonOrNull(root: JsonValue.Obj): TrackCandidate? {
        val sourceUri = root.string("sourceUri")?.takeIf { it.isNotBlank() } ?: return null
        val sizeBytes = root.longOf("sizeBytes") ?: return null
        if (sizeBytes <= 0L) return null
        val displayName = root.string("displayName") ?: sourceUri.substringAfterLast('/')
        return TrackCandidate(
            sourceUri = sourceUri,
            displayName = displayName,
            title = root.string("title") ?: "",
            durationMs = root.longOf("durationMs") ?: 0L,
            sizeBytes = sizeBytes,
            mimeType = root.string("mimeType") ?: "",
            extension = root.string("extension")
                ?: TrackImportRules.audioExtensionOf(displayName, null),
        )
    }

    /** 空数组文本（没有草稿时的稳定初值）。 */
    fun emptyText(): String = JsonCodec.write(jsonArray(emptyList<JsonValue>()))
}
