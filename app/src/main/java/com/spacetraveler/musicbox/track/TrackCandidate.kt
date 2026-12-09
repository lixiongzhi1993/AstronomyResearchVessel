package com.spacetraveler.musicbox.track

import com.spacetraveler.musicbox.record.RecordLimits

/**
 * 一首**待打包的音乐**：已从系统里选中、元数据已读出、还没进唱片。
 *
 * ## 为什么带"来源地址"而不是"文件内容"
 *
 * 一首 5 分钟的音频可能 50 MB。选中的瞬间只读元数据（时长 / 标题 / 大小），
 * 真正的字节在生成唱片时**流式**读进容器 —— 否则一个 10 首的列表就要在内存里
 * 堆几百 MB（模拟器上必然 OOM）。
 *
 * @param sourceUri 来源地址：`content://…`（系统文件选择器 / MediaStore）或设备绝对路径
 * @param displayName 原始文件名（用来猜扩展名与默认曲名）
 * @param title 曲名（已清洗；空则退回 [displayName] 去扩展名）
 * @param durationMs 时长（毫秒）；`0` = 读不出来（仍可打包，只是不能按进度 seek）
 * @param sizeBytes 字节数（用于生成前的 500 MiB 预检）
 * @param mimeType MIME（可为空；只用于猜扩展名，不决定解码方式）
 * @param extension 容器内扩展名（`mp3` / `wav` …，见 [TrackImportRules.audioExtensionOf]）
 */
data class TrackCandidate(
    val sourceUri: String,
    val displayName: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String = "",
    val extension: String = "bin",
) {
    /** 列表里显示的名字：曲名优先，空则用文件名去扩展名。 */
    val label: String
        get() = title.ifBlank {
            displayName.substringBeforeLast('.', displayName).take(RecordLimits.MAX_TITLE_LENGTH)
        }
}

/**
 * 音乐导入的**规则**（纯函数）：哪些能加、加到第几首就满了、总共占多少。
 *
 * 需求第 4 条要求"最多 10 首、超过 500 MB 就生成失败"。这两条必须在**加入列表时**
 * 就给出反馈，而不是等玩家点了"生成唱片"才失败 —— 那时他已经为这张唱片挑了十几分钟。
 *
 * 注意体积判据用的是**预检值**：容器还要放封面、贴图、档案与清单区（约 32 KiB + 几百 KB），
 * 所以真正允许的音频总量要扣掉这部分预留，见 [reservedBytes]。
 */
object TrackImportRules {

    /** 容器内允许的音频扩展名（也是"这是不是一条音频"的判据）。 */
    val AUDIO_EXTENSIONS: Set<String> =
        setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "mp4", "mka")

    /**
     * 除音频之外的固定开销预留（字节）。
     *
     * 32 KiB 清单区 + 64 B footer + 封面（≤ 512 KiB）+ albedo（≤ 2 MiB）+ 档案与播放状态（≤ 64 KiB）。
     * 取整到 **3 MiB**：比实际上限宽一点，保证"加上音频后仍不超 500 MiB"。
     */
    const val RESERVED_BYTES: Long = 3L * 1024L * 1024L

    /** 可以用于音频的总字节（= 500 MiB − 预留）。 */
    val MAX_AUDIO_BYTES: Long get() = RecordLimits.MAX_TOTAL_BYTES - RESERVED_BYTES

    /**
     * 加入一首时的判定。
     *
     * @param existing 已加入的曲目
     * @param candidate 待加入的曲目
     * @return `null` = 可以加；否则是**类型化**拒绝原因
     */
    fun rejectAdding(existing: List<TrackCandidate>, candidate: TrackCandidate): Reason? {
        if (!isAudio(candidate)) return Reason.NOT_AUDIO
        if (candidate.sizeBytes <= 0L) return Reason.EMPTY_FILE
        if (existing.size >= RecordLimits.MAX_TRACKS) return Reason.FULL
        if (existing.any { it.sourceUri == candidate.sourceUri }) return Reason.DUPLICATE
        val total = existing.sumOf { it.sizeBytes } + candidate.sizeBytes
        if (total > MAX_AUDIO_BYTES) return Reason.TOO_LARGE
        return null
    }

    /** 一首曲目是否像音频（按扩展名，其次 MIME）。 */
    fun isAudio(candidate: TrackCandidate): Boolean {
        if (candidate.extension.lowercase() in AUDIO_EXTENSIONS) return true
        return candidate.mimeType.lowercase().startsWith("audio/")
    }

    /** 已加入曲目的总字节。 */
    fun totalBytes(tracks: List<TrackCandidate>): Long = tracks.sumOf { it.sizeBytes }

    /**
     * 生成前的整体预检（把"固定开销"也算进去，与容器实际体积同口径）。
     *
     * @return `null` = 可以生成；否则拒绝原因
     */
    fun rejectBuilding(tracks: List<TrackCandidate>): Reason? {
        if (tracks.isEmpty()) return Reason.NO_TRACKS
        if (tracks.size > RecordLimits.MAX_TRACKS) return Reason.FULL
        if (tracks.any { !isAudio(it) }) return Reason.NOT_AUDIO
        if (tracks.any { it.sizeBytes <= 0L }) return Reason.EMPTY_FILE
        if (totalBytes(tracks) + RESERVED_BYTES > RecordLimits.MAX_TOTAL_BYTES) return Reason.TOO_LARGE
        return null
    }

    /** 从文件名 / MIME 猜扩展名（只用于容器内条目名与显示，不决定解码方式）。 */
    fun audioExtensionOf(displayName: String?, mimeType: String?): String =
        RecordLimits.audioExtensionOf(displayName, mimeType)

    /** 拒绝原因（类型化；UI 文案与日志分类共用）。 */
    enum class Reason {
        /** 不是音频文件。 */
        NOT_AUDIO,

        /** 文件是空的（大小 0）。 */
        EMPTY_FILE,

        /** 已经有 10 首了。 */
        FULL,

        /** 同一首已经加过。 */
        DUPLICATE,

        /** 加入后总字节超过 500 MiB。 */
        TOO_LARGE,

        /** 一首都没有。 */
        NO_TRACKS,
    }
}
