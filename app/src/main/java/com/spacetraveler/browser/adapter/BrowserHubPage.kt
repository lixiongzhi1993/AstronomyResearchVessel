package com.spacetraveler.browser.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserSessionState
import com.spacetraveler.browser.RemoteDrive
import com.spacetraveler.browser.RemoteDriveKind
import com.spacetraveler.browser.RemoteEntry
import com.spacetraveler.browser.parentRemotePath
import com.spacetraveler.media.MediaProjection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「流媒体播放」内置页：本机视频 + 网络磁盘（SMB / WebDAV）。
 *
 * ## 它是浏览器里的**原生页**，不是网页
 *
 * 需求原话是"点击后打开本地视频播放器的 web 页面"。做成原生页的三个原因：
 *
 * 1. 要调 `MediaStore` 与 SMB/WebDAV 客户端，这些都在原生化后一层；
 * 2. 要"点一行 → 交给空间播放器"，网页做不到（除非再架一层 JS 桥）；
 * 3. 出错时（没权限 / 连不上 NAS）能给出准确的失败原因，网页只会是一片白。
 *
 * 对玩家而言它仍是"浏览器里的一个页面"：地址栏清空、标签行仍在上方、能回首页。
 *
 * ## 三个区各自负责一件事
 *
 * | 区 | 数据来源 | 失败形态 |
 * | --- | --- | --- |
 * | 本机视频 | `MediaStore` | 空列表 + "怎么放进去"的提示 |
 * | 网络磁盘（已保存） | `RemoteDriveStore` | 一条坏配置不影响其它条 |
 * | 磁盘浏览 | `RemoteMediaClient` | 显示具体 HTTP / SMB 错误，不留空白 |
 *
 * @param state 浏览器状态（写提示用）
 * @param onPlay 用户点了某个视频：把地址交给播放器
 */
@Composable
fun BrowserHubPage(
    state: BrowserSessionState,
    onPlay: (url: String, projection: MediaProjection, title: String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { RemoteDriveStore(context) }
    var localVideos by remember { mutableStateOf<List<LocalVideoEntry>?>(null) }
    var drives by remember { mutableStateOf(store.list()) }
    var refreshKey by remember { mutableStateOf(0) }
    var browsing by remember { mutableStateOf<RemoteDrive?>(null) }
    var adding by remember { mutableStateOf(false) }
    // 13 起列本机视频要读媒体权限；没有这条权限时查询返回 0 行（不报错），
    // 所以这里必须先判权限，否则页面会稳定地显示"本机没有找到视频"。
    var videosReadable by remember { mutableStateOf(MediaPermission.isGranted(context)) }

    // 权限结果由 LaunchActivity 转发回来；离开本页时取消订阅（唯一订阅者）。
    DisposableEffect(context) {
        MediaPermission.setResultHandler { granted -> videosReadable = granted }
        onDispose { MediaPermission.setResultHandler(null) }
    }

    // 第一次进本页时主动要一次权限。只在"还没授权"时发，避免每次重组都弹窗。
    LaunchedEffect(Unit) {
        if (!videosReadable) MediaPermission.request(context)
    }

    // 读媒体库要跨进程（`ContentResolver`），放 IO 线程；主线程只接结果。
    LaunchedEffect(refreshKey, videosReadable) {
        localVideos = if (videosReadable) withContext(Dispatchers.IO) { LocalVideoLibrary.list(context) } else null
    }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(BrowserTheme.paper)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "流媒体播放",
                color = BrowserTheme.ink,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(modifier = Modifier.weight(1f))
            // 权限可能是在系统设置里刚改的，所以每次刷新都重新读一遍实际授权状态，
            // 不能只信本地缓存（否则撤销/授予之后必须重开页面才能生效）。
            HubActionButton(label = "刷新") {
                videosReadable = MediaPermission.isGranted(context)
                refreshKey += 1
            }
        }

        // ---- 本机视频 ----
        HubSectionTitle("本机视频")
        val videos = localVideos
        when {
            !videosReadable -> {
                HubHint("需要「视频」读取权限才能列出本机视频")
                HubActionButton(label = "授权") {
                    // 已经授权（例如刚在系统设置里打开）时 request() 不会再发请求，
                    // 就地刷新状态，避免按钮看起来没反应。
                    if (!MediaPermission.request(context)) {
                        videosReadable = MediaPermission.isGranted(context)
                        refreshKey += 1
                    }
                }
            }
            videos == null ->
                HubHint("正在读取本机视频…")
            videos.isEmpty() -> {
                HubHint("本机没有找到视频")
                HubHint("把视频放到设备的 Movies 目录后系统会自动索引（模拟器：adb push 到 /sdcard/Movies）")
            }
            else ->
                videos.forEach { entry ->
                    HubRow(
                        title = entry.displayName,
                        subtitle = "${formatDuration(entry.durationMs)} · ${formatBytes(entry.sizeBytes)}",
                        actions = playActions { projection ->
                            onPlay(entry.uri, projection, entry.displayName)
                        },
                    )
                }
        }

        HairlineDivider()

        // ---- 网络磁盘 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HubSectionTitle("网络磁盘（SMB / WebDAV）")
            Box(modifier = Modifier.weight(1f))
            HubActionButton(label = if (adding) "取消添加" else "添加") { adding = !adding }
        }

        if (adding) {
            AddDriveForm(
                onCancel = { adding = false },
                onAdd = { kind, endpoint, username, password, label ->
                    val created = store.create(kind, endpoint, username, password, label)
                    if (created == null) {
                        state.setNotice("地址无效：请填写形如 smb://nas/share 或 https://nas/dav 的地址")
                    } else {
                        store.save(created)
                        drives = store.list()
                        adding = false
                        state.setNotice("已添加网络磁盘「${created.label}」")
                    }
                },
            )
        }

        val current = browsing
        if (current == null) {
            if (drives.isEmpty()) {
                HubHint("还没有添加网络磁盘。添加一台 NAS 或 Windows 共享后，可以在这里浏览目录直接播放。")
            } else {
                drives.forEach { drive ->
                    HubRow(
                        title = drive.label,
                        subtitle = "${drive.kindLabel} · ${drive.endpoint}",
                        actions =
                            listOf(
                                "浏览" to { browsing = drive },
                                "删除" to {
                                    store.remove(drive.id)
                                    drives = store.list()
                                },
                            ),
                    )
                }
            }
        } else {
            RemoteBrowseView(
                drive = current,
                onBack = { browsing = null },
                onPlay = onPlay,
            )
        }
    }
}

/**
 * 三个投影按钮的动作列表。
 *
 * 每行都是同一组（3D / 180° 3D / 全景）：用户点哪个就按哪个投影播。
 * 抽成函数是为了让"本机视频"与"网络磁盘视频"两处**必然一致** ——
 * 两处各写一份的典型漂移是"网络磁盘少了 180° 3D"。
 */
private fun playActions(onChoose: (MediaProjection) -> Unit): List<Pair<String, () -> Unit>> =
    listOf(
        "3D" to { onChoose(MediaProjection.FLAT_SBS) },
        "180° 3D" to { onChoose(MediaProjection.PANORAMA_180_SBS) },
        "全景" to { onChoose(MediaProjection.PANORAMA_360) },
    )

/** 添加网络磁盘的表单（地址 / 名字 / 账号 / 口令）。 */
@Composable
private fun AddDriveForm(
    onCancel: () -> Unit,
    onAdd: (RemoteDriveKind, String, String, String, String) -> Unit,
) {
    var kind by remember { mutableStateOf(RemoteDriveKind.WEBDAV) }
    var endpoint by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BrowserTheme.surface)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteDriveKind.entries.forEach { option ->
                HubActionButton(
                    label = option.kindLabelText(),
                    emphasis = kind == option,
                ) { kind = option }
            }
        }
        SearchField(
            value = endpoint,
            onValueChange = { endpoint = it },
            onSearch = {},
            placeholder = {
                Text(
                    text =
                        if (kind == RemoteDriveKind.SMB) {
                            "smb://192.168.1.10/share"
                        } else {
                            "https://192.168.1.10:5006/dav"
                        },
                    color = BrowserTheme.inkTertiary,
                    fontSize = 15.sp,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        SearchField(
            value = label,
            onValueChange = { label = it },
            onSearch = {},
            placeholder = { Text(text = "显示名（可留空）", color = BrowserTheme.inkTertiary, fontSize = 15.sp) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(modifier = Modifier.weight(1f)) {
                SearchField(
                    value = username,
                    onValueChange = { username = it },
                    onSearch = {},
                    placeholder = { Text(text = "账号", color = BrowserTheme.inkTertiary, fontSize = 15.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                SearchField(
                    value = password,
                    onValueChange = { password = it },
                    onSearch = {},
                    placeholder = { Text(text = "口令", color = BrowserTheme.inkTertiary, fontSize = 15.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HubActionButton(label = "保存", emphasis = true) {
                onAdd(kind, endpoint, username, password, label)
            }
            HubActionButton(label = "取消", onClick = onCancel)
        }
        HubHint("口令只存在本机应用私有配置里，不写日志、不上传。")
    }
}

/** 浏览一台网络磁盘：目录列表 + 上一级 + 视频播放。 */
@Composable
private fun RemoteBrowseView(
    drive: RemoteDrive,
    onBack: () -> Unit,
    onPlay: (String, MediaProjection, String) -> Unit,
) {
    var currentPath by remember(drive.id) { mutableStateOf(drive.rootPath.ifBlank { "/" }) }
    var entries by remember(drive.id) { mutableStateOf<List<RemoteEntry>?>(null) }
    var error by remember(drive.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(drive.id, currentPath) {
        entries = null
        error = null
        val result =
            withContext(Dispatchers.IO) {
                // 列目录用短连接：读完就关，不在后台挂一条 NAS 会话。
                RemoteMediaClient.of(drive).use { client -> client.list(currentPath) }
            }
        result
            .onSuccess { entries = it }
            .onFailure {
                error = "${it.javaClass.simpleName}: ${it.message}"
                entries = emptyList()
            }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HubActionButton(label = "← 磁盘列表", onClick = onBack)
            parentRemotePath(currentPath)?.let { parent ->
                HubActionButton(label = "上一级") { currentPath = parent }
            }
            Text(
                text = "${drive.label} $currentPath",
                color = BrowserTheme.inkSecondary,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
        }

        val failure = error
        val list = entries
        when {
            list == null -> HubHint("正在读取目录…")
            failure != null ->
                Text(text = "打不开：$failure", color = BrowserTheme.danger, fontSize = 14.sp)
            list.isEmpty() -> HubHint("这个目录里没有东西")
            else ->
                list.forEach { entry ->
                    if (entry.isDirectory) {
                        HubRow(
                            title = "▸ ${entry.name}",
                            subtitle = "目录",
                            actions = listOf("进入" to { currentPath = entry.path }),
                        )
                    } else if (entry.isVideo) {
                        HubRow(
                            title = entry.name,
                            subtitle = formatBytes(entry.sizeBytes),
                            actions =
                                playActions { projection ->
                                    // 交给代理：播放器只认 http(s)，认证与 Range 都在代理里做。
                                    onPlay(
                                        RemoteMediaProxy.urlFor(drive, entry),
                                        projection,
                                        entry.name,
                                    )
                                },
                        )
                    } else {
                        HubRow(
                            title = entry.name,
                            subtitle = formatBytes(entry.sizeBytes),
                            actions = emptyList(),
                        )
                    }
                }
        }
    }
}

/** 一行：左边名字与副标题，右边若干动作按钮。 */
@Composable
private fun HubRow(title: String, subtitle: String, actions: List<Pair<String, () -> Unit>>) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BrowserTheme.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, color = BrowserTheme.ink, fontSize = 16.sp)
            Text(text = subtitle, color = BrowserTheme.inkTertiary, fontSize = 13.sp)
        }
        actions.forEach { (label, action) ->
            HubActionButton(label = label, onClick = action)
        }
    }
}

/** 小动作按钮（`emphasis` = 这一步是主操作：强调色实底 + 白字）。 */
@Composable
private fun HubActionButton(label: String, emphasis: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier =
            Modifier.height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (emphasis) BrowserTheme.accent else BrowserTheme.sunken)
                .clickable { onClick() }
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (emphasis) BrowserTheme.onAccent else BrowserTheme.ink,
            fontSize = 15.sp,
        )
    }
}

/** 小节标题。 */
@Composable
private fun HubSectionTitle(text: String) {
    Text(
        text = text,
        color = BrowserTheme.inkSecondary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
    )
}

/** 一行说明（空列表 / 加载中 / 用法提示）。 */
@Composable
private fun HubHint(text: String) {
    Text(text = text, color = BrowserTheme.inkTertiary, fontSize = 13.sp)
}

/** 协议名的界面写法（与 `RemoteDrive.kindLabel` 同源，供表单里的类型开关用）。 */
private fun RemoteDriveKind.kindLabelText(): String =
    when (this) {
        RemoteDriveKind.WEBDAV -> "WebDAV"
        RemoteDriveKind.SMB -> "SMB"
    }
