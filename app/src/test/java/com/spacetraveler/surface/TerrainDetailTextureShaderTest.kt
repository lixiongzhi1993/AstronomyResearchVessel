package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 照片细节贴图（T4）的**结构锁**。
 *
 * ## 为什么锁这些
 *
 * T4 的整条链都是"写错了也不报错"的形态：`setParameter` 名字错一位静默无效（KB 06 §4.0.10），
 * 地址模式写 `wrap` 会让整份材质静默降级（§4.0.14），均值除错会把整片地表拉亮 / 压暗。
 * 这些在 JVM 里唯一的可测形态就是"源码结构 + 资产读数"，所以本类盯死四件事：
 *
 * 1. **乘性归一化**：贴图只改相对起伏（`texRel` 以 1.0 为中心），不然火星会被染成灰地球；
 * 2. **权重 0 = 与 T4 之前逐位相同**（`texWeight > 0.002` 才进入分支）；
 * 3. **地址模式 `periodic`**（平铺），两张图都必须是；
 * 4. **均值常量与资产读数一致**（`ground/detail.txt` 的线性均值）。
 *
 * 依据：`docs/plans/...`（T4 方案）与 `docs/changes/2026-11-29-terrain-photo-detail-texture.md`。
 */
class TerrainDetailTextureShaderTest {

    /** 着色器源文件（相对 `app/` 模块根，与其它地形结构锁同一约定）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /** 场景（材质节点图）文件。 */
    private val sceneFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Scenes/TerrainChunkScene.usda")

    /** 池子（唯一写参数名的地方）。 */
    private val poolFile = File("src/main/java/com/spacetraveler/surface/adapter/TerrainMeshPool.kt")

    /** 贴图资产的加载与常量（均值、边长）。 */
    private val texturesFile = File("src/main/java/com/spacetraveler/surface/adapter/GroundDetailTextures.kt")

    /** 资产的读数文件（由 `tools/asset/make-ground-detail.py` 写）。 */
    private val detailReadoutFile = File("src/main/assets/ground/detail.txt")

    private fun source(file: File): String {
        assertTrue("文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 抽一个 `const float` 常量的数值；缺失即失败。 */
    private fun floatConstant(name: String): Double =
        Regex("""const\s+float\s+$name\s*=\s*([-0-9.eE+]+)\s*;""")
            .find(source(shaderFile))
            ?.groupValues
            ?.get(1)
            ?.toDouble()
            ?: error("terrainChunk.glsl 里找不到 float 常量 $name")

    @Test
    fun `贴图只能改相对起伏_不能改色相`() {
        val text = source(shaderFile)
        assertTrue(
            "反照率必须写成乘性归一化：`albedo *= mix(1.0, texRel, …)` —— " +
                "直接 `albedo = texAlbedo` 会把每个天体的底色都换成同一张砾石",
            Regex("""albedo\s*\*=\s*mix\(1\.0,\s*texRel,""").containsMatchIn(text),
        )
        assertTrue(
            "texRel 必须由**亮度**算（不含色相）：`dot(detailTexAlbedo, vec3(0.299, 0.587, 0.114))`",
            Regex(
                """texLum\s*=\s*dot\(detailTexAlbedo,\s*vec3\(0\.299,\s*0\.587,\s*0\.114\)\)""",
            ).containsMatchIn(text),
        )
        assertTrue(
            "texRel 必须除以均值后再夹住（夹不住时沙地会被单个亮像素打成白点）",
            Regex("""clamp\(texLum\s*/\s*max\(detailTexMean,\s*[0-9.]+\)""").containsMatchIn(text),
        )
    }

    @Test
    fun `权重为0时必须早退_与T4之前同貌`() {
        val text = source(shaderFile)
        assertTrue(
            "权重必须写成 `clamp(detailTexMix, 0, 1) × 距离淡出 × 细节淡出`",
            Regex("""texWeight\s*=\s*clamp\(detailTexMix,\s*0\.0,\s*1\.0\)\s*\*\s*texFade\s*\*\s*detailFade""")
                .containsMatchIn(text),
        )
        assertTrue(
            "进入分支的阈值必须是 0.002（与其它细节分支同一口径）：0 权重时一次贴图都不采样",
            Regex("""if\s*\(texWeight\s*>\s*0\.002\)""").containsMatchIn(text),
        )
    }

    @Test
    fun `法线必须走切线空间_且不把面翻黑`() {
        val text = source(shaderFile)
        assertTrue(
            "法线贴图必须按 OpenGL 约定解码：`detailTexNormal * 2.0 - 1.0`",
            Regex("""vec3\s+nTex\s*=\s*detailTexNormal\s*\*\s*2\.0\s*-\s*1\.0""").containsMatchIn(text),
        )
        assertTrue(
            "法线必须由**同一条取轴规则**构造（与视差 / 微法线共用 `tcTerrainTangent`）",
            Regex("""tcTerrainTangent\(n,\s*texTangent,\s*texBitangent\)""").containsMatchIn(text),
        )
        assertTrue(
            "Z 分量必须有下限 0.15：纯朝侧面的法线会把面翻成黑色",
            Regex("""max\(nTex\.z,\s*0\.15\)""").containsMatchIn(text),
        )
    }

    @Test
    fun `距离淡出必须落在可见区间`() {
        val start = floatConstant("TC_TEX_FADE_START_M")
        val end = floatConstant("TC_TEX_FADE_END_M")
        // 起点 10 m：更近的地方贴图必须全额（玩家脚边的地面）。
        assertTrue("贴图淡出起点必须在 5–20 m：$start", start in 5.0..20.0)
        // 终点 160 m：更远的地方 3.0 m 格已在亚像素，留着只会闪烁。
        assertTrue("贴图淡出终点必须在 80–300 m：$end", end in 80.0..300.0)
        assertTrue("淡出必须单调：起点 < 终点（$start / $end）", start < end)
    }

    @Test
    fun `两张图必须用periodic地址模式`() {
        val text = source(sceneFile)
        listOf("DetailAlbedo", "DetailNormal", "DetailMacro").forEach { nodeName ->
            val start = text.indexOf("def Shader \"$nodeName\"")
            assertTrue("场景里找不到节点 $nodeName", start >= 0)
            val next = text.indexOf("def Shader \"", start + 1)
            val body = text.substring(start, if (next >= 0) next else text.length)
            assertTrue("$nodeName 必须声明 uaddressmode = periodic（wrap 会让整份材质静默降级）",
                body.contains("""inputs:uaddressmode = "periodic""""))
            assertTrue("$nodeName 必须声明 vaddressmode = periodic",
                body.contains("""inputs:vaddressmode = "periodic""""))
            assertTrue("$nodeName 的 texcoord 必须接平铺 UV（TexUv / TexMacroUv），不能接地平线图 UV",
                body.contains("TerrainChunkMaterial/TexUv.outputs:out") ||
                    body.contains("TerrainChunkMaterial/TexMacroUv.outputs:out"))
            assertTrue("$nodeName 必须按线性插值采样", body.contains("""inputs:filtertype = "linear""""))
        }
    }

    @Test
    fun `均值常量必须与资产读数一致`() {
        val readout = source(detailReadoutFile)
        val linearMean =
            Regex("""均值\(线性空间\)=([0-9.]+)""").find(readout)?.groupValues?.get(1)?.toDouble()
                ?: error("ground/detail.txt 里找不到「均值(线性空间)」")
        val constant =
            Regex("""const\s+val\s+MEAN_LUMINANCE\s*=\s*([0-9.]+)f""")
                .find(source(texturesFile))
                ?.groupValues
                ?.get(1)
                ?.toDouble()
                ?: error("GroundDetailTextures.kt 里找不到 MEAN_LUMINANCE")
        assertEquals(
            "GroundDetailTextures.MEAN_LUMINANCE 必须等于资产读数（差一个量级会把地表拉亮/压暗）",
            linearMean,
            constant,
            5e-4,
        )
    }

    @Test
    fun `取样基与贴图文件必须逐块写进材质`() {
        val pool = source(poolFile)
        listOf(
            "TexEastDot_in2" to "贴图 U 轴（落点切平面 ÷ 3.0）",
            "TexNorthDot_in2" to "贴图 V 轴",
            "TexEastU_in2" to "U 偏置（块锚点绝对位置）",
            "TexNorthV_in2" to "V 偏置",
            "DetailAlbedo_file" to "反照率贴图",
            "DetailNormal_file" to "法线贴图",
            "DetailMacro_file" to "宏观层取样（同一张反照率图）",
            "TexMacroU_in2" to "宏观层 U 偏置（按 11.1 m 算）",
            "TexMacroV_in2" to "宏观层 V 偏置",
            "CustomFunction_Default_36" to "宏观层强度端口",
        ).forEach { (name, label) ->
            assertTrue("池子必须写参数 $name（$label）：名字只能从打包产物抄，写错静默无效", pool.contains("\"$name\""))
        }
        assertTrue("细节贴图文件必须在池子里按资产路径加载（GroundDetailTextures）",
            pool.contains("GroundDetailTextures"))
    }

    @Test
    fun `宏观层必须与细节层可独立关闭`() {
        val text = source(shaderFile)
        assertTrue(
            "宏观层必须是**乘性**归一化（与细节层同一条纪律：只改亮度、不改色相）",
            Regex("""albedo\s*\*=\s*mix\(1\.0,\s*macroRel,""").containsMatchIn(text),
        )
        assertTrue(
            "宏观层的权重必须是 `texWeight × clamp(detailMacroStrength)`：宏观层不能绕过细节层的淡出",
            Regex("""macroWeight\s*=\s*texWeight\s*\*\s*clamp\(detailMacroStrength,\s*0\.0,\s*1\.0\)""")
                .containsMatchIn(text),
        )
        assertTrue(
            "宏观层强度 0 时必须早退（`macroWeight > 0.002`），否则「关掉宏观层」不是逐位回退",
            Regex("""if\s*\(macroWeight\s*>\s*0\.002\)""").containsMatchIn(text),
        )
        assertTrue(
            "宏观层的夹取范围必须比细节层紧（0.60–1.70）：放开会变成大块斑驳，比规则网格更假",
            Regex("""clamp\(macroLum\s*/\s*max\(detailTexMean,\s*[0-9.]+\)\s*,\s*0\.60\s*,\s*1\.70\)""")
                .containsMatchIn(text),
        )
    }

    @Test
    fun `宏观层尺度必须是细节层的非整数倍`() {
        val textures = source(texturesFile)
        val tileM = Regex("""const\s+val\s+TILE_M\s*=\s*([0-9.]+)""")
            .find(textures)?.groupValues?.get(1)?.toDouble()
            ?: error("GroundDetailTextures.kt 里找不到 TILE_M")
        val macroTileM = Regex("""const\s+val\s+MACRO_TILE_M\s*=\s*([0-9.]+)""")
            .find(textures)?.groupValues?.get(1)?.toDouble()
            ?: error("GroundDetailTextures.kt 里找不到 MACRO_TILE_M")
        // 与资产读数一致：换图不改这里，石子会被拉伸 / 压缩。
        val declared = Regex("""物理边长=([0-9.]+)""")
            .find(source(detailReadoutFile))?.groupValues?.get(1)?.toDouble()
            ?: error("ground/detail.txt 里找不到「物理边长」")
        assertEquals("TILE_M 必须等于资产读数里的物理边长（米）", declared, tileM, 1e-6)

        val ratio = macroTileM / tileM
        assertTrue("宏观层必须是细节层的 3–5 倍（当前 ${"%.2f".format(ratio)}×）", ratio in 3.0..5.0)
        assertTrue(
            "宏观层不能是整数倍（整数倍会让两层颗粒对齐，反而更像「同一张图放大了」）：$ratio",
            kotlin.math.abs(ratio - kotlin.math.round(ratio)) > 0.2,
        )
        assertEquals(
            "节点图里的宏观缩放必须与 MACRO_TILE_M / TILE_M 一致（1/3.7 = 0.27027）",
            1.0 / ratio,
            Regex("""TexMacroScale[UV][\s\S]{0,400}?inputs:in2\s*=\s*([0-9.]+)""")
                .find(source(sceneFile))?.groupValues?.get(1)?.toDouble() ?: -1.0,
            2e-3,
        )
    }

    @Test
    fun `宏观层强度默认值必须两处一致`() {
        val textures = source(texturesFile)
        val product = Regex("""const\s+val\s+MACRO_STRENGTH\s*=\s*([0-9.]+)f""")
            .find(textures)?.groupValues?.get(1)?.toDouble()
            ?: error("GroundDetailTextures.kt 里找不到 MACRO_STRENGTH")
        val debugDefault = Regex("""var\s+terrainMacroStrength:\s*Float\s*=\s*([0-9.]+)f""")
            .find(File("src/main/java/com/spacetraveler/debug/DebugSwitches.kt").readText())
            ?.groupValues?.get(1)?.toDouble()
            ?: error("DebugSwitches.kt 里找不到 terrainMacroStrength 的默认值")
        assertEquals("调试开关的默认值必须等于产品强度", product, debugDefault, 1e-6)
        assertTrue("产品强度必须在 0.3–0.8（太低没用，太高变斑驳）：$product", product in 0.3..0.8)
    }
}
