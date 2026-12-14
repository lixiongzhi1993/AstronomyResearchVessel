package com.spacetraveler.musicbox.playback

import com.spacetraveler.musicbox.record.RecordPlaybackMode

/**
 * 一张唱片在唱片机里的状态机（纯逻辑；不碰实体、不碰音频控制器）。
 *
 * ## 状态
 *
 * ```text
 * IDLE ──选中（放大 + 铃铛到北极）──▶ SELECTED ──铃铛放上有效带──▶ ARMED(2s) ──▶ PLAYING
 *   ▲                                  │ 10s 无操作                        │
 *   └────────── 缩回 1cm ◀─────────────┘                                  │曲目结束
 *                                                          SWITCHING(2s) ◀┘ (非单曲循环)
 * ```
 *
 * ## 需求里的四条计时规则（本类的全部职责）
 *
 * | 场景 | 规则 |
 * | --- | --- |
 * | 放大后 10 秒没操作 | 缩回 1 cm（[SHRINK_AFTER_MS]） |
 * | 铃铛被拿起 | **不计时**（每帧刷新） |
 * | 正在播放 | **不缩时**（负责人选"播放中不缩时"） |
 * | 被新唱片顶替 | **立即**停止 + 立即缩回，不给 10 秒缓冲 |
 *
 * ## 为什么状态推进要外部传 `nowMs`
 *
 * 装配层在帧循环里拿到的是帧时间；用 `System.currentTimeMillis()` 会让"暂停 / 卡帧"
 * 与音频位置脱钩。测试也直接喂毫秒，不需要 sleep。
 *
 * ## 副作用用 [PlaybackEffect] 返回
 *
 * 本类不知道"缩小"是改实体缩放还是删实体、"播放"是 `AudioResource` 还是流式解码。
 * 它只产出"要发生什么"，由 `MusicBoxSystem` 翻译成 SDK 调用。
 */
class PlaybackSession(
    val recordId: String,
    trackCount: Int,
    mode: RecordPlaybackMode = RecordPlaybackMode.DEFAULT,
    sequencer: TrackSequencer = TrackSequencer(trackCount, mode),
) {

    /** 当前状态。 */
    var state: BellState = BellState.IDLE
        private set

    /** 当前曲目下标（0 起）。 */
    var currentTrack: Int = 0
        private set

    /** 铃铛是否被玩家拿着（拿着时不计缩时）。 */
    var bellGrabbed: Boolean = false
        private set

    /** 玩家刚放下铃铛时的播放起点比例（0–1）。 */
    var pendingSeekFraction: Float = 0f
        private set

    /** 曲目顺序求解器（模式 / 折返方向都在里面）。 */
    val sequencer: TrackSequencer = sequencer

    /** 曲目数（换唱片 / 删曲目后用 [updateTrackCount] 更新）。 */
    val trackCount: Int get() = sequencer.trackCount

    private var stateEnteredAtMs: Long = 0L

    /** 进入当前状态的时刻（调试读数 / UI 倒计时用）。 */
    val stateEnteredAt: Long get() = stateEnteredAtMs

    /** 是否处于"放大且未播放"的可操作窗口。 */
    val isAwaitingInteraction: Boolean
        get() = state == BellState.SELECTED || state == BellState.STOPPED

    /** 是否在发声（音频应该处于播放中）。 */
    val isProducingAudio: Boolean get() = state == BellState.PLAYING

    /**
     * 选中这张唱片（放大 + 铃铛出现在北极）。
     *
     * @param nowMs 当前时刻
     * @param trackIndex 初始曲目（默认第 0 首；顶替时沿用新唱片自己的 0）
     */
    fun focus(nowMs: Long, trackIndex: Int = 0) {
        sequencer.jumpTo(trackIndex)
        currentTrack = sequencer.currentIndex
        state = BellState.SELECTED
        stateEnteredAtMs = nowMs
        bellGrabbed = false
        pendingSeekFraction = 0f
    }

    /** 铃铛被捏起：停止播放（若在播放）、取消待起播 / 待切歌，计时从头算。 */
    fun onBellGrabbed(nowMs: Long): List<PlaybackEffect> {
        if (state == BellState.IDLE) return emptyList()
        bellGrabbed = true
        stateEnteredAtMs = nowMs
        return when (state) {
            BellState.PLAYING -> {
                state = BellState.SELECTED
                listOf(PlaybackEffect.StopAudio)
            }
            // 2026-12-12 需求 6：捏起铃铛 = 玩家要重新挑位置。
            // `ARMED` 不清的话，2 s 后仍会自动起播（铃铛正在手里）；`SWITCHING` 同理会把
            // 铃铛从玩家手里挪到下一首的带上。
            BellState.ARMED, BellState.SWITCHING -> {
                state = BellState.SELECTED
                listOf(PlaybackEffect.StopAudio)
            }
            else -> emptyList()
        }
    }

    /** 铃铛松手但没放上有效带：回到北极，从此刻重新计 10 秒。 */
    fun onBellReleasedWithoutPlacement(nowMs: Long): List<PlaybackEffect> {
        bellGrabbed = false
        stateEnteredAtMs = nowMs
        if (state == BellState.IDLE) return emptyList()
        state = BellState.SELECTED
        return listOf(PlaybackEffect.HideBands, PlaybackEffect.BellToNorth)
    }

    /**
     * 铃铛放上某条带。
     *
     * @param nowMs 当前时刻
     * @param bandIndex 命中的带（`null` = 没吸到任何带）
     * @param seekFraction 铃底经度换算出的播放起点比例
     * @return 是否接受；接受时 `delayMs` 是需求要求的 2 秒延迟
     */
    fun placeBell(nowMs: Long, bandIndex: Int?, seekFraction: Float): PlacementResult {
        if (bandIndex == null) return PlacementResult.NotOnBand
        val trackIndex = PlaybackBell.trackIndexOfBand(bandIndex, trackCount) ?: return PlacementResult.NoTrackOnBand
        val clampedSeek = seekFraction.coerceIn(0f, 1f)
        sequencer.jumpTo(trackIndex)
        currentTrack = trackIndex
        pendingSeekFraction = clampedSeek
        bellGrabbed = false
        state = BellState.ARMED
        stateEnteredAtMs = nowMs
        return PlacementResult.Accepted(trackIndex, clampedSeek, ARM_DELAY_MS)
    }

    /**
     * 每帧推进。
     *
     * @return 本帧要发生的事（可能为空）
     */
    fun update(nowMs: Long): List<PlaybackEffect> {
        val elapsed = nowMs - stateEnteredAtMs
        return when (state) {
            BellState.IDLE -> emptyList()
            BellState.SELECTED, BellState.STOPPED -> {
                if (bellGrabbed) return emptyList()
                if (elapsed >= SHRINK_AFTER_MS) {
                    state = BellState.IDLE
                    listOf(PlaybackEffect.StopAudio, PlaybackEffect.Shrink)
                } else {
                    emptyList()
                }
            }
            BellState.ARMED -> {
                if (elapsed >= ARM_DELAY_MS) {
                    state = BellState.PLAYING
                    stateEnteredAtMs = nowMs
                    listOf(PlaybackEffect.StartTrack(currentTrack, pendingSeekFraction))
                } else {
                    emptyList()
                }
            }
            BellState.PLAYING -> emptyList()
            BellState.SWITCHING -> {
                if (elapsed >= SWITCH_DELAY_MS) {
                    val next = sequencer.next()
                    currentTrack = next
                    state = BellState.PLAYING
                    stateEnteredAtMs = nowMs
                    listOf(
                        PlaybackEffect.MoveBell(PlaybackBell.bandIndexOfTrack(next)),
                        PlaybackEffect.StartTrack(next, 0f),
                    )
                } else {
                    emptyList()
                }
            }
        }
    }

    /**
     * 曲目播放到结尾（音频位置到达时长）。
     *
     * @return 单曲循环 → 重新开始同一首；其余 → 进入 `SWITCHING`（停转 2 s 后切歌）
     */
    fun onTrackFinished(nowMs: Long): List<PlaybackEffect> {
        if (state != BellState.PLAYING) return emptyList()
        return when (sequencer.mode) {
            RecordPlaybackMode.SINGLE_LOOP -> listOf(PlaybackEffect.RestartTrack(currentTrack))
            RecordPlaybackMode.SHUFFLE, RecordPlaybackMode.PING_PONG_ALL -> {
                state = BellState.SWITCHING
                stateEnteredAtMs = nowMs
                listOf(PlaybackEffect.StopAudio)
            }
        }
    }

    /**
     * 主动停止（拿起铃铛以外的路径：收起唱片机 / 关闭 app）。
     *
     * @return 停止音频 + 铃铛消失；`SELECTED` 下缩回 1 cm
     */
    fun stop(nowMs: Long): List<PlaybackEffect> {
        if (state == BellState.IDLE) return emptyList()
        val wasPlaying = state == BellState.PLAYING || state == BellState.SWITCHING || state == BellState.ARMED
        state = BellState.STOPPED
        stateEnteredAtMs = nowMs
        bellGrabbed = false
        return buildList {
            if (wasPlaying) add(PlaybackEffect.StopAudio)
            add(PlaybackEffect.HideBands)
            add(PlaybackEffect.BellToNorth)
        }
    }

    /**
     * 被新唱片顶替 / 关闭唱片机：**立即**缩回，不给 10 秒缓冲。
     */
    fun cancelImmediately(): List<PlaybackEffect> {
        if (state == BellState.IDLE) return emptyList()
        state = BellState.IDLE
        bellGrabbed = false
        return listOf(PlaybackEffect.StopAudio, PlaybackEffect.HideBands, PlaybackEffect.Shrink)
    }

    /** 换曲目数（例如删了唱片重新生成后）。 */
    fun updateTrackCount(count: Int) {
        sequencer.trackCount = count
        if (currentTrack >= sequencer.trackCount) currentTrack = sequencer.trackCount - 1
    }

    /** 距离"缩回 1 cm"还剩多少毫秒；不在计时（播放中 / 拿着铃铛 / 空闲）返回 `null`。 */
    fun shrinkRemainingMs(nowMs: Long): Long? {
        if (!isAwaitingInteraction || bellGrabbed) return null
        return (SHRINK_AFTER_MS - (nowMs - stateEnteredAtMs)).coerceAtLeast(0L)
    }

    /** 铃铛放置结果。 */    /** 铃铛放置结果。 */
    sealed interface PlacementResult {
        /** 放上了：`delayMs` 后开始播放。 */
        data class Accepted(val trackIndex: Int, val seekFraction: Float, val delayMs: Long) : PlacementResult

        /** 没吸到任何纬度带。 */
        data object NotOnBand : PlacementResult

        /** 吸到了带，但那条带没有曲目。 */
        data object NoTrackOnBand : PlacementResult
    }

    companion object {
        /** 放大后无操作缩回的时间（需求"保持10秒操作等待时间"）。 */
        const val SHRINK_AFTER_MS: Long = 10_000L

        /** 铃铛放好后延迟多久开始播放（需求"铃铛放置完成后延迟2秒"）。 */
        const val ARM_DELAY_MS: Long = 2_000L

        /** 切歌时天体停转的时长（需求"天体停转2秒"）。 */
        const val SWITCH_DELAY_MS: Long = 2_000L
    }
}

/** 唱片状态。 */
enum class BellState {
    /** 1 cm 缩略状态。 */
    IDLE,

    /** 已放大，等待玩家操作（10 秒倒计时）。 */
    SELECTED,

    /** 铃铛已放上带，等待 2 秒后开始播放。 */
    ARMED,

    /** 正在播放（自转周期 = 曲目时长）。 */
    PLAYING,

    /** 切歌中：天体停转 2 秒。 */
    SWITCHING,

    /** 主动停止（仍有 10 秒缓冲才缩回）。 */
    STOPPED,
}

/** 状态机产出的副作用，由适配层翻译成 SDK 调用。 */
sealed interface PlaybackEffect {

    /**
     * 开始播放某首。
     *
     * @param trackIndex 曲目下标（0 起）
     * @param seekFraction 从曲目的哪个比例开始（0 = 从头；由铃铛经度决定）
     */
    data class StartTrack(val trackIndex: Int, val seekFraction: Float) : PlaybackEffect

    /** 从 0 重新播放当前曲目（单曲循环）。 */
    data class RestartTrack(val trackIndex: Int) : PlaybackEffect

    /** 停止音频（不改变实体）。 */
    data object StopAudio : PlaybackEffect

    /** 铃铛滑到某条带（切歌动画的终点）。 */
    data class MoveBell(val bandIndex: Int) : PlaybackEffect

    /** 铃铛回到北极。 */
    data object BellToNorth : PlaybackEffect

    /** 隐藏十条球面 HUD 带。 */
    data object HideBands : PlaybackEffect

    /** 缩回 1 cm（并隐藏铃铛）。 */
    data object Shrink : PlaybackEffect
}
