package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.celestial.appearance.CloudLatitudeBands
import com.spacetraveler.math.DoubleVec3
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云场（`CloudField`）与两份着色器的**常量 / 公式镜像锁**。
 *
 * ## 为什么要锁
 *
 * 云现在被四条路径画：T1 球面代理（CPU 顶点色）、T2 CPU 光栅、T2 GPU 窗面、
 * T3 贴地天空穹顶。`CloudField` 是唯一权威，两份 GLSL 是**手写镜像**。
 * 镜像漏一个常量，编译不报错、模拟器上也看不出来，只会在换带时表现为
 * "云换了高度 / 换了厚薄 / 颗粒忽有忽无" —— 正是用户报的那类突变。
 *
 * 读文件的方式与 `PlanetSurfaceShaderParityTest` 相同（相对 `app/` 模块根）。
 */
class CloudFieldParityTest {

    /** 着色器源目录（相对 `app/` 模块根）。 */
    private val sourceDirectory =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    /** 真机 / 生产版。 */
    private val production = File(sourceDirectory, "planetSurface.glsl")

    /** 模拟器版。 */
    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** 两份着色器都要核，缺一份就等于没锁。 */
    private val shaders = listOf(production, lite)

    /** 读一份着色器源码；文件不存在就直接判失败（宁可构建红，也不要静默跳过）。 */
    private fun sourceOf(file: File): String {
        assertTrue("着色器文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /**
     * 抽出一个 `float psXxx(...)` 函数体里**按顺序**出现在 `return` 后面的数字。
     *
     * 壳表在 GLSL 里是一串 `if (shell == n) return <数>;` + 兜底 `return <数>;`，
     * 用常量声明表达不了（GLSL 没有 const 数组字面量），所以按 return 顺序取。
     */
    private fun numericReturns(file: File, functionName: String): List<Double> {
        val source = sourceOf(file)
        val start = source.indexOf("float $functionName(")
        assertTrue("${file.name} 里找不到函数 $functionName", start >= 0)
        val bodyStart = source.indexOf('{', start)
        val bodyEnd = source.indexOf("\n}", bodyStart)
        assertTrue("${file.name} 里 $functionName 没有正常闭合", bodyEnd > bodyStart)
        val body = source.substring(bodyStart, bodyEnd)
        return Regex("""return\s+([0-9]+(?:\.[0-9]+)?)\s*;""")
            .findAll(body)
            .map { it.groupValues[1].toDouble() }
            .toList()
    }

    /** 抽 `const float PS_X = <数>;` 的数值表。 */
    private fun floatConstants(file: File): Map<String, Double> {
        val pattern = Regex("""const\s+float\s+(PS_[A-Z0-9_]+)\s*=\s*(-?[0-9]+(?:\.[0-9]+)?)\s*;""")
        return pattern.findAll(sourceOf(file)).associate { match ->
            match.groupValues[1] to match.groupValues[2].toDouble()
        }
    }

    /** 抽 `const int PS_X = <整数>;` 的数值表（步数用它锁）。 */
    private fun intConstants(file: File): Map<String, Int> {
        val pattern = Regex("""const\s+int\s+(PS_[A-Z0-9_]+)\s*=\s*([0-9]+)\s*;""")
        return pattern.findAll(sourceOf(file)).associate { match ->
            match.groupValues[1] to match.groupValues[2].toInt()
        }
    }

    // —— 常量镜像 ——

    /**
     * 云壳的**相对位置**必须两份同值，且地球档要逐值回到 `CloudField.SHELL_ALTITUDES_M`。
     *
     * V1（2026-11-27）起壳高不再是函数里的四个常数：云带上下沿由端口 `cloudDeck` 给
     * （火星 15–25 km、金星 45–70 km 以前全被画在 2–13 km），函数只剩
     * `下沿 + 份额 × 厚度`。所以这里锁两件事：
     * 1. `psCloudShellShare` 的四个份额 = `CloudDeck.SHELL_SHARES`（地球档反解值）；
     * 2. `psCloudShellAltitude` 真的从端口 deck 换算，而不是又退回地球常数。
     *
     * 份额写错一位 = 地球档的云层整体挪高度（地球 2 / 6 / 9 / 13 km 不再对上）。
     */
    @Test
    fun `两份着色器的云壳份额与 CloudDeck 一致`() {
        val earth = CloudDeck.EARTH
        val expectedShares = cloudDeckShellShares()
        for (file in shaders) {
            val source = sourceOf(file)
            val shareStart = source.indexOf("float psCloudShellShare(")
            assertTrue("${file.name} 里找不到 psCloudShellShare（云带换算的中枢）", shareStart >= 0)
            val shareBody = source.substring(shareStart, source.indexOf("\n}", shareStart))
            val literals = Regex("""return\s+([0-9. /]+)\s*;""")
                .findAll(shareBody)
                .map { it.groupValues[1].trim() }
                .toList()
            assertEquals("${file.name} 的云壳份额个数", expectedShares.size, literals.size)
            for (shell in literals.indices) {
                val text = literals[shell]
                val value =
                    text.split('/').map { it.trim().toDouble() }.let { parts ->
                        // 份额源码写成 `4.0 / 11.0`（地球 2–13 km 反解），要按除法求值。
                        if (parts.size == 2) parts[0] / parts[1] else parts[0]
                    }
                assertEquals(
                    "${file.name} 第 $shell 层份额（源码字面量 '$text'）",
                    expectedShares[shell],
                    value,
                    1e-9,
                )
            }

            val altitudeStart = source.indexOf("float psCloudShellAltitude(")
            assertTrue("${file.name} 里找不到 psCloudShellAltitude", altitudeStart >= 0)
            val altitudeBody = source.substring(altitudeStart, source.indexOf("\n}", altitudeStart))
            assertTrue(
                "${file.name} 的 psCloudShellAltitude 必须由端口 deck 换算（`deck.x + 份额 × max(deck.y − deck.x, 0)`）",
                altitudeBody.contains("vec3 deck") &&
                    altitudeBody.contains("deck.x") &&
                    altitudeBody.contains("deck.y") &&
                    altitudeBody.contains("psCloudShellShare("),
            )
        }
        assertEquals(
            "地球档的云带厚度必须是 11 km（份额的分母）",
            CloudDeck.EARTH_THICKNESS_M,
            earth.thicknessM,
            1e-9,
        )
    }

    /**
     * 地球档份额：`(h − 下沿) / 厚度`，逐层与 `CloudField.SHELL_ALTITUDES_M` 对齐。
     *
     * 不从 `CloudDeck` 读私有表：这里要用**独立的算式**验证它与 `CloudField` 一致，
     * 否则两边同时写错也测不出来。
     */
    private fun cloudDeckShellShares(): List<Double> {
        val base = CloudField.SHELL_ALTITUDES_M.first()
        val thickness = CloudField.SHELL_ALTITUDES_M.last() - base
        return CloudField.SHELL_ALTITUDES_M.map { (it - base) / thickness }
    }

    /** 各壳不透明度上限必须两份同值（厚薄差就是"云的层次感"本身）。 */
    @Test
    fun `两份着色器的云壳不透明度与 CloudField 一致`() {
        for (file in shaders) {
            val alphas = numericReturns(file, "psCloudShellAlpha")
            assertEquals(CloudField.SHELL_ALPHA_MAX.size, alphas.size)
            for (shell in alphas.indices) {
                assertEquals(
                    "${file.name} 第 $shell 层壳不透明度",
                    CloudField.SHELL_ALPHA_MAX[shell],
                    alphas[shell],
                    1e-9,
                )
            }
        }
    }

    /** 各壳背光亮度必须两份同值，否则两条路径的"云顶 / 云底"明暗差不同。 */
    @Test
    fun `两份着色器的云壳亮度与 CloudField 一致`() {
        for (file in shaders) {
            val bright = numericReturns(file, "psCloudShellBright")
            assertEquals(CloudField.SHELL_BASE_BRIGHT.size, bright.size)
            for (shell in bright.indices) {
                assertEquals(
                    "${file.name} 第 $shell 层壳亮度",
                    CloudField.SHELL_BASE_BRIGHT[shell],
                    bright[shell],
                    1e-9,
                )
            }
        }
    }

    /** 细带频率必须与 `CloudField.BAND_SCALES` 的 850 / 8500 / 85000 三档一致。 */
    @Test
    fun `两份着色器的细带频率与 CloudField 一致`() {
        val expected = CloudField.BAND_SCALES.drop(2)
        for (file in shaders) {
            val scales = numericReturns(file, "psCloudFineBandScale")
            assertEquals("${file.name} 的细带档数", expected.size, scales.size)
            for (band in scales.indices) {
                assertEquals(
                    "${file.name} 第 $band 细带频率",
                    expected[band],
                    scales[band],
                    1e-9,
                )
            }
        }
    }

    /**
     * 云场的可调阈值：出现门槛、颗粒退场、壳视差、鼓包几何、云影、边缘软度。
     *
     * 逐条对到 Kotlin 常量 —— 这些数就是"远处是点云、近处是体积云"的分界，
     * 两份不一致时模拟器上调好的颗粒感装到真机上就换了。
     */
    @Test
    fun `两份着色器的云阈值与 CloudField 一致`() {
        val expected =
            mapOf(
                "PS_CLOUD_SHADOW_STRENGTH" to CloudField.SHADOW_STRENGTH,
                "PS_CLOUD_EDGE_SOFTNESS" to CloudField.EDGE_SOFTNESS,
                "PS_CLOUD_ENVELOPE_SCALE" to CloudField.BAND_SCALES[0],
                "PS_CLOUD_EROSION_MIN" to CloudField.CLUSTER_EROSION_MIN,
                "PS_CLOUD_EROSION_GAIN" to CloudField.CLUSTER_EROSION_GAIN,
                "PS_CLOUD_EROSION_NOISE_LOW" to CloudField.CLUSTER_EROSION_NOISE_LOW,
                "PS_CLOUD_EROSION_NOISE_HIGH" to CloudField.CLUSTER_EROSION_NOISE_HIGH,
                "PS_CLOUD_CORE_FILL_NEAR_M" to CloudField.CORE_FILL_RAMP_NEAR_M,
                "PS_CLOUD_CORE_FILL_FULL_M" to CloudField.CORE_FILL_RAMP_FULL_M,
                "PS_CLOUD_CLEAR_MAX" to CloudField.CLOUD_CLEAR_THRESHOLD_MAX,
                "PS_CLOUD_BAND_PRESENCE_MIN_PX" to CloudField.BAND_PRESENCE_MIN_PX,
                "PS_CLOUD_BAND_PRESENCE_FULL_PX" to CloudField.BAND_PRESENCE_FULL_PX,
                "PS_CLOUD_BAND_PARTICLE_FADE_PX" to CloudField.BAND_PARTICLE_FADE_PX,
                "PS_CLOUD_BAND_PARTICLE_GONE_PX" to CloudField.BAND_PARTICLE_GONE_PX,
                "PS_CLOUD_SHELL_GAP_MIN_PX" to CloudField.SHELL_GAP_PRESENCE_MIN_PX,
                "PS_CLOUD_SHELL_GAP_FULL_PX" to CloudField.SHELL_GAP_PRESENCE_FULL_PX,
                "PS_CLOUD_PUFF_NOISE_LOW" to CloudField.PUFF_NOISE_LOW,
                "PS_CLOUD_PUFF_NOISE_HIGH" to CloudField.PUFF_NOISE_HIGH,
                // 云的纬度带（`CloudLatitudeBands`）：四条路径 + T0 圆面共用同一条曲线。
                "PS_CLOUD_LATITUDE_SIXFOLD" to CloudLatitudeBands.SIXFOLD_AMPLITUDE,
                "PS_CLOUD_LATITUDE_TWOFOLD" to CloudLatitudeBands.TWOFOLD_AMPLITUDE,
                "PS_CLOUD_LATITUDE_GAIN_MIN" to CloudLatitudeBands.GAIN_MIN,
                "PS_CLOUD_LATITUDE_GAIN_MAX" to CloudLatitudeBands.GAIN_MAX,
            )
        for (file in shaders) {
            val constants = floatConstants(file)
            for ((glslName, kotlinValue) in expected) {
                val actual =
                    constants[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（与 CloudField 镜像漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual, 1e-9)
            }
        }
    }

    /**
     * 包络的层数与域扭曲必须两份着色器与 Kotlin 一致。
     *
     * 这一组是 2026-11-21 云形重做（照 lab 参考：域扭曲 + 多层倍频）的锁：
     * 层数少一层 = 云变平滑但尺度出现空洞；位移强度差一档 = 旋涡强弱换一个观感；
     * 这两类错误都不会编译失败，只会让"模拟器上调好的云"在真机上换一张脸。
     */
    @Test
    fun `两份着色器的包络层数与域扭曲常量与 CloudField 一致`() {
        val expectedFloats =
            mapOf(
                "PS_CLOUD_ENVELOPE_GAIN" to CloudField.ENVELOPE_OCTAVE_GAIN,
                "PS_CLOUD_ENVELOPE_OCTAVE_OFFSET" to CloudField.ENVELOPE_OCTAVE_OFFSET,
                "PS_CLOUD_WARP_STRENGTH" to CloudField.WARP_STRENGTH,
            )
        val expectedInts =
            mapOf(
                "PS_CLOUD_ENVELOPE_OCTAVES" to CloudField.ENVELOPE_OCTAVES,
                "PS_CLOUD_WARP_OCTAVES" to CloudField.WARP_OCTAVES,
            )
        for (file in shaders) {
            val floats = floatConstants(file)
            for ((glslName, kotlinValue) in expectedFloats) {
                val actual =
                    floats[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（与 CloudField 镜像漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual, 1e-9)
            }
            val ints = intConstants(file)
            for ((glslName, kotlinValue) in expectedInts) {
                val actual =
                    ints[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（与 CloudField 镜像漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual)
            }
        }
    }

    /**
     * W1 / W2（2026-11-27）：云塔高度、worley 遮罩、受光模型必须两份着色器与 Kotlin 逐字一致。
     *
     * 这三组是"云像不像云"的直接来源：塔高决定云顶起伏（没有它四层壳就是一块等厚的板）、
     * worley 权重决定云块圆不圆、多散射 / 环境光决定云底是不是一片死灰。
     * 漏一个不会编译失败，只会让真机与模拟器换一张云脸。
     */
    @Test
    fun `两份着色器的云塔与受光模型常量与 CloudField 一致`() {
        val expected =
            mapOf(
                "PS_CLOUD_TOWER_CELL_M" to CloudField.TOWER_CELL_M,
                "PS_CLOUD_TOWER_TOP_SHARE_MIN" to CloudField.TOWER_TOP_SHARE_MIN,
                "PS_CLOUD_WORLEY_WEIGHT" to CloudField.WORLEY_WEIGHT,
                "PS_CLOUD_WORLEY_LOW" to CloudField.WORLEY_LOW,
                "PS_CLOUD_WORLEY_HIGH" to CloudField.WORLEY_HIGH,
                "PS_CLOUD_MULTI_SCATTER_FLOOR" to CloudField.MULTI_SCATTER_FLOOR,
                "PS_CLOUD_MULTI_SCATTER_DECAY" to CloudField.MULTI_SCATTER_DECAY,
                "PS_CLOUD_HG_G_FORWARD" to CloudField.HG_G_FORWARD,
                "PS_CLOUD_HG_G_BACK" to CloudField.HG_G_BACK,
                "PS_CLOUD_PHASE_BASE" to CloudField.PHASE_BASE,
                "PS_CLOUD_PHASE_FORWARD" to CloudField.PHASE_FORWARD,
                "PS_CLOUD_PHASE_BACK" to CloudField.PHASE_BACK,
                "PS_CLOUD_PHASE_REFERENCE" to CloudField.PHASE_REFERENCE,
                "PS_CLOUD_PHASE_MIN" to CloudField.PHASE_MIN,
                "PS_CLOUD_PHASE_MAX" to CloudField.PHASE_MAX,
                "PS_CLOUD_AMBIENT_BOTTOM" to CloudField.AMBIENT_BOTTOM,
                "PS_CLOUD_AMBIENT_TOP" to CloudField.AMBIENT_TOP,
                "PS_CLOUD_AMBIENT_BLUE_BIAS" to CloudField.AMBIENT_BLUE_BIAS,
                "PS_CLOUD_LIGHT_SUN_SHARE" to CloudField.LIGHT_SUN_SHARE,
                "PS_CLOUD_LIGHT_AMB_SHARE" to CloudField.LIGHT_AMB_SHARE,
            )
        for (file in shaders) {
            val constants = floatConstants(file)
            for ((glslName, kotlinValue) in expected) {
                val actual =
                    constants[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（W1/W2 镜像漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual, 1e-9)
            }
        }
    }

    /**
     * W7（2026-11-27）：云量对天空的压暗 / 去饱和 + 臭氧 + 多次散射补偿。
     *
     * 前三个与 `SkyOptics` 的公开常量同值；后四个在 `SkyOptics` 里是 private，
     * 所以只锁"两份着色器互相同值 + 名字存在"，避免把实现常数抄成两份事实。
     */
    @Test
    fun `两份着色器的天空光学常量与 SkyOptics 一致`() {
        val publicConstants =
            mapOf(
                "PS_SKY_OVERCAST_DIMMING" to SkyOptics.MAX_OVERCAST_DIMMING,
                "PS_SKY_OVERCAST_GRAY_MIX" to SkyOptics.MAX_OVERCAST_GRAY_MIX,
                "PS_SKY_MULTIPLE_SCATTER_GAIN" to SkyOptics.MAX_MULTIPLE_SCATTER_GAIN,
            )
        for (file in shaders) {
            val constants = floatConstants(file)
            for ((glslName, kotlinValue) in publicConstants) {
                val actual =
                    constants[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（W7 天空光学漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual, 1e-9)
            }
            for (privateGlslName in
                listOf(
                    "PS_SKY_OVERCAST_DIMMING_EXPONENT",
                    "PS_SKY_OZONE_MIN_SIN",
                    "PS_SKY_OZONE_MAX_AIR_MASS",
                )) {
                assertTrue(
                    "${file.name} 缺少常量 $privateGlslName（W7：阴天指数 / 空气质量夹取）",
                    constants.containsKey(privateGlslName),
                )
            }
        }
        // 两份必须逐值相同：模拟器上标定好的暮光装到真机上不能变。
        val productionConstants = floatConstants(production)
        val liteConstants = floatConstants(lite)
        for (name in productionConstants.keys.filter { it.startsWith("PS_SKY_") }) {
            assertEquals("$name 两份着色器必须同值", productionConstants.getValue(name), liteConstants.getValue(name), 1e-9)
        }
    }

    /**
     * 两份着色器的包络都必须是「域扭曲 → 多层倍频」，不能再退回单次 `psFbm(…, 2)`。
     *
     * 只锁常量锁不住结构：把 `psCloudDensity` 里的 `psCloudEnvelope` 换回单次 fBm，
     * 常量一个都没变，画面却会退回"各向同性糊斑"（正是这轮要修的现象）。
     */
    @Test
    fun `两份着色器的包络都走域扭曲与多层倍频`() {
        for (file in shaders) {
            val source = sourceOf(file)

            val warpStart = source.indexOf("vec3 psCloudWarp(")
            assertTrue("${file.name} 里找不到 psCloudWarp", warpStart >= 0)
            val warpEnd = source.indexOf("\n}", warpStart)
            val warpBody = source.substring(warpStart, warpEnd)
            assertTrue(
                "${file.name} 的 psCloudWarp 必须在三轴上各算一次 fBm（11.3 / 27.1 / 41.9 三个偏移）",
                warpBody.contains("11.3") && warpBody.contains("27.1") && warpBody.contains("41.9"),
            )
            assertTrue(
                "${file.name} 的 psCloudWarp 必须乘 2×强度（与 ValueNoise3.warpInto 同一条）",
                warpBody.contains("2.0 * PS_CLOUD_WARP_STRENGTH"),
            )

            val envelopeStart = source.indexOf("float psCloudEnvelope(")
            assertTrue("${file.name} 里找不到 psCloudEnvelope", envelopeStart >= 0)
            val envelopeEnd = source.indexOf("\n}", envelopeStart)
            val envelopeBody = source.substring(envelopeStart, envelopeEnd)
            assertTrue(
                "${file.name} 的 psCloudEnvelope 必须按层循环（PS_CLOUD_ENVELOPE_OCTAVES）",
                envelopeBody.contains("PS_CLOUD_ENVELOPE_OCTAVES") && envelopeBody.contains("psValueNoise("),
            )

            val densityStart = source.indexOf("float psCloudDensityWarped(")
            assertTrue("${file.name} 里找不到 psCloudDensityWarped", densityStart >= 0)
            val densityEnd = source.indexOf("\n}", densityStart)
            val densityBody = source.substring(densityStart, densityEnd)
            assertTrue(
                "${file.name} 的 psCloudDensityWarped 必须调 psCloudEnvelope（不能退回单次 fBm）",
                densityBody.contains("psCloudEnvelope("),
            )
            assertTrue(
                "${file.name} 的 psCloudDensityWarped 不能再用单次 fBm 当包络" +
                    "（`psFbm(direction * PS_CLOUD_ENVELOPE_SCALE, …)` 是 2026-11-21 之前的写法）",
                !densityBody.contains("psFbm(direction * PS_CLOUD_ENVELOPE_SCALE") &&
                    !densityBody.contains("psFbm2(direction * PS_CLOUD_ENVELOPE_SCALE"),
            )
        }
    }

    /**
     * 体积云的全部常量必须两份着色器与 Kotlin 逐字一致。
     *
     * 这一组比阈值更要紧：消光系数与云带高度决定"云有多厚"，昼夜因子决定"夜里的云亮不亮"。
     * 漏一个不会编译失败，只会让真机与模拟器的云换一次浓淡（用户看得见）。
     */
    @Test
    fun `两份着色器的体积云常量与 CloudField 一致`() {
        val expected =
            mapOf(
                "PS_CLOUD_VOLUME_BASE_M" to CloudField.VOLUME_BASE_ALTITUDE_M,
                "PS_CLOUD_VOLUME_TOP_M" to CloudField.VOLUME_TOP_ALTITUDE_M,
                "PS_CLOUD_VOLUME_LOBE_HALF_WIDTH_M" to CloudField.VOLUME_LOBE_HALF_WIDTH_M,
                "PS_CLOUD_VOLUME_EDGE_RAMP_M" to CloudField.VOLUME_EDGE_RAMP_M,
                "PS_CLOUD_EXTINCTION_PER_M" to CloudField.EXTINCTION_PER_M,
                "PS_CLOUD_MARCH_MAX_LENGTH_M" to CloudField.MARCH_MAX_LENGTH_M,
                "PS_CLOUD_LIGHT_STEP_M" to CloudField.LIGHT_STEP_M,
                "PS_CLOUD_MAX_STEP_ALPHA" to GpuCloudMarch.MAX_STEP_ALPHA,
                "PS_CLOUD_MIN_TRANSMITTANCE" to GpuCloudMarch.MIN_TRANSMITTANCE,
                "PS_CLOUD_BASE_BRIGHTNESS" to GpuCloudMarch.CLOUD_BASE_BRIGHTNESS,
                // 昼夜因子与云穹顶共用一条曲线，否则夜里"天黑了云还亮"。
                "PS_CLOUD_DAY_LOW" to AtmosphereSky.SUN_UP_LOW,
                "PS_CLOUD_DAY_FULL" to AtmosphereSky.SUN_UP_FULL,
            )
        for (file in shaders) {
            val constants = floatConstants(file)
            for ((glslName, kotlinValue) in expected) {
                val actual =
                    constants[glslName]
                        ?: throw AssertionError("${file.name} 缺少常量 $glslName（体积云镜像漏了）")
                assertEquals("${file.name} 的 $glslName", kotlinValue, actual, 1e-9)
            }
        }
    }

    /**
     * 云影必须是**太阳方向的光程**，不是垂直投影（2026-11-28 改动）。
     *
     * 判据（每条都能指向一行代码）：
     * 1. 两份着色器都调用 `psCloudSunTransmittance` 并传入地表点 `anchorDir * radiusM`；
     * 2. 影子强度写成 `1 − SHADOW_STRENGTH × (1 − sunT)`，即"没被挡住多少就暗多少"；
     * 3. 旧的垂直投影（`coverage * PS_CLOUD_SHADOW_COVERAGE`）必须消失 —— 它的影子
     *    与云形逐像素同形（实测同形 IoU 恒为 1.000）；
     * 4. CPU 两条路（`CloudField.shade` / `CloudLayer.compositeVolumeInto`）调用同一个
     *    `sunTransmittance`，否则换绘制方式时影子会从"背光侧"跳回"正下方"。
     */
    @Test
    fun `云影按太阳方向求透过率_不再退回垂直投影`() {
        for (file in shaders) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 的云影必须调用 psCloudSunTransmittance",
                source.contains("float sunT = psCloudSunTransmittance("),
            )
            assertTrue(
                "${file.name} 的云影必须从地表点起算（anchorDir × radiusM）",
                source.contains("vec3 shadowPoint = anchorDir * radiusM;"),
            )
            assertTrue(
                "${file.name} 的影子强度必须由透过率驱动",
                source.contains("(1.0 - shadowAmount * PS_CLOUD_SHADOW_STRENGTH * (1.0 - sunT))"),
            )
            assertTrue(
                "${file.name} 还残留垂直投影的云影（coverage × PS_CLOUD_SHADOW_COVERAGE）",
                !source.contains("coverage * PS_CLOUD_SHADOW_COVERAGE"),
            )
        }
        val cpuField = File("src/main/java/com/spacetraveler/celestial/appearance/CloudField.kt").readText()
        val cpuLayer = File("src/main/java/com/spacetraveler/surface/CloudLayer.kt").readText()
        assertTrue("CloudField.shade 必须走 sunTransmittance", cpuField.contains("sunTransmittance("))
        assertTrue("CloudLayer 必须走 sunTransmittance", cpuLayer.contains("sampler.sunTransmittance("))
    }

    /**
     * 两份着色器的步数必须等于 `GpuCloudMarch` 按路径给出的步数。
     *
     * 真机版 16 / 3、模拟器版 8 / 2；步数是"浓淡对不对得上"的直接来源，
     * 单改一边会表现为"模拟器上云偏淡、真机上偏厚"。
     */
    @Test
    fun `两份着色器的体积步数与 GpuCloudMarch 一致`() {
        val paths =
            mapOf(
                production to CloudPath.DEVICE_GPU,
                lite to CloudPath.EMULATOR,
            )
        for ((file, path) in paths) {
            val constants = intConstants(file)
            assertEquals(
                "${file.name} 的步进段数",
                GpuCloudMarch.resolvedSteps(path),
                constants["PS_CLOUD_MARCH_STEPS"],
            )
            assertEquals(
                "${file.name} 的自阴影步数",
                GpuCloudMarch.resolvedLightSteps(path),
                constants["PS_CLOUD_LIGHT_STEPS"],
            )
        }
    }

    // —— 纯函数判据 ——

    /**
     * [BUG-0156](../docs/bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) 回归锁，
     * 针对根因 A：**云密度在跨格界面上必须连续**。
     *
     * 旧实现"每格一个半径 0.60–0.95 的圆团"在同一份哈希下跨格一阶跳变 **1.0**（满 → 零），
     * 屏幕上就是被立方格裁掉的直线段。这里沿一段圆弧按 1e-7 弧度步进（最细 85 000 档里
     * 每步约 0.0085 格），要求相邻两点的密度差 < 0.05。
     *
     * 为什么步长这么小：判据是**一阶差**，步长必须远小于格子才不会被噪声自身的斜率顶穿；
     * 0.05 的上限比"最陡的连续场"（约 0.02/步）宽一倍，但比旧实现的 1.0 小二十倍，
     * 所以这条锁既能抓住回归，又不会因为调阈值而误红。
     */
    @Test
    fun `云密度在跨格界面上连续（多边形硬边回归锁）`() {
        val sampler = CloudField.Sampler(bodySeed = 987_654L)
        val radiusM = 6_371_000.0
        // 足迹 2 m：最细档（85 000）一格约 37 px，仍落在颗粒权重区间内 ⇒ 三档云团全参与。
        val footprintM = 2.0
        val coverage = 0.85
        val shellIndex = 1
        // 步长 2.5e-8 弧度：最细 85 000 档里每步约 0.002 格（远小于格子，测的是一阶差）。
        // 总跨度 5e-3 弧度会跨过 850 档的 4 个格、85 000 档的上百个格，格界面一定被扫到。
        val stepRad = 2.5e-8
        val steps = 200_000

        // 沿赤道走一段，方向用 sin/cos 保持单位长度（不能拿未归一的向量喂噪声）。
        var maxStep = 0.0
        var previous = Double.NaN
        for (index in 0..steps) {
            val angle = index * stepRad
            val density = sampler.shellDensity(
                kotlin.math.cos(angle), 0.0, kotlin.math.sin(angle),
                radiusM, footprintM, coverage, shellIndex,
            )
            if (!previous.isNaN()) maxStep = maxOf(maxStep, kotlin.math.abs(density - previous))
            previous = density
        }
        assertTrue(
            "云密度跨格一阶跳变 $maxStep 超过 0.02 —— 云团遮罩又变成『每格各算各的』了（BUG-0156）",
            maxStep < 0.02,
        )
    }

    /**
     * 着色器侧的同一条锁：`psCloudPuff` 必须**跨格求值**（调值噪声），不能再按格取哈希。
     *
     * 只锁 Kotlin 会漏掉两份 GLSL —— 用户看到的多边形主要来自 GPU 窗面那条路径。
     */
    @Test
    fun `两份着色器的云团遮罩都用跨格值噪声`() {
        for (file in shaders) {
            val source = sourceOf(file)
            val start = source.indexOf("float psCloudPuff(")
            assertTrue("${file.name} 里找不到 psCloudPuff", start >= 0)
            val bodyStart = source.indexOf('{', start)
            val bodyEnd = source.indexOf("\n}", bodyStart)
            assertTrue("${file.name} 里 psCloudPuff 没有正常闭合", bodyEnd > bodyStart)
            val body = source.substring(bodyStart, bodyEnd)
            assertTrue(
                "${file.name} 的 psCloudPuff 必须调 psValueNoise（跨格连续），" +
                    "不能再用 floor(cell) 取单格哈希（BUG-0156 根因 A）",
                body.contains("psValueNoise("),
            )
            assertTrue(
                "${file.name} 的 psCloudPuff 不应再按格取哈希（BUG-0156 根因 A；" +
                    "晶格哈希只许在 psCloudWorley 的 3×3×3 邻域里用）",
                !body.contains("psHash3(") && !body.contains("psHashU32(cell") &&
                    !body.contains("psCellHash64("),
            )
        }
    }

    /**
     * 云量必须**按纬度分区**：两份着色器的 `psCloudDensityWarped` 都要乘
     * `psCloudLatitudeGain(direction.y)`，且增益函数本体用 `sin(纬度)` 的切比雪夫多项式。
     *
     * 只锁常量锁不住这条：把 `* psCloudLatitudeGain(...)` 删掉，四个常量一个都没变，
     * 画面却退回"与纬度无关的均匀云毯"（正是用户 2026-11-26 报的现象）。
     */
    @Test
    fun `两份着色器的云量都按纬度分区`() {
        for (file in shaders) {
            val source = sourceOf(file)
            val gainStart = source.indexOf("float psCloudLatitudeGain(")
            assertTrue("${file.name} 里找不到 psCloudLatitudeGain", gainStart >= 0)
            val gainBody = source.substring(gainStart, source.indexOf("\n}", gainStart))
            assertTrue(
                "${file.name} 的 psCloudLatitudeGain 必须是 sin(纬度) 的三次多项式（切比雪夫形式）",
                gainBody.contains("- 18.0 * y2") && gainBody.contains("48.0 * y4") &&
                    gainBody.contains("- 32.0 * y4 * y2") && gainBody.contains("- 2.0 * y2"),
            )

            val densityStart = source.indexOf("float psCloudDensityWarped(")
            assertTrue("${file.name} 里找不到 psCloudDensityWarped", densityStart >= 0)
            val densityBody = source.substring(densityStart, source.indexOf("\n}", densityStart))
            assertTrue(
                "${file.name} 的 psCloudDensityWarped 必须把云量乘上纬向增益" +
                    "（`coverage * psCloudLatitudeGain(direction.y)`），否则又变成均匀云毯",
                densityBody.contains("coverage * psCloudLatitudeGain(direction.y)"),
            )
        }
    }

    /** 一格的像素宽度：`R / (scale × footprint)`，与两个输入各自成正比 / 反比。 */
    @Test
    fun `格子像素宽度按半径与足迹换算`() {
        val radiusM = 3.4e6
        val footprintM = 260.0
        val scale = 8.5
        assertEquals(
            radiusM / (scale * footprintM),
            CloudField.cellPixels(scale, radiusM, footprintM),
            1e-12,
        )
        // 足迹翻倍 ⇒ 格子像素减半（同一档在更远处更细）
        assertEquals(
            CloudField.cellPixels(scale, radiusM, footprintM) / 2.0,
            CloudField.cellPixels(scale, radiusM, footprintM * 2.0),
            1e-12,
        )
        // 非法输入一律 0（调用方据此判"不可见"，不要出现 NaN）
        assertEquals(0.0, CloudField.cellPixels(0.0, radiusM, footprintM), 0.0)
        assertEquals(0.0, CloudField.cellPixels(scale, radiusM, 0.0), 0.0)
    }

    /**
     * 频带权重必须是"越远越少"的连续量，且颗粒量化在近距离一定退场。
     *
     * 这是用户那条需求的数学表述：远处只有低频包络（点云骨架），靠近才接上细带，
     * 而细带在极近处不再画圆点（退成体积云）。
     */
    @Test
    fun `频带权重随格子变大单调变化且颗粒会在近处退场`() {
        assertEquals(0.0, CloudField.presenceWeight(1.0), 1e-9)
        assertEquals(1.0, CloudField.presenceWeight(8.0), 1e-9)
        assertTrue(
            "出现权重必须随格子变大单调不减",
            CloudField.presenceWeight(2.0) < CloudField.presenceWeight(3.0),
        )
        // 4 像素（出现权重的满值）以上颗粒满权重，56 像素以外完全退场
        assertTrue(CloudField.particleWeight(4.0) > 0.9)
        assertEquals(0.0, CloudField.particleWeight(80.0), 1e-9)
        assertTrue(
            "颗粒权重在退场区间内必须递减",
            CloudField.particleWeight(30.0) > CloudField.particleWeight(50.0),
        )
    }

    /** 云量 → 晴空阈值：云量 0 时阈值夹在 0.98（永不出云但也不除零）。 */
    @Test
    fun `晴空阈值随云量下降并封顶`() {
        assertEquals(CloudField.CLOUD_CLEAR_THRESHOLD_MAX, CloudField.clearThreshold(0.0), 1e-9)
        assertEquals(0.93, CloudField.clearThreshold(0.07), 1e-9)
        assertEquals(0.0, CloudField.clearThreshold(1.0), 1e-9)
        assertEquals(0.0, CloudField.clearThreshold(1.5), 1e-9)
    }

    /** 同一颗天体同方向必须给同一结果；换种子必须换一套云（否则"每颗行星一套云"不成立）。 */
    @Test
    fun `包络密度同种子确定换种子换图案`() {
        val first = CloudField.Sampler(bodySeed = 42L)
        val same = CloudField.Sampler(bodySeed = 42L)
        val other = CloudField.Sampler(bodySeed = 43L)
        var anyCloud = false
        var anyDifference = false
        for (index in 0 until 200) {
            val azimuth = index * (Math.PI * 2.0 / 200.0)
            val x = Math.cos(azimuth)
            val y = 0.35
            val z = Math.sin(azimuth)
            val a = first.envelopeDensity(x, y, z, coverage = 0.6)
            val b = same.envelopeDensity(x, y, z, coverage = 0.6)
            val c = other.envelopeDensity(x, y, z, coverage = 0.6)
            assertEquals("同种子同方向必须逐位相同", a, b, 0.0)
            if (a > 0.0) anyCloud = true
            if (a != c) anyDifference = true
        }
        assertTrue("包络必须有云（否则四条路径都画不出云）", anyCloud)
        assertTrue("换种子必须换图案", anyDifference)
    }

    /** 云量 0 时云场必须恒为 0：无大气的天体不该出现"隐形云"参与运算。 */
    @Test
    fun `云量为零时包络密度恒为零`() {
        val sampler = CloudField.Sampler(bodySeed = 7L)
        assertEquals(0.0, sampler.envelopeDensity(0.3, 0.9, 0.2, coverage = 0.0), 0.0)
    }

    /**
     * 云团遮罩只能**侵蚀**包络，不能把云抹掉，也不能把整片天铺白。
     *
     * 判据来源（[BUG-0136](../docs/bugs/BUG-0136-cloud-detail-flattened-by-erosion-floor.md)）：
     * - 云团遮罩原来是逐档相乘（`puff ∈ [0,1]`），半径只有 0.34–0.62 ⇒ 遮罩均值 0.19，
     *   足迹 300 m 时两档同时参与把覆盖连乘掉，窗内壳 alpha 只剩 12/255（"云太稀"）；
     * - 中间试过加"侵蚀下限 0.55"，结果细节被压平：权重 0.5 时乘子 0.775、又被中层侵蚀
     *   的 1.10 抵回去 ⇒ 密度恒等于包络（`debug 12` 比值 1.00），整窗阴天没有云缝；
     * - 现在的做法是**加大云团半径**（0.60–0.95），保住乘法语义。
     *
     * 三条断言分别锁：覆盖别被乘没、密度别铺满、**细节链必须真的压出晴空**（第三条是本记录的新锁）。
     *
     * 断言用区间而不是定值：具体观感由实拍判据（记录 §6）管。
     */
    @Test
    fun `云团遮罩保留覆盖但不会把整片天铺白`() {
        val count = 4_000
        val radiusM = 6_371_000.0
        val coverage = 0.5
        val sampler = CloudField.Sampler(bodySeed = 12_345L)
        val directions = (0 until count).map { index ->
            // 斐波那契球：均匀铺满整球
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val ringRadius = kotlin.math.sqrt(1.0 - y * y)
            val theta = index * 2.39996322972865332
            doubleArrayOf(kotlin.math.cos(theta) * ringRadius, y, kotlin.math.sin(theta) * ringRadius)
        }

        for (footprintM in doubleArrayOf(100.0, 300.0, 1_081.0)) {
            var envelopeHit = 0
            var covered = 0
            var saturated = 0
            var densitySum = 0.0
            for (direction in directions) {
                if (sampler.envelopeDensity(direction[0], direction[1], direction[2], coverage) > 0.0) {
                    envelopeHit++
                }
                val density = sampler.shellDensity(
                    direction[0], direction[1], direction[2], radiusM, footprintM, coverage, 1,
                )
                if (density > 0.10) covered++
                if (density > 0.60) saturated++
                densitySum += density
            }
            val total = count.toDouble()
            val envelopeFraction = envelopeHit / total
            val coveredFraction = covered / total
            val saturatedFraction = saturated / total
            val meanDensity = densitySum / total

            assertTrue(
                "足迹 $footprintM m：包络铺了 ${"%.1f".format(envelopeFraction * 100)}% 的天，" +
                    "但密度 > 0.1 的只有 ${"%.1f".format(coveredFraction * 100)}% —— " +
                    "云团遮罩又把覆盖乘没了（噪声阈值 ${CloudField.PUFF_NOISE_LOW}–${CloudField.PUFF_NOISE_HIGH} 是否偏窄？）",
                coveredFraction >= envelopeFraction * 0.45,
            )
            assertTrue(
                "足迹 $footprintM m：密度 > 0.6 的占比 ${"%.1f".format(saturatedFraction * 100)}% 过高 —— " +
                    "回到了『整片发白』那一档（见 BUG-0135）。" +
                    "2026-11-19 软边从 0.22 收到 0.06 后云更实，100 m 档实测 10.7%，" +
                    "所以门槛放到 15%（不是放宽标准：窗内近白占比仍由截图判据管）。",
                saturatedFraction < 0.15,
            )
            assertTrue(
                "足迹 $footprintM m：平均密度 $meanDensity 不在 0.05–0.35 —— 太稀或太满",
                meanDensity in 0.05..0.35,
            )
        }
    }

    /**
     * 细节链**必须真的把密度压下来**：任何一档云团参与时，同方向上的
     * `density / envelope` 必须能降到 0.5 以下，且中位数要明显低于 1。
     *
     * 这条锁的是 [BUG-0136](../docs/bugs/BUG-0136-cloud-detail-flattened-by-erosion-floor.md)：
     * 曾经加过"侵蚀下限 0.55"，常量锁全绿、单测全绿，但窗内 `debug 12` 的比值恒等于 1.00，
     * 细节链对画面毫无贡献（整窗阴天、没有云缝）。
     *
     * 判据口径：只在**包络有云**（envelope > 0.2）的方向上统计比值，
     * 否则"无云方向的 0/0"会把分布拉偏。
     *
     * 2026-11-19 补两档**目标视距**：145 m/px（60 km 高度舷窗）与 2311 m/px
     * （20 km 高度、窗内几乎整颗行星）。旧用例只有 100–1748 m，不含这两档，
     * 于是"单测绿、模拟器一块淡蓝板"能同时成立（BUG-0136 §7 教训 4）。
     * 补上之后，判据还多了两条：p95 ≤ 1.00（中层不许放大）、覆盖率不许被乘没。
     */
    @Test
    fun `云团遮罩必须真的压出晴空而不是把密度乘成包络`() {
        val count = 4_000
        val radiusM = 6_371_000.0
        val coverage = 0.5
        val sampler = CloudField.Sampler(bodySeed = 12_345L)
        val directions = (0 until count).map { index ->
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val ringRadius = kotlin.math.sqrt(1.0 - y * y)
            val theta = index * 2.39996322972865332
            doubleArrayOf(kotlin.math.cos(theta) * ringRadius, y, kotlin.math.sin(theta) * ringRadius)
        }

        for (footprintM in doubleArrayOf(100.0, 300.0, 145.0, 1_081.0, 2_311.0)) {
            var envelopeHit = 0
            var densityHit = 0
            val ratios =
                directions.mapNotNull { direction ->
                    val envelope = sampler.envelopeDensity(direction[0], direction[1], direction[2], coverage)
                    val density =
                        sampler.shellDensity(
                            direction[0], direction[1], direction[2], radiusM, footprintM, coverage, 0,
                        )
                    if (envelope > 0.05) envelopeHit++
                    if (density > 0.05) densityHit++
                    if (envelope <= 0.2) return@mapNotNull null
                    density / envelope
                }
            assertTrue("足迹 $footprintM m：有云方向太少，判据不成立", ratios.size > 100)
            val sorted = ratios.sorted()
            val low = sorted[(sorted.size * 0.05).toInt()]
            val middle = sorted[sorted.size / 2]
            val high = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.size - 1)]
            assertTrue(
                "足迹 $footprintM m：密度/包络 的 p05=$low 太高 —— 云团遮罩压不出晴空（见 BUG-0136）",
                low <= 0.5,
            )
            assertTrue(
                "足迹 $footprintM m：密度/包络 的中位数 $middle 不在 0.30–0.85 —— " +
                    "太低 = 又把云乘稀了，太高 = 细节被压平成整片阴天（见 BUG-0136）",
                middle in 0.30..0.85,
            )
            assertTrue(
                "足迹 $footprintM m：密度/包络 的 p95=$high > 1.00 —— 中层侵蚀又在放大，" +
                    "会把细节链的对比度原样抵回去（BUG-0136 根因 B）",
                high <= 1.0 + 1e-9,
            )
            assertTrue(
                "足迹 $footprintM m：包络覆盖 $envelopeHit 个方向，但密度 > 0.05 的只有 $densityHit 个 —— " +
                    "细节链把云乘没了（不是压出晴空，是把整层压没了）",
                densityHit >= envelopeHit * 0.6,
            )
        }
    }

    /**
     * 贴地穹顶的**天顶方向**必须等于站点法线。
     *
     * 这条是"穿进大气云不换形状"的判据：穹顶顶点在 ENU，云场在天体坐标系，
     * 换基错了时天顶会采到另一片云，贴地那一瞬天上就整体换一次图案。
     *
     * 期望值必须用**同一条**顶点足迹的面积平均（[CloudField.Sampler.proxyDensity]）：
     * 穹顶一条边 1.9–2.8°，单点采样在 290 km 的云系格子上就是花斑（BUG-0156 根因 B）。
     */
    @Test
    fun `穹顶天顶方向就是站点法线`() {
        val frame = SurfaceFrame(anchorDirection = DoubleVec3(0.3, 0.4, -0.86), bodyRadiusM = 3.4e6)
        val sampler = CloudField.Sampler(bodySeed = 11L)
        val coverage = 0.6
        val zenith = CloudLayer.coverage2D(sampler, Math.PI / 2.0, 0.0, coverage, frame)
        val expected =
            sampler.proxyDensity(
                frame.up.x,
                frame.up.y,
                frame.up.z,
                CloudLayer.DOME_VERTEX_FOOTPRINT_RAD,
                coverage,
            )
        assertEquals("天顶覆盖度必须等于站点法线上的云场面积平均值", expected, zenith.toDouble(), 1e-6)
    }

    /**
     * 穹顶足迹覆盖度必须落在 0–1，且至少有一片云（否则"面积平均"把整层乘没了）。
     *
     * 注意：贴地云穹顶自 2026-11-22 起真正的顶点色来自 `CloudDomeShading`
     * （alpha = 不透明度、RGB = 亮度），本用例锁的是它依赖的那个**足迹面积平均契约**。
     */
    @Test
    fun `穹顶足迹覆盖度有云且不越界`() {
        val sampler = CloudField.Sampler(bodySeed = 5L)
        var maxDensity = 0f
        for (meridian in 0..36) {
            val elevation = -Math.PI / 2.0 + Math.PI * (meridian / 36.0)
            for (parallel in 0..48) {
                val azimuth = Math.PI * 2.0 * (parallel / 48.0)
                val density = CloudLayer.coverage2D(sampler, elevation, azimuth, 0.6)
                assertTrue("覆盖度必须在 0–1：$density", density in 0f..1f)
                if (density > maxDensity) maxDensity = density
            }
        }
        assertTrue("云穹顶上必须有云", maxDensity > 0f)
        assertNotEquals(0f, maxDensity)
    }

    // ─── 实心云核（2026-11-21，外部观察视角下的"糊斑"） ──────────────────

    /** 纯函数曲线：近景 0、远景 1、中间单调。 */
    @Test
    fun `实心云核权重近景为零轨道满档`() {
        assertEquals("足迹不知情时必须退回近景口径", 0.0, CloudField.coreFill(Double.NaN), 0.0)
        assertEquals("0 足迹", 0.0, CloudField.coreFill(0.0), 0.0)
        assertEquals(0.0, CloudField.coreFill(CloudField.CORE_FILL_RAMP_NEAR_M), 0.0)
        assertEquals(1.0, CloudField.coreFill(CloudField.CORE_FILL_RAMP_FULL_M), 0.0)
        assertEquals("3 000 km 轨道必须满档", 1.0, CloudField.coreFill(18_482.0), 0.0)
        var previous = -1.0
        var footprint = CloudField.CORE_FILL_RAMP_NEAR_M
        while (footprint <= CloudField.CORE_FILL_RAMP_FULL_M) {
            val fill = CloudField.coreFill(footprint)
            assertTrue("足迹 $footprint m 上权重必须单调不减", fill >= previous)
            previous = fill
            footprint += 20.0
        }
    }

    /**
     * 轨道足迹上"实心云核"必须真的出现，且**云量（晴空比例）不跟着视距变**。
     *
     * 2026-11-21 的基线（3 000 km，足迹 18 482 m）：实心 2.6% / 中间 40.9% —— 糊斑。
     * 判据只锁"实心上去 + 晴空不动"，不锁具体百分比：视觉浓淡仍由截图判据管。
     */
    @Test
    fun `轨道足迹上出现实心云核且云量不变`() {
        val count = 3_000
        val radiusM = 6_371_000.0
        val coverage = 0.5
        val sampler = CloudField.Sampler(bodySeed = 12_345L)
        val directions = (0 until count).map { index ->
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val ringRadius = kotlin.math.sqrt(1.0 - y * y)
            val theta = index * 2.39996322972865332
            doubleArrayOf(kotlin.math.cos(theta) * ringRadius, y, kotlin.math.sin(theta) * ringRadius)
        }
        fun measure(footprintM: Double): Triple<Double, Double, Double> {
            var clear = 0
            var solid = 0
            for (direction in directions) {
                val density = sampler.shellDensity(
                    direction[0], direction[1], direction[2], radiusM, footprintM, coverage, 0,
                )
                if (density < 0.05) clear++
                if (density > 0.95) solid++
            }
            return Triple(clear / count.toDouble(), solid / count.toDouble(), footprintM)
        }
        val near = measure(CloudField.CORE_FILL_RAMP_NEAR_M)
        val far = measure(18_482.0)
        assertTrue(
            "近景（${near.third} m）的实心比例 ${near.second} 不该被这条规则抬起来（fill=0 必须逐位不变）",
            near.second < 0.10,
        )
        assertTrue(
            "轨道（${far.third} m）的实心比例 ${far.second} 太低 —— 云顶仍被封在 0.6 以下，就是糊斑",
            far.second > 0.15,
        )
        // 填实只是把包络 < 阈值处 ×κ 拉低、> 阈值处拉高，不扩面；所以晴空比例必须贴着
        // 2026-11-21 的基线（3 000 km 实测 56.5%）不动。留下 ±3 pp 给 puff 遮罩的量化误差。
        assertTrue(
            "轨道晴空比例 ${far.first} 偏离基线 0.565 超过 3 pp —— 云量语义被改动",
            kotlin.math.abs(far.first - 0.565) < 0.03,
        )
    }
}
