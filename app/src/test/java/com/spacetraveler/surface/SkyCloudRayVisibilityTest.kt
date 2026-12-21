package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天空射线上的体积云：JVM 镜像（[GpuCloudMarch.compositeVolumeInto]）必须**逐站点**分得开。
 *
 * ## 为什么有这一例（2026-11-27，V2 取证）
 *
 * 模拟器实测（`surface attitude 0 30`、`sun phase 45/90`、100 m）：
 * `surface gpu debug 0` 与 `debug 3` 在**天空像素**上逐字节相同（差值均值 0.000、
 * p99 0、max 0），在 87/100/300/1000/3000/30000 m 六个高度一致；
 * 同一对帧里**地面像素**却有 12–20/255 的差（那是云影，`debug 0` vs `debug 10` 量的）。
 *
 * 也就是设备侧：**云影在、体积云不在**。而 `debug 7` 读出 `云量 = 0.682`，
 * 说明不是"云量没写进去"。
 *
 * 这条用例把"应不应该有"从画面挪到 JVM，分成两半：
 *
 * 1. [过云区的天空视线必须采到体积云]（15°N 0°E，同一套云场种子）——
 * 它**绿**而画面仍为 0 ⇒ 缺陷在 GLSL 侧（着色器与 Kotlin 镜像分叉）；
 * 它**红** ⇒ 云带区间 / 云场采样这层数学本身就把天空射线丢了，先在 Kotlin 侧修。
 * 2. [云场必须逐站点分得开]（23°N 10°E 是副热带干旱带）—— 锁住"晴空站点真的晴"，
 * 防止把"云场没生效"误读成"这个站点本来就没云"。
 */
class SkyCloudRayVisibilityTest {

    /** 地球平均半径（米）：与 `surface gpu status` 报的 `眼距 − 地距` 同量级。 */
    private val earthRadiusM = 6_371_334.9

    /** 观测眼高（米）：与取证机位一致（`land 100`）。 */
    private val eyeAltitudeM = 100.0

    /**
     * 云量：地球档的 `cloudCoverage` = 0.44（`surface gpu status` 回执里写的「云量 0.44」）。
     *
     * 注意别被 `debug 7` 的像素值骗了：它读出来是 174/255，但窗面输出**经过线性 → sRGB 编码**
     * （见 `planetSurfaceLite.glsl` debug 14 的注释：线性 0.25/0.5/0.75 读成 137/188/226），
     * 174/255 反解回去正是 0.42–0.44。
     */
    private val coverage = 0.44

    /** 一个像素覆盖的地表米数：100 m 机位的窗面足迹（`surface gpu status` 的 `足迹`）。 */
    private val footprintM = 5.889

    /** 体积云步数：模拟器档（8 步 / 2 光步），与 `planetSurfaceLite.glsl` 一致。 */
    private val steps = GpuCloudMarch.resolvedSteps(CloudPath.EMULATOR)

    /** 自阴影步数：同上。 */
    private val lightSteps = GpuCloudMarch.resolvedLightSteps(CloudPath.EMULATOR)

    /**
     * 某站点朝天空看一圈的平均云不透明度。
     *
     * 视线取 5°–40° 仰角（舷窗窗面上半部分）、每 10° 一个方位，共 288 条；
     * 太阳放在"当地天顶偏南 45°"（与 `sun phase 45` 同量级，保证昼夜因子 = 1）。
     *
     * @param latDeg 站点纬度（度）
     * @param lonDeg 站点经度（度）
     * @return 平均不透明度（0–1）；`0` = 这一圈的天空全晴
     */
    private fun meanSkyOpacity(latDeg: Double, lonDeg: Double): Double {
        val sampler = CloudField.Sampler(bodySeed = 42L, deck = CloudDeck.EARTH)
        val scratch = GpuCloudMarch.Scratch()
        val out = MutableLinearRgb()

        // 站点当地基：天顶 / 东 / 北（天体固定系，y 轴为北极）
        val lat = Math.toRadians(latDeg)
        val lon = Math.toRadians(lonDeg)
        val up = doubleArrayOf(cos(lat) * cos(lon), sin(lat), cos(lat) * sin(lon))
        val east = doubleArrayOf(-sin(lon), 0.0, cos(lon))
        val north = doubleArrayOf(-sin(lat) * cos(lon), cos(lat), -sin(lat) * sin(lon))

        val camX = up[0] * (earthRadiusM + eyeAltitudeM)
        val camY = up[1] * (earthRadiusM + eyeAltitudeM)
        val camZ = up[2] * (earthRadiusM + eyeAltitudeM)

        // 太阳：天顶方向抬 45°、朝北偏 —— 只要求"在地平线之上"，方位不影响本次判据
        val sun = doubleArrayOf(
            0.7071 * north[0] + 0.7071 * up[0],
            0.7071 * north[1] + 0.7071 * up[1],
            0.7071 * north[2] + 0.7071 * up[2],
        )
        val sunLength = sqrt(sun[0] * sun[0] + sun[1] * sun[1] + sun[2] * sun[2])
        sun[0] /= sunLength
        sun[1] /= sunLength
        sun[2] /= sunLength

        var sum = 0.0
        var count = 0
        for (elevationDeg in intArrayOf(5, 10, 15, 20, 25, 30, 35, 40)) {
            val elevation = Math.toRadians(elevationDeg.toDouble())
            for (azimuthDeg in 0 until 360 step 10) {
                val azimuth = Math.toRadians(azimuthDeg.toDouble())
                val horizontal = cos(elevation)
                val ray = doubleArrayOf(
                    horizontal * (cos(azimuth) * east[0] + sin(azimuth) * north[0]) + sin(elevation) * up[0],
                    horizontal * (cos(azimuth) * east[1] + sin(azimuth) * north[1]) + sin(elevation) * up[1],
                    horizontal * (cos(azimuth) * east[2] + sin(azimuth) * north[2]) + sin(elevation) * up[2],
                )
                sum +=
                    GpuCloudMarch.compositeVolumeInto(
                        sampler = sampler,
                        baseRed = 0.30f,
                        baseGreen = 0.50f,
                        baseBlue = 0.72f,
                        surfaceDirX = up[0],
                        surfaceDirY = up[1],
                        surfaceDirZ = up[2],
                        camBodyX = camX,
                        camBodyY = camY,
                        camBodyZ = camZ,
                        rayBodyX = ray[0],
                        rayBodyY = ray[1],
                        rayBodyZ = ray[2],
                        radiusM = earthRadiusM,
                        footprintM = footprintM,
                        coverage = coverage,
                        sunDirX = sun[0],
                        sunDirY = sun[1],
                        sunDirZ = sun[2],
                        hazeRed = 0.40,
                        hazeGreen = 0.60,
                        hazeBlue = 0.90,
                        steps = steps,
                        lightSteps = lightSteps,
                        scratch = scratch,
                        out = out,
                    )
                count++
            }
        }
        return sum / count
    }

    @Test
    fun `过云区的天空视线必须采到体积云`() {
        // 15°N 0°E：云场在这里是厚云带（2026-11-27 扫描：平均不透明度 0.72 以上）
        val opacity = meanSkyOpacity(latDeg = 15.0, lonDeg = 0.0)
        println("过云区天空视线平均不透明度 = $opacity")
        assertTrue(
            "过云区的天空视线几乎采不到云（平均不透明度 $opacity）：云带区间或云场采样在 Kotlin 侧就丢了",
            opacity > 0.40,
        )
    }

    @Test
    fun `云场必须逐站点分得开`() {
        // 23°N 10°E：副热带干旱带，云场在这里是晴空（同一次扫描：0.000）
        val arid = meanSkyOpacity(latDeg = 23.0, lonDeg = 10.0)
        val wet = meanSkyOpacity(latDeg = 15.0, lonDeg = 0.0)
        println("晴空站点 $arid / 过云站点 $wet")
        assertTrue("晴空站点（23N 10E）应当基本晴空，实测 $arid", arid < 0.05)
        assertTrue("两个站点的读数必须分得开（$arid vs $wet）", wet > arid + 0.30)
    }
}
