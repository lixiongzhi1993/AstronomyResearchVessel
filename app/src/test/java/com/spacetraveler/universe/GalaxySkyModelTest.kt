package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 程序化天空的**物理内核**回归锁（阶段 D）。
 *
 * ## 这里断言的是"文献锚点"，不是"好不好看"
 *
 * 观感由 `GalaxySkyTexture` 的细节层与显示映射决定，JVM 里没法验。
 * 但模型本身必须满足两条可核对的文献事实（Leinert et al. 1998, Table 24）：
 * 银心方向 22.92 mag/arcsec²、北银极 23.83 mag/arcsec²，容差 ±1.2 mag
 * （调研稿 §4.5 记录了模型本身的系统误差是 1.0–1.7 mag，容差比它略紧）。
 *
 * ## 为什么用"能算出来的性质"而不是固定数值
 *
 * 参数由 `galaxyId` 派生、会随抖动变化：把某个吉他的星等钉成常量，
 * 下次调抖动幅度就会误报。所以断言的是**关系**（银心比银极亮、盘面有消光、
 * 整个天图不出现 NaN / 极端值），这些关系在任何合法参数下都必须成立。
 */
class GalaxySkyModelTest {

    /** 测试用星系：与参数测试同一个 id。 */
    private val model =
        GalaxySkyModel(GalaxySkyParametersDerivation.of("cluster:Abell 1656-G3"))

    @Test
    fun `银心方向钉在 Leinert 锚点上`() {
        val centerMag = model.magnitudeOf(model.centerRadiance)
        assertEquals(
            "标定零点就是按这条定的：$centerMag 应等于 ${GalaxySkyModel.REFERENCE_CENTER_MAG}",
            GalaxySkyModel.REFERENCE_CENTER_MAG,
            centerMag,
            1e-3f,
        )
    }

    @Test
    fun `北银极落在 Leinert 容差内`() {
        val pole = model.sample(0f, 90f)
        val poleMag = model.magnitudeOf(pole.radiance)
        val delta = kotlin.math.abs(poleMag - GalaxySkyModel.REFERENCE_POLE_MAG)
        assertTrue(
            "北银极 $poleMag mag（锚点 ${GalaxySkyModel.REFERENCE_POLE_MAG}，差 $delta）" +
                "超出 ${GalaxySkyModel.ANCHOR_TOLERANCE_MAG} mag 容差：盘的标高 / 晕比例可能被改坏了",
            delta <= GalaxySkyModel.ANCHOR_TOLERANCE_MAG,
        )
    }

    @Test
    fun `银心比银极亮`() {
        assertTrue(
            "看向星系中心必须比看向极点亮（盘 + 核球 vs 晕）",
            model.centerRadiance > model.sample(0f, 90f).radiance,
        )
    }

    @Test
    fun `盘面视线有尘埃消光而极区几乎没有`() {
        val plane = model.sample(90f, 0f)
        val pole = model.sample(0f, 90f)
        assertTrue("沿盘面看出去必须有可观的消光，实测 A_V=${plane.extinctionAv}", plane.extinctionAv > 0.5f)
        assertTrue("看向极点不该被盘面尘埃吃掉，实测 A_V=${pole.extinctionAv}", pole.extinctionAv < 1f)
        assertTrue("盘面消光必须大于极点", plane.extinctionAv > pole.extinctionAv)
    }

    @Test
    fun `反银心方向比银心方向暗`() {
        val towardCenter = model.sample(0f, 0f).radiance
        val towardAntiCenter = model.sample(180f, 0f).radiance
        assertTrue("离开核球的方向必须更暗", towardAntiCenter < towardCenter)
    }

    @Test
    fun `颜色分量都是有限值且落在 0 到 1`() {
        for (longitude in listOf(0f, 90f, 180f, 270f)) {
            for (latitude in listOf(-80f, -30f, 0f, 30f, 80f)) {
                val sample = model.sample(longitude, latitude)
                listOf(sample.red, sample.green, sample.blue).forEach { channel ->
                    assertTrue("颜色分量必须有限：$channel @($longitude, $latitude)", channel.isFinite())
                    assertTrue("颜色分量必须落在 0–1：$channel @($longitude, $latitude)", channel in 0f..1f)
                }
                assertTrue(
                    "面亮度必须为正且有限：${sample.radiance} @($longitude, $latitude)",
                    sample.radiance.isFinite() && sample.radiance > 0f,
                )
                assertTrue(
                    "消光不能为负：${sample.extinctionAv} @($longitude, $latitude)",
                    sample.extinctionAv.isFinite() && sample.extinctionAv >= 0f,
                )
            }
        }
    }

    @Test
    fun `非有限输入不会把天图弄崩`() {
        val nan = model.sample(Float.NaN, Float.NaN)
        val infinite = model.sample(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        listOf(nan, infinite).forEach { sample ->
            assertTrue("面亮度必须退化为有限值", sample.radiance.isFinite())
            assertTrue("消光必须退化为有限值", sample.extinctionAv.isFinite())
        }
    }

    @Test
    fun `显示亮度以银心为上限并随面亮度单调`() {
        assertEquals(
            "银心就是贴图亮度的上限，超过它会把窗面过曝成白墙",
            GalaxySkyModel.DISPLAY_PEAK,
            model.displayBrightness(model.centerRadiance),
            1e-4f,
        )
        val poleBrightness = model.displayBrightness(model.sample(0f, 90f).radiance)
        assertTrue("银极必须比银心暗（贴图要有层次）", poleBrightness < GalaxySkyModel.DISPLAY_PEAK)
        assertTrue("贴图亮度不得为负", poleBrightness >= 0f)
    }
}
