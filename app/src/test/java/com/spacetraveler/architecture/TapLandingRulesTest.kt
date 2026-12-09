package com.spacetraveler.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 落点判定与悬停链的**隔离闸**（规则见 [TapLandingRules]，BUG-0307 H5）。
 *
 * 与其它架构闸同一约定：Gradle 的模块工作目录是 `app`。
 */
class TapLandingRulesTest {

    private val sourceRoot = File("src/main/java/com/spacetraveler")

    @Test
    fun `落点链不读悬停射线与悬停行`() {
        val problems = TapLandingRules.violations(sourceRoot)
        assertTrue(
            "落点链被判据拒绝：\n" + problems.joinToString("\n") { "  - $it" } +
                "\n  ⇒ 点击落点只认平台 SpatialTapValue；悬停射线只做反馈",
            problems.isEmpty(),
        )
    }
}
