package com.spacetraveler.predev.techprobe

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** 父项目 `docs/index/symbols.json` 里的一条符号记录。 */
data class IndexEntry(
    /** 符号类别：`fun` / `class` / `object` / `val` … */
    val kind: String,
    /** 符号名。 */
    val name: String,
    /** 所属类型（成员符号才有）。 */
    val owner: String,
    /** 一级模块名（父项目脚本给的 `module` 字段）。 */
    val module: String,
    /** 相对父项目根的源码路径。 */
    val path: String,
    /** 声明所在行（1 起）。 */
    val line: Int,
    /** 脚本抽的摘要（可能为空）。 */
    val summary: String,
    /** 人工写的语义探针词。 */
    val probes: List<String>,
) {
    /** `文件:行号`，结论里引用它。 */
    val location: String get() = "$path:$line"
}

/**
 * 父项目符号索引的只读检索。
 *
 * ## 为什么不直接 `rg`
 *
 * 4000+ 符号里找东西，`rg` 给你的是**文本命中**；本类给的是**按语义探针加权的排序**，
 * 更适合"我不知道它叫什么、只知道它干什么"。两者互补：先这里缩小范围，再 `rg` / `Read` 核对。
 *
 * ## 排序规则
 *
 * 查询按空白拆成多个词，逐词取最高权重后求和：
 * 名字精确 100 / 名字前缀 60 / 名字包含 40 / 探针精确 50 / 探针包含 25 /
 * 模块等于 30 / 摘要包含 10 / 路径包含 8。分数为 0 的条目丢弃。
 */
class SymbolIndex(val entries: List<IndexEntry>) {

    /**
     * 按查询词检索。
     *
     * @param query 空格分隔的关键词（英文名或中文探针都行）。
     * @param limit 最多返回条数。
     * @return 按分数降序；同分时按 `path` 字典序，保证输出稳定。
     */
    fun find(query: String, limit: Int = 20): List<IndexEntry> {
        val tokens = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return entries.asSequence()
            .map { entry -> entry to score(entry, tokens) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<IndexEntry, Int>> { it.second }.thenBy { it.first.location })
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** 单条命中的分数；0 表示不相关。 */
    private fun score(entry: IndexEntry, tokens: List<String>): Int =
        tokens.sumOf { token -> scoreToken(entry, token) }

    /** 单个词的权重。返回类型显式写 `Int`：否则 `when` 里的整数字面量会让 `sumOf` 重载歧义。 */
    private fun scoreToken(entry: IndexEntry, token: String): Int {
        val name = entry.name.lowercase()
        val probes = entry.probes.map { it.lowercase() }
        val summary = entry.summary.lowercase()
        val path = entry.path.lowercase()
        val module = entry.module.lowercase()
        return when {
            name == token -> 100
            name.startsWith(token) -> 60
            name.contains(token) -> 40
            probes.any { it == token } -> 50
            probes.any { it.contains(token) } -> 25
            module == token -> 30
            summary.contains(token) -> 10
            path.contains(token) -> 8
            else -> 0
        }
    }
}

/**
 * 从父项目 `docs/index/symbols.json` 读取索引。
 *
 * 只读：不写回、不"顺手重建索引"（那是父项目 `tools/index/build_index.py` 的职责）。
 */
object SymbolIndexLoader {

    /** 索引相对父项目根的位置。 */
    private const val INDEX_RELATIVE_PATH = "docs/index/symbols.json"

    /**
     * 读取并解析索引。
     *
     * @throws IllegalStateException 文件不存在 / 不可读 / 结构不符（缺 `symbols` 数组）。
     */
    fun load(parentRoot: Path): SymbolIndex {
        val file = parentRoot.resolve(INDEX_RELATIVE_PATH)
        check(Files.isReadable(file)) {
            "读不到父项目索引：$file（父项目改了目录结构？那就先汇报，不要在本子项目里重建）"
        }
        val root = JsonParser.parseString(Files.readString(file, Charsets.UTF_8)).asJsonObject
        val array = root.getAsJsonArray("symbols")
            ?: error("$file 缺少 `symbols` 数组，可能不是父项目脚本生成的格式")
        val entries = array.mapNotNull { element ->
            val obj = element.asJsonObject
            val name = obj.get("name")?.asString ?: return@mapNotNull null
            val kind = obj.get("kind")?.asString.orEmpty()
            IndexEntry(
                kind = kind,
                name = name,
                owner = obj.get("owner")?.asString.orEmpty(),
                module = obj.get("module")?.asString.orEmpty(),
                path = obj.get("path")?.asString.orEmpty(),
                line = obj.get("line")?.asInt ?: 0,
                summary = obj.get("summary")?.asString.orEmpty(),
                probes = obj.get("probes")?.asJsonArray?.map { it.asString } ?: emptyList(),
            )
        }
        return SymbolIndex(entries)
    }

    /** 索引文件路径（供 `doctor` 打印）。 */
    fun indexPath(parentRoot: Path): Path = parentRoot.resolve(INDEX_RELATIVE_PATH)

    /** 父项目根为空时的兜底：明确抛错，不返回 `Paths.get("")`。 */
    fun requireParentRoot(parentRoot: Path?): Path =
        requireNotNull(parentRoot) { "父项目根为空：先用 ParentRoot.resolve() 定位" }
}
