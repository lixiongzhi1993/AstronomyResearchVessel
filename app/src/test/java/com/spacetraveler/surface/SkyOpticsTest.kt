package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 天空光学修正项（[SkyOptics]）的纯函数锁 —— W7 的判据在这里，不在截图上。
 *
 * ## 钉住的三条
 *
 * | 项 | 判据 | 为什么是这条 |
 * | --- | --- | --- |
 * | 阴天 | 云量 0 → 0.9 时，天空亮度**单调下降**；色相朝灰靠 | 调研报告 W7 的验收原文 |
 * | 阴天 | 云量 0 时**逐位不变** | 既有标定（地球地平线色）不能被顺手改掉 |
 * | 臭氧 | 长斜程把红抽得比蓝多（`T_R < T_G < T_B`），且 `airMass` 越大全部越低 | "天顶更蓝、暮光不越过紫红"的来源 |
 * | 多次散射 | 恒 ≥ 1、随光学厚度与斜程单调、上限 `1 + 12%` | 只补能量、不改色相、不许过曝 |
 */
class SkyOpticsTest {

    @Test
    fun `地面穹顶的地平线色随云量压暗且不发蓝`() {
        val frame = SurfaceFrame(anchorDirection = doubleVec3(0.0, 0.0, 1.0), bodyRadiusM = 6_371_000.0)
        val skyToStage = FlightQuat(0f, 0f, 0f, 1f)
        val clear =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = doubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = true,
                cloudCoverage01 = 0.0,
            )
        val overcast =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = doubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = true,
                cloudCoverage01 = 0.9,
            )
        val clearLuminance = luminance(clear.horizon)
        val overcastLuminance = luminance(overcast.horizon)
        println(
            "[SKY-OPTICS] 穹顶地平线 晴=${"%.3f".format(clearLuminance)} 阴=${"%.3f".format(overcastLuminance)}",
        )
        assertTrue("云量 0.9 的穹顶必须更暗：$overcastLuminance ≥ $clearLuminance", overcastLuminance < clearLuminance)
        // 无大气档：云量参数必须被忽略（真空里没有"阴天"）
        val airlessClear =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = doubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = false,
                cloudCoverage01 = 0.0,
            )
        val airlessOvercast =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = doubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = false,
                cloudCoverage01 = 0.9,
            )
        assertEquals(
            "无大气档的穹顶不能被云量压暗",
            luminance(airlessClear.horizon),
            luminance(airlessOvercast.horizon),
            1e-9f,
        )
    }

    /** 三通道和：判"更暗"用的可断言量（与 `SurfaceAmbientLightTest` 同口径）。 */
    private fun luminance(color: LinearRgb): Float = color.red + color.green + color.blue

    /** 构造一个方向向量的短别名，避免测试里反复写 `DoubleVec3(...)`。 */
    private fun doubleVec3(x: Double, y: Double, z: Double): DoubleVec3 = DoubleVec3(x, y, z)

    @Test
    fun `云量 0 时阴天系数为空且天空逐位不变`() {
        val overcast = SkyOptics.overcastOf(0.0)
        assertTrue("云量 0 必须没有阴天效果", overcast.isNone)
        val sky = LinearRgb(0.52f, 0.62f, 0.78f)
        val result = SkyOptics.applyOvercast(sky, overcast)
        assertEquals("云量 0 时 R 必须逐位不变", sky.red, result.red, 0f)
        assertEquals("云量 0 时 G 必须逐位不变", sky.green, result.green, 0f)
        assertEquals("云量 0 时 B 必须逐位不变", sky.blue, result.blue, 0f)
    }

    @Test
    fun `云量越大天空越暗且越接近灰`() {
        val clearDay = LinearRgb(0.52f, 0.62f, 0.78f)
        var previousLuminance = SkyOptics.luminanceOf(clearDay).toDouble()
        var previousChroma = chromaOf(clearDay).toDouble()
        for (coverage in listOf(0.0, 0.2, 0.4, 0.55, 0.7, 0.9, 1.0)) {
            val overcast = SkyOptics.overcastOf(coverage)
            val sky = SkyOptics.applyOvercast(clearDay, overcast)
            val luminance = SkyOptics.luminanceOf(sky).toDouble()
            val chroma = chromaOf(sky).toDouble()
            println(
                "[SKY-OPTICS] 云量 ${"%.2f".format(coverage)} ⇒ 亮度 ${"%.4f".format(luminance)} " +
                    "彩度 ${"%.4f".format(chroma)} 压暗 ${"%.3f".format(overcast.dimming)}",
            )
            assertTrue("亮度必须随云量单调下降：$coverage ⇒ $luminance", luminance <= previousLuminance + 1e-9)
            assertTrue("彩度必须随云量单调下降：$coverage ⇒ $chroma", chroma <= previousChroma + 1e-9)
            previousLuminance = luminance
            previousChroma = chroma
        }
        assertTrue("云量 1.0 时必须有可见的压暗", previousLuminance < SkyOptics.luminanceOf(clearDay) * 0.99)
    }

    @Test
    fun `阴天压暗与去饱和都不超过常量上限`() {
        val overcast = SkyOptics.overcastOf(1.0)
        assertEquals(SkyOptics.MAX_OVERCAST_DIMMING, overcast.dimming, 1e-12)
        assertEquals(SkyOptics.MAX_OVERCAST_GRAY_MIX, overcast.grayMix, 1e-12)
        assertTrue("压暗上限必须明显低于 1（不能把天空压成黑）", overcast.dimming < 0.5)
    }

    @Test
    fun `臭氧在长斜程上把红抽得比蓝多`() {
        val tau = AtmosphereProfile.EARTH.tauOzoneRgb
        assertTrue("地球臭氧必须是 R > G > B（Chappuis 带峰在 600 nm）", tau[0] > tau[1] && tau[1] > tau[2])
        val nearZenith = DoubleArray(3)
        val nearHorizon = DoubleArray(3)
        SkyOptics.ozoneTransmittance(tau, SkyOptics.airMassOf(0.98), nearZenith)
        SkyOptics.ozoneTransmittance(tau, SkyOptics.airMassOf(0.02), nearHorizon)
        println(
            "[SKY-OPTICS] 臭氧透过率 天顶=(${"%.3f".format(nearZenith[0])}, ${"%.3f".format(nearZenith[1])}, " +
                "${"%.3f".format(nearZenith[2])}) 地平线=(${"%.3f".format(nearHorizon[0])}, " +
                "${"%.3f".format(nearHorizon[1])}, ${"%.3f".format(nearHorizon[2])})",
        )
        for (channel in 0 until 3) {
            assertTrue("透过率必须 ≤ 1：通道 $channel", nearZenith[channel] <= 1.0 + 1e-12)
            assertTrue(
                "斜程越长透过率越低：通道 $channel 天顶 ${nearZenith[channel]} 地平线 ${nearHorizon[channel]}",
                nearHorizon[channel] < nearZenith[channel],
            )
        }
        assertTrue("红通道必须衰减最多", nearHorizon[0] < nearHorizon[1])
        assertTrue("蓝通道必须衰减最少", nearHorizon[2] > nearHorizon[1])
    }

    @Test
    fun `空气质量倍数被夹在 1 到 33`() {
        assertEquals("天顶", 1.0, SkyOptics.airMassOf(1.0), 1e-12)
        assertEquals("贴地平线饱和", 33.0, SkyOptics.airMassOf(0.0), 1e-12)
        assertEquals("负仰角按地平线", 33.0, SkyOptics.airMassOf(-0.5), 1e-12)
        assertTrue("NaN 应退到上限", SkyOptics.airMassOf(Double.NaN).isFinite())
    }

    @Test
    fun `多次散射增益恒不小于 1 且单调有上限`() {
        assertEquals("无光学厚度 ⇒ 不补", 1.0, SkyOptics.multipleScatterGain(0.0, 10.0), 1e-12)
        var previous = 0.0
        for (opticalDepth in listOf(0.1, 0.45, 1.0, 5.0, 20.0)) {
            val gain = SkyOptics.multipleScatterGain(opticalDepth, SkyOptics.airMassOf(0.02))
            println("[SKY-OPTICS] τ=$opticalDepth ⇒ 增益 ${"%.4f".format(gain)}")
            assertTrue("增益必须 ≥ 1：$gain", gain >= 1.0 - 1e-12)
            assertTrue("增益必须 ≤ 1 + 12%：$gain", gain <= 1.0 + SkyOptics.MAX_MULTIPLE_SCATTER_GAIN + 1e-12)
            assertTrue("增益必须随光学厚度单调：$opticalDepth ⇒ $gain", gain >= previous - 1e-12)
            previous = gain
        }
    }

    @Test
    fun `无臭氧大气不改变透过率`() {
        val clear = DoubleArray(3)
        SkyOptics.ozoneTransmittance(AtmosphereProfile.AIRLESS.tauOzoneRgb, 33.0, clear)
        assertEquals(1.0, clear[0], 1e-12)
        assertEquals(1.0, clear[1], 1e-12)
        assertEquals(1.0, clear[2], 1e-12)
    }

    /** 彩度（max − min）：0 = 纯灰；用作"去饱和"的可断言量。 */
    private fun chromaOf(color: LinearRgb): Float =
        maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)

    @Test
    fun `彩度指标本身有效`() {
        assertTrue("同一颜色彩度必须为 0", abs(chromaOf(LinearRgb(0.3f, 0.3f, 0.3f))) < 1e-9)
        assertTrue("不同颜色彩度必须为正", chromaOf(LinearRgb(0.2f, 0.4f, 0.8f)) > 0.1f)
    }
}
