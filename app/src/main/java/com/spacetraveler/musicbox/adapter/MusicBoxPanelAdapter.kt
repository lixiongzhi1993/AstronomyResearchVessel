package com.spacetraveler.musicbox.adapter

import android.content.Context
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.musicbox.NearbyBodyText
import com.spacetraveler.musicbox.record.RecordManifest
import com.spacetraveler.musicbox.ui.MusicBoxBodyRow
import com.spacetraveler.musicbox.ui.MusicBoxLocalTrackRow
import com.spacetraveler.musicbox.ui.MusicBoxNearbyRow
import com.spacetraveler.musicbox.ui.MusicBoxPanel
import com.spacetraveler.musicbox.ui.MusicBoxPreviewState
import com.spacetraveler.musicbox.ui.MusicBoxTrackRow

/**
 * [MusicBoxPanel] 的适配层实现：把 [MusicBoxSystem] 的实体 / 文件 / 播放状态翻成平板页面要的只读行。
 *
 * ## 为什么有缓存
 *
 * 平板是**贴图刷新**（每帧把 Compose 画到一张面板贴图上），如果每帧都去 `manifestOf` 读盘，
 * 一块面板就能把 IO 打满。这里用 [version] 做变更判定：只有库、草稿、仲裁状态或本机音乐
 * 真的变了才重读；否则直接返回上一次的结果。
 *
 * ## 为什么没有"选文件回来的结果"
 *
 * 原先「添加音乐」拉系统选文件界面（`ACTION_OPEN_DOCUMENT`），结果经 `onActivityResult` 回到这里。
 * 2026-12-08 实测（BUG-0319）：从 Stage 拉起任何外部 Activity 都会让平台桩 Activity 停止、
 * 窗口面被销毁、用户被送回桌面 —— 整个空间场景随之消失，玩家看到的就是"闪退"。
 * 现在改成**应用内列表**：本类用 [LocalAudioLibrary] 列本机音频，页面点一首就 [addTrack]。
 */
class MusicBoxPanelAdapter(
    /** 平板 Compose 的上下文：**要真的含 Activity**（运行时权限只有 Activity 能发起）。 */
    private val context: Context,
    private val system: MusicBoxSystem,
) : MusicBoxPanel {

    /** 上一次操作（加入 / 拒绝 / 生成）的一句结果，显示在页面底部。 */
    private var actionNote: String = ""

    /** 上一次构建行时的版本号，用于跳过重复读盘。 */
    private var cachedVersion: Long = Long.MIN_VALUE

    /** 上一次构建的行（版本未变时直接复用）。 */
    private var cachedRows: List<MusicBoxBodyRow> = emptyList()

    /**
     * 界面轮询的版本号。
     *
     * 直接转发领域句柄：本机音乐清单与操作回执都在 [MusicBoxSystem] 里改 `uiVersion`
     * （面板是贴图刷新，没有别的状态源）。
     */
    override val version: Long
        get() = system.uiVersion

    override val statusLine: String
        get() = system.lastBuildMessage.ifBlank { actionNote.ifBlank { "选一颗天体，右侧编辑它的唱片" } }

    override val playingFingerprint: String?
        get() {
            val recordId = system.arbiter.playingRecordId ?: return null
            return system.bodies().firstOrNull { it.recordId == recordId }?.fingerprint
        }

    override fun rows(): List<MusicBoxBodyRow> {
        val current = version
        if (current == cachedVersion) return cachedRows
        cachedRows =
            system.bodies().map { body ->
                val manifest: RecordManifest? = system.manifestOf(body.fingerprint)
                val drafts = if (body.canMakeRecord) system.draftsOf(body.fingerprint) else emptyList()
                val tracks =
                    if (manifest != null) {
                        manifest.tracks().map { entry ->
                            MusicBoxTrackRow(
                                name = entry.name,
                                title = entry.title.orEmpty().ifBlank { entry.name.substringAfterLast('/') },
                                durationMs = entry.durationMs ?: 0L,
                                sizeBytes = entry.length,
                            )
                        }
                    } else {
                        drafts.map { candidate ->
                            MusicBoxTrackRow(
                                name = candidate.sourceUri,
                                title = candidate.label,
                                durationMs = candidate.durationMs,
                                sizeBytes = candidate.sizeBytes,
                            )
                        }
                    }
                MusicBoxBodyRow(
                    fingerprint = body.fingerprint,
                    displayName = body.displayName,
                    defaultName = body.defaultName,
                    tier = body.size.tier,
                    diameterCm = body.size.diameterM * 100f,
                    loadIcon = { size -> system.iconPixels(body.fingerprint, size) },
                    recordId = body.recordId,
                    canMakeRecord = body.canMakeRecord,
                    recordTrackCount = manifest?.trackCount ?: 0,
                    recordBytes = system.recordBytesOf(body.fingerprint),
                    mode = system.playbackModeOf(body.fingerprint),
                    tracks = tracks,
                    previewState = previewStateOf(system, body.fingerprint),
                )
            }
        cachedVersion = version
        return cachedRows
    }

    override fun renameBody(fingerprint: String, name: String): String {
        val result = system.rename(fingerprint, name)
        actionNote = result
        return result
    }

    override fun nearbyBody(): MusicBoxNearbyRow? {
        // 太远就不画这一行：设计 §7.1 的横幅只在"能收藏"时出现，
        // 否则飞在 3 AU 外也会看到「附近天体：火星（不可收藏）」，玩家会以为是坏了。
        val target = system.nearbyBody()?.takeIf { it.collectable } ?: return null
        // "已收藏"按来源行星系 + 天体名判：这与档案指纹的两个输入同源，
        // 但不必为了显示去解算外观 / 半径（那要走 `PlanetLanding` + 外观配方的整条链）。
        val collected =
            system.bodies().any {
                it.originSystemId == target.system.id &&
                    (it.originBodyLabel == target.label ||
                        (target.ref == NearbyBodyRef.Center && it.bodyClass == target.system.centerKind.name))
            }
        return MusicBoxNearbyRow(
            label = target.label,
            collected = collected,
            altitudeText = NearbyBodyText.altitude(target.altitudeAu * AstronomicalUnit.KM_PER_AU),
        )
    }

    override fun collectNearby(): String {
        val result = system.collectNearby()
        actionNote = result
        return result
    }

    override suspend fun localTracks(): List<MusicBoxLocalTrackRow> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (!audioPermissionGranted()) return@withContext emptyList()
            LocalAudioLibrary.list(context).map { entry ->
                MusicBoxLocalTrackRow(
                    uri = entry.uri,
                    label = entry.displayName,
                    folder = entry.folder,
                    artist = entry.artist,
                    durationMs = entry.durationMs,
                )
            }
        }

    override fun audioPermissionGranted(): Boolean = system.audioPermissionGranted()

    override fun requestAudioPermission(): String {
        if (system.audioPermissionGranted()) return "music：已授权"
        // 运行时权限只有 Activity 能发起；这里的 context 是平板 Compose 的上下文（含 Activity）。
        val sent = MusicAudioAccess.request(context)
        actionNote =
            if (sent) {
                "正在请求读取本机音乐的权限…"
            } else {
                "这台设备弹不出权限对话框（可到系统设置里手动授权）"
            }
        return actionNote
    }

    override fun addTrack(fingerprint: String, uriOrPath: String): String {
        val result =
            if (uriOrPath.startsWith("content://") || uriOrPath.startsWith("file://")) {
                system.addTrackFromUri(fingerprint, uriOrPath)
            } else {
                system.addTrackFromPath(fingerprint, uriOrPath)
            }
        actionNote = result
        return result
    }

    override fun removeTrack(fingerprint: String, index: Int): String {
        val result = system.removeTrack(fingerprint, index)
        actionNote = result
        return result
    }

    override fun buildRecord(fingerprint: String): String {
        val result = system.buildRecord(fingerprint)
        actionNote = result
        return result
    }

    override fun deleteRecord(fingerprint: String): String {
        val result = system.deleteRecord(fingerprint)
        actionNote = result
        return result
    }

    override fun cycleMode(fingerprint: String): String {
        val result = system.cyclePlaybackMode(fingerprint)
        actionNote = result
        return result
    }

    override fun togglePreview(fingerprint: String): String {
        val current = system.arbiter.hologramBodyFingerprint
        // 开 / 关都走 `MusicBoxSystem`：全息实体、打开动画、贴图烘焙都在那里，
        // 这里只切仲裁状态会出现"眼睛亮了但没有球"。
        val note =
            if (current == fingerprint) {
                system.closeHologram(fingerprint)
            } else {
                system.openHologram(fingerprint)
            }
        actionNote = note
        return note
    }

    override fun selectBody(fingerprint: String): String {
        val result = system.selectBody(fingerprint)
        actionNote = result
        return result
    }

    companion object {
        /**
         * 一行眼睛图标的四态（设计 §7.2）。
         *
         * 判定顺序与 [MusicBoxSystem.openHologram] 的拒绝顺序一致（全息 > 已拾取 > 在天体唱片机上）：
         * 否则会出现"图标说可点、点下去被拒"的两套说法。同一颗既被拾取又在轨道上不可能发生
         * （拾取与上轨互斥），所以顺序只影响"两个都真时显示哪个"这种退化情况。
         *
         * @param fingerprint 天体指纹
         * @return 眼睛图标该画成哪一种
         */
        private fun previewStateOf(system: MusicBoxSystem, fingerprint: String): MusicBoxPreviewState =
            when {
                system.arbiter.hologramBodyFingerprint == fingerprint -> MusicBoxPreviewState.HOLOGRAM
                system.arbiter.takenBodyFingerprint == fingerprint -> MusicBoxPreviewState.TAKEN
                system.isInPlayer(fingerprint) -> MusicBoxPreviewState.IN_PLAYER
                else -> MusicBoxPreviewState.IN_LIBRARY
            }
    }
}
