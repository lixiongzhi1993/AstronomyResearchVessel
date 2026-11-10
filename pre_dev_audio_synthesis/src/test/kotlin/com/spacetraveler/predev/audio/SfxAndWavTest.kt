package com.spacetraveler.predev.audio

import com.spacetraveler.predev.audio.analysis.AudioAnalysis
import com.spacetraveler.predev.audio.io.WavFile
import com.spacetraveler.predev.audio.sfx.SfxKind
import com.spacetraveler.predev.audio.sfx.SfxRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 基础音效与 WAV 读写的锁。 */
class SfxAndWavTest {

    @Test
    fun `全部基础音效都能渲染且不削波`() {
        val renderer = SfxRenderer()
        SfxKind.entries.forEach { kind ->
            val buffer = renderer.render(kind, seed = 3L)
            assertEquals("${kind.id} 时长", kind.durationSeconds, buffer.durationSeconds(), 1e-6)
            assertEquals("${kind.id} 削波", 0, buffer.clippedSamples(1.0))
            val report = AudioAnalysis.analyze(buffer)
            assertTrue("${kind.id} 峰值 ${report.peakDbfs}", report.peakDbfs <= -2.9)
            assertTrue("${kind.id} 太轻：${report.rmsDbfs} dBFS", report.rmsDbfs > -45.0)
        }
    }

    @Test
    fun `click 最短 confirm 比 click 长`() {
        assertTrue(SfxKind.CLICK.durationSeconds < SfxKind.CONFIRM.durationSeconds)
        assertTrue(SfxKind.CLICK.durationSeconds < SfxKind.WARP.durationSeconds)
    }

    @Test
    fun `音效确定性`() {
        val first = SfxRenderer().render(SfxKind.WARP, seed = 5L)
        val second = SfxRenderer().render(SfxKind.WARP, seed = 5L)
        for (index in 0 until first.frameCount) {
            assertEquals(first.left[index], second.left[index], 0.0)
        }
    }

    @Test
    fun `WAV 写入再读回时长与采样率一致`() {
        val buffer = SfxRenderer().render(SfxKind.CONFIRM, seed = 1L)
        val path = Files.createTempDirectory("audio-test").resolve("confirm.wav")
        WavFile.write(path, buffer)
        val restored = WavFile.read(path)
        assertEquals(buffer.sampleRate, restored.sampleRate)
        assertEquals(buffer.frameCount, restored.frameCount)
        assertEquals(buffer.durationSeconds(), restored.durationSeconds(), 1e-9)
        // 16-bit 量化误差：峰值的相对误差不超过 1/32767。
        assertEquals(buffer.peak(), restored.peak(), 1.0 / 32_767.0)
        assertTrue(Files.size(path) > 44)
    }

    @Test
    fun `读回的 WAV 没有超出满刻度`() {
        val buffer = SfxRenderer().render(SfxKind.WARNING, seed = 1L)
        val path = Files.createTempDirectory("audio-test").resolve("warning.wav")
        WavFile.write(path, buffer)
        val restored = WavFile.read(path)
        assertTrue(restored.peak() <= 1.0)
        assertEquals(0, restored.clippedSamples(1.0))
    }
}
