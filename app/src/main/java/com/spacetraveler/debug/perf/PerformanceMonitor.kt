package com.spacetraveler.debug.perf

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.Inet4Address
import java.util.UUID
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 两个玩家舞台共享一个开关。舞台离场保留日志，只有设置关闭才删除。 */
object PerformanceMonitor {
    private const val KEY = "performance.enabled"
    private lateinit var app: Context
    private var stage: String? = null
    private var token: String? = null
    private val preferences get() = app.getSharedPreferences("spacetraveler_settings", Context.MODE_PRIVATE)

    /** 所有文件、端口操作按启停顺序排队。快速关开也会先回收旧文件再开始写。 */
    private val worker = ScheduledThreadPoolExecutor(1) {
        Thread(it, "performance-sampler").apply { isDaemon = true }
    }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(5, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    var enabled by mutableStateOf(false)
        private set
    var endpoint by mutableStateOf<String?>(null)
        private set
    var logFailed by mutableStateOf(false)
        private set

    @Volatile private var session: Session? = null
    internal val latest: PerformanceReading? get() = session?.reading
    internal val running: Boolean get() = session != null

    /** 生命周期事件与平板切换均在主线程发出。令牌只存进程内，切换舞台不换令牌。 */
    internal fun enter(context: Context, name: String) {
        if (!::app.isInitialized) {
            app = context.applicationContext
            enabled = preferences.getBoolean(KEY, false)
            // 没开启过的安装不启动后台工作。异常退出时补做上次未完成的清理。
            if (!enabled && preferences.contains(KEY)) clearLog()
        }
        if (name == stage) return
        stage = name
        restart()
    }

    /** 忽略已交接舞台迟到的离场，防止关闭新场景的监测。 */
    internal fun leave(name: String) {
        if (stage != name) return
        stage = null
        restart()
    }

    /** 只有玩家开关拥有清日志的权限，显隐和调试通道的 res reset 都不走这里。 */
    fun setMonitoring(value: Boolean) {
        if (value == enabled) return
        enabled = value
        preferences.edit().putBoolean(KEY, value).apply()
        restart()
        if (!value) {
            token = null
            clearLog()
        }
    }

    /** 帧循环关闭态只有一次空引用判断。 */
    internal fun record(name: String, frameNanos: Long, bodyNanos: Long) {
        val current = session ?: return
        if (current.name == name) {
            current.frames.record(frameNanos, bodyNanos)
            current.gaps?.beat()
        }
    }

    private fun restart() {
        val old = session
        session = null
        endpoint = null
        if (old != null) {
            val keepLog = enabled
            worker.execute { old.stop(keepLog) }
        }
        val name = stage ?: return
        if (!enabled) return
        val key = token ?: UUID.randomUUID().toString().replace("-", "").take(16).also { token = it }
        val next = Session(name, key)
        session = next
        worker.execute { if (session === next) next.start() }
    }

    /** 文件位于应用专属目录，可直接用 adb pull。外部卷不可用时仍可通过局域网读内部文件。 */
    private fun directory(): File = app.getExternalFilesDir(null) ?: app.filesDir

    private fun clearLog() {
        worker.execute {
            logFailed = runCatching {
                val external = app.getExternalFilesDir(null)?.let { PerformanceLog(it).delete() } ?: true
                PerformanceLog(app.filesDir).delete() && external
            }.getOrDefault(false).not()
            if (logFailed) Log.w("SpaceTraveler", "HUD-5: 性能日志回收失败")
        }
    }

    /** 从当前网络取局域网地址，断网时显示可用 adb 转发的回环地址。 */
    private fun localAddress(): String = runCatching {
        val network = app.getSystemService(ConnectivityManager::class.java)
        network?.getLinkProperties(network.activeNetwork)?.linkAddresses
            ?.map { it.address }?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull() ?: "127.0.0.1"

    /** 后台采样与日志在同一个线程上，HTTP 只读已发布的不可变快照。 */
    private class Session(val name: String, val key: String) {
        val frames = PerformanceFrames()
        val gaps = if (com.spacetraveler.platform.DiagnosticsGate.isEnabled(app)) FrameGapSampler() else null
        private var polling: ScheduledFuture<*>? = null
        @Volatile var reading: PerformanceReading? = null
        private val statistics = PerformanceStatistics()
        private val id = UUID.randomUUID().toString()
        private val log by lazy { PerformanceLog(directory()) }
        private lateinit var resources: PerformanceResources
        private var task: ScheduledFuture<*>? = null
        private var server: PerformanceServer? = null

        fun start() {
            resources = PerformanceResources(app)
            gaps?.let { polling = worker.scheduleWithFixedDelay(it::poll, 80, 80, TimeUnit.MILLISECONDS) }
            task = worker.scheduleWithFixedDelay({ sample() }, 1, 1, TimeUnit.SECONDS)
            runCatching {
                val reader = PerformanceServer(key, log, worker) {
                    reading?.json(id, name) ?: """{"version":1,"session":"$id","stage":"$name","frames":0}"""
                }
                server = reader
                reader.start()
                publishEndpoint()
            }.onFailure {
                server?.close()
                server = null
                if (session === this) endpoint = ""
                Log.w("SpaceTraveler", "HUD-5: 性能读取端口不可用", it)
            }
        }

        private fun publishEndpoint() {
            if (server == null) return
            val address = localAddress()
            if (session === this) endpoint = "$address:${PerformanceServer.PORT}   $key"
        }

        private fun sample() {
            runCatching {
                val batch = frames.drain()
                val rates = statistics.add(batch) ?: return
                val snapshot = resources.read(rates)
                reading = snapshot
                log.append(snapshot.json(id, name, batch))
                logFailed = false
                publishEndpoint()
            }.onFailure {
                if (!logFailed) Log.w("SpaceTraveler", "HUD-5: 性能采样或写入失败", it)
                logFailed = true
            }
        }

        fun stop(keepLog: Boolean) {
            polling?.cancel(false)
            task?.cancel(false)
            server?.close()
            server = null
            if (keepLog && task != null) sample() // 换舞台前保留不足一秒的尾段。
        }
    }
}
