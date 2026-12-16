package com.spacetraveler.browser.adapter

import android.util.Log
import com.spacetraveler.browser.RemoteDrive
import com.spacetraveler.browser.RemoteEntry
import com.spacetraveler.browser.joinRemotePath
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * WebDAV 客户端：目录列举用 `PROPFIND`，字节读取用带 `Range` 的 `GET`。
 *
 * ## 为什么 `PROPFIND` 走裸 socket，而 `GET` / `HEAD` 走 `HttpURLConnection`
 *
 * Android 的 `HttpURLConnection` 实现是 AOSP 内的 okhttp，它在 `requestMethod` 上**只接受**
 * 标准动词（OPTIONS / GET / HEAD / POST / PUT / DELETE / TRACE / PATCH）。
 * 设 `PROPFIND` 不报错，直到发请求时才抛
 * `ProtocolException: Expected one of [...] but was PROPFIND` —— 这是模拟器实测的形态
 * （2026-12-07，wsgidav 4.4.1 作服务端），所以目录列举必须绕过这条通道。
 *
 * `GET` / `HEAD` 仍是 `HttpURLConnection`：它能给 `Range`、能跟随重定向，
 * 而 `openReader` 只读字节，不需要自定义动词。
 *
 * 裸 socket 的代价：要自己读状态行、头与正文（含 chunked）。代价换来的是
 * "不引第二个 HTTP 库"，且请求形态固定（一个 `PROPFIND`、一个 `GET`、一个 `HEAD`）。
 *
 * ## 认证
 *
 * 支持 Basic（绝大多数 NAS 的默认）；`401` 时会把响应头里的 `WWW-Authenticate` 带进错误信息，
 * 便于区分"口令错"与"服务端只收 Digest"。
 *
 * @param drive 磁盘配置（`endpoint` 是基地址，可带路径）
 */
class WebDavClient(private val drive: RemoteDrive) : RemoteMediaClient {

    /** 基地址：去掉结尾斜杠，后面拼相对路径用。 */
    private val baseUrl: String = drive.endpoint.trimEnd('/')

    override fun list(path: String): Result<List<RemoteEntry>> =
        runCatching {
                val normalized = joinRemotePath(path)
                val response = propfind(normalized, depth = "1")
                Log.i(
                    TAG,
                    "BROWSER: WebDAV PROPFIND $normalized -> HTTP ${response.status}，正文 ${response.body.length} 字符",
                )
                if (response.status !in 200..299) {
                    throw IOException("PROPFIND $normalized -> HTTP ${response.status}（${authHint(response)}）")
                }
                if (response.status != 207) throw IOException("HTTP ${response.status}，请检查是否为 WebDAV 目录地址")
                val entries = parseListing(response.body, normalized)
                Log.i(TAG, "BROWSER: WebDAV 目录 $normalized -> ${entries.size} 条 ${entries.take(4).map { it.name }}")
                entries
            }
            .onFailure { Log.w(TAG, "BROWSER: WebDAV 列目录失败 -> ${it.message}") }

    override fun size(path: String): Long {
        val connection = open("HEAD", joinRemotePath(path), depth = null)
        val code = connection.responseCode
        if (code !in 200..299) {
            throw java.io.IOException("HEAD ${joinRemotePath(path)} -> HTTP $code（${authHintOf(connection.getHeaderField("WWW-Authenticate"))}）")
        }
        val length = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
        connection.disconnect()
        if (length < 0) throw java.io.IOException("服务端没给 Content-Length")
        return length
    }

    override fun openReader(path: String): RemoteByteReader {
        val normalized = joinRemotePath(path)
        val total = size(normalized)
        return object : StreamBackedReader(0L) {
            override val length: Long = total

            override fun openStream(offset: Long): InputStream {
                val connection = open("GET", normalized, depth = null)
                connection.setRequestProperty("Range", "bytes=$offset-")
                val code = connection.responseCode
                // 206 = 服务端接受了 Range；200 = 忽略了 Range（只能从头读，遇到就放弃定位）。
                if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) {
                    throw java.io.IOException("GET $normalized -> HTTP $code（${authHintOf(connection.getHeaderField("WWW-Authenticate"))}）")
                }
                return connection.inputStream
            }
        }
    }

    /**
     * 建一个指向"基地址 + 相对路径"的连接，并带上认证头。
     *
     * 只用于 `GET` / `HEAD`：`PROPFIND` 见 [propfind]（自定义动词在这条通道上会被拒）。
     *
     * @param method HTTP 方法（`GET` / `HEAD`）
     * @param path 相对路径（以 `/` 开头）
     * @param depth `Depth` 头（目录列举用 `1`，文件请求传 `null`）
     */
    private fun open(method: String, path: String, depth: String?): HttpURLConnection {
        val url = URL(baseUrl + path)
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        depth?.let { connection.setRequestProperty("Depth", it) }
        authHeader()?.let { connection.setRequestProperty("Authorization", "Basic $it") }
        return connection
    }

    /**
     * 发一次 `PROPFIND`（裸 socket，逐字写 HTTP/1.1）。
     *
     * 为什么不复用 [open]：Android 的 `HttpURLConnection` 在 `requestMethod` 上只认标准动词，
     * `PROPFIND` 会在发送时抛 `ProtocolException`（模拟器 2026-12-07 实测）。
     *
     * @param path 相对路径（以 `/` 开头）
     * @param depth `Depth` 头；目录列举用 `1`
     */
    private fun propfind(path: String, depth: String): DavResponse {
        var url = URL(baseUrl + path)
        repeat(6) {
            val response = requestDirectory(url, depth)
            if (response.status !in setOf(301, 302, 307, 308)) return response
            val location = response.headers["location"]
                ?: throw IOException("HTTP ${response.status} 重定向缺少 Location")
            val next = URL(url, location)
            if (!url.host.equals(next.host, true) || next.userInfo != null ||
                url.protocol != next.protocol ||
                (url.port.takeIf { it >= 0 } ?: url.defaultPort) !=
                (next.port.takeIf { it >= 0 } ?: next.defaultPort)
            ) {
                throw IOException("HTTP ${response.status} 重定向到其他服务，请直接填写目标地址：${next.protocol}://${next.host}${if (next.port >= 0) ":${next.port}" else ""}${next.path}")
            }
            url = next
        }
        throw IOException("WebDAV 重定向次数过多，请检查目录地址")
    }

    private fun requestDirectory(url: URL, depth: String): DavResponse {
        val secure = url.protocol.equals("https", ignoreCase = true)
        val host = url.host
        val port = if (url.port > 0) url.port else if (secure) 443 else 80
        val target =
            buildString {
                append(url.path.ifEmpty { "/" })
                url.query?.let { append('?').append(it) }
            }
        val body = PROPFIND_BODY.toByteArray(Charsets.UTF_8)
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            raw.soTimeout = READ_TIMEOUT_MS
            val socket: Socket =
                if (secure) {
                    val ssl =
                        (SSLSocketFactory.getDefault() as SSLSocketFactory)
                            .createSocket(raw, host, port, true) as SSLSocket
                    // 校验证书主机名；内网自签证书会在这里失败，这是安全默认，不做放行开关。
                    val params = ssl.sslParameters
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    ssl.sslParameters = params
                    ssl.startHandshake()
                    ssl
                } else {
                    raw
                }
            try {
                val hostHeader =
                    buildString {
                        append(if (host.contains(':')) "[$host]" else host)
                        if (url.port > 0 && url.port != (if (secure) 443 else 80)) append(':').append(url.port)
                    }
                val head =
                    buildString {
                        append("PROPFIND ").append(target).append(" HTTP/1.1\r\n")
                        append("Host: ").append(hostHeader).append("\r\n")
                        append("Depth: ").append(depth).append("\r\n")
                        append("Content-Type: application/xml; charset=utf-8\r\n")
                        append("Content-Length: ").append(body.size).append("\r\n")
                        // 一次请求一条连接：读完就关，不在后台挂 NAS 会话。
                        append("Connection: close\r\n")
                        append("Accept: */*\r\n")
                        append("User-Agent: SpaceTraveler-WebDAV\r\n")
                        authHeader()?.let { append("Authorization: Basic ").append(it).append("\r\n") }
                        append("\r\n")
                    }
                val output = BufferedOutputStream(socket.getOutputStream())
                output.write(head.toByteArray(Charsets.ISO_8859_1))
                output.write(body)
                output.flush()

                val input = BufferedInputStream(socket.getInputStream())
                val statusLine = readLine(input) ?: throw IOException("PROPFIND 没有响应")
                val status =
                    statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                        ?: throw IOException("PROPFIND 响应行无法解析：$statusLine")
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                }
                if (status in 300..399) return DavResponse(status, headers, "")
                val payload = readBody(input, headers)
                val charset = charsetOf(headers["content-type"])
                return DavResponse(status, headers, payload.toString(charset))
            } finally {
                runCatching { socket.close() }
            }
        } finally {
            runCatching { raw.close() }
        }
    }

    /** `PROPFIND` 的响应（状态码 + 头 + 正文），与 `HttpURLConnection` 的形状对齐。 */
    private class DavResponse(
        val status: Int,
        val headers: Map<String, String>,
        val body: String,
    )

    /** Basic 认证头的 token（`base64(user:pass)`）；没有账号时返回 `null`。 */
    private fun authHeader(): String? {
        if (drive.username.isBlank() && drive.password.isBlank()) return null
        return Base64.getEncoder()
            .encodeToString("${drive.username}:${drive.password}".toByteArray(Charsets.UTF_8))
    }

    /** 认证失败时把服务端要求的方案带出来（口令错 vs 只收 Digest 是两种问题）。 */
    private fun authHint(response: DavResponse): String = authHintOf(response.headers["www-authenticate"])

    /** 同上，给 `HttpURLConnection` 的 `GET` / `HEAD` 用。 */
    private fun authHintOf(challenge: String?): String =
        challenge?.let { "认证：$it" } ?: "无认证挑战"

    /** 按行读（HTTP 头是 ISO-8859-1；`\r\n` 与裸 `\n` 都收）。 */
    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) {
                return if (buffer.size() == 0) null else buffer.toString("ISO-8859-1")
            }
            if (byte == '\n'.code) {
                val bytes = buffer.toByteArray()
                val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.ISO_8859_1)
            }
            buffer.write(byte)
        }
    }

    /** 读正文：优先按 `chunked`，其次 `Content-Length`，都没有就读到断连。 */
    private fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
        if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            val out = ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLine(input) ?: break
                if (sizeLine.isBlank()) continue
                val size = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                if (size <= 0) break
                val chunk = ByteArray(size)
                var read = 0
                while (read < size) {
                    val n = input.read(chunk, read, size - read)
                    if (n < 0) break
                    read += n
                }
                out.write(chunk, 0, read)
                readLine(input) // 每个 chunk 末尾的 CRLF
            }
            return out.toByteArray()
        }
        val length = headers["content-length"]?.toLongOrNull()
        if (length != null && length >= 0L) {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var remaining = length
            while (remaining > 0L) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                remaining -= n
            }
            return out.toByteArray()
        }
        return input.readBytes()
    }

    /** 从 `Content-Type` 里取字符集；缺省 UTF-8（DAV 服务端基本都发 UTF-8）。 */
    private fun charsetOf(contentType: String?): java.nio.charset.Charset {
        val name = contentType?.substringAfter("charset=", "")?.trim()?.trim('"')
        if (name.isNullOrBlank()) return Charsets.UTF_8
        return runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    /**
     * 解析 `PROPFIND` 的 `multistatus`。
     *
     * 只依赖结构不依赖前缀：DAV 响应常用 `d:` / `D:` / 默认命名空间三种写法，
     * 按前缀匹配会在换一个服务端时突然解析不出东西。
     *
     * @param xml 响应正文
     * @param requestedPath 本次请求的目录（用来算相对路径、排除"自己这一条"）
     */
    private fun parseListing(xml: String, requestedPath: String): List<RemoteEntry> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(xml.reader())
        val entries = ArrayList<RemoteEntry>()
        var href: String? = null
        var contentLength: Long = 0L
        var isCollection = false
        var inResponse = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "response" -> {
                            inResponse = true
                            href = null
                            contentLength = 0L
                            isCollection = false
                        }
                        "href" ->
                            if (inResponse) {
                                href = parser.nextText().trim()
                            }
                        "collection" -> isCollection = true
                        "getcontentlength" ->
                            if (inResponse) {
                                contentLength = parser.nextText().trim().toLongOrNull() ?: 0L
                            }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "response") {
                        inResponse = false
                        val rawHref = href
                        if (rawHref != null) {
                            entryOf(rawHref, requestedPath, isCollection, contentLength)?.let {
                                entries.add(it)
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        // 目录在前、同类型按名字排：与文件管理器一致，找片时不用在两堆里翻。
        return entries.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /**
     * 把一条 `href` 变成条目。
     *
     * @return `null` = 这一条就是请求目录本身（不列自己）
     */
    private fun entryOf(
        rawHref: String,
        requestedPath: String,
        isCollection: Boolean,
        contentLength: Long,
    ): RemoteEntry? {
        val decoded = runCatching { URLDecoder.decode(rawHref, "UTF-8") }.getOrDefault(rawHref)
        // `href` 可能是绝对 URL（RFC 要求），也可能是绝对路径；两种都取路径部分。
        val pathPart =
            if (decoded.startsWith("http://", ignoreCase = true) ||
                decoded.startsWith("https://", ignoreCase = true)
            ) {
                runCatching { URL(decoded).path }.getOrDefault(decoded)
            } else {
                decoded
            }
        val basePath = runCatching { URL(baseUrl).path }.getOrDefault("")
        val relative =
            when {
                basePath.isNotEmpty() && pathPart.startsWith(basePath) ->
                    pathPart.removePrefix(basePath)
                else -> pathPart
            }
        val normalizedRelative = joinRemotePath(relative)
        val requested = joinRemotePath(requestedPath)
        if (normalizedRelative.trimEnd('/') == requested.trimEnd('/')) return null
        val name =
            if (isCollection) {
                normalizedRelative.trimEnd('/').substringAfterLast('/')
            } else {
                normalizedRelative.substringAfterLast('/')
            }
        if (name.isBlank()) return null
        return RemoteEntry(
            name = name,
            path = normalizedRelative,
            isDirectory = isCollection,
            sizeBytes = contentLength.coerceAtLeast(0L),
        )
    }

    /** 去掉 `d:` 这种命名空间前缀。 */
    private fun localName(name: String): String = name.substringAfter(':')

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 连接超时（毫秒）：内网 NAS 正常 <1 s，5 s 已经算"连不上"。 */
        const val CONNECT_TIMEOUT_MS = 5_000

        /** 读超时（毫秒）：大目录的 `PROPFIND` 可能慢，给 15 s。 */
        const val READ_TIMEOUT_MS = 15_000

        /** `PROPFIND` 请求体：只要名字 / 大小 / 是否集合。 */
        const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:displayname/>
    <d:getcontentlength/>
    <d:resourcetype/>
  </d:prop>
</d:propfind>"""
    }
}
