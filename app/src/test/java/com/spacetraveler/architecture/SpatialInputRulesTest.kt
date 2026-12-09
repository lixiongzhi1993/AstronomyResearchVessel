package com.spacetraveler.architecture

import com.spacetraveler.interaction.InteractiveSurfaceCatalog
import com.spacetraveler.interaction.SurfaceStatus
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 标准空间输入准入闸的**执行体**（规则见 [SpatialInputRules]）。
 *
 * 与 [HostBudgetTest] 同一约定：Gradle 的模块工作目录是 `app`。
 */
class SpatialInputRulesTest {

    private val sourceRoot = File("src/main/java/com/spacetraveler")

    @Test
    fun `每块自绘可点面都按标准链路接入`() {
        val problems = SpatialInputRules.violations(sourceRoot)
        assertTrue(
            "标准空间输入准入闸未通过：\n" + problems.joinToString("\n") { "  - $it" } +
                "\n  ⇒ 规则见 SpatialInputRules / docs/design/interaction-standard.md",
            problems.isEmpty(),
        )
    }

    @Test
    fun `欠账表里不允许出现不存在的状态`() {
        // 每种**在用**的状态至少有一条登记：否则某个分支的判据会静默失效（没人会注意到它从没跑过）。
        //
        // `PENDING` 是唯一允许为空的状态：它表示"还欠着"，欠账预算 `PENDING_MAX` 降到 0
        // 之后为空是**好事**（2026-12-08 四屏接通后就是 0）。但一旦有人把预算调回 >0，
        // 就必须真的存在欠账行，否则"欠账上限"这条判据再也不会被触发。
        val used = InteractiveSurfaceCatalog.entries.map { it.status }.toSet()
        val required =
            if (InteractiveSurfaceCatalog.PENDING_MAX > 0) {
                SurfaceStatus.entries.toSet()
            } else {
                SurfaceStatus.entries.toSet() - SurfaceStatus.PENDING
            }
        assertTrue(
            "欠账表缺少状态：${required.filter { it !in used }}",
            used.containsAll(required),
        )
    }

    @Test
    fun `每行的 surfaceId 都是点分小写命名`() {
        // id 会进日志与调试通道，格式统一才 grep 得到
        val bad = InteractiveSurfaceCatalog.entries.filterNot { entry ->
            entry.surfaceId.matches(Regex("[a-z][a-z0-9]*(\\.[a-z0-9]+)+"))
        }
        assertTrue("surfaceId 命名不合规范（应形如 media.bar.immersive）：${bad.map { it.surfaceId }}", bad.isEmpty())
    }
}
