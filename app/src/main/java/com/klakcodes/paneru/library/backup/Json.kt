package com.klakcodes.paneru.library.backup

/**
 * A small JSON reader and writer, just enough for backups. Pure Kotlin (org.json is stubbed out in JVM
 * tests, and a library would be a lot for one file format).
 *
 * Values are: `Map<String, Any?>` (objects, in order), `List<Any?>`, `String`, `Long` (whole numbers),
 * `Double`, `Boolean` and `null`.
 */
internal object Json {

    class SyntaxException(message: String) : Exception(message)

    // --- Writing ---

    fun write(value: Any?): String = StringBuilder().also { writeTo(it, value) }.toString()

    private fun writeTo(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> writeString(out, value)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Float -> {
                require(value.isFinite()) { "JSON has no $value" }
                out.append(value.toString())
            }
            is Double -> {
                require(value.isFinite()) { "JSON has no $value" }
                out.append(value.toString())
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, k as String)
                    out.append(':')
                    writeTo(out, v)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    writeTo(out, v)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Can't write ${value::class.simpleName} as JSON")
        }
    }

    private fun writeString(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    // --- Reading ---

    /** Parses one JSON value, which must be all of [text] (apart from whitespace). */
    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value(depth = 0)
        reader.skipWhitespace()
        if (!reader.atEnd) throw reader.error("unexpected text after the end")
        return value
    }

    private class Reader(private val s: String) {
        private var i = 0
        val atEnd get() = i >= s.length

        fun error(what: String) = SyntaxException("$what at character $i")

        fun skipWhitespace() {
            while (i < s.length && s[i] in " \t\r\n") i++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw error("nested too deeply")
            skipWhitespace()
            if (atEnd) throw error("unexpected end")
            return when (s[i]) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!s.startsWith(word, i)) throw error("unexpected character")
            i += word.length
            return value
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (i < s.length && s[i] == '}') {
                i++
                return map
            }
            while (true) {
                skipWhitespace()
                if (atEnd || s[i] != '"') throw error("expected a name")
                val key = string()
                skipWhitespace()
                if (atEnd || s[i] != ':') throw error("expected ':'")
                i++
                if (map.containsKey(key)) throw error("\"$key\" twice")
                map[key] = value(depth + 1)
                skipWhitespace()
                if (atEnd) throw error("unexpected end")
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw error("expected ',' or '}'")
                }
            }
        }

        private fun array(depth: Int): List<Any?> {
            i++ // [
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (i < s.length && s[i] == ']') {
                i++
                return list
            }
            while (true) {
                list += value(depth + 1)
                skipWhitespace()
                if (atEnd) throw error("unexpected end")
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return list
                    else -> throw error("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            i++ // opening quote
            val out = StringBuilder()
            while (true) {
                if (atEnd) throw error("unfinished text")
                val c = s[i++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        if (atEnd) throw error("unfinished text")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw error("bad \\u escape")
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: throw error("bad \\u escape")
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> throw error("bad escape")
                        }
                    }
                    c < ' ' -> throw error("control character in text")
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Any {
            val match = NUMBER.matchAt(s, i) ?: throw error("unexpected character")
            i = match.range.last + 1
            val text = match.value
            if (text.none { it == '.' || it == 'e' || it == 'E' }) text.toLongOrNull()?.let { return it }
            return text.toDouble()
        }
    }

    private const val MAX_DEPTH = 32
    private val NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")
}
