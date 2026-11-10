package com.spacetraveler.predev.techprobe

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name

/** 源码里识别出的一个顶层声明。 */
data class ScannedSymbol(
    /** 声明类别：`class` / `interface` / `object` / `fun` / `val` / `var`。 */
    val kind: String,
    /** 声明名（不含泛型与参数）。 */
    val name: String,
    /** 所在行号（1 起）。 */
    val line: Int,
)

/** 单个源文件的扫描结果。 */
data class ScannedFile(
    /** 相对父项目根的路径，统一用 `/` 分隔，便于跨平台比对。 */
    val relativePath: String,
    /** `package` 声明；没有（例如脚本）时为空串。 */
    val packageName: String,
    /** 顶层符号（近似：行首声明，见 [ParentSourceScanner] 的已知限制）。 */
    val symbols: List<ScannedSymbol>,
    /** `import com.pico.spatial.*` 的行数：这类文件**不能**直接搬到 JVM 子项目。 */
    val spatialImports: Int,
) {
    /** 一级包名（`com.spacetraveler.navigation` → `navigation`）；不是本项目的包时为空串。 */
    val topLevelPackage: String
        get() = packageName.split('.').let { parts ->
            if (parts.size >= 3 && parts[0] == "com" && parts[1] == "spacetraveler") parts[2] else ""
        }
}

/** 一个一级包的汇总。 */
data class PackageSummary(
    /** 一级包名（`navigation` / `window` …），空串表示"不在 com.spacetraveler.* 下"。 */
    val name: String,
    /** 该包下源文件数。 */
    val fileCount: Int,
    /** 该包下顶层符号数。 */
    val symbolCount: Int,
    /** 其中直接 import PICO Spatial SDK 的文件数。 */
    val spatialFileCount: Int,
)

/** 一次源码扫描的完整结果。 */
data class ParentSourceReport(
    /** 父项目根（绝对路径）。 */
    val parentRoot: Path,
    /** 被扫描的源码根（相对路径描述，如 `app/src/main/java`）。 */
    val scannedRoots: List<String>,
    /** 扫描到的文件。 */
    val files: List<ScannedFile>,
) {
    /** 按一级包聚合；按文件数降序。 */
    fun packageSummaries(): List<PackageSummary> =
        files.groupBy { it.topLevelPackage }.map { (name, group) ->
            PackageSummary(
                name = name,
                fileCount = group.size,
                symbolCount = group.sumOf { it.symbols.size },
                spatialFileCount = group.count { it.spatialImports > 0 },
            )
        }.sortedWith(compareByDescending<PackageSummary> { it.fileCount }.thenBy { it.name })

    /** 总顶层符号数。 */
    fun totalSymbolCount(): Int = files.sumOf { it.symbols.size }

    /**
     * 生成人类可读的 Markdown 地图。
     *
     * 结构：汇总 → 一级包表 → 按包分组的文件清单（每文件一行：路径 + 符号数 + 符号名前若干个）。
     */
    fun markdown(): String = buildString {
        appendLine("# 父项目源码地图")
        appendLine()
        appendLine("- 父项目根：`$parentRoot`")
        appendLine("- 扫描范围：${scannedRoots.joinToString("、") { "`$it`" }}")
        appendLine("- 文件数：**${files.size}** · 顶层符号数：**${totalSymbolCount()}**")
        appendLine("- 说明：符号是**行首声明的近似识别**，用于导航；行号请回源码核对。")
        appendLine()
        appendLine("## 一级包")
        appendLine()
        appendLine("| 包 | 文件 | 顶层符号 | 直接依赖 PICO Spatial 的文件 |")
        appendLine("| --- | ---: | ---: | ---: |")
        packageSummaries().forEach {
            appendLine("| `${it.name.ifEmpty { "(其它)" }}` | ${it.fileCount} | ${it.symbolCount} | ${it.spatialFileCount} |")
        }
        appendLine()
        appendLine("## 文件清单")
        files.groupBy { it.topLevelPackage }.toSortedMap().forEach { (pkg, group) ->
            appendLine()
            appendLine("### `${pkg.ifEmpty { "(其它)" }}`")
            appendLine()
            group.sortedBy { it.relativePath }.forEach { file ->
                val names = file.symbols.joinToString(", ") { it.name }
                val suffix = if (file.symbols.isEmpty()) "（无顶层声明）" else names
                appendLine("- `${file.relativePath}` · ${file.symbols.size} 个顶层符号：$suffix")
            }
        }
    }
}

/**
 * 只读扫描父项目源码。
 *
 * ## 已知限制（当作特性，不当 bug）
 *
 * - 只认**行首（第 0 列）**的声明，所以方法、局部类、`val x = object : …` 内的声明都不会被计入；
 *   这正好是"文件级导航"想要的粗粒度。
 * - `fun <T> foo(...)`（带泛型参数的函数）识别不到，因为名字前是 `<`。
 * - 注释掉的声明不会被识别（要求行首直接是修饰符或关键字）。
 *
 * 需要精确成员级信息时看父项目 `docs/index/symbols.json`，不要指望这里。
 */
object ParentSourceScanner {

    /** 默认扫描的源码根（相对父项目根）。 */
    private val MAIN_SOURCE_ROOTS = listOf("app/src/main/java")

    /** 加 `--tests` 时额外扫描的源码根。 */
    private val TEST_SOURCE_ROOTS = listOf("app/src/test/java")

    /** 顶层声明：修饰符串 + 类别 + 名字。 */
    private val TOP_LEVEL_SYMBOL = Regex(
        "^(?:(?:public|internal|private|protected|abstract|open|sealed|data|enum|annotation|value|" +
            "inline|suspend|operator|infix|tailrec|external|expect|actual|const|lateinit|override|fun)\\s+)*" +
            "(class|interface|object|fun|val|var)\\s+([A-Za-z_][A-Za-z0-9_]*)",
    )

    /** `package a.b.c` 声明。 */
    private val PACKAGE_DECLARATION = Regex("^package\\s+([A-Za-z_][A-Za-z0-9_.]*)")

    /** PICO Spatial 依赖探测：领域层禁止出现的包。 */
    private const val SPATIAL_IMPORT_PREFIX = "import com.pico.spatial"

    /**
     * 扫描父项目。
     *
     * @param parentRoot 父项目根（由 [ParentRoot.resolve] 得到）。
     * @param includeTests 是否连 `app/src/test/java` 一起扫。
     * @return 扫描结果；源码根不存在时该根被跳过（不抛异常，便于在部分检出上工作）。
     */
    fun scan(parentRoot: Path, includeTests: Boolean = false): ParentSourceReport {
        val roots = MAIN_SOURCE_ROOTS + if (includeTests) TEST_SOURCE_ROOTS else emptyList()
        val files = roots.flatMap { root ->
            val absolute = parentRoot.resolve(root)
            if (!Files.isDirectory(absolute)) return@flatMap emptyList()
            Files.walk(absolute).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.extension == "kt" }
                    .map { scanFile(parentRoot, it) }
                    .toList()
            }
        }.sortedBy { it.relativePath }
        return ParentSourceReport(
            parentRoot = parentRoot,
            scannedRoots = roots.filter { Files.isDirectory(parentRoot.resolve(it)) },
            files = files,
        )
    }

    /** 扫一个文件：包名、行首声明、Spatial import 数。 */
    private fun scanFile(parentRoot: Path, file: Path): ScannedFile {
        val lines = Files.readAllLines(file, Charsets.UTF_8)
        var packageName = ""
        val symbols = mutableListOf<ScannedSymbol>()
        var spatialImports = 0
        lines.forEachIndexed { index, raw ->
            if (packageName.isEmpty()) {
                PACKAGE_DECLARATION.find(raw)?.let { packageName = it.groupValues[1] }
            }
            if (raw.startsWith(SPATIAL_IMPORT_PREFIX)) spatialImports++
            // 行首注释、KDoc 续行、注解行都不参与识别（注解独占一行时下一行才是声明）。
            val firstChar = raw.firstOrNull() ?: return@forEachIndexed
            if (firstChar == '/' || firstChar == '*' || firstChar == '@' || firstChar == ')' || firstChar == '}') {
                return@forEachIndexed
            }
            val match = TOP_LEVEL_SYMBOL.find(raw) ?: return@forEachIndexed
            symbols += ScannedSymbol(kind = match.groupValues[1], name = match.groupValues[2], line = index + 1)
        }
        return ScannedFile(
            relativePath = parentRoot.relativize(file).toString().replace('\\', '/'),
            packageName = packageName,
            symbols = symbols,
            spatialImports = spatialImports,
        )
    }
}
