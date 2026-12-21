package com.spacetraveler.browser.adapter

import android.util.Log
import com.spacetraveler.browser.RemoteDrive
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * **本机 HTTP 代理**：把"网络磁盘上的一个文件"变成一个播放器能直接用的 `http://127.0.0.1` 地址。
 *
 * ## 为什么不把地址直接给播放器
 *
 * | 协议 | 直接给地址会怎样 |
 * | --- | --- |
 * | `smb://` | 播放器只认 `http(s)` / `file` / `content`，`smb://` 完全不解 |
 * | WebDAV + 账号 | 地址里带 `user:pass@` 多数实现不认；请求头没法带 |
 *
 * 代理把两件事一起解决：播放器看到的是**普通 HTTP**，认证由代理在内部完成。
 *
 * ## 为什么要支持 `Range`
 *
 * 播放器读一段 mp4 的顺序是：读头部拿 `moov` → 跳到 `mdat` 取关键帧 → 反复前后跳。
 * 不支持 `Range` 的话它只能"从头顺序读"，表现为**拖动进度条之后卡住**。
 * 这里实现的是最小可用集合：单段 `bytes=start-end` / `bytes=start-` / `bytes=-suffix`。
 *
 * ## 线程
 *
 * 一个常驻的 accept 线程 + 每个请求一个线程（播放器同时只有 1–2 个连接）。
 * 全部是守护线程：应用退出不会因为代理而挂住。
 */
object RemoteMediaProxy {

    /** 正在服务的会话：token → 一条打开的文件。 */
    private val sessions = ConcurrentHashMap<String, Session>()

    /** accept 线程是否在跑。 */
    private val running = AtomicBoolean(false)

    /** 监听端口；`0` = 还没起。 */
    @Volatile
    private var port: Int = 0

    /** 监听 socket。 */
    @Volatile
    private var serverSocket: ServerSocket? = null

    /**
     * 给一个网络磁盘文件生成可播放地址（必要时先起代理）。
     *
     * @param drive 磁盘配置
     * @param entry 目录里的一项（用它的路径与大小）
     * @return 形如 `http://127.0.0.1:41234/v/<token>` 的地址；代理起不来时返回原始不可达地址
     *   （播放器会明确报"打不开"，比静默什么都不发生更容易排查）
     */
    fun urlFor(drive: RemoteDrive, entry: com.spacetraveler.browser.RemoteEntry): String {
        val token = java.util.UUID.randomUUID().toString()
        val session = Session(drive = drive, path = entry.path, displayName = entry.name, length = entry.sizeBytes)
        sessions[token] = session
        if (!ensureServer()) {
            sessions.remove(token)
            session.close()
            // 代理起不来：返回一个必然失败的地址，让播放器把原因说出来。
            return "http://127.0.0.1:0/unavailable"
        }
        val url = "http://127.0.0.1:$port/v/$token"
        Log.i(TAG, "BROWSER: 网络磁盘地址 ${entry.name} -> $url（${drive.kind.label()}）")
        return url
    }

    /** 释放全部会话与监听（窗口关闭时调；不调也不会泄漏到进程外）。 */
    fun shutdown() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        port = 0
        sessions.values.forEach { it.close() }
        sessions.clear()
        Log.i(TAG, "BROWSER: 网络代理已停止")
    }

    /**
     * 起监听（幂等）。
     *
     * 只绑 `127.0.0.1`：**不能**绑 `0.0.0.0`，否则同一 WiFi 下别人也能拉到这台设备上的片子。
     *
     * @return 是否已在监听
     */
    private fun ensureServer(): Boolean {
        if (running.get() && port > 0) return true
        synchronized(this) {
            if (running.get() && port > 0) return true
            return runCatching {
                    val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
                    serverSocket = socket
                    port = socket.localPort
                    running.set(true)
                    Thread({ acceptLoop(socket) }, "remote-media-proxy").apply {
                        isDaemon = true
                        start()
                    }
                    Log.i(TAG, "BROWSER: 网络代理已在 127.0.0.1:$port 监听")
                    true
                }
                .onFailure { Log.w(TAG, "BROWSER: 网络代理起不来 -> ${it.message}") }
                .getOrDefault(false)
        }
    }

    /** 接受连接：每个请求一个线程（播放器连接数是个位数）。 */
    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client =
                runCatching { socket.accept() }.getOrNull() ?: break
            Thread({ handleConnection(client) }, "remote-media-request").apply {
                isDaemon = true
                start()
            }
        }
    }

    /** 处理一个 HTTP 请求。只支持 `GET` / `HEAD`；其他方法回 405。 */
    private fun handleConnection(socket: Socket) {
        socket.use { client ->
            val output = BufferedOutputStream(client.getOutputStream())
            runCatching {
                    val input = client.getInputStream()
                    val requestLine = readLine(input) ?: return
                    val parts = requestLine.split(' ')
                    if (parts.size < 2) return@runCatching
                    val method = parts[0].uppercase()
                    val target = parts[1]
                    // 请求头全部读掉（不读会让客户端写不完请求体时卡住）。
                    val headers = LinkedHashMap<String, String>()
                    while (true) {
                        val line = readLine(input) ?: break
                        if (line.isEmpty()) break
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            headers[line.substring(0, colon).trim().lowercase()] =
                                line.substring(colon + 1).trim()
                        }
                    }
                    val token = target.substringAfterLast('/').substringBefore('?')
                    val session = sessions[token]
                    if (session == null) {
                        writeStatus(output, 404, "Not Found")
                        return@runCatching
                    }
                    if (method == "HEAD") {
                        writeHead(output, session.length)
                        return@runCatching
                    }
                    if (method != "GET") {
                        writeStatus(output, 405, "Method Not Allowed")
                        return@runCatching
                    }
                    val range = parseRange(headers["range"], session.length)
                    streamBody(output, session, range)
                }
                .onFailure { Log.w(TAG, "BROWSER: 代理请求失败 -> ${it.message}") }
            runCatching { output.flush() }
        }
    }

    /** 按 `Range` 把字节写出去。 */
    private fun streamBody(output: BufferedOutputStream, session: Session, range: ByteRange) {
        val reader = session.reader()
        if (range.isPartial) {
            output.write(
                (
                    "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Type: ${session.contentType}\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Content-Range: bytes ${range.start}-${range.end}/${session.length}\r\n" +
                        "Content-Length: ${range.end - range.start + 1}\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII),
            )
        } else {
            output.write(
                (
                    "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: ${session.contentType}\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Content-Length: ${session.length}\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII),
            )
        }
        val buffer = ByteArray(CHUNK_SIZE)
        var offset = range.start
        while (offset <= range.end) {
            val want = minOf(CHUNK_SIZE.toLong(), range.end - offset + 1).toInt()
            val read = reader.readAt(offset, buffer, 0, want)
            if (read <= 0) break
            output.write(buffer, 0, read)
            output.flush()
            offset += read
        }
    }

    /** 写一个只有状态行的响应（404 / 405）。 */
    private fun writeStatus(output: BufferedOutputStream, code: Int, reason: String) {
        output.write(
            ("HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .toByteArray(Charsets.US_ASCII),
        )
    }

    /** 写 `HEAD` 的响应头。 */
    private fun writeHead(output: BufferedOutputStream, length: Long) {
        output.write(
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    "Content-Length: $length\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII),
        )
    }

    /**
     * 解析 `Range` 头（只认单段，够播放器用）。
     *
     * @param header `bytes=0-1023` 这种；`null` = 整段
     * @param length 文件总长
     */
    private fun parseRange(header: String?, length: Long): ByteRange {
        if (header == null || !header.startsWith("bytes=", ignoreCase = true)) {
            return ByteRange(0L, length - 1, isPartial = false)
        }
        val spec = header.substringAfter('=').substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return ByteRange(0L, length - 1, isPartial = false)
        val startText = spec.substring(0, dash).trim()
        val endText = spec.substring(dash + 1).trim()
        return when {
            startText.isEmpty() -> {
                // `bytes=-500`：最后 500 字节。
                val suffix = endText.toLongOrNull() ?: return ByteRange(0L, length - 1, isPartial = false)
                val start = (length - suffix).coerceAtLeast(0L)
                ByteRange(start, length - 1, isPartial = true)
            }
            endText.isEmpty() -> {
                val start = startText.toLongOrNull()?.coerceIn(0L, length - 1) ?: 0L
                ByteRange(start, length - 1, isPartial = true)
            }
            else -> {
                val start = startText.toLongOrNull()?.coerceIn(0L, length - 1) ?: 0L
                val end = endText.toLongOrNull()?.coerceIn(start, length - 1) ?: (length - 1)
                ByteRange(start, end, isPartial = true)
            }
        }
    }

    /** 读一行（`\r\n` 结尾）。 */
    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (buffer.size() == 0) null else buffer.toString("US-ASCII")
            if (byte == '\n'.code) {
                val text = buffer.toString("US-ASCII")
                return text.removeSuffix("\r")
            }
            buffer.write(byte)
        }
    }

    /**
     * 一个正在服务的会话：一条打开的网络磁盘文件。
     *
     * 懒打开 [reader]：只有真的开始读字节时才建连接 / 认证，
     * "列目录之后没点播放"就不会平白建立一条 SMB 会话。
     */
    private class Session(
        private val drive: RemoteDrive,
        private val path: String,
        displayName: String,
        val length: Long,
    ) {

        /** 播放器不需要精确 MIME，但要一个合理的类型（部分解码器会据此选解复用器）。 */
        val contentType: String =
            when (displayName.substringAfterLast('.', "").lowercase()) {
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                "ts" -> "video/mp2t"
                "avi" -> "video/x-msvideo"
                else -> "video/mp4"
            }

        private var client: RemoteMediaClient? = null
        private var reader: RemoteByteReader? = null

        @Synchronized
        fun reader(): RemoteByteReader {
            reader?.let { return it }
            val created = RemoteMediaClient.of(drive)
            client = created
            val opened = created.openReader(path)
            reader = opened
            return opened
        }

        @Synchronized
        fun close() {
            runCatching { reader?.close() }
            reader = null
            runCatching { client?.close() }
            client = null
        }
    }

    /**
     * 一段字节范围。
     *
     * @param start 起始偏移（含）
     * @param end 结束偏移（含）
     * @param isPartial 是否 206（`false` = 整段 200）
     */
    private data class ByteRange(val start: Long, val end: Long, val isPartial: Boolean)

    private const val TAG = "SpaceTraveler"

    /** 监听 backlog：播放器连接数是个位数，8 足够。 */
    private const val BACKLOG = 8

    /** 一次从网络磁盘读多大：64 KB 在延迟与内存之间比较平衡。 */
    private const val CHUNK_SIZE = 64 * 1024
}

/** 日志里的协议名（与界面上的短名同源）。 */
private fun com.spacetraveler.browser.RemoteDriveKind.label(): String =
    when (this) {
        com.spacetraveler.browser.RemoteDriveKind.WEBDAV -> "WebDAV"
        com.spacetraveler.browser.RemoteDriveKind.SMB -> "SMB"
    }
