package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 距离雾曲线的**纯函数锁**（BUG-0123 复现 #3 的回归锁）。
 *
 * ## 锁的是什么
 *
 * 1. **近处完全不吃雾**：`distanceM < 0.55 × 视距` 时雾权重必须是 0。
 *    这条是复现 #3 的直接判据 —— 2026-11-17 晚之前是线性 `d / (0.6 × 视距)`，
 *    贴地时视距只有 0.97 km，于是 300 m 处地面已经被糊掉 51%，
 *    屏幕上唯一有结构的中近景被雾自己抹平（用户看到"一块渐变"）。
 * 2. **带边缘必然饱和**：`distanceM ≥ 视距` 时雾权重必须是 1，否则地形块外缘
 *    会硬切到天空色（"世界尽头"一刀）。
 * 3. **中间单调**：不允许出现"越远越清楚"的翻转。
 *
 * ## 为什么用"底色全黑"做判据
 *
 * `shadeInto` 的公式是 `底色 × 光照` 再按 haze 向天空色插值。把底色取全黑，
 * 输出就**只剩**雾项 `天空色 × haze`，于是可以直接反解雾权重，不必在测试里
 * 复制一遍光照常量（复制就会漂）。
 */
class SurfaceColorizerHazeTest {

    /** 判据用的本带视距（米）：贴地 5 m、3 环 × 325 m 的实测值约 0.97 km。 */
    private val viewDistanceM = 974.0

    @Test
    fun `近处不吃雾_0_55倍视距以内完全没有天空色`() {
        val near = hazeShareAt(0.54 * viewDistanceM)
        assertEquals("0.54×视距处不该有任何雾（复现 #3 的判据）", 0.0, near, 1e-6)
        val veryNear = hazeShareAt(0.0)
        assertEquals("脚下必须是纯地面色", 0.0, veryNear, 1e-6)
    }

    @Test
    fun `带边缘必然饱和_否则地形外缘硬切天空`() {
        val atEdge = hazeShareAt(viewDistanceM)
        assertEquals("视距处必须完全饱和，带边缘才与天空同色", 1.0, atEdge, 1e-3)
        val beyond = hazeShareAt(2.0 * viewDistanceM)
        assertEquals("超出视距仍然是饱和（夹住，不许超过 1）", 1.0, beyond, 1e-3)
    }

    @Test
    fun `雾权重随距离单调不减`() {
        val samples = (0..20).map { hazeShareAt(viewDistanceM * it / 20.0) }
        for (index in 1 until samples.size) {
            assertTrue(
                "第 ${index} 个采样点比前一个更浅（$samples）—— 距离越远必须越糊",
                samples[index] >= samples[index - 1] - 1e-6,
            )
        }
    }

    /**
     * 反解某一距离处的雾权重。
     *
     * 做法：底色全黑 + 法线与太阳垂直（Lambert 项 0），于是输出 = `天空色 × haze`；
     * 用绿通道除以天空色的绿分量即可得到 haze。天空色与雾公式同源，所以这里读的是
     * 产品常量本身（`SurfaceColorizer.horizonColor`），不在测试里另抄一份。
     *
     * @param distanceM 该点离观察者的距离（米）
     * @return 雾权重（0 = 纯地面，1 = 纯天空色）
     */
    private fun hazeShareAt(distanceM: Double): Double {
        val biome = MutableLinearRgb(0f, 0f, 0f)
        val out = MutableLinearRgb()
        SurfaceColorizer.shadeInto(
            biome = biome,
            // 法线与太阳垂直：Lambert = 0，输出只剩环境光 × 0 底色 + 雾项
            normalX = 1.0,
            normalY = 0.0,
            normalZ = 0.0,
            sunX = 0.0,
            sunY = 1.0,
            sunZ = 0.0,
            distanceM = distanceM,
            viewDistanceM = viewDistanceM,
            hasAtmosphere = true,
            out = out,
        )
        val skyGreen = SurfaceColorizer.horizonColor(hasAtmosphere = true).green.toDouble()
        return (out.green / skyGreen).toDouble().coerceIn(0.0, 1.0)
    }
}
