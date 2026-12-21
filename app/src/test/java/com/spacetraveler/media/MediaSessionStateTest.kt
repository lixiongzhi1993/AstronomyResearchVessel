package com.spacetraveler.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放会话状态机的锁：M5（隐藏保留）/ M6（关闭清空）、播完再播、拖动进度。
 *
 * 这些语义全部落在纯状态转移上（不碰平台播放器），所以能在这里一条一条钉住。
 * 界面与 `MediaPlayerRig` 都只是"照它说的去调平台方法"。
 */
class MediaSessionStateTest {

    /** 走到"已准备、可以播"（片长 12 s，与内置测试片一致）。 */
    private fun readyState(): MediaSessionState =
        MediaSessionState().apply {
            onSourceRequested(MediaSource.SAMPLE_2D, MediaProjection.FLAT_MONO)
            onPrepared(12_000L)
            onVideoSize(1280, 720)
        }

    /** 准备完成后是可播的，播放后是 PLAYING。 */
    @Test
    fun `准备完成可以播`() {
        val state = readyState()
        assertEquals(MediaPlaybackPhase.READY, state.snapshot.phase)
        assertTrue(state.requestPlay())
        assertEquals(MediaPlaybackPhase.PLAYING, state.snapshot.phase)
    }

    /** 还没准备时不允许播放（否则平台会在无片源状态下被推一下）。 */
    @Test
    fun `没准备时不允许播`() {
        val state = MediaSessionState()
        assertFalse(state.requestPlay())
        assertEquals(MediaPlaybackPhase.IDLE, state.snapshot.phase)
    }

    /** 播完停在片尾，位置 = 片长；再按播放要从头来（平台 play() 不会自动回卷）。 */
    @Test
    fun `播完再按从头播`() {
        val state = readyState()
        state.requestPlay()
        state.onPositionTick(11_000L)
        state.onCompleted()
        assertEquals(MediaPlaybackPhase.ENDED, state.snapshot.phase)
        assertEquals(12_000L, state.snapshot.positionMs)
        // ENDED 状态下 requestPlay() 不被接受，必须走 requestRestart()
        assertFalse(state.requestPlay())
        assertTrue(state.requestRestart())
        assertEquals(MediaPlaybackPhase.PLAYING, state.snapshot.phase)
        assertEquals(0L, state.snapshot.positionMs)
    }

    /**
     * 播完之后**先拖进度条再按播放**：从拖到的位置接着看，不许退回 0。
     *
     * 2026-12-06 模拟器实测：`media seek 0.5` 后 `media play` 从 0 开始播（进度只有 1.4 s），
     * 因为 ENDED 还留着，`play()` 走了"从头播"分支。这条锁就是那次的现象。
     */
    @Test
    fun `播完后拖进度再播从拖到的位置开始`() {
        val state = readyState()
        state.requestPlay()
        state.onCompleted()
        assertEquals(MediaPlaybackPhase.ENDED, state.snapshot.phase)

        assertEquals(6_000L, state.seekToFraction(0.5f))
        assertEquals(MediaPlaybackPhase.PAUSED, state.snapshot.phase)
        assertTrue(state.requestPlay())
        assertEquals(6_000L, state.snapshot.positionMs)
    }

    /** 拖到片尾仍是 ENDED（不假装"暂停在片尾"）。 */
    @Test
    fun `拖到片尾保持播完状态`() {
        val state = readyState()
        state.onCompleted()
        assertEquals(12_000L, state.seekToFraction(1f))
        assertEquals(MediaPlaybackPhase.ENDED, state.snapshot.phase)
    }

    @Test
    fun `暂停定位以播放器完成回读为准且拒绝定位不改变位置`() {
        val state = readyState()
        state.requestPlay()
        state.onPositionTick(2100L)
        state.requestPause()
        assertNull(state.seekToFraction(0.5f) { false })
        assertEquals(2100L, state.snapshot.positionMs)
        assertEquals(4200L, state.seekToFraction(0.35f) { it == 4200L })
        assertEquals(6000L, state.seekToFraction(0.5f) { it == 6000L })
        state.onPositionTick(5600L)
        assertEquals(MediaPlaybackPhase.PAUSED, state.snapshot.phase)
        assertTrue(state.requestPlay())
        assertEquals(5600L, state.snapshot.positionMs)
        state.onCompleted()
        assertNull(state.seekToFraction(0.2f) { false })
        assertEquals(MediaPlaybackPhase.ENDED, state.snapshot.phase)
        assertEquals(12000L, state.snapshot.positionMs)
    }

    @Test
    fun `片长未知时拖动无效`() {
        val state = MediaSessionState()
        assertNull(state.seekToFraction(0.5f))
        assertEquals(0L, state.snapshot.positionMs)
    }

    /** 隐藏（最小化 = `ON_STOP`）：暂停出声、位置保留、播放器不释放（phase 不回到 IDLE）。 */
    @Test
    fun `隐藏只暂停不释放`() {
        val state = readyState()
        state.requestPlay()
        state.onPositionTick(4_000L)
        assertTrue(state.onWindowHidden())
        assertEquals(MediaPlaybackPhase.PAUSED, state.snapshot.phase)
        assertEquals(4_000L, state.snapshot.positionMs)
        assertTrue(state.wasPlayingBeforeHidden)
        // 再打开不自动播：位置还在，状态保持 PAUSED，不会自己开始
        assertEquals(MediaPlaybackPhase.PAUSED, state.snapshot.phase)
        assertEquals(4_000L, state.snapshot.positionMs)
    }

    /** 本来就没在播时隐藏：不动状态（不把 PAUSED 又"暂停"一遍）。 */
    @Test
    fun `没在播时隐藏不改状态`() {
        val state = readyState()
        assertFalse(state.onWindowHidden())
        assertEquals(MediaPlaybackPhase.READY, state.snapshot.phase)
    }

    /** 关闭（`ON_DESTROY`）：清干净，下次打开是 0:00 的 IDLE（M6）。 */
    @Test
    fun `关闭清空状态`() {
        val state = readyState()
        state.requestPlay()
        state.onPositionTick(5_000L)
        state.reset()
        assertEquals(MediaPlaybackPhase.IDLE, state.snapshot.phase)
        assertEquals(0L, state.snapshot.positionMs)
        assertEquals(0L, state.snapshot.durationMs)
        assertFalse(state.wasPlayingBeforeHidden)
    }

    /** 音量夹在 0..100，并换算成平台的 0..1。 */
    @Test
    fun `音量夹取与换算`() {
        val state = readyState()
        assertEquals(0.3f, state.setVolumePercent(30), 1e-6f)
        assertEquals(30, state.snapshot.volumePercent)
        assertEquals(1f, state.setVolumePercent(180), 1e-6f)
        assertEquals(100, state.snapshot.volumePercent)
        assertEquals(0f, state.setVolumePercent(-20), 1e-6f)
        assertEquals(0, state.snapshot.volumePercent)
    }

    /** 进度读数夹在 0..片长（平台偶发给出越界值）。 */
    @Test
    fun `进度读数夹取`() {
        val state = readyState()
        state.requestPlay()
        state.onPositionTick(99_000L)
        assertEquals(12_000L, state.snapshot.positionMs)
    }

    /** 出错的会话不再被"准备完成"覆盖（错误态只由关闭窗口清）。 */
    @Test
    fun `错误态不会被后续回调覆盖`() {
        val state = readyState()
        state.onError("解码失败")
        assertEquals(MediaPlaybackPhase.ERROR, state.snapshot.phase)
        state.onPrepared(12_000L)
        assertEquals(MediaPlaybackPhase.ERROR, state.snapshot.phase)
    }
}
