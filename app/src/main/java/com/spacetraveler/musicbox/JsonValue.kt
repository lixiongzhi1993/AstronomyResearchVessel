package com.spacetraveler.musicbox

/**
 * 一个够用的 JSON 值模型与编解码（**手写，不引第三方**）。
 *
 * ## 为什么不用 `org.json`
 *
 * `org.json` 在 Android 上是 `android.jar` 的实现，**JVM 单元测试里会抛
 * "not mocked"** —— 而唱片清单与天体档案的编解码必须能在 JVM 上逐字段断言
 * （`modular-decoupling.mdc` §四：核心逻辑能否单测）。项目里已有的持久化
 * （`FlightSaveCodec`）同样走手写文本，这里只是把格式换成 JSON。
 *
 * ## 支持范围（刻意最小）
 *
 * | 支持 | 不支持（遇到即解析失败） |
 * | --- | --- |
 * | 对象 / 数组 / 字符串 / 数字 / 真 / 假 / null | 尾随逗号、注释、单引号、`\u` 之外的转义省略 |
 *
 * 数字一律存成 `Double`：本模块唯一的整数用途（毫秒、字节偏移）都在 `2^53` 以内，
 * `Double` 能精确表示；读回时用 [JsonValue.long] 显式转换。
 *
 * ## 编码的稳定性
 *
 * 键顺序按插入序（`LinkedHashMap`），输出**不含非必要空白**。这样同一个数据类
 * 编两次得到同一串字节 —— 唱片清单的 `contentHash` 与 `recipeVersion` 判据都依赖这一点。
 */
sealed interface JsonValue {

    /** JSON 对象；键顺序 = 插入顺序。 */
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue

    /** JSON 数组。 */
    data class Arr(val items: List<JsonValue>) : JsonValue

    /** JSON 字符串。 */
    data class Str(val value: String) : JsonValue

    /** JSON 数字（一律以 `Double` 承载）。 */
    data class Num(val value: Double) : JsonValue

    /** JSON 布尔。 */
    data class Bool(val value: Boolean) : JsonValue

    /** JSON null。 */
    data object Null : JsonValue

    /** 取对象字段；不是对象或没有该键返回 `null`。 */
    fun obj(key: String): JsonValue? = (this as? Obj)?.fields?.get(key)

    /** 取嵌套对象字段；缺失或类型不符返回空对象（便于"可选段"逐个读）。 */
    fun objOrEmpty(key: String): Obj = obj(key) as? Obj ?: Obj(emptyMap())

    /** 取数组元素；不是数组返回空列表。 */
    fun items(): List<JsonValue> = (this as? Arr)?.items ?: emptyList()

    /** 取字符串；类型不符返回 `null`。 */
    fun str(): String? = (this as? Str)?.value

    /** 取数字；字符串形式的数字**不接受**（拒绝"看起来能读"的宽容）。 */
    fun num(): Double? = (this as? Num)?.value

    /** 取整数（四舍五入到最近整数）；非数字返回 `null`。 */
    fun long(): Long? = num()?.let { kotlin.math.round(it).toLong() }

    /** 取整数（截断到 `Int`）；非数字返回 `null`。 */
    fun int(): Int? = long()?.toInt()

    /** 取布尔；非布尔返回 `null`。 */
    fun bool(): Boolean? = (this as? Bool)?.value

    /** 取数字数组（如 `[1,2,3]`）；任一项不是数字返回 `null`。 */
    fun doubles(): List<Double>? {
        val list = (this as? Arr)?.items ?: return null
        return list.map { (it as? Num)?.value ?: return null }
    }

    /** 便捷：字段存在且是数字。 */
    fun double(key: String): Double? = obj(key)?.num()

    /** 便捷：字段存在且是字符串。 */
    fun string(key: String): String? = obj(key)?.str()

    /** 便捷：字段存在且是整数。 */
    fun longOf(key: String): Long? = obj(key)?.long()

    /** 便捷：字段存在且是 32 位整数（越界按 `Int` 截断，调用方仍需自己校验范围）。 */
    fun int(key: String): Int? = obj(key)?.int()

    /** 便捷：字段存在且是布尔。 */
    fun boolOf(key: String): Boolean? = obj(key)?.bool()
}

/** 构造对象（键按实参顺序）。 */
fun jsonObject(vararg pairs: Pair<String, JsonValue?>): JsonValue.Obj =
    JsonValue.Obj(LinkedHashMap<String, JsonValue>().apply {
        pairs.forEach { (key, value) -> if (value != null) put(key, value) }
    })

/** 构造数组。 */
fun jsonArray(items: List<JsonValue>): JsonValue.Arr = JsonValue.Arr(items)

/** 字符串包装。 */
fun String.json(): JsonValue.Str = JsonValue.Str(this)

/** 数字包装。 */
fun Double.json(): JsonValue.Num = JsonValue.Num(this)

/** 整数包装（`Double` 精度足够，见类注释）。 */
fun Long.json(): JsonValue.Num = JsonValue.Num(toDouble())

/** 32 位整数包装。 */
fun Int.json(): JsonValue.Num = JsonValue.Num(toDouble())

/** 布尔包装。 */
fun Boolean.json(): JsonValue.Bool = JsonValue.Bool(this)

/** 双精度数组包装。 */
fun List<Double>.jsonArrayOfDoubles(): JsonValue.Arr =
    JsonValue.Arr(map { JsonValue.Num(it) })

/**
 * JSON 文本 ↔ [JsonValue]。
 *
 * 解析失败一律返回 `null`（不抛异常、不带半成品）：唱片与档案的读取方都要能
 * "拿到坏文件 → 给一条类型化原因"，而不是让异常穿到帧循环里。
 */
object JsonCodec {

    /** 序列化（压缩形式，无多余空白）。 */
    fun write(value: JsonValue): String = buildString { writeInto(this, value) }

    /**
     * 解析。
     *
     * @param text 待解析文本（UTF-8 解码后）
     * @return 解析结果；语法错误 / 尾随垃圾 / 深度超限返回 `null`
     */
    fun parse(text: String): JsonValue? {
        val parser = Parser(text)
        val value = runCatching { parser.parseValue(0) }.getOrNull() ?: return null
        parser.skipWhitespace()
        if (!parser.atEnd()) return null
        return value
    }

    /** 解析并断言是对象（绝大多数调用点如此）。 */
    fun parseObject(text: String): JsonValue.Obj? = parse(text) as? JsonValue.Obj

    /** 嵌套深度上限：`body.json` 最深 5 层，32 足够且能挡住恶意深嵌套。 */
    private const val MAX_DEPTH = 32

    private fun writeInto(out: StringBuilder, value: JsonValue) {
        when (value) {
            is JsonValue.Obj -> {
                out.append('{')
                var first = true
                for ((key, child) in value.fields) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, key)
                    out.append(':')
                    writeInto(out, child)
                }
                out.append('}')
            }
            is JsonValue.Arr -> {
                out.append('[')
                value.items.forEachIndexed { index, child ->
                    if (index > 0) out.append(',')
                    writeInto(out, child)
                }
                out.append(']')
            }
            is JsonValue.Str -> writeString(out, value.value)
            is JsonValue.Num -> writeNumber(out, value.value)
            is JsonValue.Bool -> out.append(if (value.value) "true" else "false")
            JsonValue.Null -> out.append("null")
        }
    }

    private fun writeString(out: StringBuilder, text: String) {
        out.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                // 其余控制字符走 \u 转义，保证输出永远是合法 JSON
                else -> if (ch < ' ') out.append("\\u").append(ch.code.toString(16).padStart(4, '0')) else out.append(ch)
            }
        }
        out.append('"')
    }

    private fun writeNumber(out: StringBuilder, value: Double) {
        // 整数写成整数形式（`1.0` → `1`）：毫秒 / 偏移量肉眼可读，且与解析端 round 一致
        if (value.isFinite() && value == kotlin.math.floor(value) && kotlin.math.abs(value) < 1e15) {
            out.append(value.toLong())
        } else {
            out.append(value)
        }
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isJsonWhitespace()) index++
        }

        fun parseValue(depth: Int): JsonValue {
            if (depth > MAX_DEPTH) error("JSON 嵌套过深")
            skipWhitespace()
            if (atEnd()) error("JSON 意外结束")
            return when (val ch = text[index]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> JsonValue.Str(parseString())
                't' -> parseLiteral("true", JsonValue.Bool(true))
                'f' -> parseLiteral("false", JsonValue.Bool(false))
                'n' -> parseLiteral("null", JsonValue.Null)
                else -> {
                    require(ch == '-' || ch.isDigit()) { "JSON 非法字符 '$ch'" }
                    parseNumber()
                }
            }
        }

        private fun parseObject(depth: Int): JsonValue.Obj {
            index++ // '{'
            val fields = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (!atEnd() && text[index] == '}') {
                index++
                return JsonValue.Obj(fields)
            }
            while (true) {
                skipWhitespace()
                require(!atEnd() && text[index] == '"') { "JSON 对象的键必须是字符串" }
                val key = parseString()
                skipWhitespace()
                require(!atEnd() && text[index] == ':') { "JSON 对象缺少 ':'" }
                index++
                fields[key] = parseValue(depth + 1)
                skipWhitespace()
                if (atEnd()) error("JSON 对象未闭合")
                when (text[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return JsonValue.Obj(fields)
                    }
                    else -> error("JSON 对象非法分隔符 '${text[index]}'")
                }
            }
        }

        private fun parseArray(depth: Int): JsonValue.Arr {
            index++ // '['
            val items = ArrayList<JsonValue>()
            skipWhitespace()
            if (!atEnd() && text[index] == ']') {
                index++
                return JsonValue.Arr(items)
            }
            while (true) {
                items += parseValue(depth + 1)
                skipWhitespace()
                if (atEnd()) error("JSON 数组未闭合")
                when (text[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return JsonValue.Arr(items)
                    }
                    else -> error("JSON 数组非法分隔符 '${text[index]}'")
                }
            }
        }

        private fun parseString(): String {
            index++ // 开引号
            val out = StringBuilder()
            while (true) {
                require(!atEnd()) { "JSON 字符串未闭合" }
                when (val ch = text[index]) {
                    '"' -> {
                        index++
                        return out.toString()
                    }
                    '\\' -> {
                        index++
                        require(!atEnd()) { "JSON 转义未完成" }
                        when (val escaped = text[index]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(index + 4 < text.length) { "JSON \\u 转义不完整" }
                                val hex = text.substring(index + 1, index + 5)
                                val code = hex.toIntOrNull(16) ?: error("JSON \\u 非法十六进制")
                                out.append(code.toChar())
                                index += 4
                            }
                            else -> error("JSON 非法转义 '\\$escaped'")
                        }
                        index++
                    }
                    else -> {
                        require(ch >= ' ') { "JSON 字符串含控制字符" }
                        out.append(ch)
                        index++
                    }
                }
            }
        }

        private fun parseNumber(): JsonValue.Num {
            val start = index
            if (!atEnd() && text[index] == '-') index++
            while (!atEnd() && (text[index].isDigit() || text[index] in ".eE+-")) index++
            val slice = text.substring(start, index)
            val value = slice.toDoubleOrNull() ?: error("JSON 非法数字 '$slice'")
            require(value.isFinite()) { "JSON 数字必须是有限值" }
            return JsonValue.Num(value)
        }

        private fun parseLiteral(literal: String, value: JsonValue): JsonValue {
            require(text.startsWith(literal, index)) { "JSON 非法字面量" }
            index += literal.length
            return value
        }
    }
}

/** JSON 允许的空白（只有这四种；`\u00A0` 之类不算）。 */
private fun Char.isJsonWhitespace(): Boolean = this == ' ' || this == '\t' || this == '\n' || this == '\r'
