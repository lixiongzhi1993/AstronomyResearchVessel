package com.spacetraveler.audio.synth

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **静音 / 量化**这一层的回归锁（需求 2026-12-09 第 9 条）。
 *
 * 完整 30 s 渲染在单测里太贵（本机约 3 s），所以这里只锁"算法输出 → 播放字节"的换算：
 * 交织顺序、16 bit 量化、越界样本的处理。渲染本身的确定性由交接文档的 SHA-256 验收覆盖。
 */
class DockedMusicRenderTest {

    /** 把一小段双声道数据写成字节，验证交织顺序是 `L R L R`。 */
    @Test
    fun interleavesLeftRightAndWritesLittleEndian() {
        val mix = StereoMix(2)
        mix.left[0] = 0.5
        mix.right[0] = -0.5
        mix.left[1] = 1.0
        mix.right[1] = 0.0

        val bytes = DockedMusicRender.toPcm16LittleEndian(mix)

        assertEquals(mix.length * DockedMusicRender.BYTES_PER_FRAME, bytes.size)
        // 0.5 × 32767 = 16383.5 → 16383 = 0x3FFF（小端 FF 3F）
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0x3F, bytes[1].toInt() and 0xFF)
        // -0.5 × 32767 = -16383.5 → -16383 = 0xC001（小端 01 C0）
        assertEquals(0x01, bytes[2].toInt() and 0xFF)
        assertEquals(0xC0, bytes[3].toInt() and 0xFF)
        // 1.0 → 32767 = 0x7FFF
        assertEquals(0xFF, bytes[4].toInt() and 0xFF)
        assertEquals(0x7F, bytes[5].toInt() and 0xFF)
        // 0.0 → 0
        assertEquals(0x00, bytes[6].toInt() and 0xFF)
        assertEquals(0x00, bytes[7].toInt() and 0xFF)
    }

    /** 越界样本必须被夹住，不能绕回成反相爆音（浮点误差偶尔会到 1.0000001）。 */
    @Test
    fun clipsOutOfRangeSamples() {
        val mix = StereoMix(1)
        mix.left[0] = 2.5
        mix.right[0] = -2.5

        val bytes = DockedMusicRender.toPcm16LittleEndian(mix)

        assertEquals(0x7F, bytes[1].toInt() and 0xFF)
        // -1.0 夹住后是 -32767 = 0x8001（小端 01 80）
        assertEquals(0x01, bytes[2].toInt() and 0xFF)
        assertEquals(0x80, bytes[3].toInt() and 0xFF)
    }

    /** 循环长度与平台流格式必须自洽（4 字节/帧 × 30 s × 48 kHz = 5.76 MB）。 */
    @Test
    fun loopLengthMatchesFormat() {
        assertEquals(1_440_000, DockedMusicRender.LOOP_FRAMES)
        assertEquals(4, DockedMusicRender.BYTES_PER_FRAME)
        assertEquals(48_000, DockedMusicRender.SAMPLE_RATE)
    }
}
