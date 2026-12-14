package com.spacetraveler.musicbox.ui

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.musicbox.record.RecordPlaybackMode

/**
 * 平板「音乐盒」页看到的一首曲目（草稿态，未打包）。
 *
 * @param name 容器内条目名（`tracks/01.mp3`）或来源地址（草稿态）
 * @param title 显示名
 * @param durationMs 时长（毫秒）；`0` = 读不出来
 * @param sizeBytes 字节数
 */
data class MusicBoxTrackRow(
    val name: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
) {
    /** 时长文本（`4:05` / `--:--`）。 */
    val durationLabel: String
        get() {
            if (durationMs <= 0L) return "--:--"
            val totalSeconds = durationMs / 1000
            return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
        }
}

/**
 * 平板列表行里「眼睛图标」的四种状态（设计 §7.2）。
 *
 * 为什么要有：`IN_PLAYER` 与 `TAKEN` 这两种状态下点眼睛**必然被拒**，
 * 若图标仍画成可用的实心圆，玩家会一直点（本项目"画多大就判多大"的同一类问题）。
 * 图标据此变灰，点下去仍给出拒因（状态栏一行），不做成"点了没反应"。
 */
enum class MusicBoxPreviewState {
    /** 在库里，可开全息。 */
    IN_LIBRARY,

    /** 正在全息预览（眼睛＝睁）。 */
    HOLOGRAM,

    /** 已被拾取成世界实体：放回平板才会重新出现。 */
    TAKEN,

    /** 在天体唱片机上：先从唱片机取下来。 */
    IN_PLAYER,
}

/**
 * 平板「音乐盒」页看到的一颗收藏天体（列表行 + 右侧编辑面板的全部数据）。
 *
 * ## 为什么整行数据由装配层给
 *
 * 界面层不该去 `library` / `recordStore` / `PlaybackArbiter` 三处拼状态：
 * 那样每次加一个字段要改两处，而且"UI 读到的唱片状态"与"播放器认的状态"会分叉。
 * 装配层一次读完，界面只画。
 *
 * @param fingerprint 身份摘要（列表 key）
 * @param displayName 展示名（可改）
 * @param defaultName 采集时的原名（"恢复原名"用）
 * @param tier 缩略档位（0..10）
 * @param diameterCm 该档位的直径（厘米）
 * @param appearance 外观配方（用于自动烘焙图标；`null` = 配方丢失）
 * @param recordId 在册唱片 id；`null` = 还没生成
 * @param recordTrackCount 唱片里的曲目数
 * @param recordBytes 唱片文件大小（字节）
 * @param mode 播放模式（无唱片时为默认值）
 * @param tracks 待打包曲目（草稿）
 * @param previewState 眼睛图标的四态（设计 §7.2：`IN_LIBRARY` / `HOLOGRAM` / `TAKEN` / `IN_PLAYER`）
 */
data class MusicBoxBodyRow(
    val fingerprint: String,
    val displayName: String,
    val defaultName: String,
    val tier: Int,
    val diameterCm: Float,
    val appearance: PlanetAppearance?,
    val recordId: String?,
    val recordTrackCount: Int,
    val recordBytes: Long,
    val mode: RecordPlaybackMode,
    val tracks: List<MusicBoxTrackRow>,
    val previewState: MusicBoxPreviewState = MusicBoxPreviewState.IN_LIBRARY,
) {
    /** 是否有唱片。 */
    val hasRecord: Boolean get() = recordId != null

    /** 档位文本（`T3 · 2.5 cm`）。 */
    val sizeLabel: String get() = "T$tier · %.1f cm".format(diameterCm)

    /** 唱片大小文本。 */
    val recordBytesLabel: String
        get() = when {
            recordBytes >= 1024L * 1024L -> "%.1f MB".format(recordBytes / (1024.0 * 1024.0))
            recordBytes >= 1024L -> "%.0f KB".format(recordBytes / 1024.0)
            else -> "$recordBytes B"
        }
}

/**
 * 平板「音乐盒」页看到的一首**本机音乐**（还没加进草稿）。
 *
 * @param uri 读取地址（`content://media/...`），点「＋」时原样交回装配层
 * @param label 显示名（标签标题优先，退回文件名）
 * @param artist 艺术家；`null` = 标签没写
 * @param durationMs 时长（毫秒）；`0` = 读不出来
 */
data class MusicBoxLocalTrackRow(
    val uri: String,
    val label: String,
    val artist: String?,
    val durationMs: Long,
    val folder: String = "",
) {
    /** 时长文本（`4:05` / `--:--`），与草稿行同一种写法。 */
    val durationLabel: String
        get() {
            if (durationMs <= 0L) return "--:--"
            val totalSeconds = durationMs / 1000
            return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
        }
}

/**
 * 平板左列顶部的「附近天体」一行（设计 §7.1 的 `附近天体：X [收藏]`）。
 *
 * ## 为什么整行由装配层给
 *
 * "哪一颗算附近"要按离地高度与 `CollectRules` 判、"是不是已经收藏过"要查收藏库 ——
 * 两件事都在装配层与领域层。界面只画名字、高度与一个按钮，不自己算判据
 * （否则平板与调试通道会给出两套"够不够近"的结论）。
 *
 * @param label 天体显示名（航点 / `systemBodyList()` 同一份）
 * @param collected 这台设备已经收藏过它（按来源行星系 + 天体名判定，与档案指纹同源）
 * @param altitudeText 离地高度**已格式化文本**（如 `820 m` / `12.3 km`）。
 * 界面不再自己 `format`：格式规则与 `music nearby` 读数共用 `musicbox.NearbyBodyText`，
 * 否则同一颗天体在两处会显示成 `0 km` 与 `100 m`（2026-12-09 实测到过）。
 */
data class MusicBoxNearbyRow(
    val label: String,
    val collected: Boolean,
    val altitudeText: String,
)

/**
 * 平板「音乐盒」页的**契约**（界面只依赖这一层，不 import 适配层）。
 *
 * 实现见 `musicbox/adapter/MusicBoxPanelAdapter`：它把 `MusicBoxSystem`（组装实体 / 音频 /
 * 文件）翻成这一组只读行与动作。宏开关关闭时组合根给 `null`，界面显示"功能未启用"。
 */
interface MusicBoxPanel {

    /** 每次库 / 唱片 / 播放状态变化 +1。界面轮询它触发重组（平板是贴图，没有 Compose 状态源）。 */
    val version: Long

    /** 最近一次操作结果（生成唱片 / 拒绝原因），显示在页面底部一行。 */
    val statusLine: String

    /** 当前正在发声的天体指纹；`null` = 静音。 */
    val playingFingerprint: String?

    /** 全部收藏天体（最近采集的在前）。 */
    fun rows(): List<MusicBoxBodyRow>

    /**
     * 附近可收藏的天体（设计 §7.1 左列顶部那一行）。
     *
     * @return 一行数据；`null` = 附近没有**可收藏**的天体（太远 / 在虚空），界面不画这一行
     */
    fun nearbyBody(): MusicBoxNearbyRow?

    /** 收藏当前「附近天体」（结果进 [statusLine]）。 */
    fun collectNearby(): String

    /** 改名（空名恢复原名）。 */
    fun renameBody(fingerprint: String, name: String): String

    /** 按次读取本机音频，关闭选歌页后取消本次加载。 */
    suspend fun localTracks(): List<MusicBoxLocalTrackRow>

    /** 当前是否已持有读本机音乐的权限。 */
    fun audioPermissionGranted(): Boolean

    /** 请求读本机音乐的权限，授权后页面自动加载。 */
    fun requestAudioPermission(): String

    /** 直接用一个 URI / 路径加一首（调试与"分享到"路径用）。 */
    fun addTrack(fingerprint: String, uriOrPath: String): String

    /** 移除草稿里的第 [index] 首。 */
    fun removeTrack(fingerprint: String, index: Int): String

    /** 生成唱片（后台；结果进 [statusLine]）。 */
    fun buildRecord(fingerprint: String): String

    /** 删除唱片实体（删后才能重新生成）。 */
    fun deleteRecord(fingerprint: String): String

    /** 切换播放模式（单曲 → 随机 → 折返）。 */
    fun cycleMode(fingerprint: String): String

    /** 眼睛图标：开 / 关全息预览（全局只允许一个）。 */
    fun togglePreview(fingerprint: String): String

    /** 点列表行：选中该天体的唱片（放大到 20 cm）。 */
    fun selectBody(fingerprint: String): String
}

/** 相对路径按目录边界匹配，只搜索当前层的文件名。 */
internal class AudioFolder(tracks: List<MusicBoxLocalTrackRow>, path: String) {
    private val prefix = if (path.isEmpty()) "" else "$path/"
    val children = tracks.asSequence().map { it.folder }
        .filter { it != path && it.startsWith(prefix) }
        .map { it.removePrefix(prefix).substringBefore('/') }
        .distinct().sortedWith(String.CASE_INSENSITIVE_ORDER).toList()
    private val files = tracks.filter { it.folder == path }

    fun search(query: String): List<MusicBoxLocalTrackRow> {
        val words = query.trim().split(Regex("\\s+"))
        return files.filter { file -> words.all { file.label.contains(it, ignoreCase = true) } }
    }
}
