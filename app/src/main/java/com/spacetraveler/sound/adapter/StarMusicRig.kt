package com.spacetraveler.sound.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioChannelLayout
import com.pico.spatial.core.ecs.audio.AudioChannelLayoutType
import com.pico.spatial.core.ecs.audio.AudioFormat
import com.pico.spatial.core.ecs.audio.AudioInterpolatorType
import com.pico.spatial.core.ecs.audio.AudioStreamBufferData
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
     * 每帧推进：摆音源位置、按"所在星系"起停播放。
     *
     * @param nowSeconds 单调时钟（秒），只用于淡出计时
     * @param systemId 当前所在行星系；`null` = 虚空 / 跃迁途中（要淡出）
     * @param starDirection 中央天体在 Stage 空间里的**单位方向**；`null` = 本帧未知（保持原位）
     */
    fun advance(nowSeconds: Double, systemId: String?, starDirection: Vec3?) {
        if (released) return
        if (starDirection != null) moveEmitter(starDirection)

        // ---- 淡出收尾 ----
        val fadeUntil = fadeOutUntilSeconds
        if (fadeUntil != null && nowSeconds >= fadeUntil) {
            fadeOutUntilSeconds = null
            releasePlayer()
            playbackSystemId = null
            Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 淡出结束，已停")
        }

        // ---- 换系 / 离系 ----
        if (systemId != playbackSystemId) {
            if (playbackSystemId != null) {
                if (systemId == null) {
                    // 离开行星系：淡出（不是硬切），1.2 s 足够听不出断口
                    player?.fade(0f, FADE_OUT_MILLIS, AudioInterpolatorType.CUBIC)
                    fadeOutUntilSeconds = nowSeconds + FADE_OUT_MILLIS / 1000.0
                    Log.i(TAG_STAR_MUSIC, "STAR-MUSIC: 离系淡出 ${playbackSystemId} → 虚空")
                } else {
                    // 换到另一个行星系：直接停（抵达帧有跃迁急停音效盖住，不需要叠淡出）
                    releasePlayer()
                }
                playbackSystemId = null
            }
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
        return "中央天体背景音乐：当前系=${systemId ?: "—"} 状态=$state " +
            "已渲好=${renderedSystemId ?: "—"} 渲染中=${renderingSystemId ?: "—"} " +
            "渲染请求=${requested ?: "—"} 线程=${if (renderThread?.isAlive == true) "活" else "无"} " +
            "音源=${if (emitter?.valid == true) "有" else "无"} 距离=${EMITTER_DISTANCE_M}m " +
            "已喂=${"%.1f".format(Locale.US, servedSeconds)}s"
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
                            val bytes = DockedMusicRender.renderLoop(SystemMusicSeed.ofSystem(wanted))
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
        runCatching {
            controller.setVolume(0f)
            controller.play()
            // 2 s 渐入：背景音乐不能"拍"一声出现
            controller.fade(MASTER_VOLUME, FADE_IN_MILLIS, AudioInterpolatorType.CUBIC)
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
    }
}
