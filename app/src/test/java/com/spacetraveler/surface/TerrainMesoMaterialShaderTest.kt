package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 近景中尺度材质两件套（T-A1 地貌带 / T-A2 曲率遮蔽）的**结构性锁**（2026-11-28）。
 *
 * ## 为什么这里锁"结构"而不是锁数值
 *
 * 云那边（`CloudDomeShaderParityTest`）有 Kotlin 侧的纯函数副本，可以逐值比对；
 * 地形片元这条链路**没有 Kotlin 副本**（反照率细节、微法线、假 AO 全在 GLSL 里现算），
 * 所以能给的是"改坏了会红"的结构判据：
 *
 * 1. **地貌带必须复用 24 m 那一个噪声**：新增一次采样等于多一次 3D 值噪声，
 *    近场帧时立刻上去（本项目曾因每像素多采一次被帧时读数拦下）。
 * 2. **曲率遮蔽的方向不能反**：`0.5 − lap·k` 才是"凹处更暗"；写成加号会变成
 *    "沟底发亮、山脊发暗"，画面上看着像法线反了，很难靠读代码发现。
 * 3. **两种遮蔽不能叠乘**：近场曲率与 8 m 假 AO 必须权重互补（`1 − curvatureFade`），
 *    否则最暗落到 0.80 × 0.62 ≈ 0.50，地面出现脏斑。
 * 4. **6 m 砾石与 24 m 岩屑带同色系**：斑块强度必须跟着降一档，防止叠成噪点。
 */
class TerrainMesoMaterialShaderTest {

    /** 着色器源文件（相对 `app/` 模块根，与 [SurfaceAmbientBySunTest] 同一约定）。 */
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
    fun `地貌带阈值必须四段有序_否则带与带重叠成一片`() {
        val lowFull = constant("TC_BELT_LOW_FULL")
        val lowStart = constant("TC_BELT_LOW_START")
        val highStart = constant("TC_BELT_HIGH_START")
        val highFull = constant("TC_BELT_HIGH_FULL")
        assertTrue(
            "细沙带与砾石带之间必须留出「中性段」：$lowFull < $lowStart < $highStart < $highFull",
            lowFull < lowStart && lowStart < highStart && highStart < highFull,
        )
        assertTrue("低段门槛必须在 0.5 以下（噪声均值 0.5 附近）：$lowStart", lowStart < 0.5)
        assertTrue("高段门槛必须在 0.5 以上：$highStart", highStart > 0.5)
        // 中间段至少留 20% 的值域，否则整片地面都被判成某一种材质族，"三族交替"就退化成两色平涂
        assertTrue(
            "中性地貌带太窄（${highStart - lowStart}），会退化成两色平涂",
            highStart - lowStart >= 0.2,
        )
    }

    @Test
    fun `地貌带必须复用24m噪声_不许新增采样`() {
        val text = source()
        // 新增一个带自己的格宽常量 = 又采一次噪声（本项目近场采样预算已经用满）
        assertTrue(
            "不许为地貌带新增格宽常量（应复用 TC_TINT_CELL_M 的那一次采样）",
            !text.contains("TC_BELT_CELL_M"),
        )
        assertTrue(
            "地貌带必须从 `tintNoise` 反归一化出 0..1 的选择值",
            text.contains("0.5 + tintNoise * TC_VALUE_NOISE_SIGMA"),
        )
    }

    @Test
    fun `地貌带必须在远场关闭`() {
        val start = constant("TC_BELT_FADE_START_M")
        val full = constant("TC_BELT_FADE_FULL_M")
        assertTrue("淡出区间必须单调：$start → $full", full > start)
        // 24 m 格在 4 km 处约 2 px：带是成片的色差（对比比噪声大），再远必闪
        assertTrue("地貌带不能画到 4 km 之外：$full", full <= 4000.0)
        assertTrue("近景必须满强度（淡出起点不能太近）：$start", start >= 800.0)
    }

    @Test
    fun `砾石族与细沙族必须一个压暗一个提亮`() {
        assertTrue("砾石族必须压暗：${constant("TC_BELT_RUBBLE_DARKEN")}", constant("TC_BELT_RUBBLE_DARKEN") < 0.95)
        assertTrue(
            "砾石族必须去饱和（0 = 原色、1 = 全灰）：${constant("TC_BELT_RUBBLE_DESATURATE")}",
            constant("TC_BELT_RUBBLE_DESATURATE") in 0.2..0.7,
        )
        assertTrue(
            "地貌带总强度必须在 (0, 1]：${constant("TC_BELT_STRENGTH")}",
            constant("TC_BELT_STRENGTH") > 0.0 && constant("TC_BELT_STRENGTH") <= 1.0,
        )
        assertTrue(
            "6 m 砾石斑块必须随地貌带降一档（同色系叠加会变噪点）：${constant("TC_PATCH_STRENGTH")}",
            constant("TC_PATCH_STRENGTH") <= 0.14,
        )
    }

    @Test
    fun `曲率遮蔽的符号必须是凹处更暗`() {
        val text = source()
        assertTrue(
            "必须用 `0.5 - laplacian`：写成加号会让沟底发亮、山脊发暗（视觉上像法线反了）",
            text.contains("0.5 - laplacian"),
        )
        assertTrue("必须真的算拉普拉斯（四个邻点 − 4×中心）", text.contains("- 4.0 * h0"))
        assertTrue(
            "必须采反向邻点（T-A2 的两个新增样本）",
            text.contains("cellPos - tangent") && text.contains("cellPos - bitangent"),
        )
        val darken = constant("TC_CURVATURE_DARKEN")
        assertTrue("曲率遮蔽最暗必须落在 0.4–0.9：$darken", darken in 0.4..0.9)
        assertTrue(
            "曲率遮蔽只遮蔽不增益（上限必须是 1.0，不许出现提亮项）",
            text.contains("mix(TC_CURVATURE_DARKEN, 1.0, convexity)"),
        )
        assertTrue(
            "缩放倍数必须是正数（负号会让凹凸互换）：${constant("TC_CURVATURE_SCALE")}",
            constant("TC_CURVATURE_SCALE") > 0.0,
        )
    }

    @Test
    fun `近场曲率与远处假AO必须互补_不许叠乘`() {
        val text = source()
        assertTrue(
            "假 AO 必须乘上 `(1.0 - curvatureFade)`（否则近场吃两层遮蔽，最暗 0.50）",
            text.contains("detailFade * (1.0 - curvatureFade)"),
        )
        assertTrue(
            "曲率遮蔽必须只作用在近场：`curvatureFade * detailFade`",
            text.contains("curvatureFade * detailFade"),
        )
        val full = constant("TC_CURVATURE_FADE_FULL_M")
        assertTrue("曲率遮蔽必须只覆盖近场（< 1000 m）：$full", full < 1000.0)
        assertTrue("近场起点必须比终点小", full > constant("TC_CURVATURE_FADE_START_M"))
    }

    @Test
    fun `未计算曲率时遮蔽倍率必须是1`() {
        val text = source()
        // `out` 参数在早退分支里不赋值时读到的是未定义值；Android 上可能是 0（整片全暗）
        val body = text.substringAfter("vec3 tcPerturbNormal(")
        assertTrue(
            "tcPerturbNormal 的 out 参数必须在函数第一行置 1.0（早退 = 不遮蔽）",
            body.contains("curvatureOcclusion = 1.0;"),
        )
        assertTrue("早退必须在置 1.0 之后", body.indexOf("curvatureOcclusion = 1.0;") < body.indexOf("if (slopeFade <= 0.001)"))
    }
}
