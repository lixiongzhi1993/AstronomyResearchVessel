package com.spacetraveler.debug.perf

import java.io.Closeable
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Release 只读接口。没有指令分派、任意路径或远程启停，令牌只在平板显示。 */
internal class PerformanceServer(
    private val token: String,
    private val log: PerformanceLog,
    private val timer: ScheduledExecutorService,
    private val status: () -> String,
) : Closeable {
    private val listener = ServerSocket()
    @Volatile private var active: Socket? = null

    /** 单连接串行服务，限制请求头、空闲时间及整个下载时间。0 由系统分配端口。 */
    fun start(port: Int = PORT): Int {
        listener.reuseAddress = true
        listener.bind(InetSocketAddress(port), 4)
        thread(name = "performance-read", isDaemon = true) {
            while (!listener.isClosed) {
                val socket = runCatching { listener.accept() }.getOrNull() ?: break
                active = socket
                try {
                    socket.use {
                        if (listener.isClosed) return@thread
                        val address = it.inetAddress
                        if (!address.isLoopbackAddress && !address.isSiteLocalAddress) return@use
                        val timeout = timer.schedule({ runCatching { socket.close() } }, 30, TimeUnit.SECONDS)
                        try {
                            it.soTimeout = 2500
                            respond(it)
                        } finally {
                            timeout.cancel(false)
                        }
                    }
                } catch (_: Exception) {
                    // 客户端断开、超时或请求损坏不应中断后续读取。
                } finally {
                    active = null
                }
            }
        }
        return listener.localPort
    }

    /** 只处理两个固定 GET 路径。拒绝 URL 令牌，避免凭据进入访问日志。 */
    private fun respond(socket: Socket) {
        val input = socket.getInputStream().buffered()
        val request = StringBuilder()
        while (!request.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0 || request.length >= 4096) return
            request.append(next.toChar())
        }
        val lines = request.toString().split("\r\n")
        val output = socket.getOutputStream().buffered()
        fun headers(code: String, type: String, length: Long) {
            output.write(
                ("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                    "Connection: close\r\nCache-Control: no-store\r\n\r\n").toByteArray(),
            )
        }
        val authorization = lines.singleOrNull { it.startsWith("Authorization:", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
        val requestLine = lines.first().split(' ')
        when {
            !MessageDigest.isEqual("Bearer $token".toByteArray(), authorization.toByteArray()) ->
                headers("401 Unauthorized", "text/plain", 0)
            requestLine.size != 3 || requestLine[0] != "GET" -> headers("405 Method Not Allowed", "text/plain", 0)
            requestLine[1] == "/v1/status" -> {
                val body = status().toByteArray()
                headers("200 OK", "application/json", body.size.toLong())
                output.write(body)
            }
            requestLine[1] == "/v1/log" ->
                log.download({ headers("200 OK", "application/x-ndjson", it) }, output)
            else -> headers("404 Not Found", "text/plain", 0)
        }
        output.flush()
    }

    /** 同时断开正在下载的客户端，让关闭不依赖对端响应。 */
    override fun close() {
        runCatching { listener.close() }
        runCatching { active?.close() }
    }

    companion object {
        const val PORT = 8767
    }
}
