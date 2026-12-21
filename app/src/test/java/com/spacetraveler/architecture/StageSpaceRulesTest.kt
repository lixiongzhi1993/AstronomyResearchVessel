package com.spacetraveler.architecture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 追踪数据入点白名单的闸（规则见 [StageSpaceRules]）。
 *
 * 与其它架构闸同一约定：Gradle 的模块工作目录是 `app`。
 */
class StageSpaceRulesTest {

    private val sourceRoot = File("src/main/java/com/spacetraveler")

    @Test
    fun `源码里只有白名单文件能直接读平台追踪数据`() {
        val problems = StageSpaceRules.violations(sourceRoot)
        assertTrue(
            "追踪入点白名单被突破：\n" + problems.joinToString("\n") { "  - $it" },
            problems.isEmpty(),
        )
    }

    @Test
    fun `源码里的追踪访问器都在同行换算或已登记`() {
        val problems = StageSpaceRules.rawAccessorViolations(sourceRoot)
        assertTrue(
            "追踪访问器原样进了判定（换算少一次）：\n" + problems.joinToString("\n") { "  - $it" },
            problems.isEmpty(),
        )
    }

    /** 新增一个不在名单里的入点，必须被拦下（这条闸不能是"怎么都通过"）。 */
    @Test
    fun `白名单外的新入点会被拦下`() {
        val root = tempRoot()
        try {
            StageSpaceRules.TRACKING_ALLOWED_FILES.forEach { relative ->
                write(root, relative, "import com.pico.spatial.tracking.hmd.HMDTrackingProvider\n")
            }
            write(root, "tablet/NewHost.kt", "import com.pico.spatial.tracking.hmd.HMDTrackingProvider\n")
            val problems = StageSpaceRules.violations(root)
            assertTrue(
                "名单外的新入点没有被拦：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("tablet/NewHost.kt") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * 2026-12-10 恢复事故的形态：宿主**没有**直接读追踪模块（所以白名单闸不响），
     * 但把眼球射线原样交给判定 —— 这一条必须被拦下。
     */
    @Test
    fun `宿主里原样使用眼球射线会被拦下`() {
        val root = tempRoot()
        try {
            write(
                root,
                "tablet/Host.kt",
                """
                val pointer = controllerRayOf()
                    ?: hudEyeRay.currentGaze()
                """.trimIndent(),
            )
            val problems = StageSpaceRules.rawAccessorViolations(root)
            assertTrue(
                "原样使用眼球射线没有被拦：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("hudEyeRay.currentGaze()") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 同行过了 `toContent*` 的调用点不算违规（否则这条闸会把正常写法也拦下）。 */
    @Test
    fun `同行换算过的调用点不算违规`() {
        val root = tempRoot()
        try {
            write(
                root,
                "tablet/Host.kt",
                "val pointer = stageFrame.toContentPointer(hudEyeRay.currentGaze())\n",
            )
            val problems = StageSpaceRules.rawAccessorViolations(root)
            assertTrue(
                "换算过的调用点被误报：\n" + problems.joinToString("\n") { "  - $it" },
                problems.isEmpty(),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 登记项过期（代码改成同行换算）也必须报出来，否则闸会静默放宽。 */
    @Test
    fun `登记的次数比实际多时会报出来`() {
        val root = tempRoot()
        try {
            // 只写 1 处原样使用，但登记表要求 3 处
            write(root, "tablet/PortholeEditorHost.kt", "val poses = hudControllerRay.currentHandPoses()\n")
            val problems = StageSpaceRules.rawAccessorViolations(root)
            assertTrue(
                "登记次数过期没有报警：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("实际只有 1 处") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 白名单里的文件改名 / 搬家后，闸必须报出来，不能静默放宽。 */
    @Test
    fun `白名单文件不再读追踪数据时会报出来`() {
        val root = tempRoot()
        try {
            // 只留一个真读追踪的文件，其余登记项都不存在
            val kept = StageSpaceRules.TRACKING_ALLOWED_FILES.first()
            write(root, kept, "import com.pico.spatial.tracking.hmd.HMDTrackingProvider\n")
            val problems = StageSpaceRules.violations(root)
            assertFalse(
                "白名单登记项消失后闸应该报警：\n" + problems.joinToString("\n") { "  - $it" },
                problems.isEmpty(),
            )
            assertTrue(
                "报警文案要能指导修改：\n" + problems.joinToString("\n") { "  - $it" },
                problems.any { it.contains("白名单登记的文件没有出现追踪 import") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun tempRoot(): File = File.createTempFile("stage-space-", "").let { probe ->
        probe.delete()
        probe.mkdirs()
        probe
    }

    private fun write(root: File, relative: String, text: String) {
        val file = File(root, relative)
        file.parentFile?.mkdirs()
        file.writeText(text)
    }
}
