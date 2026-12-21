package com.spacetraveler.navigation

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import com.spacetraveler.drive.ThrottleLever

/**
 * 星尘长度阶梯表的单测。
 *
 * ## 这一层守的契约
 *
 * 负责人 2026-11-05 的长度需求逐条对应一条断言：
 *
 * | 需求原话 | 断言 |
 * | --- | --- |
 * | 低速档星尘轨迹最大长度缩短为当前的 1/3 | [亚光速档最长拖尾是旧上限的三分之一] |
 * | 分为 5 档长度，最低档只有 1 个星点、无尾拖 | [一档只有星点且不是退化三角形]、[五档等距] |
 * | 速度档每增加一档，星尘长度都增加一阶 | [每升一档长度增加一阶] |
 * | 速度越快，高长度出现概率越高、低长度越低 | [概率随运动量单调] |
 * | 长度随机分布（同一时刻长短混排） | [分位分配的比例等于目标概率]、[分布不退化成一档] |
 *
 * 这一层是纯函数，不碰渲染、不碰平台，所以这里锁住的就是"长度分级"本身的正确性。
 */
class StarDustLengthTableTest {

    /** 前六个档位（阶梯对照用：亚光速 → 星系内跃迁）。 */
    private val jumpTiers =
        listOf(
            ThrottleTier.SUBLIGHT,
            ThrottleTier.SUPERCRUISE,
            ThrottleTier.JUMP_STELLAR,
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_GALACTIC,
        )

    @Test
    fun `亚光速档最长拖尾是旧上限的三分之一`() {
        // 旧上限 MAX_STREAK_LENGTH_M = 0.9 m（负责人说的"当前最大值"）。
        assertEquals(0.90f, 0.30f * 3f, 1e-6f)
        assertEquals(
            "亚光速档 5 档必须等于 0.30 m",
            0.30f,
            StarDustLengthTable.maxLengthMeters(ThrottleTier.SUBLIGHT),
            1e-6f,
        )
    }

    @Test
    fun `五档等距`() {
        // 需求只钉住两端（0 与 10 个单位），中间 5 档等距是允许的简化。
        // 1 档是"星点"特例（真 0 长度会被网格层当退化三角形丢掉），所以等距从 2 档起算。
        val lengths = (1..StarDustLengthTable.LEVEL_COUNT)
            .map { StarDustLengthTable.lengthMeters(ThrottleTier.SUBLIGHT, it) }
        assertEquals("5 档必须严格递增", lengths.sorted(), lengths)
        val step = lengths[2] - lengths[1]
        for (index in 2 until lengths.size) {
            assertEquals(
                "2 档起相邻两档必须等距（第 ${index + 1} 档差 ${lengths[index] - lengths[index - 1]}）",
                step,
                lengths[index] - lengths[index - 1],
                1e-5f,
            )
        }
        assertEquals("每档步长必须是 2.5 个单位 = 0.075 m", 0.075f, step, 1e-6f)
    }

    @Test
    fun `一档只有星点且不是退化三角形`() {
        // 需求："最低档只有 1 个星点，无尾拖长度为 0"。
        // 真 0 长度会被网格层当退化三角形丢掉（整颗消失），所以取一个"像素级"的极小值。
        val dot = StarDustLengthTable.lengthMeters(ThrottleTier.SUBLIGHT, 1)
        assertEquals("亚光速 1 档必须是星点长度", StarDustLengthTable.STAR_DOT_LENGTH_M, dot, 0f)
        assertTrue("星点长度必须 > 0（否则被当退化三角形丢掉）", dot > 0f)
        assertTrue("星点长度必须远小于 2 档（否则读不出'只有星点'）", dot * 4f < StarDustLengthTable.lengthMeters(ThrottleTier.SUBLIGHT, 2))
    }

    @Test
    fun `每升一档长度增加一阶`() {
        // 需求原话："速度档每增加一档，星尘长度都增加一阶"。一阶 = 10 个单位 = 0.30 m。
        var previousMax = StarDustLengthTable.maxLengthMeters(jumpTiers.first())
        jumpTiers.drop(1).forEach { tier ->
            val max = StarDustLengthTable.maxLengthMeters(tier)
            assertEquals(
                "从上一档到 ${tier.titleZh} 的最长拖尾必须 +0.30 m",
                0.30f,
                max - previousMax,
                1e-5f,
            )
            previousMax = max
        }
        assertEquals("星系团跃迁档最长拖尾 1.50 m", 1.50f, previousMax, 1e-5f)
    }

    @Test
    fun `概率和为一且每档都有机会`() {
        for (motion in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val weights = StarDustLengthTable.levelWeights(motion)
            assertEquals("motion=$motion 的概率和必须为 1", 1f, weights.sum(), 1e-5f)
            weights.forEach { weight ->
                assertTrue("motion=$motion 下不允许出现概率为 0 的档（否则没有混排感）", weight > 0f)
            }
        }
    }

    @Test
    fun `概率随运动量单调`() {
        // 需求："速度越快，高长度出现概率越高，低长度出现概率越低"。
        var previousShort = 1f
        var previousLong = 0f
        var motion = 0f
        while (motion <= 1f) {
            val weights = StarDustLengthTable.levelWeights(motion)
            val short = weights[0]
            val long = weights[StarDustLengthTable.LEVEL_COUNT - 1]
            assertTrue("1 档概率必须随速度单调下降（motion=$motion 时 $short > $previousShort）", short <= previousShort + 1e-6f)
            assertTrue("5 档概率必须随速度单调上升（motion=$motion 时 $long < $previousLong）", long >= previousLong - 1e-6f)
            previousShort = short
            previousLong = long
            motion += 0.1f
        }
        assertTrue("低速时必须以 1 档为主", StarDustLengthTable.levelWeights(0f)[0] > 0.4f)
        assertTrue("高速时必须以 5 档为主", StarDustLengthTable.levelWeights(1f)[StarDustLengthTable.LEVEL_COUNT - 1] > 0.4f)
    }

    @Test
    fun `分布不退化成一档`() {
        // "随机分布"：中速时五个档位都必须有可观的份额，否则读起来是"统一长度"。
        val weights = StarDustLengthTable.levelWeights(0.5f)
        weights.forEach { weight ->
            assertTrue("中速时每档都应至少占 3%，实际 $weight", weight > 0.03f)
        }
    }

    @Test
    fun `分位分配的比例等于目标概率`() {
        // 分层抽样：把 [0,1) 均分成 1000 份，落进各档的比例必须逼近目标概率。
        val motion = 0.6f
        val cumulative = StarDustLengthTable.cumulativeWeights(motion)
        val weights = StarDustLengthTable.levelWeights(motion)
        val samples = 1000
        val counts = IntArray(StarDustLengthTable.LEVEL_COUNT)
        repeat(samples) { index ->
            val quantile = (index + 0.5f) / samples
            counts[StarDustLengthTable.levelOfQuantile(quantile, cumulative) - 1]++
        }
        counts.forEachIndexed { index, count ->
            assertEquals(
                "第 ${index + 1} 档的比例必须等于目标概率",
                weights[index],
                count.toFloat() / samples,
                0.01f,
            )
        }
    }

    @Test
    fun `档内速度比例在对数映射下走满 0 到 1`() {
        // 超巡：下限 0.001c、上限 200.1c。对数映射让"杆推一半 = 比例一半"，
        // 与 `ThrottleLever` 的手感一致。
        val tier = ThrottleTier.SUPERCRUISE
        val band = tier.speedBandKmPerSecond()
        assertEquals("下限处比例必须是 0", 0f, StarDustLengthTable.speedFraction(tier, band.min.toFloat()), 1e-5f)
        assertEquals("上限处比例必须是 1", 1f, StarDustLengthTable.speedFraction(tier, band.max.toFloat()), 1e-5f)
        val mid = (band.min * kotlin.math.sqrt(band.max / band.min)).toFloat()
        assertEquals("几何中点处比例必须是 0.5", 0.5f, StarDustLengthTable.speedFraction(tier, mid), 1e-4f)
    }

    @Test
    fun `亚光速按线性归一`() {
        // 亚光速下限是 0（对数发散），改用线性：200 km/s 满档、100 km/s 一半。
        val tier = ThrottleTier.SUBLIGHT
        assertEquals(0f, StarDustLengthTable.speedFraction(tier, 0f), 0f)
        assertEquals(0.5f, StarDustLengthTable.speedFraction(tier, 100f), 1e-5f)
        assertEquals(1f, StarDustLengthTable.speedFraction(tier, 200f), 1e-5f)
        assertEquals("超出上限要夹紧", 1f, StarDustLengthTable.speedFraction(tier, 5000f), 1e-5f)
    }

    @Test
    fun `越界与非法输入不抛异常`() {
        // 渲染热路径上不能抛：非法输入一律降级成"最短"。
        assertEquals(StarDustLengthTable.STAR_DOT_LENGTH_M, StarDustLengthTable.lengthMeters(ThrottleTier.SUBLIGHT, 0), 0f)
        assertEquals(
            StarDustLengthTable.maxLengthMeters(ThrottleTier.SUBLIGHT),
            StarDustLengthTable.lengthMeters(ThrottleTier.SUBLIGHT, 99),
            0f,
        )
        assertEquals(0f, StarDustLengthTable.speedFraction(ThrottleTier.SUBLIGHT, Float.NaN), 0f)
        assertEquals(0f, StarDustLengthTable.speedFraction(ThrottleTier.SUBLIGHT, -10f), 0f)
        assertTrue(abs(StarDustLengthTable.levelWeights(Float.NaN).sum() - 1f) < 1e-5f)
    }
}
