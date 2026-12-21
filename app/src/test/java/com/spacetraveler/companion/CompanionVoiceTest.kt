package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 蜂鸟发声规则的 JVM 锁（`CompanionVoice`）。
 *
 * 锁的是**设计口径**（不是当时的数值）：
 * - 「安静」只收鸟鸣，不收振翅声；
 * - 饿了 / 饿坏了催得更勤，吃饱叫得最少；
 * - 间隔没到就不叫（防 60 FPS 下变成持续噪音）。
 */
class CompanionVoiceTest {

    @Test
    fun `振翅声只跟着飞不飞，安静期内照样响`() {
        assertTrue("在飞就该有振翅声", CompanionVoice.wingHumAudible(true))
        assertFalse("栖停 / 收起不该有振翅声", CompanionVoice.wingHumAudible(false))
    }

    /**
     * 距离门控（需求 2026-12-11 第 3 条："靠近鸟 1 米内才能开始听到"）。
     *
     * 锁的是**设计口径**：1 m 处与更远一律 0；满音量半径内是满增益；中间单调不回升。
     */
    @Test
    fun `振翅声 1 米外完全听不见`() {
        assertEquals("正好 1 m 必须已经是 0", 0f, CompanionVoice.wingHumGain(1.0f), 1e-6f)
        assertEquals("两米更听不见", 0f, CompanionVoice.wingHumGain(2.0f), 1e-6f)
        assertEquals("远到无限也只是 0", 0f, CompanionVoice.wingHumGain(50f), 1e-6f)
        assertEquals("音量同样是 0（不只是增益）", 0f, CompanionVoice.wingHumVolume(1.4f), 1e-6f)
        assertEquals("NaN 不得变成 NaN 音量", 0f, CompanionVoice.wingHumGain(Float.NaN), 1e-6f)
    }

    @Test
    fun `振翅声在满音量半径内是满增益`() {
        assertEquals(1f, CompanionVoice.wingHumGain(0f), 1e-6f)
        assertEquals(1f, CompanionVoice.wingHumGain(CompanionVoice.WING_HUM_FULL_M), 1e-6f)
        assertEquals(
            "音量 = 总线音量 × 增益",
            CompanionVoice.WING_HUM_VOLUME,
            CompanionVoice.wingHumVolume(0.2f),
            1e-6f,
        )
    }

    @Test
    fun `振翅声在两个半径之间随距离单调衰减`() {
        val samples =
            (0..20).map { step ->
                CompanionVoice.wingHumGain(
                    CompanionVoice.WING_HUM_FULL_M +
                        (CompanionVoice.WING_HUM_SILENT_M - CompanionVoice.WING_HUM_FULL_M) * step / 20f,
                )
            }
        for (index in 1 until samples.size) {
            assertTrue(
                "第 $index 个采样点不该回升：${samples[index - 1]} → ${samples[index]}",
                samples[index] <= samples[index - 1] + 1e-6f,
            )
        }
        assertTrue("过渡带里必须真的在响（两端都是 0 就成开关了）", samples[10] > 0.2f)
    }

    /** 默认悬停点（眼前 0.55 m）必须听得到 —— 否则"靠近才听得见"就变成了"叫不过来也听不见"。 */
    @Test
    fun `默认悬停距离能听见振翅声`() {
        val hoverDistanceM = CompanionSpec.HOVER_FORWARD_M
        assertTrue(
            "悬停点在 $hoverDistanceM m 处，必须小于静音半径 ${CompanionVoice.WING_HUM_SILENT_M} m",
            hoverDistanceM < CompanionVoice.WING_HUM_SILENT_M,
        )
        assertTrue("悬停时音量必须接近满量程", CompanionVoice.wingHumGain(hoverDistanceM) > 0.8f)
    }

    @Test
    fun `安静期内一律不叫，不管多饿`() {
        for (tier in CompanionHunger.Tier.entries) {
            assertNull(
                "安静期不该叫（$tier）",
                CompanionVoice.ambientChirp(tier, secondsSinceLastChirp = 10_000f, quiet = true),
            )
        }
    }

    @Test
    fun `间隔没到不叫`() {
        assertNull(
            "正常分档在 45 s 门槛前不该叫",
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.OK,
                secondsSinceLastChirp = CompanionVoice.BORED_CHIRP_GAP_SECONDS - 0.1f,
                quiet = false,
            ),
        )
        assertNull(
            "饿坏了也要等 20 s 门槛",
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.STARVING,
                secondsSinceLastChirp = CompanionVoice.HUNGRY_CHIRP_GAP_SECONDS - 0.1f,
                quiet = false,
            ),
        )
    }

    @Test
    fun `饿了叫哀求声，饿坏了同样是哀求声`() {
        assertEquals(
            CompanionSound.CHIRP_HUNGRY,
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.HUNGRY,
                secondsSinceLastChirp = CompanionVoice.HUNGRY_CHIRP_GAP_SECONDS,
                quiet = false,
            ),
        )
        assertEquals(
            CompanionSound.CHIRP_HUNGRY,
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.STARVING,
                secondsSinceLastChirp = CompanionVoice.HUNGRY_CHIRP_GAP_SECONDS,
                quiet = false,
            ),
        )
    }

    @Test
    fun `正常叫无聊单音，吃饱叫轻快三连`() {
        assertEquals(
            CompanionSound.CHIRP_BORED,
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.OK,
                secondsSinceLastChirp = CompanionVoice.BORED_CHIRP_GAP_SECONDS,
                quiet = false,
            ),
        )
        assertEquals(
            CompanionSound.CHIRP_HAPPY,
            CompanionVoice.ambientChirp(
                CompanionHunger.Tier.FULL,
                secondsSinceLastChirp = CompanionVoice.HAPPY_CHIRP_GAP_SECONDS,
                quiet = false,
            ),
        )
    }

    @Test
    fun `饿了比吃饱催得勤`() {
        assertTrue(
            "饿了门槛应短于吃饱门槛",
            CompanionVoice.HUNGRY_CHIRP_GAP_SECONDS < CompanionVoice.BORED_CHIRP_GAP_SECONDS,
        )
        assertTrue(
            "正常门槛应短于吃饱门槛",
            CompanionVoice.BORED_CHIRP_GAP_SECONDS < CompanionVoice.HAPPY_CHIRP_GAP_SECONDS,
        )
    }

    @Test
    fun `声音键唯一且可反查`() {
        val keys = CompanionSound.entries.map { it.key }
        assertEquals("声音键不能重复", keys.size, keys.toSet().size)
        for (sound in CompanionSound.entries) {
            assertEquals(sound, CompanionSound.byKey(sound.key))
        }
        assertNull("未知键返回 null，不抛异常", CompanionSound.byKey("nope"))
        assertTrue("只有振翅声是循环", CompanionSound.entries.filter { it.loop } == listOf(CompanionSound.WING_HUM))
    }
}
