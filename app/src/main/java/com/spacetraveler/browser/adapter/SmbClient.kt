package com.spacetraveler.browser.adapter

import android.util.Log
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.spacetraveler.browser.RemoteDrive
import com.spacetraveler.browser.RemoteEntry
import com.spacetraveler.browser.joinRemotePath
import java.io.IOException

/**
 * SMB2/3 客户端（`smbj`，Apache-2.0）：Windows 共享与 NAS 的默认共享形态。
 *
 * ## 一条会话复用到底
 *
 * SMB 建会话要经过协商 → 认证 → tree connect 三个阶段（每次几百毫秒到几秒）。
 * 所以连接与 `DiskShare` **缓存**在字段里，[close] 时才断；列目录与读字节共用同一份。
 * 这与 WebDAV 的"每次一连接"相反 —— 那边连接是廉价的，这边不是。
 *
 * ## 偏移读是原生的
 *
 * `smbj` 的 `File.read(buffer, offset)` 直接带文件偏移，所以这里**不用** `StreamBackedReader`：
 * 一次 read 就是一次定位读，没有"跳到某处要重开流"的问题。
 *
 * @param drive 磁盘配置；`endpoint` 形如 `smb://host/share[/sub]`
 */
class SmbClient(private val drive: RemoteDrive) : RemoteMediaClient {

    /** 主机名（`smb://host:445/share` 里的 `host`）。 */
    private val host: String

    /** 端口；默认 445。 */
    private val port: Int

    /** 共享名（`smb://host/share` 里的 `share`）。 */
    private val shareName: String

    /** 共享内的基础子路径（`/sub`，可能为空）。 */
    private val basePath: String

    /** 认证域：Windows 域环境才需要，家庭环境留空。 */
    private val domain: String = ""

    /** 底层客户端（`close` 时要关）。 */
    private var client: SMBClient? = null

    /** 连接（`close` 时要关）。 */
    private var connection: Connection? = null

    /** 会话。 */
    private var session: Session? = null

    /** 共享句柄。 */
    private var share: DiskShare? = null

    init {
        val remainder = drive.endpoint.removePrefix("smb://").trim('/')
        val slash = remainder.indexOf('/')
        val hostPort = if (slash < 0) remainder else remainder.substring(0, slash)
        shareName = if (slash < 0) "" else remainder.substring(slash + 1).substringBefore('/')
        val sub = if (slash < 0) "" else remainder.substring(slash + 1).substringAfter('/', "")
        basePath = sub
        val colon = hostPort.indexOf(':')
        host = if (colon < 0) hostPort else hostPort.substring(0, colon)
        port = if (colon < 0) DEFAULT_PORT else hostPort.substring(colon + 1).toIntOrNull() ?: DEFAULT_PORT

    }

    override fun list(path: String): Result<List<RemoteEntry>> =
        runCatching {
                val shareHandle = connect()
                val remoteDir = shareRelative(path)
                shareHandle
                    .list(remoteDir)
                    .filter { it.fileName != "." && it.fileName != ".." }
                    .map { info ->
                        val isDirectory =
                            (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                        RemoteEntry(
                            name = info.fileName,
                            path = joinRemotePath(path, info.fileName),
                            isDirectory = isDirectory,
                            sizeBytes = if (isDirectory) 0L else info.endOfFile,
                        )
                    }
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                    .also { Log.i(TAG, "BROWSER: SMB 列目录 ${drive.label}$path -> ${it.size} 项") }
            }
            .onFailure { Log.w(TAG, "BROWSER: SMB 列目录失败 -> ${it.message}") }

    override fun size(path: String): Long {
        val shareHandle = connect()
        return shareHandle.getFileInformation(shareRelative(path)).standardInformation.endOfFile
    }

    override fun openReader(path: String): RemoteByteReader {
        val shareHandle = connect()
        val file =
            shareHandle.openFile(
                shareRelative(path),
                // 只读：播放器不会写回。
                setOf(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                // 不锁文件：同一部片子允许两边同时看。
                setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            )
        val total = file.fileInformation.standardInformation.endOfFile
        return object : RemoteByteReader {
            override val length: Long = total

            override fun readAt(
                offset: Long,
                destination: ByteArray,
                destinationOffset: Int,
                length: Int,
            ): Int {
                // `File.read` 没有"给目标数组加偏移"的重载，先读进临时块再拷。
                val buffer = ByteArray(length)
                val read = file.read(buffer, offset)
                if (read > 0) {
                    System.arraycopy(buffer, 0, destination, destinationOffset, read)
                }
                return read
            }

            override fun close() {
                runCatching { file.close() }
            }
        }
    }

    /**
     * 建立（或复用）连接。
     *
     * 认证失败时把"主机 / 共享 / 账号"三段写进错误信息：
     * NAS 上最常见的失败就是共享名拼错或账号没有该共享的权限，光看 `STATUS_LOGON_FAILURE`
     * 分不出是哪一种。
     */
    private fun connect(): DiskShare {
        share?.let { return it }
        if (shareName.isBlank()) {
            throw IOException("SMB 地址缺共享名：${drive.endpoint}（应形如 smb://host/share）")
        }
        val activeSession = login()
        val connected = activeSession.connectShare(shareName) as? DiskShare
            ?: throw IOException("共享 $shareName 不是磁盘共享")
        share = connected
        return connected
    }

    internal fun listShares(): List<SmbFolder> {
        val ipc = login().connectShare("IPC$") as com.hierynomus.smbj.share.PipeShare
        return ipc.open(
            "srvsvc",
            com.hierynomus.mssmb2.SMB2ImpersonationLevel.Impersonation,
            setOf(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
            emptySet(),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            emptySet(),
        ).use { pipe ->
            SmbShareEnumerator(pipe::write, pipe::read).list(host)
        }
    }

    private fun login(): Session {
        val smb =
            SMBClient(
                com.hierynomus.smbj.SmbConfig
                    .builder()
                    // 兼容老 NAS：允许降到 SMB2.0.2。
                    .withMultiProtocolNegotiate(true)
                    .withSigningRequired(false)
                    .build(),
            )
        client = smb
        val conn = smb.connect(host, port)
        connection = conn
        val auth =
            AuthenticationContext(
                drive.username,
                drive.password.toCharArray(),
                domain,
            )
        val activeSession = conn.authenticate(auth)
        session = activeSession
        return activeSession
    }

    /** 把"磁盘根相对路径"补上共享内的基础子路径（`smb://host/share/movies` 的 `/movies`）。 */
    private fun shareRelative(path: String): String {
        val normalized = joinRemotePath(path)
        val combined = joinRemotePath(basePath, normalized)
        // smbj 用反斜杠；根目录传空串（传 `/` 会被当成名字里带斜杠）。
        return combined.trim('/').replace('/', '\\')
    }

    override fun close() {
        runCatching { share?.close() }
        share = null
        runCatching { session?.close() }
        session = null
        runCatching { connection?.close() }
        connection = null
        runCatching { client?.close() }
        client = null
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** SMB 默认端口。 */
        const val DEFAULT_PORT = 445
    }
}
