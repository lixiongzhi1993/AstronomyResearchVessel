package com.spacetraveler.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 测试代码标签闸（规则见 [TestCodeTagRules] 与 `.cursor/rules/test-code-tag.mdc`）。
 *
 * 与其它架构闸同一约定：Gradle 的模块工作目录是 `app`。
 */
class TestCodeTagRulesTest {

    private val appRoot = File(".")

    /** 真实源码必须通过：main 里目前一个 `*ForTest` 都没有（规则 §五 的基线）。 */
    @Test
    fun `main 与 debug 变体的测试接缝都带标签`() {
        val problems = TestCodeTagRules.violations(appRoot)
        assertTrue(
            "测试代码标签闸被突破：\n" + problems.joinToString("\n") { "  - $it" } +
                "\n  ⇒ 见 .cursor/rules/test-code-tag.mdc：能搬进 src/test 的就搬走；搬不走的写 T-TEST 三要素",
            problems.isEmpty(),
        )
    }

    /** 不加标签的接缝必须被拦下（这条闸不能是"怎么都通过"）。 */
    @Test
    fun `main 里无标签的 ForTest 声明会被拦下`() {
        val root = tempApp()
        try {
            write(root, "src/main/java/com/spacetraveler/demo/Demo.kt", "fun resetDemoCacheForTest() = Unit\n")
            val problems = TestCodeTagRules.violations(root)
            assertTrue(
                "无标签接缝没有被拦：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("resetDemoCacheForTest") && it.contains(TestCodeTagRules.TAG) },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 打了标签就不该红（否则作者只会去删接缝、不写标签）。 */
    @Test
    fun `带标签的 ForTest 声明通过`() {
        val root = tempApp()
        try {
            write(
                root,
                "src/main/java/com/spacetraveler/demo/Demo.kt",
                """
                /**
                 * 清掉进程级缓存。
                 *
                 * T-TEST：缓存是 object 里的静态状态，只有声明在它旁边才能清 · 两个用例在用 · 缓存改成实例字段后可删
                 */
                fun resetDemoCacheForTest() = Unit
                """.trimIndent(),
            )
            val problems = TestCodeTagRules.violations(root)
            assertTrue(
                "带标签的接缝被误报：\n" + problems.joinToString("\n") { "  - $it" },
                problems.isEmpty(),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 产品路径引用接缝必须被拦下 —— 这是"为测试存在"变成"为产品存在"的那一步。 */
    @Test
    fun `产品代码引用 ForTest 会被拦下`() {
        val root = tempApp()
        try {
            write(
                root,
                "src/main/java/com/spacetraveler/demo/Demo.kt",
                """
                /**
                 * T-TEST：静态缓存只能在这里清 · 用例 · 改实例后可删
                 */
                fun resetDemoCacheForTest() = Unit
                """.trimIndent(),
            )
            write(
                root,
                "src/main/java/com/spacetraveler/demo/Host.kt",
                "fun boot() { resetDemoCacheForTest() }\n",
            )
            val problems = TestCodeTagRules.violations(root)
            assertTrue(
                "产品路径引用接缝没有被拦：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("Host.kt") && it.contains("resetDemoCacheForTest") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 变体目录（`src/debug/java`）里的源文件必须自带标签。 */
    @Test
    fun `debug 变体里的源文件必须有标签`() {
        val root = tempApp()
        try {
            write(root, "src/debug/java/com/spacetraveler/demo/DebugOnly.kt", "fun debugHelper() = Unit\n")
            val problems = TestCodeTagRules.violations(root)
            assertTrue(
                "变体源文件没标标签却没被拦：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("DebugOnly.kt") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun tempApp(): File =
        File.createTempFile("test-code-tag-", "").let { probe ->
            probe.delete()
            probe.mkdirs()
            // 闸把"main 源码目录不存在"当成失效信号，所以夹具里必须建出这个目录
            File(probe, "src/main/java").mkdirs()
            probe
        }

    private fun write(appRoot: File, relative: String, text: String) {
        val file = File(appRoot, relative)
        file.parentFile?.mkdirs()
        file.writeText(text)
    }
}
