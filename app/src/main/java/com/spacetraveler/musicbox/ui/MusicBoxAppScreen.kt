package com.spacetraveler.musicbox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletGroup
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.design.logPanelSize
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import com.spacetraveler.tablet.ui.tabletString
import kotlin.math.min
import kotlinx.coroutines.delay

/**
 * 平板「音乐盒」应用页：左 1/3 收藏天体列表，右 2/3 选中天体的唱片编辑。
 *
 * ## 这一页解决什么
 *
 * 唱片机的操作分散在三处（平板列表、唱片机上的铃铛、调试指令），**挑歌和生成唱片**
 * 只能在平板做：这是唯一能逐行读「这首叫什么、多长」的地方。
 *
 * ## 挑歌为什么在应用内做
 *
 * 2026-12-08 实测（BUG-0319）：从 Stage 拉起系统「选文件」界面会让平台桩 Activity 停止、
 * 窗口面被销毁、玩家被送回桌面 —— 整个空间场景消失，看起来就是"app 闪退"。
 * 所以挑歌改成面板内的本机音乐列表（`MediaStore.Audio`，需要读音乐权限），
 * **不再拉任何外部 Activity**。
 *
 * ## 为什么界面只认 [MusicBoxPanel]
 *
 * 这一页不 import `MusicBoxSystem` / `RecordStore` / `PlaybackArbiter`：那些是装配层与文件层。
 * 界面只画 [MusicBoxBodyRow]（一行就是一颗天体 + 它的唱片 + 草稿曲目），动作全部回调给
 * [MusicBoxPanel]。这样"宏开关关掉时整块消失"只是组合根传 `null`，不需要在每个控件里判空。
 *
 * ## 为什么状态是轮询而不是 Compose 状态
 *
 * 库 / 唱片 / 播放状态的所有者是领域层（`CelestialLibrary`、`PlaybackArbiter`），
 * 它们**不允许** import `androidx.compose.*`（见 `modular-decoupling.mdc`）。
 * 平板本来就是一帧一张贴图，这里按 [MusicBoxPanel.version] 每 250 ms 取一次快照，
 * 比把领域层改成 Compose 状态便宜得多，也不会因为重建面板丢状态。
 *
 * @param panel 音乐盒面板契约；`null` = 宏开关关闭（显示"未启用"而不是空白页）
 * @param onBack 返回平板主屏
 */
@Composable
fun MusicBoxAppScreen(panel: MusicBoxPanel?, onBack: () -> Unit) {
    // 面板状态的快照版本：领域层变了才更新（每 250 ms 取一次，够快也够省）。
    var version by remember(panel) { mutableLongStateOf(panel?.version ?: 0L) }
    LaunchedEffect(panel) {
        while (true) {
            version = panel?.version ?: 0L
            delay(POLL_INTERVAL_MS)
        }
    }
    val rows = remember(panel, version) { panel?.rows().orEmpty() }
    // 附近天体那一行（设计 §7.1）：随版本号刷新，与列表同一次轮询
    val nearby = remember(panel, version) { panel?.nearbyBody() }

    // 选中的天体：以指纹为键而不是行下标（行顺序按采集时间排，删除一行不会串位）。
    var selectedFingerprint by remember { mutableStateOf<String?>(null) }
    val selected = rows.firstOrNull { it.fingerprint == selectedFingerprint } ?: rows.firstOrNull()
    // 列表被清空 / 选中项被删掉时把选中键收敛到当前第一行，避免右侧永远空白。
    LaunchedEffect(rows.map { it.fingerprint }) {
        if (selected != null && selectedFingerprint != selected.fingerprint) {
            selectedFingerprint = selected.fingerprint
        }
    }

    var editingFingerprint by remember { mutableStateOf<String?>(null) }
    var editingText by remember { mutableStateOf("") }

    // 应用内选歌：本机音乐列表 + 权限状态。列表由适配层缓存，这里只保存一份快照。
    var picking by remember(panel, selected?.fingerprint) { mutableStateOf(false) }
    var localTracks by remember(panel, picking) { mutableStateOf<List<MusicBoxLocalTrackRow>?>(null) }
    var audioGranted by remember(panel) { mutableStateOf(false) }
    // 版本一变就同步一次（扫描结果 / 授权结果都发生在适配层，界面靠这条拿回来）。
    LaunchedEffect(panel, version, picking) {
        audioGranted = panel?.audioPermissionGranted() ?: false
    }
    LaunchedEffect(panel, picking, audioGranted) {
        localTracks = if (picking && audioGranted) panel?.localTracks().orEmpty() else null
    }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("唱片工作室")
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(
            title = tabletString(R.string.musicbox_title),
            onBack = onBack,
            trailing = if (rows.isEmpty()) null else "${rows.size}",
        )
        Spacer(modifier = Modifier.height(6.dp))

        if (panel == null) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = tabletString(R.string.musicbox_disabled),
                    fontSize = TabletMetrics.rowTitle,
                    color = TabletColors.textSecondary,
                )
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                BodyListColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    rows = rows,
                    nearby = nearby,
                    selectedFingerprint = selected?.fingerprint,
                    playingFingerprint = panel.playingFingerprint,
                    editingFingerprint = editingFingerprint,
                    editingText = editingText,
                    onEditingTextChange = { editingText = it },
                    onSelect = { fingerprint ->
                        selectedFingerprint = fingerprint
                        panel.selectBody(fingerprint)
                    },
                    onTogglePreview = { fingerprint -> panel.togglePreview(fingerprint) },
                    onStartRename = { row ->
                        editingFingerprint = row.fingerprint
                        editingText = row.displayName
                    },
                    onCommitRename = { fingerprint ->
                        panel.renameBody(fingerprint, editingText)
                        editingFingerprint = null
                    },
                    onCollectNearby = { panel.collectNearby() },
                )

                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(TabletColors.hairline))
                Spacer(modifier = Modifier.width(10.dp))

                RecordEditorColumn(
                    modifier = Modifier.weight(2f).fillMaxHeight(),
                    body = selected,
                    localTracks = localTracks,
                    audioPermissionGranted = audioGranted,
                    picking = picking,
                    onOpenPicker = {
                        picking = true
                        if (!panel.audioPermissionGranted()) panel.requestAudioPermission()
                    },
                    onClosePicker = { picking = false },
                    onRequestAudioPermission = { panel?.requestAudioPermission() },
                    onAddLocalTrack = { fingerprint, uri ->
                        panel?.addTrack(fingerprint, uri)
                        // 加完一首就收起列表：草稿行会立刻出现在曲目区，玩家能马上确认。
                        picking = false
                    },
                    onRemoveTrack = { fingerprint, index -> panel.removeTrack(fingerprint, index) },
                    onBuild = { panel.buildRecord(it) },
                    onDeleteRecord = { panel.deleteRecord(it) },
                    onCycleMode = { panel.cycleMode(it) },
                )
            }
        }

        if (selected?.canMakeRecord != false) {
            Spacer(modifier = Modifier.height(6.dp))
            TabletFooterNote(
                text = panel?.statusLine ?: tabletString(R.string.musicbox_select_hint),
                color = if (panel != null && rows.isNotEmpty()) TabletColors.textSecondary else TabletColors.textTertiary,
            )
        }
    }
}

/** 左列：收藏天体列表（图标 / 名字 / 改名 / 全息眼睛），顶部是「附近天体」收藏入口。 */
@Composable
private fun BodyListColumn(
    modifier: Modifier,
    rows: List<MusicBoxBodyRow>,
    nearby: MusicBoxNearbyRow?,
    selectedFingerprint: String?,
    playingFingerprint: String?,
    editingFingerprint: String?,
    editingText: String,
    onEditingTextChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onTogglePreview: (String) -> Unit,
    onStartRename: (MusicBoxBodyRow) -> Unit,
    onCommitRename: (String) -> Unit,
    onCollectNearby: () -> Unit,
) {
    Column(modifier = modifier) {
        // 「附近天体：X [收藏]」（设计 §7.1）：只在附近**真的可收藏**时出现（装配层已判过距离）。
        // 放在列表标题之上：空库时它是唯一能做的事，必须一眼看到，不能被"还没有收藏天体"挡住。
        if (nearby != null) {
            NearbyBodyBanner(nearby = nearby, onCollect = onCollectNearby)
            Spacer(modifier = Modifier.height(6.dp))
        }
        SectionTitle(tabletString(R.string.musicbox_bodies))
        Spacer(modifier = Modifier.height(4.dp))
        if (rows.isEmpty()) {
            Text(
                text = tabletString(R.string.musicbox_no_bodies),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            return@Column
        }
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            rows.forEach { row ->
                BodyRow(
                    row = row,
                    selected = row.fingerprint == selectedFingerprint,
                    playing = row.fingerprint == playingFingerprint,
                    editing = row.fingerprint == editingFingerprint,
                    editingText = editingText,
                    onEditingTextChange = onEditingTextChange,
                    onClick = { onSelect(row.fingerprint) },
                    onTogglePreview = { onTogglePreview(row.fingerprint) },
                    onStartRename = { onStartRename(row) },
                    onCommitRename = { onCommitRename(row.fingerprint) },
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

/**
 * 左列顶部的「附近天体」横幅（设计 §7.1）。
 *
 * 三种状态各自可读：**能收藏**（实心按钮）、**已收藏**（灰字，不重复收藏）、
 * **太远**（装配层返回 `null`，这一行根本不出现 —— 不画一个点了会被拒的按钮）。
 *
 * @param nearby 装配层判过距离的那一行
 * @param onCollect 点「收藏」：交给装配层造档案并入收藏库
 */
@Composable
private fun NearbyBodyBanner(nearby: MusicBoxNearbyRow, onCollect: () -> Unit) {
    Row(
        // 40 dp：容得下 36 dp 的 `TabletButton`（见 `TabletMetrics.buttonHeight`），
        // 比列表行（48 dp）矮一档，避免这一行抢走列表的视觉权重。
        modifier = Modifier.fillMaxWidth().height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tabletString(R.string.musicbox_nearby_body, nearby.label),
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textPrimary,
                fontWeight = FontWeight(600),
                maxLines = 1,
            )
            Text(
                text = tabletString(R.string.musicbox_nearby_altitude, nearby.altitudeText),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        if (nearby.collected) {
            Text(
                text = tabletString(R.string.musicbox_nearby_collected),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        } else {
            TabletButton(
                label = tabletString(R.string.musicbox_nearby_collect),
                style = TabletButtonStyle.PROMINENT,
                onClick = onCollect,
            )
        }
    }
    TabletHairline()
}

/** 左列的一行：行星图标 + 名字（或改名输入框）+ 铅笔 + 眼睛。 */
@Composable
private fun BodyRow(
    row: MusicBoxBodyRow,
    selected: Boolean,
    playing: Boolean,
    editing: Boolean,
    editingText: String,
    onEditingTextChange: (String) -> Unit,
    onClick: () -> Unit,
    onTogglePreview: () -> Unit,
    onStartRename: () -> Unit,
    onCommitRename: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(if (selected) TabletColors.surfaceElevated else Color.Transparent)
                .border(width = 1.dp, color = if (selected) TabletColors.cardStroke else Color.Transparent, shape = shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 「已经做成天体唱片」标记：行最左侧一个光盘图标。
        // 占位固定 16 dp（没唱片的行留空），这样两行的天体图标与文字仍然对齐。
        Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (row.hasRecord) RecordDiscBadge(modifier = Modifier.size(14.dp))
        }
        Spacer(modifier = Modifier.width(6.dp))
        BodyIcon(row, modifier = Modifier.size(30.dp))
        Spacer(modifier = Modifier.width(8.dp))
        if (editing) {
            BasicTextField(
                modifier =
                    Modifier.weight(1f)
                        .background(TabletColors.surface, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                value = editingText,
                onValueChange = onEditingTextChange,
                singleLine = true,
                textStyle = TextStyle(color = TabletColors.textPrimary, fontSize = TabletMetrics.rowValue),
                cursorBrush = SolidColor(TabletColors.accent),
                decorationBox = { inner ->
                    if (editingText.isEmpty()) {
                        Text(
                            text = tabletString(R.string.musicbox_name_hint),
                            fontSize = TabletMetrics.rowValue,
                            color = TabletColors.textTertiary,
                        )
                    }
                    inner()
                },
            )
            Spacer(modifier = Modifier.width(4.dp))
            GlyphButton(text = tabletString(R.string.musicbox_ok), onClick = onCommitRename)
        } else {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.displayName,
                    fontSize = TabletMetrics.rowValue,
                    color = TabletColors.textPrimary,
                    fontWeight = FontWeight(if (playing) 600 else 400),
                )
                Text(
                    text = row.sizeLabel,
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
            }
            GlyphButton(text = "✎", onClick = onStartRename)
            Spacer(modifier = Modifier.width(2.dp))
            // 眼睛四态（设计 §7.2）：`IN_PLAYER` / `TAKEN` 点了必被拒，所以画成灰的；
            // 仍然可点 —— 点下去状态栏会给拒因，比"点了没反应"更容易理解。
            val preview = row.previewState
            GlyphButton(
                text = if (preview == MusicBoxPreviewState.HOLOGRAM) "◉" else "◌",
                color =
                    when (preview) {
                        MusicBoxPreviewState.HOLOGRAM -> TabletColors.accent
                        MusicBoxPreviewState.IN_LIBRARY -> TabletColors.textSecondary
                        MusicBoxPreviewState.TAKEN, MusicBoxPreviewState.IN_PLAYER -> TabletColors.textTertiary
                    },
                onClick = onTogglePreview,
            )
        }
    }
}

/** 右列：选中天体的唱片编辑（曲目 / 模式 / 生成 / 删除）。 */
@Composable
private fun RecordEditorColumn(
    modifier: Modifier,
    body: MusicBoxBodyRow?,
    localTracks: List<MusicBoxLocalTrackRow>?,
    audioPermissionGranted: Boolean,
    picking: Boolean,
    onOpenPicker: () -> Unit,
    onClosePicker: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onAddLocalTrack: (String, String) -> Unit,
    onRemoveTrack: (String, Int) -> Unit,
    onBuild: (String) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onCycleMode: (String) -> Unit,
) {
    if (body != null && !body.canMakeRecord) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = tabletString(R.string.musicbox_special_body),
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textSecondary,
            )
        }
        return
    }
    Column(modifier = modifier) {
        if (body == null) {
            Text(
                text = tabletString(R.string.musicbox_select_hint),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            return@Column
        }
        Row(modifier = Modifier.fillMaxWidth().height(TabletMetrics.navBarHeight), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = body.displayName,
                fontSize = TabletMetrics.titlePage,
                color = TabletColors.textPrimary,
                fontWeight = FontWeight(600),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = body.sizeLabel, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text =
                    if (body.hasRecord) {
                        "${tabletString(R.string.musicbox_record_ready)} · ${body.recordBytesLabel}"
                    } else {
                        tabletString(R.string.musicbox_record_none)
                    },
                fontSize = TabletMetrics.caption,
                color = if (body.hasRecord) TabletColors.success else TabletColors.textTertiary,
            )
        }

        // 曲目区 / 本机音乐区二选一：选歌时整块换成列表，避免两列滚动条互相抢高度。
        val trackScroll = rememberScrollState()
        val scroll = if (picking) Modifier else Modifier.verticalScroll(trackScroll)
        Column(modifier = Modifier.fillMaxWidth().weight(1f).then(scroll)) {
            if (picking) {
                LocalTrackPicker(
                    tracks = localTracks,
                    audioPermissionGranted = audioPermissionGranted,
                    onRequestPermission = onRequestAudioPermission,
                    onPick = { uri -> onAddLocalTrack(body.fingerprint, uri) },
                    onClose = onClosePicker,
                )
            } else {
                SectionTitle(tabletString(R.string.musicbox_tracks))
                Spacer(modifier = Modifier.height(4.dp))
                if (body.tracks.isEmpty()) {
                    Text(
                        text = tabletString(R.string.musicbox_no_tracks),
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.textTertiary,
                    )
                } else {
                    TabletGroup {
                        body.tracks.forEachIndexed { index, track ->
                            if (index > 0) TabletHairline()
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .height(TabletMetrics.rowHeight)
                                        .padding(horizontal = TabletMetrics.cardPadding),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "%02d".format(index + 1),
                                    fontSize = TabletMetrics.caption,
                                    color = TabletColors.textTertiary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    modifier = Modifier.weight(1f),
                                    text = track.title,
                                    fontSize = TabletMetrics.rowTitle,
                                    color = TabletColors.textPrimary,
                                )
                                Text(
                                    text = track.durationLabel,
                                    fontSize = TabletMetrics.caption,
                                    color = TabletColors.textSecondary,
                                )
                                if (!body.hasRecord) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    GlyphButton(
                                        text = "✕",
                                        color = TabletColors.danger,
                                        onClick = { onRemoveTrack(body.fingerprint, index) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 播放模式：点一次切一次（单曲 → 随机 → 折返），与唱片文件里的值同源。
        TabletGroup {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .height(TabletMetrics.rowHeight)
                        .clickable { onCycleMode(body.fingerprint) }
                        .padding(horizontal = TabletMetrics.cardPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = tabletString(R.string.musicbox_mode), fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
                Spacer(modifier = Modifier.weight(1f))
                Text(text = modeLabel(body.mode), fontSize = TabletMetrics.rowValue, color = TabletColors.textSecondary)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabletButton(
                label =
                    if (picking) {
                        tabletString(R.string.musicbox_local_close)
                    } else {
                        tabletString(R.string.musicbox_add_music)
                    },
                style = TabletButtonStyle.SECONDARY,
                enabled = !body.hasRecord,
                onClick = { if (picking) onClosePicker() else onOpenPicker() },
            )
            Spacer(modifier = Modifier.weight(1f))
            if (body.hasRecord) {
                TabletButton(
                    label = tabletString(R.string.musicbox_delete_record),
                    style = TabletButtonStyle.DESTRUCTIVE,
                    onClick = { onDeleteRecord(body.fingerprint) },
                )
            }
            TabletButton(
                label = tabletString(R.string.musicbox_build_record),
                style = TabletButtonStyle.PROMINENT,
                enabled = !body.hasRecord && body.tracks.isNotEmpty(),
                onClick = { onBuild(body.fingerprint) },
            )
        }
    }
}

/**
 * 应用内选歌列表（「添加音乐」展开的那一块）。
 *
 * ## 为什么不拉系统「选文件」界面
 *
 * 2026-12-08 实测（BUG-0319）：从 Stage 拉起 `DocumentsUI` 会让平台桩 Activity 停止、
 * 窗口面被销毁、用户被送回桌面 —— 整个空间场景消失，玩家看到的是"闪退"。
 * 所以列表必须画在自己的面板里，点一首直接加入草稿。
 *
 * @param tracks 本机音频（适配层已按"最近添加"排好）
 * @param audioPermissionGranted `false` 时只显示授权按钮：没有权限时查询会安静返回 0 行，
 *   直接显示"没有音乐"会误导玩家
 * @param onRequestPermission 去要读音乐权限
 * @param onPick 选中一首（参数是 `content://` 地址）
 * @param onClose 收起列表
 */
@Composable
private fun LocalTrackPicker(
    tracks: List<MusicBoxLocalTrackRow>?,
    audioPermissionGranted: Boolean,
    onRequestPermission: () -> Unit,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(TabletMetrics.rowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(tabletString(R.string.musicbox_local_title))
        Spacer(modifier = Modifier.weight(1f))
        GlyphButton(text = "✕", onClick = onClose)
    }
    Spacer(modifier = Modifier.height(4.dp))
    when {
        !audioPermissionGranted -> {
            Text(
                text = tabletString(R.string.musicbox_local_need_permission),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            TabletButton(
                label = tabletString(R.string.musicbox_local_grant),
                style = TabletButtonStyle.PROMINENT,
                onClick = onRequestPermission,
            )
        }
        tracks == null -> Text(text = "…", color = TabletColors.textSecondary, fontSize = TabletMetrics.rowTitle)
        tracks.isEmpty() -> {
            Text(
                text = tabletString(R.string.musicbox_local_empty),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        else -> {
            var path by remember { mutableStateOf("") }
            var query by remember(path) { mutableStateOf("") }
            val folder = remember(tracks, path) { AudioFolder(tracks, path) }
            val files = remember(folder, query) { folder.search(query) }
            val listState = rememberLazyListState()
            LaunchedEffect(path, query) { listState.scrollToItem(0) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (path.isNotEmpty()) {
                    GlyphButton(text = "↑", onClick = { path = path.substringBeforeLast('/', "") })
                    GlyphButton(text = "/", onClick = { path = "" })
                }
                Text(text = "/$path", color = TabletColors.textSecondary, fontSize = TabletMetrics.caption)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f).background(TabletColors.surface, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    textStyle = TextStyle(color = TabletColors.textPrimary, fontSize = TabletMetrics.rowValue),
                    cursorBrush = SolidColor(TabletColors.accent),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text(text = tabletString(R.string.musicbox_search_files),
                                color = TabletColors.textTertiary, fontSize = TabletMetrics.caption)
                        }
                        inner()
                    },
                )
                if (query.isNotEmpty()) GlyphButton(text = "✕", onClick = { query = "" })
            }
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                if (query.isBlank()) {
                    items(folder.children) { name ->
                        Row(
                            Modifier.fillMaxWidth().height(TabletMetrics.rowHeight)
                                .clickable { path = if (path.isEmpty()) name else "$path/$name" }
                                .padding(horizontal = TabletMetrics.cardPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "›  $name/", fontSize = TabletMetrics.rowTitle, color = TabletColors.accent)
                        }
                        TabletHairline()
                    }
                } else if (files.isEmpty()) {
                    item {
                        Text(text = tabletString(R.string.musicbox_no_match),
                            color = TabletColors.textTertiary, fontSize = TabletMetrics.caption)
                    }
                }
                items(files, key = { it.uri }) { track ->
                    TabletHairline()
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(TabletMetrics.rowHeight)
                                .clickable { onPick(track.uri) }
                                .padding(horizontal = TabletMetrics.cardPadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.label,
                                fontSize = TabletMetrics.rowTitle,
                                color = TabletColors.textPrimary,
                            )
                            val artist = track.artist
                            if (!artist.isNullOrBlank()) {
                                Text(
                                    text = artist,
                                    fontSize = TabletMetrics.caption,
                                    color = TabletColors.textTertiary,
                                )
                            }
                        }
                        Text(
                            text = track.durationLabel,
                            fontSize = TabletMetrics.caption,
                            color = TabletColors.textSecondary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        GlyphButton(
                            text = tabletString(R.string.musicbox_local_add),
                            color = TabletColors.accent,
                            onClick = { onPick(track.uri) },
                        )
                    }
                }
            }
        }
    }
}

/** 播放模式文案（与需求里的三种模式一一对应）。 */
@Composable
private fun modeLabel(mode: RecordPlaybackMode): String =
    when (mode) {
        RecordPlaybackMode.SINGLE_LOOP -> tabletString(R.string.musicbox_mode_single)
        RecordPlaybackMode.SHUFFLE -> tabletString(R.string.musicbox_mode_shuffle)
        RecordPlaybackMode.PING_PONG_ALL -> tabletString(R.string.musicbox_mode_pingpong)
    }

/** 一行小节的标题（例如「天体」「曲目」）。 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = TabletMetrics.rowTitle,
        color = TabletColors.textSecondary,
        fontWeight = FontWeight(600),
    )
}

/** 小号文字按钮（铅笔 / 眼睛 / 删除曲目），触摸区做成 28 dp 方块。 */
@Composable
private fun GlyphButton(
    text: String,
    color: Color = TabletColors.textSecondary,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier.size(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = TabletMetrics.rowValue, color = color)
    }
}

/** 自动烘焙的天体图标（列表行缩略图）。 */
@Composable
private fun BodyIcon(row: MusicBoxBodyRow, modifier: Modifier) {
    val state = produceState<ImageBitmap?>(null, row.fingerprint, row.recordId) {
        value = null
        val pixels = row.loadIcon(ICON_PIXELS) ?: return@produceState
        value = Bitmap.createBitmap(pixels, ICON_PIXELS, ICON_PIXELS, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val bitmap = state.value
    if (bitmap == null) {
        Box(modifier = modifier.clip(CircleShape).background(TabletColors.surfaceElevated))
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = modifier.clip(CircleShape),
        )
    }
}

/** 图标边长（像素）：列表里画 30 dp，128 px 已有 4 倍余量且烘焙够快。 */
private const val ICON_PIXELS = 128

/**
 * 行左侧的「已做成天体唱片」光盘标记。
 *
 * 为什么用 Canvas 画而不是一个 emoji / 特殊字符：`💿` 这类字形依赖系统字体，
 * 一体机上缺字形就会变成豆腐块；这里三个圆环在任何字体下都一样。
 *
 * @param modifier 尺寸由调用方给（当前 14 dp）
 * @param color 线色；默认用强调色（与"已有唱片"的状态文字同色）
 */
@Composable
private fun RecordDiscBadge(
    modifier: Modifier = Modifier,
    color: Color = TabletColors.accent,
) {
    Canvas(modifier = modifier) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        // 外缘：唱片边缘
        drawCircle(color = color, radius = radius * 0.92f, center = center, style = Stroke(width = radius * 0.22f))
        // 中心孔：一眼区分"光盘"与"普通圆环"
        drawCircle(color = color, radius = radius * 0.18f, center = center)
        // 一道高光弧：读作"盘面的音轨"
        drawArc(
            color = color.copy(alpha = 0.5f),
            startAngle = 205f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = Offset(center.x - radius * 0.58f, center.y - radius * 0.58f),
            size = Size(radius * 1.16f, radius * 1.16f),
            style = Stroke(width = radius * 0.13f),
        )
    }
}

/** 面板快照轮询间隔（毫秒）：领域层没有 Compose 状态，靠它发现"外面改了"。 */
private const val POLL_INTERVAL_MS = 250L
