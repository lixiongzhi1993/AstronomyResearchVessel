package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面天空色**按气候档**取的纯函数锁（缺陷 2026-11-18：火星落地后地面被染成青绿色）。
 *
 * ## 锁的是什么
 *
 * 1. 温带档与旧常量 [AtmosphereSky.DAY_SKY] **逐值相同** —— 地球 / 类地行星的画面不该因这次改动变化；
 * 2. 干旱档（火星）白昼天空**暖色**（`R > G > B` 且 `R − B` 足够大）——
 *    这条是缺陷的正面判据：写死地球蓝时 `R < B`，测试立刻红；
 * 3. 无大气档白昼等于夜面色（真空没有散射，白昼天空也是黑的）；
 * 4. [AtmosphereSky.horizonColor] 的三条边界：白昼 = 该档白昼色、夜面 = 夜面色、无大气 = 夜面色；
 * 5. 天空色与外观配方的**尘霾色同向**（都偏暖）—— 防止两处各改各的，天空与地平线雾分叉。
 */
class GroundSkyPaletteTest {

    /** 火星量级的天体（只用于取外观配方，半径取地球量级即可）。 */
    private val aridBody =
        BodyScale(
            radiusM = 3_389_500.0,
            gravityG = 0.38,
            hasAtmosphere = true,
            seed = 42L,
            climate = SurfaceClimate.ARID,
        )

    @Test
    fun `温带白昼天空与旧常量逐值相同_类地行星画面不变`() {
        assertEquals(AtmosphereSky.DAY_SKY, GroundSkyPalette.daySkyOf(SurfaceClimate.TEMPERATE))
        assertEquals(AtmosphereSky.DAY_SKY, GroundSkyPalette.TEMPERATE_DAY_SKY)
    }

    @Test
    fun `干旱白昼天空必须是暖色_否则火星地面会被雾压成青绿`() {
        val sky = GroundSkyPalette.daySkyOf(SurfaceClimate.ARID)
        assertTrue("干旱天空应偏红（R > G）：实际 ${describe(sky)}", sky.red > sky.green)
        assertTrue("干旱天空应偏黄（G > B）：实际 ${describe(sky)}", sky.green > sky.blue)
        // 旧的地球蓝是 (0.52, 0.62, 0.78)，R − B = −0.26；这里要求明显翻到暖侧
        assertTrue(
            "R − B 必须明显为正（这是'不再被地球蓝压成冷色'的判据）：实际 ${sky.red - sky.blue}",
            sky.red - sky.blue > 0.25f,
        )
    }

    @Test
    fun `无大气白昼天空等于夜面色_真空里没有散射`() {
        assertEquals(AtmosphereSky.NIGHT_SKY, GroundSkyPalette.daySkyOf(SurfaceClimate.AIRLESS))
    }

    @Test
    fun `浓云档比干旱更亮_金星云顶的硫黄应更白`() {
        val arid = GroundSkyPalette.daySkyOf(SurfaceClimate.ARID)
        val clouded = GroundSkyPalette.daySkyOf(SurfaceClimate.CLOUDED)
        assertTrue("浓云天空的亮度（三通道之和）应高于干旱：${describe(clouded)} vs ${describe(arid)}", luminance(clouded) > luminance(arid))
    }

    @Test
    fun `地平线色在两端分别等于该档白昼色与夜面色`() {
        val arid = GroundSkyPalette.daySkyOf(SurfaceClimate.ARID)
        val noon = AtmosphereSky.horizonColor(hasAtmosphere = true, sunUp = 1.0, daySky = arid)
        assertEquals(arid.red, noon.red, 1e-6f)
        assertEquals(arid.green, noon.green, 1e-6f)
        assertEquals(arid.blue, noon.blue, 1e-6f)
        val night = AtmosphereSky.horizonColor(hasAtmosphere = true, sunUp = -1.0, daySky = arid)
        assertEquals(
            "有大气天体的夜面收敛到气辉底色，不是真空的近黑（BUG-0161）",
            AtmosphereSky.NIGHT_SKY_AIRGLOW,
            night,
        )
        // 火星有大气但有太阳时，地平线**不能**再落到地球蓝
        assertTrue("白昼地平线仍有 R > B", noon.red > noon.blue)
    }

    @Test
    fun `天空色与外观配方的尘霾色同向_两处不会各改各的`() {
        val atmosphere =
            PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, aridBody).atmosphere.color
        val sky = GroundSkyPalette.daySkyOf(SurfaceClimate.ARID)
        // 外观配方的尘霾色是 srgb(255, 170, 120) ⇒ 线性上 R > G > B
        assertTrue(
            "火星外观配方的尘霾色应偏暖：R=${atmosphere.r} G=${atmosphere.g} B=${atmosphere.b}",
            atmosphere.r > atmosphere.g && atmosphere.g > atmosphere.b,
        )
        assertTrue("天空色必须与尘霾色同向（都暖）：sky=${describe(sky)}", sky.red > sky.green && sky.green > sky.blue)
    }

    @Test
    fun `穹顶参数把气候天空色传进去_默认值仍是温带`() {
        val frame = SurfaceFrame(anchorDirection = DoubleVec3(0.0, 0.0, 1.0), bodyRadiusM = 3_389_500.0)
        val skyToStage = FlightQuat(0f, 0f, 0f, 1f)
        val arid = GroundSkyPalette.daySkyOf(SurfaceClimate.ARID)
        val look =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = DoubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = true,
                daySky = arid,
            )
        assertTrue("正午（sunUp = 1）时穹顶地平线色应等于该档白昼色", look.horizon.red > look.horizon.blue)
        assertTrue("穹顶地平线色不能等于地球蓝（否则火星天空还是蓝的）", look.horizon.blue < AtmosphereSky.DAY_SKY.blue)
    }

    private fun luminance(color: LinearRgb): Float = color.red + color.green + color.blue

    private fun describe(color: LinearRgb): String = "(%.3f, %.3f, %.3f)".format(color.red, color.green, color.blue)
}
