package com.spacetraveler.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **点击申报类型不许写错**（BUG-0325）。
 *
 * 规则与理由见 [ClickSourceDeclarationRules]；这里只负责"扫文本、报违规"。
 * 用静态闸而不是行为测试：出错点在"注入时申报了哪种类型"，而注入器依赖平台
 * `ControllerTrackingProvider`（JVM 里构造不出来），行为测试在纯 JVM 上跑不到这一层。
 */
class ClickSourceDeclarationRulesTest {

    /** 与 [LayeringContractTest] / [HostBudgetTest] 同一约定：Gradle 的模块工作目录是 `app`。 */
    private val sourceRoot = File("src/main/java/com/spacetraveler")

    @Test
    fun `手部捏合申报 DIRECT_PINCH 且消费侧不写死类型`() {
        val problems = ClickSourceDeclarationRules.violations(sourceRoot)
        assertTrue(
            "点击申报违规：\n" + problems.joinToString("\n"),
            problems.isEmpty(),
        )
    }
}
