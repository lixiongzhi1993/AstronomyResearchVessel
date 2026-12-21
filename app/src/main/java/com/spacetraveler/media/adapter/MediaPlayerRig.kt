package com.spacetraveler.media.adapter

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.content.res.AssetFileDescriptor
import android.util.Log
import com.pico.spatial.core.ecs.video.CypressMediaPlayer
import com.pico.spatial.core.ecs.video.CypressMediaPlayerCallback
import com.pico.spatial.core.ecs.video.CypressMediaPlayerErrorCode
import com.spacetraveler.debug.perf.ProbeMeter
import com.spacetraveler.media.MediaPlaybackPhase
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionState
import com.spacetraveler.media.MediaSource

/**
 * 播放器的**唯一持有者**：一个 `CypressMediaPlayer` + 一份 [MediaSessionState]。
 *
 * ## 为什么单独一层
 *
 * 平台播放器没有可订阅状态，而界面（控制条、进度）需要一个能跟着重组的快照。
 * 这一层把"平台回调 → 领域状态转移"接起来，界面只读 `state.snapshot`。
 *
 * ## 生命周期口径（M5 / M6）
 *
 * | 事件 | 这里做什么 |
 * | --- | --- |
 * | 窗口隐藏（`ON_STOP`） | [pauseForHidden]：只 `pause()`，**不释放**播放器，位置保留 |
 * | 窗口关闭（`ON_DESTROY`） | [release]：`stop()` → `close()`，状态清空（下次 0:00） |
 *
 * ## 线程
 *
 * 平台回调可能来自解码线程。先切回主线程并检查播放器归属，再与 Compose 事件共用状态机。
 * 播放器可能已被平台在后台释放（例如窗口销毁顺序与我们不同），此时失败只记日志、不改状态机。
 *
 * @param context 只用 `applicationContext` 打开 assets；不持有 Activity
 */
class MediaPlayerRig(context: Context) {

    /** 应用上下文：`assets.openFd(...)` 用。 */
    private val appContext: Context = context.applicationContext

    /** 领域状态机（唯一写者）。界面通过 [state] 读快照。 */
    val state = MediaSessionState()

    /**
     * 平台播放器：**首次取用时创建**，不等片源。
     *
     * 原因：视频网格在 `SpatialView.initial` 里就要 `VideoPlayerComponent(player, …)` 绑上，
     * 而片源（`setDataSource`）是之后的事。先有播放器、后有片源，与官方样例的顺序一致。
     */
    val player: CypressMediaPlayer
        get() =
            playerHolder
                ?: CypressMediaPlayer()
                    .also { created ->
                        created.registerCypressMediaPlayerCallback(callbackFor(created))
                        playerHolder = created
                    }

    /** 播放器实例（`null` = 还没建过，或已 [release]）。 */
    private var playerHolder: CypressMediaPlayer? = null

    /**
     * 换源时要通知的渲染载体（主线程读写）。
     *
     * 可能有**多个**：系统显示屏窗口（平面预览）与沉浸 Stage（球面）各有一个，
     * 同一个播放器换源时两边都要跟着重建（见 [MediaPlayerSink]）。
     */
    private val sinks = LinkedHashSet<MediaPlayerSink>()

    /** 登记一个渲染载体（重复登记只保留一份）。 */
    fun addSink(sink: MediaPlayerSink) {
        sinks.add(sink)
    }

    /** 注销渲染载体（与 [addSink] 成对）。 */
    fun removeSink(sink: MediaPlayerSink) {
        sinks.remove(sink)
    }

    /** 当前片源的资产句柄：`setDataSource` 之后播放器仍会读它，所以保持到 [release]。 */
    private var sourceDescriptor: AssetFileDescriptor? = null

    /**
     * `content://` 片源的文件描述符。
     *
     * 与 [sourceDescriptor] 分开存：`AssetFileDescriptor` 包着 `ParcelFileDescriptor`，
     * 而 `ParcelFileDescriptor` 自己也要关 —— 关外层时内部会一起关，但"谁建的谁关"要保持清晰，
     * 免得以后有人只关了一个。
     */
    private var contentDescriptor: AssetFileDescriptor? = null

    /** 已经 [release] 过：之后的回调一律丢弃（平台可能还留着一两次异步回调）。 */
    private var released: Boolean = false

    private val main = Handler(Looper.getMainLooper())
    private var seekCompleted = false

    /** 平台回调收口：全部转成一次状态转移，并统一打日志（`MEDIA-PLAYER:` 前缀便于 logcat 过滤）。 */
    private fun callbackFor(owner: CypressMediaPlayer): CypressMediaPlayerCallback =
        object : CypressMediaPlayerCallback {
            private fun dispatch(action: () -> Unit) {
                main.post { if (currentPlayer() === owner) action() }
            }

            override fun onPrepared() = dispatch {
                val durationMs = owner.getDuration()
                Log.i(TAG, "MEDIA-PLAYER: onPrepared 片长=${durationMs}ms")
                state.onPrepared(durationMs)
            }

            override fun onStarted() = dispatch {
                Log.i(TAG, "MEDIA-PLAYER: onStarted")
                state.onStarted()
            }

            override fun onPaused() = dispatch {
                Log.i(TAG, "MEDIA-PLAYER: onPaused")
                state.onPaused()
            }

            override fun onStopped() = dispatch {
                Log.i(TAG, "MEDIA-PLAYER: onStopped")
                state.onStopped()
            }

            override fun onCompleted() = dispatch {
                Log.i(TAG, "MEDIA-PLAYER: onCompleted")
                state.onCompleted()
            }

            override fun onSeekToCompleted() = dispatch {
                // 由下一次位置轮询回读解码器，暂停时也只额外读一次。
                seekCompleted = true
                Log.i(TAG, "MEDIA-PLAYER: onSeekToCompleted")
            }

            override fun onError(errorCode: CypressMediaPlayerErrorCode) = dispatch {
                Log.w(TAG, "MEDIA-PLAYER: onError 错误码=$errorCode")
                state.onError("播放错误：$errorCode")
            }

            override fun onVideoSizeChanged(width: Int, height: Int) = dispatch {
                Log.i(TAG, "MEDIA-PLAYER: onVideoSizeChanged ${width}x${height}")
                state.onVideoSize(width, height)
            }
        }

    /**
     * 打开**外部片源**（网页视频 / 本机视频 / 网络磁盘）并 `prepareAsync()`。
     *
     * ## 与 [open] 的五点不同
     *
     * | | [open]（内置样例） | 本方法（外部片源） |
     * | --- | --- | --- |
     * | 数据来源 | APK assets 的 `openFd` | `content://` 走 `openFileDescriptor`，其余走 `setDataSource(String)` |
     * | 幂等 | 同一 `MediaSource` 不重开 | **不幂等**：同一个 URL 也重开（网页上的视频可能换了清晰度但 URL 不变） |
     * | 状态里的 `source` | 真实样例 | 同投影的样例（占位，画法由 `projection` 决定） |
     * | 状态里的 `remoteUrl` | `null` | 传入的地址 |
     * | 失败原因 | "assets/... 打不开" | 地址本身（"http 403" 之类由平台回调给） |
     *
     * ## 为什么 `content://` 要特殊处理
     *
     * 平台的 `CypressMediaPlayer.setDataSource(String)` 走的是 `MediaExtractor` 的
     * 路径式入口，`content://` 不是文件路径。所以先向 `ContentResolver` 要一个
     * `ParcelFileDescriptor`，再包成 `AssetFileDescriptor` 交给平台那个重载 ——
     * 这与播放 assets 走的是同一条"文件描述符"路径，行为已验证。
     *
     * @param url 片源地址（`http(s)://` / `content://` / `file://`）
     * @param projection 投影（决定网格与立体打包；与外部片源的真实画幅无关，由用户选）
     * @param title 给读数看的短名（文件名 / 网页标题）
     * @param autoPlay 首帧到了是否立刻播
     */
    fun openRemote(
        url: String,
        projection: MediaProjection,
        title: String,
        autoPlay: Boolean,
    ) {
        if (released) return
        state.onSourceRequested(
            source = MediaSource.forProjection(projection),
            projection = projection,
            remoteUrl = url,
            remoteTitle = title,
        )
        // 换源 = 换播放器实例（平台不允许二次 `setDataSource`，见 [open] 里那条实测）。
        releasePlayerForReswap()
        val player = player
        sinks.toList().forEach { it.onPlayerAttached(player) }
        pendingAutoPlay = autoPlay

        val opened =
            if (url.startsWith("content://")) {
                openContentUri(url, player)
            } else {
                runCatching { player.setDataSource(url) }
                    .onFailure { Log.w(TAG, "MEDIA-PLAYER: setDataSource(URL) 抛异常 -> ${it.message}") }
                    .getOrDefault(false)
            }
        if (!opened) {
            state.onError("打不开片源：$url")
            return
        }
        val prepared =
            runCatching { player.prepareAsync() }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: prepareAsync 抛异常 -> ${it.message}") }
                .getOrDefault(false)
        if (!prepared) {
            state.onError("prepareAsync 失败")
            return
        }
        player.setVolume(state.snapshot.volumeScale)
        Log.i(TAG, "MEDIA-PLAYER: 已请求 prepareAsync 外部源=$title 投影=${projection.logName} 自动播=$autoPlay")
    }

    /**
     * 用 `ContentResolver` 的文件描述符打开 `content://` 片源。
     *
     * @return 平台是否接受这个数据源
     */
    private fun openContentUri(url: String, player: CypressMediaPlayer): Boolean {
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        val pfd =
            runCatching { appContext.contentResolver.openFileDescriptor(uri, "r") }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: 打开 content:// 失败 -> ${it.message}") }
                .getOrNull()
                ?: return false
        val length = pfd.statSize.takeIf { it > 0 } ?: android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH
        val descriptor = android.content.res.AssetFileDescriptor(pfd, 0, length)
        contentDescriptor = descriptor
        return runCatching { player.setDataSource(descriptor) }
            .onFailure { Log.w(TAG, "MEDIA-PLAYER: setDataSource(fd) 抛异常 -> ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 换源前拆掉旧播放器（组件解绑 → stop → close）。
     *
     * 抽成一个方法是因为"内置样例"与"外部片源"两条入口都要这一段，抄两份迟早漂。
     */
    private fun releasePlayerForReswap() {
        val old = playerHolder ?: return
        // 先把组件解绑：组件还引用旧实例时直接 close 会让引擎在渲染线程上访问失效对象。
        sinks.toList().forEach { it.onPlayerDetached() }
        playerHolder = null
        seekCompleted = false
        runCatching { old.stop() }
            .onFailure { Log.w(TAG, "MEDIA-PLAYER: 换源前 stop 抛异常 -> ${it.message}") }
        runCatching { old.close() }
            .onFailure { Log.w(TAG, "MEDIA-PLAYER: 换源前 close 抛异常 -> ${it.message}") }
        closeSourceDescriptor()
    }

    /**
     * 打开片源并 `prepareAsync()`。
     *
     * 幂等：同一 `(source)` 已经准备过时只把状态拉回可播，不重复打开（避免重复解码器）。
     *
     * @param source 要播的内置样例片源
     * @param projection 当前投影（只用于状态读数；画法由 `MediaScreenRig` 决定）
     * @param autoPlay 首帧到了是否立刻播（探针与"点了播放再换源"两种入口用）
     */
    fun open(source: MediaSource, projection: MediaProjection, autoPlay: Boolean) {
        if (released) return
        if (state.snapshot.source == source &&
            state.snapshot.phase != MediaPlaybackPhase.IDLE &&
            !state.snapshot.isRemote
        ) {
            // 同一片源已经打开过（隐藏后再打开会走到这里）：不重开解码器，只把状态置为可播。
            Log.i(TAG, "MEDIA-PLAYER: 片源未变（${source.assetPath}），复用已准备的播放器")
            state.setProjection(projection)
            pendingAutoPlay = autoPlay
            if (state.snapshot.phase == MediaPlaybackPhase.READY) {
                maybeAutoPlay()
            }
            return
        }

        state.onSourceRequested(source, projection)
        // 换源 = 换播放器实例。
        //
        // 平台的 `CypressMediaPlayer` **不能二次 `setDataSource`**：实测在已经播过一次的实例上
        // 再设源，原生状态机会打印 `NativeVideoPlayerWrapper: state 4 is invalid` 并让
        // `setDataSource` / `prepareAsync` 全部失败，画面永远停在错误态（2026-12-06 模拟器）。
        // 先 `stop()` 也不行（换源前 stop 一样进 invalid），所以只能整体换一个实例：
        // 解绑旧组件 → 关旧实例 → 建新实例 → 重新绑定 → 设源。
        releasePlayerForReswap()
        val player = player
        sinks.toList().forEach { it.onPlayerAttached(player) }
        val descriptor =
            runCatching { appContext.assets.openFd(source.assetPath) }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: 打不开 assets/${source.assetPath} -> ${it.message}") }
                .getOrNull()
        if (descriptor == null) {
            state.onError("assets/${source.assetPath} 打不开")
            return
        }
        sourceDescriptor = descriptor
        pendingAutoPlay = autoPlay

        val ok =
            runCatching { player.setDataSource(descriptor) }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: setDataSource 抛异常 -> ${it.message}") }
                .getOrDefault(false)
        if (!ok) {
            state.onError("setDataSource 失败")
            return
        }
        val prepared =
            runCatching { player.prepareAsync() }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: prepareAsync 抛异常 -> ${it.message}") }
                .getOrDefault(false)
        if (!prepared) {
            state.onError("prepareAsync 失败")
            return
        }
        player.setVolume(state.snapshot.volumeScale)
        Log.i(
            TAG,
            "MEDIA-PLAYER: 已请求 prepareAsync 源=${source.logName} 投影=${projection.logName} " +
                "自动播=$autoPlay",
        )
    }

    /** 首帧到了之后要不要自动播：由 [open] 的 `autoPlay` 决定（探针=true，平板入口=false）。 */
    private var pendingAutoPlay: Boolean = false

    /** 状态机进入 `READY` 时调用：把"准备好了就播"的意图兑现一次。 */
    private fun maybeAutoPlay() {
        if (!pendingAutoPlay) return
        // 只在 READY 兑现：`onFrameTick` 每帧都会调这里，而 `prepareAsync` 到 `onPrepared`
        // 之间是 PREPARING。早先没有这道闸，首帧比回调早到时意图被"消费"掉却播不起来，
        // 结果窗口打开后一直停在 READY（2026-12-06 模拟器实测）。
        if (state.snapshot.phase != MediaPlaybackPhase.READY) return
        pendingAutoPlay = false
        play()
    }

    /** 播放 / 暂停（一个按钮，行为与 PICO 播放器一致：播完再按 = 从头播）。 */
    fun togglePlayPause() {
        if (state.snapshot.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    /** 开始或继续播放。 */
    fun play() {
        if (released) return
        val player = currentPlayer() ?: return
        // 播完之后平台 `play()` 不会自动回卷，先 seek 回 0。
        val phase = state.snapshot.phase
        if (phase == MediaPlaybackPhase.ENDED) {
            if (state.requestRestart()) {
                runCatching { player.seekTo(0L) }
            }
        } else if (!state.requestPlay()) {
            Log.i(TAG, "MEDIA-PLAYER: 当前不可播（phase=${state.snapshot.phase}），忽略")
            return
        }
        runCatching {
            // 暂停后优先恢复原解码会话。片尾回拖时底层可能已结束，只在拒绝恢复时重新启动。
            (phase == MediaPlaybackPhase.PAUSED && player.resume()) || player.play()
        }.onFailure { Log.w(TAG, "MEDIA-PLAYER: play 抛异常 -> ${it.message}") }
            .onSuccess { if (!it) Log.w(TAG, "MEDIA-PLAYER: 播放请求未受理") }
    }

    /** 暂停（位置保留）。 */
    fun pause() {
        if (released) return
        val player = currentPlayer() ?: return
        if (!state.requestPause()) return
        runCatching { player.pause() }
            .onFailure { Log.w(TAG, "MEDIA-PLAYER: pause 抛异常 -> ${it.message}") }
    }

    /** 按进度比例跳转；片长未知时忽略。 */
    fun seekToFraction(fraction: Float) {
        if (released) return
        val player = currentPlayer() ?: return
        state.seekToFraction(fraction) { targetMs ->
            val accepted = runCatching { player.seekTo(targetMs) }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: seekTo 抛异常 -> ${it.message}") }
                .getOrDefault(false)
            Log.i(TAG, "MEDIA-PLAYER: seekTo 目标=${targetMs}ms 受理=$accepted")
            accepted
        }
    }

    /** 音量百分比（0..100）。 */
    fun setVolumePercent(percent: Int) {
        if (released) return
        val scale = state.setVolumePercent(percent)
        currentPlayer()?.let { runCatching { it.setVolume(scale) } }
    }

    /** 播放中回灌平台位置。暂停定位后也读一次，避免把请求值当作回执。 */
    fun onFrameTick() {
        // 每次 `getCurrentPosition()` 都是一次跨进程调用，真机上可能是整帧里最贵的单个操作；
        // 它是"视频页为什么掉帧"的第一个要排除的嫌疑，所以单独记一条帧外任务。
        ProbeMeter.measure("video.positionPoll") {
            if (released) return
            val player = currentPlayer() ?: return
            maybeAutoPlay()
            val afterSeek = seekCompleted
            if (!state.snapshot.isPlaying && !afterSeek) return
            if (afterSeek) seekCompleted = false
            runCatching { player.getCurrentPosition() }.onSuccess {
                if (afterSeek) Log.i(TAG, "MEDIA-PLAYER: 定位回读=${it}ms 阶段=${state.snapshot.phase}")
                if (it >= 0L) state.onPositionTick(it)
            }
        }
    }

    /** 窗口被隐藏（`ON_STOP`）：暂停并保留一切；返回是否真的要暂停。 */
    fun pauseForHidden() {
        if (released) return
        if (!state.onWindowHidden()) return
        currentPlayer()?.let { runCatching { it.pause() } }
        Log.i(TAG, "MEDIA-PLAYER: 窗口隐藏 → 已暂停，位置保留在 ${state.snapshot.positionMs}ms")
    }

    /** 窗口重新可见（`ON_RESUME`）：不自动播，只把状态拉正（"打开就吵"是明确要避免的）。 */
    fun onWindowResumed() {
        if (released) return
        // 隐藏期间平台可能已经把播放器暂停了；这里只对齐读数，不调用 play()。
        Log.i(TAG, "MEDIA-PLAYER: 窗口恢复（不自动播）phase=${state.snapshot.phase}")
    }

    /** 切换投影：只改画法，播放器与进度都不动。 */
    fun setProjection(projection: MediaProjection) {
        state.setProjection(projection)
    }

    /** 窗口关闭（`ON_DESTROY`）：释放播放器与句柄，状态清空。 */
    fun release() {
        if (released) return
        released = true
        // 先把绑在播放器上的实体 / 组件全部拆掉（窗口预览 + 沉浸球面）。
        // 不拆就 close 会让引擎的渲染线程去访问已经销毁的原生播放器。
        sinks.toList().forEach { runCatching { it.onPlayerDetached() } }
        sinks.clear()
        playerHolder?.let { existing ->
            runCatching { existing.stop() }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: stop 抛异常 -> ${it.message}") }
            runCatching { existing.close() }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: close 抛异常 -> ${it.message}") }
        }
        playerHolder = null
        seekCompleted = false
        closeSourceDescriptor()
        state.reset()
        Log.i(TAG, "MEDIA-PLAYER: 已释放（关闭窗口）")
    }

    /** 是否已经释放（沉浸 Stage 据此拒绝再向它要播放器）。 */
    val isReleased: Boolean
        get() = released

    private fun currentPlayer(): CypressMediaPlayer? = if (released) null else playerHolder

    private fun closeSourceDescriptor() {
        runCatching { sourceDescriptor?.close() }
        sourceDescriptor = null
        // `content://` 的句柄：外层的 `AssetFileDescriptor` 会把内部 `ParcelFileDescriptor`
        // 一起关掉，所以只关外层。
        runCatching { contentDescriptor?.close() }
        contentDescriptor = null
    }

    private companion object {
        const val TAG = "SpaceTraveler"
    }
}
