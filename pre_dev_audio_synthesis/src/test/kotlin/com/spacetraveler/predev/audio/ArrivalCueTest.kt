package com.spacetraveler.predev.audio

import com.spacetraveler.predev.audio.analysis.AudioAnalysis
import com.spacetraveler.predev.audio.arrival.ArrivalCueRenderer
import com.spacetraveler.predev.audio.arrival.CentralBodyProfile
import com.spacetraveler.predev.audio.dsp.AudioBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 抵达音效的锁：确定性、时长、余量、可区分性。
 *
 * "好不好听"无法自动判定；这里锁的是"不可能交付出事故的素材"：
 * 削波、时长错、五个天体听起来一样、尾巴被切。
 */
class ArrivalCueTest {

    private val renderer = ArrivalCueRenderer()

    @Test
    fun `同 profile 同 seed 完全一致`() {
        val profile = CentralBodyProfile.BLACK_HOLE
        val first = renderer.render(profile, seed = 7L)
        val second = renderer.render(profile, seed = 7L)
        assertEquals(first.frameCount, second.frameCount)
        for (index in 0 until first.frameCount) {
            assertEquals(first.left[index], second.left[index], 0.0)
            assertEquals(first.right[index], second.right[index], 0.0)
        }
    }

    @Test
    fun `不同 seed 细节不同但结构相同`() {
        val profile = CentralBodyProfile.MAIN_SEQUENCE
        val first = renderer.render(profile, seed = 7L)
        val second = renderer.render(profile, seed = 11L)
        val similarity = AudioAnalysis.similarity(first, second)
        assertTrue("同 profile 不同 seed 应当高度相似（结构不变），实际 $similarity", similarity > 0.8)
        assertTrue("但不应完全相同", similarity < 0.9999)
    }

    @Test
    fun `时长与 profile 一致`() {
        CentralBodyProfile.all.forEach { profile ->
            val buffer = renderer.render(profile, seed = 7L)
            assertEquals(profile.id, profile.durationSeconds, buffer.durationSeconds(), 1e-6)
        }
    }

    @Test
    fun `全部 profile 都不削波且峰值达标`() {
        CentralBodyProfile.all.forEach { profile ->
            val buffer = renderer.render(profile, seed = 7L)
            assertEquals("${profile.id} 有超过满刻度的样本", 0, buffer.clippedSamples(1.0))
            val report = AudioAnalysis.analyze(buffer)
            assertTrue("${profile.id} 峰值 ${report.peakDbfs} dBFS 应 ≤ -0.9", report.peakDbfs <= -0.9)
            assertTrue("${profile.id} 峰值 ${report.peakDbfs} dBFS 应 ≥ -3", report.peakDbfs >= -3.0)
        }
    }

    @Test
    fun `亮度高的天体有更多中高频能量`() {
        val dark = AudioAnalysis.analyze(renderer.render(CentralBodyProfile.BLACK_HOLE, seed = 7L))
        val warm = AudioAnalysis.analyze(renderer.render(CentralBodyProfile.MAIN_SEQUENCE, seed = 7L))
        val bright = AudioAnalysis.analyze(renderer.render(CentralBodyProfile.BLUE_GIANT, seed = 7L))
        // 用"中+高频占比"衡量亮度：频谱重心会被次低频的 sub drop 拉低，不适合直接比较。
        val darkBrightness = dark.midBandRatio + dark.highBandRatio
        val warmBrightness = warm.midBandRatio + warm.highBandRatio
        val brightBrightness = bright.midBandRatio + bright.highBandRatio
        assertTrue("黑洞 $darkBrightness 应低于主序星 $warmBrightness", darkBrightness < warmBrightness)
        assertTrue("蓝巨星 $brightBrightness 应高于主序星 $warmBrightness", brightBrightness > warmBrightness)
    }

    @Test
    fun `低频天体以低频能量为主`() {
        val blackHole = AudioAnalysis.analyze(renderer.render(CentralBodyProfile.BLACK_HOLE, seed = 7L))
        assertTrue("黑洞低频占比 ${blackHole.lowBandRatio} 应 > 0.5", blackHole.lowBandRatio > 0.5)
        val blueGiant = AudioAnalysis.analyze(renderer.render(CentralBodyProfile.BLUE_GIANT, seed = 7L))
        assertTrue("蓝巨星低频占比 ${blueGiant.lowBandRatio} 应低于黑洞",
            blueGiant.lowBandRatio < blackHole.lowBandRatio)
    }

    @Test
    fun `首尾没有突兀硬切`() {
        val buffer = renderer.render(CentralBodyProfile.RED_GIANT, seed = 7L)
        assertTrue("开头 5ms 应接近静音", abs(buffer.left[10]) < 0.01)
        assertTrue("结尾 5ms 应接近静音", abs(buffer.left[buffer.frameCount - 10]) < 0.01)
        val report = AudioAnalysis.analyze(buffer)
        assertTrue("结尾 100ms 仍有 ${report.tailRmsDbfs} dBFS：淡出不够", report.tailRmsDbfs < -40.0)
        assertTrue("开头 ${report.leadInSilenceSeconds}s 不应过长", report.leadInSilenceSeconds < 0.5)
    }

    @Test
    fun `五个天体互不相同`() {
        val buffers = CentralBodyProfile.all.map { renderer.render(it, seed = 7L) }
        // 两两相似度都应明显低于"同 profile 不同 seed"的 0.9。
        for (first in buffers.indices) {
            for (second in first + 1 until buffers.size) {
                val similarity = AudioAnalysis.similarity(buffers[first], buffers[second])
                assertTrue(
                    "${CentralBodyProfile.all[first].id} 与 ${CentralBodyProfile.all[second].id} 太像（$similarity）",
                    similarity < 0.9,
                )
            }
        }
    }

    @Test
    fun `覆盖时长不改变撞击位置逻辑`() {
        val shorter = CentralBodyProfile.BLACK_HOLE.copy(durationSeconds = 9.0)
        val buffer: AudioBuffer = renderer.render(shorter, seed = 7L)
        assertEquals(9.0, buffer.durationSeconds(), 1e-6)
        // 撞击仍在蓄势点附近：该点前后 0.5s 内的能量应明显高于开头 0.5s。
        val beforeImpact = AudioAnalysis.analyze(buffer.slice(0.0, 0.5)).rmsDbfs
        val atImpact = AudioAnalysis.analyze(buffer.slice(5.9, 6.6)).rmsDbfs
        assertTrue("撞击处 $atImpact dBFS 应高于开头 $beforeImpact dBFS", atImpact > beforeImpact)
    }
}
