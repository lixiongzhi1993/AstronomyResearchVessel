package com.spacetraveler.architecture

import java.io.File

/**
 * 源码级依赖扫描器（**只读文本，不编译、不加载类**）。
 *
 * 分层契约必须能在 `:app:testDebugUnitTest` 里几秒跑完，所以这里不碰 Kotlin 编译器、
 * 不碰 detekt：只要"`import com.spacetraveler.<pkg>.` 出现在哪个文件"这一条事实。
 *
 * 代价与边界（写清为什么这样够用）：
 *
 * - 识别的是**静态 import**；同一包内的类不写 import，所以"不 import"永远不等于"不依赖"。
 *   这条规则的价值是拦**跨包**方向，包内关系不归它管。
 * - `import com.spacetraveler.foo.Bar as Baz` 这种别名/星号写法同样从 `import` 行解析，
 *   取 `com.spacetraveler.` 之后的第一个路径段作目标包。
 * - 包名由**文件路径**推出（`src/main/java/com/spacetraveler/<pkg>/...`），不看 `package` 行：
 *   路径与包名在 Gradle 下必须一致，用路径可以顺带发现放错目录的文件。
 *
 * @param sourceRoot `app/src/main/java/com/spacetraveler`（测试的工作目录是 `app`）
 */
class LayeringAudit(private val sourceRoot: File) {

    /**
     * 一条跨包 import。
     *
     * @param file 相对 [sourceRoot] 的路径（如 `surface/adapter/SurfaceWorldRig.kt`），
     *   用作债务表的键 —— 同一文件在同一方向上只算一条边（import 多少个符号不重要）
     * @param fromPackage 源包（路径第一段）
     * @param toPackage 目标包（`com.spacetraveler.` 之后的第一段）
     * @param importLine 原始 import 行（报错时给人看）
     */
    data class Edge(
        val file: String,
        val fromPackage: String,
        val toPackage: String,
        val importLine: String,
    )

    /** 全部 `.kt` 文件的全部跨包 import；首次访问时扫一次并缓存。 */
    private val cachedEdges: List<Edge> by lazy { scan() }

    /** 全部跨包 import（不可变）。 */
    fun edges(): List<Edge> = cachedEdges

    /** `from → to` 这一方向上的全部 import。 */
    fun edgesOf(from: String, to: String): List<Edge> =
        cachedEdges.filter { it.fromPackage == from && it.toPackage == to }

    /** `from` 指向 [to] 之外任何项目包的全部 import（用于"只允许依赖 X"的规则）。 */
    fun edgesToOthers(from: String, allowed: Set<String>): List<Edge> =
        cachedEdges.filter { it.fromPackage == from && it.toPackage !in allowed }

    /** `from` 指向任意项目包的全部 import（用于叶子层）。 */
    fun edgesToAnyProjectPackage(from: String): List<Edge> =
        cachedEdges.filter { it.fromPackage == from }

    /**
     * 某个包里出现了平台 SDK import 的文件。
     *
     * @param packageDir 包目录（相对 [sourceRoot]），如 `room`
     * @param onlyOutsideAdapter `true` = 跳过 `.../adapter/` 下的文件（ADR-0008 的适配层例外）
     */
    fun sdkFiles(packageDir: String, onlyOutsideAdapter: Boolean = false): List<String> {
        val dir = File(sourceRoot, packageDir)
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                !onlyOutsideAdapter ||
                    !file.relativeTo(sourceRoot).path.replace('\\', '/').contains("/adapter/")
            }
            .filter { file ->
                file.readLines().any { it.startsWith("import com.pico.") }
            }
            .map { it.relativeTo(sourceRoot).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    /** 扫一遍源码树。 */
    private fun scan(): List<Edge> {
        if (!sourceRoot.isDirectory) return emptyList()
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                val relativePath = file.relativeTo(sourceRoot).path.replace('\\', '/')
                val fromPackage = relativePath.substringBefore('/')
                file.readLines()
                    .filter { it.startsWith("import com.spacetraveler.") }
                    .map { importLine ->
                        val target = importLine
                            .removePrefix("import com.spacetraveler.")
                            .substringBefore('.')
                        Edge(
                            file = relativePath,
                            fromPackage = fromPackage,
                            toPackage = target,
                            importLine = importLine,
                        )
                    }
            }
            .toList()
    }
}
