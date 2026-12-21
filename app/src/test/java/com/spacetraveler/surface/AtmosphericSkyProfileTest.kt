package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.SurfaceClimate
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 逐天体大气剖面接进天空之后的**画面事实锁**（`P2-B6`）。
 *
 * 判据直接照着计划里的验收写："地球与火星的地平线色不同"。
 * 这里不比"好不好看"，只比两条可复现的量：
 *
 * - **冷暖**：`R − B`。地球是负的（蓝），火星是正的（尘霾的奶油色）。
 * - **高度**：同一颗地球，60 km 抬头必须比地面暗一个量级（不然"到太空了还是蓝天"）。
 *
 * 为什么这条必须存在：`P2-B6` 之前 `AtmosphericSky` 里没有任何一颗天体的参数，
 * 火星的 T2 CPU 窗面（模拟器里火星走的就是这条，见 `P2-B5` 的地貌闸门）一直是地球蓝。
 */
class AtmosphericSkyProfileTest {

    private val upX = 0.0
    private val upY = 1.0
    private val upZ = 0.0

    /** 太阳在天顶偏南 30°：足够高，地平线不是暮光也不是正午顶光。 */
    private val sunX = 0.0
    private val sunY = cos(Math.toRadians(30.0))
    private val sunZ = -sin(Math.toRadians(30.0))

    /** 地平线稍上（天顶分量 0.03）：舷窗里最常见的那一段天空。 */
    private val horizonViewX = 0.0
    private val horizonViewY = 0.03
    private val horizonViewZ = -0.9995

    @Test
    fun `火星地平线比地球暖而地球比火星蓝`() {
        val earthSky = sampleHorizon(AtmosphereProfile.EARTH, SurfaceClimate.TEMPERATE, 0.0)
        val marsSky = sampleHorizon(AtmosphereProfile.MARS, SurfaceClimate.ARID, 0.0)
        val earthWarmth = earthSky.red - earthSky.blue
        val marsWarmth = marsSky.red - marsSky.blue
        println(
            "[ATMOS-SKY] 地球地平线 (${"%.3f".format(earthSky.red)}, ${"%.3f".format(earthSky.green)}, ${"%.3f".format(earthSky.blue)}) " +
                "R−B=${"%.3f".format(earthWarmth)}；火星 (${"%.3f".format(marsSky.red)}, " +
                "${"%.3f".format(marsSky.green)}, ${"%.3f".format(marsSky.blue)}) R−B=${"%.3f".format(marsWarmth)}",
        )
        assertTrue("地球地平线应偏冷（R < B）：R−B=${"%.3f".format(earthWarmth)}", earthWarmth < 0.0)
        assertTrue("火星地平线应偏暖（R > B）：R−B=${"%.3f".format(marsWarmth)}", marsWarmth > 0.0)
        assertTrue(
            "两颗行星的冷暖差应可辨（≥0.15，约 38/255）：${"%.3f".format(marsWarmth - earthWarmth)}",
            marsWarmth - earthWarmth >= 0.15,
        )
    }

    @Test
    fun `同一颗地球 60 km 抬头比地面暗一个量级`() {
        val ground = sampleHorizon(AtmosphereProfile.EARTH, SurfaceClimate.TEMPERATE, 0.0)
        val high = sampleHorizon(AtmosphereProfile.EARTH, SurfaceClimate.TEMPERATE, 60_000.0)
        val groundLum = ground.red + ground.green + ground.blue
        val highLum = high.red + high.green + high.blue
        println("[ATMOS-SKY] 地球地面亮度 ${"%.3f".format(groundLum)}，60 km ${"%.3f".format(highLum)}")
        assertTrue(
            "60 km 处天空亮度应不足地面的 1/5：地面=$groundLum 高空=$highLum",
            highLum * 5.0f < groundLum,
        )
    }

    @Test
    fun `无大气档即使有视线也不给蓝天`() {
        val sky = sampleHorizon(AtmosphereProfile.AIRLESS, SurfaceClimate.AIRLESS, 0.0)
        val luminance = sky.red + sky.green + sky.blue
        assertTrue("无大气档应是深空底：$luminance", luminance < 0.30f)
    }

    @Test
    fun `浓云档的地平线比温带档更亮更黄`() {
        val temperate = sampleHorizon(AtmosphereProfile.EARTH, SurfaceClimate.TEMPERATE, 0.0)
        val clouded = sampleHorizon(AtmosphereProfile.VENUS, SurfaceClimate.CLOUDED, 0.0)
        val temperateLum = temperate.red + temperate.green + temperate.blue
        val cloudedLum = clouded.red + clouded.green + clouded.blue
        assertTrue(
            "金星类云顶应更亮：温带=$temperateLum 浓云=$cloudedLum",
            cloudedLum > temperateLum,
        )
        assertTrue(
            "浓云档应更偏黄（R−B 更大）：温带=${temperate.red - temperate.blue} 浓云=${clouded.red - clouded.blue}",
            clouded.red - clouded.blue > temperate.red - temperate.blue,
        )
    }

    /** 采样地平线稍上的天空（白昼，太阳 30°）。 */
    private fun sampleHorizon(
        profile: AtmosphereProfile,
        climate: SurfaceClimate,
        eyeAltitudeM: Double,
    ): MutableLinearRgb {
        val haze = GroundSkyPalette.daySkyOf(climate)
        val out = MutableLinearRgb()
        AtmosphericSky.sampleInto(
            viewX = horizonViewX,
            viewY = horizonViewY,
            viewZ = horizonViewZ,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = out,
            profile = profile,
            eyeAltitudeM = eyeAltitudeM,
            hazeRed = haze.red.toDouble(),
            hazeGreen = haze.green.toDouble(),
            hazeBlue = haze.blue.toDouble(),
        )
        return out
    }
}
