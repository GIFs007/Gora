package com.gora.vpn.security

/**
 * Minimal strict JSON object parser for untrusted inputs (SEC-08, Appendix B.4, Appendix C.2).
 *
 * Enforces:
 * - Optional leading UTF-8 BOM stripped cleanly
 * - Top-level value MUST be a JSON object
 * - Rejects duplicate keys at any nesting depth
 * - Rejects trailing non-whitespace tokens
 * - Bounds input byte length
 */
object StrictJsonObjectParser {

    sealed class ParseException(message: String) : Exception(message) {
        class TooLarge : ParseException("JSON input exceeds size limit")
        class Malformed(reason: String) : ParseException("Malformed JSON: $reason")
        class DuplicateKey(key: String) : ParseException("Duplicate JSON key: $key")
    }

    fun parseObject(rawInput: String, maxBytes: Int = 1_048_576): Map<String, Any?> {
        val cleaned = if (rawInput.startsWith("\uFEFF")) rawInput.substring(1) else rawInput
        if (cleaned.toByteArray(Charsets.UTF_8).size > maxBytes) {
            throw ParseException.TooLarge()
        }
        val reader = Reader(cleaned)
        reader.skipWs()
        if (!reader.hasMore() || reader.peek() != '{') {
            throw ParseException.Malformed("Expected JSON object")
        }
        val obj = reader.readObject()
        reader.skipWs()
        if (reader.hasMore()) {
            throw ParseException.Malformed("Unexpected trailing content")
        }
        return obj
    }

    private class Reader(private val s: String) {
        private var pos = 0

        fun hasMore(): Boolean = pos < s.length
        fun peek(): Char = s[pos]

        fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\r' || s[pos] == '\n')) {
                pos++
            }
        }

        private fun expect(ch: Char) {
            if (!hasMore() || s[pos] != ch) {
                throw ParseException.Malformed("Expected '$ch' at $pos")
            }
            pos++
        }

        fun readObject(depth: Int = 0): Map<String, Any?> {
            if (depth > 32) throw ParseException.Malformed("Nesting too deep")
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (hasMore() && peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (!hasMore() || peek() != '"') {
                    throw ParseException.Malformed("Expected string key at $pos")
                }
                val key = readString()
                if (map.containsKey(key)) {
                    throw ParseException.DuplicateKey(key)
                }
                skipWs()
                expect(':')
                skipWs()
                map[key] = readValue(depth + 1)
                skipWs()
                if (!hasMore()) throw ParseException.Malformed("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw ParseException.Malformed("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            if (depth > 32) throw ParseException.Malformed("Nesting too deep")
            expect('[')
            val list = ArrayList<Any?>()
            skipWs()
            if (hasMore() && peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipWs()
                list.add(readValue(depth + 1))
                skipWs()
                if (!hasMore()) throw ParseException.Malformed("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw ParseException.Malformed("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun readValue(depth: Int): Any? {
            if (!hasMore()) throw ParseException.Malformed("Unexpected end of input")
            return when (peek()) {
                '{' -> readObject(depth)
                '[' -> readArray(depth)
                '"' -> readString()
                't' -> {
                    expectLiteral("true")
                    true
                }
                'f' -> {
                    expectLiteral("false")
                    false
                }
                'n' -> {
                    expectLiteral("null")
                    null
                }
                '-', in '0'..'9' -> readNumber()
                else -> throw ParseException.Malformed("Unexpected char '${peek()}' at $pos")
            }
        }

        private fun expectLiteral(lit: String) {
            if (!s.startsWith(lit, pos)) {
                throw ParseException.Malformed("Expected $lit at $pos")
            }
            pos += lit.length
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (hasMore()) {
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (!hasMore()) throw ParseException.Malformed("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw ParseException.Malformed("Short unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toIntOrNull(16)
                                    ?: throw ParseException.Malformed("Invalid unicode escape")
                                sb.append(code.toChar())
                            }
                            else -> throw ParseException.Malformed("Invalid escape '\\$esc'")
                        }
                    }
                    c.code < 0x20 -> throw ParseException.Malformed("Unescaped control char")
                    else -> sb.append(c)
                }
            }
            throw ParseException.Malformed("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (hasMore() && peek() == '-') pos++
            if (!hasMore()) throw ParseException.Malformed("Invalid number")
            if (peek() == '0') {
                pos++
            } else if (peek() in '1'..'9') {
                while (hasMore() && peek() in '0'..'9') pos++
            } else {
                throw ParseException.Malformed("Invalid number at $pos")
            }
            var isFloat = false
            if (hasMore() && peek() == '.') {
                isFloat = true
                pos++
                if (!hasMore() || peek() !in '0'..'9') throw ParseException.Malformed("Invalid fraction")
                while (hasMore() && peek() in '0'..'9') pos++
            }
            if (hasMore() && (peek() == 'e' || peek() == 'E')) {
                isFloat = true
                pos++
                if (hasMore() && (peek() == '+' || peek() == '-')) pos++
                if (!hasMore() || peek() !in '0'..'9') throw ParseException.Malformed("Invalid exponent")
                while (hasMore() && peek() in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) {
                token.toDoubleOrNull() ?: throw ParseException.Malformed("Invalid decimal")
            } else {
                token.toLongOrNull() ?: throw ParseException.Malformed("Integer out of range")
            }
        }
    }
}
