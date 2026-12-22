/* Neo 3D, 2026-12-22: minimal JSON reader for glTF/model metadata. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

/**
 * A tiny JSON parser (objects, arrays, strings, numbers, booleans, null) so the
 * GLB loader and the model library need no extra dependency and stay unit-testable
 * on the JVM, where android's org.json is only a stub. Values map to
 * Map<String, Any?>, List<Any?>, String, Double, Boolean and null.
 */
internal object Json {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.ws()
        require(p.atEnd()) { "Trailing characters in JSON" }
        return v
    }

    fun stringify(value: Any?): String {
        val sb = StringBuilder()
        write(sb, value)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> {
                sb.append('"')
                for (c in value) when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
                }
                sb.append('"')
            }
            is Boolean, is Number -> sb.append(value.toString())
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    write(sb, k.toString()); sb.append(':'); write(sb, v)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { i, v -> if (i > 0) sb.append(','); write(sb, v) }
                sb.append(']')
            }
            else -> write(sb, value.toString())
        }
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length
        fun ws() { while (i < s.length && s[i] in " \t\n\r") i++ }

        fun value(): Any? {
            ws()
            require(i < s.length) { "Unexpected end of JSON" }
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "Bad JSON literal at $i" }
            i += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            i++ // {
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws()
                val key = str()
                ws()
                require(i < s.length && s[i] == ':') { "Expected ':' in JSON object" }
                i++
                out[key] = value()
                ws()
                require(i < s.length) { "Unterminated JSON object" }
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> throw IllegalArgumentException("Expected ',' or '}' in JSON object")
                }
            }
        }

        private fun arr(): List<Any?> {
            i++ // [
            val out = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out.add(value())
                ws()
                require(i < s.length) { "Unterminated JSON array" }
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> throw IllegalArgumentException("Expected ',' or ']' in JSON array")
                }
            }
        }

        private fun str(): String {
            require(i < s.length && s[i] == '"') { "Expected JSON string at $i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "Unterminated JSON escape" }
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "Bad \\u escape in JSON" }
                                var code = s.substring(i, i + 4).toInt(16)
                                i += 4
                                // surrogate pair
                                if (code in 0xD800..0xDBFF && s.startsWith("\\u", i)) {
                                    val lo = s.substring(i + 2, i + 6).toIntOrNull(16)
                                    if (lo != null && lo in 0xDC00..0xDFFF) {
                                        i += 6
                                        code = 0x10000 + ((code - 0xD800) shl 10) + (lo - 0xDC00)
                                    }
                                }
                                sb.appendCodePoint(code)
                            }
                            else -> throw IllegalArgumentException("Bad JSON escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun num(): Double {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            require(i > start) { "Bad JSON value at $start" }
            return s.substring(start, i).toDouble()
        }
    }
}

// Typed accessors over the parsed values, shared by the GLB loader and the library.
internal fun Any?.asObj(): Map<String, Any?> =
    (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

internal fun Any?.asArr(): List<Any?> = this as? List<*> ?: emptyList()
internal fun Any?.asStr(): String? = this as? String
internal fun Any?.asNum(): Double? = (this as? Number)?.toDouble()
internal fun Any?.asInt(): Int? = asNum()?.toInt()
internal fun Any?.asBool(): Boolean? = this as? Boolean
internal fun Any?.asFloats(): FloatArray =
    asArr().map { (it as? Number)?.toFloat() ?: 0f }.toFloatArray()
internal fun Any?.asStrList(): List<String> =
    asArr().mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }
