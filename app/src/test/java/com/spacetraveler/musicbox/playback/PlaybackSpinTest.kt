package com.spacetraveler.musicbox.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 自转决策的回归锁（设计 `docs/design/celestial-music-box.md` §8.5）。
 *
 * 2026-12-11 用户报「天体唱片无自转」。根因形态：播放态拿音频进度驱动自转，
 * 而播放器建起来却没出声时进度恒为 0 ⇒ 天体贴死在 0°。
 * 这里的用例把「什么状态下必须转、什么状态下必须停」写成断言，避免再退化。
 */
class PlaybackSpinTest {

    private val twoPi = (2.0 * PI).toFloat()

    /** 空闲（未选中 / 缩略）：按空闲角速度转，10°/s 走 1 s = 10°。 */
    @Test
    fun 空闲时按空闲角速度自转() {
        val idle = (10.0 * PI / 180.0).toFloat()
        val next = PlaybackSpin.nextSpinRad(
            spinRad = 0f,
            state = null,
            bellGrabbed = false,
            audioPlaying = false,
            audioFraction = null,
            idleRadPerSecond = idle,
            deltaSeconds = 1f,
        )
        val degrees = Math.toDegrees(next.toDouble()).toFloat()
        assertEquals(10f, degrees, 0.05f)
    }

    /** 播放中且音频真的在响：自转角 = 音频进度 × 2π（与时长同步）。 */
    @Test
    fun 播放中按音频进度自转() {
        val next = PlaybackSpin.nextSpinRad(
            spinRad = 0f,
            state = BellState.PLAYING,
            bellGrabbed = false,
            audioPlaying = true,
            audioFraction = 0.25f,
            idleRadPerSecond = 1f,
            deltaSeconds = 1f,
        )
        assertEquals(twoPi * 0.25f, next, 1e-4f)
    }

    /**
     * **本次 bug 的核心**：状态机是 PLAYING，但音频没在响（播放器空转）。
     *
     * 必须继续转 —— 拿"进度恒为 0"驱动会把球钉死在 0°。
     */
    @Test
    fun 播放态但音频没响时仍要自转() {
        val next = PlaybackSpin.nextSpinRad(
            spinRad = 1f,
            state = BellState.PLAYING,
            bellGrabbed = false,
            audioPlaying = false,
            audioFraction = 0f,
            idleRadPerSecond = 0.5f,
            deltaSeconds = 1f,
        )
        assertEquals(1.5f, next, 1e-4f)
        assertTrue("不能停在原角度", next > 1f)
    }

    /** 铃铛在手里（挑带）：自转必须停，否则纬度带会在手底下转走。 */
    @Test
    fun 铃铛被拿起时停转() {
        val next = PlaybackSpin.nextSpinRad(
            spinRad = 2f,
            state = BellState.PLAYING,
            bellGrabbed = true,
            audioPlaying = true,
            audioFraction = 0.9f,
            idleRadPerSecond = 1f,
            deltaSeconds = 1f,
        )
        assertEquals(2f, next, 1e-4f)
    }

    /** `ARMED`（放上带等 2 s）与 `SWITCHING`（切歌停 2 s）：停转。 */
    @Test
    fun 起播等待与切歌时停转() {
        listOf(BellState.ARMED, BellState.SWITCHING).forEach { state ->
            val next = PlaybackSpin.nextSpinRad(
                spinRad = 3f,
                state = state,
                bellGrabbed = false,
                audioPlaying = true,
                audioFraction = 0.5f,
                idleRadPerSecond = 1f,
                deltaSeconds = 1f,
            )
            assertEquals("$state 必须停转", 3f, next, 1e-4f)
        }
    }

    /** 结果必须归一化到 `[0, 2π)`：连转多圈不能溢出。 */
    @Test
    fun 自转角始终归一化() {
        val next = PlaybackSpin.nextSpinRad(
            spinRad = twoPi * 3.9f,
            state = null,
            bellGrabbed = false,
            audioPlaying = false,
            audioFraction = null,
            idleRadPerSecond = 1f,
            deltaSeconds = 0.5f,
        )
        assertTrue("角度必须落在 [0, 2π)：$next", next >= 0f && next < twoPi)
    }

    /**
     * 2026-12-11 需求：被掐捏选中的唱片暂停自转（方便设置音乐）。
     *
     * 空闲自转在 1 s 内本应走 1 rad，冻结时必须原地不动。
     */
    @Test
    fun 选中放大时冻结自转() {
        val next = PlaybackSpin.nextSpinRad(
            spinRad = 1.2f,
            state = null,
            bellGrabbed = false,
            audioPlaying = false,
            audioFraction = null,
            idleRadPerSecond = 1f,
            deltaSeconds = 1f,
            frozenBySelection = true,
        )
        assertEquals(1.2f, next, 1e-4f)
    }

    /**
     * 自转冻结判据（`SelectionFreeze.isFrozen`）：播放中不能被冻结，
     * 否则"播放时唱片不转"会以另一种形态回来。
     */
    @Test
    fun 选中判据排除播放中() {
        assertTrue(SelectionFreeze.isFrozen("rec", "rec", state = null))
        assertTrue(SelectionFreeze.isFrozen("rec", "rec", state = BellState.SELECTED))
        assertTrue(SelectionFreeze.isFrozen("rec", "rec", state = BellState.ARMED))
        assertTrue(!SelectionFreeze.isFrozen("rec", "rec", state = BellState.PLAYING))
        assertTrue(!SelectionFreeze.isFrozen("other", "rec", state = BellState.SELECTED))
        assertTrue(!SelectionFreeze.isFrozen("rec", null, state = BellState.SELECTED))
    }

    /**
     * 公转冻结判据（2026-12-12 需求 6）：**只在铃铛被拿起时**停。
     *
     * 旧口径"选中即停公转"已作废：自动切歌时公转必须继续，否则铃铛没法沿轨道
     * 飞到新歌的带上去（用户原话「音乐自动切歌时…公转不停」）。
     */
    @Test
    fun 公转只在铃铛被拿起时停() {
        assertTrue(SelectionFreeze.freezesOrbit("rec", "rec", bellGrabbed = true))
        assertTrue(!SelectionFreeze.freezesOrbit("rec", "rec", bellGrabbed = false))
        assertTrue(!SelectionFreeze.freezesOrbit("other", "rec", bellGrabbed = true))
        assertTrue(!SelectionFreeze.freezesOrbit("rec", null, bellGrabbed = true))
    }

    /** 切歌（`SWITCHING`）时公转不停、自转停 —— 两条判据独立的直接体现。 */
    @Test
    fun 切歌时自转停而公转继续() {
        assertTrue(SelectionFreeze.isFrozen("rec", "rec", state = BellState.SWITCHING))
        assertTrue(!SelectionFreeze.freezesOrbit("rec", "rec", bellGrabbed = false))
    }
}
