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
    fun `圆面中心最亮、边缘降到约五成`() {
        // 中心（μ=1）满亮度
        assertEquals(1f, StarPhotosphere.limbDarkening(1f), 1e-4f)
        // 边缘（μ=0）：1 − u₁ − u₂ = 1 − 0.38 − 0.08 = 0.54（EUV 式配色，见 LIMB_LINEAR 的注释）
        assertEquals(
            1f - StarPhotosphere.LIMB_LINEAR - StarPhotosphere.LIMB_QUADRATIC,
            StarPhotosphere.limbDarkening(0f),
            1e-4f,
        )
        assertTrue(
            "边缘应仍在中心的一半上下（太低会像橙色乒乓球，太高就没有体积感）",
            StarPhotosphere.limbDarkening(0f) in 0.5f..0.6f,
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
    fun `逐通道临边昏暗 —— 蓝端暗得更快，边缘偏橙`() {
        // 边缘（μ=0）：红 1−0.32−0.05=0.63、绿 0.54、蓝 1−0.50−0.12=0.38
        assertEquals(0.63f, StarPhotosphere.limbDarkeningRed(0f), 1e-4f)
        assertEquals(0.54f, StarPhotosphere.limbDarkeningGreen(0f), 1e-4f)
        assertEquals(0.38f, StarPhotosphere.limbDarkeningBlue(0f), 1e-4f)
        // 绿通道是亮度基准：与旧口径逐位相同
        for (step in 0..20) {
            val mu = step / 20f
            assertEquals(
                "μ=$mu 处绿通道偏离亮度基准",
                StarPhotosphere.limbDarkening(mu),
                StarPhotosphere.limbDarkeningGreen(mu),
                0f,
            )
        }
        // 严格顺序：红 > 绿 > 蓝（这就是"边缘偏橙"的来源）；μ=1 三通道同为 1，不含在内
        for (step in 1..19) {
            val mu = step / 20f
            assertTrue(
                "μ=$mu 处通道顺序错乱：红 ${StarPhotosphere.limbDarkeningRed(mu)} " +
                    "绿 ${StarPhotosphere.limbDarkeningGreen(mu)} 蓝 ${StarPhotosphere.limbDarkeningBlue(mu)}",
                StarPhotosphere.limbDarkeningRed(mu) > StarPhotosphere.limbDarkeningGreen(mu) &&
                    StarPhotosphere.limbDarkeningGreen(mu) > StarPhotosphere.limbDarkeningBlue(mu),
            )
        }
    }

    @Test
    fun `三档米粒 —— 档数越多结构越细，且各档不共用随机流`() {
        val direction = DoubleVec3(0.3, 0.5, 0.8).normalized()
        val one = StarPhotosphere.granulationAt(direction, appearance.seed, StarPhotosphere.BANDS_L5 - 1)
        val two = StarPhotosphere.granulationAt(direction, appearance.seed, StarPhotosphere.BANDS_L5)
        val three = StarPhotosphere.granulationAt(direction, appearance.seed, StarPhotosphere.BANDS_L6)
        // 每加一档都会改变取值（否则三档退化成一档，三层结构塌成一层）
        assertTrue("加第二档没有改变取值", kotlin.math.abs(one - two) > 1e-4f)
        assertTrue("加第三档没有改变取值", kotlin.math.abs(two - three) > 1e-4f)
        // 越界档数按上限夹住，不抛异常
        assertEquals(three, StarPhotosphere.granulationAt(direction, appearance.seed, 99), 0f)
    }

    @Test
    fun `三档米粒在 L6 上仍不混叠`() {
        // L6 顶点间距 ≈ 1.08°。三档叠加后相邻顶点的跳变必须仍远小于混叠参照
        val step = Math.toRadians(1.08)
        var worst = 0f
        var previous = StarPhotosphere.granulationAt(DoubleVec3(0.0, 0.0, 1.0), appearance.seed, StarPhotosphere.BANDS_L6)
        for (index in 1..160) {
            val angle = step * index
            val direction = DoubleVec3(kotlin.math.sin(angle), 0.0, kotlin.math.cos(angle))
            val current = StarPhotosphere.granulationAt(direction, appearance.seed, StarPhotosphere.BANDS_L6)
            worst = maxOf(worst, kotlin.math.abs(current - previous))
            previous = current
        }
        // 满幅为 2；三档叠加后 0.35 以内说明最细一档仍被网格分辨
        assertTrue("三档米粒在 L6 上的相邻跳变 $worst 过大（最细一档已混叠）", worst < 0.35f)
    }

    @Test
    fun `黑子有两层 —— 暗核之外还有一圈灰晕`() {
        // 在球面上撒点，收齐所有压暗系数
        var darkest = 1f
        var penumbraOnlyCount = 0
        var umbraCount = 0
        val umbraFloor = 1f - StarPhotosphere.SPOT_DARKENING
        val penumbraFloor = 1f - StarPhotosphere.SPOT_PENUMBRA_DARKENING
        for (index in 0 until 2_000) {
            // Fibonacci 球面采样：方向均匀，且确定性可复现
            val y = 1.0 - 2.0 * (index + 0.5) / 2_000.0
            val radius = kotlin.math.sqrt(1.0 - y * y)
            val phi = index * GOLDEN_ANGLE_RAD
            val direction = DoubleVec3(radius * kotlin.math.cos(phi), y, radius * kotlin.math.sin(phi))
            val factor = StarPhotosphere.spotFactorAt(direction, appearance)
            darkest = minOf(darkest, factor)
            // 只被半影压暗：落在 (本影底 + 余量, 半影底 − 余量) 之间
            if (factor > umbraFloor + 0.02f && factor < penumbraFloor - 0.02f) penumbraOnlyCount++
            // 吃到本影的额外压暗
            if (factor < umbraFloor + 0.02f) umbraCount++
        }
        assertEquals("最深的黑子应压到 1 − SPOT_DARKENING", umbraFloor, darkest, 0.03f)
        assertTrue(
            "没有任何只被半影压暗的点（$(penumbraOnlyCount) 个）⇒ 黑子还是单层灰斑",
            penumbraOnlyCount > 0,
        )
        assertTrue("没有吃到本影压暗的点（$(umbraCount) 个）⇒ 暗核没画出来", umbraCount > 0)
    }

    @Test
    fun `每颗恒星一套独立且可复现的表面种子`() {
        // 固定种子会让所有恒星长成同一张脸（米粒 / 黑子 / 冕流 / 日珥全一样），
        // 但"随机"又会让回访时表面变了 —— 所以必须由天体名派生、且可复现。
        val first = com.spacetraveler.porthole.starSeedOf("A1656-G3-S2 A")
        val again = com.spacetraveler.porthole.starSeedOf("A1656-G3-S2 A")
        val other = com.spacetraveler.porthole.starSeedOf("A1656-G3-S3 A")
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

        /** 黄金角（弧度）：Fibonacci 球面采样的步进角 `π(3−√5)`。 */
        val GOLDEN_ANGLE_RAD: Double = Math.PI * (3.0 - kotlin.math.sqrt(5.0))
    }
}
