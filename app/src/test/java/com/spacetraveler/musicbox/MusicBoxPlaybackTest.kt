package com.spacetraveler.musicbox

import com.spacetraveler.musicbox.playback.BellState
import com.spacetraveler.musicbox.playback.PlaybackArbiter
import com.spacetraveler.musicbox.playback.PlaybackBell
import com.spacetraveler.musicbox.playback.PlaybackEffect
import com.spacetraveler.musicbox.playback.PlaybackSession
import com.spacetraveler.musicbox.playback.TrackSequencer
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放状态机、曲序（含折返）、仲裁。
 *
 * 时间全部是**喂进去的毫秒**：不 sleep，因此这组用例在任何机器上都是确定性的。
 */
class MusicBoxPlaybackTest {

    @Test
    fun `单曲循环永远停在同一条`() {
        val sequencer = TrackSequencer(trackCount = 5, mode = RecordPlaybackMode.SINGLE_LOOP)
        repeat(6) { assertEquals(0, sequencer.next()) }
    }

    @Test
    fun `折返式全部循环 - 1234543212345`() {
        val sequencer = TrackSequencer(trackCount = 5, mode = RecordPlaybackMode.PING_PONG_ALL)
        val visited = (0 until 10).map { sequencer.next() }
        // 从 0 开始，第一次 next 到 1，然后依次折返
        assertEquals(listOf(1, 2, 3, 4, 3, 2, 1, 0, 1, 2), visited)
    }

    @Test
    fun `随机模式不越界`() {
        val sequencer = TrackSequencer(trackCount = 3, mode = RecordPlaybackMode.SHUFFLE)
        repeat(200) {
            val next = sequencer.next()
            assertTrue("越界：$next", next in 0 until 3)
        }
    }

    @Test
    fun `放大后十秒无操作缩回`() {
        val session = PlaybackSession("rec-a", trackCount = 3)
        session.focus(nowMs = 0L)
        assertEquals(BellState.SELECTED, session.state)
        assertTrue("9.9 秒还不该缩", session.update(9_900L).isEmpty())
        val effects = session.update(10_000L)
        assertTrue(effects.contains(PlaybackEffect.Shrink))
        assertEquals(BellState.IDLE, session.state)
    }

    @Test
    fun `拿着铃铛不计时`() {
        val session = PlaybackSession("rec-a", trackCount = 3)
        session.focus(nowMs = 0L)
        session.onBellGrabbed(nowMs = 0L)
        assertTrue("铃铛在手上时一秒都不该缩", session.update(60_000L).isEmpty())
        assertEquals(BellState.SELECTED, session.state)
        assertNull(session.shrinkRemainingMs(60_000L))
    }

    @Test
    fun `铃铛放上有效带 - 两秒后开始播放且带起点比例`() {
        val session = PlaybackSession("rec-a", trackCount = 3)
        session.focus(nowMs = 0L)
        session.onBellGrabbed(nowMs = 100L)
        val placement = session.placeBell(nowMs = 200L, bandIndex = 0, seekFraction = 0.25f)
        assertTrue(placement is PlaybackSession.PlacementResult.Accepted)
        assertEquals(BellState.ARMED, session.state)
        assertTrue("1.9 秒还没到播放", session.update(2_199L).isEmpty())
        val effects = session.update(2_200L)
        val start = effects.filterIsInstance<PlaybackEffect.StartTrack>().singleOrNull()
        assertEquals(0, start?.trackIndex)
        assertEquals(0.25f, start?.seekFraction ?: -1f, 1e-5f)
        assertEquals(BellState.PLAYING, session.state)
    }

    @Test
    fun `播放中不缩时 - 停播后才开始计十秒`() {
        val session = PlaybackSession("rec-a", trackCount = 3)
        session.focus(nowMs = 0L)
        session.placeBell(nowMs = 0L, bandIndex = 0, seekFraction = 0f)
        session.update(2_000L)
        assertEquals(BellState.PLAYING, session.state)
        assertTrue("播放中时间再久也不缩", session.update(60_000L).isEmpty())
        assertNull(session.shrinkRemainingMs(60_000L))
    }

    @Test
    fun `单曲循环结束时重播同一首`() {
        val session = PlaybackSession("rec-a", trackCount = 3, mode = RecordPlaybackMode.SINGLE_LOOP)
        session.focus(nowMs = 0L)
        session.placeBell(nowMs = 0L, bandIndex = 0, seekFraction = 0f)
        session.update(Throwaway.ARM_MS)
        val effects = session.onTrackFinished(5_000L)
        assertEquals(PlaybackEffect.RestartTrack(0), effects.singleOrNull())
    }

    @Test
    fun `折返模式结束时停两秒再切下一首并让铃铛滑过去`() {
        val session = PlaybackSession("rec-a", trackCount = 3, mode = RecordPlaybackMode.PING_PONG_ALL)
        session.focus(nowMs = 0L)
        session.placeBell(nowMs = 0L, bandIndex = 0, seekFraction = 0f)
        session.update(Throwaway.ARM_MS)
        assertEquals(BellState.PLAYING, session.state)
        val stopping = session.onTrackFinished(5_000L)
        assertTrue(stopping.contains(PlaybackEffect.StopAudio))
        assertEquals(BellState.SWITCHING, session.state)
        assertTrue("1.9 秒还在停转", session.update(6_900L).isEmpty())
        val effects = session.update(7_000L)
        val start = effects.filterIsInstance<PlaybackEffect.StartTrack>().singleOrNull()
        assertEquals(1, start?.trackIndex)
        assertTrue(effects.any { it is PlaybackEffect.MoveBell })
        assertEquals(BellState.PLAYING, session.state)
    }

    @Test
    fun `被新唱片顶替立即缩回 - 不给十秒缓冲`() {
        val session = PlaybackSession("rec-a", trackCount = 3)
        session.focus(nowMs = 0L)
        session.placeBell(nowMs = 0L, bandIndex = 0, seekFraction = 0f)
        session.update(Throwaway.ARM_MS)
        val effects = session.cancelImmediately()
        assertTrue(effects.contains(PlaybackEffect.StopAudio))
        assertTrue(effects.contains(PlaybackEffect.Shrink))
        assertEquals(BellState.IDLE, session.state)
    }

    @Test
    fun `仲裁 - 同一天体重复申领是幂等的`() {
        val arbiter = PlaybackArbiter()
        assertEquals(null, arbiter.claimPlayback("a"))
        assertEquals(null, arbiter.claimPlayback("a"))
        assertEquals("a", arbiter.claimPlayback("b"))
        assertEquals("b", arbiter.playingRecordId)
        arbiter.releasePlayback("b")
        assertNull(arbiter.playingRecordId)
    }

    @Test
    fun `仲裁 - 播放与放大各自只有一个`() {
        val arbiter = PlaybackArbiter()
        arbiter.claimFocus("a")
        assertEquals("a", arbiter.claimFocus("b"))
        arbiter.claimHologram("fp1")
        assertEquals("fp1", arbiter.claimHologram("fp2"))
        assertEquals("fp2", arbiter.hologramBodyFingerprint)
    }

    @Test
    fun `十条带最多映射十首曲目`() {
        assertEquals(0, PlaybackBell.trackIndexOfBand(0, 10))
        assertEquals(9, PlaybackBell.trackIndexOfBand(9, 10))
        assertNull("没有曲目的带不吸", PlaybackBell.trackIndexOfBand(5, 3))
    }

    private object Throwaway {
        /** 铃铛放上后开始播放的等待时间（= 需求 2 秒）。 */
        const val ARM_MS: Long = 2_000L
    }
}
