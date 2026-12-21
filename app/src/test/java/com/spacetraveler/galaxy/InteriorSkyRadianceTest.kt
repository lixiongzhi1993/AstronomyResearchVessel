package com.spacetraveler.galaxy

import com.spacetraveler.universe.GalaxyModelRecipe
import com.spacetraveler.universe.adapter.displayBrightness
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内部天图**标定层**（积分器 + 未分辨星光底光）的回归锁。
 *
 * ## 锁什么
 *
 * 1. 底光补上之后，北银极落在 Leinert 锚点（23.83 mag/arcsec²）附近 —— 这是 P4 的验收口径；
 * 2. 中心仍然是全图最亮（贴图亮度 = 1），底光不能把带压平到看不出中心；
 * 3. 颜色、消光、非有限输入都退化得干净（一张天图是一条 `TextureResource`，一个 NaN 就整张报废）。
 *
 * ## 为什么用银河系配方
 *
 * 与 `InteriorGalaxySkyTest` 同一份（`GalaxyParameters.milkyWay(seed = 7)`）：
 * 换配方就换了一颗星系，锚点断言只在"银河系"这颗上有意义。
 */
class InteriorSkyRadianceTest {

    private val radiance = InteriorSkyRadiance(
        parameters = InteriorSkyParameters(),
        galaxy = GalaxyParameters.milkyWay(seed = 7L),
    )

    @Test
    fun `底光补上后北银极落在锚点上`() {
        val pole = radiance.sample(0.0, 90.0)
        val poleMag = radiance.magnitudeOf(pole.radiance)
        println(
            "P4-CALIBRATION: 中心 L=${radiance.centerRadiance}, 底光 L=${radiance.ambientRadiance}, " +
                "北银极 L=${pole.radiance} → $poleMag mag（锚点 ${InteriorSkyRadiance.ANCHOR_POLE_MAG}）",
        )
        assertTrue(
            "北银极 $poleMag mag 偏离锚点 ${InteriorSkyRadiance.ANCHOR_POLE_MAG} 超过 0.15 mag：" +
                "底光比例或积分形状被改动了",
            abs(poleMag - InteriorSkyRadiance.ANCHOR_POLE_MAG) <= 0.15,
        )
    }

    @Test
    fun `中心仍是全图最亮，极区压暗到能看出带`() {
        assertEquals(
            "中心方向的贴图亮度必须正好等于上限",
            1.0,
            radiance.displayBrightness(radiance.centerRadiance),
            1e-6,
        )
        val pole = radiance.displayBrightness(radiance.sample(0.0, 90.0).radiance)
        // 2026-11-15 实测（旧曲线 = 总亮度直接开方）：极区 0.65、带 : 极 = 1.20 : 1，
        // 出图后整片天是一块亮灰。新曲线扣掉底光再开方，极区落在 0.20 附近。
        assertTrue("极区必须明显暗于中心（否则天球被底光压平）：$pole", pole in 0.05..0.35)
        assertTrue(
            "带 : 极 的显示对比度必须 ≥ 3（低于这个值肉眼看不出银河带）：${1.0 / pole}",
            1.0 / pole >= 3.0,
        )
    }

    @Test
    fun `贴图亮度随面亮度单调且被钳在 0 到 1`() {
        val values = listOf(0.0, 1e-6, 0.01, 0.1, 1.0, 10.0).map { radiance.displayBrightness(it) }
        values.zipWithNext { lower, higher ->
            assertTrue("亮度必须单调不减：$values", higher >= lower)
        }
        values.forEach { assertTrue("亮度必须落在 0–1：$it", it in 0.0..1.0) }
    }

    @Test
    fun `所有方向的颜色与消光都是有限值`() {
        for (longitude in listOf(0.0, 90.0, 180.0, 270.0)) {
            for (latitude in listOf(-85.0, -20.0, 0.0, 20.0, 85.0)) {
                val sample = radiance.sample(longitude, latitude)
                assertTrue("亮度必须有限且为正", sample.radiance.isFinite() && sample.radiance > 0.0)
                listOf(sample.red, sample.green, sample.blue).forEach { channel ->
                    assertTrue("颜色分量必须有限：$channel", channel.isFinite())
                    assertTrue("颜色分量必须落在 0–1：$channel", channel in 0.0..1.0)
                }
                assertTrue("消光不能为负：${sample.extinctionAv}", sample.extinctionAv >= 0.0)
            }
        }
    }

    @Test
    fun `盘面视线的消光远大于极区`() {
        // 沿盘面最长的视线是**朝银心**（l = 0）：视线在薄片里走满十几天 kpc，累积消光最大。
        // 2026-11-24 实测：l = 0°、b = 0° 是 0.85 mag；l = 90° 只是从太阳轨道**切线擦过**
        // 薄片，几何路径短，只有 0.01 mag —— 这不是"没有尘埃"，是"这一条视线几乎没穿尘埃"。
        val center = radiance.sample(0.0, 0.0).extinctionAv
        val tangent = radiance.sample(90.0, 0.0).extinctionAv
        val pole = radiance.sample(0.0, 90.0).extinctionAv
        println("DUST-AV: 银心方向 $center mag，切线方向 $tangent mag，北银极 $pole mag")
        assertTrue("朝银心的盘面视线必须看得到尘埃：$center", center > 0.5)
        assertTrue("极区几乎无尘：$pole vs $center", pole < center)
        assertTrue("切线方向不该比朝银心更脏：$tangent vs $center", tangent < center)
    }

    @Test
    fun `非有限输入退化成有限样本`() {
        listOf(
            radiance.sample(Double.NaN, Double.NaN),
            radiance.sample(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY),
        ).forEach { sample ->
            assertTrue("亮度必须有限", sample.radiance.isFinite())
            assertTrue("消光必须有限", sample.extinctionAv.isFinite())
        }
    }

    @Test
    fun `同一星系 id 的天图完全可复现`() {
        val id = "galaxy:p4-repeat"
        val first = InteriorSkyRadiance(InteriorSkyParameters(), GalaxyModelRecipe.of(id))
        val second = InteriorSkyRadiance(InteriorSkyParameters(), GalaxyModelRecipe.of(id))
        for (latitude in listOf(-60.0, 0.0, 45.0)) {
            for (longitude in listOf(0.0, 120.0, 240.0)) {
                assertEquals(
                    "同 id 同方向的亮度必须一致 @($longitude, $latitude)",
                    first.sample(longitude, latitude).radiance,
                    second.sample(longitude, latitude).radiance,
                    1e-12,
                )
            }
        }
    }
}
