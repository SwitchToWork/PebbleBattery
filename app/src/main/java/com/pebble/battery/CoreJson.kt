package com.pebble.battery

/**
 * A small JSON reader (Android's org.json is not on a plain JVM, and the update checker has to be testable there).
 * Objects come back as Map<String, Any?>, arrays as List<Any?>, numbers as Double, plus String, Boolean and null.
 */
object Json {
    class JsonError(msg: String) : Exception(msg)

    fun parse(text: String): Any? {
        val p = P(text); p.ws()
        val v = p.value(0); p.ws()
        if (p.i != text.length) throw JsonError("extra data at ${p.i}")
        return v
    }

    /** Like [parse] but returns null on any error. */
    fun tryParse(text: String): Any? = try { parse(text) } catch (e: Exception) { null }

    @Suppress("UNCHECKED_CAST") fun obj(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>
    @Suppress("UNCHECKED_CAST") fun arr(v: Any?): List<Any?>? = v as? List<Any?>
    fun str(m: Map<String, Any?>?, k: String): String? = m?.get(k) as? String
    fun bool(m: Map<String, Any?>?, k: String): Boolean = m?.get(k) as? Boolean ?: false
    fun long(m: Map<String, Any?>?, k: String): Long = (m?.get(k) as? Double)?.toLong() ?: 0L

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun value(depth: Int): Any? {
            if (depth > 64) throw JsonError("too deep")
            if (i >= s.length) throw JsonError("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj(depth); '[' -> list(depth); '"' -> string()
                't' -> lit("true", true); 'f' -> lit("false", false); 'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw JsonError("unexpected '$c' at $i")
            }
        }
        fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) throw JsonError("bad literal at $i"); i += w.length; return v }
        fun num(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i] in '0'..'9' || s[i] in ".eE+-")) i++
            return s.substring(st, i).toDoubleOrNull() ?: throw JsonError("bad number at $st")
        }
        fun string(): String {
            i++; val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw JsonError("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (i >= s.length) throw JsonError("bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                            'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> { if (i + 4 > s.length) throw JsonError("bad unicode escape"); sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> throw JsonError("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun list(depth: Int): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                ws(); out.add(value(depth + 1)); ws()
                if (i >= s.length) throw JsonError("unterminated array")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return out }
                throw JsonError("expected , or ] at $i")
            }
        }
        fun obj(depth: Int): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws(); if (i >= s.length || s[i] != '"') throw JsonError("expected key at $i")
                val k = string(); ws()
                if (i >= s.length || s[i] != ':') throw JsonError("expected : at $i")
                i++; ws(); out[k] = value(depth + 1); ws()
                if (i >= s.length) throw JsonError("unterminated object")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return out }
                throw JsonError("expected , or } at $i")
            }
        }
    }
}
