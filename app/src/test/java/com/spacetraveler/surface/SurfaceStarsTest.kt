package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceStars]（夜空星点 + 气辉）的**常量镜像锁**与**行为锁**。
 *
 * ## 为什么必须两把锁
 *
 * BUG-0137 的教训是"常量锁全绿但画面没变"（v2 的 `psSky` 常量都对，夜面仍是一块黑板）。
 * 所以这里除了"Kotlin 与两份 GLSL 的 `PS_STAR_*` / `PS_AIRGLOW_*` 逐值相同"，
 * 还必须锁住**星真的落在某些方向上**、**白昼真的没有星**、**气辉真的贴着地平线**。
 *
 * ## 档位
 *
 * JVM 单测 ⇒ `未验证` 平台观感；"窗内数得出星"由模拟器截图取证（见 BUG-0137 §11）。
 */
class SurfaceStarsTest {

    /** 着色器源目录（相对 `app/` 模块根，与 `SurfaceSkyTest` 同一约定）。 */
    private val sourceDirectory = File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    /** 真机 / 生产版着色器。 */
    private val production = File(sourceDirectory, "planetSurface.glsl")

    /** 模拟器版着色器。 */
    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** 读一份着色器源码；缺文件直接失败（宁可红，也不要静默跳过）。 */
    private fun sourceOf(file: File): String {
        assertTrue("着色器文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 抽出 `const float PS_X = <数>;` 与 `const vec3 PS_X = vec3(…);`。 */
    private fun constants(source: String): Map<String, String> {
        val pattern = Regex("""const\s+(?:float|vec3)\s+(PS_(?:STAR|AIRGLOW)_[A-Z0-9_]+)\s*=\s*([^;]+);""")
        return pattern.findAll(source).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    /** 从 `vec3(a, b, c)` 里取三个数。 */
    private fun vec3Of(literal: String): DoubleArray {
        val inner = literal.substringAfter("vec3(").substringBeforeLast(")")
        return inner.split(',').map { it.trim().toDouble() }.toDoubleArray()
    }

    /**
     * 抽出某个函数的**函数体**（从签名后的第一个 `{` 到配对的 `}`）。
     *
     * 用来断言两份着色器的星点实现逐字相同 —— 只比常量不够：偏移、锐度、星等公式
     * 任何一处单独改都会让"模拟器调好的星空到真机换一张图"。
     */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("找不到函数签名：$signature", start >= 0)
        val open = source.indexOf('{', start)
        assertTrue("函数 $signature 没有函数体", open >= 0)
        var depth = 0
        var index = open
        while (index < source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, index + 1)
                }
            }
            index++
        }
        throw AssertionError("函数 $signature 的花括号不配对")
    }

    @Test
    fun `两份着色器的星点与气辉常量与 Kotlin 逐值相同`() {
        val expectedScalars = mapOf(
            "PS_STAR_CELLS" to SurfaceStars.CELLS,
            "PS_STAR_DENSITY" to SurfaceStars.DENSITY,
            "PS_STAR_SHARPNESS" to SurfaceStars.SHARPNESS,
            "PS_STAR_GAIN" to SurfaceStars.GAIN,
            "PS_STAR_HORIZON_FADE" to SurfaceStars.HORIZON_FADE,
            "PS_STAR_MIN_MAGNITUDE" to SurfaceStars.MIN_MAGNITUDE,
            "PS_AIRGLOW_STRENGTH" to SurfaceStars.AIRGLOW_STRENGTH,
            "PS_AIRGLOW_FALLOFF" to SurfaceStars.AIRGLOW_FALLOFF,
        )
        val expectedColors = mapOf(
            "PS_STAR_TINT" to SurfaceStars.STAR_TINT,
            "PS_AIRGLOW_TINT" to SurfaceStars.AIRGLOW_TINT,
        )
        for (file in listOf(production, lite)) {
            val declared = constants(sourceOf(file))
            for ((name, value) in expectedScalars) {
                assertTrue("${file.name} 缺少常量 $name", declared.containsKey(name))
                val actual = declared.getValue(name).toDouble()
                assertTrue(
                    "${file.name} 的 $name = $actual，与 Kotlin 的 $value 不一致",
                    abs(actual - value) < 1e-9,
                )
            }
            for ((name, expected) in expectedColors) {
                assertTrue("${file.name} 缺少常量 $name", declared.containsKey(name))
                val actual = vec3Of(declared.getValue(name))
                for (channel in 0..2) {
                    assertTrue(
                        "${file.name} 的 $name[$channel] = ${actual[channel]}，与 Kotlin 的 ${expected[channel]} 不一致",
                        abs(actual[channel] - expected[channel]) < 1e-9,
                    )
                }
            }
        }
    }

    @Test
    fun `两份着色器的星点实现逐字相同`() {
        val signatures = listOf(
            "uint psStarHashU32(",
            "float psStarHash01(",
            "void psStarCellUv(",
            "float psStarField(",
            "vec3 psAirglow(",
        )
        val product = sourceOf(production)
        val simplified = sourceOf(lite)
        for (signature in signatures) {
            assertEquals(
                "两份着色器的 $signature 必须逐字相同（只改一份 = 模拟器与真机换一片星空）",
                functionBody(product, signature),
                functionBody(simplified, signature),
            )
        }
    }

    /** 确定性伪随机方向（线性同余）：测试不用 `Random`，同一次运行永远同结果。 */
    private fun pseudoRandomDirections(count: Int): List<DoubleArray> {
        var state = 0x5DEECE66DL
        val directions = ArrayList<DoubleArray>(count)
        repeat(count) {
            state = (state * 0x5DEECE66DL + 0xBL) and 0xFFFFFFFFFFFFL
            // 取 24 位尾数 → [0,1)，与 float32 的有效位同宽。
            val u = ((state ushr 8) and 0xFFFFFFL).toDouble() / 16777216.0
            state = (state * 0x5DEECE66DL + 0xBL) and 0xFFFFFFFFFFFFL
            val v = ((state ushr 8) and 0xFFFFFFL).toDouble() / 16777216.0
            // 均匀球面：z 均匀、方位角均匀。
            val z = 1.0 - 2.0 * u
            val ring = kotlin.math.sqrt((1.0 - z * z).coerceAtLeast(0.0))
            val phi = 2.0 * Math.PI * v
            directions.add(doubleArrayOf(ring * cos(phi), z, ring * sin(phi)))
        }
        return directions
    }

    /**
     * 行为锁：夜面必须真的能数出星，而且星只占极少像素。
     *
     * 用 20 万个均匀随机方向采样：星的可见核只占天空约 2×10⁻⁴，
     * 所以期望命中 ~20 个（星等压暗后），同时"星覆盖的比例"与"平均亮度"都必须极小。
     */
    @Test
    fun `夜面天区里数得出星且星只占极少像素`() {
        val directions = pseudoRandomDirections(200_000)
        var hitCount = 0
        var peak = 0.0
        var sum = 0.0
        for (direction in directions) {
            val brightness = SurfaceStars.brightnessAt(
                dirX = direction[0],
                dirY = direction[1],
                dirZ = direction[2],
                night = 1.0,
                horizonFade = 1.0,
            )
            sum += brightness
            if (brightness > 0.25) hitCount++
            if (brightness > peak) peak = brightness
        }

        assertTrue("20 万个方向里一颗星都没找到（星点网格没生效？）", hitCount >= 3)
        assertTrue("星点太多（$hitCount / 200000），不像星空像噪点", hitCount < 400)
        assertTrue("星点峰值 $peak 超过 GAIN=${SurfaceStars.GAIN}", peak <= SurfaceStars.GAIN + 1e-9)
        val mean = sum / directions.size
        assertTrue("平均亮度 $mean 太亮，星不是稀疏点光源", mean < 0.01)
    }

    @Test
    fun `白昼与地平线消光都不出星`() {
        val direction = doubleArrayOf(1.0, 0.0, 0.0)
        assertEquals(
            "night = 0 时不许有星",
            0.0,
            SurfaceStars.brightnessAt(direction[0], direction[1], direction[2], 0.0, 1.0),
            0.0,
        )
        assertEquals(
            "地平线消光为 0 时不许有星",
            0.0,
            SurfaceStars.brightnessAt(direction[0], direction[1], direction[2], 1.0, 0.0),
            0.0,
        )
    }

    @Test
    fun `同一天体方向永远给出同一颗星`() {
        // 取随机采样里的第一个亮点，再采样一次必须逐值相同（星图要能截图回归）。
        val directions = pseudoRandomDirections(200_000)
        var hit: DoubleArray? = null
        var firstBrightness = 0.0
        for (direction in directions) {
            val brightness = SurfaceStars.brightnessAt(direction[0], direction[1], direction[2], 1.0, 1.0)
            if (brightness > 0.25) {
                hit = direction
                firstBrightness = brightness
                break
            }
        }
        val direction = hit
        assertTrue("随机采样里没找到星，无法验证确定性", direction != null)
        val again = SurfaceStars.brightnessAt(direction!![0], direction[1], direction[2], 1.0, 1.0)
        assertEquals("同一方向两次采样必须同亮度", firstBrightness, again, 0.0)
    }

    @Test
    fun `气辉贴着地平线且 60 公里之上没有`() {
        val horizon = MutableLinearRgb()
        val zenith = MutableLinearRgb()
        SurfaceStars.airglowInto(upness = 0.0, density = 1.0, night = 1.0, out = horizon)
        SurfaceStars.airglowInto(upness = 1.0, density = 1.0, night = 1.0, out = zenith)
        assertTrue("地平线气辉必须可见（实测 ${horizon.green}）", horizon.green > 0.01f)
        assertEquals("天顶不该有气辉", 0.0f, zenith.green, 1e-12f)
        assertTrue(
            "气辉必须偏青绿（绿 > 蓝 > 红：实际 ${horizon.red}/${horizon.green}/${horizon.blue}）",
            horizon.green > horizon.blue && horizon.blue > horizon.red,
        )

        val space = MutableLinearRgb()
        SurfaceStars.airglowInto(
            upness = 0.0,
            density = SurfaceSky.densityAtAltitude(60_000.0),
            night = 1.0,
            out = space,
        )
        assertTrue("60 km 之上不该有气辉（实测 ${space.green}）", space.green < 1e-3f)

        val day = MutableLinearRgb()
        SurfaceStars.airglowInto(upness = 0.0, density = 1.0, night = 0.0, out = day)
        assertEquals("白昼不该有气辉", 0.0f, day.green, 1e-12f)
    }

    @Test
    fun `哈希落在 0 到 1 之间且随种子与格变化`() {
        val first = SurfaceStars.hash01(3, 7, 2, 0x1B873593L)
        assertTrue("哈希必须落在 [0,1)：$first", first >= 0.0 && first < 1.0)
        val otherSeed = SurfaceStars.hash01(3, 7, 2, 0x9E3779B9L)
        assertTrue("换种子必须换值", abs(first - otherSeed) > 1e-9)
        val otherCell = SurfaceStars.hash01(4, 7, 2, 0x1B873593L)
        assertTrue("换格必须换值", abs(first - otherCell) > 1e-9)
    }
}
