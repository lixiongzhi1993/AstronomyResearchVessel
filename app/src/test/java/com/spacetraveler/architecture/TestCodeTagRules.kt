package com.spacetraveler.architecture

import java.io.File

/**
 * **测试代码标签闸**（规则见 `.cursor/rules/test-code-tag.mdc`）。
 *
 * ## 为什么需要它
 *
 * `app/src/test` 里已有 722 个文件，而 `app/src/main` 里有二十多个万行级宿主。
 * 测试要能测就得有接缝（重置进程级缓存、注入假 provider、固定种子），接缝一旦留在 main
 * 又没标记，半年后没人分得清"这段是测试脚手架还是产品能力" —— 只能靠 git blame 考古。
 *
 * 本闸只挡三件**能被文本判断**的事：
 *
 * | # | 判据 | 为什么 |
 * | --- | --- | --- |
 * | 1 | main 里 `*ForTest` 声明的 KDoc 必须带 `T-TEST` | 没有标签的接缝 = 无法判断能否删 |
 * | 2 | 该名字不得出现在 main 的**其它**文件里 | 产品代码一旦调用它，"为测试存在"就变成"为产品存在" |
 * | 3 | `app/src/debug` 里的源文件必须带 `T-TEST` | 变体目录里只该放测试 / 调试专用物，标出来才知道放了什么 |
 *
 * **挡不住**的（靠人审查）：把 `private` 改 `internal`、把 `val` 改 `var` 只为让测试能改；
 * 为了测试通过去放宽产品容差；把期望值抄成产品常量。这些没有可靠的文本判据。
 *
 * 只读文本、不编译，毫秒级跑完。
 */
object TestCodeTagRules {

    /** 测试接缝的命名后缀：main 里出现它，就必须是打了标签的例外。 */
    const val SEAM_SUFFIX = "ForTest"

    /** 标签词（规则 §零）：全大写、连字符，`rg 'T-TEST'` 一次找全。 */
    const val TAG = "T-TEST"

    /** main 源码根（相对 `app`）。 */
    private const val MAIN_SOURCE = "src/main/java"

    /** 变体源码根（相对 `app`）：这里的源文件默认就是测试 / 调试专用。 */
    private const val DEBUG_SOURCE = "src/debug/java"

    /**
     * 扫一遍 main 与 debug 变体，返回所有违规（空 = 通过）。
     *
     * @param appRoot Gradle 模块工作目录下的 `app` 目录
     */
    fun violations(appRoot: File): List<String> {
        val problems = mutableListOf<String>()
        val mainRoot = File(appRoot, MAIN_SOURCE)
        if (!mainRoot.isDirectory) {
            return listOf("main 源码目录不存在：${mainRoot.path} —— 闸失效前请先修路径（否则这条闸静默变绿）")
        }
        val mainFiles = mainRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val texts = mainFiles.associateWith { it.readText() }

        // ① 每个 *ForTest 声明必须先有标签
        texts.forEach { (file, text) ->
            seamsIn(text).forEach { seam ->
                if (!hasTag(text, seam.first)) {
                    problems +=
                        "${relative(mainRoot, file)}:${seam.second} 的 `*ForTest` 声明 `${seam.first}` 没有 `T-TEST` 标签 —— " +
                            "标签要写清「为什么必须在 main · 谁在用 · 什么条件下可以删」；" +
                            "能整段搬进 `src/test` 的就搬走，不要留在 main"
                }
            }
        }

        // ② 接缝不许被 main 的其它文件引用
        texts.forEach { (file, text) ->
            seamsIn(text).forEach { seam ->
                val name = seam.first
                val others =
                    texts.filterKeys { it != file }.filterValues { other ->
                        Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(other)
                    }
                others.keys.forEach { other ->
                    problems +=
                        "${relative(mainRoot, other)} 引用了测试接缝 `$name`（声明在 ${relative(mainRoot, file)}）—— " +
                            "产品路径不得调用 `*ForTest`；要复用就把真正的产品能力抽出来，而不是共用测试入口"
                }
            }
        }

        // ③ 变体目录里的源文件必须自带标签
        val debugRoot = File(appRoot, DEBUG_SOURCE)
        if (debugRoot.isDirectory) {
            debugRoot.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val head = file.readText().lineSequence().take(3).joinToString("\n")
                    if (!head.contains(TAG)) {
                        problems +=
                            "${relative(debugRoot, file)} 在 debug 变体里，但文件头 3 行没有 `$TAG` —— " +
                                "变体目录只该放测试 / 调试专用物，标出来才知道放了什么、能不能跟着 release 走"
                    }
                }
        }
        return problems
    }

    /**
     * 找出一份源码里的 `*ForTest` 声明。
     *
     * 只认声明位（`fun` / `val` / `var` / `class` / `object` 后面紧跟名字），
     * 注释里提到名字不算 —— 否则"注释解释某接缝"会被误报。
     *
     * @return `(名字, 行号)` 列表；行号从 1 开始
     */
    private fun seamsIn(text: String): List<Pair<String, Int>> {
        val pattern = Regex("""\b(?:fun|val|var|class|object)\s+(?:<[^>]+>\s+)?(\w*$SEAM_SUFFIX)\b""")
        return pattern.findAll(text).map { match ->
            val line = text.take(match.range.first).count { it == '\n' } + 1
            match.groupValues[1] to line
        }.toList()
    }

    /**
     * 声明的 KDoc 里是否带标签。
     *
     * 取"声明之前最近一段连续注释"：从声明位置往前找到最近的空行，中间出现 `T-TEST` 即算。
     * 这样文件头标签不会替某一个具体声明顶包（文件头与声明之间有包名 / import / 空行）。
     *
     * @param name 声明名（用于定位；同名声明只取第一处，够用）
     */
    private fun hasTag(text: String, name: String): Boolean {
        val match = Regex("""\b(?:fun|val|var|class|object)\s+(?:<[^>]+>\s+)?${Regex.escape(name)}\b""")
            .find(text) ?: return false
        val before = text.substring(0, match.range.first)
        val chunkStart = before.lastIndexOf("\n\n").let { if (it < 0) 0 else it }
        return before.substring(chunkStart).contains(TAG)
    }

    /** 相对于被扫描根目录的路径（报告里用 `com/spacetraveler/...` 这种写法）。 */
    private fun relative(root: File, file: File): String = file.relativeTo(root).invariantSeparatorsPath
}
