package com.spacetraveler.musicbox.record

/**
 * 容器里的一个条目（曲目 / 档案 / 贴图都走这一种）。
 *
 * @param name 条目名：`body.json` / `albedo.png` / `playback.json` / `tracks/01.mp3`
 * @param offset 相对文件开头的字节偏移
 * @param length 字节长度
 * @param title 曲名（只有 `tracks/NN` 有；`null` = 非曲目）
 * @param durationMs 时长（毫秒，只有 `tracks/NN` 有；`null` = 未测出）
 */
data class RecordEntry(
    val name: String,
    val offset: Long,
    val length: Long,
    val title: String? = null,
    val durationMs: Long? = null,
) {

    /** 是否曲目条目。 */
    val isTrack: Boolean get() = name.startsWith(TRACK_PREFIX)

    companion object {
        /** 曲目条目名统一前缀；后面的序号决定播放顺序。 */
        const val TRACK_PREFIX: String = "tracks/"
    }
}

/**
 * 播放模式（存在唱片清单里，跟唱片走）。
 *
 * 需求第 6 条把"全部循环"定义成**折返式**：`1→2→3→4→5→4→3→2→1→2…`，
 * 而不是 `1→2→3→4→5→1→2…`。落在代码里就是 [com.spacetraveler.musicbox.playback.TrackSequencer]。
 */
enum class RecordPlaybackMode {
    /** 单曲循环。 */
    SINGLE_LOOP,

    /** 随机（不立即重复当前）。 */
    SHUFFLE,

    /** 全部循环（折返）。 */
    PING_PONG_ALL,
    ;

    /** 下一个模式（UI 每点一次切一次，顺序固定）。 */
    fun next(): RecordPlaybackMode = when (this) {
        SINGLE_LOOP -> SHUFFLE
        SHUFFLE -> PING_PONG_ALL
        PING_PONG_ALL -> SINGLE_LOOP
    }

    companion object {
        /** 默认模式：折返循环（需求里唯一描述了具体顺序的模式）。 */
        val DEFAULT: RecordPlaybackMode = PING_PONG_ALL
    }
}

/**
 * 谱系里的一条记录（谁在什么时候做了什么）。
 *
 * @param action `CREATE` / `GIFT` / `REPLACED`
 * @param playerId 操作者 id（本机生成的随机 UUID；**不含设备号 / 账号 / IP**）
 * @param playerDisplayName 操作者展示名（可空，默认"旅行者"）
 * @param atMs 时刻（epoch ms）
 * @param note 备注（例如替换时记下旧唱片 id）
 */
data class RecordLineageEntry(
    val action: String,
    val playerId: String,
    val playerDisplayName: String = "",
    val atMs: Long = 0L,
    val note: String = "",
) {
    companion object {
        const val ACTION_CREATE: String = "CREATE"
        const val ACTION_GIFT: String = "GIFT"
        const val ACTION_REPLACED: String = "REPLACED"
    }
}

/**
 * `manifest.json` 的内存形态 —— 唱片**唯一可信的目录**。
 *
 * ## 为什么清单单独一段、且可原地重写
 *
 * 赠予 / 替换只改身份与谱系（几十字节），而音频可能几百兆。
 * 把清单放在固定 32 KiB 的独立区里，重写时只覆盖这一段 + footer，
 * 不需要搬动 payload —— 也不给"半途写坏几百兆"留机会。
 *
 * ## 哈希口径
 *
 * [contentHash] = 封面字节 + 各 entry 按清单顺序拼接后的 SHA-256。
 * 它**不随复制 / 改名 / 赠予变化**（赠予只改本段的身份与谱系），
 * 所以它可以用来判"我是否已经拥有这张唱片"。
 *
 * @param formatVersion 容器格式版本（当前 1）
 * @param recordId 本机唱片 id（UUID 字符串）
 * @param originRecordId 谱系源头 id（自产 = 自己的 id；导入 = 沿用原值）
 * @param contentHash 内容哈希（十六进制小写 SHA-256）
 * @param displayName 天体展示名（封面上的名字，改名后重新生成才更新）
 * @param bodyFingerprint 天体身份摘要（与 `body.json` 的 identity.fingerprint 相同）
 * @param coverOffset 封面在文件里的偏移（恒为 0）
 * @param coverLength 封面字节数（`FF D9` 结束的位置）
 * @param entries 全部条目（含 `body.json` / `albedo.png` / `playback.json` / `tracks/NN`）
 * @param mode 播放模式
 * @param createdAtMs 生成时刻
 * @param lineage 谱系（首条必须是 `CREATE`）
 */
data class RecordManifest(
    val formatVersion: Int,
    val recordId: String,
    val originRecordId: String,
    val contentHash: String,
    val displayName: String,
    val bodyFingerprint: String,
    val coverOffset: Long,
    val coverLength: Long,
    val entries: List<RecordEntry>,
    val mode: RecordPlaybackMode,
    val createdAtMs: Long,
    val lineage: List<RecordLineageEntry>,
) {

    /** 曲目条目（按名字里的序号排序 —— 名字是**唯一**顺序依据，不依赖清单顺序）。 */
    fun tracks(): List<RecordEntry> =
        entries.filter { it.isTrack }.sortedBy { it.name }

    /** 按名字找条目。 */
    fun entry(name: String): RecordEntry? = entries.firstOrNull { it.name == name }

    /** 曲目数量。 */
    val trackCount: Int get() = entries.count { it.isTrack }
}
