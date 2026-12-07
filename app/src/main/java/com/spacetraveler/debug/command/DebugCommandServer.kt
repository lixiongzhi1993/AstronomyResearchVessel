package com.spacetraveler.debug.command

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * 局域网调试指令通道（HTTP，仅可调试包）。
 *
 * ## 它解决什么问题
 *
 * 验证「摆位 → 看一眼 → 调参数」时，编译期开关（`DebugSwitches`）每改一个数都要
 * 重编 + 重装。本通道让摆位、朝向、档位变成**请求级**操作，改一次只看一次日志。
 *
 * ## 为什么是 HTTP + 明文
 *
 * 只用 `ServerSocket` 手写最小 HTTP/1.1（GET 一行请求头），不引第三方框架：
 * 依赖零、行为可见、出问题一眼能看出是解析错还是网络错。宿主侧用
 * `Invoke-WebRequest` / `curl` 就能发，不需要额外客户端。
 *
 * 模拟器上主机访问不到设备回环，需先 `adb forward tcp:[DEBUG_COMMAND_PORT] tcp:[DEBUG_COMMAND_PORT]`；
 * 真机在同一 Wi-Fi 下直接发 `http://<设备 IP>:8765/cmd?c=...`。
 *
 * ## 安全边界
 *
 * - 只在 **debuggable 包**里启动（调用方判 `ApplicationInfo.FLAG_DEBUGGABLE`），
 *   release 包既没有 `INTERNET` 权限（`app/src/debug/AndroidManifest.xml`）也不会起线程。
 * - 只接受 `GET`，不落盘、不回传任何用户数据；能做的只有"摆船 / 转向 / 换档 / 打状态"。
 * - 没有鉴权：局域网内任何人都能发。调试期可接受，但**不要带这个包去公开场合**。
 *
 * ## 线程模型
 *
 * 单线程 accept + 串行处理请求（请求都是几十字节，没必要并发）。
 * 解析出的指令投进 [sink] 当时给出的 [DebugCommandInbox]，由帧循环执行 —— 本类**从不**碰飞行状态。
 *
 * ## 谁持有它（2026-12-05 起）
 *
 * 进程内**只有一个实例**，由 [DebugCommandChannel] 在第一次 `claim` 时创建并把套接字绑住；
 * Stage 关掉时只交还“消费者身份”，**不关套接字**。原来两个 Stage 各建一个、靠重试绕
 * `EADDRINUSE` 的做法已删除（审查 R10：重叠窗口里指令会落到即将销毁的那一侧）。
 *
 * @param sink 取“当前活跃 Stage 的指令队列”；**每次请求时解析**（不是构造时固定），
 *   交接空窗期返回 `null`，此时回 503 而不是投给任意一侧
 * @param port 监听端口（见 [DEBUG_COMMAND_PORT]）
 */
class DebugCommandServer(
    private val sink: () -> DebugCommandInbox?,
    private val port: Int = DEBUG_COMMAND_PORT,
) {

    /** accept 循环所在的守护线程；`null` = 还没启动。 */
    private var acceptThread: Thread? = null

    /** 监听套接字；[close] 之后置空。 */
    @Volatile
    private var serverSocket: ServerSocket? = null

    /** 循环开关。`close()` 置 `false` 并关套接字，让阻塞中的 `accept` 抛出来结束。 */
    @Volatile
    private var running = false

    /**
     * 启动监听。**幂等**：已经在跑就直接返回 `true`。
     *
     * 端口被占用时只打一行日志并返回 `false`，不抛异常 —— 调试通道起不来
     * 不应该让整个 Stage 起不来。
     *
     * @return `true` = 已在监听
     */
    fun start(): Boolean {
        if (acceptThread != null) return true
        val socket =
            try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            } catch (t: Throwable) {
                Log.w(TAG, "DEBUG-CMD: 指令通道启动失败 port=$port -> ${t.javaClass.simpleName}: ${t.message}")
                return false
            }
        serverSocket = socket
        running = true
        acceptThread =
            thread(name = "debug-command-server", isDaemon = true) {
                acceptLoop(socket)
            }
        Log.i(
            TAG,
            "DEBUG-CMD: 指令通道已监听 0.0.0.0:$port" +
                "（模拟器先 adb forward tcp:$port tcp:$port；GET /cmd?c=help）",
        )
        return true
    }

    /** 关闭监听并结束线程。**幂等**，可从 `dispose()` 随时调用。 */
    fun close() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client =
                try {
                    socket.accept()
                } catch (t: Throwable) {
                    // 关套接字会让 accept 抛 SocketException —— 那是正常退出，不报错
                    if (running) {
                        Log.w(TAG, "DEBUG-CMD: accept 失败 -> ${t.javaClass.simpleName}: ${t.message}")
                    }
                    break
                }
            try {
                serve(client)
            } catch (t: Throwable) {
                Log.w(TAG, "DEBUG-CMD: 请求处理失败 -> ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                runCatching { client.close() }
            }
        }
        Log.i(TAG, "DEBUG-CMD: 指令通道已关闭")
    }

    /**
     * 处理一条连接：读请求行 + 请求头，回一段纯文本。
     *
     * 只解析 `GET <path>?c=<指令> HTTP/1.x`。请求头整体读掉再关连接，
     * 否则客户端还在写的时候我们 close 会触发 RST，宿主机看到的是一次连接错误。
     */
    private fun serve(client: Socket) {
        client.soTimeout = SOCKET_TIMEOUT_MS
        val reader =
            BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8), REQUEST_READER_BUFFER)
        val requestLine = reader.readLine() ?: return
        var headerLines = 0
        while (headerLines < MAX_HEADER_LINES) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            headerLines++
        }

        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: ""
        val target = parts.getOrNull(1) ?: "/"
        if (!method.equals("GET", ignoreCase = true)) {
            writeResponse(client, status = "405 Method Not Allowed", body = "只支持 GET\n")
            return
        }

        val path = target.substringBefore('?')
        val query = target.substringAfter('?', missingDelimiterValue = "")
        when (path) {
            "/", "/help", "/index.html" ->
                writeResponse(client, status = "200 OK", body = DebugCommandParser.HELP + "\n")
            "/cmd" -> handleCommand(client, query)
            else -> writeResponse(client, status = "404 Not Found", body = "未知路径「$path」\n" + DebugCommandParser.HELP)
        }
    }

    private fun handleCommand(client: Socket, query: String) {
        val commandText = queryParameter(query, "c").orEmpty()
        val result = DebugCommandParser.parse(commandText)
        val inbox = sink()
        val body =
            when (result) {
                is DebugCommandParseResult.Accepted -> {
                    // 交接空窗期（旧 Stage 已交还、新 Stage 还没 claim）：宁可让脚本重试，
                    // 也不能把指令投给任意一侧 —— 那正是 R10 的缺陷形态（回了 ok 但画面没变）
                    if (inbox == null) {
                        writeResponse(
                            client,
                            status = "503 Service Unavailable",
                            body = "交接中：当前没有活跃 Stage 消费调试指令（旧 Stage 已关闭、新 Stage 还没接管）。" +
                                "请 1 s 后重试。\n",
                        )
                        Log.w(TAG, "DEBUG-CMD: 收到「$commandText」但当前无活跃消费者，已回 503")
                        return
                    }
                    val request = inbox.submit(result.command)
                    // 等帧循环执行完再回话：`status` 这类查询因此能一次拿到真状态，
                    // 脚本不用再去 logcat 里捞（见 [DebugCommandRequest] 的说明）
                    val executed = request.awaitResult()
                    if (executed != null) {
                        "ok: ${result.command.describe()}\n$executed\n"
                    } else {
                        val pending = inbox.pendingCount
                        "ok: ${result.command.describe()}（已排队，pending=$pending，下一帧执行；" +
                            "本次未在 ${DebugCommandInbox.DEFAULT_EXECUTION_TIMEOUT_MS} ms 内执行）\n"
                    }
                }
                is DebugCommandParseResult.Rejected ->
                    "error: ${result.reason}\n\n" + DebugCommandParser.HELP + "\n"
                DebugCommandParseResult.Help -> DebugCommandParser.HELP + "\n"
            }
        val status =
            if (result is DebugCommandParseResult.Rejected) "400 Bad Request" else "200 OK"
        Log.i(
            TAG,
            "DEBUG-CMD: 收到「$commandText」→ " +
                when (result) {
                    is DebugCommandParseResult.Accepted -> "已排队「${result.command.describe()}」"
                    is DebugCommandParseResult.Rejected -> "已拒绝（${result.reason}）"
                    DebugCommandParseResult.Help -> "帮助"
                },
        )
        writeResponse(client, status = status, body = body)
    }

    /**
     * 写一个最小的 HTTP/1.1 响应。
     *
     * `Content-Length` 必须按 **UTF-8 字节数**算（中文一个字符 3 字节），
     * 按字符数算会让宿主机端的 HTTP 客户端一直等后续字节。
     */
    private fun writeResponse(
        client: Socket,
        status: String,
        body: String,
    ) {
        val payload = body.toByteArray(Charsets.UTF_8)
        val header =
            "HTTP/1.1 $status\r\n" +
                "Content-Type: text/plain; charset=utf-8\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Connection: close\r\n" +
                "\r\n"
        val output = client.getOutputStream()
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(payload)
        output.flush()
    }

    /**
     * 从 `a=1&c=planet%2080` 里取一个参数（URL 解码）。
     *
     * @return 参数值；没有该参数时 `null`（与"参数为空串"区分开）
     */
    private fun queryParameter(
        query: String,
        name: String,
    ): String? {
        if (query.isEmpty()) return null
        query.split('&').forEach { pair ->
            val key = pair.substringBefore('=', missingDelimiterValue = "")
            if (key.equals(name, ignoreCase = true)) {
                val raw = pair.substringAfter('=', missingDelimiterValue = "")
                return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        return null
    }

    private companion object {
        /** 与 `DebugSwitches` 里其它调试开关同一个日志标签，方便一次 `adb logcat -s` 过滤。 */
        const val TAG = "SpaceTraveler"

        /** 单条连接的超时（毫秒）：宿主机脚本卡死时不能把 accept 线程一起拖住。 */
        const val SOCKET_TIMEOUT_MS = 3_000

        /** 请求头最多读几行（`Invoke-WebRequest` 会带 5–8 行，留余量）。 */
        const val MAX_HEADER_LINES = 32

        /** 读请求行的缓冲（指令文本不可能超过它；超长会被 readLine 截断而不是爆内存）。 */
        const val REQUEST_READER_BUFFER = 4 * 1_024
    }
}

/**
 * 调试指令通道的监听端口。
 *
 * **8766**：第一版选的是 8765，实测在开发机上被一个无关进程（`zhiyuan-agent.exe`）
 * 占了 127.0.0.1:8765，`adb forward` 直接报 "cannot bind listener"，
 * 于是请求打到别人的服务上（回的是 404）—— 现象很像"指令通道没起来"。
 * 现在避开了 8765；再撞端口时改这里一处（`adb forward` 命令与
 * `tools/debug/send-command.ps1` 从 [DEBUG_COMMAND_PORT] 读，不用另改）。
 *
 * 选在 87xx 是因为 PICO 工具链的默认端口散落在 8000–9000，但没有一个用到 8766。
 */
const val DEBUG_COMMAND_PORT = 8766
