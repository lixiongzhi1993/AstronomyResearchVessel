package com.spacetraveler.browser

import java.net.URLEncoder

/**
 * 地址栏输入解析后的**落点**：要么打开一个网址，要么去搜索。
 *
 * @param url 实际要交给网页引擎的 URL（搜索时是搜索引擎的查询 URL）
 * @param isSearch 这一条是不是"搜索"而不是"直连网址"（界面据此决定要不要显示搜索图标）
 * @param label 地址栏回显用的文本（搜索时保留用户原话，不显示搜索引擎那串 URL）
 */
data class BrowserAddress(
    val url: String,
    val isSearch: Boolean,
    val label: String,
)

/**
 * 把地址栏 / 搜索框里的一行文本解析成要打开的 URL。
 *
 * ## 为什么要这段逻辑（而不是直接丢给引擎）
 *
 * 浏览器只有一个输入框：用户既可能粘一个网址，也可能直接打字搜索。分辨这两件事是
 * **纯字符串判定**，与平台无关，所以放在领域层、写成可直接 JVM 断言的函数。
 * 交给引擎去猜（或依赖搜索引擎的重定向）会让"打开失败的页面"和"搜索不到"混在一起，
 * 排查时无法区分是网络问题还是解析问题。
 *
 * ## 判定顺序（从上往下，命中即停）
 *
 * 1. 空 / 全空白 → `null`（调用方保持当前页，不导航）
 * 2. 带协议前缀（`http://` `https://` `file://` `about:` `data:`）→ 原样使用
 * 3. 本地资源（`android_asset/...`）→ 拼成 `file:///android_asset/...`
 * 4. 看起来是主机名（无空格，且首段含 `.`、或是 `localhost`、或带端口）→ 补 `https://`
 * 5. 其余 → 搜索
 *
 * 第 4 条的判据只用"首段含点"，因为中文输入里句号 `.` 也常用于网址；
 * 真正的 IP / 域名都满足它，而自然语言句子几乎不会在第一个空格前出现点号。
 *
 * @param raw 输入框原文
 * @param searchTemplate 搜索引擎模板，`%s` 会被替换成 URL 编码后的查询词
 * @return 解析结果；输入为空白时返回 `null`
 */
fun resolveBrowserAddress(
    raw: String,
    searchTemplate: String = DEFAULT_SEARCH_TEMPLATE,
): BrowserAddress? {
    val text = raw.trim()
    if (text.isEmpty()) return null

    // 2. 已带协议：只把**协议段**归一成小写，其余原样（粘进来的 `HTTP://Example.com/A` 不该被改路径）
    val lower = text.lowercase()
    val matchedScheme = SCHEME_PREFIXES.firstOrNull { lower.startsWith(it) }
    if (matchedScheme != null) {
        val normalized = matchedScheme + text.substring(matchedScheme.length)
        return BrowserAddress(url = normalized, isSearch = false, label = normalized)
    }

    // 3. APK 内置页面：写 `android_asset/xxx` 就能打开，避免每次手打三斜杠
    if (lower.startsWith(ASSET_PREFIX)) {
        val path = text.substring(ASSET_PREFIX.length).trimStart('/')
        return BrowserAddress(url = "file:///android_asset/$path", isSearch = false, label = text)
    }

    // 4. 看起来是主机名
    if (looksLikeHost(text)) {
        val url = "https://$text"
        return BrowserAddress(url = url, isSearch = false, label = url)
    }

    // 5. 搜索
    return BrowserAddress(
        url = searchTemplate.replace(SEARCH_PLACEHOLDER, encodeQuery(text)),
        isSearch = true,
        label = text,
    )
}

/**
 * `text` 能不能当主机名用（第 4 条的判据）。
 *
 * @return 无空格、且首段含 `.` / 是 `localhost` / 带端口时为 true
 */
private fun looksLikeHost(text: String): Boolean {
    if (text.any { it.isWhitespace() }) return false
    val host = text.substringBefore('/')
    if (host.isEmpty()) return false
    if (host.equals("localhost", ignoreCase = true)) return true
    if (host.startsWith("localhost:")) return true
    // 去掉端口再判点号：`example.com:8080` 的冒号不影响"是不是域名"
    val hostWithoutPort = host.substringBefore(':')
    return hostWithoutPort.contains('.') && !hostWithoutPort.startsWith('.')
}

/**
 * 查询词 URL 编码。
 *
 * 空格用 `%20` 而不是 `+`：两者在查询串里都合法，但 `+` 在部分站点的路径段里会被当字面量，
 * 统一成 `%20` 可以少一类"搜索词里的空格被吃掉"的问题。
 */
private fun encodeQuery(text: String): String =
    URLEncoder.encode(text, "UTF-8").replace("+", "%20")

/** 默认搜索引擎：Bing。选它是因为国内可直连、且 URL 形态稳定，便于按字符串断言。 */
const val DEFAULT_SEARCH_TEMPLATE: String = "https://www.bing.com/search?q=%s"

/** 模板里被替换的占位符。 */
private const val SEARCH_PLACEHOLDER: String = "%s"

/** 认得出来的协议前缀（小写比较）。 */
private val SCHEME_PREFIXES: List<String> =
    listOf("http://", "https://", "file://", "about:", "data:", "javascript:")

/** APK 内置页面的简写前缀。 */
private const val ASSET_PREFIX: String = "android_asset/"
