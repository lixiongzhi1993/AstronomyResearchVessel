package com.spacetraveler.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 扫描器 [LayeringAudit] 与规则表 [LayeringRules] 的**自测**（审查 R13）。
 *
 * ## 为什么护栏自己也要有测试
 *
 * 分层锁的价值全在"越界就红"。如果扫描器把 `... as X` 别名、子目录、`adapter/` 例外
 * 任何一处解析错，它就会**静默通过**——一个永远绿的护栏比没有护栏更糟（会让人以为已经守着）。
 *
 * 这里用临时目录造一棵最小源码树，逐条验：
 *
 * | 场景 | 期望 |
 * | --- | --- |
 * | 子包文件里的跨包 import | 算在**一级包**上（`surface/adapter/X.kt` → 源包 `surface`） |
 * | `import ... as X` 别名 | 同样识别 |
 * | 同包 / `java.*` / `kotlin.*` | 不算跨包 |
 * | `adapter/` 里的 SDK import | `onlyOutsideAdapter = true` 时被跳过 |
 * | 非 `adapter/` 的 SDK import | 必须报出来 |
 *
 * 后半段校验规则表自身：同一方向不许登记两次（否则"改了第一处、漏了第二处"会同时生效），
 * 且每条规则必须带理由（空理由的规则半年后会被当包袱删掉）。
 */
class LayeringAuditTest {

    /** 在一棵临时源码树上跑 [block]，结束后递归删除（测试不落垃圾）。 */
    private fun withTree(block: (File) -> Unit) {
        val root = Files.createTempDirectory("layering-audit").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /** 写一个文件（自动建父目录）。 */
    private fun File.write(relativePath: String, content: String): File {
        val file = File(this, relativePath)
        file.parentFile.mkdirs()
        file.writeText(content)
        return file
    }

    @Test
    fun `子包里的跨包 import 算在一级包上`() {
        withTree { root ->
            root.write(
                "surface/adapter/SurfaceWorldRig.kt",
                """
                package com.spacetraveler.surface.adapter

                import com.spacetraveler.porthole.PortholeSpace as Space
                import com.spacetraveler.math.Vec3
                import java.io.File
                """.trimIndent(),
            )
            val audit = LayeringAudit(root)
            val hits = audit.edgesOf("surface", "porthole")
            assertEquals("别名 import 也必须被识别", 1, hits.size)
            assertEquals("surface/adapter/SurfaceWorldRig.kt", hits.single().file)
            assertEquals(
                "只统计 com.spacetraveler.*；java.io / 同包不算跨包",
                setOf("porthole", "math"),
                audit.edgesToAnyProjectPackage("surface").map { it.toPackage }.toSet(),
            )
        }
    }

    @Test
    fun `adapter 之外的 SDK import 必须报出来而 adapter 之内跳过`() {
        withTree { root ->
            root.write(
                "universe/Starfield.kt",
                """
                package com.spacetraveler.universe

                import com.pico.spatial.core.math.Vector3
                """.trimIndent(),
            )
            root.write(
                "universe/adapter/StarRig.kt",
                """
                package com.spacetraveler.universe.adapter

                import com.pico.spatial.core.math.Vector3
                """.trimIndent(),
            )
            val audit = LayeringAudit(root)
            assertEquals(
                "整个包范围应报两个文件",
                listOf("universe/Starfield.kt", "universe/adapter/StarRig.kt"),
                audit.sdkFiles("universe"),
            )
            assertEquals(
                "只核对 adapter/ 之外时应只剩 Starfield.kt",
                listOf("universe/Starfield.kt"),
                audit.sdkFiles("universe", onlyOutsideAdapter = true),
            )
        }
    }

    @Test
    fun `受限包只许依赖白名单`() {
        withTree { root ->
            root.write(
                "planet/SunPathOptics.kt",
                """
                package com.spacetraveler.planet

                import com.spacetraveler.math.LinearRgb
                """.trimIndent(),
            )
            root.write(
                "planet/Bad.kt",
                """
                package com.spacetraveler.planet

                import com.spacetraveler.surface.SurfaceClimate
                """.trimIndent(),
            )
            val audit = LayeringAudit(root)
            assertEquals(
                "planet 只允许 math",
                listOf("planet/Bad.kt"),
                audit.edgesToOthers("planet", setOf("math")).map { it.file },
            )
        }
    }

    @Test
    fun `规则表不许同一方向重复登记且必须写理由`() {
        val declared = LayeringRules.forbiddenEdges.map { it.from to it.to }
        assertEquals(
            "forbiddenEdges 有重复方向：同一方向只能登记一次（先查再改）",
            declared.size,
            declared.distinct().size,
        )
        LayeringRules.forbiddenEdges.forEach {
            assertTrue("${it.from} → ${it.to} 缺理由", it.reason.isNotBlank())
        }
        assertFrozenTablesConsistent()
    }

    /** 冻结表同理：每个方向只能有一条，且必须真的登记了文件（空集合等于没锁）。 */
    private fun assertFrozenTablesConsistent() {
        val frozen = LayeringRules.frozenEdges.map { it.from to it.to }
        assertEquals("frozenEdges 有重复方向", frozen.size, frozen.distinct().size)
        LayeringRules.frozenEdges.forEach { rule ->
            assertFalse("${rule.from} → ${rule.to} 的冻结文件为空：那应该是一条禁止边", rule.files.isEmpty())
            assertTrue("${rule.from} → ${rule.to} 缺理由", rule.reason.isNotBlank())
        }
    }
}
