package com.spacetraveler.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **组合根 / 巨类的规模棘轮**（审查 R1 / R3，2026-12-05）。
 *
 * 规则与理由见 [HostBudgetRules]；这里只负责"量出来、对上去"。
 *
 * 为什么是单测而不是 review 文档里的一个数字：
 * 审查文档只会在下一次审查时被读一次，而这类文件是**每次加功能都会碰**的。
 * 只有构建期红灯能让"顺手再加一个字段"变成一次有意识的决定。
 *
 * 只读源码文本，不编译、不加载类，`:app:testDebugUnitTest` 里毫秒级跑完。
 */
class HostBudgetTest {

    /** 与 [LayeringContractTest] 同一约定：Gradle 的模块工作目录是 `app`。 */
    private val sourceRoot = File("src/main/java/com/spacetraveler")

    @Test
    fun `巨类的结构规模只许下降`() {
        val grown = mutableListOf<String>()
        val stale = mutableListOf<String>()

        HostBudgetRules.budgets.forEach { budget ->
            val file = File(sourceRoot, budget.file)
            assertTrue(
                "预算表里的文件不存在：${budget.file}（改名 / 删除请同步 HostBudgetRules.budgets）",
                file.isFile,
            )
            val measured = measure(file)
            val header =
                "${budget.file}（实测 ${measured.lines} 行）\n" +
                    "      为什么允许这么大：${budget.reason}\n" +
                    "      下一刀：${budget.nextSlice}"

            val metrics = metrics(measured.shape, budget.shape)
            val over = metrics.filter { it.actual > it.expected }
            if (over.isNotEmpty()) {
                grown += header
                grown += over.map { "      超预算：${it.describe()}" }
                grown +=
                    "      ⇒ 请把这块逻辑搬进新文件；确实必须留在这里，就在 HostBudgetRules 里" +
                        "上调数字并写清理由（评审可见）"
            }

            val under = metrics.filter { it.actual < it.expected }
            if (under.isNotEmpty()) {
                stale += header
                stale += under.map { "      已下降：${it.describe()}" }
                stale +=
                    "      ⇒ 把 HostBudgetRules 里这一行的数字改成实测值，" +
                        "并同步 measuredOn / nextSlice（债务表不许过期）"
            }
        }

        assertTrue(
            "结构规模与预算表不符：\n" + (grown + stale).joinToString("\n"),
            grown.isEmpty() && stale.isEmpty(),
        )
    }

    /** 一项结构指标：实测值 vs 预算值。 */
    private data class Metric(val name: String, val actual: Int, val expected: Int) {
        /** 失败信息里的一行；实测与预算同时出现，避免读的人回头再数一遍。 */
        fun describe(): String = "$name 实测 $actual / 预算 $expected"
    }

    /** 四项指标按固定顺序对齐 [HostBudgetRules.Shape] 的字段。 */
    private fun metrics(actual: HostBudgetRules.Shape, expected: HostBudgetRules.Shape): List<Metric> =
        listOf(
            Metric("import 行", actual.importLines, expected.importLines),
            Metric("可变字段", actual.mutableFields, expected.mutableFields),
            Metric("函数", actual.functions, expected.functions),
            Metric("一级包", actual.packages, expected.packages),
        )

    /** 实测值 + 行数；行数只进信息，不参与比较（理由见 [HostBudgetRules]）。 */
    private data class Measured(val shape: HostBudgetRules.Shape, val lines: Int)

    /**
     * 计量口径自己的锁。
     *
     * 闸的失效方式不是"算错一个数字"，而是**正则不再匹配**（例如有人改成 `val` 声明、
     * 或加了 `lateinit` 前缀）——那时四个指标会静默变成 0，预算永远"通过"，
     * 谁也不知道闸已经没了。所以用一个最小合成文件把四条口径逐条钉住。
     */
    @Test
    fun `计量口径自己也要有锁`() {
        val probe =
            """
            package com.spacetraveler.probe

            import com.spacetraveler.math.Vec3 as Alias
            import com.pico.spatial.core.ecs.Entity
            import com.spacetraveler.hud.HudPanelSpec

            class Probe {
                private var plainField = 0
                internal lateinit var lazyField: String
                var unmarkedField = 1
                private val valueField = 0

                fun plain() = Unit

                suspend fun lazyStep() = Unit

                override fun toString(): String = ""

                private fun hidden() {
                    var local = 0
                }
            }
            """.trimIndent()

        val file = File.createTempFile("host-budget-probe", ".kt")
        try {
            file.writeText(probe)
            assertEquals(
                "口径变了：import 行 3（含别名，不含 com.pico）/ 变量 2（含 lateinit，不含 val 与局部 var）" +
                    " / 函数 4（含 suspend 与 override）/ 项目包 2（math + hud）",
                HostBudgetRules.Shape(importLines = 3, mutableFields = 2, functions = 4, packages = 2),
                measure(file).shape,
            )
        } finally {
            file.delete()
        }
    }

    /**
     * 量一份文件的结构规模。
     *
     * @param file 源码文件（UTF-8，可能带 BOM —— [File.readText] 默认按 UTF-8 解码，
     *   BOM 只影响首行的第一个字符，不影响这里的任何一条正则）
     */
    private fun measure(file: File): Measured {
        val text = file.readText()
        val lines = text.lines()
        val importLines = lines.filter { it.startsWith("import ") }
        val projectPackages =
            importLines.mapNotNull { line ->
                PROJECT_PACKAGE_IMPORT.find(line)?.groupValues?.get(1)
            }.toSet()
        return Measured(
            shape =
                HostBudgetRules.Shape(
                    importLines = importLines.size,
                    mutableFields = MUTABLE_FIELD.findAll(text).count(),
                    functions = FUNCTION.findAll(text).count(),
                    packages = projectPackages.size,
                ),
            lines = lines.size,
        )
    }

    private companion object {
        /** `import com.spacetraveler.<pkg>...` 里的 `<pkg>`。 */
        val PROJECT_PACKAGE_IMPORT = Regex("""^import\s+com\.spacetraveler\.(\w+)""")

        /** 带可见性修饰符的 `var`：字段的写法；局部变量不写修饰符，所以不会误计。 */
        val MUTABLE_FIELD =
            Regex("""^\s*(?:private|internal|protected)\s+(?:lateinit\s+)?var\s""", RegexOption.MULTILINE)

        /** `fun ` 声明行，允许常见修饰符前缀（含 `override` / `suspend` / `inline`）。 */
        val FUNCTION =
            Regex(
                """^\s*(?:(?:private|internal|public|protected|open|override|suspend|inline|operator|tailrec|infix|abstract)\s+)*fun\s""",
                RegexOption.MULTILINE,
            )
    }
}
