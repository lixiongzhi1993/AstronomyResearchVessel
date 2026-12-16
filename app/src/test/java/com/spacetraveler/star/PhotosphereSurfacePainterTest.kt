package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.surface.SurfaceRayHit
import com.spacetraveler.surface.SurfaceRaycast
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `PhotosphereSurfacePainter` 的**临边昏暗与带限米粒**事实锁。
 *
 * ## 与 T1 的关键差异（也是本类存在的理由）
 *
 * `StarPhotosphere` 把临边昏暗**烘在顶点色里**，`μ` 只能按建模那一刻的"正对方向"算。
 * T2 的每个纹素都有真实射线，所以 `μ` 是逐纹素精确的 —— 这条差异必须能被测出来，
 * 否则"T2 比 T1 准"只是说法。下面的 [临边昏暗由真实射线精确决定] 用"同一张光球上
 * 不同偏角的两个点"直接量。
 */
class PhotosphereSurfacePainterTest {

    /** 太阳半径（米）。 */
    private val solarRadiusM = 696_000_000.0

    /** 眼距取 1.2 R：已经在曲壳带里，且不会贴到球面。 */
    private val eyeDistanceM = solarRadiusM * 1.2

    /** 眼睛看向 −Z，球心在这一侧。 */
    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)

    /** 暖色基色。故意不用纯白：纯白乘任何亮度都会被 8 位编码截断，看不出差异。 */
    private val baseColor = LinearRgb(0.85f, 0.55f, 0.32f)

    /**
     * 构造一个"没有表面扰动"的外观，专门用来量临边昏暗。
     *
     * 米粒与黑子都关掉，所以颜色只由 `基色 × 临边昏暗(μ)` 决定，可以直接比数值。
     */
    private fun plainAppearance() =
        StarAppearance(
            baseColor = baseColor,
            seed = 1234L,
            granulationAmplitude = 0f,
            spotCoverage = 0f,
        )

    /** 恒等转换（天体坐标系 = Stage），便于手算方向。 */
    private fun painter(appearance: StarAppearance, eyeDistance: Double = eyeDistanceM, glow: Boolean = false) =
        PhotosphereSurfacePainter(
            appearance = appearance,
            radiusM = solarRadiusM,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            centerDirectionUnit = toCenter,
            eyeDistanceM = eyeDistance,
            photosphereGlow = glow,
        )

    @Test
    fun `贴近时光球保留同色散射光`() {
        val ray = rayAt(0.0)
        val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistanceM, solarRadiusM)!!
        val plain = painter(plainAppearance()).colorAt(hit, ray, 1.0)
        val lit = painter(plainAppearance(), glow = true).colorAt(hit, ray, 1.0)
        assertTrue(lit.green > plain.green && lit.blue > plain.blue)
        val tint = StarCorona.glowTint(baseColor)
        assertEquals(tint.green / tint.blue, (lit.green - plain.green) / (lit.blue - plain.blue), 1e-4f)
    }

    /** 绕 +Y 轴偏 ψ 角的射线（球心在 −Z）。 */
    private fun rayAt(psi: Double): DoubleVec3 = DoubleVec3(sin(psi), 0.0, -cos(psi)).normalized()

    /**
     * 临边昏暗必须**逐纹素**由真实射线决定，且**逐通道**：蓝端暗得更快 ⇒ 边缘偏橙。
     *
     * 理论值：`I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`，取 `StarPhotosphere` 的系数。
     */
    @Test
    fun `临边昏暗由真实射线精确决定`() {
        val instance = painter(plainAppearance())
        val centerRay = rayAt(0.0)
        val centerHit = SurfaceRaycast.hit(centerRay, toCenter, eyeDistanceM, solarRadiusM)!!
        val centerColor = instance.colorAt(centerHit, centerRay, 1.0)

        // 中心处 μ = 1：亮度就是基色
        assertEquals("中心红通道应等于基色", baseColor.red.toDouble(), centerColor.red.toDouble(), 1e-6)

        val theta = asin(solarRadiusM / eyeDistanceM)
        val edgeRay = rayAt(theta * 0.9)
        val edgeHit = SurfaceRaycast.hit(edgeRay, toCenter, eyeDistanceM, solarRadiusM)!!
        val edgeColor = instance.colorAt(edgeHit, edgeRay, 1.0)

        val mu = DoubleVec3.dot(edgeHit.surfaceNormal, -edgeRay).toFloat()
        val expectedRed = StarPhotosphere.limbDarkeningRed(mu)
        val expectedGreen = StarPhotosphere.limbDarkeningGreen(mu)
        val expectedBlue = StarPhotosphere.limbDarkeningBlue(mu)
        assertEquals("边缘红通道应等于 基色 × 红通道临边昏暗", baseColor.red * expectedRed, edgeColor.red, 1e-5f)
        assertEquals("边缘绿通道应等于 基色 × 绿通道临边昏暗", baseColor.green * expectedGreen, edgeColor.green, 1e-5f)
        assertEquals("边缘蓝通道应等于 基色 × 蓝通道临边昏暗", baseColor.blue * expectedBlue, edgeColor.blue, 1e-5f)
        assertTrue(
            "边缘亮度 ${edgeColor.red} 必须明显低于中心 ${centerColor.red}",
            edgeColor.red < centerColor.red * 0.9f,
        )
    }

    /** 掠射处（μ → 0）的亮度必须趋近 `1 − u₁ − u₂`，而不是变成负值或全黑。 */
    @Test
    fun `掠射处亮度趋近常数`() {
        val instance = painter(plainAppearance())
        val theta = asin(solarRadiusM / eyeDistanceM)
        val ray = rayAt(theta * 0.99999)
        val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistanceM, solarRadiusM)!!
        val color = instance.colorAt(hit, ray, 1.0)
        val floor = 1f - StarPhotosphere.LIMB_LINEAR - StarPhotosphere.LIMB_QUADRATIC
        assertTrue("掠射处红通道 ${color.red} 不应低于基色 × $floor", color.red >= baseColor.red * floor * 0.9f)
        assertTrue("掠射处红通道必须在可显示范围内", color.red in 0f..1f)
    }

    /** 米粒权重随纹素地距**单调不增**，且门槛两端取到 1 / 0。 */
    @Test
    fun `米粒权重随纹素地距单调不增`() {
        val instance = painter(plainAppearance())
        assertEquals("极细纹素应全开", 1.0, instance.granulationWeightForTexel(1.0), 0.0)
        assertEquals("纹素大于米粒宽度应全关", 0.0, instance.granulationWeightForTexel(2_000_000.0), 0.0)
        var previous = Double.NaN
        var texel = 1.0
        while (texel < 5_000_000.0) {
            val weight = instance.granulationWeightForTexel(texel)
            assertTrue("纹素 $texel m 的权重 $weight 必须在 [0,1]", weight in 0.0..1.0)
            if (!previous.isNaN()) {
                assertTrue("纹素 $texel m 的权重 $weight 不应大于更细处的 $previous", weight <= previous + 1e-12)
            }
            previous = weight
            texel *= 1.3
        }
    }

    /** octave 数必须在 `1..MAX_OCTAVES`（不能返回 0：过渡区仍要有一层连续起伏）。 */
    @Test
    fun `octave 数随纹素单调不增且不为零`() {
        val instance = painter(plainAppearance())
        var previous = Int.MAX_VALUE
        var texel = 0.001
        while (texel < 10_000_000.0) {
            val octaves = instance.octavesForTexel(texel)
            assertTrue("纹素 $texel m 的 octave 数 $octaves 越界", octaves in 1..PhotosphereSurfacePainter.MAX_OCTAVES)
            assertTrue("纹素 $texel m 的 octave 数 $octaves 不应多于更细处的 $previous", octaves <= previous)
            previous = octaves
            texel *= 1.5
        }
        assertEquals("极细纹素必须用满 octave", PhotosphereSurfacePainter.MAX_OCTAVES, instance.octavesForTexel(0.001))
        assertEquals("极粗纹素退到一层", 1, instance.octavesForTexel(10_000_000.0))
        assertEquals("非法纹素按最细处理", PhotosphereSurfacePainter.MAX_OCTAVES, instance.octavesForTexel(0.0))
    }

    /** 米粒频率 = 半径 / 米粒宽度，且必须在保护区间内。 */
    @Test
    fun `米粒频率由半径与米粒宽度决定`() {
        val instance = painter(plainAppearance())
        assertEquals(solarRadiusM / PhotosphereSurfacePainter.GRANULE_WIDTH_M, instance.granulationFrequency(), 1e-9)
        // 极小的"恒星"（半径 < 米粒宽度）会被下限夹住，而不是给出小于 1 的频率
        val tiny =
            PhotosphereSurfacePainter(
                appearance = plainAppearance(),
                radiusM = 100_000.0,
                toBodyX = DoubleVec3(1.0, 0.0, 0.0),
                toBodyY = DoubleVec3(0.0, 1.0, 0.0),
                toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
                centerDirectionUnit = toCenter,
                eyeDistanceM = 200_000.0,
            )
        assertTrue("极小天体上的米粒频率必须 ≥ 1", tiny.granulationFrequency() >= 1.0)
    }

    /** 打开米粒后，同一处光球在"能分辨"与"分辨不了"两种纹素下必须不同（带限真的在生效）。 */
    @Test
    fun `米粒细节随纹素可见度淡入淡出`() {
        val appearance = plainAppearance().copy(granulationAmplitude = 0.35f)
        val instance = painter(appearance)
        val ray = rayAt(0.0)
        val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistanceM, solarRadiusM)!!
        val fine = instance.colorAt(hit, ray, 1_000.0)
        val coarse = instance.colorAt(hit, ray, 5_000_000.0)
        val relative = kotlin.math.abs(fine.red - coarse.red) / coarse.red
        assertTrue("可分辨与不可分辨的差异 $relative 应大于 1%", relative > 0.01f)
        assertTrue("差异又不能大到像换了一颗星（$relative）", relative < 0.5f)
    }

    /** 颜色必须恒在可显示范围内（恒星亮度极高，容易越界）。 */
    @Test
    fun `颜色始终在可显示范围内`() {
        val appearance =
            StarAppearance(
                baseColor = LinearRgb(1f, 1f, 1f),
                seed = 99L,
                granulationAmplitude = 0.5f,
                spotCoverage = 0.2f,
            )
        val instance = painter(appearance)
        val theta = asin(solarRadiusM / eyeDistanceM)
        for (step in 0..10) {
            val ray = rayAt(theta * (step / 10.0) * 0.999)
            val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistanceM, solarRadiusM) ?: continue
            for (texel in listOf(1.0, 1_000.0, 100_000.0, 1_000_000.0)) {
                val color = instance.colorAt(hit, ray, texel)
                assertTrue("偏角 ${step * 10}% 处红通道 ${color.red} 越界", color.red in 0f..1f)
                assertTrue("偏角 ${step * 10}% 处绿通道 ${color.green} 越界", color.green in 0f..1f)
                assertTrue("偏角 ${step * 10}% 处蓝通道 ${color.blue} 越界", color.blue in 0f..1f)
            }
        }
    }

    /** 半径与眼距必须原样透出（光栅器要靠它们判断命中）。 */
    @Test
    fun `半径与眼距原样透出`() {
        val instance = painter(plainAppearance(), eyeDistance = solarRadiusM * 3.0)
        assertEquals(solarRadiusM, instance.radiusM, 0.0)
        assertEquals(solarRadiusM * 3.0, instance.eyeDistanceM, 0.0)
        assertEquals(0.0, instance.centerDirectionUnit.distanceTo(toCenter), 0.0)
    }

    /** 同输入必须同输出（光球种子固定，否则每次抵达看到的米粒都不一样）。 */
    @Test
    fun `同输入颜色可复现`() {
        val appearance = plainAppearance().copy(granulationAmplitude = 0.3f, spotCoverage = 0.1f)
        val instance = painter(appearance)
        val ray = rayAt(0.13)
        val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistanceM, solarRadiusM)!!
        val first = instance.colorAt(hit, ray, 20_000.0)
        val second = instance.colorAt(hit, ray, 20_000.0)
        assertEquals(first.red, second.red, 0.0f)
        assertEquals(first.green, second.green, 0.0f)
        assertEquals(first.blue, second.blue, 0.0f)
    }

    /** 命中类本身必须接受单位法线与正距离（这是光栅器交给 painter 的契约）。 */
    @Test
    fun `命中契约保持`() {
        val hit = SurfaceRayHit(DoubleVec3(0.0, 0.0, 1.0), 1.0)
        assertEquals(1.0, hit.distanceM, 0.0)
    }
}
