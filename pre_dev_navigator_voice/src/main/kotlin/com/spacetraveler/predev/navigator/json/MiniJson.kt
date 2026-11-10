package com.spacetraveler.predev.navigator.json

/**
 * 极小的 JSON 解析器。
 *
 * ## 为什么自己写
 *
 * 预研子项目要求"零网络依赖、可离线构建"。父项目导出的宇宙快照是简单 JSON，
 * 只需要对象 / 数组 / 字符串 / 数字 / 布尔 / null 六种形态；为此引一个序列化库
 * 会让本子项目的依赖面变大，也让"集成时换成父项目的数据类"多绕一步。
 *
 * ## 约定
 *
 * - 对象解析为 [Map]`<String, Any?>`，数组为 [List]`<Any?>`，整数与小数都是 [Double]。
 * - 解析失败抛 [JsonParseException]，带位置，便于定位父项目导出的坏字段。
 * - **不**支持注释、尾随逗号、单引号 —— 不是容错解析器。
 */
object MiniJson {

    /** 解析一个 JSON 文本。 */
    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skipWhitespace()
        val value = reader.readValue()
        reader.skipWhitespace()
        if (!reader.atEnd()) throw JsonParseException("JSON 末尾还有多余内容", reader.position())
        return value
    }

    /** 解析并要求顶层是对象。 */
    fun parseObject(text: String): Map<String, Any?> {
        val value = parse(text)
        if (value !is Map<*, *>) throw JsonParseException("顶层必须是对象", 0)
        @Suppress("UNCHECKED_CAST")
        return value as Map<String, Any?>
    }

    /** 解析错误：位置是字符下标。 */
    class JsonParseException(message: String, val offset: Int) :
        RuntimeException("$message（字符位置 $offset）")

    /** 字符级读取器。 */
    private class Reader(private val text: String) {
        private var index = 0

        fun position(): Int = index

        fun atEnd(): Boolean = index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (atEnd()) throw JsonParseException("意外的文本结尾", index)
            return when (val current = text[index]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> {
                    if (current == '-' || current.isDigit()) readNumber()
                    else throw JsonParseException("无法识别的字符 `$current`", index)
                }
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                result[key] = readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return result
                    }
                    else -> throw JsonParseException("对象里缺少 `,` 或 `}`", index)
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return result
            }
            while (true) {
                result += readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return result
                    }
                    else -> throw JsonParseException("数组里缺少 `,` 或 `]`", index)
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val builder = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonParseException("字符串没有闭合", index)
                when (val current = text[index++]) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (atEnd()) throw JsonParseException("转义符没有内容", index)
                        when (val escaped = text[index++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw JsonParseException("\\u 需要 4 位十六进制", index)
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw JsonParseException("坏的 \\u 转义：$hex", index)
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> throw JsonParseException("未知转义 \\$escaped", index)
                        }
                    }
                    else -> builder.append(current)
                }
            }
        }

        private fun readNumber(): Double {
            val start = index
            if (peek() == '-') index++
            while (!atEnd() && text[index].isDigit()) index++
            if (!atEnd() && text[index] == '.') {
                index++
                while (!atEnd() && text[index].isDigit()) index++
            }
            if (!atEnd() && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (!atEnd() && (text[index] == '+' || text[index] == '-')) index++
                while (!atEnd() && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return raw.toDoubleOrNull() ?: throw JsonParseException("坏的数字 `$raw`", start)
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, index)) throw JsonParseException("期望 `$literal`", index)
            index += literal.length
            return value
        }

        private fun expect(character: Char) {
            if (atEnd() || text[index] != character) {
                throw JsonParseException("期望 `$character`", index)
            }
            index++
        }

        private fun peek(): Char {
            if (atEnd()) throw JsonParseException("意外的文本结尾", index)
            return text[index]
        }
    }
}

/** 取字符串字段；缺失或类型不对返回 null，让调用方决定是"缺"还是"错"。 */
fun Map<String, Any?>.string(key: String): String? = this[key] as? String

/** 取数字字段（JSON 数字统一是 Double）。 */
fun Map<String, Any?>.number(key: String): Double? = this[key] as? Double

/** 取布尔字段。 */
fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean

/** 取对象字段。 */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.objectValue(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

/** 取字符串数组字段。 */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.stringList(key: String): List<String>? =
    (this[key] as? List<*>)?.mapNotNull { it as? String }
