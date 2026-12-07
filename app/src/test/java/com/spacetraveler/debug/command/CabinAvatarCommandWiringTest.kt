package com.spacetraveler.debug.command

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 舱内宿主对 `avatar` 一族指令的**接线锁**（[BUG-0246] 的回归防线，2026-12-05）。
 *
 * ## 为什么这条必须锁
 *
 * `avatar` 一族命令从诞生起只在 T3 地表 Stage 验过（所有 bug 记录的复现步骤都在出舱后），
 * 舱内宿主的 `executeDebugCommand` 从来没有对应分支，于是它们落进 `else` 兜底回
 * "这条指令不属于飞行类，检查 executeDebugCommand 的分流"。这句回执把**本 Stage 没有这个功能**
 * 说成了**分流写错了**：2026-12-02 取证时为此把端口、抢绑、宿主换了三遍才发现。
 *
 * 这个问题没法用 JVM 表达成真实行为（要起 Stage、要 8766 通道），所以锁在**源码契约**上：
 *
 * 1. `DebugCommand` 里**每一个** Avatar 类命令，舱内宿主都得显式提到 `DebugCommand.<名字>`
 *    （新增一条 `avatar xxx` 时如果忘了在舱内接线，这里立刻红）；
 * 2. 舱内那一族分支返回的**文案**里不许再出现"不属于飞行类 / 分流"（否则等于没修）。
 *
 * ## 锁什么、不锁什么
 *
 * - 锁：分支存在性 + 回执措辞；不锁**具体在哪一行**，也不锁它是内联字面量还是辅助函数。
 * - 不锁：舱内将来是否真的支持"虚拟位移"（见 BUG-0246 §9，那要先定产品口径）。
 */
class CabinAvatarCommandWiringTest {

    /** 模块工作目录 = `app`（与 `EgressStageStyleContractTest` 同一约定）。 */
    private val mainSources = File("src/main/java/com/spacetraveler")

    /** 指令声明（sealed class 内部的 `data class` / `data object` 都在这一个文件里）。 */
    private val commandSource = File(mainSources, "debug/command/DebugCommand.kt")

    /** 舱内宿主：`executeDebugCommand` 的分流就在这一个文件里。 */
    private val hostSource = File(mainSources, "tablet/PortholeEditorHost.kt")

    private fun readSource(file: File): String {
        assertTrue("找不到源码：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /**
     * `DebugCommand.kt` 里所有"名字含 Avatar"的指令类型名。
     *
     * 用声明行而不是名字全扫，避免把 KDoc / 注释里的举例当成一条指令。
     * 返回顺序按文件出现顺序，便于失败信息直接对上源码。
     */
    private fun avatarCommandNames(): List<String> {
        val declaration = Regex("""^\s*data\s+(?:class|object)\s+(\w*Avatar\w*)\b""", RegexOption.MULTILINE)
        return declaration.findAll(readSource(commandSource))
            .map { it.groupValues[1] }
            .distinct()
            .toList()
    }

    /**
     * `avatar` 那一族分支在 `when` 里的文本：从第一条 `is DebugCommand.AvatarAim,` 起，
     * 到下一族 `DebugCommand.DoorStatus` 之前。
     *
     * 为什么只取这一段：兜底那句"不属于飞行类"**必须**继续留在 `else` 里（它才是未知指令的
     * 正确兜底），全文件搜会把自己的兜底误判成回归。
     */
    private fun avatarBranchRegion(hostText: String): String? {
        val start = hostText.indexOf("is DebugCommand.AvatarAim,")
        if (start < 0) return null
        val end = hostText.indexOf("DebugCommand.DoorStatus", start)
        if (end < 0) return null
        return hostText.substring(start, end)
    }

    @Test
    fun `avatar 指令清单不许解析成空`() {
        val names = avatarCommandNames()

        // 解析口径自己也要有锁：正则写坏了会"全部通过"，比漏一条更危险。
        assertTrue(
            "没从 ${commandSource.path} 解析出任何 Avatar 指令（正则失效？），本测试已失去意义",
            names.isNotEmpty(),
        )
        assertTrue(
            "Avatar 指令少于 10 条（实测 15 条），解析口径可能只认到了 data class 或只认到了 data object：$names",
            names.size >= 10,
        )
    }

    @Test
    fun `舱内宿主对每条 avatar 指令都有显式分支`() {
        val hostText = readSource(hostSource)
        val missing = avatarCommandNames().filterNot { hostText.contains("DebugCommand.$it") }

        assertTrue(
            "这些 avatar 指令在舱内宿主里没有分支，会落进 else 兜底回「不属于飞行类」（BUG-0246 复发）：\n" +
                missing.joinToString("\n") { "  DebugCommand.$it" } +
                "\n提示：在 `PortholeEditorHost.executeDebugCommand` 里把它们并列收进一条分支，" +
                "回执写明「舱内没有出舱形象、avatar 只在 T3 装配」以及舱内的替代机位。",
            missing.isEmpty(),
        )
    }

    @Test
    fun `舱内 avatar 回执不许把没有功能说成分流写错`() {
        val region = avatarBranchRegion(readSource(hostSource))

        assertTrue("找不到 avatar 分支（`is DebugCommand.AvatarAim,`），接线锁失去靶子", region != null)
        // 注释里可以解释"为什么不许回兜底那句"，所以只看真正会返回给玩家的字面量行
        val replyText = region.orEmpty().lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")

        assertTrue(
            "舱内 avatar 回执又出现了兜底文案（BUG-0246：那句话会把人引去查端口）:\n$replyText",
            !replyText.contains("不属于飞行类"),
        )
        assertTrue(
            "舱内 avatar 回执还在说「分流」（BUG-0246 的误导源）:\n$replyText",
            !replyText.contains("分流"),
        )
        assertTrue(
            "舱内 avatar 回执必须说清「这里没有这个功能、该去哪用」:\n$replyText",
            replyText.contains("舱内") && replyText.contains("T3"),
        )
    }
}
