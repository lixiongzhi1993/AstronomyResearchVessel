package com.spacetraveler.universe

import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DeepSkyObject
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyMorphology
import com.spacetraveler.universe.adapter.deepSkyTileUvRect
import com.spacetraveler.universe.deepSkyTileIntensity
import com.spacetraveler.universe.deepSkyTileOf
import com.spacetraveler.universe.surfaceBrightnessFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 深空天体外观规则的单元测试。
 *
 * 断言的依据是 `docs/astronomy/deep-sky-catalog.md` 与 `DeepSkyAppearance.kt` 的推导注释：
 * 形状由星表数据（形态 / 表面亮度）决定，任何一条映射被改坏都应该在这里失败，
 * 而不是等装到模拟器上看截图（KB C20：空间层截图的亮度不可靠）。
 *
 * 断言尽量用**相对关系**（阶段码加 1 → 格号加 1、棒旋比旋涡偏移 8）而不是裸数字，
 * 这样调整图集布局时不会连带改一堆测试。
 */
class DeepSkyAppearanceTest {

    /** 造一个只关心"形态"字段的星系；其余字段取不影响判定的常数。 */
    private fun galaxy(
        morphology: GalaxyMorphology?,
        type: DeepSkyType = DeepSkyType.GALAXY,
        surfaceBrightness: Float? = null,
    ): DeepSkyObject =
        DeepSkyObject(
            name = "test",
            type = type,
            rightAscensionHours = 0f,
            declinationDegrees = 0f,
            magnitude = 9f,
            majorAxisArcmin = 5f,
            minorAxisArcmin = 3f,
            positionAngleDegrees = 0f,
            distanceLightYears = null,
            morphology = morphology,
            surfaceBrightness = surfaceBrightness,
        )

    private fun spiralTile(galaxyClass: GalaxyClass, stage: Int): Int =
        deepSkyTileOf(galaxy(GalaxyMorphology(galaxyClass, stage)))

    @Test
    fun `旋涡与棒旋按阶段连续取格`() {
        // 阶段码 a…m 对应 0…7：阶段每加 1，格号必须恰好加 1
        for (stage in 0 until 7) {
            assertEquals(
                "旋涡阶段 $stage → ${stage + 1} 应连续取格",
                spiralTile(GalaxyClass.SPIRAL, stage) + 1,
                spiralTile(GalaxyClass.SPIRAL, stage + 1),
            )
            assertEquals(
                "棒旋阶段 $stage → ${stage + 1} 应连续取格",
                spiralTile(GalaxyClass.BARRED_SPIRAL, stage) + 1,
                spiralTile(GalaxyClass.BARRED_SPIRAL, stage + 1),
            )
            assertEquals(
                "椭圆阶段 $stage → ${stage + 1} 应连续取格",
                spiralTile(GalaxyClass.ELLIPTICAL, stage) + 1,
                spiralTile(GalaxyClass.ELLIPTICAL, stage + 1),
            )
        }
    }

    @Test
    fun `三类星系占三段互不重叠的格`() {
        val elliptical = spiralTile(GalaxyClass.ELLIPTICAL, 0)
        val spiral = spiralTile(GalaxyClass.SPIRAL, 0)
        val barred = spiralTile(GalaxyClass.BARRED_SPIRAL, 0)
        assertEquals("旋涡段应比椭圆段偏移 8 格", elliptical + 8, spiral)
        assertEquals("棒旋段应比旋涡段偏移 8 格", spiral + 8, barred)
    }

    @Test
    fun `形态未知与非星系按类型选格`() {
        // 形态码解析失败时不能假装知道形状
        assertEquals(
            deepSkyTileOf(galaxy(null, type = DeepSkyType.GALAXY)),
            deepSkyTileOf(galaxy(GalaxyMorphology(GalaxyClass.UNKNOWN, 3))),
        )
        // 不同类型必须拿到不同的格，否则"行星状星云的环"就白做了
        val types =
            listOf(
                DeepSkyType.GLOBULAR_CLUSTER,
                DeepSkyType.PLANETARY_NEBULA,
                DeepSkyType.HII_REGION,
                DeepSkyType.SUPERNOVA_REMNANT,
                DeepSkyType.REFLECTION_NEBULA,
                DeepSkyType.GALAXY,
            ).map { deepSkyTileOf(galaxy(null, type = it)) }
        assertEquals("六种类型应有六种画法", 6, types.toSet().size)
    }

    @Test
    fun `每一格的边缘都归零`() {
        // 四边形边界不归零会露出方框（这是贴图外观的硬要求）
        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            assertEquals("格 $tile 在 (+1,0) 处应为 0", 0f, deepSkyTileIntensity(tile, 1f, 0f), 1e-6f)
            assertEquals("格 $tile 在 (0,+1) 处应为 0", 0f, deepSkyTileIntensity(tile, 0f, 1f), 1e-6f)
            assertEquals("格 $tile 在 (0.99,0.99) 处应接近 0", 0f, deepSkyTileIntensity(tile, 0.99f, 0.99f), 0.02f)
        }
    }

    @Test
    fun `所有格都有可见的内容`() {
        // 2068 个天体都靠这张图集显示，任何一格全黑就等于"这个天体消失"。
        // 不要求中心最亮（超新星遗迹本来就是壳层，内部可以空）
        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            var peak = 0f
            for (gridY in -5..5) {
                for (gridX in -5..5) {
                    val value = deepSkyTileIntensity(tile, gridX / 6f, gridY / 6f)
                    if (value > peak) peak = value
                }
            }
            assertTrue("格 $tile 的峰值强度应大于 0.2（实测 $peak）", peak > 0.2f)
        }
    }

    @Test
    fun `旋臂在角向有起伏`() {
        // 中段半径上扫一圈：有旋臂就会"明明暗暗"，没有旋臂（或旋臂被算成同心环）则几乎不变
        val tile = spiralTile(GalaxyClass.SPIRAL, 3)
        var minimum = Float.MAX_VALUE
        var maximum = 0f
        for (step in 0 until 360) {
            val angle = Math.toRadians(step.toDouble()).toFloat()
            val radius = 0.45f
            val value = deepSkyTileIntensity(tile, radius * kotlin.math.cos(angle), radius * kotlin.math.sin(angle))
            if (value < minimum) minimum = value
            if (value > maximum) maximum = value
        }
        assertTrue("旋臂峰值应明显高于臂间（实测 $maximum vs $minimum）", maximum > minimum * 1.4f)
    }

    @Test
    fun `棒旋的棒沿长轴更亮`() {
        val tile = spiralTile(GalaxyClass.BARRED_SPIRAL, 1)
        val alongBar = deepSkyTileIntensity(tile, 0.32f, 0f)
        val acrossBar = deepSkyTileIntensity(tile, 0f, 0.32f)
        assertTrue("棒上 $alongBar 应亮于垂直于棒的方向 $acrossBar", alongBar > acrossBar * 1.3f)
    }

    @Test
    fun `彩色星云壳保留局部结构但没有一整圈等亮边缘`() {
        for ((tile, radius) in listOf(TILE_PLANETARY_RING to 0.55, TILE_SUPERNOVA_SHELL to 0.62)) {
            val rim = List(64) { step ->
                val angle = step * Math.PI / 32
                deepSkyTileIntensity(tile, (radius * kotlin.math.cos(angle)).toFloat(), (radius * kotlin.math.sin(angle)).toFloat())
            }
            assertTrue("格 $tile 必须有发射区", rim.max() > 0.25f)
            assertTrue("格 $tile 必须有缺口", rim.count { it < rim.max() * 0.25f } >= 10)
        }
    }

    @Test
    fun `行星状星云画成环而不是实心点`() {
        val tile = deepSkyTileOf(galaxy(null, type = DeepSkyType.PLANETARY_NEBULA))
        val atRing = deepSkyTileIntensity(tile, 0.55f, 0f)
        val insideRing = deepSkyTileIntensity(tile, 0.30f, 0f)
        assertTrue("壳层 $atRing 应亮于壳内 $insideRing", atRing > insideRing)
    }

    @Test
    fun `面亮度只做温和修正且单调`() {
        assertEquals(1f, surfaceBrightnessFactor(null), 1e-6f)
        assertEquals("18 等是映射的最亮端", 1f, surfaceBrightnessFactor(18f), 1e-6f)
        assertEquals("25.5 等及更暗压到下限", 0.55f, surfaceBrightnessFactor(25.5f), 1e-6f)
        assertEquals("28 等也不能压到 0（否则与没有这个天体混淆）", 0.55f, surfaceBrightnessFactor(28f), 1e-6f)

        // 面亮度越大（数值越小）→ 显示越亮
        var previous = -1f
        for (sb in listOf(18f, 20f, 22f, 24f, 25.5f)) {
            val factor = surfaceBrightnessFactor(sb)
            assertTrue("sb=$sb 的系数应不高于更亮的面亮度", factor <= previous || previous < 0f)
            previous = factor
        }
    }

    @Test
    fun `方形天体有可见的铺开范围`() {
        // 星系是"面"不是"点"：半半径处必须有可辨的亮度，同时中心不能让整块饱和。
        // 第一版 de Vaucouleurs 的 r_e 取了 0.05，半个半径处已经是 0.005 —— 画出来就是一个小点。
        val discTiles =
            listOf(
                spiralTile(GalaxyClass.ELLIPTICAL, 0),
                spiralTile(GalaxyClass.ELLIPTICAL, 7),
                spiralTile(GalaxyClass.SPIRAL, 0),
                spiralTile(GalaxyClass.SPIRAL, 7),
                spiralTile(GalaxyClass.BARRED_SPIRAL, 0),
                spiralTile(GalaxyClass.BARRED_SPIRAL, 7),
            )
        for (tile in discTiles) {
            val atHalfRadius = deepSkyTileIntensity(tile, 0.5f, 0f)
            assertTrue("格 $tile 在半半径处应仍有亮度（实测 $atHalfRadius）", atHalfRadius > 0.02f)
        }
        // 椭圆星系的中心不能顶在 1（否则中心摊成一块平顶白盘）；旋涡有明亮核球，允许饱和
        for (stage in 0..7) {
            val tile = spiralTile(GalaxyClass.ELLIPTICAL, stage)
            val atCenter = deepSkyTileIntensity(tile, 0f, 0f)
            assertTrue("椭圆格 $tile 的中心不应顶在饱和值 1（实测 $atCenter）", atCenter <= 0.96f)
        }

        // 椭圆星系沿任意方向都必须单调变暗（没有旋臂，出现"环"或"双峰"就是参数写错了）
        for (stage in 0..7) {
            val tile = spiralTile(GalaxyClass.ELLIPTICAL, stage)
            var previous = Float.MAX_VALUE
            for (step in 3..10) {
                val value = deepSkyTileIntensity(tile, step / 10f, 0f)
                assertTrue(
                    "椭圆格 $tile 在 r=${step / 10f} 处不应变亮（$value > $previous）",
                    value <= previous + 1e-4f,
                )
                previous = value
            }
        }
    }

    @Test
    fun `UV 矩形落在自己的格内且不跨界`() {
        val tileSpan = 1f / DEEP_SKY_ATLAS_TILE_COUNT
        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            val rect = deepSkyTileUvRect(tile)
            assertTrue("格 $tile 左边界应在格内", rect.u0 >= tile * tileSpan)
            assertTrue("格 $tile 右边界应在格内", rect.u1 <= (tile + 1) * tileSpan)
            assertTrue("格 $tile 的左边界应小于右边界", rect.u0 < rect.u1)
            // v 占满整行、但必须内缩半个纹素（避免采样到图像外）
            assertTrue("v 下边界应大于 0", rect.v0 > 0f)
            assertTrue("v 上边界应小于 1", rect.v1 < 1f)
        }
    }
}
