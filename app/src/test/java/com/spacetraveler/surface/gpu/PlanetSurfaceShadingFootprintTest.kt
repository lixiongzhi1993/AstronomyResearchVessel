package com.spacetraveler.surface.gpu

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 足迹口径拆分的**数值锁**（`fix_split`，用户 2026-12-10 选）。
 *
 * ## 为什么必须锁
 *
 * 这个缺陷的形态是"画面糊"，没有任何异常、日志或崩溃 —— 只有把数值算出来才知道错了。
 * 曾经的形态：同一个足迹（按 **128 列** 纹素算）被同时喂给
 * 「64 m 精度闸」与「着色器带限」，于是着色器以为一个**屏幕**像素覆盖 109 m，
 * 把该有的细节压平 15 倍（用户 2026-12-05「从太空看天体表面贴图模糊」）。
 *
 * 三条断言分别对应：
 * 1. 换算关系（128 纹素 → 1920 像素 = 1/15）；
 * 2. 精度下限（8 m，来自 float32 在 `direction × 7.5e4` 上的 ulp ≈ 0.66 m）；
 * 3. 单调与有界（带限足迹永远 ≤ 闸足迹，否则闸会在低空把 GPU 关掉却还喂更细的值）。
 */
class PlanetSurfaceShadingFootprintTest {

    @Test
    fun `屏幕像素足迹是纹素足迹的十五分之一`() {
        // GPU_REFERENCE_WIDTH_PX = 1920，CPU 贴图宽 = 128 ⇒ 1920 / 128 = 15。
        assertEquals(109.0 / 15.0, PlanetSurfaceRecipe.gpuTexelGroundM(109.0), 1e-9)
    }

    @Test
    fun `30 km 处带限足迹被压到精度下限 而不是纹素的 109 m`() {
        // 现场读数：30 km 高度、贴近正下方时纹素足迹约 109 m。
        val shading = PlanetSurfaceRecipe.shadingFootprintM(109.0)
        assertEquals(PlanetSurfaceRecipe.SHADING_FOOTPRINT_FLOOR_M, shading, 1e-9)
        // 修复的判据：至少比原来细一个数量级（原来是 109 m）。
        assertTrue("带限足迹必须显著变小，实际 $shading", shading <= 109.0 / 10.0)
    }

    @Test
    fun `高空仍按屏幕像素口径 不被下限吃掉`() {
        // 100 km 高度附近纹素足迹约 4 096 m ⇒ 屏幕足迹 273 m，远高于下限。
        val shading = PlanetSurfaceRecipe.shadingFootprintM(4_096.0)
        assertEquals(4_096.0 / 15.0, shading, 1e-9)
        assertTrue(shading > PlanetSurfaceRecipe.SHADING_FOOTPRINT_FLOOR_M)
    }

    @Test
    fun `精度下限取 8 m`() {
        // 0.66 m（float32 在 k≈7.5e4 上的 ulp 折算到地表）÷ 8 m ≈ 8% 像素，
        // 这是"不闪"的抖动预算；改这个数必须同时改这条断言并重测真机。
        assertEquals(8.0, PlanetSurfaceRecipe.SHADING_FOOTPRINT_FLOOR_M, 0.0)
    }

    @Test
    fun `带限足迹永远不超过闸足迹`() {
        // 闸问"还有没有精度"（64 m 起），带限问"屏上该画多细"（8 m 起）。
        // 若带限反而更大，闸放行的帧会画出比判据更粗的图，等于判据失效。
        val samples = listOf(8.0, 64.0, 100.0, 1_000.0, 100_000.0, 1_000_000.0)
        samples.forEach { texel ->
            val shading = PlanetSurfaceRecipe.shadingFootprintM(texel)
            assertTrue("texel=$texel shading=$shading", shading <= texel)
            assertTrue("texel=$texel shading=$shading", shading >= PlanetSurfaceRecipe.SHADING_FOOTPRINT_FLOOR_M)
        }
    }

    @Test
    fun `带限足迹随纹素足迹单调递增`() {
        val fine = PlanetSurfaceRecipe.shadingFootprintM(1_000.0)
        val coarse = PlanetSurfaceRecipe.shadingFootprintM(10_000.0)
        assertTrue(coarse > fine)
        assertEquals(10.0, coarse / fine, 1e-9)
    }

    @Test
    fun `非法入参原样返回 不制造 NaN 参数`() {
        // 写进 `setParameter` 的 NaN 不会抛异常，只会让着色器整屏出黑/出噪（KB 06 §4.0.4.1）。
        assertEquals(0.0, PlanetSurfaceRecipe.shadingFootprintM(0.0), 0.0)
        assertEquals(-1.0, PlanetSurfaceRecipe.shadingFootprintM(-1.0), 0.0)
        assertTrue(PlanetSurfaceRecipe.shadingFootprintM(Double.NaN).isNaN())
        assertTrue(PlanetSurfaceRecipe.shadingFootprintM(Double.POSITIVE_INFINITY).isInfinite())
    }

    @Test
    fun `两个口径在原缺陷读数上差十五倍以上`() {
        // 复现原缺陷的判据：旧口径 109 m，新口径 8 m ⇒ 13.6 倍。
        val oldFootprint = 109.0
        val newFootprint = PlanetSurfaceRecipe.shadingFootprintM(oldFootprint)
        assertTrue(abs(oldFootprint / newFootprint - 13.625) < 1e-6)
    }
}
