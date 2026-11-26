package com.spacetraveler.celestial

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.celestial.shading.PlanetSurfaceShader
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 行星表面着色公式的确定性锁（ADR-0021 阶段 A，父项目侧新增）。
 *
 * ## 为什么不直接搬子项目的 `PlanetDeterminismTest`
 *
 * 那条用例锁的是**整图指纹**，依赖子项目的光线求交渲染器（`PlanetRenderer`），
 * 而按 ADR-0021 §2 光栅器不迁入父项目。这里改成锁**公式本身**：
 * 固定一组球面采样点（斐波那契球，点之间不聚集在极点），
 * 逐点比对颜色与"是否水面"。父项目将来把 [PlanetSurfaceShader] 接到
 * `SphereProxy` 顶点色或 CPU 烘贴图时，只要还调这几个函数，观感就不会漂。
 *
 * ## 这些断言的来源
 *
 * - `同 seed 同结果`：子项目整套预研的前提（本条是它的直接替代）。
 * - `换 seed 会变`：证明 seed 真的进了噪声，而不是被某处常量短路。
 * - `气态比冰质暖`：子项目人工目视确认过的方向性（红减蓝）。
 * - `每种预置都有内容`：防止某个分支返回常量色（曾经把气态行星画成纯色球）。
 */
class PlanetSurfaceShaderDeterminismTest {

    /** 采样点数：5 个预置 × 256 点 ≈ 1 300 次着色，JVM 上毫秒级。 */
    private val sampleCount = 256

    @Test
    fun `同 seed 同法向给出同一表面色`() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 7L)
        val noise = ValueNoise3(appearance.seed)
        fibonacciSphere(sampleCount).forEach { normal ->
            val first = PlanetSurfaceShader.sample(appearance, noise, normal)
            val second = PlanetSurfaceShader.sample(appearance, noise, normal)
            assertEquals(first, second)
        }
    }

    @Test
    fun `换 seed 会改变表面色`() {
        val first = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 7L)
        val second = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 8L)
        val differing =
            fibonacciSphere(sampleCount).count { normal ->
                PlanetSurfaceShader.sample(first, ValueNoise3(first.seed), normal).color !=
                    PlanetSurfaceShader.sample(second, ValueNoise3(second.seed), normal).color
            }
        assertTrue("不同 seed 至少要改变一部分采样点（实际 $differing/$sampleCount）", differing > sampleCount / 2)
    }

    @Test
    fun `四种预置都产生有变化的表面色`() {
        PlanetPreset.entries.forEach { preset ->
            val appearance = PlanetAppearance.of(preset, 3L)
            val noise = ValueNoise3(appearance.seed)
            val colors = fibonacciSphere(sampleCount).map { PlanetSurfaceShader.sample(appearance, noise, it).color }
            assertTrue("${preset.commandName} 的颜色不应全黑", colors.any { it.luminance() > 0.0 })
            // 至少 10% 的采样点与第一个点不同 —— 否则说明有个常量分支短路了噪声。
            val distinct = colors.count { it != colors.first() }
            assertTrue("${preset.commandName} 表面几乎没有变化（distinct=$distinct）", distinct > sampleCount / 10)
        }
    }

    @Test
    fun `气态行星比冰质天体更暖`() {
        assertTrue(warmth(PlanetPreset.GAS_GIANT) > warmth(PlanetPreset.ICE))
    }

    @Test
    fun `岩石预置会出现水面与其他地表两类`() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 11L)
        val noise = ValueNoise3(appearance.seed)
        val flags = fibonacciSphere(sampleCount).map { PlanetSurfaceShader.sample(appearance, noise, it).isWater }
        assertTrue("地球式预置应出现海洋", flags.any { it })
        assertTrue("地球式预置不应整颗都是海", flags.any { !it })
    }

    @Test
    fun `表面色分量不为负且有限`() {
        PlanetPreset.entries.forEach { preset ->
            val appearance = PlanetAppearance.of(preset, 5L)
            val noise = ValueNoise3(appearance.seed)
            fibonacciSphere(64).forEach { normal ->
                val color = PlanetSurfaceShader.sample(appearance, noise, normal).color
                assertTrue("${preset.commandName} 出现负分量：$color", color.r >= 0.0 && color.g >= 0.0 && color.b >= 0.0)
                assertTrue("${preset.commandName} 出现非有限值：$color", color.r.isFinite() && color.g.isFinite() && color.b.isFinite())
            }
        }
    }

    /**
     * 云量语义锁：`cloudCoverage` 是**云量**，阈值必须取反。
     *
     * 现象（2026-11-18 用户反馈「火星地表表现太差」时自查发现）：CPU 与 GPU 两条路径
     * 都把云量直接当"晴空阈值"用，于是云量越低 => 阈值越低 => 云越多。
     * 火星 `cloudCoverage = 0.07` 被画成近满云，而金星（0.94）反而接近晴空。
     *
     * 锁三件事：
     * 1. 地球式（云量 0.44）阈值是 0.56 —— 2026-11-26 用户反馈"云太密且太均匀"之后，
     *    地球式云量从 0.50 降到 0.44，并交给 `CloudLatitudeBands` 按纬度分区。
     *    旧的"0.50 已人工验收"口径已作废（见 `docs/changes/2026-11-26-cloud-latitude-bands.md`）；
     * 2. 干旱天体（≤0.12）阈值 ≥ 0.88 —— 一定不能是"满云"；
     * 3. 阈值随云量单调递减，且被夹在 `[0, 0.98]`。
     */
    @Test
    fun `云量越大晴空阈值越低且干旱天体不会满云`() {
        val earthlike = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 3L)
        assertEquals("地球式云量 0.44 的阈值必须是 0.56", 0.56, earthlike.cloudClearThreshold, 1e-9)

        val arid = PlanetAppearance.of(PlanetPreset.MARTIAN, 3L)
        assertTrue("火星式云量 ${arid.cloudCoverage} 的阈值不能低于 0.88", arid.cloudClearThreshold >= 0.88)

        val desert = PlanetAppearance.of(PlanetPreset.DESERT, 3L)
        assertTrue("沙漠式云量 ${desert.cloudCoverage} 的阈值不能低于 0.88", desert.cloudClearThreshold >= 0.88)

        val amounts = listOf(0.0, 0.07, 0.5, 0.95, 1.0)
        val thresholds = amounts.map { earthlike.copy(cloudCoverage = it).cloudClearThreshold }
        assertEquals("云量 0 的阈值应被夹到上限 0.98", 0.98, thresholds.first(), 1e-9)
        assertEquals("云量 1 的阈值应为 0", 0.0, thresholds.last(), 1e-9)
        for (index in 1 until thresholds.size) {
            assertTrue(
                "云量 ${amounts[index - 1]}→${amounts[index]} 时阈值必须单调下降（${thresholds[index - 1]}→${thresholds[index]}）",
                thresholds[index] < thresholds[index - 1],
            )
        }
    }

    @Test
    fun `气态与冰质预置的类型标记正确`() {        assertEquals(SurfaceKind.GAS, PlanetAppearance.of(PlanetPreset.GAS_GIANT, 1L).kind)
        assertEquals(SurfaceKind.ICE, PlanetAppearance.of(PlanetPreset.ICE, 1L).kind)
        assertEquals(SurfaceKind.ROCKY, PlanetAppearance.of(PlanetPreset.EARTHLIKE, 1L).kind)
        assertEquals(SurfaceKind.ROCKY, PlanetAppearance.of(PlanetPreset.DESERT, 1L).kind)
        assertNotEquals(PlanetAppearance.of(PlanetPreset.EARTHLIKE, 1L), PlanetAppearance.of(PlanetPreset.EARTHLIKE, 2L))
    }

    /** 某预置在整球面上的平均"红减蓝"（线性空间），正数表示偏暖。 */
    private fun warmth(preset: PlanetPreset): Double {
        val appearance = PlanetAppearance.of(preset, 5L)
        val noise = ValueNoise3(appearance.seed)
        val sum =
            fibonacciSphere(sampleCount).sumOf { normal ->
                val color = PlanetSurfaceShader.sample(appearance, noise, normal).color
                color.r - color.b
            }
        return sum / sampleCount
    }

    /**
     * 斐波那契球采样：球面上近似均匀分布的单位向量。
     *
     * 不用经纬网格是因为那样两极会堆点，极冠区域的权重被放大十几倍。
     *
     * @param count 采样点数
     * @return 单位向量列表（`y` 为极轴）
     */
    private fun fibonacciSphere(count: Int): List<DoubleVec3> {
        val goldenAngle = PI * (3.0 - kotlin.math.sqrt(5.0))
        return List(count) { index ->
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val radius = kotlin.math.sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * index
            DoubleVec3(cos(theta) * radius, y, sin(theta) * radius)
        }
    }
}
