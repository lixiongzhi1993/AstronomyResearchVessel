package com.spacetraveler.surface

import com.spacetraveler.atmosphere.DeepAtmosphereProfile
import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 气巨配方的**常量一致性**：Kotlin（CPU 光栅）与两份 GLSL（真机 / 模拟器）必须同值。
 *
 * ## 为什么需要这条测试
 *
 * 配色与尺度有两份实现（CPU 光栅 + 着色器），它们是**手写镜像**。只靠"改一处记得改三处"
 * 的注释约束不住：`GasGiantSeaSkin` 的类注释长期写着"有 `GasGiantSeaSkinParityTest` 核对
 * 常量表"，而实际上那条测试并不存在（2026-11-30 发现）。一旦漂移，同一位置在
 * "贴地走 CPU、稍高走 GPU"时会出现**换色 / 换尺度**，而且很难从画面上判断是谁错了。
 *
 * 这里只核对**数值**，不核对公式形态（公式由两侧各自的单元测试锁）。新增可调参数时，
 * 在 [PAIRS] 里加一行即可。
 */
class GasGiantSeaSkinParityTest {

    private val sourceDirectory =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    private val production = File(sourceDirectory, "planetSurface.glsl")

    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** Kotlin 常量 → GLSL 常量名（数值必须相等）。 */
    private val floatPairs: List<Triple<String, Double, String>> =
        listOf(
            Triple("SEA_FOG_DISTANCE_M", GasGiantSeaSkin.SEA_FOG_DISTANCE_M, "PS_GAS_SEA_FOG_M"),
            Triple(
                "SEA_FOG_NEAR_GAIN",
                GasGiantDescent.SEA_FOG_NEAR_GAIN,
                "PS_GAS_SEA_FOG_NEAR_GAIN",
            ),
            Triple("SEA_FOG_MAX", GasGiantSeaSkin.SEA_FOG_MAX, "PS_GAS_SEA_FOG_MAX"),
            Triple("RIPPLE_COARSEST_M", GasGiantSeaSkin.RIPPLE_COARSEST_M, "PS_GAS_RIPPLE_COARSEST_M"),
            Triple("RIPPLE_FINEST_M", GasGiantSeaSkin.RIPPLE_FINEST_M, "PS_GAS_RIPPLE_FINEST_M"),
            Triple("RIPPLE_OCTAVE_RATIO", GasGiantSeaSkin.RIPPLE_OCTAVE_RATIO, "PS_GAS_RIPPLE_RATIO"),
            Triple("RIPPLE_OCTAVE_TURN_RAD", GasGiantSeaSkin.RIPPLE_OCTAVE_TURN_RAD, "PS_GAS_RIPPLE_TURN_RAD"),
            Triple("RIPPLE_PIXEL_RAD", GasGiantSeaSkin.RIPPLE_PIXEL_RAD, "PS_GAS_RIPPLE_PIXEL_RAD"),
            Triple("RIPPLE_LOD_MIN_PX", GasGiantSeaSkin.RIPPLE_LOD_MIN_PX, "PS_GAS_RIPPLE_LOD_MIN_PX"),
            Triple("RIPPLE_LOD_FULL_PX", GasGiantSeaSkin.RIPPLE_LOD_FULL_PX, "PS_GAS_RIPPLE_LOD_FULL_PX"),
            Triple("RIPPLE_LOD_COARSE_PX", GasGiantSeaSkin.RIPPLE_LOD_COARSE_PX, "PS_GAS_RIPPLE_LOD_COARSE_PX"),
            Triple(
                "RIPPLE_LOD_COARSE_SPAN_PX",
                GasGiantSeaSkin.RIPPLE_LOD_COARSE_SPAN_PX,
                "PS_GAS_RIPPLE_LOD_COARSE_SPAN_PX",
            ),
            Triple("RIPPLE_OCTAVE_MAIN", GasGiantSeaSkin.RIPPLE_OCTAVE_MAIN, "PS_GAS_RIPPLE_OCTAVE_MAIN"),
            Triple("RIPPLE_OCTAVE_FINE", GasGiantSeaSkin.RIPPLE_OCTAVE_FINE, "PS_GAS_RIPPLE_OCTAVE_FINE"),
            Triple("RIPPLE_TROUGH_SHARE", GasGiantSeaSkin.RIPPLE_TROUGH_SHARE, "PS_GAS_RIPPLE_TROUGH"),
            Triple("RIPPLE_SLOPE_STEP", GasGiantSeaSkin.RIPPLE_SLOPE_STEP, "PS_GAS_RIPPLE_SLOPE_STEP"),
            Triple("RIPPLE_SLOPE_SCALE", GasGiantSeaSkin.RIPPLE_SLOPE_SCALE, "PS_GAS_RIPPLE_SLOPE_SCALE"),
            Triple("SHEEN_BASE", GasGiantSeaSkin.SHEEN_BASE, "PS_GAS_SHEEN_BASE"),
            Triple("SHEEN_RANGE", GasGiantSeaSkin.SHEEN_RANGE, "PS_GAS_SHEEN_RANGE"),
            Triple(
                "BLOB_REFERENCE_ALTITUDE_M",
                GasGiantSeaSkin.BLOB_REFERENCE_ALTITUDE_M,
                "PS_GAS_BLOB_REF_ALT_M",
            ),
            Triple("BLOB_CELL_NEAR_M", GasGiantSeaSkin.BLOB_CELL_NEAR_M, "PS_GAS_BLOB_CELL_NEAR_M"),
            Triple("BLOB_RADIUS_MIN_SHARE", GasGiantSeaSkin.BLOB_RADIUS_MIN_SHARE, "PS_GAS_BLOB_RADIUS_MIN"),
            Triple("BLOB_RADIUS_MAX_SHARE", GasGiantSeaSkin.BLOB_RADIUS_MAX_SHARE, "PS_GAS_BLOB_RADIUS_MAX"),
            Triple("CLOUD_OPACITY", GasGiantSeaSkin.CLOUD_OPACITY, "PS_GAS_CLOUD_OPACITY"),
            Triple("BLOB_VISIBILITY_SHARE", GasGiantSeaSkin.BLOB_VISIBILITY_SHARE, "PS_GAS_BLOB_VIS_SHARE"),
            Triple("SHADE_BASE", GasGiantSeaSkin.SHADE_BASE, "PS_GAS_SHADE_BASE"),
            Triple("SHADE_RANGE", GasGiantSeaSkin.SHADE_RANGE, "PS_GAS_SHADE_RANGE"),
            Triple("BLOB_UNDERSIDE_SHADE", GasGiantSeaSkin.BLOB_UNDERSIDE_SHADE, "PS_GAS_SHADE_UNDERSIDE"),
            Triple("SHADE_FLOOR", GasGiantSeaSkin.SHADE_FLOOR, "PS_GAS_SHADE_FLOOR"),
            Triple("SKY_NOISE_CELLS", GasGiantSeaSkin.SKY_NOISE_CELLS, "PS_GAS_SKY_CELLS"),
            Triple("SKY_LEVEL_BASE", GasGiantSeaSkin.SKY_LEVEL_BASE, "PS_GAS_SKY_LEVEL_BASE"),
            Triple("SKY_LEVEL_RANGE", GasGiantSeaSkin.SKY_LEVEL_RANGE, "PS_GAS_SKY_LEVEL_RANGE"),
            Triple("BLOB_LIT_BASE", GasGiantSeaSkin.BLOB_LIT_BASE, "PS_GAS_BLOB_LIT_BASE"),
            Triple("BLOB_LIT_RANGE", GasGiantSeaSkin.BLOB_LIT_RANGE, "PS_GAS_BLOB_LIT_RANGE"),
            Triple("SEA_BLOB_SHARE", GasGiantSeaSkin.SEA_BLOB_SHARE, "PS_GAS_SEA_BLOB_SHARE"),
            Triple("SEA_BLOB_LIT_LEVEL", GasGiantSeaSkin.SEA_BLOB_LIT_LEVEL, "PS_GAS_SEA_BLOB_LIT"),
            // 下降剖面（P2-B10）：云顶 / 标高 / 厚度 / 压暗 / 蓝衰减 / 云白
            Triple(
                "GAS_GIANT_ONE_BAR_ALTITUDE_M",
                DeepAtmosphereProfile.GAS_GIANT_ONE_BAR_ALTITUDE_M,
                "PS_GAS_DECK_TOP_M",
            ),
            // GLSL 里把 85 km / ln10 = 36 913.4 m 四舍五入到 36 900 m（差 13 m，可忽略）
            Triple("DESCENT_SCALE_HEIGHT_M", 36_900.0, "PS_GAS_DESCENT_SCALE_HEIGHT_M"),
            Triple("DECK_THICKNESS_SCALE", GasGiantDescent.DECK_THICKNESS_SCALE, "PS_GAS_DECK_THICKNESS_SCALE"),
            Triple("DEPTH_DROP", GasGiantDescent.DEPTH_DROP, "PS_GAS_DESCENT_DEPTH_DROP"),
            Triple("BLUE_DROP", GasGiantDescent.BLUE_DROP, "PS_GAS_DESCENT_BLUE_DROP"),
            Triple("WHITEOUT_R", GasGiantDescent.WHITEOUT_COLOR.r, "PS_GAS_WHITEOUT_R"),
            Triple("WHITEOUT_G", GasGiantDescent.WHITEOUT_COLOR.g, "PS_GAS_WHITEOUT_G"),
            Triple("WHITEOUT_B", GasGiantDescent.WHITEOUT_COLOR.b, "PS_GAS_WHITEOUT_B"),
        )

    @Test
    fun `两份着色器的气巨常量与 Kotlin 同值`() {
        for (file in listOf(production, lite)) {
            assertTrue("找不到着色器源文件：${file.absolutePath}", file.isFile)
            val text = file.readText()
            for ((kotlinName, value, glslName) in floatPairs) {
                // 允许 0.6457718 这类被截短的书写，但差距必须小于 1e-4
                val pattern = Regex("""const\s+float\s+$glslName\s*=\s*([-0-9.eE+]+)\s*;""")
                val match = pattern.find(text)
                assertTrue("${file.name} 里没有常量 $glslName（对应 Kotlin $kotlinName）", match != null)
                val glslValue = match!!.groupValues[1].toDouble()
                assertTrue(
                    "${file.name}: $glslName = $glslValue 与 Kotlin $kotlinName = $value 不一致",
                    abs(glslValue - value) < 1e-4,
                )
            }
            // 整数常量：抖动步长（换了它云团位置就会与 CPU 的格子错位）
            val stride = Regex("""const\s+int\s+PS_GAS_SALT_STRIDE\s*=\s*(\d+)\s*;""").find(text)
            assertTrue("${file.name} 里没有常量 PS_GAS_SALT_STRIDE", stride != null)
            assertTrue(
                "${file.name}: PS_GAS_SALT_STRIDE 与 Kotlin SALT_STRIDE 不一致",
                stride!!.groupValues[1].toInt() == GasGiantSeaSkin.SALT_STRIDE,
            )
        }
    }
}
