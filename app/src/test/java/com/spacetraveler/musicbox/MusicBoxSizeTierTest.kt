package com.spacetraveler.musicbox

import com.spacetraveler.musicbox.body.BodySizeTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缩略尺寸档位（1–6 cm，共 11 档）的**纯函数**判据。
 *
 * 需求（负责人 2026-12-08）：缩略天体最大 6 cm，按天文量级分 11 档，
 * 最低 1 cm、每档 +0.5 cm；档位要存进唱片文件（序列化在 `MusicBoxBodyTest` 里断言）。
 *
 * 这里锁住三件事：档位→直径的**唯一公式**、真实天体落在**预期档**、以及
 * "同一颗天体永远是同一档"（种子兜底路径也必须稳定）。
 */
class MusicBoxSizeTierTest {

    @Test
    fun `选中放大后一律 20 厘米 - 与档位无关`() {
        // 需求（负责人 2026-12-08）：档位只管"收起"时的缩略大小；
        // 选中 / 放大 / 播放时，最低档的 1 cm 彗核也要长到 20 cm。
        for (tier in 0 until BodySizeTier.TIER_COUNT) {
            val thumbnail = BodySizeTier.diameterMOf(tier)
            assertEquals(
                "第 $tier 档选中后必须是 20 cm",
                0.200f,
                BodySizeTier.displayDiameterM(focused = true, thumbnailDiameterM = thumbnail),
                1e-6f,
            )
        }
        // 收起时按档位回原值
        assertEquals(0.010f, BodySizeTier.displayDiameterM(focused = false, 0.010f), 1e-6f)
        assertEquals(0.060f, BodySizeTier.displayDiameterM(focused = false, 0.060f), 1e-6f)
    }

    @Test
    fun `收起直径夹在 1 到 6 厘米之间`() {
        // 外来唱片可能写了一个更激进的档位 / 直径：收起时不能画出 0 或 30 cm 的球
        assertEquals(0.010f, BodySizeTier.displayDiameterM(focused = false, 0f), 1e-6f)
        assertEquals(0.060f, BodySizeTier.displayDiameterM(focused = false, 0.30f), 1e-6f)
    }

    @Test
    fun `档位到直径 - 11 档从 1 厘米到 6 厘米`() {
        assertEquals(11, BodySizeTier.TIER_COUNT)
        // 逐档断言：需求给的是等差的 0.5 cm
        val expectedCm = listOf(1.0, 1.5, 2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0, 5.5, 6.0)
        expectedCm.forEachIndexed { tier, centimeters ->
            assertEquals(
                "第 $tier 档直径",
                centimeters / 100.0,
                BodySizeTier.diameterMOf(tier).toDouble(),
                1e-6,
            )
        }
    }

    @Test
    fun `档位越界夹取而不是产生 0 或负数`() {
        assertEquals(BodySizeTier.MIN_DIAMETER_M, BodySizeTier.diameterMOf(-3), 1e-6f)
        assertEquals(BodySizeTier.MAX_DIAMETER_M, BodySizeTier.diameterMOf(99), 1e-6f)
    }

    @Test
    fun `真实天体落档 - 每颗的代表半径落在预期档位`() {
        // 档位表见 BodySizeTier 的类注释：这条用例就是那张表的可执行版本
        val cases = listOf(
            "彗核 0.5 km" to (0.5 to 0),
            "小卫星 5 km" to (5.0 to 1),
            "大彗星 50 km" to (50.0 to 2),
            "谷神星 473 km" to (473.0 to 3),
            "月球 1737 km" to (1_737.4 to 4),
            "地球 6371 km" to (6_371.0 to 5),
            "海王星 24622 km" to (24_622.0 to 6),
            "木星 69911 km" to (69_911.0 to 7),
            "褐矮星 150000 km" to (150_000.0 to 8),
            "红矮星 350000 km" to (350_000.0 to 9),
            "太阳 696000 km" to (696_000.0 to 10),
        )
        cases.forEach { (label, pair) ->
            val (radiusKm, tier) = pair
            assertEquals(label, tier, BodySizeTier.tierFromRadiusKm(radiusKm))
        }
    }

    @Test
    fun `半径越大档位只升不降`() {
        // 定档必须单调：否则"更大的天体反而更小"会在界面上读成 bug
        var previous = -1
        var radius = 0.1
        while (radius < 2_000_000.0) {
            val tier = BodySizeTier.tierFromRadiusKm(radius)
            assertTrue("半径 $radius km 的档位 $tier 低于上一档 $previous", tier >= previous)
            previous = tier
            radius *= 1.37
        }
        assertEquals(BodySizeTier.TIER_COUNT - 1, previous)
    }

    @Test
    fun `半径非法时退回随机分档并标注来源`() {
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { radius ->
            val size = BodySizeTier.estimate(radius, seed = 12345L)
            assertEquals(BodySizeTier.SOURCE_SEED, size.source)
            assertTrue("档位越界：${size.tier}", size.tier in 0 until BodySizeTier.TIER_COUNT)
            assertEquals(BodySizeTier.diameterMOf(size.tier), size.diameterM, 1e-6f)
        }
    }

    @Test
    fun `有半径时来源标注为半径`() {
        val size = BodySizeTier.estimate(6_371.0, seed = 1L)
        assertEquals(BodySizeTier.SOURCE_RADIUS_KM, size.source)
        assertEquals(5, size.tier)
        assertEquals(0.035f, size.diameterM, 1e-6f)
    }

    @Test
    fun `种子分档 - 同种子同档 且覆盖全 11 档`() {
        val first = BodySizeTier.tierFromSeed(0x5EEDL)
        repeat(20) { assertEquals(first, BodySizeTier.tierFromSeed(0x5EEDL)) }
        // 1000 个不同种子必须覆盖每一档（否则"随机分档"其实只用了少数几档）
        val seen = HashSet<Int>()
        repeat(1_000) { index -> seen += BodySizeTier.tierFromSeed(index.toLong() * 2_654_435_761L) }
        assertEquals(BodySizeTier.TIER_COUNT, seen.size)
        assertTrue("出现越界档位：$seen", seen.all { it in 0 until BodySizeTier.TIER_COUNT })
    }

    @Test
    fun `文本派生种子 - 同文本同值 不同文本不同值`() {
        assertEquals(BodySizeTier.seedOf("deadbeefdeadbeef"), BodySizeTier.seedOf("deadbeefdeadbeef"))
        assertTrue(BodySizeTier.seedOf("deadbeefdeadbeef") != BodySizeTier.seedOf("deadbeefdeadbeee"))
    }
}
