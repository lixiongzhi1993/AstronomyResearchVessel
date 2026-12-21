package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 大尺度地貌省（T-A3：1–10 km 材质省 + 层理条带）的**结构性锁**（2026-11-28）。
 *
 * ## 为什么锁结构而不是锁数值
 *
 * 与 [TerrainMesoMaterialShaderTest] 同一条理由：地形片元这条路**没有 Kotlin 副本**
 * （反照率、细节、遮蔽全在 GLSL 里现算），能给的是"改坏了会红"的判据。
 * 另有一条只有这一层才查得出来的错：**合成 z 的 1σ 与两个权重必须自洽** ——
 * 权重改了不重标 `TC_PROVINCE_SIGMA`，三个省的面积会整体漂移，
 * 而画面上看起来只是"某种地面变多了一点"，几乎不可能靠肉眼归因。
 */
class TerrainProvinceShaderTest {

    /** 着色器源文件（相对 `app/` 模块根，与 [TerrainMesoMaterialShaderTest] 同一约定）。 */
    private val shaderFile = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /** 着色器源码；文件缺失直接失败（宁可构建红，也不要悄悄跳过）。 */
    private fun source(): String {
        assertTrue("着色器文件必须存在：${shaderFile.absolutePath}", shaderFile.isFile)
        return shaderFile.readText()
    }

    /** 抽出全部 `const float TC_X = <字面量>;`。 */
    private fun constants(): Map<String, Double> =
        Regex("""const\s+float\s+(TC_[A-Z0-9_]+)\s*=\s*([-0-9.eE+]+)\s*;""")
            .findAll(source())
            .associate { match -> match.groupValues[1] to match.groupValues[2].toDouble() }

    private fun constant(name: String): Double =
        constants()[name] ?: error("terrainChunk.glsl 里找不到常量 $name")

    @Test
    fun `三档省阈值必须有序_沙原与台地不许重叠`() {
        val flatStart = constant("TC_PROVINCE_FLAT_START")
        val flatFull = constant("TC_PROVINCE_FLAT_FULL")
        val mesaStart = constant("TC_PROVINCE_MESA_START")
        val mesaFull = constant("TC_PROVINCE_MESA_FULL")
        assertTrue(
            "三段必须单调：$flatStart < $flatFull < $mesaStart < $mesaFull",
            flatStart < flatFull && flatFull < mesaStart && mesaStart < mesaFull,
        )
        // 中间必须留出坡积省的整段值域，否则坡积只剩一条线，等于两族平涂
        assertTrue(
            "沙原与台地之间必须留出坡积段（${mesaStart - flatFull}）",
            mesaStart - flatFull >= 0.4,
        )
    }

    @Test
    fun `合成z的1σ必须与两个权重自洽`() {
        val coarse = constant("TC_PROVINCE_COARSE_WEIGHT")
        val fine = constant("TC_PROVINCE_FINE_WEIGHT")
        val sigma = constant("TC_PROVINCE_SIGMA")
        // 两个独立值噪声各 1σ = 0.15（TC_VALUE_NOISE_SIGMA），加权合成后 1σ = 0.15·√(a²+b²)
        val expected = 0.15 * sqrt(coarse * coarse + fine * fine)
        assertEquals("权重改了必须重标 TC_PROVINCE_SIGMA（否则省面积整体漂移）", expected, sigma, 5e-4)
        assertEquals("主格与次格的权重必须和为 1", 1.0, coarse + fine, 1e-6)
    }

    @Test
    fun `省的格宽必须在1到10公里之间且主格更大`() {
        val coarse = constant("TC_PROVINCE_CELL_COARSE_M")
        val fine = constant("TC_PROVINCE_CELL_FINE_M")
        assertTrue("主格必须大于次格：$fine < $coarse", fine < coarse)
        assertTrue("省是 1–10 km 尺度：主格 $coarse", coarse in 1000.0..10000.0)
        assertTrue("打碎边界的次格必须仍在 0.3–3 km：$fine", fine in 300.0..3000.0)
        // 主/次比落在 2–6 之间才是"同一条边界被打碎"，太接近会变成两个等权八度（边界变糊）
        assertTrue("主次格比必须在 2–6 之间：${coarse / fine}", coarse / fine in 2.0..6.0)
    }

    @Test
    fun `省的掩码必须在细节分支之外算`() {
        val text = source()
        val provinceCall = text.indexOf("tcProvinceValue(detailFineBase")
        val detailBranch = text.indexOf("if (detailFade > 0.002 && heightM >= 0.0)")
        assertTrue("必须真的调用 tcProvinceValue", provinceCall > 0)
        assertTrue("细节分支必须存在（否则这条锁失效）", detailBranch > 0)
        assertTrue(
            "省必须在细节分支之外算：远处 10 km 的台地也要读成岩，不能随细节淡出变平色",
            provinceCall < detailBranch,
        )
        assertTrue(
            "三段权重必须用补集给出（谁都没盖住的缝会露基色）：`1.0 - mesaMask - flatMask`",
            text.contains("1.0 - mesaMask - flatMask"),
        )
    }

    @Test
    fun `层理条带必须按绝对高度切_只在陡壁露出`() {
        val text = source()
        assertTrue(
            "层理必须按绝对高度切带（跨块无缝）：`heightM / TC_STRATA_BAND_M`",
            text.contains("heightM / TC_STRATA_BAND_M"),
        )
        assertTrue(
            "层理必须只在陡壁露出：缓坡上岩层顶面已被风化成土",
            text.contains("smoothstep(TC_STRATA_SLOPE_START, TC_STRATA_SLOPE_FULL, linearSlope)"),
        )
        val band = constant("TC_STRATA_BAND_M")
        assertTrue("层理带高必须在 2–30 m（参考图 2 的量级）：$band", band in 2.0..30.0)
        val contrast = constant("TC_STRATA_CONTRAST")
        assertTrue("层理对比必须 ≤ 0.25，再大就是斑马纹：$contrast", contrast in 0.05..0.25)
        val start = constant("TC_STRATA_FADE_START_M")
        val full = constant("TC_STRATA_FADE_FULL_M")
        assertTrue("层理淡出区间必须单调：$start → $full", full > start)
        assertTrue("9 m 带在 3.5 km 外不到 1 px，必须关掉：$full", full <= 4000.0)
    }

    @Test
    fun `沙原省必须压低细节与砾石斑块`() {
        val text = source()
        assertTrue(
            "沙原必须把反照率细节往 1.0 收：`mix(detailMul, 1.0, flatMask * …)`",
            text.contains("mix(detailMul, 1.0, flatMask"),
        )
        assertTrue(
            "沙原必须压低 6 m 砾石斑块：沙原上没有成片碎石",
            text.contains("mix(1.0, TC_PROVINCE_FLAT_PATCH_SCALE, flatMask)"),
        )
        val detailScale = constant("TC_PROVINCE_FLAT_DETAIL_SCALE")
        assertTrue("沙原细节必须明显更弱（0.3–0.8）：$detailScale", detailScale in 0.3..0.8)
        val patchScale = constant("TC_PROVINCE_FLAT_PATCH_SCALE")
        assertTrue("沙原斑块必须压得更狠（0–0.6）：$patchScale", patchScale in 0.0..0.6)
        val strength = constant("TC_PROVINCE_STRENGTH")
        assertTrue("省总强度必须在 (0, 1]：$strength", strength > 0.0 && strength <= 1.0)
        assertTrue(
            "省总强度必须留基色（< 1），否则三族硬拼成贴纸：$strength",
            strength < 1.0,
        )
    }

    @Test
    fun `沙原比台地亮_坡积比台地暗`() {
        val flatBrighten = constant("TC_PROVINCE_FLAT_BRIGHTEN")
        assertTrue("沙原必须提亮（参考图 2 的平地是浅色细沙）：$flatBrighten", flatBrighten > 1.0)
        assertTrue("台地必须压暗：${constant("TC_PROVINCE_MESA_DARKEN")}", constant("TC_PROVINCE_MESA_DARKEN") < 1.0)
        assertTrue("坡积必须比台地更暗：${constant("TC_PROVINCE_SCREE_DARKEN")}", constant("TC_PROVINCE_SCREE_DARKEN") < constant("TC_PROVINCE_MESA_DARKEN"))
        assertTrue(
            "坡积省混入强度必须在 (0, 1)：${constant("TC_PROVINCE_SCREE_STRENGTH")}",
            constant("TC_PROVINCE_SCREE_STRENGTH") in 0.1..1.0,
        )
    }
}
