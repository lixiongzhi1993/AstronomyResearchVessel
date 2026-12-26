package com.spacetraveler.media.adapter

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import com.spacetraveler.debug.perf.ProbeMeter
import com.spacetraveler.media.MediaPlaybackPhase
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionState
import com.spacetraveler.media.MediaSource

/**
 * 窗口与沉浸空间共用一份 [MediaSessionState]、一个解码器和一条视频输出。
 * 在主线程创建解码器，Android 将回调送到创建它的 Looper。换源后仅接收当前实例的回调。
 *
 * 进度条需要定位到非关键帧。Android 的 SEEK_CLOSEST 从同步点解码至目标附近的实际帧，
 * 输出经 [MediaVideoOutput] 交给空间材质，投影切换不用重新打开片源。
 */
class MediaPlayerRig(context: Context) {
    private val appContext = context.applicationContext
    val state = MediaSessionState()

    var videoOutput = MediaVideoOutput()
        private set

    private val sinks = LinkedHashSet<MediaPlayerSink>()
    private var decoder: MediaPlayer? = null
    private var pendingAutoPlay = false

    var isReleased = false
        private set

    fun addSink(sink: MediaPlayerSink) {
        if (!isReleased) sinks.add(sink)
    }

    fun removeSink(sink: MediaPlayerSink) {
        sinks.remove(sink)
    }

    /** 支持网页、本机文档选择器与文件地址，content URI 由系统解析授权和文件区间。 */
    fun openRemote(
        url: String,
        projection: MediaProjection,
        title: String,
        autoPlay: Boolean,
    ) {
        if (isReleased) return
        state.onSourceRequested(
            source = MediaSource.forProjection(projection),
            projection = projection,
            remoteUrl = url,
            remoteTitle = title,
        )
        prepare(autoPlay, "外部源=$title") { player ->
            val uri = Uri.parse(url)
            if (uri.scheme == "content" || uri.scheme == "file") {
                player.setDataSource(appContext, uri)
            } else {
                player.setDataSource(url)
            }
        }
    }

    /** 同一内置片源从隐藏状态恢复时保留播放位置。 */
    fun open(source: MediaSource, projection: MediaProjection, autoPlay: Boolean) {
        if (isReleased) return
        val current = state.snapshot
        if (decoder != null && current.source == source && !current.isRemote &&
            current.phase != MediaPlaybackPhase.IDLE && current.phase != MediaPlaybackPhase.ERROR
        ) {
            state.setProjection(projection)
            pendingAutoPlay = autoPlay
            maybeAutoPlay()
            return
        }
        state.onSourceRequested(source, projection)
        prepare(autoPlay, "源=${source.logName}") { player ->
            appContext.assets.openFd(source.assetPath).use { player.setDataSource(it) }
        }
    }

    private inline fun prepare(autoPlay: Boolean, label: String, setSource: (MediaPlayer) -> Unit) {
        val replace = decoder != null
        if (replace) {
            detachAndRelease()
            videoOutput = MediaVideoOutput()
        }
        pendingAutoPlay = autoPlay
        runCatching {
            val player = MediaPlayer()
            decoder = player
            listen(player)
            if (replace) sinks.toList().forEach { it.onPlayerAttached(videoOutput) }
            player.setSurface(videoOutput.decoderSurface())
            setSource(player)
            val volume = state.snapshot.volumeScale
            player.setVolume(volume, volume)
            player.prepareAsync()
            Log.i(TAG, "MEDIA-PLAYER: 已请求 prepareAsync $label 投影=${state.snapshot.projection.logName} 自动播=$autoPlay")
        }.onFailure {
            pendingAutoPlay = false
            Log.w(TAG, "MEDIA-PLAYER: 准备失败 $label", it)
            state.onError("无法打开片源（${it.javaClass.simpleName}）")
        }
    }

    private fun listen(player: MediaPlayer) {
        player.setOnPreparedListener { owner ->
            if (decoder !== owner) return@setOnPreparedListener
            val durationMs = owner.duration.toLong()
            Log.i(TAG, "MEDIA-PLAYER: onPrepared 片长=${durationMs}ms")
            state.onPrepared(durationMs)
        }
        player.setOnVideoSizeChangedListener { owner, width, height ->
            if (decoder === owner) {
                Log.i(TAG, "MEDIA-PLAYER: onVideoSizeChanged ${width}x$height")
                state.onVideoSize(width, height)
            }
        }
        player.setOnCompletionListener { owner ->
            if (decoder === owner) {
                Log.i(TAG, "MEDIA-PLAYER: onCompleted")
                state.onCompleted()
            }
        }
        player.setOnSeekCompleteListener { owner ->
            if (decoder !== owner) return@setOnSeekCompleteListener
            // 暂停时没有逐帧轮询，仍然读取解码器报告的位置。
            val position = owner.currentPosition.toLong()
            Log.i(TAG, "MEDIA-PLAYER: 定位回读=${position}ms 阶段=${state.snapshot.phase}")
            if (position >= 0L) state.onPositionTick(position)
        }
        player.setOnErrorListener { owner, what, extra ->
            if (decoder === owner) {
                pendingAutoPlay = false
                Log.w(TAG, "MEDIA-PLAYER: onError 错误码=$what/$extra")
                state.onError("播放错误（$what/$extra）")
            }
            true
        }
    }

    private fun maybeAutoPlay() {
        if (!pendingAutoPlay || state.snapshot.phase != MediaPlaybackPhase.READY) return
        pendingAutoPlay = false
        play()
    }

    fun togglePlayPause() {
        if (state.snapshot.isPlaying) pause() else play()
    }

    fun play() {
        val player = decoder ?: return
        val restart = state.snapshot.phase == MediaPlaybackPhase.ENDED
        if (restart) {
            if (!state.requestRestart()) return
        } else if (!state.requestPlay()) {
            return
        }
        runCatching {
            if (restart) player.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
            player.start()
            Log.i(TAG, "MEDIA-PLAYER: onStarted")
        }.onFailure {
            Log.w(TAG, "MEDIA-PLAYER: 播放失败", it)
            state.onError("播放失败")
        }
    }

    fun pause() {
        val player = decoder ?: return
        if (state.requestPause()) pauseDecoder(player)
    }

    private fun pauseDecoder(player: MediaPlayer) {
        runCatching {
            player.pause()
            Log.i(TAG, "MEDIA-PLAYER: onPaused")
        }.onFailure {
            Log.w(TAG, "MEDIA-PLAYER: 暂停失败", it)
            state.onError("暂停失败")
        }
    }

    fun seekToFraction(fraction: Float) {
        val player = decoder ?: return
        if (!state.snapshot.canPlay) return
        state.seekToFraction(fraction) { targetMs ->
            val result = runCatching { player.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }
                .onFailure { Log.w(TAG, "MEDIA-PLAYER: 定位失败", it) }
            Log.i(TAG, "MEDIA-PLAYER: seekTo 目标=${targetMs}ms 受理=${result.isSuccess} 模式=SEEK_CLOSEST")
            result.isSuccess
        }
    }

    fun setVolumePercent(percent: Int) {
        if (isReleased) return
        val scale = state.setVolumePercent(percent)
        decoder?.let { player -> runCatching { player.setVolume(scale, scale) } }
    }

    fun onFrameTick() {
        ProbeMeter.measure("video.positionPoll") {
            val player = decoder ?: return
            maybeAutoPlay()
            if (!state.snapshot.isPlaying) return
            runCatching { player.currentPosition.toLong() }.onSuccess {
                if (it >= 0L) state.onPositionTick(it)
            }
        }
    }

    fun pauseForHidden() {
        if (isReleased) return
        pendingAutoPlay = false
        if (!state.onWindowHidden()) return
        decoder?.let(::pauseDecoder)
        Log.i(TAG, "MEDIA-PLAYER: 窗口隐藏 → 已暂停，位置保留在 ${state.snapshot.positionMs}ms")
    }

    fun onWindowResumed() {
        if (!isReleased) Log.i(TAG, "MEDIA-PLAYER: 窗口恢复（不自动播）phase=${state.snapshot.phase}")
    }

    fun setProjection(projection: MediaProjection) {
        state.setProjection(projection)
    }

    /** 先断开回调和两个场景，再释放写入 Surface 的解码器，最后释放输出。 */
    private fun detachAndRelease() {
        val old = decoder
        decoder = null
        sinks.toList().forEach { runCatching { it.onPlayerDetached() } }
        runCatching { old?.release() }.onFailure { Log.w(TAG, "MEDIA-PLAYER: 解码器释放失败", it) }
        runCatching { videoOutput.close() }.onFailure { Log.w(TAG, "MEDIA-PLAYER: 视频输出释放失败", it) }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        pendingAutoPlay = false
        detachAndRelease()
        sinks.clear()
        state.reset()
        Log.i(TAG, "MEDIA-PLAYER: 已释放（关闭窗口）")
    }

    private companion object {
        const val TAG = "SpaceTraveler"
    }
}
