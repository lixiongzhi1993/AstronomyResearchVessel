package com.spacetraveler.media

import com.spacetraveler.design.ContrastMath
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放器舞台配色的可读性锁。
 *
 * 舞台是近黑底（[MediaPanelSpec.STAGE_BACKDROP_RGB]）：黑底上的白字容易"看起来够亮"，
 * 但降对比的光学模组会把暗部压得更黑，所以正文按 AAA（≥ 7:1）、次要按 AA（≥ 4.5:1）卡。
 */
class MediaPanelSpecTest {

    @Test
    fun 舞台正文对比度达到三A标准() {
        val ratio =
            ContrastMath.contrastRatio(MediaPanelSpec.STAGE_TEXT_RGB, MediaPanelSpec.STAGE_BACKDROP_RGB)
        assertTrue("舞台正文对比度 $ratio 应 ≥ 7.0", ratio >= 7.0)
    }

    @Test
    fun 舞台次要文字对比度达到双A标准() {
        val ratio =
            ContrastMath.contrastRatio(
                MediaPanelSpec.STAGE_TEXT_MUTED_RGB,
                MediaPanelSpec.STAGE_BACKDROP_RGB,
            )
        assertTrue("舞台次要文字对比度 $ratio 应 ≥ 4.5", ratio >= 4.5)
    }

    @Test
    fun 舞台底色足够暗以免在黑场片源时形成亮框() {
        val luminance = ContrastMath.relativeLuminance(MediaPanelSpec.STAGE_BACKDROP_RGB)
        assertTrue("舞台亮度 $luminance 应 < 0.02", luminance < 0.02)
    }
}
