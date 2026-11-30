package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceSky]（GPU 窗面天空 v2）的**常量镜像锁**与**行为锁**。
 *
 * ## 为什么要两条锁一起上
 *
 * BUG-0136 的教训：常量锁全绿而画面没有变化。所以这里除了"Kotlin 与两份 GLSL 的
 * `PS_SKY_*` 逐值相同"，还必须锁住**这条公式真的随高度变暗**——
 * 那才是 BUG-0137 的判据（v1 同色是"没有高度项"，不是"常数写错了"）。
 *
 * ## 档位
 *
 * JVM 单测 ⇒ `未验证` 平台观感；数值判据本身可复现。
 */
class SurfaceSkyTest {

    /** 着色器源目录（相对 `app/` 模块根，与 `PlanetSurfaceShaderParityTest` 同一约定）。 */
    private val sourceDirectory = File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    /** 真机 / 生产版着色器。 */
    private val production = File(sourceDirectory, "planetSurface.glsl")

    /** 模拟器版着色器。 */
    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** 温带（地球类）白昼天空色，线性光；与 `GroundSkyPalette.TEMPERATE_DAY_SKY` 同值。 */
    private val temperateHaze = doubleArrayOf(0.52, 0.62, 0.78)

    /** 干旱（火星类）白昼天空色，线性光；与 `GroundSkyPalette.ARID_DAY_SKY` 同值。 */
    private val aridHaze = doubleArrayOf(0.58, 0.40, 0.19)

    /** 采样一次的返回（显示域 0–1 与亮度）。 */
    private data class SkySample(val red: Float, val green: Float, val blue: Float) {
        /** 显示域感知亮度（Rec. 709 权重）。 */
        val luminance: Double
            get() = SurfaceSky.luminance(red.toDouble(), green.toDouble(), blue.toDouble())
    }

    /** 按给定参数采样一片天空（温带尘霾色，太阳高度 45°）。 */
    private fun sample(
        rayUpness: Double,
        eyeAltitudeM: Double,
        sunUpness: Double = 0.7071,
        rayDotSun: Double = 0.0,
        haze: DoubleArray = temperateHaze,
        hasAtmosphere: Boolean = true,
    ): SkySample {
        val out = MutableLinearRgb()
        SurfaceSky.sampleInto(
            rayUpness = rayUpness,
            rayDotSun = rayDotSun,
            sunUpness = sunUpness,
            eyeAltitudeM = eyeAltitudeM,
            hasAtmosphere = hasAtmosphere,
            hazeRed = haze[0],
            hazeGreen = haze[1],
            hazeBlue = haze[2],
            out = out,
        )
        return SkySample(out.red, out.green, out.blue)
    }

    /** 读一份着色器源码；缺文件直接失败（宁可红，也不要静默跳过）。 */
    private fun sourceOf(file: File): String {
        assertTrue("着色器文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 抽出 `const float PS_SKY_X = <数>;` 与 `const vec3 PS_SKY_X = vec3(…);`。 */
    private fun skyConstants(source: String): Map<String, String> {
        val pattern = Regex("""const\s+(?:float|vec3)\s+(PS_SKY_[A-Z0-9_]+)\s*=\s*([^;]+);""")
        return pattern.findAll(source).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    /** 从 `vec3(a, b, c)` 里取三个数。 */
    private fun vec3Of(literal: String): DoubleArray {
        val inner = literal.substringAfter("vec3(").substringBeforeLast(")")
        return inner.split(',').map { it.trim().toDouble() }.toDoubleArray()
    }

    @Test
    fun `两份着色器的天空常量与 Kotlin 逐值相同`() {
        val expected = mapOf(
            "PS_SKY_SCALE_HEIGHT_M" to SurfaceSky.SCALE_HEIGHT_M,
            "PS_SKY_MIN_COS" to SurfaceSky.MIN_COS,
            "PS_SKY_TAU_MIE" to SurfaceSky.TAU_MIE,
            "PS_SKY_MIE_G" to SurfaceSky.MIE_G,
            "PS_SKY_GAIN_RAYLEIGH" to SurfaceSky.GAIN_RAYLEIGH,
            "PS_SKY_GAIN_MIE" to SurfaceSky.GAIN_MIE,
            "PS_SKY_HAZE_MIX" to SurfaceSky.HAZE_MIX,
            "PS_SKY_NIGHT_FLOOR" to SurfaceSky.NIGHT_FLOOR,
            "PS_SKY_SUN_TINT_MIX" to SurfaceSky.SUN_TINT_MIX,
        )
        for (file in listOf(production, lite)) {
            val constants = skyConstants(sourceOf(file))
            for ((name, value) in expected) {
                assertTrue("${file.name} 缺少常量 $name", constants.containsKey(name))
                val actual = constants.getValue(name).toDouble()
                assertTrue(
                    "${file.name} 的 $name = $actual，与 Kotlin 的 $value 不一致",
                    abs(actual - value) < 1e-9,
                )
            }
            assertTrue("${file.name} 缺少常量 PS_SKY_TAU_RAYLEIGH", constants.containsKey("PS_SKY_TAU_RAYLEIGH"))
            val tau = vec3Of(constants.getValue("PS_SKY_TAU_RAYLEIGH"))
            for (channel in 0..2) {
                assertTrue(
                    "${file.name} 的 PS_SKY_TAU_RAYLEIGH[$channel] = ${tau[channel]}，与 Kotlin 的 ${SurfaceSky.TAU_RAYLEIGH[channel]} 不一致",
                    abs(tau[channel] - SurfaceSky.TAU_RAYLEIGH[channel]) < 1e-9,
                )
            }
        }
    }

    /**
     * BUG-0137 的结构锁：天空必须拿到**视点高度**，且 v1 的"恒亮天蓝"不许回来。
     *
     * 只锁常量不够：v1 也有常量（两个颜色字面量），问题在于它们与高度无关。
     */
    @Test
    fun `天空必须按视点高度衰减而不是恒亮占位`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 的天空必须接收 eyeAltitudeM（BUG-0137）",
                Regex("""float\s+eyeAltitudeM,\s*float\s+hasAtmosphere""").containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 必须在主函数里算出 eyeAltitudeM = eyeDistanceM − radius",
                source.contains("float eyeAltitudeM = max(eyeDistanceM - radius, 0.0);"),
            )
            assertEquals(
                "${file.name} 的三处 psSky 调用都要传高度、尘霾色与 V1 的臭氧 / 云量、V7 的日盘角径" +
                    "（漏一处就有一个分支仍是恒亮板、没有臭氧或日盘大小对不上）",
                3,
                Regex(
                    """psSky\(rayBody,\s*sunDirBody,\s*eyeAltitudeM,\s*hasAtmosphere,\s*hazeColor,\s*ozoneTau,\s*sunHalfAngleDeg,\s*cloudCoverage\)""",
                ).findAll(source).count(),
            )
            assertFalse(
                "${file.name} 又出现了 v1 的恒亮天蓝 `mix(vec3(0.62, 0.70, 0.82), …)`（BUG-0137 复现）",
                source.contains("mix(vec3(0.62, 0.70, 0.82), vec3(0.20, 0.38, 0.68)"),
            )
        }
    }

    @Test
    fun `60 公里天顶必须是太空黑`() {
        val zenith = sample(rayUpness = 1.0, eyeAltitudeM = 60_000.0)
        assertTrue(
            "60 km 已在（大部分）大气之上，天顶亮度应 < 0.02，实际 ${zenith.luminance}",
            zenith.luminance < 0.02,
        )
    }

    @Test
    fun `天空亮度随高度单调下降且 20 公里比地面暗 5 倍以上`() {
        val ground = sample(rayUpness = 1.0, eyeAltitudeM = 0.0)
        val low = sample(rayUpness = 1.0, eyeAltitudeM = 5_000.0)
        val high = sample(rayUpness = 1.0, eyeAltitudeM = 20_000.0)
        val space = sample(rayUpness = 1.0, eyeAltitudeM = 60_000.0)
        assertTrue("地面天顶必须比 5 km 亮", ground.luminance > low.luminance)
        assertTrue("5 km 天顶必须比 20 km 亮", low.luminance > high.luminance)
        assertTrue("20 km 天顶必须比 60 km 亮", high.luminance > space.luminance)
        assertTrue(
            "20 km 天顶应至少比地面暗 5 倍（实测比 ${ground.luminance / high.luminance}）",
            ground.luminance / high.luminance > 5.0,
        )
    }

    @Test
    fun `地面天顶偏蓝且地平线更亮`() {
        val zenith = sample(rayUpness = 1.0, eyeAltitudeM = 0.0)
        assertTrue(
            "地面天顶必须是蓝 > 绿 > 红，实际 (${zenith.red}, ${zenith.green}, ${zenith.blue})",
            zenith.blue > zenith.green && zenith.green > zenith.red,
        )
        val horizon = sample(rayUpness = 0.0, eyeAltitudeM = 0.0)
        assertTrue(
            "地平线的长斜程必须比天顶亮（否则又是「一块平板」）：天顶 ${zenith.luminance} vs 地平线 ${horizon.luminance}",
            horizon.luminance > zenith.luminance,
        )
    }

    @Test
    fun `20 公里仍能看到一条地平线亮带而天顶是深色`() {
        val zenith = sample(rayUpness = 1.0, eyeAltitudeM = 20_000.0)
        val horizon = sample(rayUpness = 0.0, eyeAltitudeM = 20_000.0)
        assertTrue(
            "20 km 的天顶应明显暗于地平线（实际 ${zenith.luminance} vs ${horizon.luminance}）",
            horizon.luminance > zenith.luminance * 3.0,
        )
        assertTrue("20 km 的地平线不许烧成纯白", horizon.blue < 0.995f)
    }

    @Test
    fun `无大气天体返回深空底色且不留太阳盘`() {
        val normal = sample(rayUpness = 0.2, eyeAltitudeM = 10_000.0, hasAtmosphere = false)
        val facingSun = sample(
            rayUpness = 0.2,
            eyeAltitudeM = 10_000.0,
            rayDotSun = 1.0,
            hasAtmosphere = false,
        )
        assertEquals(SurfaceSky.AIRLESS_RED, normal.red, 0.0f)
        assertEquals(SurfaceSky.AIRLESS_GREEN, normal.green, 0.0f)
        assertEquals(SurfaceSky.AIRLESS_BLUE, normal.blue, 0.0f)
        assertEquals("无大气天体不该有太阳盘", normal.luminance, facingSun.luminance, 1e-12)
    }

    @Test
    fun `夜间天空不许纯黑也不许发亮`() {
        val night = sample(rayUpness = 1.0, eyeAltitudeM = 0.0, sunUpness = -0.30)
        assertTrue("夜间天空应有 ${SurfaceSky.NIGHT_FLOOR} 的底色，不允许纯黑", night.luminance > 0.005)
        assertTrue("夜间天空不许亮过 0.05，实际 ${night.luminance}", night.luminance < 0.05)
    }

    @Test
    fun `面向太阳的一侧比背向亮`() {
        val toward = sample(rayUpness = 0.4, eyeAltitudeM = 0.0, rayDotSun = 0.92)
        val away = sample(rayUpness = 0.4, eyeAltitudeM = 0.0, rayDotSun = -0.92)
        assertTrue(
            "太阳方向的 Mie 前向散射必须更亮（实际 ${toward.luminance} vs ${away.luminance}）",
            toward.luminance > away.luminance,
        )
    }

    @Test
    fun `干旱气候的尘霾会把天空染暖`() {
        val temperate = sample(rayUpness = 1.0, eyeAltitudeM = 0.0, haze = temperateHaze)
        val arid = sample(rayUpness = 1.0, eyeAltitudeM = 0.0, haze = aridHaze)
        val temperateWarmth = temperate.red.toDouble() / temperate.blue
        val aridWarmth = arid.red.toDouble() / arid.blue
        assertTrue(
            "火星类尘霾的天空应比地球类更暖：$aridWarmth 应 > $temperateWarmth",
            aridWarmth > temperateWarmth,
        )
    }

    @Test
    fun `密度按标高指数衰减`() {
        assertEquals(1.0, SurfaceSky.densityAtAltitude(0.0), 1e-12)
        assertEquals(kotlin.math.exp(-1.0), SurfaceSky.densityAtAltitude(SurfaceSky.SCALE_HEIGHT_M), 1e-12)
        assertEquals(1.0, SurfaceSky.densityAtAltitude(-500.0), 1e-12)
        assertTrue("60 km 密度应 < 1e-3", SurfaceSky.densityAtAltitude(60_000.0) < 1e-3)
    }
}
