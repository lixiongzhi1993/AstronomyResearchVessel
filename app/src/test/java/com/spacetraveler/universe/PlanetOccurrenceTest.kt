package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetOccurrence
import com.spacetraveler.universe.SplitMix64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星"统计形状"的单测（`celestial-generation-params.md` §2 与 §5 的 T14/T15）。
 *
 * 这一层是**近似模型**（D2），所以断言的是**区间与形状**，不是某个精确值：
 * 行星数被 clamp 过、半径档权重是观感值、周期是对数均匀 —— 这些都写进了
 * `PlanetOccurrence` 的注释，测试只负责保证它们没被改坏。
 */
class PlanetOccurrenceTest {

    // ── T14：行星数落在 [1, 8]，且均值落在泊松分布的量级内 ──

    @Test
    fun `行星数全部落在 1 到 8 之间`() {
        val random = SplitMix64(fnv1a64("planet-count"))
        repeat(2000) {
            val count = PlanetOccurrence.samplePlanetCount(random)
            assertTrue(
                "行星数 $count 越界",
                count in PlanetOccurrence.MIN_PLANETS..PlanetOccurrence.MAX_PLANETS,
            )
        }
    }

    @Test
    fun `行星数均值落在 1_6 到 2_6 之间`() {
        val random = SplitMix64(fnv1a64("planet-count-mean"))
        var total = 0L
        val samples = 2000
        repeat(samples) { total += PlanetOccurrence.samplePlanetCount(random) }
        val mean = total.toDouble() / samples
        // 纯泊松的均值是 2.2；clamp 掉 0 再截到 8，实测会略高于 2.2
        assertTrue("均值 $mean 偏低，泊松参数或下限被改坏了", mean >= 1.6)
        assertTrue("均值 $mean 偏高，上限或参数被改坏了", mean <= 2.6)
    }

    @Test
    fun `行星数下限确实是 1`() {
        // 这条是玩法决策的钉子：真实空系统不该出现（`params` §2.1 的"保底 1 颗"）
        assertEquals(1, PlanetOccurrence.MIN_PLANETS)
    }

    // ── 周期：对数均匀，范围 0.5–5000 日 ──

    @Test
    fun `周期全部落在 0_5 到 5000 日之间`() {
        val random = SplitMix64(fnv1a64("planet-period"))
        repeat(2000) {
            val period = PlanetOccurrence.samplePeriodDays(random)
            assertTrue(
                "周期 $period 日越界",
                period >= PlanetOccurrence.MIN_PERIOD_DAYS && period <= PlanetOccurrence.MAX_PERIOD_DAYS,
            )
        }
    }

    @Test
    fun `周期在数量级上分布得开`() {
        // 对数均匀的自检：10 日以内与 1000 日以上的行星都该有一定比例。
        // 线性均匀的话 1000 日以上的会占 80%，这个断言能抓到。
        val random = SplitMix64(fnv1a64("planet-period-spread"))
        var short = 0
        var long = 0
        val samples = 2000
        repeat(samples) {
            val period = PlanetOccurrence.samplePeriodDays(random)
            if (period < 10.0) short++
            if (period > 1000.0) long++
        }
        assertTrue("10 日以内的行星只有 $short 个，太少了", short > samples * 0.10)
        assertTrue("1000 日以上的行星只有 $long 个，太少了", long > samples * 0.10)
    }

    // ── 半径档：权重与区间 ──

    @Test
    fun `半径全部落在 0_4 到 13 地球半径之间`() {
        val random = SplitMix64(fnv1a64("planet-radius"))
        repeat(2000) {
            val radius = PlanetOccurrence.sampleRadiusEarth(random)
            assertTrue(
                "半径 $radius 越界",
                radius >= PlanetOccurrence.ROCKY_MIN_RADIUS_EARTH &&
                    radius <= PlanetOccurrence.GIANT_MAX_RADIUS_EARTH,
            )
        }
    }

    @Test
    fun `岩质行星占多数而气巨稀有`() {
        val random = SplitMix64(fnv1a64("planet-radius-share"))
        var rocky = 0
        var giant = 0
        val samples = 4000
        repeat(samples) {
            val radius = PlanetOccurrence.sampleRadiusEarth(random)
            if (radius < PlanetOccurrence.NEPTUNIAN_MIN_RADIUS_EARTH) rocky++
            if (radius >= PlanetOccurrence.GIANT_MIN_RADIUS_EARTH) giant++
        }
        assertTrue("岩质占比 ${rocky.toDouble() / samples} 太低", rocky > samples * 0.70)
        assertTrue("气巨占比 ${giant.toDouble() / samples} 太高，会失去惊喜感", giant < samples * 0.10)
    }

    // ── 类型判定：边界与参数表 §2.5 一致 ──

    @Test
    fun `半径到类型的边界与参数表一致`() {
        assertEquals(PlanetKind.TERRESTRIAL, PlanetOccurrence.kindOfRadiusEarth(0.4))
        assertEquals(PlanetKind.TERRESTRIAL, PlanetOccurrence.kindOfRadiusEarth(1.49))
        assertEquals(PlanetKind.SUPER_EARTH, PlanetOccurrence.kindOfRadiusEarth(1.5))
        assertEquals(PlanetKind.SUPER_EARTH, PlanetOccurrence.kindOfRadiusEarth(2.49))
        assertEquals(PlanetKind.ICE_GIANT, PlanetOccurrence.kindOfRadiusEarth(2.5))
        assertEquals(PlanetKind.ICE_GIANT, PlanetOccurrence.kindOfRadiusEarth(5.99))
        assertEquals(PlanetKind.GAS_GIANT, PlanetOccurrence.kindOfRadiusEarth(6.0))
        assertEquals(PlanetKind.GAS_GIANT, PlanetOccurrence.kindOfRadiusEarth(13.0))
    }

    @Test
    fun `抽出的每个行星半径与它被判出的类型自洽`() {
        // 半径是自己的输入、类型是派生量：两者必须永远对得上（顺序搞反就会对不上）
        val random = SplitMix64(fnv1a64("planet-radius-kind"))
        repeat(1000) {
            val radius = PlanetOccurrence.sampleRadiusEarth(random)
            val kind = PlanetOccurrence.kindOfRadiusEarth(radius)
            val inRange =
                when (kind) {
                    PlanetKind.TERRESTRIAL -> radius < 1.5
                    PlanetKind.SUPER_EARTH -> radius in 1.5..2.5
                    PlanetKind.ICE_GIANT -> radius in 2.5..6.0
                    PlanetKind.GAS_GIANT -> radius >= 6.0
                    // 半径分类**永不**给出矮行星（它是天文学分类，不是尺寸分类）
                    PlanetKind.DWARF_PLANET -> false
                }
            assertTrue("$radius R⊕ 被判成 ${kind.label}，区间对不上", inRange)
        }
    }

    // ── 反照率：由半径档给出，不再单独随机 ──

    @Test
    fun `反照率由半径档决定`() {
        // 单独随机会出现"气巨拿到 0.3 的岩石反照率"这种自相矛盾的组合，所以直接派生
        assertEquals(PlanetModel.ALBEDO_ROCKY, PlanetOccurrence.albedoOfRadiusEarth(1.0), 1e-9)
        assertEquals(PlanetModel.ALBEDO_ROCKY, PlanetOccurrence.albedoOfRadiusEarth(5.99), 1e-9)
        assertEquals(PlanetModel.ALBEDO_GAS_GIANT, PlanetOccurrence.albedoOfRadiusEarth(6.0), 1e-9)
        assertEquals(PlanetModel.ALBEDO_GAS_GIANT, PlanetOccurrence.albedoOfRadiusEarth(13.0), 1e-9)
    }

    // ── 确定性：同一个种子必须给同一串数 ──

    @Test
    fun `同一个种子给出同一串抽样`() {
        val first = SplitMix64(fnv1a64("occurrence-repeat"))
        val second = SplitMix64(fnv1a64("occurrence-repeat"))
        repeat(20) {
            assertEquals(PlanetOccurrence.samplePlanetCount(first), PlanetOccurrence.samplePlanetCount(second))
            assertEquals(PlanetOccurrence.samplePeriodDays(first), PlanetOccurrence.samplePeriodDays(second), 0.0)
            assertEquals(PlanetOccurrence.sampleRadiusEarth(first), PlanetOccurrence.sampleRadiusEarth(second), 0.0)
        }
    }
}
