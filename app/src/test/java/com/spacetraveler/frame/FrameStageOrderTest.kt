package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 帧阶段顺序的**回归锁**（审查 R5，2026-12-05）。
 *
 * 两件事分开验：
 * 1. **源码顺序**：直接读 `PortholeEditorHost.advanceFlight` 的源码文本，抽出 `perfTrace(“ST/…”)`
 *    的出现顺序，与 [FrameStage] 的声明顺序逐项比对。谁在宿主里挪了一个阶段，这条就红。
 * 2. **检查器语义**：倒序能检出、条件缺省不算违规、重复不算违规。
 *
 * 为什么用"读源码"而不是运行时打点：宿主是 2.4 万行的组合根，为 35 个阶段各插一行运行时
 * 标记既改得多又只能验"今天"，而源码顺序是**唯一事实**，读它就是零风险的强断言。
 */
class FrameStageOrderTest {

    /** 宿主源码（模块工作目录 = `app`）。 */
    private val hostSource = File("src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt")

    /** BUG-0375：摆平会改写姿态，若先投影逃逸圈，两条圈都会读到上一帧的天顶。 */
    @Test
    fun `given a leveling ship when projecting escape then the current terrain frame is already available`() {
        // 只检查系内帧的调用顺序；不把注释或其他函数里的同名调用算进去。
        val cruise = hostSource.readText().substringAfter("private fun advanceSystemCruise(", "")
            .substringBefore("\n    private fun ").lineSequence()
            .filterNot { it.trimStart().startsWith("//") }.toList()
        val approach = cruise.indexOfFirst { "advanceSurfaceApproach(" in it }
        val terrain = cruise.indexOfFirst { "advanceSurfaceShellBand(" in it }
        val project = cruise.indexOfFirst { "ringWorldAxis(" in it && "awayFromBody = true" in it }
        val draw = cruise.indexOfFirst { "showEscapeRing(" in it }
        assertTrue("顺序应为摆平 → 地表天顶 → 逃逸轴 → 画圈",
            approach >= 0 && terrain > approach && project > terrain && draw > project)
    }

    /**
     * 抽出 `advanceFlight` 函数体里 `perfTrace(“ST/…”)` 的切片名，按出现顺序返回。
     *
     * 边界判定：从 `fun advanceFlight(` 开始，到下一个缩进 4 空的 `fun` 定义为止。
     * 不做花括号配平 —— 函数体里有字符串和注释含 `{}`，配平会算错（本轮实测过）。
     */
    private fun advanceFlightTracingIds(): List<String> {
        assertTrue("找不到宿主源码：${hostSource.absolutePath}", hostSource.isFile)
        val lines = hostSource.readLines()
        val start = lines.indexOfFirst { it.trimStart().startsWith("fun advanceFlight(") }
        assertTrue("`PortholeEditorHost` 里找不到 advanceFlight（改名了？请同步本测试）", start >= 0)
        val nextFunction = Regex("""^    (private |internal |public )?fun """)
        val end = (start + 1 until lines.size).firstOrNull { nextFunction.containsMatchIn(lines[it]) }
            ?: lines.size

        val tracing = Regex("""perfTrace\("(ST/[^"]+)"\)""")
        return (start until end).flatMap { index ->
            tracing.findAll(lines[index]).map { it.groupValues[1].removePrefix("ST/") }
        }
    }

    @Test
    fun `宿主里的帧阶段顺序与声明顺序逐项一致`() {
        val actual = advanceFlightTracingIds()
        assertTrue("一个 perfTrace 切片都没抽到，说明抽取规则与源码形态脱节", actual.isNotEmpty())

        val unknown = actual.filter { FrameStage.ofTracingId(it) == null }
        assertTrue(
            "宿主里出现了未登记的帧阶段（请在 FrameStage 里加一项并写清 why）：$unknown",
            unknown.isEmpty(),
        )

        val declared = FrameStageOrder.canonical.map { it.tracingId }
        val missing = declared.filter { it !in actual }
        val extraOrder = actual.filter { it !in declared }

        assertEquals("宿主里的阶段与声明不一致（缺少 $missing / 多出 $extraOrder）", declared, actual)
    }

    @Test
    fun `声明的 tracingId 不重复`() {
        val ids = FrameStage.entries.map { it.tracingId }
        assertEquals("FrameStage 的 tracingId 有重复：${ids.groupBy { it }.filter { it.value.size > 1 }}", ids.size, ids.toSet().size)
    }

    @Test
    fun `每个阶段都写了违反后果`() {
        val blank = FrameStage.entries.filter { it.why.isBlank() || it.titleZh.isBlank() }
        assertTrue("这些阶段没写 why / titleZh：${blank.map { it.tracingId }}", blank.isEmpty())
    }

    @Test
    fun `倒序能被检出`() {
        val violation = FrameStageOrder.firstViolation(
            listOf(FrameStage.FOLLOW_EYE, FrameStage.WINDOW_CULL),
        )
        assertEquals(FrameStage.FOLLOW_EYE, violation?.before)
        assertEquals(FrameStage.WINDOW_CULL, violation?.after)
        assertTrue("违规消息要能直接贴进日志", violation.toString().contains("windowCull"))
    }

    @Test
    fun `条件缺省不算违规`() {
        // 真实形态：一帧里很多阶段被 if / 提前 return 跳过，剩下的仍然有序。
        val executed = listOf(
            FrameStage.PORTHOLE_BUILD,
            FrameStage.WINDOW_CULL,
            FrameStage.FOLLOW_EYE,
            FrameStage.UPDATE_HUD,
        )
        assertNull(FrameStageOrder.firstViolation(executed))
    }

    @Test
    fun `同一阶段重复不算违规`() {
        val executed = listOf(FrameStage.STAR_DUST_BAKE, FrameStage.STAR_DUST_BAKE)
        assertNull(FrameStageOrder.firstViolation(executed))
    }

    @Test
    fun `空序列与单段不算违规`() {
        assertNull(FrameStageOrder.firstViolation(emptyList()))
        assertNull(FrameStageOrder.firstViolation(listOf(FrameStage.STAR_MAP)))
    }

    @Test
    fun `缺省清单按声明顺序给出`() {
        val missing = FrameStageOrder.missingFrom(listOf(FrameStage.FOLLOW_EYE))
        assertEquals(FrameStage.entries.size - 1, missing.size)
        assertEquals(
            FrameStageOrder.canonical.filter { it != FrameStage.FOLLOW_EYE },
            missing,
        )
    }
}
