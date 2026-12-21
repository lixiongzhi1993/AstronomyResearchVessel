package com.spacetraveler.musicbox.playback

import com.spacetraveler.musicbox.record.RecordPlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放状态机的回归锁（2026-12-12 需求 4/6）。
 *
 * 这里只锁**状态迁移**，不碰实体 / 音频：副作用的落地在 `MusicBoxSystem.applyEffects`。
 */
class PlaybackSessionTest {

    private fun session(trackCount: Int = 3): PlaybackSession =
        PlaybackSession(
            recordId = "rec",
            trackCount = trackCount,
            mode = RecordPlaybackMode.PING_PONG_ALL,
        )

    @Test
    fun 持铃不缩回且落空后重计十秒() {
        val s = session()
        s.focus(0L)
        s.onBellGrabbed(9000L)
        assertTrue(s.update(20000L).isEmpty())
        s.onBellReleasedWithoutPlacement(21000L)
        assertTrue(s.update(30999L).isEmpty())
        assertTrue(PlaybackEffect.Shrink in s.update(31000L))
        assertEquals(BellState.IDLE, s.state)
    }

    /** 放上带 → `ARMED`；2 s 后自动起播（`StartTrack` 带落点算出的起点）。 */
    @Test
    fun 放上带后两秒从头起播() {
        val s = session()
        s.focus(nowMs = 0L)
        val placement = s.placeBell(nowMs = 100L, bandIndex = 2)
        assertTrue(placement is PlaybackSession.PlacementResult.Accepted)
        assertEquals(BellState.ARMED, s.state)

        val before = s.update(nowMs = 100L + PlaybackSession.ARM_DELAY_MS - 1)
        assertTrue(before.isEmpty())
        assertEquals(BellState.ARMED, s.state)

        val effects = s.update(nowMs = 100L + PlaybackSession.ARM_DELAY_MS)
        val start = effects.filterIsInstance<PlaybackEffect.StartTrack>().single()
        assertEquals(2, start.trackIndex)
        assertEquals(0f, start.seekFraction, 1e-6f)
        assertEquals(BellState.PLAYING, s.state)
    }

    /** 播放中捏起铃铛：停音频、回 `SELECTED`（不缩回）。 */
    @Test
    fun 播放中提铃不缩回且重落同一条带从头起播() {
        val s = session()
        s.focus(nowMs = 0L)
        s.placeBell(nowMs = 0L, bandIndex = 0)
        s.update(nowMs = PlaybackSession.ARM_DELAY_MS)
        assertEquals(BellState.PLAYING, s.state)

        val effects = s.onBellGrabbed(nowMs = 5_000L)
        assertEquals(BellState.SELECTED, s.state)
        assertTrue(s.bellGrabbed)
        assertTrue(effects.contains(PlaybackEffect.StopAudio))
        // 手里拿着的时候不计缩回
        val later = 5_000L + PlaybackSession.SHRINK_AFTER_MS * 2
        assertTrue(s.update(nowMs = later).isEmpty())
        s.placeBell(later, bandIndex = 0)
        val replay = s.update(later + PlaybackSession.ARM_DELAY_MS).filterIsInstance<PlaybackEffect.StartTrack>().single()
        assertEquals(0, replay.trackIndex)
        assertEquals(0f, replay.seekFraction, 1e-6f)
    }

    /**
     * 起播等待（`ARMED`）中捏起铃铛必须**取消**这次起播。
     *
     * 否则 2 s 后音频照旧开始，而铃铛在玩家手里 —— 观感是"拿起来之后自己响了"。
     */
    @Test
    fun 起播等待中捏起铃铛取消起播() {
        val s = session()
        s.focus(nowMs = 0L)
        s.placeBell(nowMs = 0L, bandIndex = 1)
        assertEquals(BellState.ARMED, s.state)

        s.onBellGrabbed(nowMs = 100L)
        assertEquals(BellState.SELECTED, s.state)
        val effects = s.update(nowMs = 100L + PlaybackSession.ARM_DELAY_MS * 2)
        assertTrue("不得再起播：$effects", effects.none { it is PlaybackEffect.StartTrack })
    }

    /** 切歌等待（`SWITCHING`）中捏起铃铛：取消自动切歌，也不许把铃铛挪到新带上。 */
    @Test
    fun 切歌等待中捏起铃铛取消切歌() {
        val s = session()
        s.focus(nowMs = 0L)
        s.placeBell(nowMs = 0L, bandIndex = 0)
        s.update(nowMs = PlaybackSession.ARM_DELAY_MS)
        val switching = s.onTrackFinished(nowMs = 3_000L)
        assertTrue(switching.contains(PlaybackEffect.StopAudio))
        assertEquals(BellState.SWITCHING, s.state)

        s.onBellGrabbed(nowMs = 3_100L)
        val effects = s.update(nowMs = 3_100L + PlaybackSession.SWITCH_DELAY_MS * 2)
        assertTrue("不得再切歌：$effects", effects.none { it is PlaybackEffect.StartTrack })
        assertTrue(effects.none { it is PlaybackEffect.MoveBell })
    }

    /** 曲目播完 → `SWITCHING`；到点后铃铛挪到下一首的带并起播。 */
    @Test
    fun 曲目播完到点后自动切歌并移动铃铛() {
        val s = session()
        s.focus(nowMs = 0L)
        s.placeBell(nowMs = 0L, bandIndex = 0)
        s.update(nowMs = PlaybackSession.ARM_DELAY_MS)
        s.onTrackFinished(nowMs = 1_000L)
        val effects = s.update(nowMs = 1_000L + PlaybackSession.SWITCH_DELAY_MS)
        val move = effects.filterIsInstance<PlaybackEffect.MoveBell>().single()
        assertEquals(PlaybackBell.bandIndexOfTrack(1), move.bandIndex)
        val start = effects.filterIsInstance<PlaybackEffect.StartTrack>().single()
        assertEquals(1, start.trackIndex)
        assertEquals(0f, start.seekFraction, 1e-6f)
    }

    /** 没吸到带：回到北极、`SELECTED`，且不出起点（清起点由宿主按落点负责）。 */
    @Test
    fun 没吸到带时回到北极() {
        val s = session()
        s.focus(nowMs = 0L)
        s.placeBell(nowMs = 0L, bandIndex = 1)
        val effects = s.onBellReleasedWithoutPlacement(nowMs = 500L)
        assertEquals(BellState.SELECTED, s.state)
        assertTrue(effects.contains(PlaybackEffect.BellToNorth))
        assertTrue(!s.bellGrabbed)
    }
}
