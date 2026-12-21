package com.spacetraveler.content

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「地表 Stage 的形态 = `Mixed`」这条口径的**文档一致性锁**（审查 R16，2026-12-05）。
 *
 * ## 为什么光改注释不够
 *
 * 缺陷形态不是代码错，而是**注释与代码相反**：代码里 `SURFACE_STAGE_STYLE = Mixed`
 * （有 2026-11-28 实测依据：`Full` 会关掉 `PortalBackgroundMode.PASSTHROUGH`，舱外门
 * `B2` 面看不见真实房间），但 7 处 KDoc / 帮助文本写成"出舱 = `Full`"。
 *
 * 这种错比代码错更危险：下一个人读到"出舱 = Full"，会把它当成**待修的不一致**去把代码
 * 改成 `Full`，然后透传失效、`B2` 面变纯黑，再从头查三天。所以这里把"文档不许再写
 * 出舱 = Full"做成构建期红灯。
 *
 * ## 锁什么、不锁什么
 *
 * - 锁：`EgressStageTransition` 的产品形态必须是 `Mixed`，且 [requestSurface] 用的就是它。
 * - 锁：main 源码里不许出现把"出舱 / 地表 Stage"和 `Full` 直接等价起来的旧句式
 *   （下面 [STALE_CLAIMS] 的逐条正则，命中即失败）。
 * - **不锁**：V1 探针路径（`HomePage.openSurfaceStage` 的默认值、`SurfaceStage` 的
 *   `SurfaceProbeScene`）确实用 `Full` —— 它验的是另一个问题（"Full 能不能画纯虚拟内容"），
 *   改成 `Mixed` 反而会让那条探针失去意义。
 */
class EgressStageStyleContractTest {

    /** 模块工作目录 = `app`。 */
    private val mainSources = File("src/main/java/com/spacetraveler")

    private fun read(relativePath: String): String {
        val file = File(mainSources, relativePath)
        assertTrue("找不到源码：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    @Test
    fun `产品出舱形态必须是 Mixed 且被实际使用`() {
        val source = read("content/EgressStageTransition.kt")

        assertTrue(
            "产品出舱形态不再是 Mixed —— `Full` 会关掉舱外门透传（B2 面看不见真实房间），" +
                "改回 Full 之前先读 changes/2026-12-02-surface-stage-mixed-product-style.md",
            source.contains("SURFACE_STAGE_STYLE = StageStyle.Mixed"),
        )
        assertTrue(
            "requestSurface 没有使用 SURFACE_STAGE_STYLE，形态又被写死成字面量了",
            source.contains("style = SURFACE_STAGE_STYLE"),
        )
        assertTrue(
            "回舱必须仍是 Mixed（舱内 = 真实房间，ADR-0004 §4）",
            source.contains("private val SURFACE_STAGE_STYLE"),
        )
    }

    @Test
    fun `main 源码里不许再写出舱等于 Full 的旧说法`() {
        val offenders =
            mainSources.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().withIndex()
                        .filter { (_, line) -> STALE_CLAIMS.any { it.containsMatchIn(line) } }
                        .map { (index, line) -> "${file.path}:${index + 1}  ${line.trim()}" }
                }
                .toList()

        assertTrue(
            "这些行把「出舱 / 地表 Stage」写成了 `Full`，而产品形态是 `Mixed`（R16 复发）：\n" +
                offenders.joinToString("\n") +
                "\n提示：产品出舱 = Mixed（SURFACE_STAGE_STYLE）；只有 V1 探针固定用 Full。",
            offenders.isEmpty(),
        )
    }

    private companion object {
        /**
         * 旧句式逐条列出，而不是"含 `Full` 且含 `出舱`"那种粗判：
         * 后者会把正确的解释句（"`Full` 会关掉透传，所以出舱不能用它"）一起判红。
         */
        val STALE_CLAIMS: List<Regex> =
            listOf(
                Regex("""出舱\s*=\s*`?Full"""),
                Regex("""地表 Stage（`?Full`?）"""),
                Regex("""openStage\(SURFACE_STAGE_ID, Full\)"""),
                Regex("""openStage\(Full\)"""),
                Regex("""交给地表 Stage（Full）"""),
                Regex("""要求地表是 `?Full`?"""),
                Regex("""出舱路径`?[^。\n]*`StageStyle\.Full`?"""),
            )
    }
}
