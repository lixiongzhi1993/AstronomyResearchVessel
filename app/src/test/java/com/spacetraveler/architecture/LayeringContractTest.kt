package com.spacetraveler.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **分层契约的自动锁**（审查 R9 / R13，2026-12-05）。
 *
 * ## 为什么要有它
 *
 * 2026-12-05 的全项目审查发现 `ADR-0025` 写明的"`universe` 与 `surface` 不得互相 import"
 * **已经回潮**（`universe` 1 个文件、`surface` 6 个文件）。原因不是有人故意违反，而是
 * "跨域共享量该放哪"没写进规则，于是 `fnv1a64` / `smoothstep` / `SunAngularSize`
 * 每次都被顺手放回 `universe`。
 *
 * 光靠文档拦不住回潮，所以规则落成数据表（[LayeringRules]）+ 一个只读源码文本的扫描器
 * （[LayeringAudit]），由本测试消费。没有任何 SDK 依赖，`:app:testDebugUnitTest` 即可运行。
 *
 * ## 与"6 个方法各锁一条边"的旧版差别
 *
 * | 旧版 | 现在 |
 * | --- | --- |
 * | 每条方向一个 `@Test`，新增规则要复制方法 | 规则是表里的一行，检查逻辑只有一份 |
 * | 只锁 5 条已修好的方向 | 另加 5 条硬方向、8 条冻结边、5 个叶子包、18 个零 SDK 包、16 个 adapter 例外包 |
 * | 已越界的方向完全无人管（`surface ↔ porthole` 等） | **冻结在册**：新增越界会红，修好不销账也会红 |
 */
class LayeringContractTest {

    /** 主源码根（Gradle 的模块工作目录是 `app`）。 */
    private val sourceRoot = File("src/main/java/com/spacetraveler")

    private val audit = LayeringAudit(sourceRoot)

    /** 把命中列表拼成一段可读的失败信息。 */
    private fun explain(header: String, lines: List<String>): String =
        if (lines.isEmpty()) "" else "$header\n" + lines.joinToString("\n") { "  $it" }

    @Test
    fun `禁止方向一条都不许出现`() {
        val violations =
            LayeringRules.forbiddenEdges.flatMap { rule ->
                audit.edgesOf(rule.from, rule.to).map { edge ->
                    "${rule.from} → ${rule.to}：${edge.file}（${edge.importLine}）\n      依据：${rule.reason}"
                }
            }
        assertTrue(
            explain("存在被禁止的跨包依赖（分层倒置 / 已拍板的解耦被回潮）：", violations),
            violations.isEmpty(),
        )
    }

    @Test
    fun `冻结的越界只许减少不许增加`() {
        val grown = mutableListOf<String>()
        val healed = mutableListOf<String>()
        LayeringRules.frozenEdges.forEach { rule ->
            val actual = audit.edgesOf(rule.from, rule.to).map { it.file }.toSet()
            (actual - rule.files).forEach { file ->
                grown += "${rule.from} → ${rule.to}：$file 新增越界（未在 LayeringRules.frozenEdges 登记）\n" +
                    "      依据：${rule.reason}"
            }
            (rule.files - actual).forEach { file ->
                healed += "${rule.from} → ${rule.to}：$file 已不再越界 —— 请把这一行从 " +
                    "LayeringRules.frozenEdges 删除（债务表不许过期）"
            }
        }
        assertTrue(
            explain("冻结债务表与实际不符：", grown + healed),
            grown.isEmpty() && healed.isEmpty(),
        )
    }

    @Test
    fun `叶子包不得 import 任何项目包`() {
        val violations =
            LayeringRules.leafPackages.flatMap { leaf ->
                audit.edgesToAnyProjectPackage(leaf.name).map { edge ->
                    "${leaf.name}：${edge.file} → ${edge.importLine}\n      依据：${leaf.reason}"
                }
            }
        assertTrue(explain("叶子包出现项目内依赖：", violations), violations.isEmpty())
    }

    @Test
    fun `受限包只许依赖白名单内的包`() {
        val violations =
            LayeringRules.restrictedPackages.flatMap { restricted ->
                audit.edgesToOthers(restricted.name, restricted.allowed).map { edge ->
                    "${restricted.name}：${edge.file} → ${edge.importLine}\n      依据：${restricted.reason}"
                }
            }
        assertTrue(explain("受限包越界依赖：", violations), violations.isEmpty())
    }

    @Test
    fun `领域包不得 import 平台 SDK`() {
        val violations =
            LayeringRules.sdkFreePackages.flatMap { rule ->
                audit.sdkFiles(rule.name).map { file ->
                    "${rule.name}：$file 出现 import com.pico.*\n      依据：${rule.reason}"
                }
            }
        assertTrue(explain("领域 / 纯逻辑包出现 SDK 依赖：", violations), violations.isEmpty())
    }

    @Test
    fun `渲染包的非 adapter 文件不得 import 平台 SDK`() {
        val violations =
            LayeringRules.sdkFreeOutsideAdapter.flatMap { rule ->
                audit.sdkFiles(rule.name, onlyOutsideAdapter = true).map { file ->
                    "${rule.name}：$file 在 adapter/ 之外出现 import com.pico.*\n      依据：${rule.reason}"
                }
            }
        assertTrue(explain("渲染包的领域文件混入 SDK：", violations), violations.isEmpty())
    }

    @Test
    fun `universe 的非 adapter 文件不得 import 平台 SDK`() {
        // R17（2026-12-05）：`universe` 从"冻结 20 个文件的 SDK 债务"升级成硬规则 ——
        // 那 20 个文件（mesh / 贴图 / 探针 / 天体圆盘）已全部搬进 `universe/adapter/`，
        // 根目录只剩纯领域（星表、布局、颜色、可见性判定）。
        assertTrue(
            "universe 根目录又出现了 SDK 依赖（R17）：" +
                audit.sdkFiles("universe", onlyOutsideAdapter = true).joinToString(", "),
            audit.sdkFiles("universe", onlyOutsideAdapter = true).isEmpty(),
        )
    }

    @Test
    fun `universe 仍可以向下依赖 celestial`() {
        // 反向断言：规则不是"禁止一切跨包"，而是"只允许向下"。
        // 若这条变成空集，说明有人把共享量又搬回 universe 了，前几条也该跟着看。
        val hits = audit.edgesOf("universe", "celestial")
        assertTrue(
            "universe 应该通过 celestial 拿天体外观 / 测光量；一条都没有说明分层可能被改坏了",
            hits.isNotEmpty(),
        )
    }
}
