// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyGenomeTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 星系基因串的解析 / 规范化 / 生效性自检。
 *
 * 锁的是**契约**，不是美术参数：
 * 1. 一条串只对应一颗星系，写法唯一（往返一致）；
 * 2. 数字 seed 仍然可用，并展开成一条稳定的串（旧命令不断）；
 * 3. 串里写的结构量一定落到配方上（写 3 臂就是 3 臂、写 6.0 kpc 棒就是 6.0）；
 * 4. 非法串必须在解析阶段报错，且消息里能看出该改哪一段。
 */
class GalaxyGenomeTest {

    /** 一条"正常"的串：棒旋、2 主 + 2 次、盘 16 kpc、棒 5.2 kpc。 */
    private val sample = "SBb-A22-P14-R16-B052-D11-T20-W030-K000-X7X9B"

    @Test
    fun `format and parse round trip`() {
        val genomes = listOf(
            sample,
            "Sa-A20-P12-R12-B020-D09-T22-W020-K000-X0A1F",
            "E7-A00-P00-R10-B000-D00-T00-W000-K000-XFFFF",
            "Floc-A40-P18-R14-B014-D11-T12-W035-K000-X1234",
            "S0-A00-P00-R09-B018-D00-T30-W000-K070-X00FF",
            "Irr-A10-P00-R08-B009-D10-T08-W010-K000-XABCD",
            "M-A60-P16-R20-B026-D12-T20-W030-K150-X5678",
        )
        for (text in genomes) {
            val parsed = GalaxyGenome.parse(text)
            assertEquals("同一条串解析后必须原样写回", text, parsed.format())
        }
    }

    @Test
    fun `parse is case insensitive and canonicalizes`() {
        val lower = "sbb-a22-p14-r16-b052-d11-t20-w030-k000-x7x9b"
        val shouted = "  SBB-A22-P14-R16-B052-D11-T20-W030-K000-X7X9B  "
        assertEquals(sample, GalaxyGenome.parse(lower).format())
        assertEquals(sample, GalaxyGenome.parse(shouted).format())
    }

    @Test
    fun `numeric seed expands to a stable genome`() {
        val first = GalaxyGenome.parseSpec("7")
        val second = GalaxyGenome.parseSpec(" 7 ")
        assertEquals("同一个数字 seed 必须展开成同一条串", first, second)
        // 展开出来的串必须自洽：再解析一次得到同一个对象。
        assertEquals(first, GalaxyGenome.parse(first.format()))
        // 不同数字 seed 必须展开出不同的星系身份（噪声位至少要不同）。
        val other = GalaxyGenome.parseSpec("8")
        assertNotEquals(first.format(), other.format())
    }

    @Test
    fun `noise token changes micro detail only`() {
        val a = GalaxyGenome.parse(sample)
        val b = a.copy(noiseToken = 0x1234)
        assertNotEquals("噪声位变了，星点种子必须变", a.noiseSeed(), b.noiseSeed())
        val paramsA = a.toParameters()
        val paramsB = b.toParameters()
        // 结构量必须一模一样：X 段只决定"脏点"，不该改盘半径 / 螺距 / 条数。
        assertEquals(paramsA.diskRadiusKpc, paramsB.diskRadiusKpc, 0.0)
        assertEquals(paramsA.armPitchDegrees, paramsB.armPitchDegrees, 0.0)
        assertEquals(paramsA.armCount, paramsB.armCount)
        assertEquals(paramsA.barHalfLengthKpc, paramsB.barHalfLengthKpc, 0.0)
    }

    @Test
    fun `written values reach the parameters`() {
        val params = GalaxyGenome.parse("SBc-A32-P22-R18-B060-D14-T26-W045-K000-X0001").toParameters()
        assertEquals(3, params.armCount)
        assertEquals(2, params.secondaryArmCount)
        assertEquals(22.0, params.armPitchDegrees, 1e-9)
        assertEquals(18.0, params.diskRadiusKpc, 1e-9)
        assertEquals(6.0, params.barHalfLengthKpc, 1e-9)
        assertEquals(14.0, params.dustArmOffsetDegrees, 1e-9)
        assertEquals(26.0, params.dustTauPerKpc, 1e-9)
        assertEquals(0.45, params.warpAmplitudeKpc, 1e-9)
        assertTrue("写了棒长就必须画得出棒", params.barGain > 0.0)
    }

    @Test
    fun `zero bar removes the bar`() {
        val params = GalaxyGenome.parse("Sb-A20-P13-R14-B000-D10-T20-W020-K000-X0002").toParameters()
        assertEquals(0.0, params.barHalfLengthKpc, 1e-9)
        assertEquals("B000 的星系不能留下棒增益", 0.0, params.barGain, 1e-9)
    }

    @Test
    fun `ellipticity index sets the bulge flattening`() {
        val round = GalaxyGenome.parse("E0-A00-P00-R12-B000-D00-T00-W000-K000-X0003").toParameters()
        val flat = GalaxyGenome.parse("E7-A00-P00-R12-B000-D00-T00-W000-K000-X0003").toParameters()
        assertEquals(1.0, round.bulgeFlattening, 1e-9)
        assertEquals(0.65, flat.bulgeFlattening, 1e-9)
        assertEquals("椭圆不能有旋臂", 0, round.armCount)
    }

    @Test
    fun `ring radius from the genome wins over the random one`() {
        val params = GalaxyGenome.parse("SBb-A22-P14-R16-B052-D11-T20-W030-K120-X0004").toParameters()
        val rings = params.features.filterIsInstance<RingFeature>()
        assertEquals("串里指定了环，就只允许一个环", 1, rings.size)
        assertEquals(12.0, rings.single().radiusKpc, 1e-9)
        assertEquals(GalaxyFeatureSource.GENOME, rings.single().source)
        assertTrue("环必须在盘内", rings.single().radiusKpc < params.diskRadiusKpc)
    }

    @Test
    fun `no ring when K is zero`() {
        val params = GalaxyGenome.parse(sample).toParameters()
        assertTrue(
            "K000 时不应出现基因串指定的环",
            params.features.none { it.source == GalaxyFeatureSource.GENOME },
        )
    }

    @Test
    fun `same genome always builds the same galaxy`() {
        val genome = GalaxyGenome.parse(sample)
        val first = genome.toParameters()
        val second = GalaxyGenome.parse(sample).toParameters()
        assertEquals("同一条串必须逐字段相同", first, second)
        assertEquals(genome.noiseSeed(), GalaxyGenome.parse(sample).noiseSeed())
    }

    @Test
    fun `different genomes build different galaxies`() {
        // 用同一个结构、只改 X 段：64 条串两两不同，星点种子也必须两两不同。
        val seeds = (0 until 64).map { index -> GalaxyGenome.parse(sample).copy(noiseToken = index).noiseSeed() }.toSet()
        assertEquals("64 条不同基因串不应撞出同一片星场", 64, seeds.size)
    }

    @Test
    fun `invalid genomes fail with actionable messages`() {
        // 段数不对
        assertFails("SBb-A22-P14", "10 段")
        // 未知形态
        assertFails("XYZ-A22-P14-R16-B052-D11-T20-W030-K000-X7X9B", "未知形态")
        // 主臂 + 次臂超过 8
        assertFails("SBb-A55-P14-R16-B052-D11-T20-W030-K000-X7X9B", "最多 8 条")
        // 盘半径超出范围
        assertFails("SBb-A22-P14-R40-B052-D11-T20-W030-K000-X7X9B", "盘半径")
        // 棒比盘还长
        assertFails("SBb-A22-P14-R08-B090-D11-T20-W030-K000-X7X9B", "棒半长")
        // 环跑到盘外
        assertFails("SBb-A22-P14-R08-B020-D11-T20-W030-K200-X7X9B", "环半径")
        // X 段不是 4 位 base36
        assertFails("SBb-A22-P14-R16-B052-D11-T20-W030-K000-X12", "base36")
        assertFails("SBb-A22-P14-R16-B052-D11-T20-W030-K000-X7X9BB", "base36")
        // 段前缀错位（把 P 写成 Q）
        assertFails("SBb-A22-Q14-R16-B052-D11-T20-W030-K000-X7X9B", "P")
    }

    /** 断言解析失败且消息里含 [fragment]（断言"看得懂"，不是只断言抛了异常）。 */
    private fun assertFails(text: String, fragment: String) {
        try {
            GalaxyGenome.parse(text)
            fail("这条串应当报错：$text")
        } catch (error: IllegalArgumentException) {
            val message = error.message.orEmpty()
            assertTrue("错误消息里应提到「$fragment」，实际是：$message", message.contains(fragment))
        }
    }

    @Test
    fun `describe mentions the writable values`() {
        val text = GalaxyGenome.parse(sample).describe()
        assertTrue("描述里要有形态：$text", text.contains("SBb"))
        assertTrue("描述里要有臂数：$text", text.contains("2 主 + 2 次臂"))
        assertTrue("描述里要有螺距：$text", text.contains("14°"))
        assertTrue("描述里要有棒长：$text", text.contains("5.2 kpc"))
    }

    /**
     * 椭圆星系没有盘、没有臂、没有尘埃：描述里写"0 主 + 0 次臂 · 螺距 11°"会让人以为
     * 螺距是个可调参数（其实不存在），"盘半径"也会让人去找那不存在的盘。
     */
    @Test
    fun `elliptical description drops the disk only words`() {
        val text = GalaxyGenome.parse("E7-A00-P11-R09-B000-D10-T00-W028-K000-X0007").describe()
        assertTrue("无臂形态不写臂数：$text", !text.contains("次臂"))
        assertTrue("无臂形态不写螺距：$text", !text.contains("螺距"))
        assertTrue("无尘埃不写尘埃偏移：$text", !text.contains("尘埃偏移"))
        assertTrue("椭圆要写无尘埃：$text", text.contains("无尘埃"))
        assertTrue("椭圆用有效半径，不用盘半径：$text", text.contains("有效半径 9 kpc"))
        assertTrue("E7 轴比 0.65：$text", text.contains("轴比 0.65"))
    }

    /**
     * 形态不该等概率：等概率会让椭圆占 1/7，随机星表里"翻十次三次是没臂的球"。
     * 权重表在 `GalaxyGenome.SHAPE_WEIGHTS`，这里只锁"改动后仍落在观测量级"，
     * 不锁具体数字 —— 否则调权重就得改测试。
     */
    @Test
    fun `seed expansion draws spirals far more often than ellipticals`() {
        val seeds = 1L..4000L
        val genomes = seeds.map { GalaxyGenome.fromSeed(it).morphology }
        val spiralTokens = setOf("Sa", "Sb", "Sc", "Sd", "SBa", "SBb", "SBc", "Floc", "M")
        val spiralShare = genomes.count { it in spiralTokens }.toDouble() / genomes.size
        val ellipticalShare = genomes.count { it.startsWith("E") }.toDouble() / genomes.size
        assertTrue("旋涡应占多数（55%–80%），实际 ${(spiralShare * 100).toInt()}%", spiralShare in 0.55..0.80)
        assertTrue("椭圆应在 8%–25%，实际 ${(ellipticalShare * 100).toInt()}%", ellipticalShare in 0.08..0.25)
    }
}
