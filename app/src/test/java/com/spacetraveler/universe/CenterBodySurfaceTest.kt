package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.star.StarAppearance
import com.spacetraveler.star.StarSurfaceDisc
import com.spacetraveler.universe.CenterBodySurface
import com.spacetraveler.universe.CenterBodySurfaceStyle
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.centerBodySurfaceOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「中心天体的表面该长什么样」的回归锁。
 *
 * ## 为什么这一层要单测
 *
 * 黑洞 / 中子星 / 恒星在**位置与角径**上完全一样（都是抵达时正前方的 14° 中心天体），
 * 差别只在表面：有没有米粒、有没有黑子、光晕用日冕还是吸积盘。
 * 这些参数一旦写错，窗外看到的是"长着米粒的黑洞"或"会喷火的中子星" ——
 * 而空间层截不到图（KB C20），只能靠人眼在真机前发现。所以把它钉在数值上。
 *
 * 这里**不**断言颜色数值（那是黑体拟合的事），只断言"类型 → 表面"的映射：
 * 阴影必须近黑、致密残骸必须平滑、光晕必须有颜色且不依赖阴影。
 *
 * 2026-11-26 起日珥层删除，`prominencesVisible` 字段随之移除（`docs/bugs/BUG-0202`）。
 */
class CenterBodySurfaceTest {

    /** 造一个天体：[kind] 决定表面，颜色随便给一个蓝白（吸积盘亮温的样子）。 */
    private fun bodyOf(
        kind: SkyBodyKind,
        red: Float = 0.86f,
        green: Float = 0.91f,
        blue: Float = 1f,
    ): SkyBody =
        SkyBody(
            direction = Vec3(0f, 0f, -1f),
            halfAngleDegrees = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            red = red,
            green = green,
            blue = blue,
            kind = kind,
            label = "A1656-G3-S1 A",
        )

    @Test
    fun `光球用线性色烘焙后只编码一次光谱色`() {
        for (kelvin in listOf(3000f, 5772f, 18000f)) {
            val (r, g, b) = kelvinToRgb(kelvin)
            val body = bodyOf(SkyBodyKind.STAR, r, g, b)
            val appearance = centerBodySurfaceOf(body, 1L, kelvin.toDouble())!!.appearance
            val smooth = appearance.copy(granulationAmplitude = 0f, spotCoverage = 0f)
            val pixel = StarSurfaceDisc.renderArgb(1, smooth, srgbEncoded = true).single()
            assertEquals(r, ((pixel ushr 16) and 255) / 255f, 0.002f)
            assertEquals(g, ((pixel ushr 8) and 255) / 255f, 0.002f)
            assertEquals(b, (pixel and 255) / 255f, 0.002f)
        }
    }

    @Test
    fun `恒星走光球`() {
        val surface = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L)!!
        assertEquals(CenterBodySurfaceStyle.PHOTOSPHERE, surface.style)
        assertEquals(
            "恒星的米粒组织必须是非零默认值（否则圆面是一块平涂）",
            StarAppearance.DEFAULT_GRANULATION_AMPLITUDE,
            surface.appearance.granulationAmplitude,
            1e-6f,
        )
        assertEquals(
            "恒星的黑子覆盖率必须是非零默认值",
            StarAppearance.DEFAULT_SPOT_COVERAGE,
            surface.appearance.spotCoverage,
            1e-6f,
        )
        assertNull("恒星的光晕色沿用'由光球色推日冕色'，不要在这里另编一个", surface.glowColor)
    }

    @Test
    fun `中子星是平滑高温面`() {
        val surface = centerBodySurfaceOf(bodyOf(SkyBodyKind.NEUTRON_STAR), seed = 7L)!!
        assertEquals(CenterBodySurfaceStyle.SMOOTH_COMPACT, surface.style)
        assertEquals("中子星外壳没有对流米粒", 0f, surface.appearance.granulationAmplitude, 1e-6f)
        assertEquals("中子星没有黑子", 0f, surface.appearance.spotCoverage, 1e-6f)
    }

    @Test
    fun `白矮星是平滑高温面`() {
        val surface = centerBodySurfaceOf(bodyOf(SkyBodyKind.WHITE_DWARF), seed = 7L)!!
        assertEquals(CenterBodySurfaceStyle.SMOOTH_COMPACT, surface.style)
        assertEquals("白矮星是简并电子气表面，没有对流米粒", 0f, surface.appearance.granulationAmplitude, 1e-6f)
        assertEquals("白矮星没有黑子", 0f, surface.appearance.spotCoverage, 1e-6f)
    }

    @Test
    fun `黑洞是近黑阴影加吸积盘亮环`() {
        val surface = centerBodySurfaceOf(bodyOf(SkyBodyKind.BLACK_HOLE), seed = 7L)!!
        assertEquals(CenterBodySurfaceStyle.ACCRETION_SHADOW, surface.style)
        val shadow = surface.appearance.baseColor
        assertEquals(0f, shadow.red, 0f)
        assertTrue(
            "阴影必须是近黑（< 0.05）：压暗蓝白恒星色会读成'一颗很暗的蓝星'，不是黑洞",
            shadow.red < 0.05f && shadow.green < 0.05f && shadow.blue < 0.05f,
        )
        assertTrue("阴影必须三通道中性：有色调就不是'什么都看不见'", shadow.red == shadow.green && shadow.green == shadow.blue)
        val glow = surface.glowColor ?: error("黑洞的光晕（吸积盘）必须有颜色")
        assertTrue("吸积盘要能压过背景星（峰值 > 0.5）", maxOf(glow.red, glow.green, glow.blue) > 0.5f)
    }

    @Test
    fun `黑洞的光晕基色是中性白`() {
        // 盘面的蓝白 / 橙红色差来自逐像素的多普勒频移，已经烘进贴图
        // （`createBlackHoleLensTexture`）。材质基色再乘一个天体的蓝白色，
        // 会把朝向侧与背离侧的色温差洗成同一个色调 —— 那正是黑洞最好认的特征。
        val surface = centerBodySurfaceOf(bodyOf(SkyBodyKind.BLACK_HOLE), seed = 11L)!!
        val glow = surface.glowColor ?: error("黑洞的光晕（吸积盘）必须有基色（脉动要乘在它上面）")
        assertEquals("三通道必须相等（中性白）", glow.red, glow.green, 1e-6f)
        assertEquals("三通道必须相等（中性白）", glow.green, glow.blue, 1e-6f)
        assertEquals("基色必须是白（1.0）：亮度已经由贴图的曝光决定", 1f, glow.red, 1e-6f)
    }

    @Test
    fun `黑洞阴影与吸积盘温度无关`() {
        // 两种极端盘温（偏红 / 偏蓝）：阴影必须完全一样。
        // 这一条防的是"把天体色乘一个系数当阴影"的写法 —— 那样盘越蓝阴影越蓝。
        val cool = centerBodySurfaceOf(bodyOf(SkyBodyKind.BLACK_HOLE, 1f, 0.55f, 0.35f), seed = 11L)!!
        val hot = centerBodySurfaceOf(bodyOf(SkyBodyKind.BLACK_HOLE, 0.7f, 0.82f, 1f), seed = 11L)!!
        assertEquals("阴影是纯黑的，不该跟着盘的温度变", cool.appearance.baseColor, hot.appearance.baseColor)
        assertEquals(
            "光晕基色是中性白，也不该跟着天体色变（颜色在贴图里）",
            cool.glowColor,
            hot.glowColor,
        )
    }

    @Test
    fun `行星与星系不走真球`() {
        assertNull("行星永远走 impostor", centerBodySurfaceOf(bodyOf(SkyBodyKind.PLANET), seed = 1L))
        assertNull(
            "星系 / 核球是深空光斑，不是球体（它的角径是显示约定）",
            centerBodySurfaceOf(bodyOf(SkyBodyKind.GALAXY), seed = 1L),
        )
    }

    @Test
    fun `温度改变光球质感 —— 热星更平、冷星更斑驳`() {
        // 同一颗星、同一个种子，只换温度：米粒与黑子必须跟着谱型走
        val sun = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L, effectiveTemperatureK = 5_772.0)!!
        val hot = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L, effectiveTemperatureK = 20_000.0)!!
        val cool = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L, effectiveTemperatureK = 3_200.0)!!
        assertTrue(
            "B 型外层是辐射区，米粒 ${hot.appearance.granulationAmplitude} 必须弱于太阳 " +
                "${sun.appearance.granulationAmplitude}",
            hot.appearance.granulationAmplitude < sun.appearance.granulationAmplitude,
        )
        assertTrue(
            "M 型深对流，米粒 ${cool.appearance.granulationAmplitude} 必须强于太阳 " +
                "${sun.appearance.granulationAmplitude}",
            cool.appearance.granulationAmplitude > sun.appearance.granulationAmplitude,
        )
        assertEquals("没有对流区就没有黑子", 0f, hot.appearance.spotCoverage, 0f)
    }

    @Test
    fun `缺省温度就是太阳档`() {
        // 传入的缺省值必须与显式给太阳温度逐位相同（否则单测与生产路径画两种表面）
        val implicit = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L)!!
        val explicit =
            centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L, effectiveTemperatureK = 5_772.0)!!
        assertEquals(implicit, explicit)
    }

    @Test
    fun `圆面贴图配方能吃三种表面 —— 恒星有颗粒起伏、致密残骸严格平滑、黑洞近黑`() {
        // 取同一半径的一圈方向：只有临边昏暗时亮度必须处处相等；
        // 有米粒 / 黑子时才会有起伏。这一条同时卡住"致密残骸浮出米粒"与"黑洞画出表面"。
        fun ringBrightness(surface: CenterBodySurface): List<Float> {
            val out = FloatArray(3)
            return (0..15).map { step ->
                val angle = step * Math.PI / 8.0
                val x = 0.5 * kotlin.math.cos(angle)
                val y = 0.5 * kotlin.math.sin(angle)
                val z = kotlin.math.sqrt(1.0 - x * x - y * y)
                StarSurfaceDisc.colorInto(x, y, z, surface.appearance, out)
                maxOf(out[0], out[1], out[2])
            }
        }

        val star = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 7L)!!
        val neutron = centerBodySurfaceOf(bodyOf(SkyBodyKind.NEUTRON_STAR), seed = 7L)!!
        val whiteDwarf = centerBodySurfaceOf(bodyOf(SkyBodyKind.WHITE_DWARF), seed = 7L)!!
        val hole = centerBodySurfaceOf(bodyOf(SkyBodyKind.BLACK_HOLE), seed = 7L)!!

        val starRing = ringBrightness(star)
        assertTrue(
            "恒星同一半径上的亮度必须有起伏（米粒 / 黑子），实际 ${starRing.max() - starRing.min()}",
            starRing.max() - starRing.min() > 0.01f,
        )
        listOf("中子星" to neutron, "白矮星" to whiteDwarf).forEach { (label, surface) ->
            val ring = ringBrightness(surface)
            assertEquals(
                "$label 的同一半径上只该有临边昏暗，不该有起伏",
                0f,
                ring.max() - ring.min(),
                1e-6f,
            )
        }
        assertTrue("黑洞阴影整片必须近黑", ringBrightness(hole).max() < 0.05f)
    }

    @Test
    fun `同一天体同一种子给出同一张表面`() {
        val first = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 0x5EA7L)
        val second = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 0x5EA7L)
        assertEquals("表面必须可复算：否则回访同一个系统时米粒与黑子全变了", first, second)
        val other = centerBodySurfaceOf(bodyOf(SkyBodyKind.STAR), seed = 0x5EA8L)
        assertNotEquals("换一个种子必须换一张表面", first, other)
    }

    @Test
    fun `三个中心天体类型都算中心天体`() {
        assertTrue(SkyBodyKind.STAR.isSystemCenter)
        assertTrue(SkyBodyKind.NEUTRON_STAR.isSystemCenter)
        assertTrue(SkyBodyKind.BLACK_HOLE.isSystemCenter)
        assertTrue("白矮星可作中心天体，也按中心天体画真球", SkyBodyKind.WHITE_DWARF.isSystemCenter)
        assertFalse("行星不是中心天体：抵达时它绕中心天体转", SkyBodyKind.PLANET.isSystemCenter)
        assertFalse(SkyBodyKind.GALAXY.isSystemCenter)
    }
}
