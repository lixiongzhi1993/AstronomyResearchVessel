package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 气巨 / 冰巨在**地平线以上**的填充锁（BUG-0175）。
 *
 * ## 为什么这条要单独锁
 *
 * 气巨贴到 5 m 时地平线在 89.99°，窗口稍微一抬头就**一个纹素都不命中云顶**
 * （实测 `SURFACE-VIEW 覆盖=0.0%`）。光栅器对未命中的像素保留 alpha 0，
 * 于是整扇窗透明，露出背后那一层（T1 球面代理 / 上一颗天体的淡出残留）——
 * 用户看到的是「一整块无结构的暖灰」，不是"云顶被画平了"。
 *
 * `SurfaceViewPainter.skyColorInto` 的契约本来就写着「有大气的岩质 / 气巨才填」，
 * 但气巨这一支一直没实现。这里锁两件事：
 *
 * 1. 有大气的气巨 / 冰巨：0% 覆盖时整窗**不透明**，且天空有方向性（不是一块平涂）；
 * 2. 无大气：保持透明，让真实星空层透出来（填黑会盖掉星空）。
 */
class GasGiantSkyFillTest {

    /** 海王星级冰巨：3.88 R⊕、表面重力 1.14 g、有大气。 */
    private val neptuneLike =
        BodyScale.fromRadiusEarth(3.88, 1.14, hasAtmosphere = true, seed = 20_260_223L)

    /** 同尺寸但无大气（假想天体）：用来锁"不填"这一支。 */
    private val airless =
        BodyScale.fromRadiusEarth(3.88, 1.14, hasAtmosphere = false, seed = 20_260_223L)

    /**
     * 造一个贴地（球心在正下方 5 m 外）的冰巨着色器。
     *
     * @param body 天体尺度；决定有没有大气
     */
    private fun painterOf(body: BodyScale): GasGiantSurfacePainter =
        GasGiantSurfacePainter(
            kind = PlanetSurfaceKind.ICE_GIANT,
            body = body,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.45, 0.35, 0.82).normalized(),
            // 球心在正下方 ⇒ 天顶 = +Y；抬头 45° 的射线离地平线很远
            centerDirectionUnit = DoubleVec3(0.0, -1.0, 0.0),
            eyeDistanceM = body.radiusM + 5.0,
        )

    /** 抬头 45° 的舷窗：所有射线都在地平线以上，`hitPixelCount` 必须是 0。 */
    private val tiltedUpViewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 3.0, -3.0),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 0.7071, 0.7071),
            normalAxis = DoubleVec3(0.0, 0.7071, -0.7071),
            halfWidthM = 0.6,
            halfHeightM = 0.4,
        )

    @Test
    fun `零覆盖时整窗都不透明`() {
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, tiltedUpViewport, painterOf(neptuneLike), 32, 24)
        assertEquals("这个姿态下一个纹素都不该命中云顶", 0, image.hitPixelCount)
        val opaque = image.argb.count { (it ushr 24) != 0 }
        assertEquals(
            "有大气的气巨看天必须填满，否则 0% 覆盖时整窗透明、露出兜底层（BUG-0175）",
            32 * 24,
            opaque,
        )
        // 填出来的不能是一块纯黑（那是"没画"的样子）：至少要有可分辨的亮度
        val brightest = image.argb.maxOf { (it and 0xFF) + ((it ushr 8) and 0xFF) + ((it ushr 16) and 0xFF) }
        assertTrue("天空必须真的画出颜色，得到最亮像素和=$brightest", brightest > 30)
    }

    @Test
    fun `天空有方向性而不再是平涂`() {
        val painter = painterOf(neptuneLike)
        val out = MutableLinearRgb()
        // 球心在 −Y：天顶 = +Y。绕圈取 12 个方向（含仰视 / 平视），
        // 云墙的噪声起伏 + 贴身云团会让它们不是同一个颜色。
        val luminances = mutableListOf<Float>()
        for (azimuthStep in 0 until 12) {
            val azimuth = azimuthStep / 12.0 * 2.0 * Math.PI
            val elevation = -0.1 + azimuthStep / 12.0 * 1.2
            val east = cos(elevation) * cos(azimuth)
            val north = sin(elevation)
            val up = cos(elevation) * sin(azimuth)
            assertTrue(
                "方向 ($east, $north, $up) 必须被云墙填满",
                painter.skyColorInto(east, north, up, out),
            )
            luminances.add(out.red + out.green + out.blue)
        }
        val brightest = luminances.maxOrNull() ?: 0f
        val dimmest = luminances.minOrNull() ?: 0f
        val spread = brightest - dimmest
        assertTrue("12 个方向的亮度只差 $spread：天空是一块平涂", spread > 0.01f)
        assertTrue("最暗的方向也必须看得见云（$dimmest）", dimmest > 0.02f)
    }

    @Test
    fun `无大气的气巨保持透明`() {
        val painter = painterOf(airless)
        assertFalse(
            "无大气 → 天上应该是星空，填黑会盖掉真实星空层",
            painter.skyColorInto(0.0, 1.0, 0.0, MutableLinearRgb()),
        )
    }
}
