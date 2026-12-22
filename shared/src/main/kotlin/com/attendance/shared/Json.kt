package com.attendance.shared

/**
 * Минимальный JSON-парсер/сериализатор для ответов нашего сервера.
 * Без внешних зависимостей — одинаково работает на Android и Windows.
 */
object MiniJson {

    fun stringify(value: Any?): String = buildString { write(value) }

    private fun StringBuilder.write(value: Any?) {
        when (value) {
            null -> append("null")
            is String -> append(quote(value))
            is Boolean -> append(value)
            is Number -> append(value)
            is Map<*, *> -> {
                append('{')
                value.entries.forEachIndexed { index, entry ->
                    if (index > 0) append(',')
                    append(quote(entry.key.toString()))
                    append(':')
                    write(entry.value)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    write(item)
                }
                append(']')
            }
            else -> append(quote(value.toString()))
        }
    }

    private fun quote(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        if (parser.index != text.length) throw IllegalArgumentException("Лишние символы в JSON")
        return value
    }

    private class Parser(private val source: String) {
        var index = 0

        fun skipWhitespace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }

        fun value(): Any? {
            skipWhitespace()
            if (index >= source.length) throw IllegalArgumentException("Пустой JSON")
            return when (source[index]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> readNumber()
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!source.startsWith(word, index)) throw IllegalArgumentException("Неверный литерал")
            index += word.length
            return result
        }

        private fun readObject(): Map<String, Any?> {
            index++ // {
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (source.getOrNull(index) == '}') { index++; return map }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                if (source.getOrNull(index) != ':') throw IllegalArgumentException("Ожидалось :")
                index++
                map[key] = value()
                skipWhitespace()
                when (source.getOrNull(index)) {
                    ',' -> index++
                    '}' -> { index++; return map }
                    else -> throw IllegalArgumentException("Ожидалось , или }")
                }
            }
        }

        private fun readArray(): List<Any?> {
            index++ // [
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (source.getOrNull(index) == ']') { index++; return list }
            while (true) {
                list.add(value())
                skipWhitespace()
                when (source.getOrNull(index)) {
                    ',' -> index++
                    ']' -> { index++; return list }
                    else -> throw IllegalArgumentException("Ожидалось , или ]")
                }
            }
        }

        private fun readString(): String {
            if (source.getOrNull(index) != '"') throw IllegalArgumentException("Ожидалась строка")
            index++
            val sb = StringBuilder()
            while (index < source.length) {
                val ch = source[index++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val escape = source.getOrNull(index++) ?: throw IllegalArgumentException("Обрыв escape")
                        when (escape) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (index + 4 > source.length) throw IllegalArgumentException("Обрыв \\u")
                                val hex = source.substring(index, index + 4)
                                sb.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("Неизвестный escape")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Незакрытая строка")
        }

        private fun readNumber(): Number {
            val start = index
            while (index < source.length && (source[index].isDigit() || source[index] in "-+.eE")) index++
            val token = source.substring(start, index)
            return token.toLongOrNull() ?: token.toDoubleOrNull() ?: throw IllegalArgumentException("Неверное число")
        }
    }
}
