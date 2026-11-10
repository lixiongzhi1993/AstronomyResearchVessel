package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.speech.NullSpeechSynthesizer
import com.spacetraveler.predev.navigator.speech.WavToneSpeechSynthesizer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/**
 * 占位语音合成的锁：可播放、确定、有留白、不越界。
 *
 * 这里不评价"好不好听"（它不是人声），只锁**时序与工程指标**。
 */
class WavToneSpeechTest {

    private fun temporaryDirectory(): Path = Files.createTempDirectory("navigator-voice-test")

    @Test
    fun `同文本产出同字节的 WAV`() {
        val directory = temporaryDirectory()
        val synthesizer = WavToneSpeechSynthesizer(directory)
        val first = synthesizer.speak("距离目标还有 1.2 万公里。")!!
        val second = synthesizer.speak("距离目标还有 1.2 万公里。")!!
        assertEquals(first.path, second.path)
        assertArrayEquals(Files.readAllBytes(first.path!!), Files.readAllBytes(second.path!!))
    }

    @Test
    fun `WAV 头与数据长度自洽`() {
        val synthesizer = WavToneSpeechSynthesizer(temporaryDirectory())
        val clip = synthesizer.speak("我在开普勒-186 行星系。")!!
        val bytes = Files.readAllBytes(clip.path!!)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        val dataSize = ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(bytes.size - 44, dataSize)
        assertEquals(48_000, ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int)
        assertEquals(1, ByteBuffer.wrap(bytes, 22, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt())
    }

    @Test
    fun `时长与音节数一致`() {
        val synthesizer = WavToneSpeechSynthesizer(temporaryDirectory())
        // 2 个内容字 × 75ms + 1 个句号 × 160ms = 310ms
        val clip = synthesizer.speak("你好。")!!
        assertEquals(0.31, clip.durationSeconds, 0.02)
    }

    @Test
    fun `峰值留有叠加余量且不削波`() {
        val synthesizer = WavToneSpeechSynthesizer(temporaryDirectory())
        val clip = synthesizer.speak("导航员报到。")!!
        val bytes = Files.readAllBytes(clip.path!!)
        var peak = 0
        var index = 44
        while (index + 1 < bytes.size) {
            val sample = ByteBuffer.wrap(bytes, index, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
            peak = maxOf(peak, abs(sample))
            index += 2
        }
        val normalizedPeak = peak / 32767.0
        assertTrue("峰值 $normalizedPeak 应低于 0.35（给音乐/音效留余量）", normalizedPeak in 0.05..0.35)
    }

    @Test
    fun `空文本不产音频`() {
        val synthesizer = WavToneSpeechSynthesizer(temporaryDirectory())
        assertEquals(null, synthesizer.speak("   "))
    }

    @Test
    fun `纯日志合成器按语速估算时长`() {
        val clip = NullSpeechSynthesizer.speak("十二个字的一句话啊") // 9 个字符
        assertNotNull(clip)
        assertEquals(9 * 0.25, clip.durationSeconds, 1e-9)
        assertEquals(null, clip.path)
    }
}
