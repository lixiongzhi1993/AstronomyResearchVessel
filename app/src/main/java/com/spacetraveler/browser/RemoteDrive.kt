package com.spacetraveler.browser

/**
 * 网络磁盘的**协议类型**。
 *
 * 只支持这两种：它们是"家庭里放片子"的实际形态（NAS / Windows 共享）。
 * WebDAV 走 HTTP，SMB 走 SMB2/3；两者都能列出目录并读文件。
 */
enum class RemoteDriveKind {

    /** WebDAV（`http(s)://host/dav`）：NAS / 云盘 / Nextcloud 的通用形态。 */
    WEBDAV,

    /** SMB / CIFS（`smb://host/share`）：Windows 共享与绝大多数 NAS 的默认形态。 */
    SMB,
}

/**
 * 一台**网络磁盘**（用户自己加的，存在本地）。
 *
 * @param id 稳定标识（新建时按 `kind + endpoint` 生成，便于去重）
 * @param kind 协议
 * @param label 用户可见的名字（默认取 endpooint 的主机名）
 * @param endpoint `WEBDAV` 是基地址（可带路径），`SMB` 是 `smb://host/share`
 * @param username 账号；`WEBDAV` 匿名时为空白
 * @param password 口令（**只存本机**，见 `RemoteDriveStore` 的说明）
 * @param rootPath 浏览时的起始目录（`SMB` 里是 share 内的子路径，`WEBDAV` 相对基地址）
 */
data class RemoteDrive(
    val id: String,
    val kind: RemoteDriveKind,
    val label: String,
    val endpoint: String,
    val username: String = "",
    val password: String = "",
    val rootPath: String = "",
) {

    /** 协议在界面上的短名。 */
    val kindLabel: String
        get() =
            when (kind) {
                RemoteDriveKind.WEBDAV -> "WebDAV"
                RemoteDriveKind.SMB -> "SMB"
            }
}

/**
 * 网络磁盘里的一项（文件或目录）。
 *
 * @param name 显示名（最后一段）
 * @param path 相对磁盘根的路径（以 `/` 开头，不带域名）
 * @param isDirectory 是不是目录
 * @param sizeBytes 文件大小（目录为 0）
 */
data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val remark: String = "",
    val hiddenShare: Boolean = false,
) {

    /** 是不是可以直接交给播放器的视频（按扩展名判断，服务端不一定给 MIME）。 */
    val isVideo: Boolean
        get() =
            !isDirectory &&
                VIDEO_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) }

    private companion object {
        /** 播放器能解的容器；与 `CypressMediaPlayer`（平台 `MediaExtractor`）的能力对齐。 */
        val VIDEO_EXTENSIONS =
            listOf(".mp4", ".m4v", ".mkv", ".webm", ".mov", ".ts", ".avi", ".3gp", ".flv")
    }
}

/**
 * 解析用户输入的地址，得到规范化的 `endpoint`。
 *
 * 接受这些写法（都能认，避免"少打一个协议头就报错"）：
 *
 * | 输入 | 结果 |
 * | --- | --- |
 * | `smb://nas/media` / `\\nas\media` | `smb://nas/media` |
 * | `https://nas/dav` | `https://nas/dav` |
 * | `nas.local`（WebDAV） | `https://nas.local` |
 *
 * @param kind 协议类型
 * @param raw 用户输入
 * @return 规范化地址；空输入返回 `null`
 */
fun normalizeRemoteEndpoint(kind: RemoteDriveKind, raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return when (kind) {
        RemoteDriveKind.SMB -> {
            val withoutPrefix =
                when {
                    text.startsWith("smb://", ignoreCase = true) ->
                        text.substring("smb://".length)
                    // Windows 的反斜杠写法：`\\host\share\sub`
                    text.startsWith("\\\\") -> text.removePrefix("\\\\").replace('\\', '/')
                    else -> text
                }
            "smb://" + withoutPrefix.trim('/').ifEmpty { return null }
        }
        RemoteDriveKind.WEBDAV ->
            when {
                text.startsWith("http://", ignoreCase = true) -> text
                text.startsWith("https://", ignoreCase = true) -> text
                // 不写协议：默认 https（公网 NAS 普遍只开 https；内网 http 时用户自己写全）。
                else -> "https://" + text
            }
    }
}

/**
 * 从 `endpoint` 取一个默认显示名（主机名，`SMB` 再带上共享名）。
 *
 * @return 显示名；解析不出时退回原串
 */
fun remoteDriveDefaultLabel(kind: RemoteDriveKind, endpoint: String): String {
    val withoutScheme =
        endpoint.substringAfter("://", endpoint).trim('/')
    if (withoutScheme.isEmpty()) return endpoint
    val parts = withoutScheme.split('/')
    val host = parts.firstOrNull().orEmpty()
    return when (kind) {
        RemoteDriveKind.SMB -> {
            val share = parts.getOrNull(1)
            if (share.isNullOrBlank()) host else "$host / $share"
        }
        RemoteDriveKind.WEBDAV -> host
    }
}

/**
 * 把若干段路径拼成规范形态（以 `/` 开头、无重复斜杠、无结尾斜杠）。
 *
 * @param segments 各段（空串 / `null` 会被跳过）
 * @return 规范化路径；全空时返回 `/`
 */
fun joinRemotePath(vararg segments: String?): String {
    // `filterNot { it.isNullOrBlank() }` 不够：过滤不会把元素类型收窄成非空，
    // 后面的 `trim()` 仍会碰到可空接收者。用 `mapNotNull` 一步收窄 + 去空白。
    val joined =
        segments
            .mapNotNull { it?.trim()?.takeIf { segment -> segment.isNotEmpty() } }
            .joinToString("/") { it.trim('/') }
            .trim('/')
    return "/$joined"
}

/**
 * 上一级路径。
 *
 * @return 上级路径；已经在根（`/`）时返回 `null`（界面据此禁用"上一级"）
 */
fun parentRemotePath(path: String): String? {
    val normalized = joinRemotePath(path)
    if (normalized == "/") return null
    val parent = normalized.substringBeforeLast('/', missingDelimiterValue = "")
    return if (parent.isEmpty()) "/" else parent
}

/** 只导入明确的网络地址，拒绝包含账号、口令或查询参数的链接。 */
internal fun importDriveAddress(raw: String): Pair<RemoteDriveKind, String>? {
    val text = raw.trim()
    if (text.length > 2048 || text.any { it.isISOControl() }) return null
    val address = when {
        text.startsWith("\\\\") -> "smb://" + text.drop(2).replace('\\', '/')
        text.startsWith("webdav://", true) -> "http://" + text.substringAfter("://")
        text.startsWith("webdavs://", true) -> "https://" + text.substringAfter("://")
        else -> text
    }
    val uri = runCatching { java.net.URI(address.replace(" ", "%20")) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.query != null || uri.fragment != null ||
        uri.port == 0 || uri.port > 65535
    ) return null
    return when (uri.scheme?.lowercase()) {
        "smb" -> {
            if (':' in uri.host) return null
            if (uri.path.trim('/').isEmpty()) return RemoteDriveKind.SMB to "smb://${uri.rawAuthority}"
            if (uri.path.removePrefix("/").substringBefore('/').isBlank()) return null
            RemoteDriveKind.SMB to "smb://${uri.rawAuthority}${uri.path}"
        }
        "http", "https" -> RemoteDriveKind.WEBDAV to "${uri.scheme.lowercase()}://${uri.rawAuthority}${uri.rawPath}"
        else -> null
    }
}

/** 主机入口的第一层是共享名。列目录和播放都使用同一共享内路径。 */
internal data class BrowseLocation(val drive: RemoteDrive, val path: String, val listingShares: Boolean = false)

internal fun RemoteDrive.browseLocation(path: String): BrowseLocation {
    if (kind != RemoteDriveKind.SMB || '/' in endpoint.removePrefix("smb://").trimEnd('/')) {
        return BrowseLocation(this, path)
    }
    val relative = path.trim('/')
    if (relative.isEmpty()) return BrowseLocation(this, "/", listingShares = true)
    val share = relative.substringBefore('/')
    return BrowseLocation(copy(endpoint = "${endpoint.trimEnd('/')}/$share"), "/" + relative.substringAfter('/', ""))
}
