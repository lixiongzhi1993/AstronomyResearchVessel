package com.spacetraveler.sound.adapter

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.spacetraveler.sound.SoundCue

/**
 * **全局音效播放器**：把 [SoundCue] 映射到 `res/raw/` 里的素材，交给 `SoundPool` 低延迟播放。
 *
 * ## 为什么用 `SoundPool` 而不是 `MediaPlayer` / `AudioTrack`
 *
 * 这一层要播的都是一次性或短循环素材（2.0–8.0 s，已按需求裁掉尾部冗余）。
 * `SoundPool` 的特点正对：
 *
 * - 素材在 `load` 时一次性解码到内存，`play` 的延迟是"几毫秒级"，不是 `MediaPlayer` 的
 *   "几十到几百毫秒 + 一次状态机"（起飞循环、跃迁升挡这类声音必须与动作同帧起）；
 * - 原生支持 `loop = -1` 的循环播放，起飞前半段那 2 s 循环不需要自己拼尾接头；
 * - 多路并发（`maxStreams`）天然成立，降档与到站急停可能在同一帧撞上。
 *
 * ## 双扬声器、无空间感
 *
 * 需求第 1–6、8 条明确是**全局音效**：左右声道共同播放、不做远近衰减。
 * `SoundPool` 本身不做 HRTF，也不进平台空间音频总线，正好是"设备双扬声器共同播放"。
 * `audioAttributes` 只声明用途（游戏 / 音乐内容），不参与定位。
 *
 * ## 装载是异步的
 *
 * `SoundPool.load` 只是排队，真正可播要等 `OnLoadCompleteListener`。
 * 因此本类维护一份 `loaded` 集合：没装载好的素材**安静跳过**（记一条警告），
 * 绝不阻塞调用方 —— 帧循环里不能等音频。
 *
 * @constructor 私有：统一走 [create]，装载失败（引擎建不出来）时返回 `null`，调用方整块降级
 */
class CuePlayer private constructor(
    private val pool: SoundPool,
    private val cueResourceIds: Map<SoundCue, Int>,
) : AutoCloseable {

    /** 已装载完成的 `SoundPool` soundId（未出现在这里 = 还不能播）。 */
    private val loadedSoundIds = HashSet<Int>()

    /**
     * 每条音效当前在播的 streamId；用于 [stop]。
     *
     * 循环音效（起飞前半段）必须记账才能停；一次性音效（启停音）也要记账 ——
     * 需求 2026-12-10 第 1 条要求"音频与震动窗口相同"，`ship_start` 素材 4.0 s
     * 必须在抖动结束的 2.0 s 处被切掉。`SoundPool` 不会回调"播完了"，
     * 所以已经自然播完的条目可能留在表里 —— 对已结束的 streamId 调 `stop` 是空操作。
     */
    private val activeStreamIds = HashMap<SoundCue, Int>()

    /** "还没装载好"只警告一次，避免每帧刷日志（BUG-0179 的教训）。 */
    private var missingLoggedOnce = false

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                loadedSoundIds.add(sampleId)
            } else {
                Log.w(TAG_SOUND_CUE, "SOUND: 素材装载失败 sampleId=$sampleId status=$status")
            }
        }
    }

    /**
     * 起播一条音效。
     *
     * `cue.loop == true` 时按无限循环播放；无论循环与否都把 streamId 记下来交给 [stop]。
     *
     * @param cue 要播的音效
     */
    fun play(cue: SoundCue) {
        val soundId = cueResourceIds[cue] ?: return
        if (!loadedSoundIds.contains(soundId)) {
            if (!missingLoggedOnce) {
                missingLoggedOnce = true
                Log.w(TAG_SOUND_CUE, "SOUND: 素材尚未装载，本条及后续未装载的跳过（cue=${cue.key}）")
            }
            return
        }
        val loopCount = if (cue.loop) -1 else 0
        val streamId =
            runCatching {
                pool.play(
                    soundId,
                    VOLUME_LEFT,
                    VOLUME_RIGHT,
                    /* priority = */ 1,
                    loopCount,
                    /* rate = */ 1.0f,
                )
            }
                .onFailure { Log.w(TAG_SOUND_CUE, "SOUND: 播放失败 cue=${cue.key} -> ${it.message}") }
                .getOrDefault(0)
        if (cue.loop) {
            // 旧循环还活着就先停掉：同一素材重入时不能留两个叠加的循环
            val previous = activeStreamIds[cue]
            if (previous != null && previous != streamId) {
                runCatching { pool.stop(previous) }
            }
        }
        if (streamId != 0) activeStreamIds[cue] = streamId
        Log.i(TAG_SOUND_CUE, "SOUND: play cue=${cue.key} loop=${cue.loop} stream=$streamId")
    }

    /**
     * 停掉 [cue] 当前在播的那一路（循环音效与一次性音效都支持）。
     *
     * @param cue 要停的音效；没在播时是空操作
     */
    fun stop(cue: SoundCue) {
        val streamId = activeStreamIds.remove(cue) ?: return
        if (streamId == 0) return
        runCatching { pool.stop(streamId) }
            .onFailure { Log.w(TAG_SOUND_CUE, "SOUND: 停止失败 cue=${cue.key} -> ${it.message}") }
        Log.i(TAG_SOUND_CUE, "SOUND: stop cue=${cue.key} stream=$streamId")
    }

    /** 释放引擎（Stage 销毁 / 宿主关闭时调用；幂等）。 */
    override fun close() {
        activeStreamIds.clear()
        runCatching { pool.release() }
            .onFailure { Log.w(TAG_SOUND_CUE, "SOUND: 释放失败 -> ${it.message}") }
    }

    companion object {

        /** 日志标签：与项目其它模块同一串。 */
        private const val TAG_SOUND_CUE = "SpaceTraveler"

        /**
         * 横向音量：`1.0` = 原样。全局音效不做任何衰减 —— 需求要求"设备双扬声器共同播放，
         * 无远近空间感"，任何小于 1 的常数都是在没有依据地压电平。
         */
        private const val VOLUME_LEFT = 1.0f

        /** 声道音量：与 [VOLUME_LEFT] 相同（不做左右声像）。 */
        private const val VOLUME_RIGHT = 1.0f

        /** 最多同时发声的路数：起飞循环 + 降档 + 到站急停，留一路余量。 */
        private const val MAX_STREAMS = 4

        /**
         * 建一个播放器并开始装载全部素材。
         *
         * @param context 应用上下文（`SoundPool.load` 只需要它取资源）
         * @return 播放器；平台建不出 `SoundPool` 时返回 `null`（整块音效降级，不影响飞行）
         */
        fun create(context: Context): CuePlayer? {
            val pool =
                runCatching {
                        SoundPool.Builder()
                            .setMaxStreams(MAX_STREAMS)
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    // USAGE_GAME：与媒体播放（平板里的视频 / 音乐）分属两条用途，
                                    // 音量键与静音策略按"游戏音效"走。
                                    .setUsage(AudioAttributes.USAGE_GAME)
                                    // CONTENT_TYPE_MUSIC：素材是音乐性素材（不是 UI 提示音），
                                    // 走这条可以让系统不把它当瞬时提示音降级处理。
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build(),
                            )
                            .build()
                    }
                    .onFailure { Log.w(TAG_SOUND_CUE, "SOUND: SoundPool 建不出来 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            // 素材表与地表空间音频**共用** `CueResources`：改一条素材只改那一处
            val ids = LinkedHashMap<SoundCue, Int>(CueResources.order.size)
            for (cue in CueResources.order) {
                val rawId = CueResources.of(cue)?.rawId ?: continue
                // 优先级 1：所有素材同级（同时被抢占时按播放顺序裁决，不按素材重要度）
                val soundId =
                    runCatching { pool.load(context, rawId, 1) }
                        .onFailure { Log.w(TAG_SOUND_CUE, "SOUND: 装载失败 cue=${cue.key} -> ${it.message}") }
                        .getOrDefault(0)
                if (soundId != 0) ids[cue] = soundId
            }
            Log.i(TAG_SOUND_CUE, "SOUND: 全局音效装载排队 ${ids.size} 条")
            return CuePlayer(pool, ids)
        }
    }
}
