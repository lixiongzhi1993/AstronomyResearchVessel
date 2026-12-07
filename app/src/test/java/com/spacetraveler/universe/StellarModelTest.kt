package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.SplitMix64
import com.spacetraveler.universe.StarClass
import com.spacetraveler.universe.StellarModel
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恒星质量链的单测（`celestial-generation-params.md` §1 与 §5 的 T1–T8）。
 *
 * 这一层的每个数都能用一条公式复算，所以断言**直接钉数值区间**，不用"看起来差不多"。
 * 钉死的好处：谁改了系数、指数、分段点，测试立刻失败，而不是等到画面上
 * "这片星云怎么全黄了"才发现。
 */
class StellarModelTest {

    /** 期望值允许的相对误差。公式本身没有积分/迭代，1e-3 只用来吸收手算的舍入。 */
    private val tolerance = 1e-3

    // ── T1：定标点 ──

    @Test
    fun `太阳质量的光度是 1`() {
        assertEquals(1.0, StellarModel.luminositySolar(1.0), tolerance)
    }

    @Test
    fun `太阳质量的半径是 1`() {
        assertEquals(1.0, StellarModel.radiusSolar(1.0), tolerance)
    }

    // ── T3：Stefan–Boltzmann 反解必须还原 5772 K ──

    @Test
    fun `太阳质量的温度是 5772 K`() {
        assertEquals(5772.0, StellarModel.temperatureKOf(1.0), 1.0)
    }

    // ── T2：0.43 处的跳变必须存在且受控 ──

    @Test
    fun `光度在 0_43 处的跳变存在且不超过 1_7 倍`() {
        // 这条不是"记录现状"，而是**防止有人顺手把两段接成连续**：
        // 连续化会把整段红矮星抬亮约 2 倍，0.35 M☉ 从 M 型变 K 型（见 params §1.2）。
        val below = StellarModel.luminositySolar(0.4299)
        val above = StellarModel.luminositySolar(0.4301)
        val ratio = above / below
        assertTrue("跳变比 $ratio 太小，说明两段被接成连续了", ratio >= 1.5)
        assertTrue("跳变比 $ratio 太大，说明系数被改坏了", ratio <= 1.7)
    }

    // ── T4：单调 ──

    @Test
    fun `温度随质量单调递增`() {
        var previous = 0.0
        // 对数均匀取 100 个点：低质量段的变化最剧烈，线性取点会漏掉它
        repeat(100) { index ->
            val mass =
                StellarModel.MIN_MASS_SOLAR *
                    Math.pow(StellarModel.MAX_MASS_SOLAR / StellarModel.MIN_MASS_SOLAR, index / 99.0)
            val kelvin = StellarModel.temperatureKOf(mass)
            assertTrue("m=$mass 处温度 $kelvin 没有高于上一个点 $previous", kelvin > previous)
            previous = kelvin
        }
    }

    // ── T5：最低质量端落在真实 M 型范围 ──

    @Test
    fun `最低质量端温度落在 2400 到 2700 K`() {
        val kelvin = StellarModel.temperatureKOf(StellarModel.MIN_MASS_SOLAR)
        assertTrue("m=0.08 算出 $kelvin K，真实 M8 约 2500 K", kelvin in 2400.0..2700.0)
    }

    @Test
    fun `最高质量端温度落在 O 型范围`() {
        val kelvin = StellarModel.temperatureKOf(StellarModel.MAX_MASS_SOLAR)
        assertTrue("m=40 算出 $kelvin K，应在 30000 K 以上", kelvin > 30_000.0)
    }

    // ── 参数表里的核验点（params §1.7）──

    @Test
    fun `参数表的核验点能复算`() {
        // 每行是 (质量 M☉, 期望光度, 期望半径, 期望温度 K)
        val expected =
            listOf(
                doubleArrayOf(0.25, 9.49e-3, 0.330, 3136.0),
                doubleArrayOf(0.35, 2.06e-2, 0.432, 3327.0),
                doubleArrayOf(1.50, 4.14, 1.383, 6999.0),
                doubleArrayOf(3.00, 46.8, 2.408, 9731.0),
            )
        expected.forEach { (mass, luminosity, radius, kelvin) ->
            assertEquals("m=$mass 的光度", luminosity, StellarModel.luminositySolar(mass), luminosity * 0.01)
            assertEquals("m=$mass 的半径", radius, StellarModel.radiusSolar(mass), radius * 0.01)
            assertEquals("m=$mass 的温度", kelvin, StellarModel.temperatureKOf(mass), kelvin * 0.01)
        }
    }

    // ── T6：光谱型标签只由温度决定 ──

    @Test
    fun `光谱型阈值与参数表一致`() {
        val cases =
            listOf(
                30_000.0 to StarClass.O,
                28_000.0 to StarClass.O,
                27_999.0 to StarClass.B,
                12_000.0 to StarClass.B,
                9_000.0 to StarClass.A,
                6_500.0 to StarClass.F,
                5_772.0 to StarClass.G,
                5_000.0 to StarClass.G,
                4_000.0 to StarClass.K,
                3_200.0 to StarClass.M,
                2_500.0 to StarClass.M,
            )
        cases.forEach { (kelvin, expected) ->
            assertEquals("$kelvin K 的类型判错", expected, StellarModel.spectralClassOfTemperatureK(kelvin))
        }
    }

    @Test
    fun `0_43 太阳质量落在 K 型`() {
        // 跳变点两侧一个是 M 一个是 K —— 这正是"跳变落在 K/M 边界"的落点
        assertEquals(StarClass.M, StellarModel.spectralClassOfTemperatureK(StellarModel.temperatureKOf(0.4299)))
        assertEquals(StarClass.K, StellarModel.spectralClassOfTemperatureK(StellarModel.temperatureKOf(0.4301)))
    }

    // ── T7 / T8：抽样分布（区间断言，不要求覆盖全部 7 型）──

    @Test
    fun `按初始质量函数抽出的 M 型占比在 50 到 70 之间`() {
        // 连续抽样下 500 个系统可能抽不到 O 型，所以旧测试"覆盖全部 7 型"必须作废
        val counts = spectralCounts(sampleCount = 2000)
        val total = counts.values.sum().toDouble()
        val mShare = counts.getValue(StarClass.M) / total
        assertTrue("M 型占比 $mShare 偏低：抽样的幂指数被改坏了", mShare >= 0.50)
        assertTrue("M 型占比 $mShare 偏高：低质量段的 α 调得太陡了", mShare <= 0.70)
    }

    @Test
    fun `O 型占比低于百分之一`() {
        val counts = spectralCounts(sampleCount = 2000)
        val total = counts.values.sum().toDouble()
        val oShare = counts.getValue(StarClass.O) / total
        assertTrue("O 型占比 $oShare 太高，宇宙会显得过亮", oShare <= 0.01)
    }

    @Test
    fun `抽出的质量都在上下限之内`() {
        val random = SplitMix64(fnv1a64("stellar-bounds"))
        repeat(1000) {
            val mass = StellarModel.sampleMassSolar(random)
            assertTrue(
                "质量 $mass 越界",
                mass >= StellarModel.MIN_MASS_SOLAR && mass <= StellarModel.MAX_MASS_SOLAR,
            )
        }
    }

    // ── 边界：非法入参返回 0，而不是抛异常 ──

    @Test
    fun `非法入参返回零`() {
        assertEquals(0.0, StellarModel.luminositySolar(0.0), 0.0)
        assertEquals(0.0, StellarModel.luminositySolar(-1.0), 0.0)
        assertEquals(0.0, StellarModel.radiusSolar(0.0), 0.0)
        assertEquals(0.0, StellarModel.effectiveTemperatureK(0.0, 1.0), 0.0)
        assertEquals(0.0, StellarModel.effectiveTemperatureK(1.0, 0.0), 0.0)
    }

    /**
     * 抽 [sampleCount] 颗星，按光谱型计数。
     *
     * @param sampleCount 抽样次数
     * @return 光谱型 → 数量（每个枚举都有键，没抽到的是 0）
     */
    private fun spectralCounts(sampleCount: Int): Map<StarClass, Double> {
        val random = SplitMix64(fnv1a64("stellar-spectral"))
        val counts = StarClass.entries.associateWith { 0 }.toMutableMap()
        repeat(sampleCount) {
            val star = StellarModel.spectralClassOfTemperatureK(
                StellarModel.temperatureKOf(StellarModel.sampleMassSolar(random)),
            )
            counts[star] = counts.getValue(star) + 1
        }
        return counts.mapValues { it.value.toDouble() }
    }

    @Test
    fun `温度截断不会被顶到`() {
        // 参数表 §1.4 说得很清楚：截断只是保险，正常范围不该碰到它。
        // 一旦这条失败，说明模型已经偏了，应该改模型而不是调边界。
        val random = SplitMix64(fnv1a64("stellar-clamp"))
        repeat(500) {
            val kelvin = StellarModel.temperatureKOf(StellarModel.sampleMassSolar(random))
            assertTrue(
                "温度 $kelvin K 顶到截断边界，模型已经偏了",
                abs(kelvin - StellarModel.MIN_TEMPERATURE_K) > 1e-6 &&
                    abs(kelvin - StellarModel.MAX_TEMPERATURE_K) > 1e-6,
            )
        }
    }
}
