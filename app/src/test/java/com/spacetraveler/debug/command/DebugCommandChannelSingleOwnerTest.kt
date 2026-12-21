package com.spacetraveler.debug.command

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「调试端口只有一个所有者」的结构性回归锁（审查 R10，2026-12-05）。
 *
 * ## 为什么这条必须是结构测试
 *
 * 缺陷形态是**两个 Stage 各自 new 一个监听器**：只要有人为了"省事"在某个新 Stage 里
 * 再写一行 `DebugCommandServer(inbox)`，`EADDRINUSE` 与"指令打到错的 Stage"就会原地复发，
 * 而单元测试与编译都不会红。所以这里直接扫源码：
 *
 * 1. 除了 [DebugCommandChannel] 自己，`main` 里**不许**出现任何 `DebugCommandServer(` 构造；
 * 2. 两个 Stage 都必须通过 [DebugCommandChannel.claim] 取得身份，不许自建监听；
 * 3. 不许回到"重试等旧套接字释放"的做法（`DEBUG_SERVER_BIND_ATTEMPTS` 已删除）。
 */
class DebugCommandChannelSingleOwnerTest {

    /** 模块工作目录 = `app`。 */
    private val mainSources = File("src/main/java/com/spacetraveler")

    private fun read(relativePath: String): String {
        val file = File(mainSources, relativePath)
        assertTrue("找不到源码：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    @Test
    fun `只有 DebugCommandChannel 允许构造监听器`() {
        // 排除两个“定义方”：Server 自己的类声明与 Channel 的唯一构造点
        val allowed = setOf("DebugCommandChannel.kt", "DebugCommandServer.kt")
        val offenders = mainSources.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name !in allowed }
            .filter { file -> file.readText().contains("DebugCommandServer(") }
            .map { it.path }
            .toList()

        assertTrue(
            "这些文件自行创建了调试监听器，会与 DebugCommandChannel 抢 8766 端口（R10 复发）：$offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `两个 Stage 都通过通道申请身份`() {
        val cabin = read("tablet/PortholeEditorHost.kt")
        val surface = read("content/SurfaceStage.kt")

        assertTrue(
            "舱内宿主必须通过 DebugCommandChannel.claim 取得消费者身份",
            cabin.contains("DebugCommandChannel.claim("),
        )
        assertTrue(
            "地表 Stage 必须通过 DebugCommandChannel.claim 取得消费者身份",
            surface.contains("DebugCommandChannel.claim("),
        )
        assertTrue(
            "舱内宿主必须在关闭时交还身份，否则回舱阶段永远是 503",
            cabin.contains("DebugCommandChannel.release("),
        )
        assertTrue(
            "地表 Stage 必须在释放时交还身份，否则回舱阶段永远是 503",
            surface.contains("DebugCommandChannel.release("),
        )
    }

    @Test
    fun `不许恢复重试等旧套接字释放的做法`() {
        val surface = read("content/SurfaceStage.kt")

        assertTrue(
            "地表 Stage 又出现了绑定重试常量 —— 端口应进程内只绑一次（R10）",
            !surface.contains("DEBUG_SERVER_BIND_ATTEMPTS") &&
                !surface.contains("DEBUG_SERVER_BIND_RETRY_MS"),
        )
        assertTrue(
            "地表 Stage 又出现了按次重试的 delay 循环，说明端口又变成了每个 Stage 各自绑",
            !surface.contains("delay(DEBUG_SERVER_BIND_RETRY_MS)"),
        )
    }
}
