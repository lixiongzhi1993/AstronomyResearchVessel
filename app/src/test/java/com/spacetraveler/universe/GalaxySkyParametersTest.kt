package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 程序化天空的**输入参数**回归锁（阶段 D）。
 *
 * ## 为什么参数也要单测
 *
 * 天图好不好看没法在 JVM 里断言，但"参数是否仍然自洽、是否仍然由种子决定"可以：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 同一 id 两次派生完全相等 | 引入未播种的随机源 → 同一次旅行看到两片不同的天 |
 * | 不同 id 至少一项不同 | 所有星系被派生成同一片天（"换星系不换天"） |
 * | 观察点落在薄盘内 | 观察者跑到核球里 / 盘外 → 积分退化、整片天均匀发亮 |
 * | 椭圆星系没有旋臂 | 外面看到的是椭圆、进去却有旋臂（两处形态不自洽） |
 * | 螺距角落在文献区间 | 手改常量时越过 Ringermacher & Mead 2009 的实测范围 |
 */
class GalaxySkyParametersTest {

    /** 一个固定的测试星系 id（不依赖星表加载）。 */
    private val galaxyId = "cluster:Abell 1656-G3"

    @Test
    fun `同一个星系两次派生完全相等`() {
        assertEquals(
            "天图参数必须由 id 决定：同一次旅行不能因为启动顺序不同看到两片天",
            GalaxySkyParametersDerivation.of(galaxyId),
            GalaxySkyParametersDerivation.of(galaxyId),
        )
    }

    @Test
    fun `不同星系派生出的参数不同`() {
        val first = GalaxySkyParametersDerivation.of(galaxyId)
        val second = GalaxySkyParametersDerivation.of("cluster:Abell 1656-G7")
        assertNotEquals("换一个星系必须至少换一项参数（否则天图完全一样）", first, second)
    }

    @Test
    fun `观察者落在薄盘内部`() {
        val parameters = GalaxySkyParametersDerivation.of(galaxyId)
        assertTrue(
            "观察者银心距 ${parameters.observerRadiusKpc} kpc 必须落在 6–10.5 kpc（派生值区间）",
            parameters.observerRadiusKpc in 6f..10.5f,
        )
        assertTrue(
            "观察者高度 ${parameters.observerHeightKpc} kpc 必须在薄盘标高以内（±0.12 kpc）",
            parameters.observerHeightKpc >= -0.12f && parameters.observerHeightKpc <= 0.12f,
        )
        assertTrue("派生出的观察点必须能积出盘面天图", parameters.observerIsInsideDisk)
    }

    @Test
    fun `形态与外部看到的星系类型一致`() {
        val parameters = GalaxySkyParametersDerivation.of(galaxyId)
        val morphology = GalacticSkyLayout.morphologyOfGalaxy(galaxyId)
        assertEquals(
            "外面看到什么形状，进去就该看到什么形状：同一个种子必须给出同一个 class",
            morphology.galaxyClass,
            parameters.galaxyClass,
        )
        if (parameters.galaxyClass == GalaxyClass.ELLIPTICAL) {
            assertEquals("椭圆星系没有旋臂密度波", 0f, parameters.armStrength, 0f)
        } else {
            assertTrue("旋涡星系必须有非零旋臂振幅", parameters.armStrength > 0f)
        }
    }

    @Test
    fun `螺距角落在文献区间内`() {
        val parameters = GalaxySkyParametersDerivation.of(galaxyId)
        val base =
            if (parameters.galaxyClass == GalaxyClass.ELLIPTICAL) {
                GalaxySkyParametersDerivation.ELLIPTICAL_PITCH_ANGLE_DEGREES
            } else {
                GalaxySkyParametersDerivation.SPIRAL_PITCH_ANGLE_DEGREES
            }
        val jitter = GalaxySkyParametersDerivation.PITCH_ANGLE_JITTER_DEGREES
        assertTrue(
            "螺距角 ${parameters.pitchAngleDegrees}° 必须在基准 ±$jitter° 内（Ringermacher & Mead 2009）",
            parameters.pitchAngleDegrees in (base - jitter)..(base + jitter),
        )
    }

    @Test
    fun `所有尺度参数都为正且有限`() {
        val parameters = GalaxySkyParametersDerivation.of(galaxyId)
        val positive =
            listOf(
                parameters.thinScaleLengthKpc,
                parameters.thinScaleHeightKpc,
                parameters.thickScaleLengthKpc,
                parameters.thickScaleHeightKpc,
                parameters.haloFlattening,
                parameters.bulgeRadiusKpc,
                parameters.bulgeFlattening,
                parameters.bulgeWeight,
                parameters.dustScaleLengthKpc,
                parameters.dustHeightKpc,
                parameters.dustInnerHoleKpc,
            )
        positive.forEach { value ->
            assertTrue("尺度参数必须是有限正数：$value", value.isFinite() && value > 0f)
        }
        assertTrue(
            "尘埃中心抑制比例必须在 (0, 1]：0 会让中心完全没有尘埃，>1 会变成负尘埃",
            parameters.dustInnerHoleFraction > 0f && parameters.dustInnerHoleFraction <= 1f,
        )
    }
}
