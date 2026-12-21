package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 相对论多普勒（2026-12-06 需求 3a 重做）的纯函数锁。
 *
 * 这一组锁的不是"颜色好不好看"，而是**四个可断言的物理 / 定标事实**：
 *
 * 1. **定标**：最低跃迁档 `β = 0.12`、顶档 `β = 0.9999`、巡航 `β = 0`；
 * 2. **公式**：`D = 1/(γ(1−β cosθ))`，前后向之积恒为 1，`β → 1` 时蓝移锥收窄到 9.6°；
 * 3. **颜色**：静止时恒等、前向偏蓝、后向偏红、极端红移退回深红而不是纯黑；
 * 4. **亮度**：`D⁴` 增亮、人眼适应按指数逼近、窗外补光单调。
 */
class RelativisticDopplerTest {

    private val jumpTiers =
        listOf(
            ThrottleTier.JUMP_STELLAR,
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_GALACTIC,
            ThrottleTier.JUMP_INTERGALACTIC,
            ThrottleTier.JUMP_GROUP,
            ThrottleTier.JUMP_CLUSTER,
            ThrottleTier.JUMP_SUPERCLUSTER,
            ThrottleTier.JUMP_OBSERVABLE,
        )

    @Test
    fun `最低跃迁档是十二个百分点 顶档是九十九点九九`() {
        assertEquals(
            "需求：跃迁速度最低红移值 v/c = 12.00%",
            RelativisticDoppler.BETA_LOWEST_WARP,
            RelativisticDoppler.betaOf(ThrottleTier.JUMP_STELLAR),
            2e-4f,
        )
        assertEquals(
            "需求：上限为 v/c = 99.99%",
            RelativisticDoppler.BETA_TOP_WARP,
            RelativisticDoppler.betaOf(ThrottleTier.JUMP_OBSERVABLE),
            2e-4f,
        )
    }

    @Test
    fun `巡航与超巡没有红移`() {
        assertEquals("亚光速无红移", 0f, RelativisticDoppler.betaOf(ThrottleTier.SUBLIGHT), 1e-6f)
        assertEquals("行星系超巡无红移", 0f, RelativisticDoppler.betaOf(ThrottleTier.SUPERCRUISE), 1e-6f)
        assertEquals(
            "β = 0 时任何方向都不位移",
            1f,
            RelativisticDoppler.dopplerFactor(0f, 1f),
            1e-6f,
        )
    }

    @Test
    fun `跃迁档之间 β 严格递增且不超过一`() {
        var previous = -1f
        jumpTiers.forEach { tier ->
            val beta = RelativisticDoppler.betaOf(tier)
            assertTrue("${tier.titleZh} 的 β 必须大于上一档（${previous} → ${beta}）", beta > previous)
            assertTrue("${tier.titleZh} 的 β 必须小于 1（${beta}）", beta < 1f)
            previous = beta
        }
    }

    @Test
    fun `前后向多普勒因子之积恒为一`() {
        jumpTiers.forEach { tier ->
            val beta = RelativisticDoppler.betaOf(tier)
            val front = RelativisticDoppler.dopplerFactor(beta, 1f)
            val rear = RelativisticDoppler.dopplerFactor(beta, -1f)
            assertEquals(
                "${tier.titleZh}：D前 × D后 必须 = 1（${front} × ${rear}）",
                1f,
                front * rear,
                1e-3f,
            )
            assertTrue("${tier.titleZh}：前向必须蓝移", front > 1f)
            assertTrue("${tier.titleZh}：后向必须红移", rear < 1f)
        }
    }

    @Test
    fun `横向多普勒因子是一比 γ`() {
        val beta = RelativisticDoppler.betaOf(ThrottleTier.JUMP_OBSERVABLE)
        assertEquals(
            "cosθ = 0 时 D = 1/γ",
            1f / RelativisticDoppler.gamma(beta),
            RelativisticDoppler.dopplerFactor(beta, 0f),
            1e-3f,
        )
    }

    @Test
    fun `顶档的蓝移锥只有九点六度`() {
        val cone = RelativisticDoppler.blueshiftConeHalfAngleDegrees(0.9999f)
        assertEquals("β = 0.9999 时蓝移锥半角 9.61°", 9.61f, cone, 0.15f)
        assertTrue(
            "β 越大蓝移锥越窄",
            RelativisticDoppler.blueshiftConeHalfAngleDegrees(0.9999f) <
                RelativisticDoppler.blueshiftConeHalfAngleDegrees(0.12f),
        )
        assertEquals(
            "β = 0 时处处无位移（半角 180°）",
            180f,
            RelativisticDoppler.blueshiftConeHalfAngleDegrees(0f),
            0.01f,
        )
    }

    @Test
    fun `静止时颜色近似恒等`() {
        val neutral = RelativisticDoppler.NEUTRAL_SKY_RGB
        val shifted = RelativisticDoppler.shiftRgb(neutral, 1f)
        val expectedRed = (neutral shr 16) and 0xFF
        val red = (shifted shr 16) and 0xFF
        val green = (shifted shr 8) and 0xFF
        val blue = shifted and 0xFF
        assertEquals("D = 1 的红通道必须近似原值", expectedRed.toFloat(), red.toFloat(), 12f)
        assertEquals("D = 1 的绿通道必须近似原值", ((neutral shr 8) and 0xFF).toFloat(), green.toFloat(), 12f)
        assertEquals("D = 1 的蓝通道必须近似原值", (neutral and 0xFF).toFloat(), blue.toFloat(), 12f)

        val chromatic = RelativisticDoppler.chromaticRgb(neutral, 1f)
        assertTrue(
            "色相版在 D = 1 时也必须近似中性（实际=#%06X）".format(chromatic),
            abs(((chromatic shr 16) and 0xFF) - ((chromatic shr 8) and 0xFF)) <= 40,
        )
    }

    @Test
    fun `前向偏蓝 后向偏红`() {
        val top = ThrottleTier.JUMP_OBSERVABLE
        val front = RelativisticDoppler.frontChromatic(top)
        val rear = RelativisticDoppler.rearChromatic(top)
        val frontRed = (front shr 16) and 0xFF
        val frontBlue = front and 0xFF
        val rearRed = (rear shr 16) and 0xFF
        val rearBlue = rear and 0xFF
        assertTrue("顶档前向必须蓝多于红（实际 R=$frontRed B=$frontBlue）", frontBlue > frontRed)
        assertTrue("顶档后向必须红多于蓝（实际 R=$rearRed B=$rearBlue）", rearRed > rearBlue)
    }

    @Test
    fun `蓝分量随朝向从船头转向船尾单调下降`() {
        val beta = RelativisticDoppler.betaOf(ThrottleTier.JUMP_STELLAR)
        var previousBlue = 256
        for (step in 0..8) {
            val cosine = 1f - step / 4f
            val rgb = RelativisticDoppler.directionChromatic(beta, cosine)
            val blue = rgb and 0xFF
            assertTrue(
                "cosθ=$cosine 的蓝分量不许回弹（${previousBlue} → ${blue}）",
                blue <= previousBlue,
            )
            previousBlue = blue
        }
    }

    @Test
    fun `极端红移退回深红而不是纯黑`() {
        val beta = RelativisticDoppler.betaOf(ThrottleTier.JUMP_OBSERVABLE)
        val rearDoppler = RelativisticDoppler.dopplerFactor(beta, -1f)
        assertTrue("顶档后向 D 必须远小于 1（实际=$rearDoppler）", rearDoppler < 0.02f)
        assertEquals(
            "可见光已几乎为零 ⇒ 加法层用饱和深红兜底",
            RelativisticDoppler.DEEPEST_RED_RGB,
            RelativisticDoppler.chromaticRgb(RelativisticDoppler.NEUTRAL_SKY_RGB, 0.0071f),
        )
    }

    @Test
    fun `红移把可见光压暗 蓝移靠 D 的四次方补回来`() {
        val neutral = RelativisticDoppler.NEUTRAL_SKY_RGB
        val rest = luminance(RelativisticDoppler.shiftRgb(neutral, 1f))
        val redShifted = luminance(RelativisticDoppler.shiftRgb(neutral, 0.11f))
        assertTrue("红移必须明显变暗（静止=$rest 红移=$redShifted）", redShifted < rest * 0.5f)

        // 蓝移的**可见光**分量也变小（能量被推进 UV），真实观感靠 D⁴ 增亮补回 ——
        // 这正是 Relativity Park 要配人眼适应的原因，所以这里锁的是"两条一起成立"。
        val blueShifted = luminance(RelativisticDoppler.shiftRgb(neutral, 2.25f))
        assertTrue("蓝移的可见光分量会变小（实际=$blueShifted）", blueShifted < rest)
        val beamed = blueShifted * RelativisticDoppler.beamingGain(2.25f, ceiling = 1e9f)
        assertTrue("D⁴ 增亮必须把它补回静止以上（实际=$beamed）", beamed > rest)
    }

    @Test
    fun `探照灯增亮是 D 的四次方`() {
        assertEquals("D = 2 ⇒ 16 倍", 16f, RelativisticDoppler.beamingGain(2f, ceiling = 1e9f), 1e-3f)
        assertEquals("D = 1 ⇒ 1 倍", 1f, RelativisticDoppler.beamingGain(1f), 1e-6f)
        assertEquals("必须有上限，否则加法层烧成白板", 8f, RelativisticDoppler.beamingGain(141f), 1e-6f)
    }

    @Test
    fun `人眼适应按指数追且不会过冲`() {
        var gain = 1f
        var frames = 0
        while (frames < 300 && abs(gain - 4f) > 1e-2f) {
            gain = RelativisticDoppler.adaptationStep(gain, 4f, 1f / 60f)
            assertTrue("适应增益不许超过目标（$gain）", gain <= 4f + 1e-4f)
            frames++
        }
        assertTrue("0.3 s 时间常数下 2 s 内必须基本到位（用了 $frames 帧）", frames < 120)
        assertEquals(
            "非正的时间步长原样返回",
            gain,
            RelativisticDoppler.adaptationStep(gain, 9f, 0f),
            1e-6f,
        )
    }

    @Test
    fun `窗外补光单调且低档几乎不补`() {
        assertEquals("静止不补", 1f, RelativisticDoppler.exteriorLightGain(0f), 1e-6f)
        assertEquals(
            "顶档补到上限",
            RelativisticDoppler.EXTERIOR_LIGHT_BOOST_MAX,
            RelativisticDoppler.exteriorLightGain(1f),
            1e-6f,
        )
        assertTrue(
            "最低跃迁档几乎不补（实际=${RelativisticDoppler.exteriorLightGain(0.12f)}）",
            RelativisticDoppler.exteriorLightGain(0.12f) < 1.02f,
        )
        var previous = 0f
        for (step in 0..10) {
            val gain = RelativisticDoppler.exteriorLightGain(step / 10f)
            assertTrue("补光必须单调不减（$previous → $gain）", gain >= previous)
            previous = gain
        }
    }

    @Test
    fun `遮罩的生效范围从最低跃迁档开始`() {
        assertTrue(
            "最低跃迁档必须上色（需求：12% 红移）",
            WarpRedshiftCurtain.isActive(ThrottleTier.JUMP_STELLAR, inTransit = true, approachPhase = ApproachPhase.CRUISE),
        )
        assertTrue(
            "亚光速不上色",
            !WarpRedshiftCurtain.isActive(ThrottleTier.SUBLIGHT, inTransit = true, approachPhase = ApproachPhase.CRUISE),
        )
        assertTrue(
            "不在跃迁途中不上色",
            !WarpRedshiftCurtain.isActive(ThrottleTier.JUMP_GROUP, inTransit = false, approachPhase = ApproachPhase.CRUISE),
        )
        assertTrue(
            "表演段要天球与天体，必须退出",
            !WarpRedshiftCurtain.isActive(
                ThrottleTier.JUMP_GROUP,
                inTransit = true,
                approachPhase = ApproachPhase.PERFORMANCE,
            ),
        )
    }

    @Test
    fun `遮罩外观带着 β 一起过渡`() {
        val low = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_STELLAR)
        val high = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_OBSERVABLE)
        assertEquals("首档外观的 β", RelativisticDoppler.BETA_LOWEST_WARP, low.beta, 2e-4f)
        assertEquals("顶档外观的 β", RelativisticDoppler.BETA_TOP_WARP, high.beta, 2e-4f)
        val oneFrame = WarpRedshiftCurtain.approachTuning(low, high, 1f / 60f)
        assertNotEquals("一帧不许把 β 走完", high.beta, oneFrame.beta)
        assertTrue("β 必须朝顶档推进", oneFrame.beta > low.beta)
    }

    /** 8 位色的亮度（用 ITU-R BT.601 权重，与"看起来多亮"一致）。 */
    private fun luminance(rgb: Int): Float {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF
        return (0.299f * red + 0.587f * green + 0.114f * blue) / 255f
    }
}
