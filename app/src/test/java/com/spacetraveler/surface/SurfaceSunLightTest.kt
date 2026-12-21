package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceSunLightModel]：地表太阳平行光的换算（纯函数）。
 *
 * ## 为什么这条必须锁
 *
 * 出舱后 Stage 里唯一的方向光就是它。算错了有两种形态，且**都不会崩**：
 *
 * - 方向反了 ⇒ 飞船亮的是背光面（"太阳在另一边"，截图里看不出来是错的）；
 * - 地平线没关灯 ⇒ 夜里机腹比地面还亮（伪造观感，`first-principles.mdc` §三）。
 *
 * 所以这里既锁数值（1 AU = 2000 的物理锚点、暮光带端点），也锁方向链
 * （天体 → ENU → Stage 的每一步都能被单独断言）。
 */
class SurfaceSunLightTest {

    /** 地球尺度的锚点系（`+Y` 方向为锚点，半径 6 371 km）。 */
    private val frame = SurfaceFrame(anchorDirection = DoubleVec3(0.0, 1.0, 0.0), bodyRadiusM = 6_371_000.0)

    /** 太阳在正上方：1 AU、5772 K（G2V，太阳的实测口径）。 */
    private fun noonSun(
        distanceAu: Double = 1.0,
        luminositySolar: Double = 1.0,
        temperatureK: Double = 5_772.0,
    ): SurfaceSunLight =
        SurfaceSunLightModel.of(
            directionToStarStage = Vec3(0f, 1f, 0f),
            sunUp = 1.0,
            starTemperatureK = temperatureK,
            starLuminositySolar = luminositySolar,
            starDistanceAu = distanceAu,
        )

    // ---- 方向链：天体 → ENU ----

    @Test
    fun `上方向的太阳在 ENU 里就是天顶`() {
        val enu = SurfaceSunLightModel.enuDirectionOf(frame.up, frame)
        assertEquals(0.0, enu.x.toDouble(), 1e-6)
        assertEquals(0.0, enu.y.toDouble(), 1e-6)
        assertEquals(1.0, enu.z.toDouble(), 1e-6)
    }

    @Test
    fun `东与北在 ENU 里各自落在自己那一轴`() {
        val east = SurfaceSunLightModel.enuDirectionOf(frame.east, frame)
        assertEquals(1.0, east.x.toDouble(), 1e-6)
        assertEquals(0.0, east.y.toDouble(), 1e-6)
        assertEquals(0.0, east.z.toDouble(), 1e-6)

        val north = SurfaceSunLightModel.enuDirectionOf(frame.north, frame)
        assertEquals(0.0, north.x.toDouble(), 1e-6)
        assertEquals(1.0, north.y.toDouble(), 1e-6)
        assertEquals(0.0, north.z.toDouble(), 1e-6)
    }

    @Test
    fun `退化方向退回天顶而不是 NaN`() {
        val enu = SurfaceSunLightModel.enuDirectionOf(DoubleVec3(0.0, 0.0, 0.0), frame)
        assertTrue(enu.z.isFinite())
        assertEquals(1.0, enu.z.toDouble(), 1e-6)
    }

    // ---- 方向链：ENU → Stage ----

    @Test
    fun `单位旋转不改方向`() {
        val stage = SurfaceSunLightModel.stageDirectionOf(Vec3(0f, 0.6f, 0.8f), FlightQuat.IDENTITY)
        assertEquals(0.0f, stage.x, 1e-6f)
        assertEquals(0.6f, stage.y, 1e-6f)
        assertEquals(0.8f, stage.z, 1e-6f)
    }

    @Test
    fun `绕 Y 转九十度把天顶转到东边`() {
        val yaw90 = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), (Math.PI / 2.0).toFloat())
        val stage = SurfaceSunLightModel.stageDirectionOf(Vec3(0f, 0f, 1f), yaw90)
        assertEquals(1.0f, stage.x, 1e-6f)
        assertEquals(0.0f, stage.y, 1e-6f)
        assertEquals(0.0f, stage.z, 1e-6f)
    }

    @Test
    fun `整条链在天顶太阳下等于把天顶转到 Stage`() {
        val yaw90 = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), (Math.PI / 2.0).toFloat())
        val light =
            SurfaceSunLightModel.of(
                sunDirectionBody = frame.up,
                frame = frame,
                enuToStage = yaw90,
                starTemperatureK = 5_772.0,
                starLuminositySolar = 1.0,
                starDistanceAu = 1.0,
            )
        assertEquals(1.0f, light.directionToStarStage.x, 1e-6f)
        assertEquals(0.0f, light.directionToStarStage.y, 1e-6f)
        assertTrue(light.isVisible)
    }

    // ---- 强度 ----

    @Test
    fun `1 AU 一个太阳光度落在两千的物理锚点`() {
        // 与官方《动态光照》示例的 2000f 同一量级：`I = 4000 · x/(x+1)`，x = 1
        assertEquals(2_000.0, noonSun().intensity.toDouble(), 1.0)
    }

    @Test
    fun `半 AU 更亮但仍在饱和曲线下`() {
        // x = 1/0.5² = 4 ⇒ 4000 · 4/5 = 3200
        assertEquals(3_200.0, noonSun(distanceAu = 0.5).intensity.toDouble(), 1.0)
    }

    @Test
    fun `恒星参数退化时关灯`() {
        assertEquals(0f, noonSun(distanceAu = 0.0).intensity, 0f)
        assertEquals(0f, noonSun(distanceAu = Double.NaN).intensity, 0f)
        assertEquals(0f, noonSun(luminositySolar = 0.0).intensity, 0f)
        assertFalse(noonSun(luminositySolar = -1.0).isVisible)
    }

    // ---- 地平线 ----

    @Test
    fun `暮光带两沿与中点`() {
        assertEquals(1.0, SurfaceSunLightModel.daylightShare(SurfaceSunLightModel.TWILIGHT_END_UP).toDouble(), 1e-6)
        assertEquals(0.0, SurfaceSunLightModel.daylightShare(SurfaceSunLightModel.TWILIGHT_START_UP).toDouble(), 1e-6)
        val middle = (SurfaceSunLightModel.TWILIGHT_START_UP + SurfaceSunLightModel.TWILIGHT_END_UP) * 0.5
        assertEquals(0.5, SurfaceSunLightModel.daylightShare(middle).toDouble(), 1e-6)
    }

    @Test
    fun `夜里完全关灯`() {
        val night =
            SurfaceSunLightModel.of(
                directionToStarStage = Vec3(0f, -1f, 0f),
                sunUp = -0.5,
                starTemperatureK = 5_772.0,
                starLuminositySolar = 1.0,
                starDistanceAu = 1.0,
            )
        assertEquals(0f, night.intensity, 0f)
        assertFalse(night.isVisible)
    }

    @Test
    fun `日落途中光强按份额衰减`() {
        val dusk =
            SurfaceSunLightModel.of(
                directionToStarStage = Vec3(1f, 0.02f, 0f),
                sunUp = 0.0,
                starTemperatureK = 5_772.0,
                starLuminositySolar = 1.0,
                starDistanceAu = 1.0,
            )
        // up = 0 落在暮光带内（−0.10 … +0.05）⇒ 既不是 0 也不是满强度
        assertTrue("dusk intensity=${dusk.intensity}", dusk.intensity > 0f)
        assertTrue("dusk intensity=${dusk.intensity}", dusk.intensity < 2_000f)
    }

    // ---- 颜色 ----

    @Test
    fun `颜色峰值归一化到一`() {
        for (temperature in listOf(3_000.0, 5_772.0, 9_000.0, 25_000.0)) {
            val light = noonSun(temperatureK = temperature)
            val peak = maxOf(light.red, light.green, light.blue)
            assertEquals("T=$temperature", 1.0, peak.toDouble(), 1e-6)
        }
    }

    @Test
    fun `冷星的蓝分量高于红分量`() {
        val light = noonSun(temperatureK = 25_000.0)
        assertTrue("b=${light.blue} r=${light.red}", light.blue > light.red)
    }

    @Test
    fun `色温退化时用暖白`() {
        val light = noonSun(temperatureK = Double.NaN)
        assertEquals(1.0f, light.red, 1e-6f)
        assertTrue(light.green < light.red)
        assertTrue(light.blue < light.green)
    }
}
