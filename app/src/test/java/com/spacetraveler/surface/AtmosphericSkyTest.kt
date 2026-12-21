package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 贴地天空：太阳盘比旁侧亮、日晕方向性、云层不崩成 NaN。
 */
class AtmosphericSkyTest {

    private val upX = 0.0
    private val upY = 1.0
    private val upZ = 0.0

    /** 太阳在天顶偏南 30°。 */
    private val sunX = 0.0
    private val sunY = cos(Math.toRadians(30.0))
    private val sunZ = -sin(Math.toRadians(30.0))

    @Test
    fun `视线对准太阳时比旁侧亮`() {
        val toward = MutableLinearRgb()
        val aside = MutableLinearRgb()
        AtmosphericSky.sampleInto(
            viewX = sunX,
            viewY = sunY,
            viewZ = sunZ,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = toward,
        )
        // 与太阳夹角约 40° 的旁侧视线
        val asideAngle = Math.toRadians(40.0)
        val ax = sin(asideAngle)
        val ay = sunY * cos(asideAngle) + sunZ * 0.0
        val az = -cos(asideAngle) * sin(Math.toRadians(30.0))
        val alen = sqrt(ax * ax + ay * ay + az * az)
        AtmosphericSky.sampleInto(
            viewX = ax / alen,
            viewY = ay / alen,
            viewZ = az / alen,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = aside,
        )
        val towardLum = toward.red + toward.green + toward.blue
        val asideLum = aside.red + aside.green + aside.blue
        assertTrue(
            "太阳盘方向应显著更亮：toward=$towardLum aside=$asideLum",
            towardLum > asideLum * 1.5f,
        )
    }

    @Test
    fun `地平线附近比天顶亮`() {
        val zenith = MutableLinearRgb()
        val horizon = MutableLinearRgb()
        AtmosphericSky.sampleInto(
            viewX = 0.0,
            viewY = 1.0,
            viewZ = 0.0,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = zenith,
        )
        AtmosphericSky.sampleInto(
            viewX = 0.0,
            viewY = 0.08,
            viewZ = -0.997,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = horizon,
        )
        val zenithLum = zenith.red + zenith.green + zenith.blue
        val horizonLum = horizon.red + horizon.green + horizon.blue
        assertTrue(
            "日间天空地平线应更亮：zenith=$zenithLum horizon=$horizonLum",
            horizonLum > zenithLum,
        )
    }

    @Test
    fun `采样结果有限且非负`() {
        val out = MutableLinearRgb()
        val views =
            listOf(
                Triple(0.0, 1.0, 0.0),
                Triple(0.2, 0.5, -0.8),
                Triple(sunX, sunY, sunZ),
                Triple(0.0, 0.05, -0.999),
            )
        for ((vx, vy, vz) in views) {
            val len = sqrt(vx * vx + vy * vy + vz * vz)
            AtmosphericSky.sampleInto(
                viewX = vx / len,
                viewY = vy / len,
                viewZ = vz / len,
                sunX = sunX,
                sunY = sunY,
                sunZ = sunZ,
                upX = upX,
                upY = upY,
                upZ = upZ,
                out = out,
            )
            assertTrue(out.red.isFinite() && out.red >= 0f)
            assertTrue(out.green.isFinite() && out.green >= 0f)
            assertTrue(out.blue.isFinite() && out.blue >= 0f)
        }
    }
}
