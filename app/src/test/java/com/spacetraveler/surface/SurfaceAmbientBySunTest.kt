package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「环境光随太阳仰角衰减」的**纯函数锁**（2026-11-24）。
 *
 * ## 锁的是什么
 *
 * 1. 两端的值：满昼必须等于原来的常量（白天画面一格不变），夜面必须落到地板值；
 * 2. 单调性：太阳越高天光越强，中间不许出现反向段（反向 = 晨昏线上出现一道亮环）；
 * 3. **背阴坡不是夜面**：昼夜判据读天顶，不读坡面法线 —— 用 `normal` 判的话，
 *    正午的陡坡会被判成夜里，整片山影发黑（这是本项目最像 bug 的观感缺陷形态）；
 * 4. 无主星天体（深空）不能被砍一半：没有太阳就没有昼夜可分；
 * 5. GLSL 常量镜像：`terrainChunk.glsl` 的值必须与 Kotlin 侧同值（着色器读不到
 *    Kotlin 常量，只能靠这条测试拦住漂移；同 [AtmosphereSkyTest] 的做法）。
 */
class SurfaceAmbientBySunTest {

    /** 着色器源文件（相对 `app/` 模块根，与 `TerrainChunkDetailFrameTest` 同一约定）。 */
    private val shaderFile = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    @Test
    fun `满昼必须等于原常量_白天画面不变`() {
        assertEquals(
            SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE,
            SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = 1.0),
            1e-6f,
        )
        assertEquals(
            SurfaceColorizer.AMBIENT_AIRLESS,
            SurfaceColorizer.ambientOf(hasAtmosphere = false, sunUp = 1.0),
            1e-6f,
        )
        // 太阳只是略高于满值门槛（+12.7°）就必须已经到底
        assertEquals(
            SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE,
            SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = SurfaceColorizer.AMBIENT_SUN_FULL),
            1e-6f,
        )
    }

    @Test
    fun `夜面必须落到地板值_且低于白昼`() {
        val nightWithAir = SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = -1.0)
        val nightAirless = SurfaceColorizer.ambientOf(hasAtmosphere = false, sunUp = -1.0)
        assertEquals(SurfaceColorizer.AMBIENT_NIGHT_WITH_ATMOSPHERE, nightWithAir, 1e-6f)
        assertEquals(SurfaceColorizer.AMBIENT_NIGHT_AIRLESS, nightAirless, 1e-6f)
        // 夜面地板必须是白天的 1/3 以下，否则"夜面地面和正午一样亮"的缺陷会静默回来
        assertTrue(
            "夜面环境光 ${nightWithAir} 相对白天 ${SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE} 不够暗",
            nightWithAir <= SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE / 3f,
        )
        // 无大气天体的夜空比有大气更黑，地面也必须更暗
        assertTrue("无大气夜面应更暗（星光 vs 气辉）", nightAirless < nightWithAir)
    }

    @Test
    fun `环境光随太阳仰角单调不减`() {
        val samples = (-20..20).map { SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = it / 20.0) }
        for (index in 1 until samples.size) {
            assertTrue(
                "第 $index 个采样点比前一个更暗（$samples）—— 太阳升高天光不能变弱",
                samples[index] >= samples[index - 1] - 1e-6f,
            )
        }
        // 两端之外必须完全夹住（不是继续线性延伸）
        assertEquals(samples.first(), SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = -5.0), 1e-6f)
        assertEquals(samples.last(), SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = 5.0), 1e-6f)
    }

    @Test
    fun `地平线处取两端的中点`() {
        val horizon = SurfaceColorizer.ambientOf(hasAtmosphere = true, sunUp = 0.0)
        val expected =
            (SurfaceColorizer.AMBIENT_NIGHT_WITH_ATMOSPHERE + SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE) / 2f
        assertEquals("smoothstep 在 0.5 处必须正好是 0.5", expected, horizon, 1e-6f)
    }

    @Test
    fun `背阴坡在正午仍是白天_昼夜判据读天顶不读坡面法线`() {
        // 太阳在天顶、坡面法线与太阳垂直（Lambert = 0）。如果实现拿 `normal` 当"天顶"，
        // 这里算出的 sunUp 会是 0（甚至负），环境光掉到中点 / 夜里。
        val biome = LinearRgb(0.5f, 0.5f, 0.5f)
        val shaded =
            SurfaceColorizer.shade(
                biome = biome,
                normal = DoubleVec3(1.0, 0.0, 0.0),
                sunDirection = DoubleVec3(0.0, 1.0, 0.0),
                distanceM = 0.0,
                viewDistanceM = 0.0,
                hasAtmosphere = true,
                upDirection = DoubleVec3(0.0, 1.0, 0.0),
            )
        val expected = 0.5f * SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE
        assertEquals("背阴坡必须仍按满昼天光着色", expected, shaded.red, 1e-4f)
    }

    @Test
    fun `无主星天体按满昼处理_不能被砍一半`() {
        val biome = LinearRgb(0.5f, 0.5f, 0.5f)
        val shaded =
            SurfaceColorizer.shade(
                biome = biome,
                normal = DoubleVec3(0.0, 1.0, 0.0),
                sunDirection = DoubleVec3.ZERO,
                distanceM = 0.0,
                viewDistanceM = 0.0,
                hasAtmosphere = false,
            )
        assertEquals(0.5f * SurfaceColorizer.AMBIENT_AIRLESS, shaded.red, 1e-4f)
    }

    @Test
    fun `glsl里的环境光常量必须与Kotlin侧同值`() {
        assertTrue("找不到着色器源文件：${shaderFile.absolutePath}", shaderFile.isFile)
        val source = shaderFile.readText()
        assertEquals(SurfaceColorizer.AMBIENT_WITH_ATMOSPHERE.toDouble(), parseFloat(source, "TC_AMBIENT_WITH_ATMOSPHERE"), 1e-4)
        assertEquals(SurfaceColorizer.AMBIENT_AIRLESS.toDouble(), parseFloat(source, "TC_AMBIENT_AIRLESS"), 1e-4)
        assertEquals(
            SurfaceColorizer.AMBIENT_NIGHT_WITH_ATMOSPHERE.toDouble(),
            parseFloat(source, "TC_AMBIENT_NIGHT_WITH_ATMOSPHERE"),
            1e-4,
        )
        assertEquals(
            SurfaceColorizer.AMBIENT_NIGHT_AIRLESS.toDouble(),
            parseFloat(source, "TC_AMBIENT_NIGHT_AIRLESS"),
            1e-4,
        )
        assertEquals(SurfaceColorizer.AMBIENT_SUN_LOW, parseFloat(source, "TC_AMBIENT_SUN_LOW"), 1e-4)
        assertEquals(SurfaceColorizer.AMBIENT_SUN_FULL, parseFloat(source, "TC_AMBIENT_SUN_FULL"), 1e-4)
        // 曲线本身也要锁：两端夹住 + 用同一对门槛（换门槛而不同步 Kotlin 会静默漂移）
        assertTrue(
            "着色器里必须用 TC_AMBIENT_SUN_LOW / FULL 做 smoothstep 门槛",
            source.contains("smoothstep(TC_AMBIENT_SUN_LOW, TC_AMBIENT_SUN_FULL"),
        )
        assertTrue("着色器里必须有 tcAmbientAt 函数", source.contains("float tcAmbientAt("))
    }

    /** 从着色器源里解析形如 `const float NAME = -0.18;` 的值。 */
    private fun parseFloat(source: String, name: String): Double {
        val match =
            Regex("""const\s+float\s+$name\s*=\s*(-?[\d.]+)""").find(source)
                ?: error("着色器里找不到常量 $name")
        return match.groupValues[1].toDouble()
    }
}
