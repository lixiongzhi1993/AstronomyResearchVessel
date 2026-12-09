package com.spacetraveler.audio.synth

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **停靠背景音乐与源仓库产物逐字节一致**（交接文档「交付物 3 / 验收」）。
 *
 * ## 为什么这条必须存在
 *
 * 算法是从 `E:\pico\labs\pre_dev_navigator_voice` 整包搬过来的。搬家过程里最容易犯的错
 * 不是编译不过，而是"顺手改了一处"：少一次 `rng` 抽样、把 `seededPick` 换成
 * `java.util.Random`、调一下归一化目标。这些都不会让代码报错，只会让同一 seed
 * 出另一首曲子 —— 而既有试听素材、设计文档里的"底色"描述就全部对不上。
 *
 * 这里的期望值来自源仓库现成产物 `out/soundlab/dock-48231-30s-loop.wav`
 * 的 **PCM 载荷**（跳过 44 字节 WAV 头）SHA-256：
 *
 * ```text
 * seed     = 48231
 * duration = 30 s, seamlessLoop = true
 * 帧数     = 1 440 000（48 kHz 立体声 16 bit = 5 760 000 字节）
 * sha256   = 904992AF…D7D6223
 * ```
 *
 * ## 代价
 *
 * 本用例要真的渲 30 s 素材：本机 JVM 约 3 s、峰值约 55 MB（`StereoMix` 的 4 条
 * `DoubleArray`）。这是全套单测里最贵的一条，**故意保留**：它是"算法没被改动"的唯一证据，
 * 删掉它等于放弃搬家时的那条验收。
 */
class DockedMusicDeterminismTest {

    /** 源仓库试听素材 `dock-48231-30s-loop.wav` 的 PCM 载荷哈希。 */
    private companion object {
        const val SEED = 48231L
        const val EXPECTED_SHA256 = "904992AFCA3E9F5C6D0E82351A8F5F623766DFDA2C82D3C4FF0E86CC3D7D6223"
        const val EXPECTED_BYTES = 5_760_000
    }

    /** 同一 seed、同一参数渲出的字节必须与源仓库产物完全一致。 */
    @Test
    fun rendersIdenticalBytesToSourceRepositoryArtifact() {
        val pcm = DockedMusicRender.renderLoop(SEED)
        assertEquals(EXPECTED_BYTES, pcm.size)
        val actual = MessageDigest.getInstance("SHA-256").digest(pcm).joinToString("") { "%02X".format(it) }
        assertEquals(EXPECTED_SHA256, actual)
    }
}
