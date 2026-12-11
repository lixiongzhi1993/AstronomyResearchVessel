package com.spacetraveler.surface.gpu

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地形块片元着色器**端口映射**的一致性锁（切片 F2 的"参数进得去"那一半）。
 *
 * ## 为什么必须锁
 *
 * `Custom Function` 的端口按 `NodeGraph` 里的**声明顺序**映射到 GLSL 形参（KB 06 §4.0.4 第 2 条）。
 * 顺序写错一位、类型写成 `float` 而不是 `float3`、或者往 GLSL 里插了一个参数却没同步 `.usda`：
 * 这三件事**都不会报错** —— 打包退出码 0、材质照样加载、画面照样出，只是画错一块地。
 * 只能靠 JVM 测试先炸。
 *
 * ## 三条链要一起对
 *
 * | 链 | 文件 | 断言 |
 * | --- | --- | --- |
 * | 形参顺序 | `terrainChunk.glsl` 的 `void terrainChunk(...)` | 31 个形参 + `colorOut`，名字与类型固定 |
 * | 端口声明 | `TerrainChunkScene.usda` 的 `reorder properties` 与 `inputs:Default_N` | 顺序 = 形参顺序，类型 = `float3` / `float` |
 * | Kotlin 写参 | `TerrainMeshPool` 的 `PARAMETER_*` 常量 | 每个语义量指向的 `Default_N` 与形参下标一致 |
 *
 * ## 读文件的方式
 *
 * Gradle 单测的工作目录是模块根（`app/`），着色器与场景在兄弟模块里，
 * 所以路径以 `../editor-asset/...` 开头；Kotlin 侧源码用 `src/main/java/...`（同一模块内）。
 * 文件缺失时直接失败：宁可构建红，也不要悄悄跳过。
 */
class TerrainChunkShaderParamsTest {

    /** 着色器源文件（相对 `app/` 模块根）。 */
    private val shaderFile = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")
    /** 材质所在场景（端口声明与顺序在此）。 */
    private val sceneFile = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/TerrainChunkScene.usda")

    /** Kotlin 写参侧（`PARAMETER_*` 常量在此）。 */
    private val poolFile = File("src/main/java/com/spacetraveler/surface/adapter/TerrainMeshPool.kt")

    /**
     * 形参的**期望顺序**（名字 + GLSL 类型），与 `terrainChunk.glsl` 的作者约定等价。
     *
     * 这里故意写死一份"人写的期望"而不是从文件里推出来：如果从文件推，改文件时测试跟着变，
     * 就什么都锁不住。改形参顺序必须同时改这里 —— 那时会逼着作者想清楚 `.usda` 与 Kotlin 侧。
     */
    private val expectedParameters = listOf(
        "fragPos" to "vec3",
        "normal" to "vec3",
        "sunDirBody" to "vec3",
        "anchorDirectionBody" to "vec3",
        "eyeOffsetFromAnchorBody" to "vec3",
        "p0" to "vec3",
        "p1" to "vec3",
        "p2" to "vec3",
        "p3" to "vec3",
        "p4" to "vec3",
        "anchorHeightM" to "float",
        "seaLevel01" to "float",
        "amplitudeM" to "float",
        "viewDistanceM" to "float",
        "hasAtmosphere" to "float",
        "invTwoRadiusM" to "float",
        "detailFineBase" to "vec3",
        "detailFineFraction" to "vec3",
        "detailCoarseBase" to "vec3",
        "detailCoarseFraction" to "vec3",
        "detailSeed" to "float",
        "daySky" to "vec3",
        // 地平线图（Nelson Max 1988 Horizon Mapping）：赤道 / 极向基向量 + 3 张 8 方位高度角图。
        // 顺序必须与 .usda 的 Default_22..Default_26 逐位一致，否则静默画错一块地。
        "horizonEastBody" to "vec3",
        "horizonNorthBody" to "vec3",
        "horizonMapA" to "vec3",
        "horizonMapB" to "vec3",
        "horizonMapC" to "vec3",
        // 干天体的水面分支开关（BUG-0142）：`heightM < 0` 只表示"低于基准面"，
        // 干天体（火星基准面 −1667.9 m）会被整片画成深水，而水面分支不含自阴影。
        "hasLiquidWater" to "float",
        // 真实反照率途径（2026-11-20）：顶点色里装的是**未受光**的行星原色（`PURE_ALBEDO`），
        // 由 `ND_geomcolor_color3` 送进片元；`usesVertexAlbedo` 是它的开关
        // （1 = 用贴图原色，0 = 程序化色板）。形参 28 **不进 `setParameter`**（它是连线端口），
        // 形参 29 才走 `PARAMETER_USES_VERTEX_ALBEDO`。
        "vertexAlbedo" to "vec3",
        "usesVertexAlbedo" to "float",
        // 近景视差（R1）深度倍率（2026-11-29）：0 = 位移与自阴影都早退，
        // 1 = `TC_RELIEF_DEPTH_M`。形参 30 走 `PARAMETER_RELIEF_DEPTH_SCALE`。
        "reliefDepthScale" to "float",
        // 照片细节贴图（T4，2026-11-29）：31 = 混合权重（运行期可调），
        // 32 / 33 是两张图的**连线端口**（`DetailAlbedo` / `DetailNormal` 的 color3f 输出），
        // 34 = 反照率均值（把贴图归一化到以 1.0 为中心的相对起伏）。
        "detailTexMix" to "float",
        "detailTexAlbedo" to "vec3",
        "detailTexNormal" to "vec3",
        "detailTexMean" to "float",
        // 宏观层（T5，2026-11-29）：35 = 同一张反照率的**粗尺度**取样（3.7×，≈11 m 一格），
        // 36 = 这一层的强度（运行期可调，`surface macro` 扫它）。
        // 35 是 `DetailMacro` 节点的 color3f 连线端口，**不进 `setParameter`**。
        "detailMacroAlbedo" to "vec3",
        "detailMacroStrength" to "float",
        // 载具照明灯（2026-12-11）：37 = 灯心（相对本块锚点，与 `eyeOffsetFromAnchorBody` 同框），
        // 38 = 增益（0 = 关灯）。两者都走 `setParameter`，所以都在本表与下面的下标表里。
        "lampOffsetFromAnchorBody" to "vec3",
        "lampGain" to "float",
        "colorOut" to "vec3",
    )

    /**
     * `PARAMETER_*` 常量名 → 形参下标（0 起）。
     *
     * 只列**参数端口**（形参 2 起）：形参 0 / 1 是 `ND_position_vector3` / `ND_normal_vector3`
     * 的连线端口，不进 `setParameter`。
     */
    private val expectedPoolIndices = mapOf(
        "PARAMETER_SUN_DIR" to 2,
        "PARAMETER_ANCHOR_DIRECTION" to 3,
        "PARAMETER_EYE_OFFSET" to 4,
        "PARAMETER_PALETTE_0" to 5,
        "PARAMETER_PALETTE_1" to 6,
        "PARAMETER_PALETTE_2" to 7,
        "PARAMETER_PALETTE_3" to 8,
        "PARAMETER_PALETTE_4" to 9,
        "PARAMETER_ANCHOR_HEIGHT" to 10,
        "PARAMETER_SEA_LEVEL_01" to 11,
        "PARAMETER_AMPLITUDE" to 12,
        "PARAMETER_VIEW_DISTANCE" to 13,
        "PARAMETER_HAS_ATMOSPHERE" to 14,
        "PARAMETER_INV_TWO_RADIUS" to 15,
        "PARAMETER_DETAIL_FINE_BASE" to 16,
        "PARAMETER_DETAIL_FINE_FRACTION" to 17,
        "PARAMETER_DETAIL_COARSE_BASE" to 18,
        "PARAMETER_DETAIL_COARSE_FRACTION" to 19,
        "PARAMETER_DETAIL_SEED" to 20,
        "PARAMETER_DAY_SKY" to 21,
        // 22 / 23 是地平线基向量；24–26 是三张高度角图，它们不走 CustomFunction_Default_N，
        // 而是绑到着色器图节点自己的输入（`EastDot_in2` 一族，见 TerrainMeshPool §HORIZON_MAP），
        // 所以**不在本表**——本表只锁 `setParameter` 的数值端口。
        "PARAMETER_HORIZON_EAST_BODY" to 22,
        "PARAMETER_HORIZON_NORTH_BODY" to 23,
        // 干天体开关：1 = 有液态水（走水面分支），0 = 永远陆地（BUG-0142）
        "PARAMETER_HAS_LIQUID_WATER" to 27,
        // 真实反照率开关：1 = 顶点色当未受光原色用，0 = 程序化色板（2026-11-20）。
        // 形参 28（vertexAlbedo）是 `GeomColor` 的连线端口，**不在本表**。
        "PARAMETER_USES_VERTEX_ALBEDO" to 29,
        // 近景视差深度倍率（形参 30）：0 = 关，1 = 标准深度。**运行期可改**
        // （`surface relief <倍率>`），所以它是唯一不进"每块都在变"列表的调试端口。
        "PARAMETER_RELIEF_DEPTH_SCALE" to 30,
        // 照片细节贴图（T4）：31 = 混合权重（每块都写，`surface texture <权重>` 可改）、
        // 34 = 反照率均值。32 / 33 是两张图的连线端口，**不在本表**。
        "PARAMETER_DETAIL_TEX_MIX" to 31,
        "PARAMETER_DETAIL_TEX_MEAN" to 34,
        // 宏观层（T5）：36 = 强度（每块都写，`surface macro <强度>` 可改）。
        // 35 是 `DetailMacro` 的连线端口，取样基走节点输入（`TexMacroU_in2` 一族），**不在本表**。
        "PARAMETER_DETAIL_MACRO_STRENGTH" to 36,
        // 载具照明灯（2026-12-11）：37 = 灯心（逐帧写）、38 = 增益（关灯 = 0）。
        "PARAMETER_SHIP_LAMP_OFFSET" to 37,
        "PARAMETER_SHIP_LAMP_GAIN" to 38,
    )

    /**
     * 水面分支的判据必须**同时**要求 `hasLiquidWater`（BUG-0142 的回归锁）。
     *
     * ## 为什么这条值得单独锁
     *
     * `heightM < 0` 只说明"低于基准面"，**不等于有海**。火星基准面在 −1667.9 m，
     * 按 0 m 判水会让视场内整片可见地面走水面分支；而水面分支
     * `lit = mix(seabed, water, mix(0.45, 0.97, waterFrac))` 里
     * `water` 不含 `terrainShadow`、深水时权重只剩 3% ⇒ 地平线图算对了画面逐像素不变。
     *
     * 2026-11-19 实测：修前 `horizon off` vs `horizon 90` 逐像素最大差 14、受影响的
     * 受光地面 0 块；修后同一对拍在 65 118 个受光像素上平均变暗 **48.5%**、
     * 变亮的像素 0 个。锁住这一行等于锁住"B1 会不会再次被水面分支吃掉"。
     */
    @Test
    fun `水面分支必须同时要求 hasLiquidWater`() {
        val source = sourceOf(shaderFile)
        assertTrue(
            "水陆分支判据必须写成 `heightM < 0.0 && hasLiquidWater > 0.5`（BUG-0142）：" +
                "只按 `heightM < 0` 判水，基准面低于 0 m 的干天体（火星 −1667.9 m）整片会走水面分支，" +
                "而水面分支不含地形自阴影 ⇒ B1 会测成「阴影算对但画面不变」",
            Regex("""if\s*\(\s*heightM\s*<\s*0\.0\s*&&\s*hasLiquidWater\s*>\s*0\.5\s*\)""")
                .containsMatchIn(source),
        )
    }

    /** 读一份文件；不存在就直接判失败（不跳过，跳过等于没有锁）。 */
    private fun sourceOf(file: File): String {
        assertTrue("文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /**
     * 主函数形参必须与期望顺序逐位相同（名字 + 类型）。
     *
     * 这是整条链的源头：`.usda` 与 Kotlin 侧都是"按下标对齐"，源头一乱，后面全错。
     */
    @Test
    fun `主函数形参顺序与期望一致`() {
        val signature = Regex("""void\s+terrainChunk\s*\(([^)]*)\)""").find(sourceOf(shaderFile))
        assertTrue("terrainChunk.glsl 里找不到 terrainChunk 的主函数签名", signature != null)
        val parsed = signature!!.groupValues[1]
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { declaration ->
                val tokens = declaration.split(Regex("\\s+")).filter { it.isNotEmpty() }
                // 例：`vec3 fragPos`；`out vec3 colorOut`
                val name = tokens.last()
                val type = tokens.last { token ->
                    token == "vec3" || token == "float" || token == "vec4" || token == "int"
                }
                name to type
            }

        assertEquals(
            "主函数形参个数变了：USDA 端口与 Kotlin 写参都按下标对齐，多一个少一个都必须同步改",
            expectedParameters,
            parsed,
        )
    }

    /**
     * `.usda` 的端口声明必须是「形参顺序 → `Default_N`」的严格一一对应。
     *
     * 断言两件事：
     * 1. `reorder properties` 里 `Default_0..Default_20` 的**出现顺序**就是下标顺序；
     * 2. 每个端口的声明类型是 `float3`（对应 GLSL `vec3`）或 `float`（对应 GLSL `float`）。
     */
    @Test
    fun `场景端口顺序与类型与形参一致`() {
        val source = sourceOf(sceneFile)
        // 场景里有两个 Plane（法线探针 + 地形块），端口只在**地形块**那一份里。
        // 取 `def Plane "TerrainChunk"` 之后的部分，避免匹配到探针材质的 4 项 reorder。
        val block = source.substringAfter("def Plane \"TerrainChunk\"", source)

        val reorder = Regex("""reorder properties = \[([^\]]*)]""").find(block)
        assertTrue("TerrainChunkScene.usda 里找不到 TerrainChunk 材质的 reorder properties", reorder != null)
        val listed = reorder!!.groupValues[1]
            .split(',')
            .map { it.trim().trim('"') }
            .filter { it.isNotEmpty() }
        // 前两项是 Custom Function 自身的资产 / 函数名，末尾是输出端口。
        val ports = listed.filter { it.startsWith("inputs:Default") }
        val expectedPorts =
            expectedParameters.dropLast(1).indices.map { if (it == 0) "inputs:Default" else "inputs:Default_$it" }
        assertEquals("reorder properties 里的端口顺序被打乱（端口按下标映射，顺序即语义）", expectedPorts, ports)
        // 输出端口的下标跟着输入端口数走：形参 N 个 ⇒ 唯一输出是 `outputs:Default_N`。
        val outputPort = "outputs:Default_${expectedParameters.size - 1}"
        assertEquals(
            "reorder properties 末尾必须声明 Custom Function 的唯一输出端口",
            outputPort,
            listed.last(),
        )

        // 声明类型：参数端口是 `float3` / `float`；前两个端口是连线端口，声明成 `vector3f`。
        for ((index, parameter) in expectedParameters.dropLast(1).withIndex()) {
            val (name, glslType) = parameter
            val usdaType =
                when {
                    index < 2 -> "vector3f"
                    // 三张高度角图走 texture2d 采样，场景里声明成 color3f（与 float3 同宽）；
                    // 其余 vec3 端口是纯数值，声明 float3。两者都是"3 分量"，语义不同。
                    name.startsWith("horizonMap") -> "color3f"
                    // 顶点反照率由 `ND_geomcolor_color3` 连线送入，同样是 3 分量、声明 color3f。
                    name == "vertexAlbedo" -> "color3f"
                    // 细节贴图（T4）的两张图与宏观层（T5）的粗尺度取样都走 texture2d 采样，
                    // 连线端口声明 color3f。
                    name == "detailTexAlbedo" || name == "detailTexNormal" ||
                        name == "detailMacroAlbedo" -> "color3f"
                    glslType == "vec3" -> "float3"
                    else -> "float"
                }
            val portName = if (index == 0) "inputs:Default" else "inputs:Default_$index"
            val declaration = Regex(
                """(float3|float|vector3f|color3f)\s+${Regex.escape(portName)}\b""",
            ).find(block)
            assertTrue("场景里找不到端口 $portName（形参 $name）的声明", declaration != null)
            assertEquals(
                "端口 $portName（形参 $name）的类型不对：形参是 $glslType，场景声明是 ${declaration!!.groupValues[1]}",
                usdaType,
                declaration.groupValues[1],
            )
        }
        // 输出端口类型必须与 `colorOut` 一致。
        assertEquals("colorOut" to "vec3", expectedParameters.last())
        assertTrue(
            "输出端口 $outputPort 必须是 color3f（Custom Function 的颜色输出）",
            Regex("""color3f\s+${Regex.escape(outputPort)}\b""").containsMatchIn(block),
        )
    }

    /**
     * Kotlin 侧 `PARAMETER_*` 常量指向的 `Default_N` 必须与形参下标一致。
     *
     * `TerrainMeshPool` 里的常量是**唯一**写参数名的地方，写错一位不会报错、只会画错一块地。
     * 这里解析源码文本（常量是 `private`，测试读不到），把每个常量的语义与期望下标对齐。
     */
    @Test
    fun `Kotlin 参数常量指向的端口下标与形参一致`() {
        val source = sourceOf(poolFile)
        val declared = Regex("""const val (PARAMETER_[A-Z0-9_]+)\s*=\s*"CustomFunction_Default_(\d+)"""")
            .findAll(source)
            .associate { match -> match.groupValues[1] to match.groupValues[2].toInt() }

        assertEquals(
            "TerrainMeshPool 的参数常量集合变了：新增 / 删除端口必须同时改本测试与 .usda",
            expectedPoolIndices.keys,
            declared.keys,
        )
        for ((constant, expectedIndex) in expectedPoolIndices) {
            assertEquals(
                "$constant 指向的端口下标与形参不一致",
                expectedIndex,
                declared.getValue(constant),
            )
        }
    }
}
