package com.spacetraveler.musicbox.record

import com.spacetraveler.musicbox.JsonCodec
import com.spacetraveler.musicbox.JsonValue
import com.spacetraveler.musicbox.json
import com.spacetraveler.musicbox.jsonArray
import com.spacetraveler.musicbox.jsonObject

/**
 * `manifest.json` 的编解码。
 *
 * 与 `body.json` 同一套纪律：颜色 / 数字走 [JsonValue]，未知字段忽略，
 * **任何一处不可信都整体返回 `null`**。差别在于这里还要额外守住数量约束
 * （[RecordLimits]）与条目名合法性 —— 外来文件的第一道门就在这。
 */
object RecordManifestCodec {

    /** 序列化成 JSON 文本（压缩形式）。 */
    fun encode(manifest: RecordManifest): String = JsonCodec.write(toJson(manifest))

    /**
     * 从 JSON 文本解析。
     *
     * @return `null` = 语法错 / 必填缺失 / 数量越界 / 条目名非法
     */
    fun decode(text: String): RecordManifest? {
        val root = JsonCodec.parseObject(text) ?: return null
        return runCatching { fromJson(root) }.getOrNull()
    }

    /** 内存形态 → JSON 树。 */
    fun toJson(manifest: RecordManifest): JsonValue.Obj =
        jsonObject(
            "formatVersion" to manifest.formatVersion.json(),
            "recordId" to manifest.recordId.json(),
            "originRecordId" to manifest.originRecordId.json(),
            "contentHash" to manifest.contentHash.json(),
            "displayName" to manifest.displayName.json(),
            "bodyFingerprint" to manifest.bodyFingerprint.json(),
            "cover" to
                jsonObject(
                    "offset" to manifest.coverOffset.json(),
                    "length" to manifest.coverLength.json(),
                ),
            "entries" to
                jsonArray(
                    manifest.entries.map { entry ->
                        jsonObject(
                            "name" to entry.name.json(),
                            "offset" to entry.offset.json(),
                            "length" to entry.length.json(),
                            "title" to entry.title?.json(),
                            "durationMs" to entry.durationMs?.json(),
                        )
                    },
                ),
            "trackCount" to manifest.trackCount.json(),
            "mode" to manifest.mode.name.json(),
            "createdAtMs" to manifest.createdAtMs.json(),
            "lineage" to
                jsonArray(
                    manifest.lineage.map { entry ->
                        jsonObject(
                            "action" to entry.action.json(),
                            "playerId" to entry.playerId.json(),
                            "playerDisplayName" to entry.playerDisplayName.json(),
                            "atMs" to entry.atMs.json(),
                            "note" to entry.note.json(),
                        )
                    },
                ),
        )

    /** JSON 树 → 内存形态；任一约束不满足都抛异常，由 [decode] 统一翻成 `null`。 */
    fun fromJson(root: JsonValue.Obj): RecordManifest {
        val formatVersion = root.int("formatVersion") ?: error("缺少格式版本")
        require(formatVersion in 1..RecordContainer.FORMAT_VERSION) { "不支持的格式版本 $formatVersion" }
        val recordId = root.string("recordId") ?: error("缺少唱片 id")
        require(isUuid(recordId)) { "唱片 id 不是 UUID" }
        val originRecordId = root.string("originRecordId") ?: recordId
        val entries = (root.obj("entries")?.items() ?: error("缺少条目表")).map { item ->
            val entry = item as? JsonValue.Obj ?: error("条目必须是对象")
            val name = entry.string("name") ?: error("条目缺少名字")
            require(RecordLimits.isValidEntryName(name)) { "条目名非法：$name" }
            RecordEntry(
                name = name,
                offset = entry.longOf("offset") ?: error("条目缺少偏移"),
                length = entry.longOf("length") ?: error("条目缺少长度"),
                title = entry.string("title"),
                durationMs = entry.longOf("durationMs"),
            )
        }
        require(entries.size <= RecordLimits.MAX_ENTRIES) { "条目过多（${entries.size}）" }
        require(entries.map { it.name }.toSet().size == entries.size) { "条目名重复" }
        val tracks = entries.count { it.isTrack }
        require(tracks in 1..RecordLimits.MAX_TRACKS) { "曲目数越界（$tracks）" }
        val modeName = root.string("mode") ?: RecordPlaybackMode.DEFAULT.name
        val mode = RecordPlaybackMode.entries.firstOrNull { it.name == modeName } ?: RecordPlaybackMode.DEFAULT
        val lineage = (root.obj("lineage")?.items() ?: emptyList()).mapNotNull { item ->
            val entry = item as? JsonValue.Obj ?: return@mapNotNull null
            val action = entry.string("action") ?: return@mapNotNull null
            RecordLineageEntry(
                action = action,
                playerId = entry.string("playerId") ?: "",
                playerDisplayName = entry.string("playerDisplayName") ?: "",
                atMs = entry.longOf("atMs") ?: 0L,
                note = entry.string("note") ?: "",
            )
        }
        return RecordManifest(
            formatVersion = formatVersion,
            recordId = recordId,
            originRecordId = originRecordId,
            contentHash = root.string("contentHash") ?: "",
            displayName = root.string("displayName") ?: "",
            bodyFingerprint = root.string("bodyFingerprint") ?: "",
            coverOffset = root.obj("cover")?.longOf("offset") ?: 0L,
            coverLength = root.obj("cover")?.longOf("length") ?: 0L,
            entries = entries,
            mode = mode,
            createdAtMs = root.longOf("createdAtMs") ?: 0L,
            lineage = lineage,
        )
    }

    /**
     * 追加一条谱系，并裁剪到 [RecordLimits.MAX_LINEAGE]。
     *
     * 裁剪规则：**首条 `CREATE` 永远保留**，其余丢最旧的 —— 否则"这张唱片最早是谁做的"
     * 会在转手多次后丢失，而它正是赠予链上最有价值的信息。
     */
    fun appendLineage(
        manifest: RecordManifest,
        entry: RecordLineageEntry,
    ): RecordManifest {
        val merged = manifest.lineage + entry
        if (merged.size <= RecordLimits.MAX_LINEAGE) return manifest.copy(lineage = merged)
        val first = merged.first()
        val tail = merged.drop(1).takeLast(RecordLimits.MAX_LINEAGE - 1)
        val lineage = if (first.action == RecordLineageEntry.ACTION_CREATE) {
            listOf(first) + tail.filter { it != first }.take(RecordLimits.MAX_LINEAGE - 1)
        } else {
            // 没有 CREATE 的旧文件（理论上不该出现）：直接留最近的一段
            merged.takeLast(RecordLimits.MAX_LINEAGE)
        }
        return manifest.copy(lineage = lineage)
    }

    /** 32 位十六进制 + 4 个连字符的 UUID 形状检查（不校验版本位，外来文件不必是 v4）。 */
    private fun isUuid(text: String): Boolean {
        if (text.length != 36) return false
        return text.withIndex().all { (index, ch) ->
            if (index == 8 || index == 13 || index == 18 || index == 23) ch == '-' else ch.isHexDigit()
        }
    }

    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
