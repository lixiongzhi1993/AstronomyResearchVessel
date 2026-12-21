package com.spacetraveler.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ShipCueRoute` 的排他性锁（开发人员 2026-12-09 口径）。
 *
 * 要钉住的不是"哪一条响"，而是**"同一条音效不可能同时从两处响"**：
 * 舱内全局音效与地表飞船空间音频是两条完全不同的引擎，
 * 一旦裁决表被改成"两个 Stage 都播"或"地表也播全局"，用户就会听到双重声音。
 */
class ShipCueRouteTest {

    /** 舱内（房间驾驶舱）里每一条音效都必须走全局音效。 */
    @Test
    fun everyCueIsGlobalInCabin() {
        for (cue in SoundCue.entries) {
            assertEquals(
                "舱内必须是全局音效：${cue.key}",
                ShipCueChannel.GLOBAL,
                ShipCueRoute.channelFor(cue, AudioListeningStage.CABIN),
            )
        }
    }

    /** 地表只有"声源长在飞船上"的三条起降声，走飞船位置的空间音频。 */
    @Test
    fun onlyShipLocalTakeoffAndLandingAreSpatialOnSurface() {
        assertEquals(
            setOf(SoundCue.TAKEOFF_LOOP, SoundCue.TAKEOFF_END, SoundCue.LANDING),
            ShipCueRoute.spatialCuesIn(AudioListeningStage.SURFACE).toSet(),
        )
    }

    /** 地表不做空间音频的音效一律静音，**不**回退到全局（回退就等于贴着耳朵响）。 */
    @Test
    fun surfaceSilencesNonShipLocalCuesInsteadOfFallingBackToGlobal() {
        for (cue in SoundCue.entries) {
            if (cue in ShipCueRoute.SHIP_LOCAL_CUES) continue
            assertEquals(
                "地表不该播：${cue.key}",
                ShipCueChannel.SILENT,
                ShipCueRoute.channelFor(cue, AudioListeningStage.SURFACE),
            )
        }
    }

    /** "只会有一处播放"的可执行形式：任意 `(音效, Stage)` 恒命中一个出口，不存在两边都播。 */
    @Test
    fun everyCueHasExactlyOneChannelPerStage() {
        for (cue in SoundCue.entries) {
            for (stage in AudioListeningStage.entries) {
                val channel = ShipCueRoute.channelFor(cue, stage)
                assertEquals(
                    "${cue.key}@${stage.key} 必须恰好命中一个出口",
                    1,
                    ShipCueChannel.entries.count { it == channel },
                )
            }
        }
    }

    /** 舱内不该有任何空间音频（否则同一个玩家会同时听到两处）。 */
    @Test
    fun cabinHasNoSpatialCues() {
        assertTrue(
            "舱内不该有任何空间音频",
            ShipCueRoute.spatialCuesIn(AudioListeningStage.CABIN).isEmpty(),
        )
    }

    /** 起飞前半段是唯一循环音效：地表通道按 `SoundCue.loop` 起播，这条不变式对它同样成立。 */
    @Test
    fun takeoffLoopIsTheOnlyLoopedCue() {
        assertEquals(listOf(SoundCue.TAKEOFF_LOOP), SoundCue.entries.filter { it.loop })
    }
}
