package com.spacetraveler.audio.synth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * **静音 / 量化**这一层的回归锁（需求 2026-12-09 第 9 条）。
 *
 * 完整 30 s 渲染在单测里太贵（本机约 3 s），所以这里只锁"算法输出 → 播放字节"的换算：
 * 交织顺序、16 bit 量化、越界样本的处理。渲染本身的确定性由交接文档的 SHA-256 验收覆盖。
 */
class DockedMusicRenderTest {

    @Test
    fun seamlessLoopReusesBothChannelsAndExcludesTailFromMasterAndPcm() {
        val mix = StereoMix(7)
        val left = mix.left
        val right = mix.right
        for (frame in 0..6) {
            mix.addWithSend(frame, frame.toDouble(), -frame.toDouble(), 0.5)
        }
        // 末帧在交叉淡化终点几乎静音。错误地把它算入母带峰值会改变整个循环音量。
        left[6] = 100.0
        DockedGrand.foldTailInPlace(mix, 4)

        assertSame(left, mix.left)
        assertSame(right, mix.right)
        assertEquals(4, mix.length)
        assertEquals(4.0, left[0], 0.0)
        assertEquals(-4.0, right[0], 0.0)
        assertEquals(6.0 / kotlin.math.sqrt(2.0), left[1], 1e-12)
        assertEquals(2.0, left[2], 1e-12)
        assertEquals(3.0, left[3], 0.0)
        assertEquals(left[1], mix.peak(), 1e-12)
        assertEquals(0.0, mix.sendLeft[1], 0.0)
        assertEquals(0.0, mix.sendRight[3], 0.0)
        assertEquals(16, DockedMusicRender.toPcm16LittleEndian(mix).size)
    }

    @Test
    fun loopShorterThanItsTailNeverReadsPastTheFirstContinuation() {
        val mix = StereoMix(5)
        mix.left[1] = 0.125
        mix.left[2] = 0.75
        mix.left[4] = 100.0
        DockedGrand.foldTailInPlace(mix, 2)
        assertEquals(2, mix.length)
        assertEquals(0.75, mix.left[0], 0.0)
        assertEquals(0.125, mix.left[1], 0.0)
    }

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
