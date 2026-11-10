package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 光球着色（临边昏暗 / 米粒 / 黑子）的回归锁。
 *
 * 这些断言都是**形状**而不是像素：截图拿不到空间层（KB C20），
 * 所以能不能看出"球感"只能靠曲线本身来卡。
 */
class StarPhotosphereTest {

    private val appearance =
        StarAppearance(baseColor = LinearRgb(1f, 1f, 1f), seed = 12345L)

    @Test
    fun `圆面中心最亮、边缘降到三成`() {
        // 中心（μ=1）满亮度
        assertEquals(1f, StarPhotosphere.limbDarkening(1f), 1e-4f)
        // 边缘（μ=0）：1 − u₁ − u₂ = 1 − 0.55 − 0.15 = 0.30
        assertEquals(
            1f - StarPhotosphere.LIMB_LINEAR - StarPhotosphere.LIMB_QUADRATIC,
            StarPhotosphere.limbDarkening(0f),
            1e-4f,
        )
    }

    @Test
    fun `临边昏暗随 μ 单调不减`() {
        var previous = -1f
        for (step in 0..50) {
            val mu = step / 50f
            val value = StarPhotosphere.limbDarkening(mu)
            assertTrue("μ=$mu 处亮度出现了回落（$previous -> $value）", value >= previous - 1e-6f)
            previous = value
        }
    }

    @Test
    fun `μ 越界时按 0 与 1 处理`() {
        assertEquals(StarPhotosphere.limbDarkening(0f), StarPhotosphere.limbDarkening(-3f), 1e-6f)
        assertEquals(StarPhotosphere.limbDarkening(1f), StarPhotosphere.limbDarkening(9f), 1e-6f)
    }

    @Test
    fun `正对观察者的点比侧面的点亮`() {
        val toward = DoubleVec3(0.0, 0.0, 1.0)
        // 与观察方向成 70°：仍在可见半球内，但临边昏暗明显
        val sideways = DoubleVec3(0.9397, 0.0, 0.342)
        val center = StarPhotosphere.photosphereColorAt(toward, toward, appearance)
        val limb = StarPhotosphere.photosphereColorAt(sideways, toward, appearance)
        assertTrue("边缘亮度 ${limb.red} 不应高于中心 ${center.red}", limb.red < center.red)
    }

    @Test
    fun `同一种子给出同一个表面`() {
        val direction = DoubleVec3(0.3, 0.5, 0.8).normalized()
        val first = StarPhotosphere.granulationAt(direction, appearance.seed)
        val second = StarPhotosphere.granulationAt(direction, appearance.seed)
        assertEquals(first, second, 0f)
        // 换种子必须变：否则"每颗星表面一样"
        val other = StarPhotosphere.granulationAt(direction, appearance.seed + 1)
        assertTrue("换种子后米粒组织没有变化", kotlin.math.abs(first - other) > 1e-6f)
    }

    @Test
    fun `米粒组织落在带限范围内 —— 相邻顶点之间不出现跳变`() {
        // L5 顶点间距 ≈ 2.16°（`Icosphere.edgeAngleRad(5)`）。相邻两点的值差应该远小于满幅 2
        // （否则就是"噪点墙"：逐顶点随机 ⇒ 屏幕上一颗像素球）。
        val worstJump = worstNeighbourJump(StarPhotosphere.GRANULATION_FREQUENCY)
        // 参照：把频率抬到 24（特征 1/24 rad ≈ 2.4°，已细于顶点间距）就是这个坑的模样
        val aliasedJump = worstNeighbourJump(ALIASING_REFERENCE_FREQUENCY)
        assertTrue(
            "带限米粒的相邻顶点跳变 $worstJump 应显著小于混叠频率（$aliasedJump）的跳变；" +
                "两者接近说明米粒频率已超出顶点网格能表达的带宽",
            worstJump < aliasedJump * 0.7f,
        )
        assertTrue("相邻顶点跳变 $worstJump 过大（满幅为 2）", worstJump < 0.5f)
    }

    /**
     * 沿一条大圆走 80 个顶点间距，返回相邻采样之间的最大跳变。
     *
     * @param frequency 米粒基础频率（每弧度特征数）
     */
    private fun worstNeighbourJump(frequency: Double): Float {
        val step = Math.toRadians(2.16)
        var worst = 0f
        var previous =
            com.spacetraveler.math.SeededNoise
                .fbm(appearance.seed, DoubleVec3(0.0, 0.0, 1.0), frequency, StarPhotosphere.GRANULATION_OCTAVES)
                .toFloat()
        for (index in 1..80) {
            val angle = step * index
            val direction = DoubleVec3(kotlin.math.sin(angle), 0.0, kotlin.math.cos(angle))
            val current =
                com.spacetraveler.math.SeededNoise
                    .fbm(appearance.seed, direction, frequency, StarPhotosphere.GRANULATION_OCTAVES)
                    .toFloat()
            worst = maxOf(worst, kotlin.math.abs(current - previous))
            previous = current
        }
        return worst
    }

    @Test
    fun `黑子只会压暗、不会提亮，且覆盖率 0 时不长黑子`() {
        val direction = DoubleVec3(0.2, 0.9, 0.4).normalized()
        val withoutSpots = StarPhotosphere.spotFactorAt(direction, appearance.copy(spotCoverage = 0f))
        assertEquals(1f, withoutSpots, 0f)

        val withSpots = StarPhotosphere.spotFactorAt(direction, appearance)
        assertTrue("黑子系数 $withSpots 大于 1（把表面提亮了）", withSpots <= 1f + 1e-6f)
    }

    @Test
    fun `每颗恒星一套独立且可复现的表面种子`() {
        // 固定种子会让所有恒星长成同一张脸（米粒 / 黑子 / 冕流 / 日珥全一样），
        // 但"随机"又会让回访时表面变了 —— 所以必须由天体名派生、且可复现。
        val first = com.spacetraveler.universe.starSeedOf("A1656-G3-S2 A")
        val again = com.spacetraveler.universe.starSeedOf("A1656-G3-S2 A")
        val other = com.spacetraveler.universe.starSeedOf("A1656-G3-S3 A")
        assertEquals("同一个天体的种子必须稳定（回访时表面不能变）", first, again)
        assertTrue("两个不同天体不能共用同一个种子（会画成同一张脸）", first != other)
    }

    private companion object {
        /**
         * 带限判据的参照频率：24 ⇒ 特征 1/24 rad ≈ 2.4°，已细于 L5 顶点间距 2.16°。
         *
         * 拿它当"混叠了会怎样"的对照，比写死一个绝对阈值更能反映"是否超出了顶点带宽"。
         */
        const val ALIASING_REFERENCE_FREQUENCY = 24.0
    }
}
