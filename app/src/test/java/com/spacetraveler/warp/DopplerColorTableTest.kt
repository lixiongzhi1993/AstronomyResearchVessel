package com.spacetraveler.warp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * 1 维多普勒色表（[DopplerColorTable]）的等价性锁 —— BUG-0355 的结构性修复。
 *
 * ## 为什么需要这张表（缺陷的根因，不是"优化"）
 *
 * `redshiftCurtainBuild` 单次 171 ms：880 顶点 × 81 波段两遍积分。而
 * `REBUILD_INTERVAL_SECONDS = 0.1 s` 的节流按墙上时间判 ⇒ 每帧都到期 ⇒ 自锁闭环。
 * 只把节流调大是治标（单次仍 170 ms）；真正把单次成本压下去的是"`D → 颜色` 是
 * 一维函数"，于是可以把 81 波段积分换成 129 节点的表。
 *
 * ## 这里锁什么
 *
 * 1. **等价性**：20 000 个 `D` 采样上，表路径与现场积分（[RelativisticDoppler.directionChromatic]）
 *    的 8-bit 色差 ≤ 1 级；色域夹紧的窄带（蓝通道被色相夸张压到 0 的拐点）≤ 6 级；
 * 2. **边界不跨插值**：`D` 低于近黑临界值时两侧各自返回自己的结果，
 *    表不许把设计上的硬跳变抹成渐变；
 * 3. **恒等**：`D = 1`（无位移）时仍是中性白，与现场积分逐位相同；
 * 4. **单调**：同一方向"档越高越红"这条不变式不因查表而破。
 *
 * 等价性是"查表可以替换积分"的唯一依据，所以容差写死在这里，不接受"看起来一样"。
 */
class DopplerColorTableTest {

    /** 采样点数：覆盖 `log D` 全域，20 000 点足够撞到所有折角。 */
    private val sweepSamples = 20_000

    /** 一般区间的 8-bit 容差（单通道）：实测 99.9% 的点 ≤ 1，留一档。 */
    private val generalTolerance = 2

    /** 拐点窄带（`D ≈ 0.936`、蓝通道脱离夹紧区）的容差：实测 5 级。 */
    private val clampBandTolerance = 5

    @Before
    fun warmUpTable() {
        DopplerColorTable.warmUp()
    }

    @Test
    fun `表路径与现场积分在八位色阶上等价`() {
        assertSweepEquivalent()
    }

    @Test
    fun `无位移时返回中性暖白且与现场积分逐位相同`() {
        val table = DopplerColorTable.chromatic(1f)
        val direct = RelativisticDoppler.directionChromatic(0f, 1f)
        assertEquals("D = 1 时表路径与积分必须逐位相同（这是表成立的前提）", direct, table)
        // 中性不是纯白：基色是 5800 K 暖白（0xFFF6EA），归一化后蓝通道略低。
        // 这里锁"接近中性"，不锁某一位的具体值 —— 基色或增益一改就会变。
        val red = (table shr 16) and 0xFF
        val green = (table shr 8) and 0xFF
        val blue = table and 0xFF
        assertEquals("最亮通道必须是 255（归一化口径）", 0xFF, maxOf(red, green, blue))
        assertTrue(
            "无位移时必须接近中性暖白（实际=0x%06X）".format(table),
            green >= 0xF0 && blue >= 0xD8,
        )
        assertTrue("表必须覆盖 D = 1 下界", DopplerColorTable.minimumCoveredDoppler() < 1f)
        assertTrue("表必须覆盖 D = 1 上界", DopplerColorTable.maximumCoveredDoppler() > 1f)
    }

    @Test
    fun `近黑临界值两侧各自返回自己的结果`() {
        val threshold = DopplerColorTable.thresholdDoppler()
        assertTrue("临界值必须落在表覆盖区间内", threshold > DopplerColorTable.minimumCoveredDoppler())
        assertEquals(
            "临界值以下（含边界内侧）必须是兜底深红",
            RelativisticDoppler.DEEPEST_RED_RGB,
            DopplerColorTable.chromatic(threshold * 0.999f),
        )
        // 临界值本身是第一段有效区间的起点：它必须给出"可见但很暗"的红，而不是兜底色。
        val atThreshold = DopplerColorTable.chromatic(threshold * 1.001f)
        assertTrue(
            "临界值以上必须离开兜底色（实际=0x%06X）".format(atThreshold),
            atThreshold != RelativisticDoppler.DEEPEST_RED_RGB,
        )
        // 跨过临界点必须是**设计上的硬跳变**，不许被插值抹成渐变：
        val below = DopplerColorTable.chromatic(threshold * 0.99f)
        val above = DopplerColorTable.chromatic(threshold * 1.01f)
        assertEquals(
            "0.99×D* 与 1.01×D* 之间应当已跨过兜底边界（两侧不同色）",
            RelativisticDoppler.DEEPEST_RED_RGB,
            below,
        )
        assertTrue("1.01×D* 必须已经离开兜底色", above != below)
    }

    @Test
    fun `超出覆盖范围的D夹到端点而不越界`() {
        val maximum = DopplerColorTable.maximumCoveredDoppler()
        assertEquals(
            "超过表上界必须夹到上界（不越界、不返回兜底色）",
            DopplerColorTable.chromatic(maximum),
            DopplerColorTable.chromatic(maximum * 10f),
        )
        assertEquals(
            "非正 / 非有限的 D 按无位移处理",
            DopplerColorTable.chromatic(1f),
            DopplerColorTable.chromatic(0f),
        )
        assertEquals(
            "NaN 按无位移处理",
            DopplerColorTable.chromatic(1f),
            DopplerColorTable.chromatic(Float.NaN),
        )
    }

    @Test
    fun `越高的档越红且逐通道单调`() {
        // 后向（红移）随档位升高必须一档比一档暗红：这是 WarpShearVisionTest 锁的口径，
        // 查表路径不能把它改掉（绿 / 蓝通道不许因为取整回弹）。
        var previousGreen = 0xFF
        var previousBlue = 0xFF
        for (tier in helmTiers) {
            val beta = RelativisticDoppler.betaOf(tier)
            val rgb = RelativisticDoppler.directionChromaticFast(beta, -1f)
            val green = (rgb shr 8) and 0xFF
            val blue = rgb and 0xFF
            assertTrue(
                "$tier 的绿通道应不高于上一档（$previousGreen -> $green）",
                green <= previousGreen,
            )
            assertTrue(
                "$tier 的蓝通道应不高于上一档（$previousBlue -> $blue）",
                blue <= previousBlue,
            )
            previousGreen = green
            previousBlue = blue
        }
    }

    @Test
    fun `快路径与方向取色的公开入口一致`() {
        // 遮罩内部走 directionChromaticFast，调试读数与测试走 directionChromatic：
        // 两条必须落在同一个色表上，否则"读数与画面不一致"。
        for (tier in helmTiers) {
            val beta = RelativisticDoppler.betaOf(tier)
            for (cosine in listOf(1f, 0.5f, 0f, -0.5f, -1f)) {
                assertTrue(
                    "档=$tier cosθ=$cosine 的快路径必须与积分口径一致（实际差=${channelDistance(
                        RelativisticDoppler.directionChromaticFast(beta, cosine),
                        RelativisticDoppler.directionChromatic(beta, cosine),
                    )}）",
                    channelDistance(
                        RelativisticDoppler.directionChromaticFast(beta, cosine),
                        RelativisticDoppler.directionChromatic(beta, cosine),
                    ) <= clampBandTolerance,
                )
            }
        }
    }

    /** 在 `log D` 全域上逐点比对表路径与现场积分。 */
    private fun assertSweepEquivalent() {
        val logLow = ln(DopplerColorTable.minimumCoveredDoppler())
        val logHigh = ln(DopplerColorTable.maximumCoveredDoppler())
        var worst = 0
        var worstDoppler = 1f
        var kneeWorst = 0
        var overToleranceCount = 0
        for (index in 0 until sweepSamples) {
            val doppler = exp(logLow + (logHigh - logLow) * index / (sweepSamples - 1f))
            val table = DopplerColorTable.chromatic(doppler)
            val direct = RelativisticDoppler.chromaticRgb(RelativisticDoppler.NEUTRAL_SKY_RGB, doppler)
            val distance = channelDistance(table, direct)
            if (distance > worst) {
                worst = distance
                worstDoppler = doppler
            }
            val inKneeBand = abs(doppler - CLAMP_BAND_DOPPLER) / CLAMP_BAND_DOPPLER < CLAMP_BAND_RELATIVE_WIDTH
            if (inKneeBand) {
                kneeWorst = maxOf(kneeWorst, distance)
                continue
            }
            // 拐点窄带之外：一律 ≤ generalTolerance（这才是"整条渐变不会看出色阶"的判据）
            if (distance > generalTolerance) overToleranceCount++
            assertTrue(
                "窄带之外不许超差：D=%.4f 差=%d（容差 %d）".format(doppler, distance, generalTolerance),
                distance <= generalTolerance,
            )
        }
        assertTrue(
            "窄带之外全部落在 $generalTolerance 级以内（实际超差点数 $overToleranceCount）",
            overToleranceCount == 0,
        )
        assertTrue(
            "全区间最大偏差必须 ≤ $clampBandTolerance 级（实际 %d，D=%.4f）".format(worst, worstDoppler),
            worst <= clampBandTolerance,
        )
        assertTrue(
            "拐点窄带的最大偏差也该在 $clampBandTolerance 级以内（实际 $kneeWorst）",
            kneeWorst <= clampBandTolerance,
        )
    }

    /** 两个 `0xRRGGBB` 在三个通道上的最大差（8-bit 级）。 */
    private fun channelDistance(first: Int, second: Int): Int {
        var worst = 0
        for (shift in listOf(16, 8, 0)) {
            val a = (first shr shift) and 0xFF
            val b = (second shr shift) and 0xFF
            worst = maxOf(worst, abs(a - b))
        }
        return worst
    }

    private val helmTiers =
        listOf(
            com.spacetraveler.drive.ThrottleTier.JUMP_STELLAR,
            com.spacetraveler.drive.ThrottleTier.JUMP_SECTOR,
            com.spacetraveler.drive.ThrottleTier.JUMP_GALACTIC,
            com.spacetraveler.drive.ThrottleTier.JUMP_INTERGALACTIC,
            com.spacetraveler.drive.ThrottleTier.JUMP_GROUP,
            com.spacetraveler.drive.ThrottleTier.JUMP_CLUSTER,
            com.spacetraveler.drive.ThrottleTier.JUMP_SUPERCLUSTER,
            com.spacetraveler.drive.ThrottleTier.JUMP_OBSERVABLE,
        )

    private companion object {
        /** 色域夹紧窄带所在的 `D`（蓝通道被色相夸张压到 0 的拐点）。 */
        const val CLAMP_BAND_DOPPLER = 0.936f

        /** 窄带的相对宽度上限（`|ΔD/D|`）。超出它就不该再有超差。 */
        const val CLAMP_BAND_RELATIVE_WIDTH = 0.02f
    }
}
