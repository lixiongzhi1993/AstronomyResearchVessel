package com.spacetraveler.browser.adapter

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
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
import com.spacetraveler.browser.importDriveAddress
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
    notice: String?,
    network: Boolean,
    selectNetwork: (Boolean) -> Unit,
    state: BrowserSessionState,
    onPlay: (url: String, projection: MediaProjection, title: String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { RemoteDriveStore(context) }
    var localVideos by remember { mutableStateOf<List<LocalVideoEntry>?>(null) }
    var drives by remember { mutableStateOf(store.list()) }
    var refreshKey by remember { mutableStateOf(0) }
    var browsing by remember { mutableStateOf<RemoteDrive?>(null) }
    var editing by remember { mutableStateOf<RemoteDrive?>(null) }
    var adding by remember { mutableStateOf(false) }
    // 13 起列本机视频要读媒体权限；没有这条权限时查询返回 0 行（不报错），
    // 所以这里必须先判权限，否则页面会稳定地显示"本机没有找到视频"。
    var videosReadable by remember { mutableStateOf(MediaPermission.isGranted(context)) }

    // 权限结果由 LaunchActivity 转发回来；离开本页时取消订阅（唯一订阅者）。
    DisposableEffect(context) {
        MediaPermission.setResultHandler { granted -> videosReadable = granted }
        onDispose { MediaPermission.setResultHandler(null) }
    }

    // 读媒体库要跨进程（`ContentResolver`），放 IO 线程；主线程只接结果。
    LaunchedEffect(refreshKey, videosReadable, network) {
        if (network) return@LaunchedEffect
        localVideos = if (videosReadable) withContext(Dispatchers.IO) { LocalVideoLibrary.list(context) } else null
    }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(BrowserTheme.paper)

                .padding(horizontal = 40.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "媒体库",
                color = BrowserTheme.ink,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Action("本机视频", !network) { selectNetwork(false) }
            Action("网络磁盘", network) { selectNetwork(true) }
            Box(modifier = Modifier.weight(1f))
            if (!network) {
                Action("刷新列表") {
                    videosReadable = MediaPermission.isGranted(context)
                    refreshKey += 1
                }
            } else if (browsing == null && !adding && drives.isNotEmpty()) {
                Action("添加网络磁盘", true) { editing = null; adding = true }
            }
        }
        if (!network) {
            val videos = localVideos
            when {
                !videosReadable -> LibraryWelcome(false, "查看本机视频", "允许访问视频后，可在这里选择播放方式。") {
                    Action("允许读取视频", true) {
                        if (!MediaPermission.request(context)) videosReadable = MediaPermission.isGranted(context)
                    }
                }
                videos == null -> HubHint("正在读取本机视频…")
                videos.isEmpty() -> LibraryWelcome(false, "本机暂无视频", "将视频放入设备的 Movies 文件夹，然后刷新列表。") {
                    Action("浏览网络磁盘", true) { selectNetwork(true) }
                }
                else -> {
                    var filter by remember { mutableStateOf("") }
                    val matches = remember(filter, videos) {
                        videos.filter { it.displayName.contains(filter.trim(), ignoreCase = true) }
                    }
                    SearchField(value = filter, onValueChange = { filter = it }, onSearch = { filter = it },
                        placeholder = { Text("按文件名搜索 · 共 ${videos.size} 个视频", color = BrowserTheme.inkSecondary) },
                        modifier = Modifier.fillMaxWidth())
                    if (matches.isEmpty()) HubHint("没有匹配的视频，请更换关键词。")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(matches, key = { it.uri }) { entry ->
                            HubRow(
                                title = entry.displayName,
                                subtitle = "${formatDuration(entry.durationMs)} · ${formatBytes(entry.sizeBytes)}",
                                actions = playActions { projection -> onPlay(entry.uri, projection, entry.displayName) },
                            )
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) library@{
                notice?.let { HubHint(it) }
                if (adding) {
                    AddDriveForm(
                        original = editing,
                        store = store,
                        onCancel = { adding = false; editing = null },
                        onSave = { drive ->
                            store.save(drive, editing?.id)
                            drives = store.list()
                            adding = false
                            editing = null
                            state.setNotice("已保存网络磁盘「${drive.label}」")
                        },
                    )
                }

                if (adding) return@library
                val current = browsing
                if (current == null) {
                    if (drives.isEmpty()) {
                        LibraryWelcome(true, "连接网络磁盘", "添加 SMB 共享或 WebDAV 地址，直接浏览和播放网络视频。") {
                            Action("添加网络磁盘", true) { editing = null; adding = true }
                        }
                    } else {
                        drives.forEach { drive ->
                            HubRow(
                                title = drive.label,
                                subtitle = "${drive.kindLabel} · ${drive.endpoint}",
                                actions =
                                    listOf(
                                        "浏览" to { browsing = drive },
                                        "编辑" to { editing = drive; adding = true },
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
    }
}

@Composable
private fun LibraryWelcome(network: Boolean, title: String, detail: String, action: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 370.dp).clip(RoundedCornerShape(24.dp))
        .background(BrowserTheme.surface).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        LibraryIcon(network)
        Text(title, fontSize = 25.sp, color = BrowserTheme.ink, fontWeight = FontWeight.SemiBold)
        HubHint(detail)
        action()
    }
}

private fun playActions(onChoose: (MediaProjection) -> Unit): List<Pair<String, () -> Unit>> =
    viewingModes.map { (label, mode) -> label to { onChoose(mode) } }

@Composable
private fun AddDriveForm(
    onCancel: () -> Unit,
    original: RemoteDrive?,
    store: RemoteDriveStore,
    onSave: (RemoteDrive) -> Unit,
) {
    val context = LocalContext.current
    var importHint by remember { mutableStateOf("可从系统剪贴板导入 SMB 或 WebDAV 地址，账号密码需另填。") }
    var kind by remember { mutableStateOf(original?.kind ?: RemoteDriveKind.WEBDAV) }
    var endpoint by remember { mutableStateOf(original?.endpoint.orEmpty()) }
    var label by remember { mutableStateOf(original?.label.orEmpty()) }
    var username by remember { mutableStateOf(original?.username.orEmpty()) }
    var password by remember { mutableStateOf(original?.password.orEmpty()) }

    var pending by remember { mutableStateOf<RemoteDrive?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<RemoteDrive?>(null) }
    choosing?.let { drive ->
        var shares by remember(drive) { mutableStateOf<List<SmbFolder>?>(null) }
        var showHidden by remember(drive) { mutableStateOf(false) }
        LaunchedEffect(drive) {
            val result = withContext(Dispatchers.IO) {
                runCatching { SmbClient(drive).use { it.listShares() } }
            }
            result.onSuccess { shares = it }.onFailure {
                failure = remoteFailure(it, listingShares = true)
                choosing = null
            }
        }
        val host = drive.endpoint.removePrefix("smb://").substringBefore('/')
        HubHint(when {
            shares == null -> "正在登录 $host 并读取共享文件夹…"
            shares.isNullOrEmpty() -> "未找到公开的磁盘共享，可返回手动填写共享名。"
            else -> "选择 $host 上的共享文件夹，保存时会验证读取权限。"
        })
        HubActionButton("返回设置") { choosing = null }
        var selected by remember(drive) { mutableStateOf<String?>(null) }
        selected?.let { share ->
            SmbDirectoryPicker(
                drive.copy(endpoint = "smb://$host/$share"),
                onBack = { selected = null },
                onChoose = { address ->
                    endpoint = address
                    importHint = "已选择 $address，点击保存验证访问权限。"
                    choosing = null
                },
            )
            return
        }
        if (shares.orEmpty().any { it.hidden }) {
            HubActionButton(if (showHidden) "隐藏特殊共享" else "显示隐藏共享") { showHidden = !showHidden }
        }
        val visible = shares.orEmpty().filter { showHidden || !it.hidden }
        if (!shares.isNullOrEmpty() && visible.isEmpty()) HubHint("仅发现隐藏共享，可点击上方按钮查看。")
        visible.forEach { folder ->
            val name = folder.name
            HubActionButton(name) { selected = name }
            if (folder.remark.isNotBlank()) HubHint(folder.remark.take(160))
        }
        return
    }
    pending?.let { drive ->
        LaunchedEffect(drive) {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    RemoteMediaClient.of(drive).use { it.list(drive.rootPath.ifBlank { "/" }).getOrThrow() }
                }
            }
            result.onSuccess { onSave(drive) }.onFailure {
                failure = remoteFailure(it)
                pending = null
            }
        }
        HubHint("正在连接「${drive.label}」并读取目录…")
        HubActionButton(label = "返回设置") { pending = null }
        return
    }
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
            HubActionButton(label = "从系统剪贴板导入") {
                val address = runCatching {
                    context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        ?.getItemAt(0)?.let { it.text ?: it.uri?.toString() }
                        ?.let { importDriveAddress(it.toString()) }
                }.getOrNull()
                if (address == null) {
                    importHint = "请先复制 smb://主机/共享、Windows 共享路径或 HTTP(S) 地址，不含账号、密码和查询参数。"
                } else {
                    kind = address.first
                    endpoint = address.second
                    username = ""
                    password = ""
                    label = ""
                    importHint = "已导入地址。请核对服务器并按需填写账号、密码后保存。"
                }
            }
        }
        HubHint(importHint)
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
                    placeholder = { Text(text = "登录账号", color = BrowserTheme.inkTertiary, fontSize = 15.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    ),
                    textStyle = androidx.compose.ui.text.TextStyle(color = BrowserTheme.ink, fontSize = 16.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(BrowserTheme.ink),
                    modifier = Modifier.fillMaxWidth()
                        .background(BrowserTheme.ink.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    decorationBox = { field ->
                        Box {
                            if (password.isEmpty()) Text("登录密码", color = BrowserTheme.inkTertiary, fontSize = 15.sp)
                            field()
                        }
                    },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (kind == RemoteDriveKind.SMB) {
                HubActionButton("登录并列出共享") {
                    val drive = store.create(kind, endpoint, username, password, label)
                    failure = if (drive == null) "请先填写服务器地址或选择局域网设备。" else null
                    choosing = drive
                }
            }
            HubActionButton(label = "保存", emphasis = true) {
                val candidate = store.create(kind, endpoint, username, password, label)
                failure = if (candidate == null) "地址无效，请检查服务器地址和共享路径" else null
                if (candidate != null && store.list().any { it.id == candidate.id && it.id != original?.id }) {
                    failure = "该地址已保存，请编辑已有的网络磁盘"
                } else {
                    pending = candidate?.copy(rootPath = original?.rootPath.orEmpty())
                }
            }
            HubActionButton(label = "取消", onClick = onCancel)
        }
        failure?.let { Text(it, color = BrowserTheme.danger, fontSize = 16.sp) }
        if (kind == RemoteDriveKind.SMB) {
            HubHint("使用服务器登录名和密码，Windows 请使用账户密码。可登录并列出共享，或手动填写共享路径。")
            SmbDeviceList { address ->
                endpoint = "smb://$address/"
                username = ""
                password = ""
                label = ""
                failure = null
                importHint = "已选择 $address，请填写登录信息并点击「登录并列出共享」。"
            }
        } else {
            HubHint("请填写服务器登录账号和密码。WebDAV 使用 Basic 认证，建议使用 HTTPS。")
        }
    }
}

@Composable
private fun SmbDirectoryPicker(drive: RemoteDrive, onBack: () -> Unit, onChoose: (String) -> Unit) {
    var path by remember(drive) { mutableStateOf("/") }
    var directories by remember(path) { mutableStateOf<List<RemoteEntry>?>(null) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(drive, path) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                SmbClient(drive).use { it.list(path).getOrThrow().filter { entry -> entry.isDirectory } }
            }
        }
        result.onSuccess { directories = it }.onFailure { error = remoteFailure(it) }
    }
    val address = drive.endpoint + path.trimEnd('/')
    HubHint(address)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HubActionButton("返回共享列表", onClick = onBack)
        parentRemotePath(path)?.let { parent ->
            HubActionButton("上一级") { path = parent }
        }
        if (directories != null) HubActionButton("选择此目录", emphasis = true) { onChoose(address) }
    }
    when {
        error != null -> Text(error.orEmpty(), color = BrowserTheme.danger, fontSize = 16.sp)
        directories == null -> HubHint("正在验证读取权限并加载子目录…")
        directories.isNullOrEmpty() -> HubHint("没有子目录，可选择当前目录。")
        else -> directories.orEmpty().forEach { entry ->
            HubActionButton(entry.name) { path = entry.path }
        }
    }
}

@Composable
private fun SmbDeviceList(onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    var searching by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val devices = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(refresh) {
        devices.clear()
        searching = true
        error = null
        try {
            val nsd = checkNotNull(context.getSystemService(android.net.nsd.NsdManager::class.java))
            kotlinx.coroutines.withTimeoutOrNull(6000L) {
                discoverSmbDevices(nsd).collect { device ->
                    if (device.address !in devices || device.name != "Windows 网络设备") {
                        devices[device.address] = device.name
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "网络发现受限：${e.message}，可手动填写地址。"
        }
        searching = false
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HubHint(if (searching) "正在搜索局域网设备…" else "局域网设备（${devices.size}）")
        if (!searching) HubActionButton("重新搜索") { refresh++ }
    }
    error?.let { HubHint(it) }
    if (!searching && devices.isEmpty()) {
        HubHint("未发现设备。请检查是否在同一局域网，Windows 是否开启网络发现和文件共享，也可直接填写地址。")
    } else {
        HubHint("选择设备后可登录查看共享文件夹。保存时验证共享是否可用。")
    }
    devices.toSortedMap().forEach { (address, name) ->
        HubActionButton("$name · $address") { onSelect(address) }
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
                error = remoteFailure(it)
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
    val video = actions.size == viewingModes.size
    var expanded by remember(title, subtitle) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(BrowserTheme.surface)
        .padding(18.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).clickable(enabled = actions.isNotEmpty()) { actions.firstOrNull()?.second?.invoke() }.padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = BrowserTheme.ink, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = BrowserTheme.inkTertiary, fontSize = 15.sp)
            }
            if (video) {
                Action("平面播放", true, click = actions.first().second)
                Action(if (expanded) "收起" else "3D / 全景", expanded) { expanded = !expanded }
            } else {
                actions.forEach { (label, action) ->
                    if (label == "删除") {
                        if (expanded) {
                            Action("取消") { expanded = false }
                            Action("确认删除", danger = true, click = action)
                        } else Action("删除", danger = true) { expanded = true }
                    } else Action(label, true, click = action)
                }
            }
        }
        if (video && expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                actions.drop(1).forEach { (label, action) -> Action(label, click = action) }
            }
        }
    }
}

@Composable
private fun HubActionButton(label: String, emphasis: Boolean = false, onClick: () -> Unit) {
    Action(label, emphasis, click = onClick)
}

/** 一行说明（空列表 / 加载中 / 用法提示）。 */
@Composable
private fun HubHint(text: String) {
    Text(text = text, color = BrowserTheme.inkTertiary, fontSize = 16.sp)
}

/** 协议名的界面写法（与 `RemoteDrive.kindLabel` 同源，供表单里的类型开关用）。 */
private fun RemoteDriveKind.kindLabelText(): String =
    when (this) {
        RemoteDriveKind.WEBDAV -> "WebDAV"
        RemoteDriveKind.SMB -> "SMB"
    }
