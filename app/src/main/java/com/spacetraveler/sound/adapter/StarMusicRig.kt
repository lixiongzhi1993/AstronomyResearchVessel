package com.spacetraveler.sound.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioChannelLayout
import com.pico.spatial.core.ecs.audio.AudioChannelLayoutType
import com.pico.spatial.core.ecs.audio.AudioFormat
import com.pico.spatial.core.ecs.audio.AudioStreamBufferData
import com.spacetraveler.debug.perf.ProbeMeter
import com.pico.spatial.core.ecs.audio.AudioStreamConfig
import com.pico.spatial.core.ecs.audio.AudioStreamDataCallback
import com.pico.spatial.core.ecs.audio.AudioStreamPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.audio.synth.DockedMusicRender
import com.spacetraveler.math.Vec3
import com.spacetraveler.sound.SystemMusicSeed
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * **行星系中央天体背景音乐（空间音频）**：需求 2026-12-09 第 9 条。
 *
 * ## 三件事，各一件工具
 *
 * | 环节 | 工具 | 理由 |
 * | --- | --- | --- |
 * | 生成 | `DockedMusicRender.renderLoop(seed)`，在**独立工作线程** | 30 s 素材本机 JVM 约 3 s，放帧里会直接卡死 |
 * | 播放 | 平台 `Entity.prepareAudioStream`（PCM 拉模式） | 平台按实体位置做 HRTF，不必自己接 `AudioTrack` 再喂给空间引擎 |
 * | 定位 | 一个 `ObjectAudioComponent` 实体，每帧摆到"中央天体的方向 × [EMITTER_DISTANCE_M]" | 中央天体真实距离是 AU 级，直接摆在真实位置会被衰减到 0；只借它的**方向** |
 *
 * ## 为什么是"拉模式 + 内存里的循环缓冲"
 *
 * 平台每次缺数据就回调 [LoopBufferCallback.onMoreData]，我们从内存里的 5.76 MB 循环
 * 缓冲顺序取字节（取完绕回开头）。这样：
 *
 * - 不需要 `AudioTrack` 自己的线程与缓冲，少一层时钟；
 * - 30 s 无缝循环的接缝由算法负责（`seamlessLoop` 折尾），回调只管连续取数，
 *   **不会**在接缝处塞静音；
 * - 回调里不分配内存（每次回调复用同一个字节数组下标），避免音频线程触发 GC。
 *
 * ## 失败一律降级
 *
 * 模拟器上空间音频总线可能没有实现、平台也可能拒绝流式配置。任何一步失败都只记日志、
 * 不抛异常：没有背景音乐也不能影响飞行（原则 1 与原则 3 的取舍，见 `first-principles.mdc`）。
 *
 * @constructor 私有：由 [FlightSoundHost] 持有，生命周期跟着宿主
 */
class StarMusicRig : AutoCloseable {

    /** 场景容器；`bindContent` 之前为 `null`（此时收到播放请求也不会建实体）。 */
    private var content: SpatialViewContent? = null

    /** 音源实体（[ObjectAudioComponent] + [TransformComponent]），容器就绪后建一次。 */
    private var emitter: Entity? = null

    /** 当前渲染 / 已渲染好的种子所属行星系 id。 */
    private var renderedSystemId: String? = null

    /** 已渲染好、可直接播放的循环缓冲（小端交织 16 bit；`null` = 还没好）。 */
    private val pcmHolder = AtomicReference<ByteArray?>(null)

    /** 正在渲染的行星系 id（工作线程从这里取任务，一次只渲一个）。 */
    private val renderRequest = AtomicReference<String?>(null)

    /**
     * 工作线程**此刻手上**正在渲的行星系 id（`null` = 没在渲）。
     *
     * 为什么要单独一个字段：任务一被取走 [renderRequest] 就清空了，只看它会把
     * "正在渲 74 s" 的状态行误显示成"未请求"（2026-12-09 模拟器实测）。
     */
    @Volatile private var renderingSystemId: String? = null

    /** 已喂给平台的音频帧数（跨播放累加）。只在回调里加，状态行读它做取证。 */
    private val framesServed = AtomicLong(0)

    /** 上一次"抵达后才补请求"的时刻（秒）；节流用，避免渲染失败时每帧刷日志。 */
    private var lastRequestAtSeconds = Double.NEGATIVE_INFINITY

    /** 渲染线程；只在第一次 [prefetch] 时起，[close] 时收。 */
    private var renderThread: Thread? = null

    /** 渲染线程的退出旗标（`@Volatile`：只有一个写者，读侧不需要锁）。 */
    @Volatile private var released = false

    /** 正在播的播放器；`null` = 没在播。 */
    private var player: AudioStreamPlayerController? = null

    /** 正在播的地伴星系 id（`null` = 没在播）。 */
    private var playbackSystemId: String? = null

    /** 淡出结束时刻（秒）；`null` = 没在淡出。 */
    private var fadeOutUntilSeconds: Double? = null

    /** 离系淡出的开始时刻（秒）；`null` = 没在离系淡出（按帧音量用）。 */
    private var leaveFadeStartedAtSeconds: Double? = null

    /** 本次播放已持续秒数（帧时钟累加；起播清零）。 */
    private var playbackElapsedSeconds: Double = 0.0

    /** 上一帧时钟（秒）；`NaN` = 还没推过帧。 */
    private var lastFrameSeconds: Double = Double.NaN

    /**
     * 本系本次抵达的音乐**已经播完**（120 s 生命周期结束 / 被唱片机压完）。
     *
     * 用途：不自动重播 —— 否则"播完释放播放器"的下一帧就会命中"同系未播 ⇒ 起播"，
     * 变成循环。离开该系时清空，下次抵达再放。
     */
    private var finishedSystemId: String? = null

    /** 唱片机压低开始的时刻（秒）；`null` = 没触发。 */
    private var duckStartedAtSeconds: Double? = null

    /** 压低开始那一刻的生命周期音量比例（0..1）；压低从它的一半开始降。 */
    private var duckBaseFraction: Float? = null

    /** 上一次写给平台的音量；`null` = 还没写过（用于省掉重复下发）。 */
    private var lastAppliedVolume: Float? = null

    /**
     * 绑定场景容器（组合根在 `bindContent` 时调一次）。
     *
     * 换容器（Stage 重建）时旧实体随旧容器失效：这里清掉引用，下一次播放重新建。
     *
     * @param content 场景内容容器
     */
    fun bindContent(content: SpatialViewContent) {
        if (this.content === content) return
        releasePlayer()
        this.emitter = null
        this.content = content
    }

    /**
     * 请求为某个行星系**预生成**背景音乐（抵达之前调用，需求"需要在抵达目的地之前在后台提前生成"）。
     *
     * 重复请求同一个系、或该系已经渲好，都不做任何事。当前正在渲别的系时只记一个"下一首"，
     * 等手头这首渲完再开始 —— 同时起两个渲染线程会让峰值内存翻倍（每个约 55 MB）。
     *
     * @param systemId 落点行星系 id（`StarSystem.id`）
     */
    fun prefetch(systemId: String) {
        if (released) return
        if (renderedSystemId == systemId || renderRequest.get() == systemId) return
        renderRequest.set(systemId)
        ensureRenderThread()
        Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 预生成请求 system=$systemId seed=${SystemMusicSeed.ofSystem(systemId)}")
    }

    /**
     * 每帧推进：摆音源位置、按"所在星系"起停播放、按生命周期与唱片机状态调音量。
     *
     * ## 衰减规则（需求 2026-12-10 第 5 条）
     *
     * | 阶段 | 音量 |
     * | --- | --- |
     * | 起播 0–2 s | 0 → 满幅（渐入，避免"拍"一声） |
     * | 0–60 s | 满幅 |
     * | 60–120 s | 线性降到 0，到 120 s 释放播放器 |
     * | 唱片机开始播放那一刻 | 立刻降到当前的一半，之后 30 s 内线性到 0 |
     * | 离系 | 1.2 s 内线性到 0 再释放 |
     *
     * 音量**每帧按公式算**再下发（变化小于 [VOLUME_EPSILON] 时不下发），
     * 而不是用平台 `fade(…, 60000ms)`：多段衰减要叠加（生命周期 × 唱片机 × 离系 × 渐入），
     * 平台 fade 一次只能表达一条曲线，叠两条就会互相覆盖。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param systemId 当前所在行星系；`null` = 虚空 / 跃迁途中（要淡出）
     * @param starDirection 中央天体在 Stage 空间里的**单位方向**；`null` = 本帧未知（保持原位）
     * @param musicBoxPlaying 天体唱片机是否正在播放音乐（`true` ⇒ 立刻半音并 30 s 内消失）
     */
    fun advance(
        nowSeconds: Double,
        systemId: String?,
        starDirection: Vec3?,
        musicBoxPlaying: Boolean = false,
    ) {
        if (released) return
        if (starDirection != null) moveEmitter(starDirection)

        // 帧间隔：用两次时钟的差而不是固定 1/72 s —— 掉帧时音量衰减才不会慢下来
        val previousFrame = lastFrameSeconds
        lastFrameSeconds = nowSeconds
        val deltaSeconds =
            if (previousFrame.isNaN()) 0.0
            else (nowSeconds - previousFrame).coerceIn(0.0, MAX_FRAME_SECONDS)

        // ---- 离系淡出收尾 ----
        val fadeUntil = fadeOutUntilSeconds
        if (fadeUntil != null && nowSeconds >= fadeUntil) {
            fadeOutUntilSeconds = null
            leaveFadeStartedAtSeconds = null
            releasePlayer()
            playbackSystemId = null
            Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 淡出结束，已停")
        }

        // ---- 换系 / 离系 ----
        if (systemId != playbackSystemId) {
            if (playbackSystemId != null) {
                if (systemId == null) {
                    // 离开行星系：按帧音量在 1.2 s 内收到 0（不硬切）
                    leaveFadeStartedAtSeconds = nowSeconds
                    fadeOutUntilSeconds = nowSeconds + FADE_OUT_MILLIS / 1000.0
                    Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 离系淡出 ${playbackSystemId} → 虚空")
                } else {
                    // 换到另一个行星系：直接停（抵达帧有跃迁急停音效盖住，不需要叠淡出）
                    releasePlayer()
                }
                playbackSystemId = null
            }
            // 离开旧系即解除"本系已播完"，下次再抵达还能重新放
            if (finishedSystemId != null && finishedSystemId != systemId) finishedSystemId = null
            if (systemId != null) {
                requestRenderIfNeeded(systemId, nowSeconds)
                tryStart(nowSeconds, systemId)
            }
            return
        }

        // ---- 同一系里等渲染完成 ----
        if (systemId != null && playbackSystemId == null && fadeOutUntilSeconds == null) {
            requestRenderIfNeeded(systemId, nowSeconds)
            tryStart(nowSeconds, systemId)
        }

        val controller = player ?: return
        // 播放时长只在"真的在播且没在离系淡出"时累加
        if (playbackSystemId != null && fadeOutUntilSeconds == null) {
            playbackElapsedSeconds += deltaSeconds
        }

        // ---- 唱片机压低：开始那一刻立刻半音，30 s 内到 0 ----
        if (musicBoxPlaying && duckStartedAtSeconds == null && playbackSystemId != null) {
            duckStartedAtSeconds = nowSeconds
            duckBaseFraction = lifecycleFraction(playbackElapsedSeconds)
            Log.i(
                TAG_STAR_MUSIC,
                "STAR-MUSIC: 唱片机开始播放 → 背景音立刻减半 " +
                    "基准=${"%.2f".format(Locale.US, duckBaseFraction ?: 1f)} ${DUCK_FADE_SECONDS.toInt()}s 内消失",
            )
        }

        // ---- 生命周期：120 s 到点释放（不再重播，见 finishedSystemId） ----
        if (playbackElapsedSeconds >= LIFETIME_SECONDS) {
            finishPlayback("抵达背景音 ${LIFETIME_SECONDS.toInt()}s 生命周期结束")
            return
        }
        // 唱片机压低走完 30 s：已经听不见了，释放播放器（资源还给平台）
        val duckStart = duckStartedAtSeconds
        if (duckStart != null && nowSeconds - duckStart >= DUCK_FADE_SECONDS) {
            finishPlayback("唱片机已接管，背景音 ${DUCK_FADE_SECONDS.toInt()}s 内消失完毕")
            return
        }

        applyVolume(controller, nowSeconds)
    }

    /**
     * 生命周期音量比例（0..1）：0–60 s 满幅，60–120 s 线性到 0。
     *
     * @param elapsedSeconds 本次播放已持续秒数
     */
    private fun lifecycleFraction(elapsedSeconds: Double): Float {
        if (elapsedSeconds <= LIFETIME_FADE_START_SECONDS) return 1f
        if (elapsedSeconds >= LIFETIME_SECONDS) return 0f
        val span = LIFETIME_SECONDS - LIFETIME_FADE_START_SECONDS
        return ((LIFETIME_SECONDS - elapsedSeconds) / span).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 把"生命周期 × 唱片机压低 × 渐入 × 离系"叠加成这一帧的总音量比例，并下发给平台。
     *
     * @param controller 正在播的播放器
     * @param nowSeconds 帧时钟（秒）
     */
    private fun applyVolume(controller: AudioStreamPlayerController, nowSeconds: Double) {
        var fraction = lifecycleFraction(playbackElapsedSeconds)
        val duckStart = duckStartedAtSeconds
        val duckBase = duckBaseFraction
        if (duckStart != null && duckBase != null) {
            val sinceDuck = (nowSeconds - duckStart).coerceAtLeast(0.0)
            fraction = (duckBase * DUCK_INITIAL_FRACTION * (1.0 - sinceDuck / DUCK_FADE_SECONDS)).toFloat()
        }
        // 起播渐入 2 s
        val fadeInSeconds = FADE_IN_MILLIS / 1000.0
        val fadeIn = (playbackElapsedSeconds / fadeInSeconds).coerceIn(0.0, 1.0).toFloat()
        fraction *= fadeIn
        // 离系淡出 1.2 s
        val leaveStart = leaveFadeStartedAtSeconds
        if (leaveStart != null) {
            val leaveSeconds = FADE_OUT_MILLIS / 1000.0
            val leave = (1.0 - (nowSeconds - leaveStart) / leaveSeconds).coerceIn(0.0, 1.0).toFloat()
            fraction *= leave
        }
        val target = (fraction * MASTER_VOLUME).coerceIn(0f, MASTER_VOLUME)
        val previous = lastAppliedVolume
        if (previous != null && kotlin.math.abs(previous - target) < VOLUME_EPSILON) return
        lastAppliedVolume = target
        runCatching { controller.setVolume(target) }
            .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 音量下发失败 -> ${it.message}") }
    }

    /**
     * 结束本次播放并记住"本系已播完"，避免下一帧重新起播。
     *
     * @param reason 日志原因（生命周期 / 唱片机接管）
     */
    private fun finishPlayback(reason: String) {
        val finished = playbackSystemId
        releasePlayer()
        playbackSystemId = null
        leaveFadeStartedAtSeconds = null
        fadeOutUntilSeconds = null
        duckStartedAtSeconds = null
        duckBaseFraction = null
        playbackElapsedSeconds = 0.0
        if (finished != null) finishedSystemId = finished
        Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 播放结束（$reason）system=$finished")
    }

    /**
     * 预生成没走到时的兜底：抵达（或换系）后才补请求。
     *
     * 为什么要兜底：`tryStart` 在缓冲没渲好时静默返回；不补请求时音乐永远不响，
     * 而且一个读数都看不出来（2026-12-09 模拟器实测：`bh` 直达黑洞系后一句 STAR-MUSIC 都没有）。
     * 节流 30 s 一次：渲染失败（真机上可能是堆不够）不能让日志每帧刷一条。
     *
     * @param systemId 当前所在行星系
     * @param nowSeconds 帧时钟（秒）
     */
    private fun requestRenderIfNeeded(systemId: String, nowSeconds: Double) {
        if (renderedSystemId == systemId) return
        if (renderRequest.get() == systemId || renderingSystemId == systemId) return
        if (nowSeconds - lastRequestAtSeconds < REQUEST_RETRY_SECONDS) return
        lastRequestAtSeconds = nowSeconds
        Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 抵达后才请求（预生成缺失）system=$systemId")
        prefetch(systemId)
    }

    /**
     * 调试 / 日志用的一行状态：当前系要播什么、渲染走到哪一步。
     *
     * @param systemId 当前所在行星系（`null` = 虚空 / 跃迁途中）
     * @return 形如 `中央天体背景音乐：当前系=… 状态=正在播 渲染=… 线程=活`
     */
    fun statusLine(systemId: String?): String {
        val requested = renderRequest.get()
        val state =
            when {
                systemId == null && playbackSystemId == null -> "不在行星系"
                systemId != null && playbackSystemId == systemId -> "正在播"
                systemId != null && renderedSystemId == systemId -> "已就绪待起播"
                systemId != null && (renderingSystemId == systemId || requested == systemId) -> "渲染中"
                systemId != null -> "未请求"
                else -> "离系淡出中"
            }
        val servedSeconds = framesServed.get() / DockedMusicRender.SAMPLE_RATE.toDouble()
        val elapsed = playbackElapsedSeconds
        val phased =
            when {
                playbackSystemId == null -> "—"
                elapsed < LIFETIME_FADE_START_SECONDS -> "满幅"
                else -> "衰减"
            }
        val duck =
            when {
                duckStartedAtSeconds == null -> "否"
                else -> "是"
            }
        return "中央天体背景音乐：当前系=${systemId ?: "—"} 状态=$state " +
            "已渲好=${renderedSystemId ?: "—"} 渲染中=${renderingSystemId ?: "—"} " +
            "渲染请求=${requested ?: "—"} 线程=${if (renderThread?.isAlive == true) "活" else "无"} " +
            "音源=${if (emitter?.valid == true) "有" else "无"} 距离=${EMITTER_DISTANCE_M}m " +
            "已喂=${"%.1f".format(Locale.US, servedSeconds)}s " +
            "已播=${"%.1f".format(Locale.US, elapsed)}s/${LIFETIME_SECONDS.toInt()}s " +
            "阶段=$phased 唱片机压低=$duck 音量=${"%.2f".format(Locale.US, lastAppliedVolume ?: 0f)}"
    }

    /**
     * 渲染是否就绪（调试 / 日志用）。
     *
     * @param systemId 行星系 id
     * @return 该系的循环缓冲已生成好时为 `true`
     */
    fun isReady(systemId: String): Boolean = renderedSystemId == systemId && pcmHolder.get() != null

    /** 停止播放并释放实体 / 渲染线程（幂等）。 */
    override fun close() {
        released = true
        renderRequest.set(null)
        releasePlayer()
        playbackSystemId = null
        fadeOutUntilSeconds = null
        val entity = emitter
        emitter = null
        if (entity != null) {
            runCatching { entity.destroy() }
                .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 音源实体释放失败 -> ${it.message}") }
        }
        content = null
        pcmHolder.set(null)
        renderedSystemId = null
        renderThread?.interrupt()
        renderThread = null
    }

    // ---- 内部：渲染 ---------------------------------------------------------

    /**
     * 起渲染线程（没有活线程就起一个）。
     *
     * 判据是 `isAlive` 而不是 `!= null`：线程把手上的活儿做完就退出（不留空转线程），
     * 只看非空会让**第二个行星系永远渲不出来**（2026-12-09 模拟器实测踩到）。
     */
    private fun ensureRenderThread() {
        if (released) return
        if (renderThread?.isAlive == true) return
        renderThread =
            Thread(
                {
                    while (!released) {
                        val wanted = renderRequest.getAndSet(null) ?: break
                        if (renderedSystemId == wanted && pcmHolder.get() != null) continue
                        renderingSystemId = wanted
                        try {
                            val startedAt = System.currentTimeMillis()
                            Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 渲染开始 system=$wanted")
                            val bytes =
                                ProbeMeter.measure("audio.bgmRender") {
                                    DockedMusicRender.renderLoop(SystemMusicSeed.ofSystem(wanted))
                                }
                            if (released) break
                            pcmHolder.set(bytes)
                            renderedSystemId = wanted
                            Log.i(
                                TAG_STAR_MUSIC,
                                "STAR-MUSIC: 渲染完成 system=$wanted " +
                                    "${bytes.size / DockedMusicRender.BYTES_PER_FRAME} 帧 " +
                                    "用时=${(System.currentTimeMillis() - startedAt) / 1000.0}s",
                            )
                        } catch (error: InterruptedException) {
                            break
                        } catch (error: Throwable) {
                            // 生成失败（真机上最常见的是堆不够）：没有背景音乐也要继续飞
                            Log.w(
                                TAG_STAR_MUSIC,
                                "STAR-MUSIC: 生成失败 system=$wanted -> ${error.javaClass.simpleName}: ${error.message}",
                            )
                        } finally {
                            renderingSystemId = null
                        }
                    }
                    Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 渲染线程退出")
                },
                THREAD_NAME,
            )
                .apply {
                    // 后台优先级：宁可晚 2 s 出声，也不跟渲染帧抢 CPU
                    priority = Thread.MIN_PRIORITY
                    isDaemon = true
                }
                .also { it.start() }
    }

    // ---- 内部：播放 ---------------------------------------------------------

    /**
     * 该系的缓冲已就绪就起播。
     *
     * @param nowSeconds 帧时钟（当前未用于计时，保留给后续"延迟起播"）
     * @param systemId 行星系 id
     */
    private fun tryStart(nowSeconds: Double, systemId: String) {
        if (renderedSystemId != systemId) return
        // 本系本次抵达已经播完：不再自动重播（见 finishedSystemId）
        if (finishedSystemId == systemId) return
        val pcm = pcmHolder.get() ?: return
        val entity = ensureEmitter() ?: return
        val controller =
            runCatching {
                val config =
                    AudioStreamConfig(
                        channelLayoutType = AudioChannelLayoutType.STANDARD,
                        audioMixerGroupId = MIXER_GROUP_ID,
                        channelLayout = AudioChannelLayout.OUTPUT_LAYOUT_STEREO,
                        audioFormat =
                            AudioFormat(
                                channelDataType = AudioFormat.AudioChannelDataType.INT16,
                                sampleRate = DockedMusicRender.SAMPLE_RATE,
                            ),
                    )
                // 注意：`AudioStreamConfig.isValid` / `AudioStreamPlayerController.isValid`
                // 在 R8 处理过的 AAR 里对 Kotlin 不可见（编译期 unresolved），
                // 所以这里不查"配置有效"，改为信任 `prepareAudioStream` 的返回值 + 全段兜异常。
                entity.prepareAudioStream(config, LoopBufferCallback(pcm, framesServed))
            }
                .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 建流失败 -> ${it.message}") }
                .getOrNull()
        if (controller == null) {
            Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 播放器无效（system=$systemId），本条背景音乐放弃")
            return
        }
        player = controller
        playbackSystemId = systemId
        fadeOutUntilSeconds = null
        leaveFadeStartedAtSeconds = null
        playbackElapsedSeconds = 0.0
        duckStartedAtSeconds = null
        duckBaseFraction = null
        lastAppliedVolume = 0f
        runCatching {
            controller.setVolume(0f)
            controller.play()
            // 渐入由 `applyVolume` 每帧按 0→满幅 的 2 s 斜坡给出（见该函数的说明）
        }
            .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 起播失败 -> ${it.message}") }
        Log.i(
            TAG_STAR_MUSIC,
            "STAR-MUSIC: 起播 system=$systemId 距离=${EMITTER_DISTANCE_M}m " +
                "循环=${DockedMusicRender.LOOP_SECONDS}s（t=$nowSeconds）",
        )
    }

    /** 建（或复用）音源实体：`ObjectAudioComponent` + `TransformComponent`，不做任何可见几何。 */
    private fun ensureEmitter(): Entity? {
        emitter?.let { if (it.valid) return it }
        val container = content ?: return null
        return runCatching {
                val created = Entity()
                created.setName(ENTITY_NAME)
                created.components[TransformComponent::class.java] = TransformComponent()
                // FIXED：距离不衰减。音源摆在 EMITTER_DISTANCE_M 处只是为了让平台算出方位，
                // 若用 INVERSE_SQUARED，2 m 处就会被压掉一大截电平，还得另配增益去补
                val audio = ObjectAudioComponent()
                audio.volume = MASTER_VOLUME
                audio.distanceAttenuationMode = DistanceAttenuationMode.FIXED
                created.components[ObjectAudioComponent::class.java] = audio
                container.addEntity(created)
                emitter = created
                Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 音源实体已挂上（$ENTITY_NAME）")
                created
            }
            .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 音源实体创建失败 -> ${it.message}") }
            .getOrNull()
    }

    /**
     * 把音源摆到"中央天体方向 × [EMITTER_DISTANCE_M]"。
     *
     * 方向来自组合根（`cruiseStarDirection`，Stage 空间单位向量）；距离用固定值，
     * 因为真实距离是 AU 级，超出平台空间化有效范围。
     */
    private fun moveEmitter(direction: Vec3) {
        val entity = emitter ?: return
        if (!entity.valid) return
        runCatching {
            val length = direction.length()
            if (length < 1e-6f) return
            val scale = EMITTER_DISTANCE_M / length
            entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(direction.x * scale, direction.y * scale, direction.z * scale),
            )
        }
            .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 音源摆位失败 -> ${it.message}") }
    }

    /** 停并释放播放器（幂等）。 */
    private fun releasePlayer() {
        val controller = player ?: return
        player = null
        lastAppliedVolume = null
        runCatching {
            controller.stop()
            controller.close()
        }
            .onFailure { Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: 播放器释放失败 -> ${it.message}") }
    }

    /**
     * PCM 拉模式回调：把内存里的循环缓冲顺序拷进平台给的 buffer。
     *
     * **音频线程上执行**，所以这里不做任何内存分配、不碰业务状态（唯一一处 `Log.w`
     * 是"格式不符"的一次性警告，之后只填静音）。
     */
    private class LoopBufferCallback(
        private val pcm: ByteArray,
        /** 已喂给平台的帧数（跨回调累加）；状态行读它证明"平台真的在拉 PCM"。 */
        private val framesServed: AtomicLong,
    ) : AudioStreamDataCallback {

        /** 下一次要读的**帧**下标（`0 until LOOP_FRAMES`）。 */
        private var frameCursor = 0

        /** 每帧字节数（`INT16` × 立体声 = 4）；平台给了别的值就填静音。 */
        private var warnedFrameSize = false

        override fun onMoreData(bufferData: AudioStreamBufferData) {
            val startedNanos = System.nanoTime()
            try {
                val buffer = bufferData.buffer
                val frames = bufferData.frameCount
                val frameSize = bufferData.frameSize
                if (buffer.capacity() <= 0 || frames <= 0L || frameSize <= 0L) return
                if (frameSize.toInt() != DockedMusicRender.BYTES_PER_FRAME) {
                    // 格式与配置不符：填静音（宁可静音，也不要按错误的步长读成噪声）
                    if (!warnedFrameSize) {
                        warnedFrameSize = true
                        Log.w(TAG_STAR_MUSIC, "STAR-MUSIC: frameSize=$frameSize 与 16bit 立体声不符，填静音")
                    }
                    val silence = ByteArray(buffer.remaining())
                    buffer.put(silence)
                    buffer.flip()
                    return
                }
                val totalFrames = pcm.size / DockedMusicRender.BYTES_PER_FRAME
                var remainingBytes = frames.toInt() * DockedMusicRender.BYTES_PER_FRAME
                while (remainingBytes > 0) {
                    val byteOffset = frameCursor * DockedMusicRender.BYTES_PER_FRAME
                    val chunk = minOf(remainingBytes, pcm.size - byteOffset)
                    buffer.put(pcm, byteOffset, chunk)
                    frameCursor = (frameCursor + chunk / DockedMusicRender.BYTES_PER_FRAME) % totalFrames
                    remainingBytes -= chunk
                }
                buffer.flip()
                framesServed.addAndGet(frames)
            } finally {
                // 音频线程每次回调记一次（约 10–20 ms 一次）：只做一次布尔判断 + 一次加锁加法，
                // 不分配、不打日志。它回答"平台拉 PCM 时我们这一侧占了多少"。
                ProbeMeter.record("audio.bgmPull", System.nanoTime() - startedNanos)
            }
        }
    }

    companion object {

        /** 日志标签：与项目其它模块同一串。 */
        private const val TAG_STAR_MUSIC = "SpaceTraveler"

        /** 音源实体名（场景里可见于层级树，便于 `panel`/调试排查）。 */
        private const val ENTITY_NAME = "StarMusicEmitter"

        /** 渲染线程名（真机抓线程栈时能一眼认出）。 */
        private const val THREAD_NAME = "star-music-render"

        /** "抵达后才补请求"的最小间隔（秒）：渲染失败时别每帧刷日志，也给堆留恢复时间。 */
        private const val REQUEST_RETRY_SECONDS = 30.0

        /** 混音组 id：与其它音频流分开，便于将来单独调总线音量。 */
        private const val MIXER_GROUP_ID = "starMusic"

        /**
         * 音源距玩家多远（米）。
         *
         * 只用来让平台算出方位；`DistanceAttenuationMode.FIXED` 保证它不影响电平。
         * 2 m 在舱内是"就在身边"的距离，方位感清楚又不会像贴着头。
         */
        private const val EMITTER_DISTANCE_M = 2.0f

        /**
         * 总线音量。背景音乐要能在"飞行音效（全局、无衰减）"之下听清但不抢：
         * 0.55 是听感起始值，真机实测后按需调整（唯一权威只有这一个常量）。
         */
        private const val MASTER_VOLUME = 0.55f

        /** 渐入时长（毫秒）：2 s，背景音乐不许"拍"一声出现。 */
        private const val FADE_IN_MILLIS = 2_000L

        /** 淡出时长（毫秒）：离系时 1.2 s 内收干净。 */
        private const val FADE_OUT_MILLIS = 1_200L

        /**
         * 抵达后背景音乐的总生命周期（秒）：需求 2026-12-10 第 5 条。
         *
         * 120 s 到点释放播放器（不重播）。实测 30 s 循环素材 5.76 MB 常驻内存，
         * 长期不释放会与地形纹理抢堆 —— 生命周期本身也是资源回收点。
         */
        private const val LIFETIME_SECONDS = 120.0

        /** 开始衰减的时刻（秒）：第 1 分钟整开始降，到第 2 分钟为 0（需求第 5 条）。 */
        private const val LIFETIME_FADE_START_SECONDS = 60.0

        /** 唱片机压低后完全消失的时长（秒）：需求"30 秒内逐渐消失"。 */
        private const val DUCK_FADE_SECONDS = 30.0

        /** 唱片机开始播放那一刻立刻降到的比例：需求"音量立刻减半"。 */
        private const val DUCK_INITIAL_FRACTION = 0.5f

        /**
         * 单帧最大计入的生命周期（秒）。
         *
         * 帧时钟可能因 Stage 暂停 / 恢复跳一大段；按真实差值累加会让"暂停 30 s 回来"
         * 直接跳过衰减段。夹到 0.5 s 只丢暂停时长，衰减曲线保持连续。
         */
        private const val MAX_FRAME_SECONDS = 0.5

        /** 音量变化小于这个值就不下发（避免每帧调平台接口）。 */
        private const val VOLUME_EPSILON = 0.005f
    }
}
