package com.spacetraveler.predev.techprobe

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

/**
 * 扫描器与写入边界的纯 JVM 单测：用临时目录伪造一个小"父项目"，不碰真实仓库。
 */
class ParentSourceScannerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    /** 测试可能改系统属性，跑完恢复，避免污染同 JVM 的其它测试。 */
    private val originalProperty: String? = System.getProperty(ParentRoot.PROPERTY_NAME)

    @After
    fun restoreProperty() {
        if (originalProperty == null) {
            System.clearProperty(ParentRoot.PROPERTY_NAME)
        } else {
            System.setProperty(ParentRoot.PROPERTY_NAME, originalProperty)
        }
    }

    @Test
    fun `扫描只统计行首声明并统计 Spatial 依赖`() {
        val parent = temporaryFolder.newFolder("parent").toPath()
        val sourceDir = parent.resolve("app/src/main/java/com/spacetraveler/demo")
        Files.createDirectories(sourceDir.resolve("nested"))
        Files.writeString(
            sourceDir.resolve("Demo.kt"),
            """
            package com.spacetraveler.demo

            import com.pico.spatial.core.Entity
            import kotlin.math.abs

            /** 顶层类。 */
            class DemoRenderer {
                fun memberIsNotTopLevel() = Unit
                val memberProperty = 1
            }

            sealed interface DemoState

            object DemoRegistry

            fun topLevelFunction(value: Int): Int = abs(value)

            val topLevelValue = 42
            """.trimIndent(),
            Charsets.UTF_8,
        )
        Files.writeString(
            sourceDir.resolve("nested/Skip.kt"),
            "package com.spacetraveler.demo\n\ninternal class Nested\n",
            Charsets.UTF_8,
        )

        val report = ParentSourceScanner.scan(parent)

        assertEquals(2, report.files.size)
        val demo = report.files.first { it.relativePath.endsWith("Demo.kt") }
        assertEquals("com.spacetraveler.demo", demo.packageName)
        assertEquals("demo", demo.topLevelPackage)
        assertEquals(1, demo.spatialImports)
        // 顶层：DemoRenderer / DemoState / DemoRegistry / topLevelFunction / topLevelValue
        assertEquals(
            listOf("DemoRenderer", "DemoState", "DemoRegistry", "topLevelFunction", "topLevelValue"),
            demo.symbols.map { it.name },
        )
        // Demo.kt 5 个 + nested/Skip.kt 1 个（`internal class Nested`）
        assertEquals(6, report.totalSymbolCount())
    }

    @Test
    fun `包汇总按文件数降序且带 SDK 依赖列`() {
        val parent = temporaryFolder.newFolder("parent2").toPath()
        val navigation = parent.resolve("app/src/main/java/com/spacetraveler/navigation")
        val window = parent.resolve("app/src/main/java/com/spacetraveler/window")
        Files.createDirectories(navigation)
        Files.createDirectories(window)
        Files.writeString(navigation.resolve("A.kt"), "package com.spacetraveler.navigation\nclass A\n", Charsets.UTF_8)
        Files.writeString(navigation.resolve("B.kt"), "package com.spacetraveler.navigation\nclass B\n", Charsets.UTF_8)
        Files.writeString(
            window.resolve("C.kt"),
            "package com.spacetraveler.window\nimport com.pico.spatial.core.Entity\nclass C\n",
            Charsets.UTF_8,
        )

        val summaries = ParentSourceScanner.scan(parent).packageSummaries()
        assertEquals("navigation", summaries.first().name)
        assertEquals(2, summaries.first().fileCount)
        assertEquals(1, summaries.first { it.name == "window" }.spatialFileCount)
    }

    @Test
    fun `源码根不存在时返回空报告而不是抛异常`() {
        val parent = temporaryFolder.newFolder("parent3").toPath()
        val report = ParentSourceScanner.scan(parent)
        assertTrue(report.files.isEmpty())
        assertTrue(report.scannedRoots.isEmpty())
        assertTrue(report.markdown().contains("文件数：**0**"))
    }

    @Test
    fun `越界写入被拒绝`() {
        val parent = temporaryFolder.newFolder("parent4").toPath()
        Files.writeString(parent.resolve("settings.gradle.kts"), "rootProject.name = \"fake\"\n", Charsets.UTF_8)
        Files.createDirectories(parent.resolve("docs/index"))
        Files.writeString(parent.resolve("docs/index/symbols.json"), "{\"symbols\":[]}", Charsets.UTF_8)
        System.setProperty(ParentRoot.PROPERTY_NAME, parent.toString())

        val allowed = ParentRoot.requireWritable(parent.resolve("pre_dev_tech_probe/out/report.md"))
        assertEquals(
            parent.resolve("pre_dev_tech_probe/out/report.md").normalize().toString(),
            allowed.toString(),
        )

        val error = runCatching { ParentRoot.requireWritable(parent.resolve("app/src/main/java/Pwn.kt")) }
        assertTrue(error.isFailure)
        assertTrue(error.exceptionOrNull()?.message.orEmpty().contains("拒绝写入父项目"))
    }

    @Test
    fun `父项目根缺少标志文件时解析失败`() {
        val notParent = temporaryFolder.newFolder("not-parent").toPath()
        System.setProperty(ParentRoot.PROPERTY_NAME, notParent.toString())
        val error = runCatching { ParentRoot.resolve() }
        assertTrue(error.isFailure)
        assertTrue(error.exceptionOrNull()?.message.orEmpty().contains("标志文件"))
    }
}
