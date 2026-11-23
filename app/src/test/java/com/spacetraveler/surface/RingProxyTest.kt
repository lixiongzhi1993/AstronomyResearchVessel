package com.spacetraveler.surface

import com.spacetraveler.celestial.ring.RingPresets
import com.spacetraveler.celestial.ring.RingSampler
import com.spacetraveler.math.DoubleVec3
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `RingProxy` 的**视觉事实锁**（阶段 2.4，与 `SphereProxyTest` 同一类"把外观锁成可算性质"）。
 *
 * 环面代理把 `RingSampler` 的径向剖面与受光烘进顶点 RGBA，再配透明材质一次画出来。
 * "看起来像土星环"等价于三条可算的性质：
 *
 * 1. 几何是**扁平环面**，顶点都落在 [内缘, 外缘] 之间（否则环会裹住行星或散开）；
 * 2. **卡西尼缝**处 alpha ≈ 0（否则缝里也是一层亮的，读不出"有缝"）；
 * 3. 顶点明暗**跟着太阳走**，且行星投在环上的影子会把背光一侧压暗。
 */
class RingProxyTest {

    /** 土星环预置：C/B/A/F 环 + 卡西尼缝，内缘 1.24 R、外缘 2.345 R。 */
    private val saturn = RingPresets.create("saturn", seed = 7L)

    /** 土星环内/外缘（行星半径倍数），来自 `RingDistribution.saturnBands`。 */
    private val saturnInner = 1.24
    private val saturnOuter = 2.345

    /** 环面是扁平网格：径向 (64+1) 行 × 角向 96 列。 */
    @Test
    fun `环面规模正确`() {
        val mesh = RingProxy.build(saturn, DoubleVec3(0.0, 0.0, 1.0))
        assertEquals((RingProxy.RADIAL_SEGMENTS + 1) * RingProxy.ANGULAR_SEGMENTS, mesh.vertexCount)
        assertEquals(RingProxy.RADIAL_SEGMENTS * RingProxy.ANGULAR_SEGMENTS * 2, mesh.triangleCount)
        assertEquals(mesh.vertexCount * 4, mesh.colors.size)
    }

    /** 所有顶点必须落在环面 [内缘, 外缘] 之间，且法线都是环轴（+Y）。 */
    @Test
    fun `所有顶点在环带径向范围内`() {
        val mesh = RingProxy.build(saturn, DoubleVec3(0.0, 0.0, 1.0))
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val x = mesh.positions[base].toDouble()
            val y = mesh.positions[base + 1].toDouble()
            val z = mesh.positions[base + 2].toDouble()
            val radius = sqrt(x * x + z * z)
            // 位置是 Float，径向半径会有一丁点舍入（~1e-7 × R），留 1e-4 的容差
            assertTrue(
                "顶点 $vertex 径向半径 $radius 出界",
                radius >= saturnInner - 1e-4 && radius <= saturnOuter + 1e-4,
            )
            // 环面在赤道面（pole = +Y），顶点高度应为 0
            assertEquals("顶点 $vertex 高度应贴赤道面", 0.0, y, 1e-6)
        }
    }

    /** 卡西尼缝（B 环外 1.95 到 A 环内 2.02 之间）必须透明，而 B 环本体必须不透明。 */
    @Test
    fun `卡西尼缝透明而B环不透明`() {
        val mesh = RingProxy.build(saturn, DoubleVec3(0.0, 0.0, 1.0))
        // 缝的中间段（1.97–2.00）：躲开边缘淡出，纯缝
        val gapAlpha = maxAlphaIn(mesh, 1.97, 2.00)
        // B 环中段（1.75–1.85）：主体密度最高处
        val bandAlpha = maxAlphaIn(mesh, 1.75, 1.85)
        assertTrue("卡西尼缝内 alpha=$gapAlpha 应接近透明", gapAlpha < 0.01f)
        assertTrue("B 环 alpha=$bandAlpha 应有可见覆盖率", bandAlpha > 0.2f)
    }

    /** 行星影子：同一点，太阳在行星背后（环点背光）时明显暗于太阳在环点前方。 */
    @Test
    fun `行星影子压暗背光一侧`() {
        val sampler = RingSampler(saturn)
        // B 环上的点（+X 方向、半径 1.8 R）
        val point = DoubleVec3(1.8, 0.0, 0.0)
        // 太阳在 +X：行星在环点**背后**，不受遮挡
        val lit = RingProxy.vertexColorAt(sampler, saturn, point, DoubleVec3(1.0, 0.0, 0.0))
        // 太阳在 -X：环点看太阳要穿过行星圆盘，被行星投影挡住
        val shadowed = RingProxy.vertexColorAt(sampler, saturn, point, DoubleVec3(-1.0, 0.0, 0.0))
        val litBrightness = lit[0] + lit[1] + lit[2]
        val shadowBrightness = shadowed[0] + shadowed[1] + shadowed[2]
        assertTrue("背光侧亮度 $shadowBrightness 应大于 0（不是两个零点在比较）", shadowBrightness > 1e-4)
        assertTrue(
            "背光侧 $shadowBrightness 应明显暗于受光侧 $litBrightness（行星投影失效）",
            litBrightness > shadowBrightness * 5.0,
        )
    }

    /** 太阳垂直照在环面上应亮于贴着环面掠射（真实环带的入射角效应）。 */
    @Test
    fun `垂直受光亮于掠射`() {
        val sampler = RingSampler(saturn)
        val point = DoubleVec3(1.8, 0.0, 0.0)
        val perpendicular = RingProxy.vertexColorAt(sampler, saturn, point, DoubleVec3(0.0, 1.0, 0.0))
        val grazing = RingProxy.vertexColorAt(sampler, saturn, point, DoubleVec3(1.0, 0.0, 0.0))
        val perpendicularBrightness = perpendicular[0] + perpendicular[1] + perpendicular[2]
        val grazingBrightness = grazing[0] + grazing[1] + grazing[2]
        assertTrue(
            "垂直受光 $perpendicularBrightness 应亮于掠射 $grazingBrightness",
            perpendicularBrightness > grazingBrightness,
        )
    }

    /** 在径向 [inner, outer] 区间内取顶点的最大 alpha（对环纹噪声不敏感）。 */
    private fun maxAlphaIn(mesh: RingProxyMesh, inner: Double, outer: Double): Float {
        var maximum = 0f
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val x = mesh.positions[base].toDouble()
            val z = mesh.positions[base + 2].toDouble()
            val radius = sqrt(x * x + z * z)
            if (radius in inner..outer) {
                maximum = maxOf(maximum, mesh.colors[vertex * 4 + 3])
            }
        }
        return maximum
    }
}
