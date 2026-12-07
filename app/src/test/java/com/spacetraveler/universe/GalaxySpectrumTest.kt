package com.spacetraveler.universe

import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyObject
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyMorphology
import com.spacetraveler.universe.GalaxySpectrum
import com.spacetraveler.universe.GalaxyStructure
import com.spacetraveler.universe.NebulaSpectrum
import com.spacetraveler.universe.TILE_BARRED_SPIRAL_BASE
import com.spacetraveler.universe.TILE_ELLIPTICAL_BASE
import com.spacetraveler.universe.TILE_HII_PATCHES
import com.spacetraveler.universe.TILE_IRREGULAR
import com.spacetraveler.universe.TILE_LENTICULAR
import com.spacetraveler.universe.TILE_PLANETARY_RING
import com.spacetraveler.universe.TILE_REFLECTION_HAZE
import com.spacetraveler.universe.TILE_SOFT_GLOW
import com.spacetraveler.universe.TILE_SPIRAL_BASE
import com.spacetraveler.universe.TILE_STAR_GRAINS
import com.spacetraveler.universe.TILE_SUPERNOVA_SHELL
import com.spacetraveler.universe.adapter.createDeepSkyMeshModel
import com.spacetraveler.universe.deepSkyGalaxyStructure
import com.spacetraveler.universe.deepSkyTileChroma
import com.spacetraveler.universe.deepSkyTileIntensity
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星系颜色（恒星族 → CIE 色度）的回归锁。
 *
 * ## 钉住的是什么
 *
 * 颜色错在这里**根本看不出来**：模拟器截不到空间层（KB C20），真机上"旋臂偏蓝"
 * 与"整块偏蓝"只差一点点观感。能在 JVM 里钉住的是几件确定的事实：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 核球的 `r/b` 比大于旋臂 | 老星族 4800 K / 年轻星族 12 000 K 的色温搞反，整类星系红蓝颠倒 |
 * | HII 结偏粉（红蓝都高于绿） | 团块用了黑体色而不是发射线色，"粉"变成"白" |
 * | 每格色度最亮通道 = 1 | 归一化丢了，亮度会被混进色度（同一个星系忽明忽暗） |
 * | 结构分解之和 = 形状强度 | 分项与形状用了两套参数（臂在左、蓝色在右） |
 * | 烘色格 / 灰阶格的判定 | 顶点色再乘一遍类型 tint，颜色被染两遍 |
 *
 * 这些性质与设备无关：改坏色温、权重或分项，都会在这里失败。
 */
class GalaxySpectrumTest {

    /** 核球参考色（只有老星族）。 */
    private val bulgeColor = GalaxySpectrum.colorOf(GalaxyStructure(bulge = 1f, disc = 0f, arm = 0f, knot = 0f))

    /** 旋臂参考色（只有年轻星族）。 */
    private val armColor = GalaxySpectrum.colorOf(GalaxyStructure(bulge = 0f, disc = 0f, arm = 1f, knot = 0f))

    /** HII 团块参考色（只有发射线）。 */
    private val knotColor = GalaxySpectrum.colorOf(GalaxyStructure(bulge = 0f, disc = 0f, arm = 0f, knot = 1f))

    @Test
    fun `核球比旋臂更红：红蓝比更大`() {
        val bulgeRatio = bulgeColor.first / bulgeColor.third
        val armRatio = armColor.first / armColor.third
        assertTrue(
            "核球的红/蓝比（$bulgeRatio）必须大于旋臂（$armRatio）—— 老星族更红",
            bulgeRatio > armRatio + 0.2f,
        )
    }

    @Test
    fun `旋臂偏蓝白：蓝是最亮通道`() {
        assertEquals("12 000 K 的黑体 ⇒ 蓝通道应为最亮", 1f, armColor.third, 1e-4f)
        assertTrue("旋臂的红应低于蓝（实测 r=${armColor.first} b=${armColor.third}）", armColor.first < armColor.third)
    }

    @Test
    fun `核球偏黄：红最亮、绿次之、蓝最低`() {
        assertEquals("4800 K 的黑体 ⇒ 红通道应为最亮", 1f, bulgeColor.first, 1e-4f)
        assertTrue("绿应低于红（实测 g=${bulgeColor.second}）", bulgeColor.second < bulgeColor.first)
        assertTrue("蓝应是三者最低（实测 b=${bulgeColor.third}）", bulgeColor.third < bulgeColor.second)
    }

    @Test
    fun `HII 结偏粉：红与蓝都高于绿`() {
        assertTrue("粉 = 红高 + 蓝高（实测 r=${knotColor.first} g=${knotColor.second} b=${knotColor.third}）", knotColor.first > knotColor.second)
        assertTrue("蓝也应高于绿（同上）", knotColor.third > knotColor.second)
    }

    @Test
    fun `所有参考色的分量都在 0 到 1 且最亮通道为 1`() {
        for (color in GalaxySpectrum.referencePalette()) {
            for ((name, value) in listOf("r" to color.first, "g" to color.second, "b" to color.third)) {
                assertTrue("参考色 $name=$value 越界", value in 0f..1f)
            }
            assertEquals("参考色的最亮通道应为 1", 1f, maxOf(color.first, color.second, color.third), 1e-4f)
        }
    }

    @Test
    fun `空结构退化成白色而不是黑色`() {
        // 全黑的色度会在"强度=0"之外还额外把像素乘黑，且除法归一化时会得到 NaN
        val color = GalaxySpectrum.colorOf(GalaxyStructure(0f, 0f, 0f, 0f))
        assertEquals(Triple(1f, 1f, 1f), color)
    }

    @Test
    fun `椭圆星系整格同色：只有核球分量`() {
        // 椭圆星系几乎没有年轻星：格内各点的色度必须一致（这正是不需要形态渐变的理由）
        val reference = requireNotNull(deepSkyTileChroma(TILE_ELLIPTICAL_BASE + 3, 0f, 0f))
        for (radius in listOf(0.2f, 0.5f, 0.8f)) {
            for (step in 0 until 8) {
                val angle = step * 0.7853982f
                val chroma = requireNotNull(
                    deepSkyTileChroma(
                        TILE_ELLIPTICAL_BASE + 3,
                        radius * kotlin.math.cos(angle),
                        radius * kotlin.math.sin(angle),
                    ),
                )
                assertEquals("椭圆星系的色度应整格一致（r=$radius）", reference.first, chroma.first, 1e-5f)
                assertEquals("椭圆星系的色度应整格一致（r=$radius）", reference.second, chroma.second, 1e-5f)
                assertEquals("椭圆星系的色度应整格一致（r=$radius）", reference.third, chroma.third, 1e-5f)
            }
        }
    }

    @Test
    fun `旋涡星系中心比外圈更红`() {
        val center = requireNotNull(deepSkyTileChroma(TILE_SPIRAL_BASE, 0f, 0f))
        val outer = averageChroma(TILE_SPIRAL_BASE, radius = 0.62f)
        val centerRatio = center.first / center.third
        val outerRatio = outer.first / outer.third
        assertTrue(
            "中心（核球）的红/蓝比 $centerRatio 应大于 r=0.62 处的 $outerRatio",
            centerRatio > outerRatio + 0.05f,
        )
    }

    @Test
    fun `不规则星系整块偏年轻：蓝高于红`() {
        val color = averageChroma(TILE_IRREGULAR, radius = 0.4f)
        assertTrue("不规则星系年轻星占多数（实测 r=${color.first} b=${color.third}）", color.third > color.first)
    }

    @Test
    fun `HII 团块稀疏：只占旋臂面积的一小部分`() {
        // 团块铺满整条臂 = 把旋臂染成粉，与"局部粉点"是两种画面
        var inside = 0
        var withKnot = 0
        val steps = 48
        for (y in 0 until steps) {
            for (x in 0 until steps) {
                val nx = (x + 0.5f) / steps * 2f - 1f
                val ny = (y + 0.5f) / steps * 2f - 1f
                if (hypot(nx, ny) > 0.8f) continue
                val structure = requireNotNull(deepSkyGalaxyStructure(TILE_SPIRAL_BASE, nx, ny))
                if (structure.arm < 0.05f) continue
                inside++
                if (structure.knot > 0.05f) withKnot++
            }
        }
        assertTrue("臂上应有团块（否则 HII 结不存在）", withKnot > 0)
        val share = withKnot.toFloat() / inside
        assertTrue("团块应稀疏（实测占臂上 $share）", share < 0.35f)
    }

    @Test
    fun `结构分项之和等于形状强度`() {
        // 两套参数各写一遍的症状：臂在左边、蓝色在右边。
        // 只在 r ≤ 0.5 的格内比较：那里边缘淡出恒为 1，形状强度 = min(1, 分项之和)，
        // 不会再被"先夹断后淡出"的顺序干扰（外圈两者的夹断次序不同，不构成回归信号）。
        val tiles = listOf(TILE_SPIRAL_BASE, TILE_SPIRAL_BASE + 7, TILE_BARRED_SPIRAL_BASE, TILE_LENTICULAR, TILE_IRREGULAR)
        val steps = 24
        for (tile in tiles) {
            for (y in 0 until steps) {
                for (x in 0 until steps) {
                    val nx = (x + 0.5f) / steps * 2f - 1f
                    val ny = (y + 0.5f) / steps * 2f - 1f
                    if (hypot(nx, ny) > 0.5f) continue
                    val intensity = deepSkyTileIntensity(tile, nx, ny)
                    val structure = requireNotNull(deepSkyGalaxyStructure(tile, nx, ny))
                    val sum = structure.bulge + structure.disc + structure.arm
                    assertEquals(
                        "格 $tile 在 ($nx,$ny) 的分项之和不等于形状强度",
                        minOf(1f, sum),
                        intensity,
                        1e-4f,
                    )
                }
            }
        }
    }

    @Test
    fun `烘色格的判定与颜色表一致`() {
        for (tile in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
            val chroma = deepSkyTileChroma(tile, 0.1f, 0.1f)
            val baked = isDeepSkyTileColorBaked(tile)
            if (baked) {
                assertTrue("格 $tile 判为烘色，却没有颜色", chroma != null)
            } else {
                assertTrue("格 $tile 判为不烘色，却给了颜色", chroma == null)
            }
        }
    }

    @Test
    fun `星团与弥散辉光格不烘色`() {
        // 这两格被多个类型共用（球状 / 疏散星团、暗星云 / 形态未知的星系），
        // 烘一个共同颜色进去等于给它们编了同一个色
        assertNull(deepSkyTileChroma(TILE_STAR_GRAINS, 0.1f, 0.1f))
        assertNull(deepSkyTileChroma(TILE_SOFT_GLOW, 0.1f, 0.1f))
    }

    @Test
    fun `星云格烘的就是发射线色`() {
        val expected =
            mapOf(
                TILE_PLANETARY_RING to DeepSkyType.PLANETARY_NEBULA,
                TILE_HII_PATCHES to DeepSkyType.HII_REGION,
                TILE_SUPERNOVA_SHELL to DeepSkyType.SUPERNOVA_REMNANT,
                TILE_REFLECTION_HAZE to DeepSkyType.REFLECTION_NEBULA,
            )
        expected.forEach { (tile, type) ->
            val chroma = requireNotNull(deepSkyTileChroma(tile, 0.3f, 0.2f))
            val tint = NebulaSpectrum.displayColorOf(type)
            assertEquals("格 $tile 的红", tint.first, chroma.first, 1e-4f)
            assertEquals("格 $tile 的绿", tint.second, chroma.second, 1e-4f)
            assertEquals("格 $tile 的蓝", tint.third, chroma.third, 1e-4f)
        }
    }

    @Test
    fun `深空网格里星系天体的顶点色是灰阶`() {
        val galaxy =
            DeepSkyObject(
                name = "M51-like",
                type = DeepSkyType.GALAXY,
                rightAscensionHours = 0f,
                declinationDegrees = 0f,
                magnitude = 8f,
                majorAxisArcmin = 11f,
                minorAxisArcmin = 7f,
                positionAngleDegrees = 0f,
                distanceLightYears = null,
                morphology = GalaxyMorphology(GalaxyClass.SPIRAL, stage = 3),
            )
        val model =
            createDeepSkyMeshModel(
                catalog = DeepSkyCatalog(listOf(galaxy), source = "test"),
                radiusM = 9.8f,
            )
        val vertex = requireNotNull(model.colors) { "网格必须带顶点色" }.first()
        assertEquals("顶点色只给亮度（红）", vertex.red, vertex.green, 1e-6f)
        assertEquals("顶点色只给亮度（绿）", vertex.green, vertex.blue, 1e-6f)
    }

    @Test
    fun `深空网格里星团的顶点色仍带类型色度`() {
        // 星团共用一格灰阶贴图，颜色只能由顶点色承担：球状星团偏黄
        val cluster =
            DeepSkyObject(
                name = "M13-like",
                type = DeepSkyType.GLOBULAR_CLUSTER,
                rightAscensionHours = 0f,
                declinationDegrees = 0f,
                magnitude = 6f,
                majorAxisArcmin = 20f,
                minorAxisArcmin = 20f,
                positionAngleDegrees = 0f,
                distanceLightYears = null,
            )
        val model =
            createDeepSkyMeshModel(
                catalog = DeepSkyCatalog(listOf(cluster), source = "test"),
                radiusM = 9.8f,
            )
        val vertex = requireNotNull(model.colors) { "网格必须带顶点色" }.first()
        val tint = DeepSkyType.GLOBULAR_CLUSTER
        assertTrue("球状星团应偏黄：红 > 蓝（实测 r=${vertex.red} b=${vertex.blue}）", vertex.red > vertex.blue)
        assertEquals(
            "红/绿 比例应等于类型 tint 的比例",
            tint.red / tint.green,
            vertex.red / vertex.green,
            1e-3f,
        )
    }

    /** 某一格在固定半径上一圈的平均色度（避开单点落在噪声谷造成的偶然）。 */
    private fun averageChroma(tileIndex: Int, radius: Float): Triple<Float, Float, Float> {
        var sumRed = 0f
        var sumGreen = 0f
        var sumBlue = 0f
        val samples = 32
        for (step in 0 until samples) {
            val angle = step * 6.2831855f / samples
            val chroma = requireNotNull(
                deepSkyTileChroma(tileIndex, radius * kotlin.math.cos(angle), radius * kotlin.math.sin(angle)),
            )
            sumRed += chroma.first
            sumGreen += chroma.second
            sumBlue += chroma.third
        }
        return Triple(sumRed / samples, sumGreen / samples, sumBlue / samples)
    }
}
