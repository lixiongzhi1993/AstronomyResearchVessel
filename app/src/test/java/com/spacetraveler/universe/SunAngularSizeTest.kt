package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.surface.SunDisk
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.StellarModel
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.adapter.bodyImpostorIntensityAt
import kotlin.math.abs
import kotlin.math.asin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **太阳角径的唯一来源**（`SunAngularSize`，V7 / BUG-0168）。
 *
 * 锁四件事：
 *
 * | 判据 | 不对时的现象 |
 * | --- | --- |
 * | 1 AU 处的值 = `asin(R☉ / 1 AU)` | 兜底值与《planetSurface》端口默认值对不上 |
 * | T1 天球 / 舱内光 / T3 地面盘读同一个函数 | 三条带各说一套角径，换带时太阳跳大小 |
 * | 显示下限 0.15° 只在物理角径不可分辨处生效 | 1 AU 太阳被抬到 1.2°（旧 bug 的直接形态） |
 * | 光温反推半径可逆 | T3 交接单丢半径后太阳盘尺寸凭空改变 |
 */
class SunAngularSizeTest {

    /** 太阳几何：1 AU 处的物理半角（度）。 */
    private val halfAngleAtOneAu = SunAngularSize.halfAngleDegreesOfAu(PlanetModel.SUN_RADIUS_IN_AU, 1.0)

    @Test
    fun `1 AU 处的角径等于 asin 半径比`() {
        val expected = Math.toDegrees(asin(PlanetModel.SUN_RADIUS_IN_AU)).toFloat()
        assertEquals("现算值必须 = asin(R☉/1AU)", expected, halfAngleAtOneAu, 1e-6f)
        assertEquals("兜底常量必须与现算值一致（±0.001°）", expected, SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG, 1e-3f)
        assertTrue("全角必须落在 0.53° 附近（实际 ${halfAngleAtOneAu * 2}°）", abs(halfAngleAtOneAu * 2 - 0.5329f) < 0.01f)
    }

    @Test
    fun `四条消费路径在同一半径距离下给出同一个数`() {
        // 火星轨道：1.52 AU，物理半角 0.1753°
        val distanceAu = 1.52
        val reference = SunAngularSize.halfAngleDegreesOfAu(PlanetModel.SUN_RADIUS_IN_AU, distanceAu)
        assertEquals(
            "T1 天球（SystemSkyLayout.physicalHalfAngleDegrees）",
            reference,
            SystemSkyLayout.physicalHalfAngleDegrees(PlanetModel.SUN_RADIUS_IN_AU, distanceAu),
            1e-6f,
        )
        assertEquals(
            "舱内光（SystemLightModel.apparentHalfAngleDeg）",
            reference,
            SystemLightModel.apparentHalfAngleDeg(1.0, distanceAu),
            1e-6f,
        )
        assertEquals(
            "米 / AU 两个入口同值（T2 / T3 用米、T1 用 AU）",
            reference,
            SunAngularSize.halfAngleDegrees(
                PlanetModel.SUN_RADIUS_IN_AU * AU_IN_METERS,
                distanceAu * AU_IN_METERS,
            ),
            1e-6f,
        )
        // T3 兜底常量与 1 AU 现算值必须同源（SunDisk 直接复用该常量）
        assertEquals(
            "SunDisk.HALF_ANGLE_DEG 必须是 SunAngularSize 的 1 AU 值",
            SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG,
            SunDisk.HALF_ANGLE_DEG,
            0f,
        )
    }

    @Test
    fun `显示下限只在物理角径不可分辨的距离外生效`() {
        // 1 AU：物理 0.266° > 下限 0.15° ⇒ 显示 = 物理（旧实现被抬到 0.6°）
        val atOneAu = SystemSkyLayout.displayHalfAngleDegrees(
            physicalDegrees = halfAngleAtOneAu,
            floorDegrees = SystemSkyLayout.STAR_HALF_ANGLE_FLOOR_DEG,
        )
        assertEquals("1 AU 的太阳必须按物理角径画", halfAngleAtOneAu, atOneAu, 1e-6f)
        // 下限生效的边界：R☉/sin(0.15°) ≈ 1.78 AU
        val boundaryAu = PlanetModel.SUN_RADIUS_IN_AU / Math.sin(Math.toRadians(SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG.toDouble()))
        assertTrue("边界必须落在 1.7–1.8 AU（实际 $boundaryAu）", boundaryAu in 1.7..1.8)
        val beyond = SystemSkyLayout.displayHalfAngleDegrees(
            physicalDegrees = SunAngularSize.halfAngleDegreesOfAu(PlanetModel.SUN_RADIUS_IN_AU, 2.5),
            floorDegrees = SystemSkyLayout.STAR_HALF_ANGLE_FLOOR_DEG,
        )
        assertEquals(
            "2.5 AU 处物理角径已不可分辨，抬到下限",
            SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG,
            beyond,
            1e-6f,
        )
    }

    @Test
    fun `旧的三套口径都超出 5 个百分点 这一条就是 BUG-0168 的回归锁`() {
        // 旧值：巡航光斑 0.843°（√(θ²+0.8²)）、T2 片元日盘 1.404°–2.562°、T3 0.267°（已接近物理）
        val physical = halfAngleAtOneAu
        listOf(0.843f, 1.404f, 2.562f, 0.6f).forEach { legacy ->
            val relative = abs(legacy - physical) / physical
            assertTrue(
                "旧口径 $legacy° 相对物理 $physical° 的偏差 $relative 必须 > 5%（否则这条测试失去意义）",
                relative > 0.05f,
            )
        }
    }

    @Test
    fun `由光度和温度反推半径可逆`() {
        // 太阳：L = 1, T = 5772 K ⇒ R = 1 R☉
        val sunTemperature = StellarModel.SUN_TEMPERATURE_K
        assertEquals("太阳必须解回 1 R☉", 1.0, SunAngularSize.radiusSolarOfLuminosity(1.0, sunTemperature), 1e-9)
        // 10 倍光度、6000 K：R = √10 / (6000/5772)² ≈ 2.94 R☉
        val expected = Math.sqrt(10.0) / Math.pow(6000.0 / sunTemperature, 2.0)
        assertEquals("光温 → 半径必须符合 Stefan–Boltzmann", expected, SunAngularSize.radiusSolarOfLuminosity(10.0, 6000.0), 1e-9)
        // 生成侧本来就是"半径 + 温度 → 光度"，所以反解必须回到同一个半径
        val radiusSolar = 2.5
        val temperature = 7200.0
        val luminosity = radiusSolar * radiusSolar * Math.pow(temperature / sunTemperature, 4.0)
        assertEquals(
            "半径 → 光度 → 半径必须闭合",
            radiusSolar,
            SunAngularSize.radiusSolarOfLuminosity(luminosity, temperature),
            1e-9,
        )
        assertEquals("非法输入必须返回 0（当作没有主星）", 0.0, SunAngularSize.radiusSolarOfLuminosity(0.0, sunTemperature), 0.0)
        assertEquals("温度非法必须返回 0", 0.0, SunAngularSize.radiusSolarOfLuminosity(1.0, 0.0), 0.0)
    }

    @Test
    fun `天体四边形的圆面边缘与 GLSL 日盘同形`() {
        // T3 用 body impostor 贴图（圆面占 1/BODY_HALO_SCALE），T2 的 GLSL 用
        // PS_SUN_HALO_SCALE = 2.6 + PS_SUN_GLOW_EDGE = 0.30 + PS_SUN_LIMB_DARKENING = 0.30。
        // 两边必须逐段同值，否则换带时太阳的"边缘亮度"会跳。
        val edge = 1f / BODY_HALO_SCALE
        assertEquals("圆面边缘亮度必须 = GLSL 的 PS_SUN_GLOW_EDGE（0.30）", 0.30f, bodyImpostorIntensityAt(edge), 1e-6f)
        assertEquals("四边形边界必须归零（否则看到方框）", 0f, bodyImpostorIntensityAt(1f), 0f)
        assertEquals("中心必须是满亮", 1f, bodyImpostorIntensityAt(0f), 1e-6f)
    }

    /** 1 AU 的米数（IAU 2012 定义值）：只用于"米 / AU 两个入口同值"这一条测试。 */
    private companion object {
        const val AU_IN_METERS = 149_597_870_700.0
    }
}
