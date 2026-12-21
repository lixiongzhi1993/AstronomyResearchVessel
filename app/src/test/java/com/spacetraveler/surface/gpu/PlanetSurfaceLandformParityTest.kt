package com.spacetraveler.surface.gpu

import com.spacetraveler.celestial.terrain.TerrainLandformField
import com.spacetraveler.surface.Landforms
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地貌公式的**同源锁**（P2-B5b，Gap #19 的收尾）：`planetSurface*.glsl` 里的地貌块
 * 与 `celestial/terrain/TerrainLandform.kt` 实现的是同一套公式。
 *
 * ## 为什么必须锁
 *
 * 地貌是"**看得见 = 撞得到**"（`landing-and-terrain.md` §5.5）：坑心的晶格、坑深、
 * 谷宽、锥高、沙脊相位，任何一项在两侧不同，落地时就会是"画面是平地、脚下有坑"
 * （BUG-0149 同形态），而这类偏差**编译不报错、远处也看不出来**。
 *
 * 锁分三层，缺一层就会被绕过：
 *
 * | 层 | 锁什么 | 破了会怎样 |
 * | --- | --- | --- |
 * | 文本 | 两份着色器的 `[LANDFORM-BLOCK-*]` 之间逐字相同 | 改一处漏一处 ⇒ 模拟器与真机画不同地形 |
 * | 常量 | GLSL 的 `PS_LF_*` 文本里含 Kotlin 侧常量的**字符串形式** | 只改一侧数值 ⇒ 坑深 / 谷宽静默漂移 |
 * | 端口 | Kotlin 的 `PARAMETER_LANDFORM_*` 指向 `.usda` 的 `Default_43..47` | 端口错位 ⇒ 地貌写进别的形参 |
 *
 * ## 读文件的方式
 *
 * Gradle 单测的工作目录是 `app/` 模块根，着色器与 Kotlin 适配层都在兄弟路径下，
 * 所以路径以 `../` 开头（与 `PlanetSurfaceShaderParityTest` 同一约定）。
 * 文件缺失直接判失败：宁可构建红，也不要悄悄跳过。
 */
class PlanetSurfaceLandformParityTest {

    /** 着色器源目录（相对 `app/` 模块根）。 */
    private val sourceDirectory = File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    /** 真机 / 生产版（64 位种子）。 */
    private val production = File(sourceDirectory, "planetSurface.glsl")

    /** 模拟器版（32 位内核 + 同一套地貌公式）。 */
    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** 适配层源码（端口名字面量的唯一出处）。 */
    private val shaderSurfaceSource = File(
        "../app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt",
    )

    /** 读源码；文件不存在直接失败。 */
    private fun sourceOf(file: File): String {
        assertTrue("文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 抽出 `[LANDFORM-BLOCK-BEGIN]` 到 `[LANDFORM-BLOCK-END]` 之间的一段（不含两个标记本身）。 */
    private fun landformBlockOf(file: File): String {
        val source = sourceOf(file)
        val begin = source.indexOf("[LANDFORM-BLOCK-BEGIN]")
        val end = source.indexOf("[LANDFORM-BLOCK-END]")
        assertTrue("${file.name} 缺少地貌块的 BEGIN 标记", begin >= 0)
        assertTrue("${file.name} 缺少地貌块的 END 标记", end > begin)
        return source.substring(begin, end)
    }

    /**
     * 两份着色器的地貌块必须**逐字相同**。
     *
     * 不允许"语义等价"：`psLf*` 这套 64 位模拟只要有一个运算符优先级或移位量不同，
     * 坑心就会落到相邻晶格 —— 肉眼看不出，落地才炸。
     */
    @Test
    fun `两份着色器的地貌块逐字相同`() {
        assertEquals(
            "地貌块在真机版与模拟器版之间必须逐字相同（改一处必须改两处）",
            landformBlockOf(production),
            landformBlockOf(lite),
        )
    }

    /**
     * 地貌块必须**自足**：不调用文件头那套 `ps*` 的 64 位整数函数。
     *
     * 模拟器版（Lite）为能编译只做 32 位哈希、没有 `uvec2` 那套；地貌块一旦回退去用
     * 文件头的函数，Lite 直接编译失败（模拟器上就完全没有画面可看）。
     */
    @Test
    fun `地貌块只用自己那套 psLf 前缀`() {
        val block = landformBlockOf(production)
        val foreign = Regex("""\b(psMixCell|psHash3|psShr64|psMul32|psSe64|psValueNoise|psFbm)\s*\(""")
        val hits = foreign.findAll(block).map { it.value.trim() }.toList()
        assertTrue("地貌块里出现了文件头才有的函数：$hits", hits.isEmpty())
        assertTrue("地貌块必须自己实现 64 位混洗", block.contains("uvec2 psLfMixCell("))
        assertTrue("地貌块必须自己实现值噪声", block.contains("float psLfValueNoise("))
    }

    /**
     * 全部地貌常量必须与 Kotlin 侧**同一个数值**。
     *
     * 比较方式是"从 GLSL 文本里解析出数值，再与 Kotlin 编译期常量比较"：
     * Kotlin 侧是 `const val`，GLSL 侧只有源文本。只改一侧会立刻在这里红。
     * 不用字符串比较：`0.70` 与 Kotlin 的 `0.7` 是同一个数，字符串却不同。
     */
    @Test
    fun `地貌常量与 CPU 侧逐项相同`() {
        val expected = mapOf(
            "PS_LF_MAX_TOTAL_UNIT" to TerrainLandformField.MAX_TOTAL_UNIT,
            "PS_LF_JITTER_MIN" to TerrainLandformField.JITTER_MIN,
            "PS_LF_JITTER_SPAN" to TerrainLandformField.JITTER_SPAN,
            "PS_LF_CRATER_RADIUS_MIN" to TerrainLandformField.CRATER_RADIUS_MIN,
            "PS_LF_CRATER_RADIUS_SPAN" to TerrainLandformField.CRATER_RADIUS_SPAN,
            "PS_LF_CRATER_BOWL_EDGE" to TerrainLandformField.CRATER_BOWL_EDGE,
            "PS_LF_CRATER_RIM_SHARE" to TerrainLandformField.CRATER_RIM_SHARE,
            "PS_LF_DEPTH_MIN_SHARE" to TerrainLandformField.DEPTH_MIN_SHARE,
            "PS_LF_DEPTH_SPAN_SHARE" to TerrainLandformField.DEPTH_SPAN_SHARE,
            "PS_LF_CANYON_OCTAVES" to TerrainLandformField.CANYON_OCTAVES.toDouble(),
            "PS_LF_CANYON_LEVEL" to TerrainLandformField.CANYON_LEVEL,
            "PS_LF_CANYON_WIDTH" to TerrainLandformField.CANYON_WIDTH,
            "PS_LF_CANYON_OFFSET_X" to TerrainLandformField.CANYON_OFFSET_X,
            "PS_LF_CANYON_OFFSET_Y" to TerrainLandformField.CANYON_OFFSET_Y,
            "PS_LF_CANYON_OFFSET_Z" to TerrainLandformField.CANYON_OFFSET_Z,
            "PS_LF_CANYON_DEPTH_OFFSET_X" to TerrainLandformField.CANYON_DEPTH_OFFSET_X,
            "PS_LF_CANYON_DEPTH_OFFSET_Y" to TerrainLandformField.CANYON_DEPTH_OFFSET_Y,
            "PS_LF_CANYON_DEPTH_OFFSET_Z" to TerrainLandformField.CANYON_DEPTH_OFFSET_Z,
            "PS_LF_VOLCANO_DENSITY" to TerrainLandformField.VOLCANO_DENSITY,
            "PS_LF_VOLCANO_RADIUS_MIN" to TerrainLandformField.VOLCANO_RADIUS_MIN,
            "PS_LF_VOLCANO_RADIUS_SPAN" to TerrainLandformField.VOLCANO_RADIUS_SPAN,
            "PS_LF_VOLCANO_SUMMIT_SHARE" to TerrainLandformField.VOLCANO_SUMMIT_SHARE,
            "PS_LF_VOLCANO_SUMMIT_DEPTH_SHARE" to TerrainLandformField.VOLCANO_SUMMIT_DEPTH_SHARE,
            "PS_LF_DUNE_MASK_SCALE_RATIO" to TerrainLandformField.DUNE_MASK_SCALE_RATIO,
            "PS_LF_DUNE_MASK_LOW" to TerrainLandformField.DUNE_MASK_LOW,
            "PS_LF_DUNE_MASK_HIGH" to TerrainLandformField.DUNE_MASK_HIGH,
            "PS_LF_DUNE_WIGGLE_SCALE_RATIO" to TerrainLandformField.DUNE_WIGGLE_SCALE_RATIO,
            "PS_LF_DUNE_WIGGLE_STRENGTH" to TerrainLandformField.DUNE_WIGGLE_STRENGTH,
            "PS_LF_DUNE_LEE_SHARE" to TerrainLandformField.DUNE_LEE_SHARE,
            "PS_LF_DUNE_MASK_OFFSET_X" to TerrainLandformField.DUNE_MASK_OFFSET_X,
            "PS_LF_DUNE_MASK_OFFSET_Y" to TerrainLandformField.DUNE_MASK_OFFSET_Y,
            "PS_LF_DUNE_MASK_OFFSET_Z" to TerrainLandformField.DUNE_MASK_OFFSET_Z,
            "PS_LF_DUNE_WIGGLE_OFFSET_X" to TerrainLandformField.DUNE_WIGGLE_OFFSET_X,
            "PS_LF_DUNE_WIGGLE_OFFSET_Y" to TerrainLandformField.DUNE_WIGGLE_OFFSET_Y,
            "PS_LF_DUNE_WIGGLE_OFFSET_Z" to TerrainLandformField.DUNE_WIGGLE_OFFSET_Z,
        )
        for (file in listOf(production, lite)) {
            val block = landformBlockOf(file)
            for ((name, value) in expected) {
                val match = Regex(
                    """const\s+(?:float|int)\s+$name\s*=\s*([-0-9.]+)\s*;""",
                ).find(block)
                assertTrue("${file.name} 缺少常量 $name", match != null)
                val actual = match!!.groupValues[1].toDouble()
                assertEquals(
                    "${file.name}: $name 必须等于 CPU 侧的 $value（只改一侧会让坑深 / 谷宽漂移）",
                    value,
                    actual,
                    0.0,
                )
            }
        }
    }

    /**
     * 盐与噪声种子必须与 CPU 侧逐位相同。
     *
     * 盐决定坑心落在哪一格（`mix(cell, salt)`），种子决定峡谷线与沙丘海的位置。
     * 这里比的是**十六进制字符串**：Kotlin 的 `0x43524C47L` 与 GLSL 的 `0x43524C47u`
     * 必须是同一个数，写成十进制或大小写混用都会在这里红。
     */
    @Test
    fun `地貌盐与噪声种子与 CPU 侧逐位相同`() {
        val block = landformBlockOf(production)
        val salts = mapOf(
            "PS_LF_SALT_CRATER_LARGE" to Landforms.CRATER_SALT_LARGE,
            "PS_LF_SALT_CRATER_SMALL" to Landforms.CRATER_SALT_SMALL,
        )
        for ((name, value) in salts) {
            val hex = (value and 0xFFFF_FFFFL).toString(16).uppercase().padStart(8, '0')
            assertTrue(
                "$name 必须写成 0x${hex}u（与 CPU 的 0x${value.toString(16).uppercase()} 同值）",
                block.contains("$name = uvec2(0u, 0x${hex}u);"),
            )
        }
        // 火山的盐在 CPU 侧是 `VOLCANO_SALT`（`recipe.salt xor VOLCANO_SALT`）
        assertTrue(
            "火山的盐必须与 CPU 的 VOLCANO_SALT 同值",
            block.contains("PS_LF_SALT_VOLCANO = uvec2(0u, 0x564F4C43u);"),
        )
    }

    /**
     * 五槽的**调用顺序**必须与 `LandformSlot` 的顺序一致：大坑 → 中坑 → 峡谷 → 火山 → 沙丘。
     *
     * 顺序不是"随便排"：它决定 `.usda` 的 `Default_43..47` 与 Kotlin 的
     * `PARAMETER_LANDFORM_*` 谁对谁。这里用"在 `psLfUnit` 里的出现次序"锁住它。
     */
    @Test
    fun `五槽顺序与端口顺序一致`() {
        val block = landformBlockOf(production)
        val unitStart = block.indexOf("float psLfUnit(")
        assertTrue("地貌块里必须有 psLfUnit", unitStart >= 0)
        val body = block.substring(unitStart)
        // `psLfUnit` 里这五行的第 4 个实参就是槽位名：`offset += psLfCrater(direction, footprintM, bodyRadiusM, craterLarge, …)`
        val order = Regex(
            """offset\s*\+=\s*psLf(?:Crater|Canyon|Volcano|Dune)\(\s*direction\s*,\s*footprintM\s*,\s*bodyRadiusM\s*,\s*(\w+)""",
        ).findAll(body).map { it.groupValues[1] }.toList()
        assertEquals(
            "五槽必须按 大坑 → 中坑 → 峡谷 → 火山 → 沙丘 的顺序求值（端口顺序依赖它）",
            listOf("craterLarge", "craterSmall", "canyon", "volcano", "dune"),
            order,
        )
    }

    /**
     * 端口的字面量必须与 `.usda` 的 `Default_43..47` 对齐，且输出顺延到 `Default_48`。
     *
     * Kotlin 侧写的是 `CustomFunction_Default_N`；`.usda` 里的名字是 `inputs:Default_N`。
     * 写错一位不会报错，只会把"坑的强度"写进"峡谷的特征尺度"。
     */
    @Test
    fun `地貌端口字面量与 usda 对齐`() {
        val source = sourceOf(shaderSurfaceSource)
        val expected = listOf(
            "PARAMETER_LANDFORM_CRATER_LARGE" to 43,
            "PARAMETER_LANDFORM_CRATER_SMALL" to 44,
            "PARAMETER_LANDFORM_CANYON" to 45,
            "PARAMETER_LANDFORM_VOLCANO" to 46,
            "PARAMETER_LANDFORM_DUNE" to 47,
        )
        for ((constant, index) in expected) {
            assertTrue(
                "$constant 必须指向 CustomFunction_Default_$index",
                Regex("""const\s+val\s+$constant\s*=\s*"CustomFunction_Default_$index"""").containsMatchIn(source),
            )
        }
        // V1 起 48 / 49 / 50 是云带 / 天空光学端口；地貌槽必须止于 47，否则与它们抢号。
        val landformAssignments =
            Regex("""const\s+val\s+(PARAMETER_LANDFORM_[A-Z0-9_]+)\s*=\s*"CustomFunction_Default_([0-9]+)"""")
                .findAll(source)
                .map { it.groupValues[1] to it.groupValues[2].toInt() }
                .toList()
        assertEquals("地貌槽常量个数（大坑 / 中坑 / 峡谷 / 火山 / 沙丘）", 5, landformAssignments.size)
        for ((constant, index) in landformAssignments) {
            assertTrue(
                "$constant 的端口 $index 越界：地貌槽只能是 43..47（48 起属于 V1 云带 / 臭氧）",
                index in 43..47,
            )
        }
    }
}
