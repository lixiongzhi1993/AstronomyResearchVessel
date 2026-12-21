package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 近景视差遮挡（R1）的**结构性锁**。
 *
 * ## 锁什么
 *
 * 地形片元链路没有 Kotlin 副本，高度场、步进、自阴影全在 GLSL 里现算。能给的是
 * "改坏了会红"的结构判据 —— 尤其是下面四条，每一条都是**实测踩过或一定会踩**的：
 *
 * 1. **高度场必须走整数分频**：`tcMacroAt` 的"绝对格号 × 系数"在天体远端（13 544 km，
 *    2 m 格号 6.7e6）已经贴着 float32 的尾数上限，乘完直接跳格，噪声整片碎掉。
 * 2. **位移方向必须反视线**：眼睛看到的是凸起顶端，它在底面上投影的位置**比顶端更远**。
 *    符号写反，纹理就会跟着镜头"追"，比没有视差更假。
 * 3. **自阴影只压直射项**：乘到环境光上会变成"山影里更黑"，那是另一件事（设计 §4.2）。
 * 4. **带宽权重必须在无分支路径上算**：`tcOctaveFade` 内部用 `dFdx`，在非一致控制流里
 *    取值未定义（M1 的坑，见着色器里 `tcOctaveFade` 的注释）。
 *
 * 依据与代价：`docs/plans/2026-11-29-nearfield-relief-techniques.md` §5 R1。
 */
class TerrainReliefParallaxShaderTest {

    /** 着色器源文件（相对 `app/` 模块根，与 [TerrainNearContrastShaderTest] 同一约定）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /** 着色器源码；文件缺失直接失败。 */
    private fun source(): String {
        assertTrue("着色器文件必须存在；若缺失，结构锁无意义", shaderFile.isFile)
        return shaderFile.readText()
    }

    /** 抽出全部 `const float TC_X = <字面量>;`。 */
    private fun floatConstants(): Map<String, Double> =
        Regex("""const\s+float\s+(TC_[A-Z0-9_]+)\s*=\s*([-0-9.eE+]+)\s*;""")
            .findAll(source())
            .associate { match -> match.groupValues[1] to match.groupValues[2].toDouble() }

    /** 抽出一个 float 常量；缺失即失败。 */
    private fun floatConstant(name: String): Double =
        floatConstants()[name] ?: error("terrainChunk.glsl 里找不到 float 常量 $name")

    /** 抽出一个 `const int` 常量；缺失即失败。 */
    private fun intConstant(name: String): Int =
        Regex("""const\s+int\s+$name\s*=\s*(\d+)\s*;""")
            .find(source())
            ?.groupValues
            ?.get(1)
            ?.toInt()
            ?: error("terrainChunk.glsl 里找不到 int 常量 $name")

    /** 取一个函数的源码体（从签名到首个配平的 `}`）；找不到即失败。 */
    private fun functionBody(signaturePattern: String): String {
        val text = source()
        val start = Regex(signaturePattern).find(text)?.range?.first
            ?: error("terrainChunk.glsl 里找不到函数 $signaturePattern")
        var depth = 0
        var index = text.indexOf('{', start)
        val bodyStart = index
        assertTrue("函数必须有函数体：$signaturePattern", index >= 0)
        while (index < text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(bodyStart, index + 1)
                }
            }
            index++
        }
        error("函数体没有配平的右括号：$signaturePattern")
    }

    @Test
    fun `高度场格宽必须是2米格的整数分频`() {
        val fine = floatConstant("TC_DETAIL_CELL_FINE_M")
        val relief = floatConstant("TC_RELIEF_CELL_M")
        assertTrue("高度场格宽必须为正：$relief", relief > 0.0)
        val ratio = fine / relief
        assertEquals(
            "高度场格宽必须是 2 m 格号的整数分频（否则无法用整数格号精确采样）：$ratio",
            ratio,
            Math.round(ratio).toDouble(),
            1e-9,
        )
        assertTrue("分频比必须在 1–4 之间（更大就比 0.5 m 颗粒还细）：$ratio", ratio in 1.0..4.0)
    }

    @Test
    fun `高度场必须走整数分频_不许用绝对格号乘法`() {
        val body = functionBody("""float\s+tcReliefHeightAt\(""")
        assertTrue(
            "格号必须用整数乘法推进（`ivec3(fineBase) * int(SUBDIVISION)`），这是 `tcGrainAt` 的同一手法",
            body.contains("ivec3(fineBase) * int(SUBDIVISION)"),
        )
        assertTrue(
            "高度场不许走 `tcMacroAt`（绝对格号 × 系数在远端会跳格，噪声整片碎）",
            !body.contains("tcMacroAt"),
        )
    }

    @Test
    fun `位移方向必须反视线`() {
        val body = functionBody("""vec2\s+tcReliefMarch\(""")
        assertTrue(
            "每层位移必须是 `-vTangent × …`：凸起顶端在底面上的投影比顶端更远，采样点要远离眼睛",
            Regex("""vec2\s+stepOffset\s*=\s*-vTangent\s*\*""").containsMatchIn(body),
        )
        assertTrue("必须用视线仰角余弦做除数（`vz`）", body.contains("dot(v, n)"))
        assertTrue(
            "掠射时位移会发散，`vz` 必须有下限（否则纹理整片甩动）",
            Regex("""max\(dot\(v,\s*n\),\s*[0-9.]+\)""").containsMatchIn(body),
        )
    }

    @Test
    fun `位移必须按物理上限截断`() {
        val body = functionBody("""vec2\s+tcReliefMarch\(""")
        assertTrue(
            "返回值必须按 `TC_RELIEF_MAX_OFFSET_M` 截断",
            body.contains("TC_RELIEF_MAX_OFFSET_M"),
        )
        val maxOffset = floatConstant("TC_RELIEF_MAX_OFFSET_M")
        assertTrue("位移上限必须在 0.2–1.0 m：$maxOffset", maxOffset in 0.2..1.0)
    }

    @Test
    fun `步数与深度必须落在可见区间`() {
        val viewSteps = intConstant("TC_RELIEF_VIEW_STEPS")
        val shadowSteps = intConstant("TC_RELIEF_SHADOW_STEPS")
        // 4 步开始出现层状条带；8 步以上在 XR2 上不划算（每步 1 次 1 m 格噪声）。
        assertTrue("视线步数必须在 4–8：$viewSteps", viewSteps in 4..8)
        assertTrue("自阴影步数必须在 2–4：$shadowSteps", shadowSteps in 2..4)
        val depth = floatConstant("TC_RELIEF_DEPTH_M")
        // 碎石 / 沙脊的真实起伏是 3–10 cm；超过 15 cm 会读成"地形错位"。
        assertTrue("挤出深度必须在 0.03–0.15 m：$depth", depth in 0.03..0.15)
        val strength = floatConstant("TC_RELIEF_SHADOW_STRENGTH")
        assertTrue("遮蔽上限必须在 0.3–0.7（全黑读成洞）：$strength", strength in 0.3..0.7)
    }

    @Test
    fun `自阴影必须只压直射项_不压环境光`() {
        assertTrue(
            "光照必须写成 `ambient + TC_DIFFUSE * lambert * terrainShadow * reliefShadow`",
            Regex(
                """lightFactor\s*=\s*ambient\s*\+\s*TC_DIFFUSE\s*\*\s*lambert\s*\*\s*terrainShadow\s*\*\s*reliefShadow""",
            ).containsMatchIn(source()),
        )
        val body = functionBody("""float\s+tcReliefShadow\(""")
        assertTrue(
            "背光面必须早退（lambert 已处理，重复遮蔽会把暗面压成黑块）",
            Regex("""lightUp\s*<=\s*[0-9.]+""").containsMatchIn(body),
        )
    }

    @Test
    fun `位移与阴影都必须早退_权重为0时一次也不采样`() {
        val march = functionBody("""vec2\s+tcReliefMarch\(""")
        val shadow = functionBody("""float\s+tcReliefShadow\(""")
        assertTrue(
            "位移必须早退：`if (weight <= 0.002) return vec2(0.0);`",
            Regex("""weight\s*<=\s*0\.002""").containsMatchIn(march),
        )
        assertTrue(
            "阴影必须早退：`if (weight <= 0.002) return 1.0;`",
            Regex("""weight\s*<=\s*0\.002""").containsMatchIn(shadow),
        )
    }

    @Test
    fun `视差权重必须在无分支路径上算`() {
        val text = source()
        assertTrue(
            "1 m 格的带宽权重必须与其它八度并列、在无分支路径上算",
            text.contains("float reliefOctaveFade = tcOctaveFade(fragPos / TC_RELIEF_CELL_M);"),
        )
        val occurrences =
            Regex("""tcOctaveFade\(fragPos\s*/\s*TC_RELIEF_CELL_M\)""").findAll(text).count()
        assertEquals("`tcOctaveFade(…TC_RELIEF_CELL_M)` 只许出现一次（分支里再算就是 dFdx 未定义）", 1, occurrences)
        assertTrue(
            "分支里必须读那个已算好的权重",
            text.contains("float reliefWeight = nearContrast * reliefOctaveFade;"),
        )
    }

    @Test
    fun `细节采样点必须换成detailPos`() {
        val text = source()
        listOf(
            "detailPos / TC_PATCH_CELL_M" to "6 m 斑块",
            "detailPos / TC_DETAIL_CELL_FINE_M" to "2 m 脊线",
            "detailPos / TC_DETAIL_CELL_COARSE_M" to "8 m 假遮蔽",
            "tcGrainAt(detailFineBase, detailFineFraction, detailPos" to "0.5 m 颗粒",
        ).forEach { (needle, label) ->
            assertTrue("$label 必须用视差后的采样点：$needle", text.contains(needle))
        }
        assertTrue(
            "微法线也必须用视差后的采样点（否则法线与反照率不同源，光照对不上）",
            text.contains("detailFineFraction, detailPos, seed, fineOctaveFade"),
        )
    }

    @Test
    fun `切平面基必须与微法线同一条取轴规则`() {
        val body = functionBody("""void\s+tcTerrainTangent\(""")
        assertTrue(
            "辅助轴必须按 |n.y| 选（与 `tcPerturbNormal` 同一规则，避免叉积退化）",
            Regex("""abs\(n\.y\)\s*<\s*0\.[0-9]+""").containsMatchIn(body),
        )
        assertTrue("基向量必须是单位正交：normalize(cross(n, helper))", body.contains("normalize(cross(n, helper))"))
    }

    @Test
    fun `深度必须来自运行期倍率_且0时与关掉逐位相同`() {
        val text = source()
        assertTrue(
            "主函数必须有 `float reliefDepthScale` 形参（`surface relief` 的写入口）",
            Regex("""float\s+reliefDepthScale\s*(,|\))""").containsMatchIn(text),
        )
        assertTrue(
            "倍率必须夹到 0–2 再乘基准深度（越界会让位移超出物理上限）",
            Regex("""clamp\(reliefDepthScale,\s*0\.0,\s*2\.0\)""").containsMatchIn(text),
        )
        // 0 倍率必须走"权重 0"这条早退，而不是"步进 0 米的 5 次采样"：
        // 后者画面一样，但白花 5 次噪声；更重要的是基准帧要与 `DEBUG_RELIEF_OFF` 同形态。
        assertTrue(
            "深度 ≤0 时必须把权重置 0（两个函数各自的早退据此生效）",
            Regex("""reliefDepthM\s*<=\s*1e-5[\s\S]{0,80}reliefWeight\s*=\s*0\.0""").containsMatchIn(text),
        )
        // 两个函数都必须吃调用侧算好的同一个深度：一个用基准常量、另一个用倍率，
        // 会出现"位移按 X 算、阴影按 Y 算"的自相矛盾（画面上是阴影飘在错的高程上）。
        listOf("tcReliefMarch" to """vec2\s+tcReliefMarch\(""", "tcReliefShadow" to """float\s+tcReliefShadow\(""")
            .forEach { (name, signature) ->
                val match = Regex(signature).find(source())
                assertTrue("找不到函数 $name", match != null)
                val signatureText = source().substring(match!!.range.first, source().indexOf(')', match.range.first))
                assertTrue("$name 的形参里必须有 `float depthM`（深度只能由调用侧给）", signatureText.contains("float depthM"))
                assertTrue(
                    "$name 体内不许再直接乘 `TC_RELIEF_DEPTH_M`（会绕过倍率，A/B 就不是单变量了）",
                    !functionBody(signature).contains("TC_RELIEF_DEPTH_M"),
                )
            }
    }
}
