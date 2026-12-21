package com.spacetraveler.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * **星系 → 背景音乐 seed** 的回归锁（需求 2026-12-09 第 9 条）。
 *
 * 这里锁的是"同一个星系永远得到同一首曲子"以及"哈希算法不许悄悄换"：
 * 后一条用**黄金值**（写死的期望值）表达 —— 哪天有人把 FNV 换成 `hashCode()`，
 * 用例立刻红，而不是等到玩家听出"每个星系都是同一首"才发现。
 */
class SystemMusicSeedTest {

    /**
     * 同 id 恒等：重进同一星系（换船 / 重开 app / 调试传送）必须还是那首。
     */
    @Test
    fun sameSystemGivesSameSeed() {
        assertEquals(SystemMusicSeed.ofSystem("sys-4821"), SystemMusicSeed.ofSystem("sys-4821"))
    }

    /** 不同 id 基本不会撞：这是"底色不同"（交接文档的验收项）的前提。 */
    @Test
    fun differentSystemsGiveDifferentSeeds() {
        assertNotEquals(SystemMusicSeed.ofSystem("sol"), SystemMusicSeed.ofSystem("sirius"))
    }

    /**
     * 黄金值：FNV-1a 64 → xor 域盐。
     *
     * 期望值用 `ULong` 十六进制写，避免负数常量读起来像笔误。
     */
    @Test
    fun goldenValuesAreStable() {
        assertEquals(
            "9df09b2a39455454",
            SystemMusicSeed.ofSystem("sys-test").toULong().toString(16),
        )
        assertEquals(
            "73039b2851f50e5b",
            SystemMusicSeed.ofSystem("solar").toULong().toString(16),
        )
    }

    /** 域盐要真的参与：否则和别处直接哈希 id 的实现会撞在一起。 */
    @Test
    fun saltIsApplied() {
        // "sys-test" 的裸 FNV-1a 64（不加盐）与加盐结果必须不同
        val bare = fnv1a64("sys-test")
        assertNotEquals(bare, SystemMusicSeed.ofSystem("sys-test"))
    }

    /** 测试用的裸 FNV-1a 64（只给 [saltIsApplied] 做对照，不参与产品代码）。 */
    private fun fnv1a64(text: String): Long {
        var hash = -0x340d631b7bdddcdbL
        for (char in text) {
            hash = hash xor char.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }
}
