package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GLSL ES 保留字守卫：着色器源码里不许拿保留字当标识符。
 *
 * ## 为什么需要这条锁（BUG-0124 复现 #2，2026-11-27）
 *
 * W1 的云塔高函数里写了 `float sample = psValueNoise(...)`。`sample` 是 GLSL ES 的保留字，
 * 材质编译直接失败 —— 而 `spatialbundle pack` 对单个材质编译失败是**静默跳过**：
 * 退出码 0、构建日志（默认级别）零输出，`editor-asset.bundle` 里少了
 * `PlanetSurfaceScene/Root/PlanetSurfaceLite/PlanetSurfaceLiteMaterial`，
 * 运行时才报 `NO_ENTRY: No entry for path: …`，探针整条路径退化成 CPU 光栅。
 *
 * 这一类错误在 JVM 单测里**完全可以拦住**：不需要跑打包工具，只要把源文件里的标识符扫一遍。
 * 所以复现到第 2 次就必须补这条锁（见 `bug-knowledge-base.mdc` §三）。
 *
 * ## 判据边界
 *
 * - 扫描范围 = `editor-asset/src/main/res3d` 下**全部** `.glsl`（2026-11-29 起；此前只扫两份
 *   `planetSurface*.glsl`，于是 `cloudDome.glsl` 带 BOM 时没人拦，见 BUG-0124 复现 #3）。
 * - 另有一条纯字节判据：源码不许带 UTF-8 BOM。
 * - 只扫**去掉注释后**的代码：注释里写 `sample` 是允许的（本文件自己就有）。
 * - 按整词匹配：`samples` / `resample` / `sampler2D` 不算命中（`sampler2D` 是合法类型）。
 * - 明确**不在表里**的词是 GLSL ES 3.0 的合法内置（`texture`、`layout`、`centroid`、
 *   `flat`、`smooth`、`in`、`out`、`inout` 等），不能用"看起来像关键字"当判据。
 */
class GlslReservedWordTest {

    /**
     * 全部着色器源码所在的目录（相对 `app/` 模块的工作目录）。
     *
     * 2026-11-29 从"两份写死的 `planetSurface*.glsl`"改成**整目录递归**：
     * BUG-0124 复现 #3 的触发文件是 `cloudDome.glsl`，写死的两份 glob 根本不扫它。
     */
    private val shaderRoot = File("../editor-asset/src/main/res3d")

    /** 当前仓库里的全部 `.glsl`（按路径排序，报错时稳定可读）。 */
    private fun allGlslFiles(): List<File> =
        shaderRoot
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".glsl") }
            .sortedBy { it.absolutePath }
            .toList()

    /**
     * GLSL ES 规范里**保留但不可用**的词（3.00 / 3.10 的 reserved keywords 并集）。
     *
     * 只放"拿它当变量名一定编译失败"的词。像 `texture` / `layout` 这种 3.0 里已合法化的
     * 内置函数名不在表里 —— 把它们加进来只会逼后来的人改无害的代码。
     *
     * `sample` 是本次踩到的那个（BUG-0124 #2），放第一个便于对照。
     */
    private val reservedWords =
        listOf(
            "sample",
            "input",
            "output",
            "filter",
            "partition",
            "active",
            "superp",
            "common",
            "resource",
            "patch",
            "subroutine",
            "interface",
            "precise",
            "half",
            "fixed",
            "sizeof",
            "cast",
            "namespace",
            "using",
            "case",
            "default",
            "switch",
            "unsigned",
            "template",
            "this",
            "packed",
            "goto",
            "inline",
            "noinline",
            "volatile",
            "public",
            "static",
            "extern",
            "external",
            "long",
            "short",
            "double",
            "asm",
            "typedef",
            "enum",
            "union",
        )

    /** 全部源码里都不许出现保留字标识符。 */
    @Test
    fun `全部着色器都不用 GLSL 保留字当标识符`() {
        val files = allGlslFiles()
        assertTrue("没找到任何 .glsl，目录判据写错了：${shaderRoot.absolutePath}", files.size >= 8)
        for (file in files) {
            val code = stripComments(file.readText())
            val hits = reservedWordHits(code, reservedWords)
            assertTrue(
                "${file.name} 用了 GLSL ES 保留字当标识符：$hits" +
                    "（`spatialbundle pack` 会静默丢掉这个材质，运行时才报 NO_ENTRY，见 BUG-0124）",
                hits.isEmpty(),
            )
        }
    }

    /**
     * 全部着色器源码都不许带 UTF-8 BOM。
     *
     * BOM 是 BUG-0124 的**第一种**触发条件（#1 2026-11-17），2026-11-29 又踩了一次（#3）：
     * 脚本重写 `.glsl` 时默认带 BOM，`spatialbundle pack` 对这份材质静默跳过，
     * 天空穹顶回退成常量色。判据是纯字节事实，比"打包后看体积"早得多、也便宜得多。
     */
    @Test
    fun `全部着色器源码都不带 UTF-8 BOM`() {
        val files = allGlslFiles()
        assertTrue("没找到任何 .glsl，目录判据写错了：${shaderRoot.absolutePath}", files.size >= 8)
        for (file in files) {
            val head = file.readBytes().take(3)
            assertTrue(
                "${file.name} 带 UTF-8 BOM（$head）—— 打包会静默丢掉这个材质（BUG-0124 #1 / #3）",
                !hasUtf8Bom(head),
            )
        }
    }

    /** BOM 判据本身的自检：前三个字节是 `EF BB BF` 才算带 BOM。 */
    @Test
    fun `BOM 判据只认前三字节 EF BB BF`() {
        assertTrue(hasUtf8Bom(listOf(0xEF, 0xBB, 0xBF).map { it.toByte() }))
        assertTrue(!hasUtf8Bom(listOf(0x23, 0x76, 0x65).map { it.toByte() })) // "#ve"
        assertTrue(!hasUtf8Bom(listOf(0xEF, 0xBB).map { it.toByte() })) // 太短
    }

    /**
     * 扫描器本身的双向自检。
     *
     * 只锁"两份源码当前干净"是不够的：扫描器一旦被改成恒返回空（例如把正则写错成
     * `\b(sample)+$`），上面那条测试会永远通过 —— 这正是 BUG-0124 那类"守卫看起来在、
     * 实际没拦"的形态。
     */
    @Test
    fun `保留字扫描器能命中代码并放过注释与更长标识符`() {
        val snippet =
            """
            // 注释里写 sample 是允许的
            /* 块注释里的 filter 也不算 */
            float sample = 1.0;          // ← 必须命中
            float samples = 2.0;         // ← 不是整词，不命中
            vec4 resample = vec4(0.0);   // ← 不命中
            sampler2D tex;               // ← 合法类型，不命中
            """.trimIndent()
        val hits = reservedWordHits(stripComments(snippet), reservedWords)
        assertEquals("只应命中代码里那一个 `sample`，实际 $hits", listOf("sample:3"), hits)
    }

    /**
     * UTF-8 BOM 判据：源文件前三个字节是否为 `EF BB BF`。
     *
     * @param head 文件的前若干字节（至少 3 个才能判定）
     * @return true = 带 BOM
     */
    private fun hasUtf8Bom(head: List<Byte>): Boolean =
        head.size >= 3 &&
            head[0] == 0xEF.toByte() &&
            head[1] == 0xBB.toByte() &&
            head[2] == 0xBF.toByte()

    /**
     * 去掉 `//` 行注释与 `/* */` 块注释（字符串字面量在这两份着色器里没有，不处理）。
     *
     * @param source 原始源码
     * @return 注释被替换成空格的代码（保留行号）
     */
    private fun stripComments(source: String): String =
        source
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)) { match ->
                match.value.replace(Regex("[^\n]"), " ")
            }
            .replace(Regex("""//[^\n]*""")) { match -> " ".repeat(match.value.length) }

    /**
     * 扫出代码里把保留字当标识符的地方。
     *
     * @param code 已去注释的源码
     * @param words 保留字表
     * @return `词:行号` 列表（按出现顺序），空 = 干净
     */
    private fun reservedWordHits(code: String, words: List<String>): List<String> {
        val hits = mutableListOf<String>()
        for (word in words) {
            for (match in Regex("""\b${Regex.escape(word)}\b""").findAll(code)) {
                val line = code.count { it == '\n' } - code.drop(match.range.first).count { it == '\n' } + 1
                hits += "$word:$line"
            }
        }
        return hits
    }
}
