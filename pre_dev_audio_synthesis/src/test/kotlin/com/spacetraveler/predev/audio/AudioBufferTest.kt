package com.spacetraveler.predev.audio

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.dsp.Fft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 缓冲与 FFT 的底层锁：声像、包络、切片、频谱下标。 */
class AudioBufferTest {

    private val sampleRate = 48_000

    @Test
    fun `等功率声像居中时左右相同`() {
        val buffer = AudioBuffer(sampleRate, 10)
        buffer.add(0, 1.0, pan = 0.0)
        assertEquals(buffer.left[0], buffer.right[0], 1e-12)
        // 等功率：单边功率 = 0.5 → 幅度 = √0.5
        assertEquals(kotlin.math.sqrt(0.5), buffer.left[0], 1e-9)
    }

    @Test
    fun `全左时右声道为零`() {
        val buffer = AudioBuffer(sampleRate, 10)
        buffer.add(3, 1.0, pan = -1.0)
        assertEquals(1.0, buffer.left[3], 1e-9)
        assertEquals(0.0, buffer.right[3], 1e-9)
    }

    @Test
    fun `峰值与 RMS 反映幅度`() {
        val buffer = AudioBuffer(sampleRate, 100)
        for (index in 0 until 100) {
            buffer.left[index] = 0.5
            buffer.right[index] = -0.5
        }
        assertEquals(0.5, buffer.peak(), 1e-12)
        assertEquals(0.5, buffer.rms(), 1e-9)
        assertEquals(0, buffer.clippedSamples(0.6))
        assertEquals(200, buffer.clippedSamples(0.4))
    }

    @Test
    fun `淡入淡出把首尾拉到零`() {
        val buffer = AudioBuffer(sampleRate, sampleRate) // 1 秒
        buffer.left.fill(1.0)
        buffer.right.fill(1.0)
        buffer.fadeIn(0.1)
        buffer.fadeOut(0.1)
        assertEquals(0.0, buffer.left[0], 1e-12)
        assertEquals(1.0, buffer.left[sampleRate / 2], 1e-9)
        assertEquals(0.0, buffer.left[sampleRate - 1], 1e-12)
    }

    @Test
    fun `切片按秒对齐且长度正确`() {
        val buffer = AudioBuffer(sampleRate, sampleRate * 2)
        buffer.left[0] = 0.7
        val slice = buffer.slice(0.0, 0.5)
        assertEquals(sampleRate / 2, slice.frameCount)
        assertEquals(0.7, slice.left[0], 1e-12)
    }

    @Test
    fun `声道相关性识别同相与反相`() {
        val same = AudioBuffer(sampleRate, 100)
        val inverted = AudioBuffer(sampleRate, 100)
        for (index in 0 until 100) {
            same.left[index] = 0.3
            same.right[index] = 0.3
            inverted.left[index] = 0.3
            inverted.right[index] = -0.3
        }
        assertEquals(1.0, same.channelCorrelation(), 1e-9)
        assertEquals(-1.0, inverted.channelCorrelation(), 1e-9)
    }

    @Test
    fun `FFT 能在正确位置找到 1kHz 正弦`() {
        val frames = 8_192
        val samples = DoubleArray(frames) { index ->
            sin(2.0 * PI * 1_000.0 * index / sampleRate)
        }
        val magnitudes = Fft.magnitudes(samples)
        var peakBin = 0
        for (bin in magnitudes.indices) {
            if (magnitudes[bin] > magnitudes[peakBin]) peakBin = bin
        }
        val peakHz = Fft.binToHz(peakBin, frames, sampleRate)
        assertEquals(1_000.0, peakHz, sampleRate.toDouble() / frames)
    }

    @Test
    fun `补零长度取 2 的幂`() {
        assertEquals(1, Fft.nextPowerOfTwo(1))
        assertEquals(1_024, Fft.nextPowerOfTwo(1_000))
        assertEquals(4_096, Fft.nextPowerOfTwo(4_096))
    }

    @Test
    fun `混音偏移与增益正确`() {
        val target = AudioBuffer(sampleRate, 10)
        val source = AudioBuffer(sampleRate, 4)
        source.left.fill(1.0)
        source.right.fill(1.0)
        target.mix(source, offsetFrames = 6, gain = 0.5)
        assertEquals(0.0, target.left[5], 1e-12)
        assertEquals(0.5, target.left[6], 1e-12)
        assertEquals(0.5, target.left[9], 1e-12)
    }

    @Test
    fun `时长换算按采样率`() {
        val buffer = AudioBuffer(sampleRate, sampleRate * 3)
        assertEquals(3.0, buffer.durationSeconds(), 1e-12)
        assertTrue(buffer.toMono().size == sampleRate * 3)
    }
}
