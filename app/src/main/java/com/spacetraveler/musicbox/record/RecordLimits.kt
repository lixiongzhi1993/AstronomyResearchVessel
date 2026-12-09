package com.spacetraveler.musicbox.record

/**
 * 唱片的数量 / 体积 / 命名约束（需求第 4 条）。
 *
 * ## 为什么这些数字是硬的
 *
 * "- 每个天体唱片机最多容纳10首音乐的数量，大小不能超过500MB，否则生成失败。"
 * 这两条不满足时**必须失败并说清楚原因**，不能"截断成 10 首"或"写到 500 MB 停下" ——
 * 那会让玩家以为唱片完整，实际少了一首歌。
 *
 * ## 500 MB 用哪个 MB
 *
 * 用 `1024 × 1024` 字节（MiB）。理由是文件系统 / MediaStore 的"MB"在本项目所有日志里
 * 都是 MiB（`formatSize` 同一口径），与玩家看到的文件大小一致；用 10^6 会多放 22 MB，
 * 越过 500 MB 时玩家会觉得"明明没到 500 MB 却失败了"。
 */
object RecordLimits {

    /** 每张唱片最多曲目数（需求：10）。 */
    const val MAX_TRACKS: Int = 10

    /** 单张唱片体积上限：500 MiB（字节）。 */
    const val MAX_TOTAL_BYTES: Long = 500L * 1024L * 1024L

    /** 清单里最多条目数：10 首 + body.json + albedo.png + playback.json + 未来扩展余量。 */
    const val MAX_ENTRIES: Int = 32

    /** 谱系最多条数（超出丢最旧，但首条 `CREATE` 永远保留）。 */
    const val MAX_LINEAGE: Int = 64

    /** 曲名最长字符数（列表一行放得下）。 */
    const val MAX_TITLE_LENGTH: Int = 48

    /**
     * 生成前的整体校验。
     *
     * @param trackCount 曲目数
     * @param totalBytes 预计写入的总字节（封面 + 档案 + 贴图 + 全部音频 + 清单区 + footer）
     * @return `null` = 通过；否则是**类型化**的拒绝原因
     */
    fun validate(trackCount: Int, totalBytes: Long): RejectReason? = when {
        trackCount <= 0 -> RejectReason.NO_TRACKS
        trackCount > MAX_TRACKS -> RejectReason.TOO_MANY_TRACKS
        totalBytes > MAX_TOTAL_BYTES -> RejectReason.TOO_LARGE
        else -> null
    }

    /**
     * 曲目条目名：`tracks/01.mp3` 这种**两位零填充**。
     *
     * 零填充是排序正确性的前提：`tracks/10.mp3` 与 `tracks/02.mp3` 按字符串排序时
     * `"1" < "0"` 会把第 10 首排到第 2 首前面。`RecordManifest.tracks()` 依赖名字排序，
     * 所以这里必须钉死格式。
     *
     * @param index 1 起的序号（1..10）
     * @param extension 扩展名（不含点；未知时用 `bin`）
     */
    fun trackEntryName(index: Int, extension: String): String {
        require(index in 1..MAX_TRACKS) { "曲目序号越界：$index" }
        val safeExtension = extension.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
        return RecordEntry.TRACK_PREFIX + index.toString().padStart(2, '0') + "." + safeExtension
    }

    /**
     * 条目名是否合法。
     *
     * 规则（也是 [RecordImportGuard] 的防路径穿越判据）：
     * - 只允许 `[A-Za-z0-9._-]` 与单个 `/` 分隔；
     * - 不允许 `..`、不允许以 `/` 开头或结尾、不允许连续 `/`、不允许反斜杠。
     */
    fun isValidEntryName(name: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (name.startsWith('/') || name.endsWith('/')) return false
        if (name.contains("//") || name.contains('\\')) return false
        val segments = name.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        return segments.all { segment -> segment.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' } }
    }

    /**
     * 展示名清洗：去掉路径分隔符与控制字符，压到 [MAX_NAME_LENGTH_TITLE]。
     *
     * 用于"文件选择器给的 DISPLAY_NAME"与"外来清单里的曲名" —— 两者都是不可信输入，
     * 而且会被写进 MediaStore 的 `DISPLAY_NAME`（文件名的一部分）。
     */
    fun sanitizeTitle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = raw
            .replace('\\', ' ')
            .replace('/', ' ')
            .replace(':', ' ')
            .replace('*', ' ')
            .replace('?', ' ')
            .replace('"', ' ')
            .replace('<', ' ')
            .replace('>', ' ')
            .replace('|', ' ')
            .filter { it >= ' ' }
            .trim()
        return cleaned.take(MAX_TITLE_LENGTH)
    }

    /**
     * 从文件名 / MIME 猜音频扩展名（只用于容器内条目名，不决定解码方式）。
     *
     * 解析器仍以真实字节为准（`MediaExtractor` 识别），扩展名只影响可读性。
     */
    fun audioExtensionOf(displayName: String?, mimeType: String?): String {
        val extension = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (extension in KNOWN_AUDIO_EXTENSIONS) return extension
        return when (mimeType?.lowercase()) {
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            else -> "bin"
        }
    }

    private const val MAX_NAME_LENGTH_TITLE = 48

    private val KNOWN_AUDIO_EXTENSIONS =
        setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "mp4", "mka")

    /** 拒绝原因（类型化；UI 文案与日志分类共用）。 */
    enum class RejectReason {
        /** 一首都没有。 */
        NO_TRACKS,

        /** 超过 10 首。 */
        TOO_MANY_TRACKS,

        /** 超过 500 MiB。 */
        TOO_LARGE,
    }
}
