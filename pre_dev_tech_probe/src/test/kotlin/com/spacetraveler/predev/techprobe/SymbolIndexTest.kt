package com.spacetraveler.predev.techprobe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

/** 符号索引检索与 adb 只读白名单的纯 JVM 单测。 */
class SymbolIndexTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val entries = listOf(
        IndexEntry(
            kind = "fun",
            name = "nextIntensity",
            owner = "StarDustField",
            module = "navigation",
            path = "app/src/main/java/com/spacetraveler/navigation/StarDustField.kt",
            line = 560,
            summary = "亮度按活动度上色；活动度低于死区时目标为 0",
            probes = listOf("星尘", "亮度", "死区"),
        ),
        IndexEntry(
            kind = "class",
            name = "StarDustField",
            owner = "",
            module = "navigation",
            path = "app/src/main/java/com/spacetraveler/navigation/StarDustField.kt",
            line = 120,
            summary = "舷窗外的星尘场",
            probes = listOf("星尘", "拖尾"),
        ),
        IndexEntry(
            kind = "fun",
            name = "attachPortal",
            owner = "PortholeVisual",
            module = "window",
            path = "app/src/main/java/com/spacetraveler/window/render/PortholeVisual.kt",
            line = 340,
            summary = "给窗面挂 PortalComponent",
            probes = listOf("舷窗", "Portal"),
        ),
    )

    @Test
    fun `名字精确命中排在包含命中之前`() {
        val hits = SymbolIndex(entries).find("StarDustField")
        assertEquals("StarDustField", hits.first().name)
        assertTrue(hits.size >= 1)
    }

    @Test
    fun `中文探索词可以命中`() {
        val hits = SymbolIndex(entries).find("死区")
        assertEquals("nextIntensity", hits.first().name)
        assertEquals(
            "app/src/main/java/com/spacetraveler/navigation/StarDustField.kt:560",
            hits.first().location,
        )
    }

    @Test
    fun `多个词累加分数让更相关的条目靠前`() {
        val hits = SymbolIndex(entries).find("星尘 亮度")
        assertEquals("nextIntensity", hits.first().name)
    }

    @Test
    fun `没有命中返回空列表而不是全部`() {
        assertTrue(SymbolIndex(entries).find("完全不存在的词").isEmpty())
    }

    @Test
    fun `可以从父项目布局的 symbols json 读入`() {
        val parent = temporaryFolder.newFolder("index-parent").toPath()
        Files.createDirectories(parent.resolve("docs/index"))
        Files.writeString(
            parent.resolve("docs/index/symbols.json"),
            """
            {
              "counts": { "files": 1, "symbols": 1 },
              "symbols": [
                {
                  "kind": "fun",
                  "name": "createWorldAt",
                  "owner": "PortholeSpace",
                  "module": "universe",
                  "path": "app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt",
                  "line": 210,
                  "summary": "按 windowId 取共用宇宙世界",
                  "probes": ["Portal 世界", "共享"]
                }
              ]
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val index = SymbolIndexLoader.load(parent)
        assertEquals(1, index.entries.size)
        assertEquals("createWorldAt", index.find("createWorldAt").first().name)
        assertEquals("createWorldAt", index.find("共享").first().name)
    }

    @Test
    fun `索引缺失时给出可操作的错误`() {
        val parent = temporaryFolder.newFolder("empty-parent").toPath()
        val error = runCatching { SymbolIndexLoader.load(parent) }
        assertTrue(error.isFailure)
        assertTrue(error.exceptionOrNull()?.message.orEmpty().contains("读不到父项目索引"))
    }

    @Test
    fun `adb 白名单只放行只读命令`() {
        // 放行
        AdbReader.assertReadOnly(listOf("logcat", "-d", "-t", "200"))
        AdbReader.assertReadOnly(listOf("devices"))
        AdbReader.assertReadOnly(listOf("get-state"))
        AdbReader.assertReadOnly(listOf("shell", "pidof", "com.spacetraveler"))
        AdbReader.assertReadOnly(listOf("shell", "dumpsys", "activity", "activities"))
        // `-s <serial>` 是只读前缀，后面仍要过白名单
        AdbReader.assertReadOnly(listOf("-s", "emulator-5554", "logcat", "-d"))
        AdbReader.assertReadOnly(listOf("-s", "emulator-5554", "shell", "pidof", "com.spacetraveler"))

        // 拒绝
        listOf(
            listOf("install", "app.apk"),
            listOf("push", "a.txt", "/sdcard/a.txt"),
            listOf("shell", "rm", "-rf", "/sdcard/x"),
            listOf("shell", "am", "force-stop", "com.spacetraveler"),
            listOf("reboot"),
            listOf("logcat", "-c"),
            listOf("-s", "emulator-5554", "install", "app.apk"),
            listOf("-s", "emulator-5554", "shell", "rm", "-rf", "/sdcard/x"),
        ).forEach { args ->
            val error = runCatching { AdbReader.assertReadOnly(args) }
            assertTrue("应当拒绝：$args", error.isFailure)
        }
    }
}
