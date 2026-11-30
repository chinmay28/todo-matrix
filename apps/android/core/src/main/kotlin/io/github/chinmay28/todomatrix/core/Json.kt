package io.github.chinmay28.todomatrix.core

/**
 * The JSON the web app reads and writes, with JavaScript's own rules.
 *
 * Small and strict on purpose. The backup file must come out byte for byte
 * as the web app's `JSON.stringify(…, null, 2)` writes it (keys in insertion
 * order, the same escaping, the same indentation), and must be refused for
 * exactly what `JSON.parse` refuses — org.json does neither (its objects are
 * unordered and its parser accepts `not json` as a string).
 *
 * Values: [Map] (a [LinkedHashMap], in file order), [List], [String],
 * [Double] (every number, as in JavaScript), [Boolean], and Kotlin `null`
 * for JSON `null` — a missing key is told apart with `containsKey`.
 */
object Json {
    class ParseException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        if (!p.atEnd()) throw ParseException("unexpected text at ${p.pos}")
        return v
    }

    /** `JSON.stringify(value, null, indent)` (indent 0: `JSON.stringify(value)`). */
    fun stringify(value: Any?, indent: Int = 0): String = StringBuilder().also { write(it, value, indent, "") }.toString()

    private fun write(out: StringBuilder, v: Any?, indent: Int, at: String) {
        when (v) {
            null -> out.append("null")
            is String -> quote(out, v)
            is Boolean -> out.append(v)
            is Int, is Long -> out.append(v.toString())
            is Number -> number(out, v.toDouble())
            is Map<*, *> -> container(out, '{', '}', v.entries.toList(), indent, at) { e, inner ->
                quote(out, e.key.toString())
                out.append(if (indent > 0) ": " else ":")
                write(out, e.value, indent, inner)
            }
            is List<*> -> container(out, '[', ']', v, indent, at) { e, inner -> write(out, e, indent, inner) }
            else -> throw IllegalArgumentException("cannot write ${v::class.simpleName} as JSON")
        }
    }

    private fun <T> container(out: StringBuilder, open: Char, close: Char, items: List<T>, indent: Int, at: String, each: (T, String) -> Unit) {
        out.append(open)
        if (items.isEmpty()) {
            out.append(close)
            return
        }
        val inner = at + " ".repeat(indent)
        items.forEachIndexed { i, item ->
            if (i > 0) out.append(',')
            if (indent > 0) out.append('\n').append(inner)
            each(item, inner)
        }
        if (indent > 0) out.append('\n').append(at)
        out.append(close)
    }

    private fun number(out: StringBuilder, d: Double) {
        when {
            d.isNaN() || d.isInfinite() -> out.append("null")
            d == Math.floor(d) && Math.abs(d) < 1e21 -> out.append(d.toLong().toString())
            else -> out.append(d.toString())
        }
    }

    /** JSON.stringify's quoting: the two that must be escaped, the C escapes, \u00xx for the rest below space, lone surrogates. */
    fun quote(out: StringBuilder, s: String) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u%04x".format(c.code))
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> {
                    out.append(c).append(s[i + 1])
                    i++
                }
                c.isSurrogate() -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }

    private class Parser(val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun skipWs() {
            while (pos < s.length && s[pos] in " \t\n\r") pos++
        }

        fun fail(what: String): Nothing = throw ParseException("$what at $pos")

        fun value(): Any? {
            if (atEnd()) fail("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("unexpected '$c'")
            }
        }

        fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) fail("unexpected text")
            pos += word.length
            return v
        }

        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            pos++
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return m
            }
            while (true) {
                skipWs()
                if (atEnd() || s[pos] != '"') fail("expected a key")
                val k = str()
                skipWs()
                if (atEnd() || s[pos] != ':') fail("expected ':'")
                pos++
                skipWs()
                // A repeated key: the last one wins, as in JSON.parse — and it
                // keeps the first one's place.
                m[k] = value()
                skipWs()
                if (atEnd()) fail("unexpected end")
                when (s[pos++]) {
                    ',' -> continue
                    '}' -> return m
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        fun arr(): List<Any?> {
            val a = ArrayList<Any?>()
            pos++
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return a
            }
            while (true) {
                skipWs()
                a += value()
                skipWs()
                if (atEnd()) fail("unexpected end")
                when (s[pos++]) {
                    ',' -> continue
                    ']' -> return a
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        fun str(): String {
            val b = StringBuilder()
            pos++
            while (true) {
                if (atEnd()) fail("unterminated string")
                val c = s[pos++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        if (atEnd()) fail("unterminated string")
                        when (val e = s[pos++]) {
                            '"' -> b.append('"')
                            '\\' -> b.append('\\')
                            '/' -> b.append('/')
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail("bad \\u escape")
                                val hex = s.substring(pos, pos + 4)
                                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("bad \\u escape")
                                b.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> fail("bad escape '\\$e'")
                        }
                    }
                    c < ' ' -> fail("control character in a string")
                    else -> b.append(c)
                }
            }
        }

        fun num(): Double {
            val start = pos
            if (s[pos] == '-') pos++
            if (atEnd()) fail("bad number")
            if (s[pos] == '0') {
                pos++
            } else if (s[pos] in '1'..'9') {
                while (pos < s.length && s[pos] in '0'..'9') pos++
            } else {
                fail("bad number")
            }
            if (pos < s.length && s[pos] == '.') {
                pos++
                val d = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == d) fail("bad number")
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                val d = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == d) fail("bad number")
            }
            return s.substring(start, pos).toDouble()
        }
    }
}
