package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地平线以上的**大气渐变**（`SurfaceViewPainter.skyColorInto`）。
 *
 * ## 为什么这条要单独锁住
 *
 * 2026-11-03 把撞停高度从 `R + 100 km` 改成"地形高度 + 5 m"之后，玩家第一次能贴到地表。
 * 而在 5 m 高处，地平线在 89.99° —— 窗口朝前时**所有射线都在地平线以上**，
 * 光栅器一个地表像素都不命中。没有天空填充的话，落地那一刻窗外会整片变成透明
 * （背后的天球层是黑的），观感上等于"世界消失"。
 *
 * 所以这里锁两件事：有大气的天体必须填满不透明天空；无大气的必须保持透明，
 * 让真实星空层透出来（不能糊一层黑）。
 */
class TerrainSkyFillTest {

    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    private val airless = BodyScale.fromRadiusEarth(0.5, 0.4, hasAtmosphere = false, seed = 991L)

    private fun painterOf(body: BodyScale): TerrainSurfacePainter =
        TerrainSurfacePainter(
            body = body,
            field = TerrainHeightField.forBody(body),
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.45, 0.35, 0.82).normalized(),
            // 球心在正下方：窗口水平朝前时，全部射线都在地平线以上
            centerDirectionUnit = DoubleVec3(0.0, -1.0, 0.0),
            eyeDistanceM = body.radiusM + 5.0,
        )

    /** 水平朝前的窗（−Z），眼距 4.47 m。 */
    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -4.47),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = 0.6,
            halfHeightM = 0.4,
        )

    @Test
    fun `贴地朝前看时大气行星把整窗填满`() {
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painterOf(earth), 32, 24)
        // 5 m 高时地平线在 0.07° 俯角：窗口下半（向下 5°）命中地表，上半是天空
        assertTrue("下半窗应命中地表", image.hitPixelCount in 1 until 32 * 24)
        val opaque = image.argb.count { (it ushr 24) != 0 }
        assertEquals("有大气的天体必须填满天空，否则落地后窗外是透明", 32 * 24, opaque)
    }

    @Test
    fun `无大气天体的天空保持透明`() {
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painterOf(airless), 32, 24)
        val opaque = image.argb.count { (it ushr 24) != 0 }
        assertEquals(
            "无大气 → 只有命中的地表不透明，天空让真实星空层透出来",
            image.hitPixelCount,
            opaque,
        )
    }

    @Test
    fun `天空有方向性而不再是均匀色块`() {
        val painter = painterOf(earth)
        val zenith = com.spacetraveler.math.MutableLinearRgb()
        val nearHorizon = com.spacetraveler.math.MutableLinearRgb()
        // 球心在 −Y：天顶视线 = +Y；贴地平线 = 几乎水平朝 −Z
        assertTrue(painter.skyColorInto(0.0, 1.0, 0.0, zenith))
        assertTrue(painter.skyColorInto(0.0, 0.08, -0.997, nearHorizon))
        val zenithLum = zenith.red + zenith.green + zenith.blue
        val horizonLum = nearHorizon.red + nearHorizon.green + nearHorizon.blue
        assertTrue(
            "日间天空地平线应比天顶亮：zenith=$zenithLum horizon=$horizonLum",
            horizonLum > zenithLum,
        )

        // 横扫：同仰角、不同方位，太阳相位应拉开亮度（锁"有方向性"）
        val towardSun = com.spacetraveler.math.MutableLinearRgb()
        val awaySun = com.spacetraveler.math.MutableLinearRgb()
        assertTrue(painter.skyColorInto(0.45, 0.35, 0.82, towardSun))
        assertTrue(painter.skyColorInto(-0.45, 0.35, -0.82, awaySun))
        val towardLum = towardSun.red + towardSun.green + towardSun.blue
        val awayLum = awaySun.red + awaySun.green + awaySun.blue
        assertTrue(
            "朝太阳方位应更亮：toward=$towardLum away=$awayLum",
            towardLum > awayLum,
        )
    }
}
