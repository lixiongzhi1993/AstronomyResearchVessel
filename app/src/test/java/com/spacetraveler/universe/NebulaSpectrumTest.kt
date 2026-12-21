package com.spacetraveler.universe

import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyObject
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.NebulaSpectrum
import com.spacetraveler.universe.adapter.createDeepSkyMeshModel
import com.spacetraveler.universe.deepSkyTileChroma
import com.spacetraveler.universe.deepSkyTileOf
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星云颜色（发射线谱 → CIE 色度）的回归锁。
 *
 * 断言的依据是 `docs/design/sky-generation-research.md` §5.3 的谱线表：
 * 电离氢区以 Hα 为主（粉），行星状星云以 [O III] 为主（青绿），
 * 超新星遗迹的 [S II] 激波谱线把颜色推向血红，反射星云只有散射星光（偏蓝）。
 *
 * 这些性质与设备无关 —— 改坏谱线表或色度换算，都会在这里失败。
 */
class NebulaSpectrumTest {

    @Test
    fun `电离氢区偏粉紫：红最高、蓝高于绿`() {
        val (red, green, blue) = NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        assertEquals("Hα 主导 ⇒ 红通道应为最亮（归一化到 1）", 1f, red, 1e-4f)
        assertTrue("Hβ / [O III] 应把蓝抬到绿之上（实测 r=$red g=$green b=$blue）", blue > green)
        assertTrue("绿应明显低于红（实测 g=$green）", green < red - 0.2f)
    }

    @Test
    fun `行星状星云偏青绿：绿最高、红接近零`() {
        val (red, green, blue) = NebulaSpectrum.displayColorOf(DeepSkyType.PLANETARY_NEBULA)
        assertEquals("[O III] 主导 ⇒ 绿通道应为最亮", 1f, green, 1e-4f)
        assertTrue("[O III] 500.7 nm 几乎没有红分量（实测 r=$red）", red < 0.1f)
        assertTrue("应保留明显的蓝（实测 b=$blue）", blue > 0.5f)
    }

    @Test
    fun `超新星遗迹偏血红：红最高、绿蓝都明显低于红`() {
        val (red, green, blue) = NebulaSpectrum.displayColorOf(DeepSkyType.SUPERNOVA_REMNANT)
        assertEquals("Hα + [S II] ⇒ 红通道应为最亮", 1f, red, 1e-4f)
        assertTrue("绿应明显低于红（实测 g=$green）", green < 0.75f)
        assertTrue("蓝应明显低于红（实测 b=$blue）", blue < 0.8f)
    }

    @Test
    fun `反射星云偏蓝：蓝最高、红最低`() {
        val (red, green, blue) = NebulaSpectrum.displayColorOf(DeepSkyType.REFLECTION_NEBULA)
        assertEquals("散射星光偏蓝 ⇒ 蓝通道应为最亮", 1f, blue, 1e-4f)
        assertTrue("红应低于绿（实测 r=$red g=$green）", red < green)
    }

    @Test
    fun `同样偏红的两个类型现在能区分开`() {
        // 旧 tint 里电离氢区 (0.98, 0.55, 0.62) 与超新星遗迹 (0.92, 0.66, 0.60) 几乎一样，
        // 这正是"按类型手挑颜色"丢掉的那条信息。改为谱线后两者必须明显分开。
        val hii = NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        val supernova = NebulaSpectrum.displayColorOf(DeepSkyType.SUPERNOVA_REMNANT)
        val distance = channelDistance(hii, supernova)
        assertTrue("两种红色星云的色距应大于 0.25（实测 $distance）", distance > 0.25f)
    }

    @Test
    fun `发射类星云不再与旧 tint 一致`() {
        // 防止"改了接口但没接上"：谱线算出来的颜色不该恰好等于枚举里的手挑 tint。
        // 只有 HII 与发射星云共享同一张表，所以只比这两个之外的类型更稳妥：
        // 这里逐个类型确认"至少有一个通道偏离 tint 超过 0.05"。
        val emissive =
            listOf(
                DeepSkyType.HII_REGION,
                DeepSkyType.EMISSION_NEBULA,
                DeepSkyType.PLANETARY_NEBULA,
                DeepSkyType.SUPERNOVA_REMNANT,
            )
        for (type in emissive) {
            val color = NebulaSpectrum.displayColorOf(type)
            val delta = channelDistance(color, Triple(type.red, type.green, type.blue))
            assertTrue("$type 的颜色应来自谱线而不是 tint（偏差 $delta）", delta > 0.05f)
        }
    }

    @Test
    fun `所有类型的分量都落在 0 到 1 且谱线类最亮通道为 1`() {
        val spectrumDerived =
            setOf(
                DeepSkyType.HII_REGION,
                DeepSkyType.EMISSION_NEBULA,
                DeepSkyType.NEBULA,
                DeepSkyType.CLUSTER_WITH_NEBULA,
                DeepSkyType.PLANETARY_NEBULA,
                DeepSkyType.SUPERNOVA_REMNANT,
                DeepSkyType.REFLECTION_NEBULA,
            )
        for (type in DeepSkyType.values()) {
            val (red, green, blue) = NebulaSpectrum.displayColorOf(type)
            for ((name, value) in listOf("r" to red, "g" to green, "b" to blue)) {
                assertTrue("$type 的 $name=$value 越界", value in 0f..1f)
            }
            val peak = maxOf(red, green, blue)
            if (type in spectrumDerived) {
                assertEquals("$type 的最亮通道应为 1（谱线色度归一化约定）", 1f, peak, 1e-4f)
            } else {
                // 星系 / 星团的 tint 是观测调色值，本来就不一定压到 1；只要求不越界
                assertTrue("$type 的最亮通道不应超过 1", peak <= 1f)
            }
        }
    }

    @Test
    fun `同一类型的结果稳定`() {
        // 缓存必须不改变结果：同一个类型在网格里会被问到上千次
        val first = NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        val second = NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        assertEquals(first, second)
    }

    @Test
    fun `星系与星团仍沿用观测 tint`() {
        // 它们的颜色来自恒星族（椭圆星系偏黄、旋涡偏蓝白），不是谱线，没有重算的依据
        val galaxy = NebulaSpectrum.displayColorOf(DeepSkyType.GALAXY)
        assertEquals(DeepSkyType.GALAXY.red, galaxy.first, 1e-6f)
        assertEquals(DeepSkyType.GALAXY.green, galaxy.second, 1e-6f)
        assertEquals(DeepSkyType.GALAXY.blue, galaxy.third, 1e-6f)
    }

    @Test
    fun `暗星云不会被算成纯黑`() {
        // 暗星云没有发射线，但它在加法层里画成纯黑等于"消失"；
        // 遮挡后面的星是另一件事（未做），这里仍给一个可用于显示的暗色 tint
        val (red, green, blue) = NebulaSpectrum.displayColorOf(DeepSkyType.DARK_NEBULA)
        assertTrue("暗星云仍应有可显示的颜色（实测 $red/$green/$blue）", red + green + blue > 0.3f)
    }

    @Test
    fun `深空网格的顶点色只给亮度，色度在贴图里`() {
        val nebula =
            DeepSkyObject(
                name = "HII probe",
                type = DeepSkyType.HII_REGION,
                rightAscensionHours = 0f,
                declinationDegrees = 0f,
                magnitude = 8f,
                majorAxisArcmin = 30f,
                minorAxisArcmin = 20f,
                positionAngleDegrees = 0f,
                distanceLightYears = null,
            )
        val model =
            createDeepSkyMeshModel(
                catalog = DeepSkyCatalog(listOf(nebula), source = "test"),
                radiusM = 9.8f,
            )
        val tile = deepSkyTileOf(nebula)
        assertTrue("HII 区应取 HII 团块格", isDeepSkyTileColorBaked(tile))
        val chroma = requireNotNull(deepSkyTileChroma(tile, 0.2f, 0.1f)) { "HII 格必须烘色" }
        val tint = NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        // 贴图承担色度：这一格算出来的颜色必须就是谱线色
        assertEquals("色度红分量", tint.first, chroma.first, 1e-4f)
        assertEquals("色度绿分量", tint.second, chroma.second, 1e-4f)
        assertEquals("色度蓝分量", tint.third, chroma.third, 1e-4f)
        // 顶点色只给亮度：三通道相等（否则色度会被染两遍）
        val vertex = requireNotNull(model.colors) { "网格必须带顶点色" }.first()
        assertEquals("顶点色三通道应相等（只表亮度）", vertex.red, vertex.green, 1e-6f)
        assertEquals("顶点色三通道应相等（只表亮度）", vertex.green, vertex.blue, 1e-6f)
        assertTrue("亮度应为正（否则天体不可见）", vertex.red > 0f)
    }

    /** 两个颜色的欧氏距离（只看色度，三个通道同权）。 */
    private fun channelDistance(
        first: Triple<Float, Float, Float>,
        second: Triple<Float, Float, Float>,
    ): Float {
        val dr = first.first - second.first
        val dg = first.second - second.second
        val db = first.third - second.third
        return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
    }
}
