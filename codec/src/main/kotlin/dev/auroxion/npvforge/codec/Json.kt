package dev.auroxion.npvforge.codec

/**
 * A tiny JSON model and parser.
 *
 * The codec has no dependencies on purpose: it runs the same on the JVM and on
 * Android, and `org.json` is not on the JVM. Numbers keep their source text so a
 * value like `configType: 1` is written back as `1` and not `1.0`.
 */
sealed class Json {
    data class Obj(val entries: LinkedHashMap<String, Json> = LinkedHashMap()) : Json() {
        operator fun get(key: String): Json? = entries[key]
        fun str(key: String, fallback: String = ""): String =
            (entries[key] as? Str)?.value ?: (entries[key] as? Num)?.raw ?: fallback
        fun int(key: String, fallback: Int = 0): Int = when (val v = entries[key]) {
            is Num -> v.raw.toIntOrNull() ?: fallback
            is Str -> v.value.trim().toIntOrNull() ?: fallback
            is Bool -> if (v.value) 1 else 0
            else -> fallback
        }
        fun bool(key: String, fallback: Boolean = false): Boolean = when (val v = entries[key]) {
            is Bool -> v.value
            is Str -> v.value.equals("true", true) || v.value == "1"
            is Num -> v.raw != "0"
            else -> fallback
        }
        fun obj(key: String): Obj? = entries[key] as? Obj
        fun arr(key: String): Arr? = entries[key] as? Arr
        fun put(key: String, value: Json?): Obj {
            if (value == null) entries.remove(key) else entries[key] = value
            return this
        }
    }

    data class Arr(val items: MutableList<Json> = MutableList(0) { Null }) : Json() {
        constructor(vararg values: Json) : this(values.toMutableList())
        operator fun get(index: Int): Json? = items.getOrNull(index)
        fun size(): Int = items.size
    }

    data class Str(val value: String) : Json()
    data class Num(val raw: String) : Json() {
        constructor(value: Int) : this(value.toString())
        constructor(value: Long) : this(value.toString())
    }
    data class Bool(val value: Boolean) : Json()
    object Null : Json()

    fun stringify(): String = buildString { write(this) }

    private fun write(sb: StringBuilder) {
        when (this) {
            is Obj -> {
                sb.append('{')
                var first = true
                for ((k, v) in entries) {
                    if (!first) sb.append(',')
                    first = false
                    escape(k, sb)
                    sb.append(':')
                    v.write(sb)
                }
                sb.append('}')
            }
            is Arr -> {
                sb.append('[')
                items.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    v.write(sb)
                }
                sb.append(']')
            }
            is Str -> escape(value, sb)
            is Num -> sb.append(raw)
            is Bool -> sb.append(if (value) "true" else "false")
            Null -> sb.append("null")
        }
    }

    companion object {
        fun of(value: String): Json = Str(value)
        fun of(value: Int): Json = Num(value)
        fun of(value: Boolean): Json = Bool(value)
        fun obj(vararg pairs: Pair<String, Json?>): Obj {
            val o = Obj()
            for ((k, v) in pairs) if (v != null) o.entries[k] = v
            return o
        }
        fun arr(items: List<Json>): Arr = Arr(items.toMutableList())

        private fun escape(value: String, sb: StringBuilder) {
            sb.append('"')
            for (c in value) {
                when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
                }
            }
            sb.append('"')
        }

        /** Parses [text]. Throws [IllegalArgumentException] when it is not JSON. */
        fun parse(text: String): Json = Parser(text).let {
            val value = it.value()
            it.skipSpace()
            if (!it.done()) throw IllegalArgumentException("trailing characters at ${it.pos}")
            value
        }

        fun parseOrNull(text: String): Json? = try {
            parse(text)
        } catch (e: Exception) {
            null
        }
    }

    private class Parser(private val s: String) {
        var pos = 0
        fun done() = pos >= s.length
        fun skipSpace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
        private fun fail(what: String): Nothing = throw IllegalArgumentException("$what at $pos")
        fun value(): Json {
            skipSpace()
            if (done()) fail("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Str(string())
                't' -> literal("true", Bool(true))
                'f' -> literal("false", Bool(false))
                'n' -> literal("null", Null)
                else -> if (c == '-' || c.isDigit()) number() else fail("unexpected '$c'")
            }
        }
        private fun literal(word: String, value: Json): Json {
            if (!s.startsWith(word, pos)) fail("expected $word")
            pos += word.length
            return value
        }
        private fun obj(): Json {
            pos++ // {
            val out = LinkedHashMap<String, Json>()
            skipSpace()
            if (pos < s.length && s[pos] == '}') { pos++; return Obj(out) }
            while (true) {
                skipSpace()
                if (pos >= s.length || s[pos] != '"') fail("expected key")
                val key = string()
                skipSpace()
                if (pos >= s.length || s[pos] != ':') fail("expected ':'")
                pos++
                out[key] = value()
                skipSpace()
                if (pos >= s.length) fail("unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return Obj(out) }
                    else -> fail("expected ',' or '}'")
                }
            }
        }
        private fun arr(): Json {
            pos++ // [
            val out = ArrayList<Json>()
            skipSpace()
            if (pos < s.length && s[pos] == ']') { pos++; return Arr(out) }
            while (true) {
                out.add(value())
                skipSpace()
                if (pos >= s.length) fail("unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return Arr(out) }
                    else -> fail("expected ',' or ']'")
                }
            }
        }
        private fun string(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) fail("unterminated string")
                when (val c = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) fail("unterminated escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail("bad unicode escape")
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> fail("bad escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        private fun number(): Json {
            val start = pos
            if (pos < s.length && s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            return Num(s.substring(start, pos))
        }
    }
}
