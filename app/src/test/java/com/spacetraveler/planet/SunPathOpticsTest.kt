package com.spacetraveler.planet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 太阳方向光学厚度（候选 A）的纯函数锁。
 *
 * ## 这里钉的是什么
 *
 * 1. **空气质量曲线**：天顶 = 1、地平线 = Kasten–Young 的 37.9、30° ≈ 2、随太阳下沉单调增长。
 *    这是"太阳越低 ⇒ 气柱越长"的唯一来源；曲线错了，暮光的因果就断了。
 * 2. **相对透过率白昼恒为 1**：所有调用点已有的白昼亮度标定不能被这条改动推翻。
 * 3. **暮光逐通道红移**：贴地太阳时 R > G > B，且 B 落到下限附近 —— 这就是"深红"。
 * 4. **下限不让天空变纯黑**：火星那种厚尘埃档也不能出现 0。
 * 5. **与 GLSL 同源**：常数 37.90 / 0.35 / 0.02 在 `planetSurface.glsl` 里有逐值镜像。
 */
class SunPathOpticsTest {

    /** 地球剖面（`tauRayleighRgb = (0.049, 0.115, 0.281)`、τMie = 0.04、臭氧 300 DU）。 */
    private val earth = AtmosphereProfile.EARTH

    /** 火星剖面（尘埃 τ = 0.9，三通道几乎相同 ⇒ 中性但极暗）。 */
    private val mars = AtmosphereProfile.MARS

    /** 无大气的真空档（三通道厚度全 0）。 */
    private val airless = AtmosphereProfile.AIRLESS

    @Test
    fun `air mass at zenith is exactly one`() {
        assertEquals(1.0, SunPathOptics.airMassOf(1.0), 1e-9)
        // 天顶附近也不能因为 Kasten–Young 的拟合误差掉到 1 以下
        assertTrue(SunPathOptics.airMassOf(0.999) >= 1.0)
    }

    @Test
    fun `air mass at the horizon is Kasten Young horizon value`() {
        assertEquals(SunPathOptics.HORIZON_AIR_MASS, SunPathOptics.airMassOf(0.0), 1e-9)
        // 太阳已落到地平线以下：直射光被行星挡住，气柱长度不再增加
        assertEquals(SunPathOptics.HORIZON_AIR_MASS, SunPathOptics.airMassOf(-0.5), 1e-9)
    }

    @Test
    fun `air mass at thirty degrees is about two`() {
        // 平壁近似 1/sin30° = 2；球面 + 折射修正与它差不到 1%
        assertEquals(2.0, SunPathOptics.airMassOf(0.5), 0.02)
    }

    @Test
    fun `air mass grows monotonically as the sun sinks`() {
        var previous = 0.0
        var elevation = 90
        while (elevation >= 0) {
            val airMass = SunPathOptics.airMassOf(Math.sin(Math.toRadians(elevation.toDouble())))
            assertTrue("仰角 $elevation° 的空气质量 $airMass 应不小于更高的 $previous", airMass >= previous - 1e-9)
            previous = airMass
            elevation -= 1
        }
        assertEquals(SunPathOptics.HORIZON_AIR_MASS, previous, 1e-6)
    }

    @Test
    fun `sun tint is white at zenith so daylight calibration is untouched`() {
        val tint = SunPathOptics.transmittanceRatioOf(earth, 1.0)
        assertEquals(1f, tint.red, 1e-6f)
        assertEquals(1f, tint.green, 1e-6f)
        assertEquals(1f, tint.blue, 1e-6f)
    }

    @Test
    fun `sun tint is nearly untouched at thirty degrees`() {
        // 30° 太阳仍然是"白天"：三通道都在 0.9 以上，红比蓝高但差距不大
        val tint = SunPathOptics.transmittanceRatioOf(earth, 0.5)
        assertTrue("R=${tint.red}", tint.red > 0.9f)
        assertTrue("G=${tint.green}", tint.green > 0.9f)
        assertTrue("B=${tint.blue}", tint.blue > 0.85f)
        assertTrue("红应略高于蓝", tint.red > tint.blue)
    }

    @Test
    fun `sun tint deepens into red at the horizon`() {
        val tint = SunPathOptics.transmittanceRatioOf(earth, 0.0)
        assertTrue("R=${tint.red} 应落在 0.15–0.35", tint.red in 0.15f..0.35f)
        assertTrue("G=${tint.green} 应小于红", tint.green < tint.red)
        assertTrue("B=${tint.blue} 应小于绿", tint.blue < tint.green)
        // 蓝色被吃掉大半 ⇒ "深红"而不是"橙"
        assertTrue("B=${tint.blue} 应接近下限", tint.blue < 0.10f)
        // 下限保证不会变纯黑
        assertTrue("B 不得低于下限", tint.blue >= SunPathOptics.TWILIGHT_FLOOR.toFloat() - 1e-6f)
    }

    @Test
    fun `sun tint is monotone per channel as the sun sinks`() {
        var elevation = 90
        var previous = SunPathOptics.transmittanceRatioOf(earth, 1.0)
        while (elevation >= 0) {
            val tint = SunPathOptics.transmittanceRatioOf(earth, Math.sin(Math.toRadians(elevation.toDouble())))
            val label = "仰角 $elevation°"
            assertTrue("$label 红通道应不增", tint.red <= previous.red + 1e-6f)
            assertTrue("$label 绿通道应不增", tint.green <= previous.green + 1e-6f)
            assertTrue("$label 蓝通道应不增", tint.blue <= previous.blue + 1e-6f)
            previous = tint
            elevation -= 1
        }
    }

    @Test
    fun `airless profile keeps the sky colour unchanged`() {
        val tint = SunPathOptics.transmittanceRatioOf(airless, 0.0)
        assertEquals(1f, tint.red, 1e-6f)
        assertEquals(1f, tint.green, 1e-6f)
        assertEquals(1f, tint.blue, 1e-6f)
    }

    @Test
    fun `dust dominated atmosphere stays nearly neutral but never black`() {
        // 火星 τ=0.9 由尘埃（Mie）主导，三通道几乎同值 ⇒ 暮光偏中性灰蓝
        // （真实火星日落是蓝灰的；本项目不做选择性吸收，这里只钉"中性 + 不全黑"）
        val tint = SunPathOptics.transmittanceRatioOf(mars, 0.0)
        val brightest = maxOf(tint.red, tint.green, tint.blue)
        val dimmest = minOf(tint.red, tint.green, tint.blue)
        assertTrue("三通道差 ${brightest / dimmest} 倍，应接近中性", brightest / dimmest < 1.2f)
        assertTrue("不得归零", dimmest >= SunPathOptics.TWILIGHT_FLOOR.toFloat() - 1e-6f)
    }

    @Test
    fun `vertical optical depth adds rayleigh mie and ozone`() {
        val out = com.spacetraveler.math.MutableLinearRgb()
        SunPathOptics.verticalOpticalDepthInto(earth, out)
        assertEquals((0.049 + 0.040 + 0.032).toFloat(), out.red, 1e-6f)
        assertEquals((0.115 + 0.040 + 0.020).toFloat(), out.green, 1e-6f)
        assertEquals((0.281 + 0.040 + 0.004).toFloat(), out.blue, 1e-6f)
    }
}
