package com.spacetraveler.media

import kotlin.math.roundToLong

/**
 * 播放阶段。命名对齐平台的 `CypressMediaPlayerCallback` 与官方样例的 `PlaybackState`，
 * 少一个 `BUFFERING`：平台回调没有 buffering 事件，自造一个只会变成永远停在那个状态。
 */
enum class MediaPlaybackPhase {

    /** 还没有片源（窗口刚建、或关闭后已清空）。 */
    IDLE,

    /** 已请求 `prepareAsync()`，还没等到 `onPrepared`。 */
    PREPARING,

    /** 首帧信息已到，可以播（还没开始播）。 */
    READY,

    /** 正在播。 */
    PLAYING,

    /** 暂停（或窗口被隐藏时强制暂停）。位置保留。 */
    PAUSED,

    /** 播完了。位置停在片尾，再按播放从头来。 */
    ENDED,

    /** 解码/打开失败。窗口保留并显示错误，关闭窗口才清。 */
    ERROR,
}

/**
 * 一次播放会话的**只读快照**：界面只读它，不直接读平台对象。
 *
 * @param phase 当前阶段
 * @param positionMs 当前播放位置（毫秒，0..durationMs）
 * @param durationMs 片长（毫秒；`PREPARING` 阶段是 0）
 * @param volumePercent 音量百分比（0..100，100 = 原始音量）
 * @param frameWidthPx 视频帧像素宽（`onVideoSizeChanged` 给；未知为 0）
 * @param frameHeightPx 视频帧像素高（同上）
 * @param projection 当前投影形态
 * @param source 当前片源（内置样例；播网页 / 本机视频时是"同一投影对应的样例"占位）
 * @param remoteUrl 直连片源地址（`http(s)://` / `content://` / `file://`）；`null` = 播内置样例
 * @param remoteTitle 直连片源的短名（文件名 / 网页标题），给读数与日志用
 * @param errorMessage 出错时的说明（只给日志/调试读数看，界面上只显示"播放失败"）
 * @param immersive 是否正在沉浸 Stage 里播（180° / 360°）。窗口据此显示"沉浸中"，
 *   并决定投影切换要不要进出 Stage。
 */
data class MediaSessionSnapshot(
    val phase: MediaPlaybackPhase = MediaPlaybackPhase.IDLE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volumePercent: Int = DEFAULT_VOLUME_PERCENT,
    val frameWidthPx: Int = 0,
    val frameHeightPx: Int = 0,
    val projection: MediaProjection = MediaProjection.FLAT_MONO,
    val source: MediaSource = MediaSource.SAMPLE_2D,
    val remoteUrl: String? = null,
    val remoteTitle: String? = null,
    val errorMessage: String? = null,
    val immersive: Boolean = false,
) {

    /** 是否在播"外部片源"（网页 / 本机 / 网络磁盘），而不是内置样例。 */
    val isRemote: Boolean
        get() = remoteUrl != null

    /** 读数用的片源名：外部片源优先，否则内置样例的中文名。 */
    val sourceLabel: String
        get() = remoteTitle?.takeIf { it.isNotBlank() } ?: source.logName

    /** 视频帧宽高比；尺寸未知时退回 16:9（见 [DEFAULT_FRAME_ASPECT]）。 */
    val frameAspect: Float
        get() =
            if (frameWidthPx > 0 && frameHeightPx > 0) {
                frameWidthPx.toFloat() / frameHeightPx.toFloat()
            } else {
                DEFAULT_FRAME_ASPECT
            }

    /** 播放进度 0..1（片长未知时为 0）。 */
    val positionFraction: Float
        get() =
            if (durationMs <= 0L) 0f
            else (positionMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)

    /** 现在按"播放"能不能起作用。 */
    val canPlay: Boolean
        get() =
            phase == MediaPlaybackPhase.READY ||
                phase == MediaPlaybackPhase.PAUSED ||
                phase == MediaPlaybackPhase.PLAYING ||
                phase == MediaPlaybackPhase.ENDED

    /** 是否正在出声（界面据此画暂停图标）。 */
    val isPlaying: Boolean
        get() = phase == MediaPlaybackPhase.PLAYING

    /** 音量 0..1（给 `setVolume` 的平台参数）。 */
    val volumeScale: Float
        get() = (volumePercent.coerceIn(0, 100)) / 100f
}

/** 默认音量 70%：足够听清、又不至于把舱内环境音完全压掉（阶梯 10%）。 */
const val DEFAULT_VOLUME_PERCENT: Int = 70

/**
 * 播放会话的**唯一写者**：平台回调与界面意图都只经过这里。
 *
 * ## 为什么要有这一层
 *
 * 平台的 `CypressMediaPlayer` 是"真值"，但它没有可订阅的状态；界面又不能在每次重组时
 * 去轮询 `getCurrentPosition()`（那是每帧一次跨进程调用）。所以这里存一份**可测的状态**，
 * 平台的每个回调进来只做一次纯状态转移；界面只读 [snapshot]。
 *
 * ## 线程与生命周期
 *
 * - 只在主线程被调用（平台回调在主线程，界面事件也在主线程）。
 * - **隐藏**（`ON_STOP`，窗口还在）：[onWindowHidden]，暂停并保留位置，不释放播放器。
 * - **关闭**（`ON_DESTROY`）：[reset]，回到 `IDLE`，位置归零（M6 的"清缓存"）。
 *
 * 这个类不引用 Android / PICO / Compose 的任何类型，可以直接 JVM 单测。
 */
class MediaSessionState {

    /** 当前快照；每次状态转移后重建（不可变，界面按引用比较即可重组）。 */
    var snapshot: MediaSessionSnapshot = MediaSessionSnapshot()
        private set

    /**
     * 快照变化的监听器集合。
     *
     * 为什么是**多个**而不是原来那个单槽回调：同一个播放器现在被两个组合树同时看着 ——
     * 系统显示屏窗口（控制条 / 读数）和沉浸 Stage（球面绑定）。单槽会让后挂的
     * 悄悄顶掉前一个，症状是"进了沉浸，窗口读数就不动了"。
     *
     * 只在主线程读写。
     */
    private val listeners = LinkedHashSet<(MediaSessionSnapshot) -> Unit>()

    /** 登记一个监听器（重复登记只保留一份）。 */
    fun addListener(listener: (MediaSessionSnapshot) -> Unit) {
        listeners.add(listener)
    }

    /** 注销监听器（与 [addListener] 成对，界面销毁时必须调用）。 */
    fun removeListener(listener: (MediaSessionSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * 隐藏前的播放意图：窗口被隐藏时我们要 `pause()`，但不该把"用户本来在播"忘掉。
     * 再次打开**不自动播**（否则打开就吵），只把这个意图用于调试读数。
     */
    var wasPlayingBeforeHidden: Boolean = false
        private set

    /** 播放按钮：返回 true = 调用方应让平台开始/继续播。 */
    fun requestPlay(): Boolean {
        val phase = snapshot.phase
        val allowed =
            phase == MediaPlaybackPhase.READY ||
                phase == MediaPlaybackPhase.PAUSED ||
                phase == MediaPlaybackPhase.PLAYING
        if (!allowed) return false
        // `ENDED` 走"从头播"：平台 `play()` 在结束后不会自动回卷，由调用方先 seekTo(0)。
        publish(snapshot.copy(phase = MediaPlaybackPhase.PLAYING, errorMessage = null))
        return true
    }

    /** 播完后再次播放要先把位置拉回 0。 */
    fun requestRestart(): Boolean {
        if (snapshot.phase != MediaPlaybackPhase.ENDED) return false
        publish(
            snapshot.copy(
                phase = MediaPlaybackPhase.PLAYING,
                positionMs = 0L,
                errorMessage = null,
            ),
        )
        return true
    }

    /** 暂停按钮：返回 true = 调用方应让平台 `pause()`。 */
    fun requestPause(): Boolean {
        if (snapshot.phase != MediaPlaybackPhase.PLAYING) return false
        publish(snapshot.copy(phase = MediaPlaybackPhase.PAUSED))
        return true
    }

    /** 换片源：回到 `PREPARING`，位置归零（旧片的位置对新片没有意义）。 */
    fun onSourceRequested(
        source: MediaSource,
        projection: MediaProjection,
        remoteUrl: String? = null,
        remoteTitle: String? = null,
    ) {
        publish(
            snapshot.copy(
                phase = MediaPlaybackPhase.PREPARING,
                positionMs = 0L,
                durationMs = 0L,
                frameWidthPx = 0,
                frameHeightPx = 0,
                source = source,
                remoteUrl = remoteUrl,
                remoteTitle = remoteTitle,
                projection = projection,
                errorMessage = null,
            ),
        )
    }

    /** 平台 `onPrepared`：片长已知，可以播。 */
    fun onPrepared(durationMs: Long) {
        if (snapshot.phase == MediaPlaybackPhase.ERROR) return
        publish(
            snapshot.copy(
                phase = MediaPlaybackPhase.READY,
                durationMs = durationMs.coerceAtLeast(0L),
                errorMessage = null,
            ),
        )
    }

    /** 平台 `onStarted`。 */
    fun onStarted() {
        if (snapshot.phase == MediaPlaybackPhase.ERROR) return
        publish(snapshot.copy(phase = MediaPlaybackPhase.PLAYING))
    }

    /** 平台 `onPaused`。 */
    fun onPaused() {
        if (snapshot.phase != MediaPlaybackPhase.PLAYING) return
        publish(snapshot.copy(phase = MediaPlaybackPhase.PAUSED))
    }

    /** 平台 `onStopped`（关闭窗口时会先收到）。 */
    fun onStopped() {
        publish(snapshot.copy(phase = MediaPlaybackPhase.IDLE, positionMs = 0L))
    }

    /** 平台 `onCompleted`：停在片尾，等用户再按播放。 */
    fun onCompleted() {
        publish(
            snapshot.copy(
                phase = MediaPlaybackPhase.ENDED,
                positionMs = snapshot.durationMs,
            ),
        )
    }

    /** 平台 `onError`：窗口保留、画错误态；关闭窗口才清。 */
    fun onError(message: String) {
        publish(snapshot.copy(phase = MediaPlaybackPhase.ERROR, errorMessage = message))
    }

    /** 平台 `onVideoSizeChanged`：面板宽高比要按它算。 */
    fun onVideoSize(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        publish(snapshot.copy(frameWidthPx = widthPx, frameHeightPx = heightPx))
    }

    /**
     * 进度推进（界面每秒读一次平台位置后回灌）。
     *
     * @param positionMs 平台 `getCurrentPosition()` 的读数；超出片长会被夹住
     */
    fun onPositionTick(positionMs: Long) {
        if (snapshot.phase != MediaPlaybackPhase.PLAYING && snapshot.phase != MediaPlaybackPhase.PAUSED) {
            return
        }
        val clamped = positionMs.coerceIn(0L, if (snapshot.durationMs > 0) snapshot.durationMs else positionMs)
        if (clamped == snapshot.positionMs) return
        publish(snapshot.copy(positionMs = clamped))
    }

    /** 平台接受定位后才显示请求值，完成后的实际位置以 [onPositionTick] 为准。 */
    fun seekToFraction(fraction: Float, submit: (Long) -> Boolean = { true }): Long? {
        if (snapshot.durationMs <= 0L || !fraction.isFinite()) return null
        val target =
            (fraction.coerceIn(0f, 1f).toDouble() * snapshot.durationMs.toDouble())
                .roundToLong()
                .coerceIn(0L, snapshot.durationMs)
        if (!submit(target)) return null
        // 播完之后拖动进度条：位置落在片尾之前就是"用户想从这里接着看"，
        // 所以 `ENDED → PAUSED`；不退这一格，下一次播放会走"从头播"，把刚拖到的位置丢掉
        // （2026-12-06 实测：`media seek 0.5` 后 `media play` 从 0 开始，进度只有 1.4 s）。
        val nextPhase =
            when {
                snapshot.phase != MediaPlaybackPhase.ENDED -> snapshot.phase
                target >= snapshot.durationMs -> MediaPlaybackPhase.ENDED
                else -> MediaPlaybackPhase.PAUSED
            }
        publish(snapshot.copy(positionMs = target, phase = nextPhase))
        return target
    }

    /** 音量滑杆：夹到 0..100，并返回给平台的 0..1 值。 */
    fun setVolumePercent(percent: Int): Float {
        val clamped = percent.coerceIn(0, 100)
        if (clamped != snapshot.volumePercent) {
            publish(snapshot.copy(volumePercent = clamped))
        }
        return clamped / 100f
    }

    /** 投影切换：只改画法，不重开播放器（同一个 player 换个 mesh/material）。 */
    fun setProjection(projection: MediaProjection) {
        if (projection == snapshot.projection) return
        publish(snapshot.copy(projection = projection))
    }

    /**
     * 沉浸 Stage 进 / 出：窗口读数与投影切换要据此判断"现在到底在哪一层"。
     *
     * **唯一写者**是 `MediaStageTransition` 的调用方（窗口页），Stage 页只读。
     */
    fun setImmersive(immersive: Boolean) {
        if (immersive == snapshot.immersive) return
        publish(snapshot.copy(immersive = immersive))
    }

    /**
     * 窗口被隐藏（`ON_STOP`）：暂停并保留位置与播放器。
     *
     * @return true = 调用方应让平台 `pause()`（隐藏后不许有声音留在舱里）
     */
    fun onWindowHidden(): Boolean {
        wasPlayingBeforeHidden = snapshot.phase == MediaPlaybackPhase.PLAYING
        if (!wasPlayingBeforeHidden) return false
        publish(snapshot.copy(phase = MediaPlaybackPhase.PAUSED))
        return true
    }

    /** 窗口被销毁（`ON_DESTROY`）：清干净，下次打开是 0:00（M6）。 */
    fun reset() {
        wasPlayingBeforeHidden = false
        publish(MediaSessionSnapshot())
    }

    /** 只给调试读数用的一行摘要（不参与界面）。 */
    fun readout(): String {
        val s = snapshot
        val seconds = "%.1f/%.1f".format(s.positionMs / 1000f, s.durationMs / 1000f)
        // ERROR 时必须把原因带出来：只打 `phase=ERROR` 会让"窗口为什么黑"变成猜谜
        // （2026-12-06 实测：切回平面投影后读到 ERROR，但读数里没有 errorMessage）。
        val reason = s.errorMessage?.let { " 错误=$it" } ?: ""
        return "phase=${s.phase} 源=${s.sourceLabel} 投影=${s.projection.logName} " +
            "沉浸=${if (s.immersive) "是" else "否"} " +
            "进度=${seconds}s 音量=${s.volumePercent}% 帧=${s.frameWidthPx}x${s.frameHeightPx}" +
            reason
    }

    private fun publish(next: MediaSessionSnapshot) {
        if (next == snapshot) return
        snapshot = next
        // 复制一份再遍历：监听器在回调里注销自己（界面销毁）不会让遍历抛
        // `ConcurrentModificationException`。
        listeners.toList().forEach { it(next) }
    }
}
